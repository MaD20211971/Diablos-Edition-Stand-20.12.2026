package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * Two-stage mHub Powers & WebView browser engine:
 * 1) Silent offscreen WebView with full `window.mhub` Powers API (`mhub.fetch`, `mhub.openStream`,
 *    `mhub.storage`, `mhub.resolve`) and DOM/XHR media interception.
 * 2) Automatic interactive Material-3 Challenge Dialog escalation if Cloudflare Turnstile,
 *    reCAPTCHA, or explicit `captcha`/`interactive` browser tasks require user confirmation.
 */
class WebViewHosterSniffer(
    context: Context,
    private val challengeCoordinator: MhubBrowserChallengeCoordinator = MhubBrowserChallengeCoordinator.sharedInstance,
    customHttpClient: OkHttpClient? = null
) : HosterBrowserSniffer {

    private val appContext: Context = context.applicationContext
    private val deviceInfo: MhubDeviceInfo = MhubDeviceInfo.fromContext(appContext)
    private val sniffMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient: OkHttpClient = customHttpClient ?: com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .cookieJar(InMemorySessionCookieJar.sharedInstance)
        .dns(MhubNetworkGuard.safePublicDns)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
        .build()

    override suspend fun sniffStream(
        embedUrl: String,
        headers: Map<String, String>,
        timeoutMs: Long
    ): ResolvedPlayTarget? {
        val outcome = executeBrowserTask(
            BrowserTaskRequest(
                url = embedUrl,
                taskType = "webview",
                headers = headers,
                interactive = false,
                timeoutMs = timeoutMs
            )
        )
        return outcome.capturedTarget
    }

    override suspend fun executeBrowserTask(request: BrowserTaskRequest): BrowserTaskOutcome {
        val cleanUrl = request.url.trim()
        if (MhubNetworkGuard.validatePublicHttpUrl(cleanUrl) !is UrlValidationResult.Allowed) {
            return BrowserTaskOutcome(
                completed = false,
                finalUrl = cleanUrl,
                error = "invalid_or_blocked_url"
            )
        }

        val effectiveUa = request.userAgent?.trim()?.takeIf { it.isNotEmpty() }
            ?: request.headers.entries
                .firstOrNull { it.key.equals("user-agent", ignoreCase = true) }
                ?.value?.trim()?.takeIf { it.isNotEmpty() }
            ?: StreamValidator.BROWSER_USER_AGENT
        val effectiveReferer = request.headers.entries
            .firstOrNull { it.key.equals("referer", ignoreCase = true) }
            ?.value?.trim()?.takeIf { it.isNotEmpty() }
            ?: cleanUrl

        if (request.interactive) {
            return runInteractiveChallenge(
                request = request,
                cleanUrl = cleanUrl,
                effectiveUa = effectiveUa,
                effectiveReferer = effectiveReferer
            )
        }

        var challengeReasonDetected: String? = null
        var latestPageUrl = cleanUrl

        val headlessTarget = sniffMutex.withLock {
            val effectiveTimeoutMs = request.timeoutMs.coerceIn(3_000L, 15_000L)
            val resultDeferred = CompletableDeferred<ResolvedPlayTarget?>()
            val challengeSignaled = AtomicBoolean(false)
            val detectedReasonRef = AtomicReference<String?>(null)
            var webView: WebView? = null
            var currentPageUrl = cleanUrl
            val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

            fun publishMediaHit(
                mediaUrl: String,
                requestHeaders: Map<String, String> = emptyMap(),
                qualityHint: String? = null
            ) {
                val trimmed = mediaUrl.trim().trim('"', '\'')
                val isExplicitOpenStream = qualityHint != null || requestHeaders.isNotEmpty()
                if (resultDeferred.isCompleted ||
                    (!isExplicitOpenStream && !VodHosterDiagnostics.isSniffableMediaUrl(trimmed))
                ) {
                    return
                }
                val parsedMedia = trimmed.toHttpUrlOrNull() ?: return
                val origin = "${parsedMedia.scheme}://${parsedMedia.host}"
                val pageOrigin = currentPageUrl.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}" } ?: origin
                val capturedHeaders = LinkedHashMap<String, String>().apply {
                    put("User-Agent", effectiveUa)
                    put("Referer", requestHeaders["Referer"] ?: currentPageUrl.ifBlank { effectiveReferer })
                    put("Origin", requestHeaders["Origin"] ?: pageOrigin)
                    requestHeaders.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank() && !containsKey(k)) {
                            put(k, v)
                        }
                    }
                    val cookieHeader = readCookiesForUrls(trimmed, currentPageUrl, cleanUrl)
                    if (!cookieHeader.isNullOrBlank()) {
                        put("Cookie", cookieHeader)
                    }
                }
                NetworkStreamLogger.logUrlResolution(
                    stage = "WebViewSniffer.Captured",
                    rawUrl = cleanUrl,
                    resolvedUrl = trimmed
                )
                resultDeferred.complete(
                    ResolvedPlayTarget(
                        url = trimmed,
                        headers = capturedHeaders,
                        quality = qualityHint,
                        isHls = VodHosterDiagnostics.isLikelyHlsUrl(trimmed)
                    )
                )
            }

            try {
                withContext(Dispatchers.Main) {
                    val created = createConfiguredWebView(
                        embedUrl = cleanUrl,
                        userAgent = effectiveUa,
                        initialCookies = request.headers.entries
                            .firstOrNull { it.key.equals("cookie", ignoreCase = true) }
                            ?.value,
                        bridgeScope = bridgeScope,
                        webViewProvider = { webView },
                        pageUrlProvider = { currentPageUrl },
                        onPageUrlChanged = { updated ->
                            currentPageUrl = updated
                            latestPageUrl = updated
                        },
                        onMediaFound = ::publishMediaHit,
                        onChallengeDetected = { reason ->
                            if (challengeSignaled.compareAndSet(false, true)) {
                                detectedReasonRef.set(reason)
                                val settleDelayMs = if (reason == "browser_check") 5_500L else 900L
                                mainHandler.postDelayed({
                                    if (!resultDeferred.isCompleted) {
                                        resultDeferred.complete(null)
                                    }
                                }, settleDelayMs)
                            }
                        }
                    )
                    webView = created
                    val extraHeaders = LinkedHashMap<String, String>().apply {
                        put("Referer", effectiveReferer)
                        put("Accept-Language", "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7")
                    }
                    created.loadUrl(cleanUrl, extraHeaders)
                }

                withTimeoutOrNull(effectiveTimeoutMs) {
                    coroutineScope {
                        launch(Dispatchers.Main) {
                            val delays = longArrayOf(1_400L, 2_000L, 2_500L, 2_800L)
                            for (waitMs in delays) {
                                if (resultDeferred.isCompleted) break
                                delay(waitMs)
                                if (resultDeferred.isCompleted) break
                                webView?.let { activeView ->
                                    MhubJsBridgeSupport.injectMhubPowersScript(
                                        webView = activeView,
                                        detectChallenges = true,
                                        deviceInfo = deviceInfo
                                    )
                                }
                            }
                        }
                        resultDeferred.await()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                NetworkStreamLogger.logEndpointFailure(
                    stage = "WebViewSniffer.Error",
                    endpointUrl = cleanUrl,
                    reason = err.localizedMessage ?: err.javaClass.simpleName
                )
                null
            } finally {
                challengeReasonDetected = detectedReasonRef.get()
                bridgeScope.cancel()
                withContext(NonCancellable + Dispatchers.Main) {
                    val toDestroy = webView
                    webView = null
                    if (toDestroy != null) {
                        runCatching {
                            toDestroy.stopLoading()
                            toDestroy.loadUrl("about:blank")
                            toDestroy.clearHistory()
                            toDestroy.removeJavascriptInterface(MhubJsBridgeSupport.BRIDGE_NAME)
                            toDestroy.removeAllViews()
                            toDestroy.destroy()
                        }
                    }
                }
            }
        }

        if (headlessTarget != null) {
            return BrowserTaskOutcome(
                completed = true,
                finalUrl = latestPageUrl,
                capturedTarget = headlessTarget,
                cookies = headlessTarget.headers["Cookie"] ?: readCookiesForUrls(headlessTarget.url, latestPageUrl, cleanUrl)
            )
        }

        if (challengeReasonDetected != null) {
            return runInteractiveChallenge(
                request = request,
                cleanUrl = cleanUrl,
                effectiveUa = effectiveUa,
                effectiveReferer = effectiveReferer
            )
        }

        val fallbackCookies = readCookiesForUrls(latestPageUrl, cleanUrl)
        return BrowserTaskOutcome(
            completed = false,
            finalUrl = latestPageUrl,
            capturedTarget = null,
            cookies = fallbackCookies,
            error = "no_stream_captured"
        )
    }

    private suspend fun runInteractiveChallenge(
        request: BrowserTaskRequest,
        cleanUrl: String,
        effectiveUa: String,
        effectiveReferer: String
    ): BrowserTaskOutcome {
        val hostLabel = VodHosterDiagnostics.deriveHosterLabel(cleanUrl)
        val challengeResult = challengeCoordinator.requestInteractiveChallenge(
            url = cleanUrl,
            title = request.title.ifBlank { "Sicherheitsprüfung ($hostLabel)" },
            subtitle = request.subtitle.ifBlank {
                "Bitte Prüfung im Browser bestätigen – danach startet die Wiedergabe automatisch."
            },
            headers = request.headers,
            userAgent = effectiveUa
        )
        if (challengeResult.cancelled || !challengeResult.completed) {
            return BrowserTaskOutcome(
                completed = false,
                finalUrl = challengeResult.finalPageUrl ?: cleanUrl,
                cookies = challengeResult.cookies,
                error = "challenge_cancelled"
            )
        }

        val capturedUrl = challengeResult.capturedMediaUrl
        val mergedHeaders = LinkedHashMap<String, String>(request.headers).apply {
            put("User-Agent", effectiveUa)
            putIfAbsent("Referer", challengeResult.finalPageUrl ?: effectiveReferer)
            challengeResult.headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) put(k, v)
            }
            if (!challengeResult.cookies.isNullOrBlank()) {
                put("Cookie", challengeResult.cookies)
            }
        }

        val resolvedTarget = if (!capturedUrl.isNullOrBlank()) {
            ResolvedPlayTarget(
                url = capturedUrl,
                headers = mergedHeaders,
                isHls = VodHosterDiagnostics.isLikelyHlsUrl(capturedUrl)
            )
        } else {
            null
        }

        return BrowserTaskOutcome(
            completed = true,
            finalUrl = challengeResult.finalPageUrl ?: cleanUrl,
            capturedTarget = resolvedTarget,
            cookies = challengeResult.cookies ?: readCookiesForUrls(challengeResult.finalPageUrl, cleanUrl)
        )
    }

    private fun readCookiesForUrls(vararg urls: String?): String? {
        return runCatching {
            val cm = CookieManager.getInstance()
            cm.flush()
            urls.filterNotNull()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .firstNotNullOfOrNull { u -> cm.getCookie(u)?.takeIf { it.isNotBlank() } }
        }.getOrNull()
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun createConfiguredWebView(
        embedUrl: String,
        userAgent: String,
        initialCookies: String?,
        bridgeScope: CoroutineScope,
        webViewProvider: () -> WebView?,
        pageUrlProvider: () -> String?,
        onPageUrlChanged: (String) -> Unit,
        onMediaFound: (String, Map<String, String>, String?) -> Unit,
        onChallengeDetected: (String) -> Unit
    ): WebView {
        val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()
        if (cookieManager != null) {
            cookieManager.setAcceptCookie(true)
            if (!initialCookies.isNullOrBlank()) {
                initialCookies.split(';').forEach { pair ->
                    val cleaned = pair.trim()
                    if (cleaned.isNotEmpty()) {
                        cookieManager.setCookie(embedUrl, cleaned)
                    }
                }
            }
        }

        val webView = WebView(appContext).apply {
            visibility = View.GONE
            cookieManager?.setAcceptThirdPartyCookies(this, true)
            with(settings) {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowFileAccess = false
                allowContentAccess = false
                loadsImagesAutomatically = true
                blockNetworkImage = false
                useWideViewPort = true
                loadWithOverviewMode = true
                userAgentString = userAgent
            }
        }

        val initialOrigin = MhubNetworkGuard.extractOrigin(embedUrl)
        val mhubBridge = MhubJsBridgeSupport(
            webViewProvider = webViewProvider,
            scope = bridgeScope,
            httpClient = httpClient,
            coordinator = challengeCoordinator,
            storageNamespace = VodHosterDiagnostics.deriveHosterLabel(embedUrl),
            deviceInfo = deviceInfo,
            allowedFetchOrigins = setOfNotNull(initialOrigin),
            pageUrlProvider = pageUrlProvider,
            onCandidateMediaUrl = onMediaFound,
            onChallengeDetected = onChallengeDetected
        )
        webView.addJavascriptInterface(mhubBridge, MhubJsBridgeSupport.BRIDGE_NAME)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString().orEmpty()
                if (targetUrl.isBlank()) return false
                val lower = targetUrl.lowercase(Locale.US)
                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    return true
                }
                if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(targetUrl)) {
                    return true
                }
                if (VodHosterDiagnostics.isNoiseUrl(lower)) {
                    return true
                }
                if (VodHosterDiagnostics.isSniffableMediaUrl(targetUrl)) {
                    onMediaFound(targetUrl, request?.requestHeaders.orEmpty(), null)
                    return true
                }
                if (request?.isForMainFrame == true) {
                    onPageUrlChanged(targetUrl)
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (reqUrl.isBlank()) return null
                if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(reqUrl)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
                }
                if (VodHosterDiagnostics.isNoiseUrl(reqUrl)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
                }
                if (VodHosterDiagnostics.isSniffableMediaUrl(reqUrl)) {
                    val reqHeaders = request?.requestHeaders.orEmpty()
                    mainHandler.post {
                        onMediaFound(reqUrl, reqHeaders, null)
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(
                view: WebView?,
                url: String?,
                favicon: android.graphics.Bitmap?
            ) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank() && url != "about:blank") {
                    onPageUrlChanged(url)
                }
                view?.let {
                    MhubJsBridgeSupport.injectMhubPowersScript(
                        webView = it,
                        detectChallenges = false,
                        deviceInfo = deviceInfo
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank() && url != "about:blank") {
                    onPageUrlChanged(url)
                    view?.let {
                        MhubJsBridgeSupport.injectMhubPowersScript(
                            webView = it,
                            detectChallenges = true,
                            deviceInfo = deviceInfo
                        )
                    }
                }
            }
        }

        return webView
    }
}
