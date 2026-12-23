package com.example

import com.example.data.remote.BrowserTaskOutcome
import com.example.data.remote.BrowserTaskRequest
import com.example.data.remote.HosterBrowserSniffer
import com.example.data.remote.KoolToApiClient
import com.example.data.remote.MhubBrowserChallengeCoordinator
import com.example.data.remote.MhubNetworkGuard
import com.example.data.remote.ResolvedPlayTarget
import com.example.data.remote.UrlValidationResult
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MhubPowersAndV2RobolectricTest {

    private fun jsonResponse(req: Request, code: Int, jsonBody: String): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .header("Content-Type", "application/json; charset=utf-8")
            .body(jsonBody.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private fun readRequestBody(req: Request): String {
        val body = req.body ?: return ""
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun mediaHubV1TaskChain_executesWebviewAndCaptchaTasksViaBrowserEngine() = runBlocking {
        val taskPayloads = mutableListOf<String>()
        var taskStep = 0
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("/api/app/ping") -> jsonResponse(req, 200, """{"addonSig":"test-sig-123"}""")
                    url == "https://portal.example.invalid/mediahubmx-resolve.json" -> {
                        val reqText = readRequestBody(req)
                        taskPayloads.add(reqText)
                        taskStep++
                        when (taskStep) {
                            1 -> jsonResponse(
                                req,
                                200,
                                """
                                {
                                  "kind": "taskRequest",
                                  "id": "task_browser_1",
                                  "data": {
                                    "type": "captcha",
                                    "url": "https://protected.example.invalid/verify",
                                    "title": "Human Verification"
                                  }
                                }
                                """.trimIndent()
                            )
                            else -> {
                                val parsed = JSONObject(reqText)
                                assertEquals("taskResponse", parsed.getString("kind"))
                                assertEquals("task_browser_1", parsed.getString("id"))
                                val data = parsed.getJSONObject("data")
                                assertEquals("captcha", data.getString("type"))
                                assertTrue(data.getBoolean("solved"))
                                assertEquals("https://cdn.example.invalid/unlocked/play.m3u8", data.getString("streamUrl"))
                                assertEquals("cf_clearance=verified123", data.getString("cookies"))
                                jsonResponse(
                                    req,
                                    200,
                                    """
                                    {
                                      "url": "${data.getString("streamUrl")}",
                                      "quality": "1080P",
                                      "headers": {
                                        "Cookie": "cf_clearance=verified123",
                                        "Referer": "https://protected.example.invalid/"
                                      }
                                    }
                                    """.trimIndent()
                                )
                            }
                        }
                    }
                    else -> jsonResponse(req, 404, """{"error":"not_found"}""")
                }
            }
            .build()

        var observedInteractiveFlag = false
        val fakeBrowserEngine = object : HosterBrowserSniffer {
            override suspend fun sniffStream(
                embedUrl: String,
                headers: Map<String, String>,
                timeoutMs: Long
            ): ResolvedPlayTarget? = null

            override suspend fun executeBrowserTask(request: BrowserTaskRequest): BrowserTaskOutcome {
                observedInteractiveFlag = request.interactive
                return BrowserTaskOutcome(
                    completed = true,
                    finalUrl = "https://protected.example.invalid/verified",
                    capturedTarget = ResolvedPlayTarget(
                        url = "https://cdn.example.invalid/unlocked/play.m3u8",
                        headers = mapOf("Referer" to "https://protected.example.invalid/"),
                        isHls = true
                    ),
                    cookies = "cf_clearance=verified123"
                )
            }
        }

        val apiClient = KoolToApiClient(
            customClient = mockClient,
            overrideHosts = listOf("https://portal.example.invalid"),
            overridePingUrls = listOf("https://portal.example.invalid/api/app/ping"),
            hosterBrowserSniffer = fakeBrowserEngine
        )

        val resolved = apiClient.resolvePlayUrl("https://protected.example.invalid/source/99")
        assertTrue(observedInteractiveFlag)
        assertEquals("https://cdn.example.invalid/unlocked/play.m3u8", resolved.url)
        assertEquals("cf_clearance=verified123", resolved.headers["Cookie"])
        assertEquals(2, taskPayloads.size)
    }

    @Test
    fun challengeCoordinator_handlesInteractiveCompletionCancellationAndcrossDomainStorage() = runBlocking {
        val coordinator = MhubBrowserChallengeCoordinator()

        coordinator.storageSet("voe", "token", "abc123")
        assertEquals("abc123", coordinator.storageGet("VOE", "token"))
        assertNull(coordinator.storageGet("dood", "token"))
        coordinator.storageRemove("voe", "token")
        assertNull(coordinator.storageGet("voe", "token"))
        coordinator.storageSet("voe", "k1", "v1")
        coordinator.storageClear("voe")
        assertNull(coordinator.storageGet("voe", "k1"))

        val deferredResult = async {
            coordinator.requestInteractiveChallenge(
                url = "https://hoster.example.invalid/captcha",
                title = "Prüfung",
                subtitle = "Bitte bestätigen"
            )
        }
        delay(50L)
        val active = coordinator.activeChallenge.value
        assertNotNull(active)
        assertEquals("https://hoster.example.invalid/captcha", active?.url)

        coordinator.submitChallengeSuccess(
            challengeId = active?.challengeId.orEmpty(),
            capturedMediaUrl = "https://cdn.example.invalid/captcha-cleared.m3u8",
            cookies = "cf_clearance=ok"
        )
        val result = deferredResult.await()
        assertTrue(result.completed)
        assertFalse(result.cancelled)
        assertEquals("https://cdn.example.invalid/captcha-cleared.m3u8", result.capturedMediaUrl)
        assertEquals("cf_clearance=ok", result.cookies)
        assertNull(coordinator.activeChallenge.value)
    }

    @Test
    fun mhubNetworkGuard_blocksLocalPrivateTargetsUnapprovedOriginsAndDangerousHeaders() {
        assertTrue(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("http://127.0.0.1:8080/secret"))
        assertTrue(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("http://localhost/admin"))
        assertTrue(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("https://192.168.1.50/router"))
        assertTrue(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("http://169.254.169.254/latest/meta-data"))
        assertTrue(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("http://[::1]:9000/"))
        assertTrue(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("https://printer.local/api"))
        assertFalse(MhubNetworkGuard.isBlockedLocalOrPrivateUrl("https://cdn.example.invalid/video.m3u8"))

        val allowedOrigin = MhubNetworkGuard.validateBridgeFetchUrl(
            rawUrl = "https://hoster.example.invalid/api/source",
            allowedOrigins = setOf("https://hoster.example.invalid"),
            activePageUrl = "https://hoster.example.invalid/embed/1"
        )
        assertTrue(allowedOrigin is UrlValidationResult.Allowed)

        val deniedCrossOrigin = MhubNetworkGuard.validateBridgeFetchUrl(
            rawUrl = "https://tracker.evil.invalid/steal",
            allowedOrigins = setOf("https://hoster.example.invalid"),
            activePageUrl = "https://hoster.example.invalid/embed/1"
        )
        assertTrue(deniedCrossOrigin is UrlValidationResult.Denied)
        assertEquals("origin_not_allowed", (deniedCrossOrigin as UrlValidationResult.Denied).code)

        val deniedLocal = MhubNetworkGuard.validateBridgeFetchUrl(
            rawUrl = "http://127.0.0.1:8080/internal",
            allowedOrigins = setOf("http://127.0.0.1:8080"),
            activePageUrl = "https://hoster.example.invalid/embed/1"
        )
        assertTrue(deniedLocal is UrlValidationResult.Denied)
        assertEquals("local_network_blocked", (deniedLocal as UrlValidationResult.Denied).code)

        val sanitizedFetchHeaders = MhubNetworkGuard.sanitizeFetchHeaders(
            mapOf(
                "Host" to "evil.internal",
                "Cookie" to "session=secret",
                "X-Forwarded-For" to "127.0.0.1",
                "Sec-Fetch-Mode" to "cors",
                "Accept" to "application/json",
                "X-Client-Check" to "mhub-device"
            )
        )
        assertFalse(sanitizedFetchHeaders.containsKey("Host"))
        assertFalse(sanitizedFetchHeaders.containsKey("Cookie"))
        assertFalse(sanitizedFetchHeaders.containsKey("X-Forwarded-For"))
        assertFalse(sanitizedFetchHeaders.containsKey("Sec-Fetch-Mode"))
        assertEquals("application/json", sanitizedFetchHeaders["Accept"])
        assertEquals("mhub-device", sanitizedFetchHeaders["X-Client-Check"])

        assertFalse(
            MhubNetworkGuard.isAllowedProxyChunkTarget(
                registeredStreamUrl = "https://cdn.example.invalid/live/master.m3u8",
                chunkUrl = "http://127.0.0.1:8080/secret"
            )
        )
        assertTrue(
            MhubNetworkGuard.isAllowedProxyChunkTarget(
                registeredStreamUrl = "https://cdn.example.invalid/live/master.m3u8",
                chunkUrl = "https://edge1.example.invalid/live/seg1.ts"
            )
        )
    }

    @Test
    fun challengeCoordinator_enforcesPerNamespaceTotalStorageQuota() {
        val coordinator = MhubBrowserChallengeCoordinator()
        val bigChunk = "x".repeat(MhubBrowserChallengeCoordinator.MAX_STORAGE_VALUE_LENGTH)
        repeat(20) { idx ->
            assertTrue(coordinator.storageSet("quota-ns", "k_$idx", bigChunk))
        }
        val used = coordinator.storageByteUsage("quota-ns")
        assertTrue(used <= MhubBrowserChallengeCoordinator.MAX_STORAGE_BYTES_PER_NAMESPACE)
        assertFalse(coordinator.storageSet("quota-ns", "k".repeat(200), "val"))
    }
}
