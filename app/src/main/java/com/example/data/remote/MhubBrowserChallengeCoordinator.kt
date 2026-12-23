package com.example.data.remote

import com.example.domain.model.BrowserChallengeRequest
import com.example.domain.model.BrowserChallengeResult
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates two-stage mHub Powers / Cloudflare / Captcha challenges between background
 * resolver pipelines and the interactive Compose WebView dialog, and provides isolated
 * cross-domain key-value storage (`window.mhub.storage`).
 */
class MhubBrowserChallengeCoordinator {

    private val challengeMutex = Mutex()
    private val pendingLock = Any()
    private var pendingChallengeId: String? = null
    private var pendingDeferred: CompletableDeferred<BrowserChallengeResult>? = null

    private val _activeChallenge = MutableStateFlow<BrowserChallengeRequest?>(null)
    val activeChallenge: StateFlow<BrowserChallengeRequest?> = _activeChallenge.asStateFlow()

    private val storageNamespaces = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()

    suspend fun requestInteractiveChallenge(
        url: String,
        title: String,
        subtitle: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String? = null,
        timeoutMs: Long = DEFAULT_CHALLENGE_TIMEOUT_MS
    ): BrowserChallengeResult = challengeMutex.withLock {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return@withLock BrowserChallengeResult(completed = false, cancelled = true)
        }

        val challengeId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<BrowserChallengeResult>()
        synchronized(pendingLock) {
            pendingChallengeId = challengeId
            pendingDeferred = deferred
        }
        _activeChallenge.value = BrowserChallengeRequest(
            challengeId = challengeId,
            url = cleanUrl,
            title = title,
            subtitle = subtitle,
            headers = headers,
            userAgent = userAgent
        )

        try {
            val resolved = withTimeoutOrNull(timeoutMs.coerceIn(10_000L, 180_000L)) {
                deferred.await()
            }
            resolved ?: BrowserChallengeResult(completed = false, cancelled = true)
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            synchronized(pendingLock) {
                if (pendingChallengeId == challengeId) {
                    pendingChallengeId = null
                    pendingDeferred = null
                }
            }
            if (_activeChallenge.value?.challengeId == challengeId) {
                _activeChallenge.value = null
            }
        }
    }

    fun submitChallengeSuccess(
        challengeId: String,
        capturedMediaUrl: String? = null,
        headers: Map<String, String> = emptyMap(),
        finalPageUrl: String? = null,
        cookies: String? = null
    ) {
        val targetDeferred = synchronized(pendingLock) {
            if (pendingChallengeId == challengeId) pendingDeferred else null
        }
        targetDeferred?.complete(
            BrowserChallengeResult(
                completed = true,
                capturedMediaUrl = capturedMediaUrl?.trim()?.takeIf { it.isNotEmpty() },
                headers = headers,
                finalPageUrl = finalPageUrl?.trim()?.takeIf { it.isNotEmpty() },
                cookies = cookies?.trim()?.takeIf { it.isNotEmpty() },
                cancelled = false
            )
        )
        if (_activeChallenge.value?.challengeId == challengeId) {
            _activeChallenge.value = null
        }
    }

    fun cancelChallenge(challengeId: String) {
        val targetDeferred = synchronized(pendingLock) {
            if (pendingChallengeId == challengeId) pendingDeferred else null
        }
        targetDeferred?.complete(
            BrowserChallengeResult(
                completed = false,
                cancelled = true
            )
        )
        if (_activeChallenge.value?.challengeId == challengeId) {
            _activeChallenge.value = null
        }
    }

    fun storageGet(namespace: String, key: String): String? {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty() || cleanKey.length > MAX_STORAGE_KEY_LENGTH) return null
        return storageNamespaces[normalizeNamespace(namespace)]?.get(cleanKey)
    }

    fun storageSet(namespace: String, key: String, value: String): Boolean {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty() || cleanKey.length > MAX_STORAGE_KEY_LENGTH) return false
        val boundedValue = value.take(MAX_STORAGE_VALUE_LENGTH)
        val ns = normalizeNamespace(namespace)
        val bucket = storageNamespaces.getOrPut(ns) {
            ConcurrentHashMap<String, String>()
        }
        synchronized(bucket) {
            val previous = bucket[cleanKey]
            val deltaKeyBytes = if (previous == null) cleanKey.length else 0
            val deltaValBytes = boundedValue.length - (previous?.length ?: 0)
            var currentBytes = bucket.entries.sumOf { (k, v) -> k.length + v.length }

            while ((bucket.size >= MAX_STORAGE_KEYS_PER_NAMESPACE && previous == null) ||
                (currentBytes + deltaKeyBytes + deltaValBytes > MAX_STORAGE_BYTES_PER_NAMESPACE && bucket.isNotEmpty())
            ) {
                val evictKey = bucket.keys.firstOrNull { it != cleanKey } ?: break
                val removed = bucket.remove(evictKey)
                if (removed != null) {
                    currentBytes -= (evictKey.length + removed.length)
                }
            }

            val projected = currentBytes + deltaKeyBytes + deltaValBytes
            if (projected > MAX_STORAGE_BYTES_PER_NAMESPACE) {
                return false
            }
            bucket[cleanKey] = boundedValue
            return true
        }
    }

    fun storageRemove(namespace: String, key: String) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty() || cleanKey.length > MAX_STORAGE_KEY_LENGTH) return
        storageNamespaces[normalizeNamespace(namespace)]?.remove(cleanKey)
    }

    fun storageClear(namespace: String) {
        storageNamespaces.remove(normalizeNamespace(namespace))
    }

    internal fun storageByteUsage(namespace: String): Int {
        val bucket = storageNamespaces[normalizeNamespace(namespace)] ?: return 0
        synchronized(bucket) {
            return bucket.entries.sumOf { (k, v) -> k.length + v.length }
        }
    }

    private fun normalizeNamespace(raw: String): String {
        return raw.trim().ifBlank { "default" }.lowercase()
    }

    companion object {
        private const val DEFAULT_CHALLENGE_TIMEOUT_MS = 120_000L
        const val MAX_STORAGE_KEY_LENGTH = 128
        const val MAX_STORAGE_KEYS_PER_NAMESPACE = 128
        const val MAX_STORAGE_VALUE_LENGTH = 32 * 1024
        const val MAX_STORAGE_BYTES_PER_NAMESPACE = 512 * 1024

        val sharedInstance: MhubBrowserChallengeCoordinator by lazy {
            MhubBrowserChallengeCoordinator()
        }
    }
}
