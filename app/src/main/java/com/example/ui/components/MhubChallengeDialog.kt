package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.remote.InMemorySessionCookieJar
import com.example.data.remote.MhubBrowserChallengeCoordinator
import com.example.data.remote.MhubDeviceInfo
import com.example.data.remote.MhubJsBridgeSupport
import com.example.data.remote.MhubNetworkGuard
import com.example.data.remote.NetworkStreamLogger
import com.example.data.remote.StreamValidator
import com.example.data.remote.VodHosterDiagnostics
import com.example.domain.model.BrowserChallengeRequest
import androidx.compose.foundation.BorderStroke
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextWarmGray
import java.util.Locale
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun MhubChallengeDialog(
    challenge: BrowserChallengeRequest,
    onCompleted: (
        challengeId: String,
        capturedMediaUrl: String?,
        headers: Map<String, String>,
        finalPageUrl: String?,
        cookies: String?
    ) -> Unit,
    onCancel: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deviceInfo = remember(context) { MhubDeviceInfo.fromContext(context) }
    val initialChallengeOrigin = remember(challenge.url) { MhubNetworkGuard.extractOrigin(challenge.url) }
    var isPageLoading by remember(challenge.challengeId) { mutableStateOf(true) }
    var currentPageUrl by remember(challenge.challengeId) { mutableStateOf(challenge.url) }
    var activeWebView by remember(challenge.challengeId) { mutableStateOf<WebView?>(null) }
    var hasSubmittedResult by remember(challenge.challengeId) { mutableStateOf(false) }

    val nativeHttpClient = remember {
        com.example.data.network.SharedHttpClients.newBuilder()
            .cache(null)
            .cookieJar(InMemorySessionCookieJar.sharedInstance)
            .dns(MhubNetworkGuard.safePublicDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
            .build()
    }

    val effectiveUserAgent = remember(challenge.userAgent) {
        challenge.userAgent?.takeIf { it.isNotBlank() } ?: StreamValidator.BROWSER_USER_AGENT
    }

    fun collectCookiesForUrls(vararg urls: String?): String? {
        return runCatching {
            val cm = CookieManager.getInstance()
            cm.flush()
            urls.filterNotNull()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .firstNotNullOfOrNull { u -> cm.getCookie(u)?.takeIf { it.isNotBlank() } }
        }.getOrNull()
    }

    fun finishWithCapturedStream(mediaUrl: String?, extraHeaders: Map<String, String>) {
        if (hasSubmittedResult) return
        hasSubmittedResult = true
        val cookies = collectCookiesForUrls(mediaUrl, currentPageUrl, challenge.url)
        val mergedHeaders = LinkedHashMap<String, String>().apply {
            put("User-Agent", effectiveUserAgent)
            put("Referer", extraHeaders["Referer"] ?: currentPageUrl)
            extraHeaders["Origin"]?.let { put("Origin", it) }
            if (!cookies.isNullOrBlank()) {
                put("Cookie", cookies)
            }
            extraHeaders.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank() && !containsKey(k)) {
                    put(k, v)
                }
            }
        }
        onCompleted(
            challenge.challengeId,
            mediaUrl,
            mergedHeaders,
            currentPageUrl,
            cookies
        )
    }

    DisposableEffect(challenge.challengeId) {
        onDispose {
            val wv = activeWebView
            activeWebView = null
            if (wv != null) {
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.clearHistory()
                    wv.removeJavascriptInterface(MhubJsBridgeSupport.BRIDGE_NAME)
                    wv.removeAllViews()
                    wv.destroy()
                }
            }
        }
    }

    BackHandler {
        onCancel(challenge.challengeId)
    }

    Dialog(
        onDismissRequest = { onCancel(challenge.challengeId) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            color = CharcoalSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 20.dp)
                .border(1.dp, CharcoalBorder, RoundedCornerShape(20.dp))
                .testTag("mhub_challenge_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CharcoalCard)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = ChampagneGold,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = challenge.title.ifBlank { stringResource(R.string.mhub_challenge_title) },
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = TextIvory,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = challenge.subtitle.ifBlank { stringResource(R.string.mhub_challenge_subtitle) },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextWarmGray,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = { onCancel(challenge.challengeId) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("mhub_challenge_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.close_sheet),
                            tint = TextWarmGray
                        )
                    }
                }

                if (isPageLoading) {
                    LinearProgressIndicator(
                        color = CinemaCrimsonBright,
                        trackColor = CharcoalCard,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                            if (cm != null) {
                                cm.setAcceptCookie(true)
                                val cookieHeader = challenge.headers.entries
                                    .firstOrNull { it.key.equals("cookie", ignoreCase = true) }
                                    ?.value
                                if (!cookieHeader.isNullOrBlank()) {
                                    cookieHeader.split(';').forEach { part ->
                                        val clean = part.trim()
                                        if (clean.isNotEmpty()) cm.setCookie(challenge.url, clean)
                                    }
                                }
                            }

                            WebView(ctx).apply {
                                cm?.setAcceptThirdPartyCookies(this, true)
                                with(settings) {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    mediaPlaybackRequiresUserGesture = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    loadsImagesAutomatically = true
                                    blockNetworkImage = false
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    userAgentString = effectiveUserAgent
                                }

                                val bridge = MhubJsBridgeSupport(
                                    webViewProvider = { this },
                                    scope = scope,
                                    httpClient = nativeHttpClient,
                                    coordinator = MhubBrowserChallengeCoordinator.sharedInstance,
                                    storageNamespace = VodHosterDiagnostics.deriveHosterLabel(challenge.url),
                                    deviceInfo = deviceInfo,
                                    allowedFetchOrigins = setOfNotNull(initialChallengeOrigin),
                                    pageUrlProvider = { currentPageUrl },
                                    onCandidateMediaUrl = { url, hdrs, _ ->
                                        if (VodHosterDiagnostics.isSniffableMediaUrl(url) || hdrs.isNotEmpty()) {
                                            finishWithCapturedStream(url, hdrs)
                                        }
                                    }
                                )
                                addJavascriptInterface(bridge, MhubJsBridgeSupport.BRIDGE_NAME)

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val target = request?.url?.toString().orEmpty()
                                        if (target.isBlank()) return false
                                        val lower = target.lowercase(Locale.US)
                                        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                                            return true
                                        }
                                        if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(target)) {
                                            return true
                                        }
                                        if (VodHosterDiagnostics.isInteractiveChallengeAdNoise(lower)) {
                                            return true
                                        }
                                        if (VodHosterDiagnostics.isSniffableMediaUrl(target)) {
                                            finishWithCapturedStream(target, request?.requestHeaders.orEmpty())
                                            return true
                                        }
                                        if (request?.isForMainFrame == true) {
                                            currentPageUrl = target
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
                                        if (VodHosterDiagnostics.isInteractiveChallengeAdNoise(reqUrl)) {
                                            return WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
                                        }
                                        if (VodHosterDiagnostics.isSniffableMediaUrl(reqUrl)) {
                                            val reqHeaders = request?.requestHeaders.orEmpty()
                                            post { finishWithCapturedStream(reqUrl, reqHeaders) }
                                        }
                                        return super.shouldInterceptRequest(view, request)
                                    }

                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?
                                    ) {
                                        super.onPageStarted(view, url, favicon)
                                        isPageLoading = true
                                        if (!url.isNullOrBlank() && url != "about:blank") {
                                            currentPageUrl = url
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
                                        isPageLoading = false
                                        if (!url.isNullOrBlank() && url != "about:blank") {
                                            currentPageUrl = url
                                        }
                                        view?.let {
                                            MhubJsBridgeSupport.injectMhubPowersScript(
                                                webView = it,
                                                detectChallenges = false,
                                                deviceInfo = deviceInfo
                                            )
                                        }
                                    }
                                }

                                activeWebView = this
                                val extraHeaders = LinkedHashMap<String, String>(challenge.headers).apply {
                                    putIfAbsent("Accept-Language", "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7")
                                }
                                NetworkStreamLogger.logUrlResolution(
                                    stage = "MhubChallengeDialog.Load",
                                    rawUrl = challenge.url,
                                    resolvedUrl = challenge.url
                                )
                                loadUrl(challenge.url, extraHeaders)
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                // Footer action bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CharcoalCard)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onCancel(challenge.challengeId) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CharcoalBorder),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("mhub_challenge_abort_button")
                    ) {
                        Text(
                            text = stringResource(R.string.download_cancel),
                            color = TextWarmGray,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Button(
                        onClick = { finishWithCapturedStream(null, emptyMap()) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldOnline,
                            contentColor = Color(0xFF062619)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("mhub_challenge_confirm_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.mhub_challenge_confirm_button),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
