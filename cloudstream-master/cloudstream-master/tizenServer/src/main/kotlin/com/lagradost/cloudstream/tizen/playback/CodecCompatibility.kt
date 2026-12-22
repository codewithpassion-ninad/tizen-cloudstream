package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.providers.AudioTrack
import com.lagradost.cloudstream.tizen.providers.DrmType
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackSource

data class CompatibilityCheckResult(
    val compatible: Boolean,
    val isExternalAppOnly: Boolean = false,
    val reasonCode: String? = null,
    val reason: String? = null,
    val supportedAudioTracks: List<AudioTrack> = emptyList()
)

object CodecCompatibility {
    const val MAX_WIDTH = 1920
    const val MAX_HEIGHT = 1080
    const val MAX_BITRATE_BPS = 20_000_000L
    const val MAX_FPS = 60
    const val MAX_H264_LEVEL = 41
    const val MAX_HEVC_LEVEL_30X = 123
    const val MAX_HEVC_LEVEL_10X = 41

    private val AVC_CODEC_LEVEL_REGEX = Regex("""^avc[13]\.[0-9a-fA-F]{4}([0-9a-fA-F]{2})$""")
    private val HEVC_CODEC_LEVEL_REGEX = Regex("""^(?:hvc1|hev1)\..*\.[lh](\d+)(?:\..*|$)""", RegexOption.IGNORE_CASE)

    private val nonFeatureAssetTypes = setOf(
        "TRAILER",
        "TEASER",
        "CLIP",
        "UNKNOWN",
        "PROMO",
        "PREVIEW"
    )

    private val blockedVideoPrefixes = listOf(
        "av1",
        "av01",
        "dvh1",
        "dvhe",
        "dolbyvision",
        "dolby-vision",
        "dv"
    )

    private val allowedVideoPrefixes = listOf(
        "h264",
        "avc1",
        "avc3",
        "avc",
        "hevc",
        "h265",
        "hvc1",
        "hev1",
        "vp9",
        "vp09",
        "mpeg4",
        "mp4v",
        "mpeg2"
    )

    private val blockedAudioPrefixes = listOf(
        "dts",
        "dca",
        "dtshd",
        "dts-hd",
        "dts_hd",
        "dtsx",
        "dts-x",
        "dtse",
        "dtsma",
        "truehd",
        "true-hd",
        "mlp"
    )

    private val allowedAudioPrefixes = listOf(
        "aac",
        "mp4a",
        "he-aac",
        "heaac",
        "ac3",
        "ac-3",
        "eac3",
        "ec-3",
        "ac4",
        "ac-4",
        "mp3",
        "mp2",
        "opus",
        "lpcm",
        "pcm"
    )

    fun normalizeCodecFamily(codec: String?): String? {
        val raw = codec?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val base = raw.substringBefore('.').substringBefore(',').trim()
        return when {
            base in setOf("h264", "avc", "avc1", "avc3", "x264") -> "h264"
            base in setOf("hevc", "h265", "hvc1", "hev1", "x265") -> "hevc"
            base in setOf("av1", "av01") -> "av1"
            base in setOf("dvh1", "dvhe", "dolbyvision", "dolby-vision", "dv") -> "dolbyvision"
            base in setOf("vp9", "vp09") -> "vp9"
            base in setOf("mpeg4", "mp4v") -> "mpeg4"
            base.startsWith("dts") || base == "dca" -> "dts"
            base.startsWith("truehd") || base == "true-hd" || base == "mlp" -> "truehd"
            base.startsWith("mp4a") || base == "aac" || base == "he-aac" || base == "heaac" -> "aac"
            base == "ac3" || base == "ac-3" -> "ac3"
            base == "eac3" || base == "ec-3" -> "eac3"
            base == "ac4" || base == "ac-4" -> "ac4"
            base.startsWith("pcm") || base == "lpcm" -> "lpcm"
            else -> base
        }
    }

    fun isFeatureAssetType(assetType: String?): Boolean {
        if (assetType.isNullOrBlank()) return true
        val normalized = assetType.trim().uppercase()
        return normalized !in nonFeatureAssetTypes
    }

