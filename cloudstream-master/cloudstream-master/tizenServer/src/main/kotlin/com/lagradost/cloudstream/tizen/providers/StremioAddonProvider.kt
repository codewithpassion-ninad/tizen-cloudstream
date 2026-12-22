package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * M7-B Stremio Addon Protocol adapter (gated behind FeatureFlags.enableStremioAdapter).
 * Enforces SsrfValidator on manifest, catalog, meta, and stream URLs.
 */
class StremioAddonProvider(
    override val id: String,
    override val name: String,
    private val manifestUrl: String,
    private val okHttpClient: OkHttpClient = SsrfAwareOkHttpFetcher.defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) : CatalogProvider, PlaybackProvider {

    override val version: String = "1.0"
    override val kind: ProviderKind = ProviderKind.STREMIO_ADDON
    override val capabilitySet: Set<ProviderCapability> = setOf(
        ProviderCapability.CATALOG,
        ProviderCapability.SEARCH,
        ProviderCapability.DETAILS,
        ProviderCapability.PLAYBACK,
        ProviderCapability.SUBTITLES
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val baseUrl: String = manifestUrl.substringBeforeLast('/').trimEnd('/')

    private suspend fun fetchJson(url: String): String {
        ssrfValidator.validate(url)
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "CloudStreamTizen/4.1")
            .get()
            .build()
        return ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Stremio addon HTTP ${resp.code}")
            resp.readTextCancellable()
        }
    }

    override suspend fun listCatalogCategories(): List<CatalogCategory> {
        val body = fetchJson(manifestUrl)
        val catalogs = json.parseToJsonElement(body).jsonObject["catalogs"]?.jsonArray.orEmpty()
        return catalogs.mapNotNull { el ->
            val obj = el.jsonObject
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val catId = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val catName = obj["name"]?.jsonPrimitive?.contentOrNull ?: catId
            CatalogCategory(id = "$type:$catId", title = catName)
        }
    }

    override suspend fun getCatalog(category: String, page: Int): CatalogPage {
        val parts = category.split(':', limit = 2)
        val type = parts.getOrNull(0) ?: "movie"
        val catId = parts.getOrNull(1) ?: category
        val skip = ((page - 1).coerceAtLeast(0)) * 20
        val url = if (skip > 0) "$baseUrl/catalog/$type/$catId/skip=$skip.json" else "$baseUrl/catalog/$type/$catId.json"
        val metas = json.parseToJsonElement(fetchJson(url)).jsonObject["metas"]?.jsonArray.orEmpty()
        val items = metas.mapNotNull { el ->
            val obj = el.jsonObject
            val itemId = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val mt = if (type == "series") MediaType.SERIES else MediaType.MOVIE
            MediaResult(
                providerId = id,
                mediaId = "$type:$itemId",
                canonicalId = CanonicalId.format(id, "$type:$itemId"),
                title = title,
                mediaType = mt,
                posterUrl = obj["poster"]?.jsonPrimitive?.contentOrNull
            )
        }
        return CatalogPage(category = category, page = page, items = items)
    }

    override suspend fun search(query: String, page: Int): List<MediaResult> {
        val q = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        val categories = listCatalogCategories().take(2)
        val out = mutableListOf<MediaResult>()
        for (cat in categories) {
            val parts = cat.id.split(':', limit = 2)
            val type = parts.getOrNull(0) ?: "movie"
            val catId = parts.getOrNull(1) ?: cat.id
            val url = "$baseUrl/catalog/$type/$catId/search=$q.json"
            val metas = runCatching {
                json.parseToJsonElement(fetchJson(url)).jsonObject["metas"]?.jsonArray.orEmpty()
            }.getOrDefault(emptyList())
            for (el in metas) {
                val obj = el.jsonObject
                val itemId = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
                val title = obj["name"]?.jsonPrimitive?.contentOrNull ?: continue
                out += MediaResult(
                    providerId = id,
                    mediaId = "$type:$itemId",
                    canonicalId = CanonicalId.format(id, "$type:$itemId"),
                    title = title,
                    mediaType = if (type == "series") MediaType.SERIES else MediaType.MOVIE,
                    posterUrl = obj["poster"]?.jsonPrimitive?.contentOrNull
                )
            }
        }
        return out.distinctBy { it.mediaId }
    }

    override suspend fun loadDetails(mediaId: String): MediaDetails {
        val parts = mediaId.split(':', limit = 2)
        val type = parts.getOrNull(0) ?: "movie"
        val itemId = parts.getOrNull(1) ?: mediaId
        val meta = json.parseToJsonElement(fetchJson("$baseUrl/meta/$type/$itemId.json"))
            .jsonObject["meta"]?.jsonObject
            ?: throw NoSuchElementException("Stremio item '$mediaId' not found")
        val title = meta["name"]?.jsonPrimitive?.contentOrNull ?: "Untitled"
        return MediaDetails(
            providerId = id,
            mediaId = mediaId,
            canonicalId = CanonicalId.format(id, mediaId),
            title = title,
            mediaType = if (type == "series") MediaType.SERIES else MediaType.MOVIE,
            year = meta["year"]?.jsonPrimitive?.intOrNull,
            plot = meta["description"]?.jsonPrimitive?.contentOrNull,
            posterUrl = meta["poster"]?.jsonPrimitive?.contentOrNull,
            backdropUrl = meta["background"]?.jsonPrimitive?.contentOrNull
        )
    }

    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
        val parts = mediaId.split(':', limit = 2)
        val type = parts.getOrNull(0) ?: "movie"
        val itemId = parts.getOrNull(1) ?: mediaId
        val streams = json.parseToJsonElement(fetchJson("$baseUrl/stream/$type/$itemId.json"))
            .jsonObject["streams"]?.jsonArray.orEmpty()
        return streams.mapIndexedNotNull { idx, el ->
            val obj = el.jsonObject
            val streamUrl = obj["url"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapIndexedNotNull null
            // Reject private/local SSRF targets at adapter boundary
            if (runCatching { ssrfValidator.validate(streamUrl) }.isFailure) return@mapIndexedNotNull null
            val clean = streamUrl.substringBefore('?').lowercase()
            val container = when {
                clean.endsWith(".m3u8") -> MediaContainer.HLS
                clean.endsWith(".mkv") -> MediaContainer.MKV
                clean.endsWith(".ts") -> MediaContainer.TS
                else -> MediaContainer.MP4
            }
            val label = obj["title"]?.jsonPrimitive?.contentOrNull
                ?: obj["name"]?.jsonPrimitive?.contentOrNull
                ?: "Stremio Stream ${idx + 1}"
            PlaybackSource(
                sourceId = "$id-$idx-${streamUrl.hashCode().toUInt()}",
                providerId = id,
                url = streamUrl,
                container = container,
                drm = DrmType.NONE,
                provenance = SourceProvenance(
                    providerId = id,
                    providerName = name,
                    sourceLabel = label,
                    isPersonalLibrary = false,
                    metadataConfidence = SourceMetadataConfidence.PROVIDER_DECLARED
                )
            )
        }
    }
}
