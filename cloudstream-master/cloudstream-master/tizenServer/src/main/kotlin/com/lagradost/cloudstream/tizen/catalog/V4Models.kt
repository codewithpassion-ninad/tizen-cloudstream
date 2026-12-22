package com.lagradost.cloudstream.tizen.catalog

import kotlinx.serialization.Serializable

enum class AssetType {
    FEATURE_FILM,
    EPISODE,
    TRAILER,
    TEASER,
    CLIP,
    EXTRA,
    LIVE_CHANNEL,
    UNKNOWN
}

enum class AvailabilityState {
    PLAYABLE_IN_APP,
    AVAILABLE_EXTERNAL_SUBSCRIPTION,
    AVAILABLE_EXTERNAL_RENT,
    AVAILABLE_EXTERNAL_BUY,
    AVAILABLE_FREE_WITH_ADS,
    AVAILABLE_FREE,
    TRAILER_ONLY,
    NO_CONFIRMED_OFFER,
    NOT_AVAILABLE_IN_REGION,
    AUTH_REQUIRED,
    PROVIDER_TEMPORARILY_UNAVAILABLE,
    UNSUPPORTED_ON_DEVICE,
    RIGHTS_OR_POLICY_RESTRICTED
}

@Serializable
data class V4Meta(
    val requestId: String,
    val page: Int = 1,
    val pageSize: Int = 20,
    val hasMore: Boolean = false
)

@Serializable
data class V4Error(
    val code: String,
    val message: String,
    val retryable: Boolean = false,
    val details: List<String> = emptyList()
)

@Serializable
data class V4ProviderWarning(
    val providerId: String,
    val status: String,
    val message: String
)

@Serializable
data class V4HealthPayload(
    val status: String,
    val version: String,
    val tmdbConfigured: Boolean,
    val defaultRegion: String,
    val providersCount: Int,
    val featureFlags: Map<String, Boolean> = emptyMap()
)

@Serializable
data class V4Envelope<T>(
    val data: T? = null,
    val meta: V4Meta,
    val error: V4Error? = null
)

@Serializable
data class V4AvailabilitySummary(
    val primaryState: String,
    val offerCount: Int,
    val playableInAppCount: Int,
    val externalOfferCount: Int,
    val trailerCount: Int = 0
)

@Serializable
data class V4ProviderBadge(
    val id: String,
    val name: String,
    val kind: String
)

@Serializable
data class V4SearchItem(
    val canonicalId: String,
    val mediaType: String,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val posterArtworkUrl: String? = null,
    val backdropArtworkUrl: String? = null,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val availabilitySummary: V4AvailabilitySummary,
    val playbackSummary: String,
    val providerBadges: List<V4ProviderBadge> = emptyList(),
    val resumePositionMs: Long? = null,
    val durationMs: Long? = null,
    val genres: List<String> = emptyList()
)

@Serializable
data class V4CastMember(
    val name: String,
    val character: String? = null,
    val profileArtworkUrl: String? = null
)

@Serializable
data class V4TrailerItem(
    val id: String,
    val name: String,
    val assetType: String, // TRAILER, TEASER, CLIP, EXTRA
    val site: String,      // YouTube, etc.
    val key: String,
    val externalUrl: String
)

@Serializable
data class V4EpisodeItem(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val overview: String? = null,
    val stillArtworkUrl: String? = null,
    val durationMs: Long? = null,
    val providerId: String? = null,
    val providerItemId: String? = null,
    val resumePositionMs: Long = 0L,
    val completed: Boolean = false
)

@Serializable
data class V4SeasonDetails(
    val canonicalId: String,
    val seasonNumber: Int,
    val episodes: List<V4EpisodeItem> = emptyList()
)

@Serializable
data class V4OfferItem(
    val id: String,
    val offerType: String, // SUBSCRIPTION, RENT, BUY, FREE, FREE_WITH_ADS
    val serviceName: String,
    val serviceLogoUrl: String? = null,
    val webUrl: String? = null,
    val deeplinkUrl: String? = null,
    val priceAmount: Double? = null,
    val currency: String? = null,
    val qualityLabel: String? = null,
    val regionCode: String,
    val checkedAt: Long,
    val expiresAt: Long,
    val sourceAttribution: String
)

