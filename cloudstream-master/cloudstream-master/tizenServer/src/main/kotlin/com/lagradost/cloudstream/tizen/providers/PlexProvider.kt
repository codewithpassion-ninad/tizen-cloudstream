package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@Serializable
data class PlexConfig(
    val serverUrl: String,
    val token: String
)

/**
 * M7-B Personal Library adapter for Plex Media Server (gated behind FeatureFlags.enablePlexAdapter).
 */
class PlexProvider(
    private val configProvider: () -> PlexConfig?,
    private val okHttpClient: OkHttpClient = SsrfAwareOkHttpFetcher.defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) : PersonalLibraryProvider {

    override val id: String = PROVIDER_ID
    override val name: String = "Plex"
    override val version: String = "1.0"
    override val kind: ProviderKind = ProviderKind.PERSONAL_LIBRARY
    override val capabilitySet: Set<ProviderCapability> = setOf(
        ProviderCapability.PERSONAL_LIBRARY,
        ProviderCapability.CATALOG,
        ProviderCapability.SEARCH,
        ProviderCapability.DETAILS,
        ProviderCapability.PLAYBACK,
        ProviderCapability.SUBTITLES
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun requireCfg(): PlexConfig =
        configProvider()?.takeIf { it.serverUrl.isNotBlank() && it.token.isNotBlank() }
            ?: throw IllegalStateException("Plex is not configured")

    private suspend fun getPlexJson(path: String): String {
        val cfg = requireCfg()
        val base = cfg.serverUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$base$path")
            .header("X-Plex-Token", cfg.token)
            .header("Accept", "application/json")
            .get()
            .build()
        return ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Plex HTTP ${resp.code}")
            resp.readTextCancellable()
        }
    }

    override suspend fun getLibraries(): List<LibraryCollection> {
        val body = getPlexJson("/library/sections")
        val dirs = json.parseToJsonElement(body).jsonObject["MediaContainer"]
            ?.jsonObject?.get("Directory")?.jsonArray.orEmpty()
        return dirs.mapNotNull { el ->
            val obj = el.jsonObject
            val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Library $key"
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "movie"
            if (type != "movie" && type != "show") return@mapNotNull null
            LibraryCollection(id = key, name = title, collectionType = type)
        }
    }

    override suspend fun syncLibraryItems(libraryId: String?): List<LibrarySyncItem> {
        val libs = if (!libraryId.isNullOrBlank()) listOf(libraryId) else getLibraries().map { it.id }
        val out = mutableListOf<LibrarySyncItem>()
        for (libId in libs) {
            val body = getPlexJson("/library/sections/$libId/all")
            val metas = json.parseToJsonElement(body).jsonObject["MediaContainer"]
                ?.jsonObject?.get("Metadata")?.jsonArray.orEmpty()
            for (el in metas) {
                val obj = el.jsonObject
                val ratingKey = obj["ratingKey"]?.jsonPrimitive?.contentOrNull ?: continue
                val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: continue
                val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull ?: "movie"
                val mediaType = if (typeStr == "show") MediaType.SERIES else MediaType.MOVIE
                val year = obj["year"]?.jsonPrimitive?.intOrNull
                val guidStr = obj["guid"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val tmdbId = TMDB_GUID_REGEX.find(guidStr)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val imdbId = IMDB_GUID_REGEX.find(guidStr)?.groupValues?.getOrNull(1)
                out += LibrarySyncItem(
                    providerId = id,
                    providerItemId = ratingKey,
                    title = title,
                    mediaType = mediaType,
                    year = year,
                    tmdbId = tmdbId,
                    imdbId = imdbId,
                    libraryId = libId
                )
            }
        }
        return out
    }

    override suspend fun reportPlaybackProgress(
        providerItemId: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean
    ): Boolean {
        val state = if (completed) "stopped" else "playing"
        return runCatching {
            getPlexJson("/:/timeline?ratingKey=${URLEncoder.encode(providerItemId, StandardCharsets.UTF_8.name())}&state=$state&time=$positionMs&duration=$durationMs")
            true
        }.getOrDefault(false)
    }

    override suspend fun listCatalogCategories(): List<CatalogCategory> =
        getLibraries().map { CatalogCategory(id = it.id, title = it.name) }

    override suspend fun getCatalog(category: String, page: Int): CatalogPage {
        val items = syncLibraryItems(category).map {
            MediaResult(
                providerId = id,
                mediaId = it.providerItemId,
                canonicalId = CanonicalId.format(id, it.providerItemId),
                title = it.title,
                mediaType = it.mediaType,
                year = it.year
            )
        }
        return CatalogPage(category = category, page = page, items = items)
    }

    override suspend fun search(query: String, page: Int): List<MediaResult> {
        val q = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        val body = getPlexJson("/search?query=$q")
        val metas = json.parseToJsonElement(body).jsonObject["MediaContainer"]
            ?.jsonObject?.get("Metadata")?.jsonArray.orEmpty()
        return metas.mapNotNull { el ->
            val obj = el.jsonObject
            val key = obj["ratingKey"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull ?: "movie"
            val mt = if (typeStr == "show") MediaType.SERIES else MediaType.MOVIE
            MediaResult(
                providerId = id,
                mediaId = key,
                canonicalId = CanonicalId.format(id, key),
                title = title,
                mediaType = mt,
                year = obj["year"]?.jsonPrimitive?.intOrNull
            )
        }
    }

    override suspend fun loadDetails(mediaId: String): MediaDetails {
        val body = getPlexJson("/library/metadata/$mediaId")
        val meta = json.parseToJsonElement(body).jsonObject["MediaContainer"]
            ?.jsonObject?.get("Metadata")?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw NoSuchElementException("Plex item '$mediaId' not found")
        val title = meta["title"]?.jsonPrimitive?.contentOrNull ?: "Untitled"
        val typeStr = meta["type"]?.jsonPrimitive?.contentOrNull ?: "movie"
        return MediaDetails(
            providerId = id,
            mediaId = mediaId,
            canonicalId = CanonicalId.format(id, mediaId),
            title = title,
            mediaType = if (typeStr == "show") MediaType.SERIES else MediaType.MOVIE,
            year = meta["year"]?.jsonPrimitive?.intOrNull,
            plot = meta["summary"]?.jsonPrimitive?.contentOrNull,
            durationMs = meta["duration"]?.jsonPrimitive?.longOrNull
        )
    }

    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
        val cfg = requireCfg()
        val base = cfg.serverUrl.trimEnd('/')
        val body = getPlexJson("/library/metadata/$mediaId")
        val meta = json.parseToJsonElement(body).jsonObject["MediaContainer"]
            ?.jsonObject?.get("Metadata")?.jsonArray?.firstOrNull()?.jsonObject
            ?: return emptyList()
        val mediaArr = meta["Media"]?.jsonArray.orEmpty()
        return mediaArr.flatMapIndexed { mIdx, mEl ->
            val mObj = mEl.jsonObject
            val videoCodec = mObj["videoCodec"]?.jsonPrimitive?.contentOrNull
            val audioCodec = mObj["audioCodec"]?.jsonPrimitive?.contentOrNull
            val width = mObj["width"]?.jsonPrimitive?.intOrNull
            val height = mObj["height"]?.jsonPrimitive?.intOrNull
            val bitrate = mObj["bitrate"]?.jsonPrimitive?.longOrNull?.let { it * 1000L }
            val containerStr = mObj["container"]?.jsonPrimitive?.contentOrNull?.lowercase()
            val container = when (containerStr) {
                "mkv" -> MediaContainer.MKV
                "ts", "mpegts" -> MediaContainer.TS
                else -> MediaContainer.MP4
            }
            mObj["Part"]?.jsonArray.orEmpty().mapIndexedNotNull { pIdx, pEl ->
                val partKey = pEl.jsonObject["key"]?.jsonPrimitive?.contentOrNull ?: return@mapIndexedNotNull null
                PlaybackSource(
                    sourceId = "plex-$mediaId-$mIdx-$pIdx",
                    providerId = id,
                    url = "$base$partKey?X-Plex-Token=${URLEncoder.encode(cfg.token, StandardCharsets.UTF_8.name())}",
                    container = container,
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    width = width,
                    height = height,
                    bitrateBps = bitrate,
                    drm = DrmType.NONE,
                    provenance = SourceProvenance(
                        providerId = id,
                        providerName = name,
                        sourceLabel = "Plex Direct",
                        isPersonalLibrary = true,
                        metadataConfidence = SourceMetadataConfidence.PROVIDER_DECLARED
                    )
                )
            }
        }
    }

    companion object {
        const val PROVIDER_ID = "plex"
        private val TMDB_GUID_REGEX = Regex("tmdb://(\\d+)")
        private val IMDB_GUID_REGEX = Regex("imdb://(tt\\d+)")
    }
}
