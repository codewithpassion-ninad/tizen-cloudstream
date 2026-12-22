package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackSource

sealed class SourceRankingResult {
    data class Playable(
        val selected: PlaybackSource,
        val alternatives: List<PlaybackSource>,
        val ranked: List<PlaybackSource>,
        val ffmpegPlans: Map<String, FfmpegPlan> = emptyMap(),
        val requiresFfmpeg: Boolean = ffmpegPlans[selected.sourceId]?.requiresFfmpeg == true,
        val remuxContainer: String? = ffmpegPlans[selected.sourceId]?.remuxContainer?.name,
        val transcodeAudioTo: String? = ffmpegPlans[selected.sourceId]?.transcodeAudioTo
    ) : SourceRankingResult()

    data class ExternalAppOnly(
        val source: PlaybackSource,
        val externalActionLabel: String,
        val externalAppId: String? = null
    ) : SourceRankingResult()

    data class Incompatible(
        val code: String,
        val message: String,
        val rejectedReasons: List<String> = emptyList()
    ) : SourceRankingResult()
}

object SourceRanker {
    private const val DIRECT_PLAY_BONUS = 5_000L

    fun rank(
        sources: List<PlaybackSource>,
        context: PlaybackContext = PlaybackContext(),
        ffmpegAvailable: Boolean = false,
        enableFfmpegRemux: Boolean = false,
        enableFfmpegAudioTranscode: Boolean = false
    ): SourceRankingResult {
        if (sources.isEmpty()) {
            return SourceRankingResult.Incompatible(
                code = "NO_SOURCES",
                message = "No playback sources available"
            )
        }

        val compatible = mutableListOf<PlaybackSource>()
        val externalAppSources = mutableListOf<PlaybackSource>()
        val rejected = mutableListOf<CompatibilityCheckResult>()
        val ffmpegPlans = LinkedHashMap<String, FfmpegPlan>()

        for (source in sources) {
            val check = CodecCompatibility.checkSource(source, context)
            when {
                check.compatible -> {
                    val sanitizedAudioTracks = if (source.audioTracks.isNotEmpty()) {
                        check.supportedAudioTracks
                    } else {
                        emptyList()
                    }
                    val effectiveAudioCodec = if (!CodecCompatibility.isAudioCodecSupported(source.audioCodec)) {
                        sanitizedAudioTracks.firstOrNull()?.codec ?: source.audioCodec
                    } else {
                        source.audioCodec
                    }
                    if (ffmpegAvailable && enableFfmpegRemux && isRemuxCandidateContainer(source.container)) {
                        val needsAudioTranscode = enableFfmpegAudioTranscode &&
                            !CodecCompatibility.isAudioCodecSupported(source.audioCodec)
                        ffmpegPlans[source.sourceId] = FfmpegPlan(
                            remuxContainer = MediaContainer.MP4,
                            transcodeAudioTo = if (needsAudioTranscode) "aac" else null
                        )
                    }
                    compatible += source.copy(
                        audioCodec = effectiveAudioCodec,
                        audioTracks = sanitizedAudioTracks
                    )
                }
                check.isExternalAppOnly -> {
                    externalAppSources += source
                }
                check.reasonCode == "UNSUPPORTED_AUDIO_CODEC" &&
                    ffmpegAvailable &&
                    enableFfmpegAudioTranscode &&
                    isPipeableProgressiveContainer(source.container) -> {
                    ffmpegPlans[source.sourceId] = FfmpegPlan(
                        remuxContainer = MediaContainer.MP4,
                        transcodeAudioTo = "aac"
                    )
                    compatible += source
                }
                else -> {
                    rejected += check
                }
            }
        }

        if (compatible.isNotEmpty()) {
            val sorted = compatible.sortedByDescending {
                scoreSource(it, context, requiresFfmpeg = ffmpegPlans[it.sourceId]?.requiresFfmpeg == true)
            }
            val selected = sorted.first()
            return SourceRankingResult.Playable(
                selected = selected,
                alternatives = sorted.drop(1),
                ranked = sorted,
                ffmpegPlans = ffmpegPlans
            )
        }

        if (externalAppSources.isNotEmpty()) {
            val ext = externalAppSources.first()
            return SourceRankingResult.ExternalAppOnly(
                source = ext,
                externalActionLabel = ext.externalActionLabel?.takeIf { it.isNotBlank() }
                    ?: "Open in ${ext.provenance.providerName}",
                externalAppId = ext.externalAppId
            )
        }

        val primary = rejected.firstOrNull()
        val reasons = rejected.mapNotNull { it.reason }.distinct()
        return SourceRankingResult.Incompatible(
            code = primary?.reasonCode ?: "INCOMPATIBLE_SOURCE",
            message = primary?.reason
                ?: "No sources are compatible with your Samsung 20TV_BASIC2 TV (1080p, 60fps, 20 Mbps, H.264/HEVC L4.1, no AV1/DoVi/DTS)",
            rejectedReasons = reasons
        )
    }

    private fun isRemuxCandidateContainer(container: MediaContainer): Boolean =
        container == MediaContainer.MKV || container == MediaContainer.TS

    private fun isPipeableProgressiveContainer(container: MediaContainer): Boolean =
        container == MediaContainer.MP4 || container == MediaContainer.MKV || container == MediaContainer.TS

    private fun scoreSource(
        source: PlaybackSource,
        context: PlaybackContext,
        requiresFfmpeg: Boolean = false
    ): Long {
        var score = 0L

        if (!requiresFfmpeg) {
            score += DIRECT_PLAY_BONUS
        }

        if (source.provenance.isPersonalLibrary) {
            score += 10_000L
        }

        score += when (source.container) {
            MediaContainer.MP4 -> 3_000L
            MediaContainer.HLS -> 2_500L
            MediaContainer.MKV -> 2_000L
            MediaContainer.TS -> 1_500L
            MediaContainer.DASH -> 500L
        }

        val height = (source.height ?: 720).coerceIn(0, CodecCompatibility.MAX_HEIGHT)
        score += height.toLong() * 2L

        score += when (CodecCompatibility.normalizeCodecFamily(source.videoCodec)) {
            "h264" -> 600L
            "hevc" -> 500L
            "vp9" -> 200L
            else -> 0L
        }

        val prefLang = context.preferredLang.trim().lowercase()
        if (prefLang.isNotEmpty() && source.audioTracks.any { it.lang.lowercase().startsWith(prefLang) }) {
            score += 400L
        }

        if (source.subtitles.isNotEmpty()) {
            score += 200L
        }

        // Mild preference for higher bitrate within the 20 Mbps limit (up to +100)
        val bitrateBonus = ((source.bitrateBps ?: 0L).coerceIn(0L, CodecCompatibility.MAX_BITRATE_BPS) / 200_000L)
        score += bitrateBonus

        return score
    }
}
