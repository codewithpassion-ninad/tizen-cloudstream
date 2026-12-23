package com.lagradost.cloudstream.tizen.api

import kotlinx.serialization.Serializable

@Serializable
data class ErrorResponse(
    val error: String,
    val code: String? = null,
    val details: List<String> = emptyList()
)

@Serializable
data class MediaCardDto(
    val id: String,
    val canonicalId: String,
    val providerId: String,
    val mediaId: String,
    val title: String,
    val mediaType: String,
    val year: Int? = null,
    val posterArtworkToken: String? = null,
    val posterArtworkUrl: String? = null,
    val backdropArtworkToken: String? = null,
    val backdropArtworkUrl: String? = null,
    val resumePositionMs: Long? = null,
    val durationMs: Long? = null
)

@Serializable
data class EpisodeDto(
    val id: String,
    val mediaId: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val durationMs: Long? = null,
    val posterArtworkToken: String? = null,
    val posterArtworkUrl: String? = null,
    val resumePositionMs: Long = 0L
)

@Serializable
data class SourceSummaryDto(
    val sourceId: String,
    val providerId: String,
    val label: String,
    val container: String,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val metadataConfidence: String = "UNKNOWN"
)

@Serializable
data class WatchlistItemDto(
    val profileId: String,
    val canonicalId: String,
    val title: String,
    val mediaType: String,
    val posterArtworkToken: String? = null,
    val posterArtworkUrl: String? = null,
    val addedAt: Long
)

@Serializable
data class HealthResponseDto(
    val status: String,
    val version: String,
    val dbMigrationVersion: Int,
    val defaultProfileId: String,
    val providers: List<ProviderRuntimeStatus>
)

@Serializable
data class HomeSectionDto(
    val id: String,
    val title: String,
    val kind: String,
    val items: List<MediaCardDto>
)

@Serializable
data class HomeResponseDto(
    val profileId: String,
    val hero: MediaCardDto? = null,
    val sections: List<HomeSectionDto>
)

@Serializable
data class SearchResponseDto(
    val query: String,
    val items: List<MediaCardDto>
)

@Serializable
data class TitleProviderOptionDto(
    val id: String,
    val name: String,
    val kind: String
)

@Serializable
data class TitleDetailsDto(
    val id: String,
    val canonicalId: String,
    val providerId: String,
    val mediaId: String,
    val title: String,
    val mediaType: String,
    val year: Int? = null,
    val plot: String? = null,
    val tags: List<String> = emptyList(),
    val durationMs: Long? = null,
    val posterArtworkToken: String? = null,
    val posterArtworkUrl: String? = null,
    val backdropArtworkToken: String? = null,
    val backdropArtworkUrl: String? = null,
    val inWatchlist: Boolean = false,
    val resumePositionMs: Long = 0L,
    val resumeEpisodeId: String? = null,
    val episodes: List<EpisodeDto> = emptyList(),
    val providers: List<TitleProviderOptionDto> = emptyList()
)

@Serializable
data class PlaybackResolveRequest(
    val providerId: String? = null,
    val mediaId: String,
    val canonicalId: String? = null,
    val episodeId: String? = null,
    val profileId: String? = null,
    val lang: String? = null,
    val maxWidth: Int = 1920,
    val maxHeight: Int = 1080,
    val maxBitrateBps: Long = 20_000_000L,
    val supportedCodecs: List<String> = emptyList(),
    val sourceId: String? = null
)

@Serializable
data class AudioTrackDto(
    val trackId: String,
    val lang: String,
    val label: String,
    val codec: String? = null,
    val supported: Boolean = true
)

@Serializable
data class SubtitleTrackDto(
    val trackId: String,
    val lang: String,
    val label: String,
    val format: String,
    val cueUrl: String
)

@Serializable
data class PlaybackResolveResponse(
    val status: String,
    val playbackSessionId: String? = null,
    val sessionToken: String? = null,
    val expiresAtEpochMs: Long? = null,
    val streamUrl: String? = null,
    val container: String? = null,
    val mimeType: String? = null,
    val selectedSource: SourceSummaryDto? = null,
    val alternativeSources: List<SourceSummaryDto> = emptyList(),
    val audioTracks: List<AudioTrackDto> = emptyList(),
    val subtitles: List<SubtitleTrackDto> = emptyList(),
    val resumePositionMs: Long = 0L,
    val externalActionLabel: String? = null,
    val externalAppId: String? = null
)

@Serializable
data class PlaybackCloseRequest(
    val sessionToken: String
)

@Serializable
data class PlaybackCloseResponse(
    val closed: Boolean
)

@Serializable
data class SubtitleCueDto(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Serializable
data class ProfileDto(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val isKids: Boolean = false,
    val preferredLang: String = "en",
    val subtitleLang: String? = "en",
    val subtitleStyle: String? = null
)

@Serializable
data class ProfilesResponseDto(
    val activeProfileId: String,
    val profiles: List<ProfileDto>
)

@Serializable
data class CreateProfileRequest(
    val id: String? = null,
    val name: String,
    val avatarUrl: String? = null,
    val isKids: Boolean = false,
    val preferredLang: String = "en",
    val subtitleLang: String? = "en",
    val subtitleStyle: String? = null
)

@Serializable
data class ProgressUpdateRequest(
    val profileId: String? = null,
    val canonicalId: String,
    val providerId: String,
    val mediaId: String,
    val episodeId: String? = null,
    val title: String,
    val posterArtworkToken: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean = false
)

@Serializable
data class ProgressUpdateResponse(
    val saved: Boolean,
    val itemKey: String
)

@Serializable
data class WatchlistAddRequest(
    val profileId: String? = null,
    val canonicalId: String,
    val title: String,
    val mediaType: String,
    val posterArtworkToken: String? = null
)

@Serializable
data class WatchlistSavedResponse(
    val saved: Boolean
)

@Serializable
data class WatchlistDeleteResponse(
    val deleted: Boolean
)

@Serializable
data class TelemetryLogRequest(
    val deviceId: String? = null,
    val playbackSessionId: String? = null,
    val level: String = "INFO",
    val component: String,
    val message: String,
    val contextJson: String? = null
)

@Serializable
data class TelemetryLogResponse(
    val stored: Boolean,
    val playbackSessionId: String? = null
)

@Serializable
data class TelemetryLogDto(
    val id: Long,
    val deviceId: String? = null,
    val playbackSessionId: String? = null,
    val level: String,
    val component: String,
    val message: String,
    val contextJson: String? = null,
    val createdAt: Long
)

@Serializable
data class JellyfinConfigPayload(
    val serverUrl: String,
    val apiKey: String,
    val userId: String = ""
)

@Serializable
data class JellyfinConfigRequest(
    val serverUrl: String,
    val apiKey: String,
    val userId: String = "",
    val enabled: Boolean = true,
    val name: String = "Jellyfin"
)

@Serializable
data class LiveTvConfigRequest(
    val playlistUrl: String = "",
    val name: String = "Live TV",
    val enabled: Boolean = true,
    val epgUrl: String? = null,
    val xtreamServerUrl: String? = null,
    val xtreamUsername: String? = null,
    val xtreamPassword: String? = null
)

@Serializable
data class AdminProviderResetResponse(
    val reset: Boolean,
    val provider: ProviderRuntimeStatus? = null
)

@Serializable
data class AdminOverviewDto(
    val status: String,
    val version: String,
    val dbMigrationVersion: Int,
    val providers: List<ProviderRuntimeStatus>,
    val recentLogsCount: Int
)

@Serializable
data class AdminLogsResponseDto(
    val logs: List<TelemetryLogDto>
)
