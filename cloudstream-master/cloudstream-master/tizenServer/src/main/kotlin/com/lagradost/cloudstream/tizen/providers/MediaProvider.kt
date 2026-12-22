package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.catalog.TmdbParsedDetails
import com.lagradost.cloudstream.tizen.catalog.V4SearchItem

enum class ProviderKind {
    PERSONAL_LIBRARY,
    OFFICIAL_API,
    OPEN_SOURCE,
    STREMIO_ADDON,
    CLOUDSTREAM_COMPAT
}

enum class MediaContainer {
    HLS,
    DASH,
    MP4,
    MKV,
    TS;

    fun defaultMimeType(): String = when (this) {
        HLS -> "application/vnd.apple.mpegurl"
        DASH -> "application/dash+xml"
        MP4 -> "video/mp4"
        MKV -> "video/x-matroska"
        TS -> "video/mp2t"
    }
}

enum class DrmType {
    NONE,
    WIDEVINE,
    PLAYREADY,
    EXTERNAL_APP_ONLY
}

enum class MediaType {
    MOVIE,
    SERIES,
    ANIME,
    LIVE
}

data class ProviderCapabilities(
    val supportsSearch: Boolean,
    val supportsCatalog: Boolean,
    val supportsPlayback: Boolean,
    val supportsSubtitles: Boolean
)

data class SourceProvenance(
    val providerId: String,
    val providerName: String,
    val sourceLabel: String,
    val isPersonalLibrary: Boolean = false,
    val metadataConfidence: SourceMetadataConfidence = SourceMetadataConfidence.UNKNOWN
)

enum class SourceMetadataConfidence {
    PROVIDER_DECLARED,
    MANIFEST_VERIFIED,
    MEDIA_PROBED,
    HEURISTIC_INFERRED,
    UNKNOWN
}

data class SubtitleSource(
    val trackId: String,
    val lang: String,
    val label: String,
    val url: String,
    val format: String = "vtt",
    val headers: Map<String, String> = emptyMap()
)

data class AudioTrack(
    val trackId: String,
    val lang: String,
    val label: String,
    val codec: String?,
    val channels: Int? = null
)

/**
 * Server-internal playback candidate. NEVER serialize directly to client API responses.
 */
data class PlaybackSource(
    val sourceId: String,
    val providerId: String,
    val url: String,
    val container: MediaContainer,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val drm: DrmType = DrmType.NONE,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleSource> = emptyList(),
    val audioTracks: List<AudioTrack> = emptyList(),
    val provenance: SourceProvenance,
    val expiresAtEpochMs: Long? = null,
    val fps: Int? = null,
    val externalActionLabel: String? = null,
    val externalAppId: String? = null,
    val assetType: String = "FEATURE_FILM",
    val videoLevel: Int? = null,
    val videoRange: String? = null
)

data class MediaResult(
    val providerId: String,
    val mediaId: String,
    val canonicalId: String = CanonicalId.format(providerId, mediaId),
    val title: String,
    val mediaType: MediaType,
    val year: Int? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val durationMs: Long? = null
)

data class CatalogCategory(
    val id: String,
    val title: String
)

data class CatalogPage(
    val category: String,
    val page: Int,
    val items: List<MediaResult>,
    val hasNext: Boolean = false
)

data class EpisodeInfo(
    val id: String,
    val mediaId: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val durationMs: Long? = null,
    val posterUrl: String? = null,
    val plot: String? = null
)

data class MediaDetails(
    val providerId: String,
    val mediaId: String,
    val canonicalId: String = CanonicalId.format(providerId, mediaId),
    val title: String,
    val mediaType: MediaType,
    val year: Int? = null,
    val plot: String? = null,
    val tags: List<String> = emptyList(),
    val durationMs: Long? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val episodes: List<EpisodeInfo> = emptyList()
)

