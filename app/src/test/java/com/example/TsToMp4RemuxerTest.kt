package com.example

import com.example.data.media.TsToMp4Remuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TsToMp4RemuxerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `ensureMp4FileName normalizes ts and other extensions to mp4`() {
        assertEquals("Das_Erste_20261129.mp4", TsToMp4Remuxer.ensureMp4FileName("Das_Erste_20261129.ts"))
        assertEquals("ZDF_HD.mp4", TsToMp4Remuxer.ensureMp4FileName("ZDF_HD.TS"))
        assertEquals("RTL.mp4", TsToMp4Remuxer.ensureMp4FileName("RTL.m2ts"))
        assertEquals("ARTE.mp4", TsToMp4Remuxer.ensureMp4FileName("ARTE.mp4"))
        assertEquals("LiveStream.mp4", TsToMp4Remuxer.ensureMp4FileName("LiveStream"))
    }

    @Test
    fun `remuxToMp4File converts real MPEG-TS H264 and AAC stream into genuine ISO BMFF MP4`() {
        val tsFile = tempFolder.newFile("capture.ts")
        val mp4File = File(tempFolder.root, "output.mp4")

        val syntheticTsBytes = buildValidH264AacMpegTsStream()
        tsFile.writeBytes(syntheticTsBytes)

        assertTrue("Input should be detected as MPEG-TS", TsToMp4Remuxer.isLikelyMpegTs(tsFile))
        assertFalse("Input should NOT be detected as ISO MP4", TsToMp4Remuxer.isAlreadyIsoMp4(tsFile))

        val outcome = TsToMp4Remuxer.remuxToMp4File(
            inputFile = tsFile,
            outputMp4File = mp4File,
            allowFallbackCopy = false
        )

        assertTrue("Expected RemuxedToMp4 but got $outcome", outcome is TsToMp4Remuxer.RemuxOutcome.RemuxedToMp4)
        val remuxed = outcome as TsToMp4Remuxer.RemuxOutcome.RemuxedToMp4
        assertTrue("Expected at least 1 video sample, got ${remuxed.videoSamples}", remuxed.videoSamples >= 1)
        assertTrue("Expected at least 1 audio sample, got ${remuxed.audioSamples}", remuxed.audioSamples >= 1)
        assertTrue("Output must exist and be non-empty", mp4File.exists() && mp4File.length() > 64L)
        assertTrue("Output must start with valid ISO BMFF ftyp header", TsToMp4Remuxer.isAlreadyIsoMp4(mp4File))
        assertFalse("Output must NOT be a raw MPEG-TS stream", TsToMp4Remuxer.isLikelyMpegTs(mp4File))

        val mp4Bytes = mp4File.readBytes()
        assertTrue("MP4 must contain ftyp box", containsAscii(mp4Bytes, "ftyp"))
        assertTrue("MP4 must contain moov box", containsAscii(mp4Bytes, "moov"))
        assertTrue("MP4 must contain mdat box", containsAscii(mp4Bytes, "mdat"))
        assertTrue("MP4 must contain avc1 video track box", containsAscii(mp4Bytes, "avc1"))
        assertTrue("MP4 must contain mp4a audio track box", containsAscii(mp4Bytes, "mp4a"))
    }

    @Test
    fun `remuxToMp4File fast-copies input that is already ISO BMFF MP4`() {
        val inputMp4 = tempFolder.newFile("already.mp4")
        val outputMp4 = File(tempFolder.root, "copied.mp4")

        val minimalFtyp = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x02, 0x00,
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '1'.code.toByte()
        )
        inputMp4.writeBytes(minimalFtyp)

        val outcome = TsToMp4Remuxer.remuxToMp4File(inputMp4, outputMp4, allowFallbackCopy = false)
        assertTrue("Expected AlreadyMp4Copied, got $outcome", outcome is TsToMp4Remuxer.RemuxOutcome.AlreadyMp4Copied)
        assertTrue(TsToMp4Remuxer.isAlreadyIsoMp4(outputMp4))
        assertEquals(minimalFtyp.size.toLong(), outputMp4.length())
    }

    private fun containsAscii(haystack: ByteArray, needle: String): Boolean {
        val target = needle.toByteArray(StandardCharsets.US_ASCII)
        if (target.isEmpty() || haystack.size < target.size) return false
        outer@ for (i in 0..(haystack.size - target.size)) {
            for (j in target.indices) {
                if (haystack[i + j] != target[j]) continue@outer
            }
            return true
        }
        return false
    }

    /**
     * Synthesizes a valid 188-byte-aligned MPEG-TS byte stream with PAT, PMT,
     * H.264 video (PID 0x0100, stream type 0x1B), and AAC-LC ADTS audio (PID 0x0101, stream type 0x0F).
     */
    private fun buildValidH264AacMpegTsStream(): ByteArray {
        val out = ByteArrayOutputStream()
        val cc = HashMap<Int, Int>()

        // 1. PAT (PID 0x0000 -> Program 1 at PMT PID 0x1000)
        out.write(buildPatPacket(nextCc(cc, 0x0000)))
        // 2. PMT (PID 0x1000 -> Video H.264 PID 0x0100, Audio AAC ADTS PID 0x0101)
        out.write(buildPmtPacket(nextCc(cc, 0x1000)))

        // Valid H.264 Baseline Profile 16x16 SPS + PPS + IDR slice
        val aud = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x09, 0xF0.toByte())
        val sps = byteArrayOf(
            0x00, 0x00, 0x00, 0x01,
            0x67, 0x42, 0xC0.toByte(), 0x0A, 0xD9.toByte(), 0x01, 0x41, 0xFB.toByte(),
            0x01, 0x10, 0x00, 0x00, 0x03, 0x00, 0x10, 0x00,
            0x00, 0x03, 0x03, 0x20, 0xF1.toByte(), 0x42, 0x99.toByte(), 0x60
        )
        val pps = byteArrayOf(
            0x00, 0x00, 0x00, 0x01,
            0x68, 0xCB.toByte(), 0x8C.toByte(), 0xB2.toByte()
        )
        val idrSlice = byteArrayOf(
            0x00, 0x00, 0x00, 0x01,
            0x65, 0x88.toByte(), 0x84.toByte(), 0x00, 0x33, 0xFF.toByte()
        )

        val videoFrame = aud + sps + pps + idrSlice
        // Emit 4 video frames spaced by 40ms (3600 ticks @ 90kHz) so TsExtractor flushes multiple AUs
        for (i in 0 until 4) {
            val pts90k = 90_000L + i * 3_600L
            val pes = buildPesPacket(streamId = 0xE0, pts90k = pts90k, payload = videoFrame)
            writePesAsTsPackets(out, pid = 0x0100, pes = pes, ccMap = cc)
        }

        // Valid 7-byte ADTS header (MPEG-4, AAC-LC, 48kHz idx=3, 2 channels) + 8-byte silent raw AAC block
        val aacPayload = byteArrayOf(0x21, 0x10, 0x04, 0x60, 0x8C.toByte(), 0x1C, 0x00, 0x00)
        val adtsFrame = buildAdtsFrame(aacPayload)
        for (i in 0 until 5) {
            val pts90k = 90_000L + i * 1_920L
            val pes = buildPesPacket(streamId = 0xC0, pts90k = pts90k, payload = adtsFrame)
            writePesAsTsPackets(out, pid = 0x0101, pes = pes, ccMap = cc)
        }

        return out.toByteArray()
    }

    private fun buildAdtsFrame(rawAacBlock: ByteArray): ByteArray {
        val frameLength = 7 + rawAacBlock.size
        // profile=1 (AAC-LC -> 2-1=1), samplingFreqIdx=3 (48000 Hz), channelConfig=2 (stereo)
        val header = ByteArray(7)
        header[0] = 0xFF.toByte()
        header[1] = 0xF1.toByte() // MPEG-4, Layer 0, no CRC
        header[2] = ((1 shl 6) or (3 shl 2) or (2 shr 2)).toByte()
        header[3] = (((2 and 0x03) shl 6) or ((frameLength shr 11) and 0x03)).toByte()
        header[4] = ((frameLength shr 3) and 0xFF).toByte()
        header[5] = (((frameLength and 0x07) shl 5) or 0x1F).toByte()
        header[6] = 0xFC.toByte()
        return header + rawAacBlock
    }

    private fun buildPatPacket(cc: Int): ByteArray {
        val sectionNoCrc = byteArrayOf(
            0x00, // table_id = PAT
            0xB0.toByte(), 0x0D, // section_syntax_indicator=1, section_length=13
            0x00, 0x01, // transport_stream_id = 1
            0xC1.toByte(), // version=0, current_next=1
            0x00, // section_number
            0x00, // last_section_number
            0x00, 0x01, // program_number = 1
            0xF0.toByte(), 0x00 // reserved(3)=111 + PMT PID 0x1000
        )
        val crc = mpeg2Crc32(sectionNoCrc)
        val payload = byteArrayOf(0x00) + sectionNoCrc + intToBigEndianBytes(crc)
        return buildPsiTsPacket(pid = 0x0000, cc = cc, payload = payload)
    }

    private fun buildPmtPacket(cc: Int): ByteArray {
        val sectionNoCrc = byteArrayOf(
            0x02, // table_id = PMT
            0xB0.toByte(), 0x17, // section_length = 23 (9 header + 5 video + 5 audio + 4 crc)
            0x00, 0x01, // program_number = 1
            0xC1.toByte(), // version=0, current_next=1
            0x00, // section_number
            0x00, // last_section_number
            0xE1.toByte(), 0x00, // PCR_PID = 0x0100
            0xF0.toByte(), 0x00, // program_info_length = 0
            // Stream 1: H.264 (0x1B) on PID 0x0100
            0x1B,
            0xE1.toByte(), 0x00,
            0xF0.toByte(), 0x00,
            // Stream 2: AAC ADTS (0x0F) on PID 0x0101
            0x0F,
            0xE1.toByte(), 0x01,
            0xF0.toByte(), 0x00
        )
        val crc = mpeg2Crc32(sectionNoCrc)
        val payload = byteArrayOf(0x00) + sectionNoCrc + intToBigEndianBytes(crc)
        return buildPsiTsPacket(pid = 0x1000, cc = cc, payload = payload)
    }

    private fun buildPsiTsPacket(pid: Int, cc: Int, payload: ByteArray): ByteArray {
        val pkt = ByteArray(188) { 0xFF.toByte() }
        pkt[0] = 0x47
        pkt[1] = (0x40 or ((pid shr 8) and 0x1F)).toByte() // PUSI = 1
        pkt[2] = (pid and 0xFF).toByte()
        pkt[3] = (0x10 or (cc and 0x0F)).toByte() // payload only
        System.arraycopy(payload, 0, pkt, 4, payload.size)
        return pkt
    }

    private fun buildPesPacket(streamId: Int, pts90k: Long, payload: ByteArray): ByteArray {
        val header = ByteArray(14)
        header[0] = 0x00
        header[1] = 0x00
        header[2] = 0x01
        header[3] = streamId.toByte()
        val pesPacketLength = if (streamId == 0xE0) 0 else (8 + payload.size)
        header[4] = ((pesPacketLength shr 8) and 0xFF).toByte()
        header[5] = (pesPacketLength and 0xFF).toByte()
        header[6] = 0x80.toByte()
        header[7] = 0x80.toByte() // PTS present
        header[8] = 0x05 // PES header data length = 5 bytes (PTS)
        header[9] = (0x21 or (((pts90k shr 30) and 0x07).toInt() shl 1)).toByte()
        header[10] = ((pts90k shr 22) and 0xFF).toByte()
        header[11] = (0x01 or (((pts90k shr 15) and 0x7F).toInt() shl 1)).toByte()
        header[12] = ((pts90k shr 7) and 0xFF).toByte()
        header[13] = (0x01 or ((pts90k and 0x7F).toInt() shl 1)).toByte()
        return header + payload
    }

    private fun writePesAsTsPackets(
        out: ByteArrayOutputStream,
        pid: Int,
        pes: ByteArray,
        ccMap: MutableMap<Int, Int>
    ) {
        var offset = 0
        var first = true
        while (offset < pes.size) {
            val remaining = pes.size - offset
            val pkt = ByteArray(188) { 0xFF.toByte() }
            pkt[0] = 0x47
            pkt[1] = ((if (first) 0x40 else 0x00) or ((pid shr 8) and 0x1F)).toByte()
            pkt[2] = (pid and 0xFF).toByte()
            val cc = nextCc(ccMap, pid)

            if (remaining >= 184) {
                pkt[3] = (0x10 or (cc and 0x0F)).toByte()
                System.arraycopy(pes, offset, pkt, 4, 184)
                offset += 184
            } else {
                val stuffingTotal = 184 - remaining
                pkt[3] = (0x30 or (cc and 0x0F)).toByte() // adaptation + payload
                val adaptLen = stuffingTotal - 1
                pkt[4] = adaptLen.toByte()
                if (adaptLen > 0) {
                    pkt[5] = 0x00 // adaptation flags
                }
                System.arraycopy(pes, offset, pkt, 4 + stuffingTotal, remaining)
                offset += remaining
            }
            out.write(pkt)
            first = false
        }
    }

    private fun nextCc(ccMap: MutableMap<Int, Int>, pid: Int): Int {
        val current = ccMap[pid] ?: 0
        ccMap[pid] = (current + 1) and 0x0F
        return current
    }

    private fun mpeg2Crc32(data: ByteArray): Int {
        var crc = 0xFFFFFFFF.toInt()
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 24)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x80000000.toInt()) != 0) {
                    (crc shl 1) xor 0x04C11DB7
                } else {
                    crc shl 1
                }
            }
        }
        return crc
    }

    private fun intToBigEndianBytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )
}
