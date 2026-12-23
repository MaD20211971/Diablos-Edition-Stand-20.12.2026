package com.example.data.remote

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Provides the `window.mhub` Powers Browser API inside WebViews (`mhub.fetch` CORS-free networking,
 * `mhub.openStream` direct stream handoff with custom headers, `mhub.resolve`, and `mhub.storage`).
 */
class MhubJsBridgeSupport(
    private val webViewProvider: () -> WebView?,
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient,
    private val coordinator: MhubBrowserChallengeCoordinator,
    private val storageNamespace: String = "default",
    private val deviceInfo: MhubDeviceInfo = MhubDeviceInfo(),
    private val allowedFetchOrigins: Set<String> = emptySet(),
    private val pageUrlProvider: () -> String? = { null },
    private val externalResolver: (suspend (String) -> ResolvedPlayTarget?)? = null,
    private val onCandidateMediaUrl: (String, Map<String, String>, String?) -> Unit,
    private val onChallengeDetected: (String) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onCandidateUrl(url: String?) {
        val clean = url?.trim()?.trim('"', '\'').orEmpty()
        if (clean.isEmpty()) return
        if (MhubNetworkGuard.validatePublicHttpUrl(clean) !is UrlValidationResult.Allowed) return
        mainHandler.post {
            onCandidateMediaUrl(clean, emptyMap(), null)
        }
    }

    @JavascriptInterface
    fun onOpenStream(payloadJson: String?) {
        val raw = payloadJson?.trim().orEmpty()
        if (raw.isEmpty()) return
        val parsed = runCatching {
            if (raw.startsWith("{")) {
                val obj = JSONObject(raw)
                val targetUrl = obj.optString("url", obj.optString("streamUrl", obj.optString("file", ""))).trim()
                val rawHeaders = LinkedHashMap<String, String>()
                val hdrObj = obj.optJSONObject("headers")
                if (hdrObj != null) {
                    val keys = hdrObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hdrObj.optString(k, "")
                        if (k.isNotBlank() && v.isNotBlank()) {
                            rawHeaders[k] = v
                        }
                    }
                }
                val safeHeaders = MhubNetworkGuard.sanitizeStreamHeaders(rawHeaders)
                val quality = obj.optString("quality", obj.optString("label", "")).trim().ifEmpty { null }
                Triple(targetUrl, safeHeaders, quality)
            } else {
                Triple(raw, emptyMap<String, String>(), null)
            }
        }.getOrNull() ?: return

        if (MhubNetworkGuard.validatePublicHttpUrl(parsed.first) is UrlValidationResult.Allowed) {
            NetworkStreamLogger.logUrlResolution(
                stage = "MhubPowers.openStream",
                rawUrl = storageNamespace,
                resolvedUrl = parsed.first
            )
            mainHandler.post {
                onCandidateMediaUrl(parsed.first, parsed.second, parsed.third)
            }
        }
    }

    @JavascriptInterface
    fun onChallengeMarker(reason: String?) {
        val cleanReason = reason?.trim().orEmpty()
        if (cleanReason.isEmpty()) return
        mainHandler.post {
            onChallengeDetected(cleanReason)
        }
    }

    @JavascriptInterface
    fun storageGet(key: String?): String? {
        return coordinator.storageGet(storageNamespace, key.orEmpty())
    }

    @JavascriptInterface
    fun storageSet(key: String?, value: String?): Boolean {
        return coordinator.storageSet(storageNamespace, key.orEmpty(), value.orEmpty())
    }

    @JavascriptInterface
    fun storageRemove(key: String?) {
        coordinator.storageRemove(storageNamespace, key.orEmpty())
    }

    @JavascriptInterface
    fun storageClear() {
        coordinator.storageClear(storageNamespace)
    }

    @JavascriptInterface
    fun fetchAsync(requestId: String?, targetUrl: String?, optionsJson: String?) {
        val cleanReqId = requestId?.trim().orEmpty()
        val cleanUrl = targetUrl?.trim().orEmpty()
        if (cleanReqId.isEmpty()) return

        val validation = MhubNetworkGuard.validateBridgeFetchUrl(
            rawUrl = cleanUrl,
            allowedOrigins = allowedFetchOrigins,
            activePageUrl = pageUrlProvider()
        )
        if (validation is UrlValidationResult.Denied) {
            val errJson = JSONObject().apply {
                put("ok", false)
                put("status", 0)
                put("code", validation.code)
                put("error", "permission_denied: ${validation.reason}")
            }.toString()
            dispatchJsCallback("__mhubRejectAsync", cleanReqId, errJson)
            return
        }

        scope.launch(Dispatchers.IO) {
            val resultJson = try {
                executeNativeCorsFreeFetch(cleanUrl, optionsJson)
            } catch (err: SecurityException) {
                val errJson = JSONObject().apply {
                    put("ok", false)
                    put("status", 0)
                    put("code", "permission_denied")
                    put("error", err.message ?: "permission_denied")
                }.toString()
                dispatchJsCallback("__mhubRejectAsync", cleanReqId, errJson)
                return@launch
            } catch (err: Throwable) {
                JSONObject().apply {
                    put("ok", false)
                    put("status", 0)
                    put("error", err.message ?: "fetch_failed")
                }
            }
            dispatchJsCallback("__mhubResolveAsync", cleanReqId, resultJson.toString())
        }
    }

    @JavascriptInterface
    fun resolveAsync(requestId: String?, rawUrl: String?) {
        val cleanReqId = requestId?.trim().orEmpty()
        val cleanUrl = rawUrl?.trim().orEmpty()
        if (cleanReqId.isEmpty()) return
        val resolver = externalResolver
        if (resolver == null || cleanUrl.isEmpty() ||
            MhubNetworkGuard.validatePublicHttpUrl(cleanUrl) !is UrlValidationResult.Allowed
        ) {
            val errObj = JSONObject().apply {
                put("url", "")
                put("headers", JSONObject())
                if (resolver == null) {
                    put("error", "permission_denied: resolver_unavailable")
                } else if (cleanUrl.isNotEmpty()) {
                    put("error", "permission_denied: invalid_or_blocked_url")
                }
            }
            dispatchJsCallback("__mhubResolveAsync", cleanReqId, errObj.toString())
            return
        }

        scope.launch(Dispatchers.IO) {
            val target = runCatching { resolver(cleanUrl) }.getOrNull()
            val obj = JSONObject().apply {
                put("url", target?.url.orEmpty())
                put("quality", target?.quality.orEmpty())
                put("isHls", target?.isHls ?: false)
                val hdrObj = JSONObject()
                MhubNetworkGuard.sanitizeStreamHeaders(target?.headers.orEmpty())
                    .forEach { (k, v) -> hdrObj.put(k, v) }
                put("headers", hdrObj)
            }
            dispatchJsCallback("__mhubResolveAsync", cleanReqId, obj.toString())
        }
    }

    private fun executeNativeCorsFreeFetch(targetUrl: String, optionsJson: String?): JSONObject {
        val opts = runCatching {
            if (!optionsJson.isNullOrBlank()) JSONObject(optionsJson) else JSONObject()
        }.getOrElse { JSONObject() }

        val method = opts.optString("method", "GET").uppercase(Locale.US).ifBlank { "GET" }
        if (!MhubNetworkGuard.isAllowedFetchMethod(method)) {
            throw SecurityException("permission_denied: HTTP method $method is not permitted")
        }
        val bodyStr = if (opts.has("body") && !opts.isNull("body")) opts.optString("body", "") else null
        val redirectPolicy = opts.optString("redirect", "follow").lowercase(Locale.US)

        val builder = Request.Builder().url(targetUrl)
        val rawHeaders = LinkedHashMap<String, String>()
        val headersObj = opts.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val valStr = headersObj.optString(rawKey, "")
                if (rawKey.isNotBlank() && valStr.isNotBlank()) {
                    rawHeaders[rawKey] = valStr
                }
            }
        }
        val safeHeaders = MhubNetworkGuard.sanitizeFetchHeaders(rawHeaders)
        var hasUa = false
        var explicitContentType: String? = null
        safeHeaders.forEach { (key, value) ->
            val lower = key.lowercase(Locale.US)
            if (lower == "user-agent") hasUa = true
            if (lower == "content-type") explicitContentType = value
            builder.header(key, value)
        }
        if (!hasUa) {
            builder.header("User-Agent", StreamValidator.BROWSER_USER_AGENT)
        }

        if (method != "GET" && method != "HEAD") {
            val ct = explicitContentType?.ifBlank { null } ?: "application/x-www-form-urlencoded"
            val mediaType = ct.toMediaTypeOrNull() ?: "application/x-www-form-urlencoded".toMediaType()
            builder.method(method, (bodyStr ?: "").toRequestBody(mediaType))
        } else {
            builder.method(method, null)
        }

        val effectiveClient = if (redirectPolicy == "manual") {
            httpClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        } else {
            httpClient
        }

        return effectiveClient.newCall(builder.build()).execute().use { resp ->
            val maxBytes = 6 * 1024 * 1024
            val rawBytes = resp.body?.byteStream()?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var remaining = maxBytes
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(buf.size, remaining))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
                out.toByteArray()
            } ?: ByteArray(0)

            val headersMap = JSONObject()
            for (i in 0 until resp.headers.size) {
                val name = resp.headers.name(i).lowercase(Locale.US)
                if (name == "set-cookie" || name == "set-cookie2") continue
                val value = resp.headers.value(i)
                val existing = headersMap.optString(name, "")
                headersMap.put(name, if (existing.isEmpty()) value else "$existing, $value")
            }

            JSONObject().apply {
                put("ok", resp.isSuccessful)
                put("status", resp.code)
                put("statusText", resp.message)
                put("url", resp.request.url.toString())
                put("headers", headersMap)
                put("text", String(rawBytes, Charsets.UTF_8))
            }
        }
    }

    private fun dispatchJsCallback(fnName: String, requestId: String, jsonPayload: String) {
        val escapedId = JSONObject.quote(requestId)
        val escapedPayload = JSONObject.quote(jsonPayload)
        mainHandler.post {
            val wv = webViewProvider() ?: return@post
            val script = "if (typeof window.$fnName === 'function') { window.$fnName($escapedId, $escapedPayload); }"
            runCatching { wv.evaluateJavascript(script, null) }
        }
    }

    companion object {
        const val BRIDGE_NAME = "KoolTvSnifferBridge"

        fun injectMhubPowersScript(
            webView: WebView,
            detectChallenges: Boolean = true,
            deviceInfo: MhubDeviceInfo = MhubDeviceInfo(),
            hasResolver: Boolean = false
        ) {
            val script = buildPowersAndProbeScript(
                detectChallenges = detectChallenges,
                deviceInfo = deviceInfo,
                hasResolver = hasResolver
            )
            runCatching {
                webView.evaluateJavascript(script, null)
            }
        }

        private fun buildPowersAndProbeScript(
            detectChallenges: Boolean,
            deviceInfo: MhubDeviceInfo,
            hasResolver: Boolean
        ): String {
            val deviceJson = JSONObject().apply {
                put("platform", deviceInfo.platform)
                put("formFactor", deviceInfo.formFactor)
                put("isTv", deviceInfo.isTv)
                put("sdkInt", deviceInfo.sdkInt)
            }.toString()
            val capabilitiesJson = JSONObject().apply {
                put("fetch", true)
                put("openStream", true)
                put("resolve", hasResolver)
                put("storage", true)
                put("fullscreen", true)
                put("dpadNavigation", deviceInfo.isTv)
                put("restrictedOrigins", true)
                put("headerAllowlist", true)
            }.toString()

            val challengeBlock = if (detectChallenges) {
                """
                try {
                  var bodyText = (document.body && document.body.innerText) ? document.body.innerText.toLowerCase() : '';
                  var hasCfTurnstile = !!document.querySelector('.cf-turnstile, iframe[src*="challenges.cloudflare.com"], #challenge-form, #cf-challenge-running');
                  var hasRecaptcha = !!document.querySelector('.g-recaptcha, iframe[src*="recaptcha"], .h-captcha, iframe[src*="hcaptcha.com"]');
                  var hasHumanText = bodyText.indexOf('verify you are human') !== -1 ||
                                     bodyText.indexOf('checking your browser') !== -1 ||
                                     bodyText.indexOf('just a moment') !== -1 ||
                                     bodyText.indexOf('ich bin kein roboter') !== -1;
                  if (hasCfTurnstile || hasRecaptcha || hasHumanText) {
                    bridge.onChallengeMarker(hasCfTurnstile ? 'turnstile' : (hasRecaptcha ? 'captcha' : 'browser_check'));
                  }
                } catch (cErr) {}
                """.trimIndent()
            } else {
                ""
            }

            return """
                (function() {
                  var bridge = window.$BRIDGE_NAME;
                  if (!bridge) return;
                  if (!window.__mhubPending) window.__mhubPending = {};
                  if (!window.__mhubSeq) window.__mhubSeq = 1;
                  window.__mhubResolveAsync = function(id, payloadJsonStr) {
                    var entry = window.__mhubPending[id];
                    if (!entry) return;
                    delete window.__mhubPending[id];
                    try {
                      var parsed = JSON.parse(payloadJsonStr);
                      if (entry.kind === 'fetch') {
                        var hdrs = parsed.headers || {};
                        var respObj = {
                          ok: !!parsed.ok,
                          status: parsed.status || 0,
                          statusText: parsed.statusText || '',
                          url: parsed.url || '',
                          headers: {
                            get: function(k) { return hdrs[(k || '').toLowerCase()] || null; }
                          },
                          text: function() { return Promise.resolve(parsed.text || ''); },
                          json: function() { return Promise.resolve(JSON.parse(parsed.text || 'null')); }
                        };
                        entry.resolve(respObj);
                      } else {
                        entry.resolve(parsed);
                      }
                    } catch (e) {
                      entry.reject(e);
                    }
                  };
                  window.__mhubRejectAsync = function(id, errJsonStr) {
                    var entry = window.__mhubPending[id];
                    if (!entry) return;
                    delete window.__mhubPending[id];
                    var msg = errJsonStr || 'mHub async call failed';
                    try {
                      var parsedErr = JSON.parse(errJsonStr);
                      if (parsedErr && parsedErr.error) msg = parsedErr.error;
                    } catch (ignore) {}
                    entry.reject(new Error(msg));
                  };
                  if (!window.mhub || !window.mhub.__nativeInstalled) {
                    var deviceInfo = Object.freeze($deviceJson);
                    var capabilitiesInfo = Object.freeze($capabilitiesJson);
                    var storageApi = Object.freeze({
                      get: function(k) { return Promise.resolve(bridge.storageGet(String(k || ''))); },
                      getItem: function(k) { return bridge.storageGet(String(k || '')); },
                      set: function(k, v) {
                        var ok = bridge.storageSet(String(k || ''), v == null ? '' : String(v));
                        return ok ? Promise.resolve() : Promise.reject(new Error('storage_quota_or_key_rejected'));
                      },
                      setItem: function(k, v) { return bridge.storageSet(String(k || ''), v == null ? '' : String(v)); },
                      remove: function(k) { bridge.storageRemove(String(k || '')); return Promise.resolve(); },
                      removeItem: function(k) { bridge.storageRemove(String(k || '')); },
                      clear: function() { bridge.storageClear(); return Promise.resolve(); }
                    });
                    window.mhub = Object.freeze({
                      __nativeInstalled: true,
                      isMhub: true,
                      version: 2,
                      device: deviceInfo,
                      capabilities: capabilitiesInfo,
                      powers: Object.freeze(['fetch', 'openStream', 'storage', 'resolve']),
                      fetch: function(url, options) {
                        return new Promise(function(resolve, reject) {
                          var id = 'req_' + (window.__mhubSeq++);
                          window.__mhubPending[id] = { resolve: resolve, reject: reject, kind: 'fetch' };
                          bridge.fetchAsync(id, String(url || ''), options ? JSON.stringify(options) : '{}');
                        });
                      },
                      openStream: function(payload) {
                        var serialized = (typeof payload === 'string') ? payload : JSON.stringify(payload || {});
                        bridge.onOpenStream(serialized);
                        return Promise.resolve({ opened: true });
                      },
                      resolve: function(url) {
                        return new Promise(function(resolve, reject) {
                          var id = 'res_' + (window.__mhubSeq++);
                          window.__mhubPending[id] = { resolve: resolve, reject: reject, kind: 'resolve' };
                          bridge.resolveAsync(id, String(url || ''));
                        });
                      },
                      storage: storageApi
                    });
                    try { window.dispatchEvent(new CustomEvent('mhub:ready', { detail: window.mhub })); } catch (evErr) {}
                  }

                  try {
                    var videos = document.querySelectorAll('video, source');
                    for (var i = 0; i < videos.length; i++) {
                      var s = videos[i].currentSrc || videos[i].src || '';
                      if (s && s.indexOf('http') === 0) bridge.onCandidateUrl(s);
                    }
                    if (typeof window.jwplayer === 'function') {
                      try {
                        var item = window.jwplayer().getPlaylistItem();
                        if (item) {
                          if (item.file) bridge.onCandidateUrl(item.file);
                          if (item.sources && item.sources.length) {
                            for (var j = 0; j < item.sources.length; j++) {
                              if (item.sources[j].file) bridge.onCandidateUrl(item.sources[j].file);
                            }
                          }
                        }
                      } catch (e1) {}
                    }
                    if (window.performance && performance.getEntriesByType) {
                      var entries = performance.getEntriesByType('resource');
                      for (var k = 0; k < entries.length; k++) {
                        var name = entries[k].name || '';
                        if (name.indexOf('.m3u8') !== -1 || name.indexOf('.mp4') !== -1 || name.indexOf('/hls/') !== -1 || name.indexOf('master.txt') !== -1) {
                          bridge.onCandidateUrl(name);
                        }
                      }
                    }
                    var playSelectors = ['.vjs-big-play-button', '.plyr__control--overlaid', '.jw-display-icon-container', 'button[aria-label*="Play" i]', '.play-button', '#play'];
                    for (var p = 0; p < playSelectors.length; p++) {
                      var btn = document.querySelector(playSelectors[p]);
                      if (btn && typeof btn.click === 'function') { btn.click(); break; }
                    }
                  } catch (probeErr) {}
                  $challengeBlock
                })();
            """.trimIndent()
        }
    }
}
