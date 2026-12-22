package com.lagradost.cloudstream.tizen

import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val providersCount: Int,
    val version: String = "1.0.0"
)

@Serializable
data class ProviderDto(
    val name: String,
    val mainUrl: String,
    val lang: String,
    val hasMainPage: Boolean,
    val hasQuickSearch: Boolean,
    val supportedTypes: List<String>
)

@Serializable
data class RepoRequest(
    val url: String
)

@Serializable
data class RepoDto(
    val url: String,
    val name: String,
    val description: String? = null,
    val iconUrl: String? = null,
    val pluginListsCount: Int = 0
)

@Serializable
data class RepoPluginDto(
    val name: String,
    val internalName: String,
    val url: String,
    val jarUrl: String? = null,
    val repositoryUrl: String,
    val version: Int,
    val status: Int,
    val language: String? = null,
    val description: String? = null,
    val iconUrl: String? = null,
    val tvTypes: List<String> = emptyList(),
    val installed: Boolean = false
)

@Serializable
data class InstallPluginRequest(
    val url: String,
    val jarUrl: String? = null,
    val internalName: String,
    val repositoryUrl: String
)

@Serializable
data class MediaItemDto(
    val name: String,
    val url: String,
    val apiName: String,
    val type: String? = null,
    val posterUrl: String? = null,
    val quality: String? = null
)

@Serializable
data class HomeSectionDto(
    val name: String,
    val items: List<MediaItemDto>,
    val hasNext: Boolean = false
)

@Serializable
data class HomeResponseDto(
    val provider: String,
    val page: Int,
    val sections: List<HomeSectionDto>,
    val hasNext: Boolean = false
)

@Serializable
data class EpisodeDto(
    val name: String,
    val data: String,
    val season: Int? = null,
    val episode: Int? = null,
    val posterUrl: String? = null,
    val description: String? = null
)

@Serializable
data class LoadDetailsDto(
    val name: String,
    val url: String,
    val apiName: String,
    val type: String,
    val posterUrl: String? = null,
    val backgroundPosterUrl: String? = null,
    val year: Int? = null,
    val plot: String? = null,
    val score: String? = null,
    val tags: List<String> = emptyList(),
    val durationMinutes: Int? = null,
    val dataUrl: String? = null,
    val episodes: List<EpisodeDto> = emptyList(),
    val recommendations: List<MediaItemDto> = emptyList()
)

@Serializable
data class VideoLinkDto(
    val source: String,
    val name: String,
    val url: String,
    val proxyUrl: String,
    val referer: String,
    val quality: Int,
    val type: String,
    val headers: Map<String, String> = emptyMap()
)

@Serializable
data class SubtitleDto(
    val lang: String,
    val url: String,
    val proxyUrl: String
)

@Serializable
data class LinksResponseDto(
    val links: List<VideoLinkDto>,
    val subtitles: List<SubtitleDto>
)

@Serializable
data class ErrorResponse(
    val error: String
)
