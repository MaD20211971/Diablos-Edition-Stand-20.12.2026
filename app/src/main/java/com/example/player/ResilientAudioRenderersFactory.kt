package com.example.player

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * RenderersFactory mit fehlertolerantem AudioSink und umschaltbarem Video-Decoding
 * (Auto / Hardware / Software) für Live-IPTV-, HLS-, VOD- und Webradio-Streams.
 */
@OptIn(UnstableApi::class)
class ResilientRenderersFactory(
    context: Context,
    allowedVideoJoiningTimeMs: Long? = null,
    private val decoderMode: VideoDecoderMode = VideoDecoderSupport.effectiveMode()
) : DefaultRenderersFactory(context) {

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_OFF)
        setEnableDecoderFallback(decoderMode != VideoDecoderMode.HARDWARE)
        setMediaCodecSelector(buildMediaCodecSelector(decoderMode))
        if (allowedVideoJoiningTimeMs != null) {
            setAllowedVideoJoiningTimeMs(allowedVideoJoiningTimeMs)
        }
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val delegate = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return ResilientDiscontinuityAudioSink(delegate)
    }

    private fun buildMediaCodecSelector(mode: VideoDecoderMode): MediaCodecSelector {
        val defaultSelector = MediaCodecSelector.DEFAULT
        return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val available = defaultSelector.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )
            if (!mimeType.startsWith("video/", ignoreCase = true) || available.isEmpty()) {
                return@MediaCodecSelector available
            }
            when (mode) {
                VideoDecoderMode.SOFTWARE -> {
                    val softwareOnly = available.filter { info -> isSoftwareMediaCodec(info) }
                    if (softwareOnly.isNotEmpty()) {
                        softwareOnly
                    } else {
                        available
                    }
                }
                VideoDecoderMode.HARDWARE -> {
                    val hardwareFirst = available.sortedBy { info -> if (isSoftwareMediaCodec(info)) 1 else 0 }
                    hardwareFirst
                }
                VideoDecoderMode.AUTO -> available
            }
        }
    }

    private fun isSoftwareMediaCodec(info: MediaCodecInfo): Boolean {
        return info.softwareOnly ||
            !info.hardwareAccelerated ||
            VideoDecoderSupport.isSoftwareCodecName(info.name)
    }
}

/**
 * Gemeinsamer AnalyticsListener für alle 3 Player-Module: erfasst den aktiv genutzten
 * Video-Decoder und meldet Decoder-/MediaCodec-Fehler an [VideoDecoderSupport].
 */
@OptIn(UnstableApi::class)
class VideoDecoderDiagnosticsListener : AnalyticsListener {
    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long
    ) {
        VideoDecoderSupport.reportDecoderInitialized(decoderName)
    }

    override fun onVideoEnabled(
        eventTime: AnalyticsListener.EventTime,
        decoderCounters: DecoderCounters
    ) {
        // Active decoder name arrives via onVideoDecoderInitialized
    }

    override fun onRenderedFirstFrame(
        eventTime: AnalyticsListener.EventTime,
        output: Any,
        renderTimeMs: Long
    ) {
        VideoDecoderSupport.reportFirstVideoFrameRendered()
    }

    override fun onPlayerError(
        eventTime: AnalyticsListener.EventTime,
        error: PlaybackException
    ) {
        VideoDecoderSupport.reportPlaybackError(error)
    }
}

@OptIn(UnstableApi::class)
internal class ResilientDiscontinuityAudioSink(
    delegate: AudioSink
) : ForwardingAudioSink(delegate) {

    companion object {
        private const val TAG = "ResilientAudioSink"
        // DefaultAudioSink wirft UnexpectedDiscontinuityException ab 200 ms Abweichung;
        // 150 ms greift zuverlässig davor, ohne normale Frame-Abstände (10–64 ms) zu stören.
        private const val PROACTIVE_DISCONTINUITY_THRESHOLD_US = 150_000L
    }

    private var lastPresentationTimeUs: Long = C.TIME_UNSET

    override fun setListener(listener: AudioSink.Listener) {
        super.setListener(object : AudioSink.Listener by listener {
            override fun onAudioSinkError(audioSinkError: Exception) {
                if (audioSinkError is AudioSink.UnexpectedDiscontinuityException) {
                    Log.w(
                        TAG,
                        "Recovered from audio timestamp discontinuity: ${audioSinkError.message}"
                    )
                    return
                }
                listener.onAudioSinkError(audioSinkError)
            }
        })
    }

    override fun configure(
        inputFormat: Format,
        specifiedBufferSize: Int,
        outputChannels: IntArray?
    ) {
        lastPresentationTimeUs = C.TIME_UNSET
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleDiscontinuity() {
        lastPresentationTimeUs = C.TIME_UNSET
        super.handleDiscontinuity()
    }

    override fun flush() {
        lastPresentationTimeUs = C.TIME_UNSET
        super.flush()
    }

    override fun reset() {
        lastPresentationTimeUs = C.TIME_UNSET
        super.reset()
    }

    override fun release() {
        lastPresentationTimeUs = C.TIME_UNSET
        super.release()
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int
    ): Boolean {
        val prevPts = lastPresentationTimeUs
        if (prevPts != C.TIME_UNSET && presentationTimeUs != C.TIME_UNSET) {
            val deltaUs = abs(presentationTimeUs - prevPts)
            if (deltaUs > PROACTIVE_DISCONTINUITY_THRESHOLD_US) {
                Log.w(
                    TAG,
                    "Proactive audio resync on timestamp jump: prev=$prevPts, next=$presentationTimeUs (deltaUs=$deltaUs)"
                )
                super.handleDiscontinuity()
            }
        }

        val savedPosition = buffer.position()
        val handled = try {
            super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        } catch (discontinuity: AudioSink.UnexpectedDiscontinuityException) {
            Log.w(
                TAG,
                "Resyncing audio sink after UnexpectedDiscontinuityException: ${discontinuity.message}"
            )
            buffer.position(savedPosition)
            super.handleDiscontinuity()
            super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }

        if (handled && presentationTimeUs != C.TIME_UNSET) {
            lastPresentationTimeUs = presentationTimeUs
        }
        return handled
    }
}
