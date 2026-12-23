package com.example.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class SubtitleTrack(
    val url: String,
    val label: String,
    val language: String = "",
    val mimeType: String? = null,
    val isForced: Boolean = false
)

@Immutable
data class BrowserChallengeRequest(
    val challengeId: String,
    val url: String,
    val title: String,
    val subtitle: String,
    val headers: Map<String, String> = emptyMap(),
    val userAgent: String? = null
)

@Immutable
data class BrowserChallengeResult(
    val completed: Boolean,
    val capturedMediaUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val finalPageUrl: String? = null,
    val cookies: String? = null,
    val cancelled: Boolean = false
)