data class PlaybackContext(
    val profileId: String = "default",
    val episodeId: String? = null,
    val preferredLang: String = "en",
    val subtitleLang: String? = "en",
    val maxWidth: Int = 1920,
    val maxHeight: Int = 1080,
    val maxBitrateBps: Long = 20_000_000L,
    val supportedCodecs: List<String> = emptyList()
)

enum class ProviderCapability {
    SEARCH,
    CATALOG,
    DETAILS,
    PLAYBACK,
    SUBTITLES,
    PERSONAL_LIBRARY,
    METADATA_ENRICHMENT,
    LIVE
}

interface ProviderDescriptor {
    val id: String
    val name: String
    val version: String
    val kind: ProviderKind
    val capabilitySet: Set<ProviderCapability>
    val isVideoClipPlatform: Boolean
        get() = false

    suspend fun healthCheck(): String = "OK"
}

interface CatalogProvider : ProviderDescriptor {
    suspend fun listCatalogCategories(): List<CatalogCategory> =
        listOf(CatalogCategory(id = "featured", title = name))

    suspend fun getCatalog(category: String, page: Int = 1): CatalogPage
    suspend fun search(query: String, page: Int = 1): List<MediaResult>
    suspend fun loadDetails(mediaId: String): MediaDetails
}

interface PlaybackProvider : ProviderDescriptor {
    suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource>
}

data class LibraryCollection(
    val id: String,
    val name: String,
    val collectionType: String,
    val itemCount: Int? = null
)

data class LibrarySyncItem(
    val providerId: String,
    val providerItemId: String,
    val title: String,
    val mediaType: MediaType,
    val year: Int? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val runtimeMs: Long? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val libraryId: String? = null,
    val played: Boolean = false,
    val playbackPositionMs: Long = 0L
)

interface PersonalLibraryProvider : CatalogProvider, PlaybackProvider {
    suspend fun getLibraries(): List<LibraryCollection>
    suspend fun syncLibraryItems(libraryId: String? = null): List<LibrarySyncItem>
    suspend fun reportPlaybackProgress(
        providerItemId: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean
    ): Boolean
}

interface MetadataEnrichmentProvider : ProviderDescriptor {
    suspend fun searchMetadata(query: String, mediaTypeFilter: String?, page: Int): Pair<List<V4SearchItem>, Boolean>
    suspend fun enrichDetails(title: String, year: Int?, mediaType: MediaType): TmdbParsedDetails?
}

interface MediaProvider : CatalogProvider, PlaybackProvider {
    val capabilities: ProviderCapabilities

    override val capabilitySet: Set<ProviderCapability>
        get() = buildSet {
            if (capabilities.supportsSearch) add(ProviderCapability.SEARCH)
            if (capabilities.supportsCatalog) add(ProviderCapability.CATALOG)
            add(ProviderCapability.DETAILS)
            if (capabilities.supportsPlayback) add(ProviderCapability.PLAYBACK)
            if (capabilities.supportsSubtitles) add(ProviderCapability.SUBTITLES)
            if (this@MediaProvider is PersonalLibraryProvider || kind == ProviderKind.PERSONAL_LIBRARY) {
                add(ProviderCapability.PERSONAL_LIBRARY)
            }
        }
}

object CanonicalId {
    fun format(providerId: String, mediaId: String): String {
        val p = providerId.trim()
        val m = mediaId.trim()
        require(p.isNotEmpty()) { "providerId must not be blank" }
        require(m.isNotEmpty()) { "mediaId must not be blank" }
        require(!p.contains(':')) { "providerId must not contain ':'" }
        return "$p:$m"
    }

    fun parse(canonicalId: String): Pair<String, String>? {
        val trimmed = canonicalId.trim()
        val idx = trimmed.indexOf(':')
        if (idx <= 0 || idx >= trimmed.length - 1) return null
        val providerId = trimmed.substring(0, idx).trim()
        val mediaId = trimmed.substring(idx + 1).trim()
        if (providerId.isEmpty() || mediaId.isEmpty()) return null
        return providerId to mediaId
    }
}
