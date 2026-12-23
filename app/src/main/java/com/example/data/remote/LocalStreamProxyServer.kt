package com.example.data.remote

import com.example.domain.model.PlayableStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

object LocalStreamProxyServer {

    private data class RegisteredStream(
        val url: String,
        val headers: Map<String, String>,
        val isLive: Boolean,
        val mimeType: String?
    )

    private const val MAX_REGISTERED_STREAMS = 64
    private val EXT_URI_REGEX = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val HEAD_FALLBACK_CODES = setOf(400, 403, 404, 405, 406, 500, 501, 503)
    private val RANGE_RETRY_CODES = setOf(400, 403, 405, 412, 416, 501)

    private val lock = Any()
    private val registeredStreams = object : LinkedHashMap<String, RegisteredStream>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RegisteredStream>?): Boolean {
            return size > MAX_REGISTERED_STREAMS
        }
    }

    private val publicUpstreamClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .cookieJar(InMemorySessionCookieJar.sharedInstance)
        .dns(MhubNetworkGuard.safePublicDns)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .addInterceptor(MhubNetworkGuard.createSafeRedirectInterceptor())
        .build()

    private val localLoopbackClient: OkHttpClient = com.example.data.network.SharedHttpClients.newBuilder()
        .cache(null)
        .cookieJar(InMemorySessionCookieJar.sharedInstance)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val executor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "KoolTvVlcProxy").apply { isDaemon = true }
    }

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun registerStream(stream: PlayableStream): String {
        val port = ensureStarted()
        val token = UUID.randomUUID().toString().replace("-", "").take(16)
        val headers = MhubNetworkGuard.sanitizeStreamHeaders(stream.headers).toMutableMap()
        if (headers.keys.none { it.equals("user-agent", ignoreCase = true) }) {
            headers["User-Agent"] = if (stream.isLive) "MediaHubMX/2" else StreamValidator.BROWSER_USER_AGENT
        }

        synchronized(lock) {
            registeredStreams[token] = RegisteredStream(
                url = stream.streamUrl,
                headers = headers.toMap(),
                isLive = stream.isLive,
                mimeType = stream.mimeType
            )
        }

        val ext = inferStreamExtension(stream.streamUrl, stream.isLive, stream.mimeType)
        return "http://127.0.0.1:$port/stream/$token$ext"
    }

    internal fun inferStreamExtension(
        streamUrl: String,
        isLive: Boolean,
        mimeType: String? = null
    ): String {
        val cleanPath = streamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val lowerMime = mimeType.orEmpty().lowercase(Locale.US)
        return when {
            cleanPath.endsWith(".ts") || lowerMime.contains("mp2t") || lowerMime.contains("mpegts") -> ".ts"
            cleanPath.endsWith(".m3u8") ||
                (cleanPath.endsWith("master.txt") && cleanPath.contains("/m3u8/")) ||
                lowerMime.contains("mpegurl") ||
                lowerMime.contains("m3u8") ||
                (streamUrl.contains("vixcloud.", ignoreCase = true) && cleanPath.contains("/playlist/")) -> ".m3u8"
            cleanPath.endsWith(".mp4") || lowerMime.contains("video/mp4") -> ".mp4"
            cleanPath.endsWith(".mkv") || lowerMime.contains("matroska") -> ".mkv"
            else -> ""
        }
    }

    internal fun rewritePlaylistContent(
        playlist: String,
        baseUrl: String,
        token: String,
        proxyBaseUrl: String
    ): String {
        val cleanPlaylist = playlist.trimStart('\uFEFF')
        val parsedBase = baseUrl.toHttpUrlOrNull()
        val lines = cleanPlaylist.lines()
        val output = ArrayList<String>(lines.size)

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            when {
                trimmed.isEmpty() -> output.add(rawLine)
                trimmed.startsWith("#") -> {
                    val rewritten = EXT_URI_REGEX.replace(rawLine) { match ->
                        val rawUri = match.groupValues[1]
                        val resolved = parsedBase?.resolve(rawUri)?.toString() ?: rawUri
                        val encoded = URLEncoder.encode(resolved, StandardCharsets.UTF_8.name())
                        "URI=\"$proxyBaseUrl/chunk/$token?u=$encoded\""
                    }
                    output.add(rewritten)
                }
                else -> {
                    val resolved = parsedBase?.resolve(trimmed)?.toString() ?: trimmed
                    val encoded = URLEncoder.encode(resolved, StandardCharsets.UTF_8.name())
                    output.add("$proxyBaseUrl/chunk/$token?u=$encoded")
                }
            }
        }
        return output.joinToString("\n")
    }

    private fun ensureStarted(): Int {
        synchronized(lock) {
            val existing = serverSocket
            if (existing != null && !existing.isClosed) {
                return existing.localPort
            }

            val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            val port = socket.localPort

            val thread = Thread({
                while (!socket.isClosed) {
                    try {
                        val clientSocket = socket.accept()
                        executor.execute { handleClient(clientSocket, port) }
                    } catch (_: IOException) {
                        break
                    }
                }
            }, "KoolTvVlcProxyAccept").apply {
                isDaemon = true
                start()
            }
            acceptThread = thread
            return port
        }
    }

    private fun handleClient(socket: Socket, port: Int) {
        socket.use { clientSock ->
            runCatching {
                clientSock.soTimeout = 120_000
                clientSock.tcpNoDelay = true
                val input = BufferedInputStream(clientSock.getInputStream(), 16 * 1024)
                val output = BufferedOutputStream(clientSock.getOutputStream(), 16 * 1024)

                val requestHead = readHttpHeaders(input) ?: return
                val lines = requestHead.split("\r\n")
                val requestLine = lines.firstOrNull().orEmpty().split(" ")
                if (requestLine.size < 2) {
                    writeSimpleError(output, 400, "Bad Request")
                    return
                }

                val method = requestLine[0].uppercase(Locale.US)
                val rawTarget = requestLine[1]
                if (method != "GET" && method != "HEAD") {
                    writeSimpleError(output, 405, "Method Not Allowed")
                    return
                }

                val requestHeaders = mutableMapOf<String, String>()
                for (i in 1 until lines.size) {
                    val line = lines[i]
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = line.substring(0, colon).trim().lowercase(Locale.US)
                        val value = line.substring(colon + 1).trim()
                        requestHeaders[key] = value
                    }
                }

                val path = rawTarget.substringBefore('?')
                val query = rawTarget.substringAfter('?', "")
                val token: String
                val upstreamUrl: String

                when {
                    path.startsWith("/stream/") -> {
                        token = path.removePrefix("/stream/").substringBefore('.')
                        val entry = synchronized(lock) { registeredStreams[token] }
                        if (entry == null) {
                            writeSimpleError(output, 404, "Stream Not Found")
                            return
                        }
                        upstreamUrl = entry.url
                    }
                    path.startsWith("/chunk/") -> {
                        token = path.removePrefix("/chunk/").substringBefore('?')
                        val encodedTarget = extractQueryParam(query, "u")
                        if (encodedTarget.isNullOrBlank()) {
                            writeSimpleError(output, 400, "Missing Target URL")
                            return
                        }
                        upstreamUrl = URLDecoder.decode(encodedTarget, StandardCharsets.UTF_8.name())
                    }
                    else -> {
                        writeSimpleError(output, 404, "Not Found")
                        return
                    }
                }

                val entry = synchronized(lock) { registeredStreams[token] }
                if (entry == null) {
                    writeSimpleError(output, 404, "Expired Stream")
                    return
                }

                if (path.startsWith("/chunk/") &&
                    !MhubNetworkGuard.isAllowedProxyChunkTarget(entry.url, upstreamUrl)
                ) {
                    writeSimpleError(output, 403, "Forbidden Target")
                    return
                }

                val activeClient = if (MhubNetworkGuard.isBlockedLocalOrPrivateUrl(entry.url)) {
                    localLoopbackClient
                } else {
                    publicUpstreamClient
                }

                val lowerUpstreamPath = upstreamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
                val looksLikeHlsTarget = lowerUpstreamPath.endsWith(".m3u8") ||
                    path.endsWith(".m3u8", ignoreCase = true) ||
                    entry.mimeType?.contains("mpegurl", ignoreCase = true) == true
                val allowRange = !entry.isLive && !looksLikeHlsTarget

                executeUpstreamWithFallbacks(
                    client = activeClient,
                    upstreamUrl = upstreamUrl,
                    clientMethod = method,
                    entryHeaders = entry.headers,
                    clientRangeHeader = if (allowRange) requestHeaders["range"] else null
                ).use { upstreamResp ->
                    val statusCode = upstreamResp.code
                    val statusMessage = upstreamResp.message.ifBlank { if (statusCode == 206) "Partial Content" else "OK" }
                    val contentType = upstreamResp.header("Content-Type").orEmpty()
                    val effectiveUrl = upstreamResp.request.url.toString()
                    val body = upstreamResp.body

                    val looksLikePlaylist = isPlaylistResponse(
                        upstreamUrl = effectiveUrl,
                        contentType = contentType,
                        body = body
                    )

                    if (looksLikePlaylist && statusCode in 200..299 && body != null) {
                        val rawPlaylist = if (method == "HEAD") {
                            if (upstreamResp.request.method == "GET") body.string() else ""
                        } else {
                            body.string()
                        }
                        val rewritten = if (rawPlaylist.isNotEmpty()) {
                            rewritePlaylistContent(
                                playlist = rawPlaylist,
                                baseUrl = effectiveUrl,
                                token = token,
                                proxyBaseUrl = "http://127.0.0.1:$port"
                            )
                        } else {
                            ""
                        }
                        val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                        val headerText = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: application/vnd.apple.mpegurl; charset=utf-8\r\n")
                            if (method != "HEAD" || bytes.isNotEmpty()) {
                                append("Content-Length: ${bytes.size}\r\n")
                            }
                            append("Cache-Control: no-cache\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        output.write(headerText.toByteArray(StandardCharsets.US_ASCII))
                        if (method != "HEAD" && bytes.isNotEmpty()) {
                            output.write(bytes)
                        }
                        output.flush()
                        return
                    }

                    val contentLengthHeader = upstreamResp.header("Content-Length")?.replace("\r", "")?.replace("\n", "")
                    val responseHeaderText = buildString {
                        val safeStatus = statusMessage.replace("\r", "").replace("\n", "")
                        append("HTTP/1.1 $statusCode $safeStatus\r\n")
                        val safeContentType = contentType.replace("\r", "").replace("\n", "")
                        if (safeContentType.isNotBlank()) {
                            append("Content-Type: $safeContentType\r\n")
                        } else if (entry.mimeType?.isNotBlank() == true) {
                            append("Content-Type: ${entry.mimeType}\r\n")
                        } else {
                            append("Content-Type: application/octet-stream\r\n")
                        }
                        if (allowRange) {
                            upstreamResp.header("Accept-Ranges")?.replace("\r", "")?.replace("\n", "")
                                ?.let { append("Accept-Ranges: $it\r\n") }
                            upstreamResp.header("Content-Range")?.replace("\r", "")?.replace("\n", "")
                                ?.let { append("Content-Range: $it\r\n") }
                        }
                        contentLengthHeader?.let { append("Content-Length: $it\r\n") }
                        append("Cache-Control: no-cache\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(responseHeaderText.toByteArray(StandardCharsets.US_ASCII))
                    output.flush()

                    if (method != "HEAD" && body != null) {
                        val isUnboundedLive = entry.isLive || contentLengthHeader == null
                        body.byteStream().use { stream ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                if (isUnboundedLive) {
                                    // Immediately push live TS/audio packets to VLC instead of waiting for buffer fill.
                                    output.flush()
                                }
                            }
                            output.flush()
                        }
                    }
                }
            }
        }
    }

    private fun executeUpstreamWithFallbacks(
        client: OkHttpClient,
        upstreamUrl: String,
        clientMethod: String,
        entryHeaders: Map<String, String>,
        clientRangeHeader: String?
    ): Response {
        var useMethod = clientMethod
        var activeRange = clientRangeHeader

        if (useMethod == "HEAD") {
            val headReq = buildUpstreamRequest(upstreamUrl, "HEAD", entryHeaders, activeRange)
            val headOutcome = runCatching { client.newCall(headReq).execute() }
            if (headOutcome.isSuccess) {
                val resp = headOutcome.getOrThrow()
                if (resp.code !in HEAD_FALLBACK_CODES) {
                    return resp
                }
                resp.close()
            }
            useMethod = "GET"
        }

        if (!activeRange.isNullOrBlank()) {
            val rangedReq = buildUpstreamRequest(upstreamUrl, useMethod, entryHeaders, activeRange)
            val rangedOutcome = runCatching { client.newCall(rangedReq).execute() }
            if (rangedOutcome.isSuccess) {
                val resp = rangedOutcome.getOrThrow()
                if (resp.code !in RANGE_RETRY_CODES) {
                    return resp
                }
                resp.close()
            }
            activeRange = null
        }

        val plainReq = buildUpstreamRequest(upstreamUrl, useMethod, entryHeaders, activeRange)
        return client.newCall(plainReq).execute()
    }

    private fun buildUpstreamRequest(
        upstreamUrl: String,
        method: String,
        entryHeaders: Map<String, String>,
        rangeHeader: String?
    ): Request {
        val builder = Request.Builder().url(upstreamUrl)
        if (method == "HEAD") {
            builder.head()
        } else {
            builder.get()
        }
        entryHeaders.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) {
                builder.header(key, value)
            }
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        return builder.build()
    }

    private fun isPlaylistResponse(
        upstreamUrl: String,
        contentType: String,
        body: okhttp3.ResponseBody?
    ): Boolean {
        val lowerType = contentType.lowercase(Locale.US)
        val cleanUrl = upstreamUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        if (lowerType.contains("mpegurl") ||
            lowerType.contains("m3u8") ||
            cleanUrl.endsWith(".m3u8") ||
            (cleanUrl.endsWith("master.txt") && cleanUrl.contains("/m3u8/"))
        ) {
            return true
        }
        if (body == null) return false
        val len = body.contentLength()
        if (len > 4L * 1024L * 1024L) return false
        return runCatching {
            val peek = body.source().peek()
            peek.request(32L)
            val available = minOf(32L, peek.buffer.size)
            if (available <= 0L) return@runCatching false
            val sample = peek.readUtf8(available)
            sample.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")
        }.getOrDefault(false)
    }

    private fun readHttpHeaders(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev1 = 0
        var prev2 = 0
        var prev3 = 0
        while (baos.size() < 16_384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                break
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
        }
        return baos.toString(StandardCharsets.US_ASCII.name())
    }

    private fun extractQueryParam(query: String, name: String): String? {
        if (query.isBlank()) return null
        return query.split('&')
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
    }

    private fun writeSimpleError(output: BufferedOutputStream, code: Int, reason: String) {
        val header = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }
}