@Serializable
data class V4SourceSummary(
    val providerId: String,
    val providerName: String,
    val providerItemId: String,
    val assetType: String,
    val authorizationMode: String, // IN_APP_AUTHORIZED, EXTERNAL_APP_ONLY
    val label: String,
    val qualityLabel: String? = null,
    val container: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val metadataConfidence: String = "UNKNOWN",
    val compatible: Boolean = true,
    val reason: String? = null
)

@Serializable
data class V4TitleDetails(
    val canonicalId: String,
    val mediaType: String,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val certification: String? = null,
    val genres: List<String> = emptyList(),
    val runtimeMs: Long? = null,
    val voteAverage: Double? = null,
    val posterArtworkUrl: String? = null,
    val backdropArtworkUrl: String? = null,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val inWatchlist: Boolean = false,
    val resumePositionMs: Long = 0L,
    val resumeEpisodeId: String? = null,
    val primaryAction: String, // PLAY, RESUME, CHOOSE_SOURCE, OPEN_SERVICE, TRAILER_ONLY, UNAVAILABLE
    val availabilityState: String,
    val cast: List<V4CastMember> = emptyList(),
    val trailers: List<V4TrailerItem> = emptyList(),
    val episodes: List<V4EpisodeItem> = emptyList(),
    val seasonNumbers: List<Int> = emptyList(),
    val nextUpEpisode: V4EpisodeItem? = null,
    val collectionId: Int? = null,
    val collectionName: String? = null,
    val similar: List<V4SearchItem> = emptyList(),
    val offers: List<V4OfferItem> = emptyList(),
    val sources: List<V4SourceSummary> = emptyList(),
    val attribution: String? = null
)

@Serializable
data class V4PersonResult(
    val personId: Int,
    val name: String,
    val knownForDepartment: String? = null,
    val profileArtworkUrl: String? = null,
    val knownForTitles: List<String> = emptyList()
)

@Serializable
data class V4PersonDetails(
    val personId: Int,
    val name: String,
    val knownForDepartment: String? = null,
    val biography: String? = null,
    val birthday: String? = null,
    val placeOfBirth: String? = null,
    val profileArtworkUrl: String? = null,
    val credits: List<V4SearchItem> = emptyList()
)

@Serializable
data class V4CollectionDetails(
    val collectionId: Int,
    val name: String,
    val overview: String? = null,
    val posterArtworkUrl: String? = null,
    val backdropArtworkUrl: String? = null,
    val parts: List<V4SearchItem> = emptyList()
)

@Serializable
data class V4HomeSection(
    val id: String,
    val title: String,
    val kind: String, // continue_watching, trending, popular_movies, popular_series, anime, top_rated, library, open_sources
    val items: List<V4SearchItem>
)

@Serializable
data class V4HomeResponse(
    val profileId: String,
    val region: String,
    val hero: V4SearchItem? = null,
    val sections: List<V4HomeSection>,
    val partialResults: Boolean = false,
    val providerWarnings: List<V4ProviderWarning> = emptyList()
)

@Serializable
data class LibraryCollectionDto(
    val id: String,
    val name: String,
    val collectionType: String,
    val providerId: String,
    val itemCount: Int? = null
)

@Serializable
data class V4LibraryResponse(
    val collections: List<LibraryCollectionDto>,
    val items: List<V4SearchItem>
)

@Serializable
data class LibrarySyncResultDto(
    val syncedCount: Int,
    val mappedCount: Int,
    val durationMs: Long
)

@Serializable
data class WatchedToggleRequest(
    val profileId: String? = null,
    val canonicalId: String,
    val episodeId: String? = null,
    val completed: Boolean
)

@Serializable
data class ProfilePreferencesRequest(
    val preferredLang: String? = null,
    val subtitleLang: String? = null,
    val region: String? = null,
    val autoplayNext: Boolean? = null,
    val subtitleStyle: String? = null
)

@Serializable
data class TmdbConfigPayload(
    val readToken: String? = null,
    val apiKey: String? = null
)