    fun isVideoRangeSupported(videoRange: String?): Boolean {
        if (videoRange.isNullOrBlank()) return true
        val normalized = videoRange.trim().lowercase()
        if (normalized == "dv" ||
            normalized.contains("dovi") ||
            normalized.contains("dolby") ||
            normalized == "hdr10+" ||
            normalized == "hdr10plus" ||
            normalized == "hdr10_plus" ||
            normalized == "hdr10-plus"
        ) {
            return false
        }
        return true
    }

    fun isVideoLevelSupported(videoCodec: String?, videoLevel: Int?): Boolean {
        val raw = videoCodec?.trim()?.lowercase().orEmpty()
        val primaryCodec = raw.substringBefore(',').trim()
        val family = normalizeCodecFamily(raw)

        // 1. Check embedded level in codec string (e.g., avc1.640029, hvc1.1.6.L123.B0)
        if (primaryCodec.isNotEmpty()) {
            val avcMatch = AVC_CODEC_LEVEL_REGEX.matchEntire(primaryCodec)
            if (avcMatch != null) {
                val levelByte = avcMatch.groupValues[1].toIntOrNull(16)
                if (levelByte != null && levelByte > MAX_H264_LEVEL) {
                    return false
                }
            }
            val hevcMatch = HEVC_CODEC_LEVEL_REGEX.matchEntire(primaryCodec)
            if (hevcMatch != null) {
                val hevcLevel = hevcMatch.groupValues[1].toIntOrNull()
                if (hevcLevel != null && hevcLevel > MAX_HEVC_LEVEL_30X) {
                    return false
                }
            }
        }

        // 2. Check explicit numeric videoLevel if provided and positive
        if (videoLevel != null && videoLevel > 0) {
            return when (family) {
                "h264" -> videoLevel <= MAX_H264_LEVEL
                "hevc" -> if (videoLevel >= 60) {
                    videoLevel <= MAX_HEVC_LEVEL_30X
                } else {
                    videoLevel <= MAX_HEVC_LEVEL_10X
                }
                else -> if (videoLevel >= 60) {
                    videoLevel <= MAX_HEVC_LEVEL_30X
                } else {
                    videoLevel <= MAX_H264_LEVEL
                }
            }
        }

        return true
    }

    fun isVideoCodecSupported(
        codec: String?,
        requestedSupportedCodecs: Collection<String> = emptyList()
    ): Boolean {
        if (codec.isNullOrBlank()) return true
        val raw = codec.trim().lowercase()
        val base = raw.substringBefore('.').substringBefore(',').trim()

        if (blockedVideoPrefixes.any { base == it || raw.startsWith("$it.") || raw.startsWith("$it-") }) {
            return false
        }

        val isHardwareAllowed = allowedVideoPrefixes.any {
            base == it || base.startsWith(it)
        }
        if (!isHardwareAllowed) return false

        if (!isVideoLevelSupported(raw, null)) {
            return false
        }

        if (requestedSupportedCodecs.isEmpty()) return true

        val candidateFamily = normalizeCodecFamily(raw) ?: return false
        val normalizedRequested = requestedSupportedCodecs.mapNotNull(::normalizeCodecFamily).toSet()
        return candidateFamily in normalizedRequested
    }

    fun isAudioCodecSupported(codec: String?): Boolean {
        if (codec.isNullOrBlank()) return true
        val raw = codec.trim().lowercase()
        val base = raw.substringBefore('.').substringBefore(',').trim()

        if (blockedAudioPrefixes.any {
                base == it || base.startsWith("dts") || base.startsWith("truehd") || raw.contains("truehd")
            }
        ) {
            return false
        }

        return allowedAudioPrefixes.any { base == it || base.startsWith(it) }
    }

    fun filterSupportedAudioTracks(tracks: List<AudioTrack>): List<AudioTrack> =
        tracks.filter { isAudioCodecSupported(it.codec) }

