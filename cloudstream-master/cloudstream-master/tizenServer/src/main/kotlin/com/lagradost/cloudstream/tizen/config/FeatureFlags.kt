package com.lagradost.cloudstream.tizen.config

import kotlinx.serialization.Serializable

@Serializable
data class FeatureFlags(
    val enableCommercialOffers: Boolean = false,
    val enableCloudStreamPlugins: Boolean = true,
    val enableCloudStreamHomeRails: Boolean = false,
    val enableFfmpegRemux: Boolean = true,
    val enableFfmpegAudioTranscode: Boolean = true,
    val enableConsumerAuth: Boolean = false,
    val enableTvPairing: Boolean = false,
    val enablePlexAdapter: Boolean = false,
    val enableStremioAdapter: Boolean = false,
    val enableTraktSync: Boolean = false,
    val enableLiveTv: Boolean = false
) {
    fun toMap(): Map<String, Boolean> = linkedMapOf(
        "enableCommercialOffers" to enableCommercialOffers,
        "enableCloudStreamPlugins" to enableCloudStreamPlugins,
        "enableCloudStreamHomeRails" to enableCloudStreamHomeRails,
        "enableFfmpegRemux" to enableFfmpegRemux,
        "enableFfmpegAudioTranscode" to enableFfmpegAudioTranscode,
        "enableConsumerAuth" to enableConsumerAuth,
        "enableTvPairing" to enableTvPairing,
        "enablePlexAdapter" to enablePlexAdapter,
        "enableStremioAdapter" to enableStremioAdapter,
        "enableTraktSync" to enableTraktSync,
        "enableLiveTv" to enableLiveTv
    )

    companion object {
        fun fromEnv(env: (String) -> String? = System::getenv): FeatureFlags {
            return FeatureFlags(
                enableCommercialOffers = parseBool(env("TIZEN_FF_COMMERCIAL_OFFERS"), false),
                enableCloudStreamPlugins = parseBool(env("TIZEN_FF_CLOUDSTREAM_PLUGINS"), true),
                enableCloudStreamHomeRails = parseBool(env("TIZEN_FF_CLOUDSTREAM_HOME_RAILS"), false),
                enableFfmpegRemux = parseBool(env("TIZEN_FF_FFMPEG_REMUX"), true),
                enableFfmpegAudioTranscode = parseBool(env("TIZEN_FF_FFMPEG_AUDIO_TRANSCODE"), true),
                enableConsumerAuth = parseBool(env("TIZEN_FF_CONSUMER_AUTH"), false),
                enableTvPairing = parseBool(env("TIZEN_FF_TV_PAIRING"), false),
                enablePlexAdapter = parseBool(env("TIZEN_FF_PLEX"), false),
                enableStremioAdapter = parseBool(env("TIZEN_FF_STREMIO"), false),
                enableTraktSync = parseBool(env("TIZEN_FF_TRAKT"), false),
                enableLiveTv = parseBool(env("TIZEN_FF_LIVE_TV"), false)
            )
        }

        private fun parseBool(raw: String?, default: Boolean): Boolean {
            val trimmed = raw?.trim()?.lowercase() ?: return default
            if (trimmed.isEmpty()) return default
            return when (trimmed) {
                "1", "true", "yes", "on" -> true
                "0", "false", "no", "off" -> false
                else -> default
            }
        }
    }
}
