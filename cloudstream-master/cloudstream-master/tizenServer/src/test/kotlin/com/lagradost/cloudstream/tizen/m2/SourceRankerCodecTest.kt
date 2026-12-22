package com.lagradost.cloudstream.tizen.m2

import com.lagradost.cloudstream.tizen.playback.CodecCompatibility
import com.lagradost.cloudstream.tizen.playback.SourceRanker
import com.lagradost.cloudstream.tizen.playback.SourceRankingResult
import com.lagradost.cloudstream.tizen.providers.AudioTrack
import com.lagradost.cloudstream.tizen.providers.DrmType
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackSource
import com.lagradost.cloudstream.tizen.providers.SourceProvenance
import com.lagradost.cloudstream.tizen.providers.SubtitleSource
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceRankerCodecTest {

    private fun sampleSource(
        sourceId: String = "s1",
        container: MediaContainer = MediaContainer.MP4,
        videoCodec: String? = "h264",
        audioCodec: String? = "aac",
        width: Int? = 1920,
        height: Int? = 1080,
        bitrateBps: Long? = 8_000_000L,
        fps: Int? = 24,
        drm: DrmType = DrmType.NONE,
        isPersonalLibrary: Boolean = false,
        audioTracks: List<AudioTrack> = emptyList(),
        subtitles: List<SubtitleSource> = emptyList()
    ) = PlaybackSource(
        sourceId = sourceId,
        providerId = if (isPersonalLibrary) "jellyfin" else "opensources",
        url = "https://cdn.example.com/$sourceId.mp4",
        container = container,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        width = width,
        height = height,
        bitrateBps = bitrateBps,
        drm = drm,
        subtitles = subtitles,
        audioTracks = audioTracks,
        provenance = SourceProvenance(
            providerId = if (isPersonalLibrary) "jellyfin" else "opensources",
            providerName = if (isPersonalLibrary) "Jellyfin" else "OpenSources",
            sourceLabel = sourceId,
            isPersonalLibrary = isPersonalLibrary
        ),
        fps = fps
    )

    @Test
    fun `CodecCompatibility enforces 20TV_BASIC2 video and audio limits`() {
        assertTrue(CodecCompatibility.isVideoCodecSupported("h264"))
        assertTrue(CodecCompatibility.isVideoCodecSupported("avc1.640028"))
        assertTrue(CodecCompatibility.isVideoCodecSupported("hevc"))
        assertTrue(CodecCompatibility.isVideoCodecSupported("hvc1.1.6.L120.90"))
        assertTrue(CodecCompatibility.isVideoCodecSupported("hev1"))

        assertFalse(CodecCompatibility.isVideoCodecSupported("av1"))
        assertFalse(CodecCompatibility.isVideoCodecSupported("av01.0.04M.08"))
        assertFalse(CodecCompatibility.isVideoCodecSupported("dvh1.05.06"))
        assertFalse(CodecCompatibility.isVideoCodecSupported("dvhe"))
        assertFalse(CodecCompatibility.isVideoCodecSupported("dolbyvision"))
        assertFalse(CodecCompatibility.isVideoCodecSupported("avc1.640033, mp4a.40.2"))

        assertTrue(CodecCompatibility.isAudioCodecSupported("aac"))
        assertTrue(CodecCompatibility.isAudioCodecSupported("mp4a.40.2"))
        assertTrue(CodecCompatibility.isAudioCodecSupported("ac3"))
        assertTrue(CodecCompatibility.isAudioCodecSupported("eac3"))
        assertTrue(CodecCompatibility.isAudioCodecSupported("ec-3"))
        assertTrue(CodecCompatibility.isAudioCodecSupported("ac4"))
        assertTrue(CodecCompatibility.isAudioCodecSupported("opus"))

        assertFalse(CodecCompatibility.isAudioCodecSupported("dts"))
        assertFalse(CodecCompatibility.isAudioCodecSupported("dca"))
        assertFalse(CodecCompatibility.isAudioCodecSupported("dtshd"))
        assertFalse(CodecCompatibility.isAudioCodecSupported("dts-hd"))
    }

    @Test
    fun `SourceRanker filters out 4K, high bitrate, high fps, AV1, Dolby Vision, and DTS-only sources`() {
        val tooWide = sampleSource("4k", width = 3840, height = 2160)
        val tooHighBitrate = sampleSource("high-bitrate", bitrateBps = 25_000_000L)
        val tooHighFps = sampleSource("120fps", fps = 120)
        val av1 = sampleSource("av1", videoCodec = "av01.0.08M.08")
        val dolbyVision = sampleSource("dv", videoCodec = "dvh1.05.06")
        val dtsOnly = sampleSource(
            "dts-only",
            audioCodec = "dts",
            audioTracks = listOf(AudioTrack("1", "en", "English DTS", "dts", 6))
        )
        val compatible = sampleSource("valid-1080p", videoCodec = "avc1.640028", audioCodec = "aac")

        val result = SourceRanker.rank(
            listOf(tooWide, tooHighBitrate, tooHighFps, av1, dolbyVision, dtsOnly, compatible),
            PlaybackContext()
        )
        assertTrue(result is SourceRankingResult.Playable)
        assertEquals("valid-1080p", result.selected.sourceId)
        assertTrue(result.alternatives.isEmpty())
    }

    @Test
    fun `SourceRanker strips DTS audio tracks when compatible audio track exists`() {
        val mixedAudio = sampleSource(
            "mixed",
            audioCodec = "dts",
            audioTracks = listOf(
                AudioTrack("1", "en", "English DTS-HD", "dtshd", 8),
                AudioTrack("2", "en", "English EAC3", "ec-3", 6),
                AudioTrack("3", "es", "Spanish AAC", "aac", 2)
            )
        )

        val result = SourceRanker.rank(listOf(mixedAudio), PlaybackContext())
        assertTrue(result is SourceRankingResult.Playable)
        assertEquals(2, result.selected.audioTracks.size)
        assertTrue(result.selected.audioTracks.none { it.codec!!.contains("dts") })
        assertEquals("ec-3", result.selected.audioCodec)
    }

    @Test
    fun `SourceRanker handles DRM rejection and EXTERNAL_APP_ONLY boundary`() {
        val widevine = sampleSource("wv", drm = DrmType.WIDEVINE)
        val playready = sampleSource("pr", drm = DrmType.PLAYREADY)

        val drmOnlyResult = SourceRanker.rank(listOf(widevine, playready))
        assertTrue(drmOnlyResult is SourceRankingResult.Incompatible)
        assertEquals("UNSUPPORTED_DRM", drmOnlyResult.code)

        val external = sampleSource("ext", drm = DrmType.EXTERNAL_APP_ONLY).copy(
            externalActionLabel = "Watch in External App",
            externalAppId = "org.example.app"
        )
        val extResult = SourceRanker.rank(listOf(widevine, external))
        assertTrue(extResult is SourceRankingResult.ExternalAppOnly)
        assertEquals("Watch in External App", extResult.externalActionLabel)
        assertEquals("org.example.app", extResult.externalAppId)

        // Compatible playable source takes priority over EXTERNAL_APP_ONLY
        val playable = sampleSource("direct")
        val combinedResult = SourceRanker.rank(listOf(external, playable))
        assertTrue(combinedResult is SourceRankingResult.Playable)
        assertEquals("direct", combinedResult.selected.sourceId)
    }

    @Test
    fun `SourceRanker prioritizes personal library and compatible 1080p MP4 or HLS`() {
        val open720 = sampleSource("open-720", height = 720, width = 1280, isPersonalLibrary = false)
        val open1080 = sampleSource("open-1080", height = 1080, width = 1920, isPersonalLibrary = false)
        val jellyfin1080 = sampleSource("jf-1080", height = 1080, width = 1920, isPersonalLibrary = true)

        val result = SourceRanker.rank(listOf(open720, open1080, jellyfin1080))
        assertTrue(result is SourceRankingResult.Playable)
        assertEquals("jf-1080", result.selected.sourceId)
        assertEquals(listOf("open-1080", "open-720"), result.alternatives.map { it.sourceId })
    }
}