    fun checkSource(
        source: PlaybackSource,
        context: PlaybackContext = PlaybackContext()
    ): CompatibilityCheckResult {
        when (source.drm) {
            DrmType.EXTERNAL_APP_ONLY -> {
                return CompatibilityCheckResult(
                    compatible = false,
                    isExternalAppOnly = true,
                    reasonCode = "EXTERNAL_APP_ONLY",
                    reason = "Source requires playback in an external app"
                )
            }
            DrmType.WIDEVINE, DrmType.PLAYREADY -> {
                return CompatibilityCheckResult(
                    compatible = false,
                    reasonCode = "UNSUPPORTED_DRM",
                    reason = "Unsupported DRM type: ${source.drm.name}"
                )
            }
            DrmType.NONE -> Unit
        }

        if (!isFeatureAssetType(source.assetType)) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "NON_FEATURE_ASSET",
                reason = "Asset type '${source.assetType}' is not playable as a feature title on 20TV_BASIC2"
            )
        }

        val effectiveMaxWidth = context.maxWidth.coerceIn(1, MAX_WIDTH)
        val effectiveMaxHeight = context.maxHeight.coerceIn(1, MAX_HEIGHT)
        val effectiveMaxBitrate = context.maxBitrateBps.coerceIn(1L, MAX_BITRATE_BPS)

        if (source.width != null && source.width > effectiveMaxWidth) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "EXCEEDS_RESOLUTION",
                reason = "Video width ${source.width} exceeds your Samsung 20TV_BASIC2 limit ($effectiveMaxWidth)"
            )
        }
        if (source.height != null && source.height > effectiveMaxHeight) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "EXCEEDS_RESOLUTION",
                reason = "Video height ${source.height} exceeds your Samsung 20TV_BASIC2 limit ($effectiveMaxHeight)"
            )
        }
        if (source.fps != null && source.fps > MAX_FPS) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "EXCEEDS_FPS",
                reason = "Video frame rate ${source.fps}fps exceeds 20TV_BASIC2 limit (${MAX_FPS}fps)"
            )
        }
        if (source.bitrateBps != null && source.bitrateBps > effectiveMaxBitrate) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "EXCEEDS_BITRATE",
                reason = "Video bitrate ${source.bitrateBps} bps exceeds 20TV_BASIC2 limit ($effectiveMaxBitrate bps)"
            )
        }

        if (!isVideoRangeSupported(source.videoRange)) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "UNSUPPORTED_VIDEO_RANGE",
                reason = "Video dynamic range '${source.videoRange}' is unsupported on 20TV_BASIC2"
            )
        }

        if (!isVideoCodecSupported(source.videoCodec, context.supportedCodecs)) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = if (!isVideoLevelSupported(source.videoCodec, null)) {
                    "EXCEEDS_VIDEO_LEVEL"
                } else {
                    "UNSUPPORTED_VIDEO_CODEC"
                },
                reason = if (!isVideoLevelSupported(source.videoCodec, null)) {
                    "Video codec '${source.videoCodec}' exceeds H.264/HEVC Level 4.1 on 20TV_BASIC2"
                } else {
                    "Unsupported video codec '${source.videoCodec}' on 20TV_BASIC2"
                }
            )
        }

        if (!isVideoLevelSupported(source.videoCodec, source.videoLevel)) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "EXCEEDS_VIDEO_LEVEL",
                reason = "Video level ${source.videoLevel} (${source.videoCodec ?: "unknown"}) exceeds Level 4.1 on 20TV_BASIC2"
            )
        }

        if (source.audioTracks.isNotEmpty()) {
            val supportedTracks = filterSupportedAudioTracks(source.audioTracks)
            if (supportedTracks.isEmpty()) {
                return CompatibilityCheckResult(
                    compatible = false,
                    reasonCode = "UNSUPPORTED_AUDIO_CODEC",
                    reason = "No compatible audio tracks (DTS/TrueHD is unsupported on 20TV_BASIC2)"
                )
            }
            return CompatibilityCheckResult(
                compatible = true,
                supportedAudioTracks = supportedTracks
            )
        }

        if (!isAudioCodecSupported(source.audioCodec)) {
            return CompatibilityCheckResult(
                compatible = false,
                reasonCode = "UNSUPPORTED_AUDIO_CODEC",
                reason = "Unsupported audio codec '${source.audioCodec}' on 20TV_BASIC2"
            )
        }

        return CompatibilityCheckResult(compatible = true)
    }
}
