package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

fun interface HttpTextFetcher {
    suspend fun get(url: String): String
}

class SsrfAwareOkHttpFetcher(
    private val client: OkHttpClient = defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) : HttpTextFetcher {
    override suspend fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "CloudStreamTizen/3.1")
            .header("Accept", "application/json")
            .get()
            .build()
        val resp = ssrfValidator.executeWithSsrfGuardSuspend(client, request)
        return resp.use { r ->
            if (!r.isSuccessful) {
                throw IOException("Upstream HTTP ${r.code} for OpenSources request")
            }
            r.readTextCancellable()
        }
    }

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}

class OpenSourcesProvider(
    private val httpFetcher: HttpTextFetcher = SsrfAwareOkHttpFetcher(),
    private val enableInternetArchive: Boolean = true,
    private val clock: () -> Long = System::currentTimeMillis
) : MediaProvider {

    constructor(
        okHttpClient: OkHttpClient,
        ssrfValidator: SsrfValidator,
        enableInternetArchive: Boolean = true
    ) : this(
        httpFetcher = SsrfAwareOkHttpFetcher(okHttpClient, ssrfValidator),
        enableInternetArchive = enableInternetArchive
    )

    override val id: String = PROVIDER_ID
    override val name: String = "OpenSources"
    override val version: String = "3.2"
    override val kind: ProviderKind = ProviderKind.OPEN_SOURCE
    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsSearch = true,
        supportsCatalog = true,
        supportsPlayback = true,
        supportsSubtitles = true
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private data class CachedMetadata(
        val fetchedAtMs: Long,
        val root: JsonObject
    )

    private val iaMetadataCache = ConcurrentHashMap<String, CachedMetadata>()

    private data class CuratedSource(
        val sourceId: String,
        val label: String,
        val url: String,
        val container: MediaContainer,
        val videoCodec: String = "h264",
        val audioCodec: String = "aac",
        val width: Int = 1920,
        val height: Int = 1080,
        val bitrateBps: Long = 5_000_000L,
        val fps: Int = 24,
        val subtitles: List<SubtitleSource> = emptyList()
    )

    private data class CuratedItem(
        val mediaId: String,
        val title: String,
        val mediaType: MediaType,
        val year: Int,
        val plot: String,
        val tags: List<String>,
        val durationMs: Long,
        val posterUrl: String,
        val backdropUrl: String,
        val category: String,
        val episodes: List<EpisodeInfo> = emptyList(),
        val sourcesByTargetId: Map<String, List<CuratedSource>>
    ) {
        fun toMediaResult() = MediaResult(
            providerId = PROVIDER_ID,
            mediaId = mediaId,
            canonicalId = CanonicalId.format(PROVIDER_ID, mediaId),
            title = title,
            mediaType = mediaType,
            year = year,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            durationMs = durationMs
        )

        fun toMediaDetails() = MediaDetails(
            providerId = PROVIDER_ID,
            mediaId = mediaId,
            canonicalId = CanonicalId.format(PROVIDER_ID, mediaId),
            title = title,
            mediaType = mediaType,
            year = year,
            plot = plot,
            tags = tags,
            durationMs = durationMs,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            episodes = episodes
        )
    }

    private val curatedCatalog: List<CuratedItem> = listOf(
        CuratedItem(
            mediaId = "bbb",
            title = "Big Buck Bunny",
            mediaType = MediaType.MOVIE,
            year = 2008,
            plot = "A large and lovable rabbit deals with three tiny bullies, led by a flying squirrel, who are determined to squelch his happiness.",
            tags = listOf("Open Movie", "Creative Commons", "Animation", "1080p"),
            durationMs = 596_000L,
            posterUrl = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217",
            backdropUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            category = "featured",
            sourcesByTargetId = mapOf(
                "bbb" to listOf(
                    CuratedSource(
                        sourceId = "bbb-mp4-1080",
                        label = "Direct MP4 1080p",
                        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                        container = MediaContainer.MP4,
                        subtitles = listOf(
                            SubtitleSource(
                                trackId = "en",
                                lang = "en",
                                label = "English",
                                url = "classpath://subtitles/bbb-en.vtt",
                                format = "vtt"
                            )
                        )
                    )
                )
            )
        ),
        CuratedItem(
            mediaId = "sintel",
            title = "Sintel",
            mediaType = MediaType.MOVIE,
            year = 2010,
            plot = "A lonely young woman, Sintel, helps and befriends a dragon, whom she calls Scales. When he is kidnapped by an adult dragon, Sintel embarks on a dangerous quest to find her lost friend.",
            tags = listOf("Open Movie", "Creative Commons", "Fantasy", "1080p"),
            durationMs = 888_000L,
            posterUrl = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            backdropUrl = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            category = "featured",
            sourcesByTargetId = mapOf(
                "sintel" to listOf(
                    CuratedSource(
                        sourceId = "sintel-mp4-1080",
                        label = "Direct MP4 1080p",
                        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                        container = MediaContainer.MP4,
                        subtitles = listOf(
                            SubtitleSource(
                                trackId = "en",
                                lang = "en",
                                label = "English",
                                url = "classpath://subtitles/sintel-en.vtt",
                                format = "vtt"
                            )
                        )
                    )
                )
            )
        ),
        CuratedItem(
            mediaId = "tears",
            title = "Tears of Steel",
            mediaType = MediaType.MOVIE,
            year = 2012,
            plot = "In an apocalyptic future, a group of soldiers and scientists takes refuge in Amsterdam to try to stop an army of robots.",
            tags = listOf("Open Movie", "Creative Commons", "Sci-Fi", "1080p"),
            durationMs = 734_000L,
            posterUrl = "https://mango.blender.org/wp-content/uploads/2013/05/01_thom_celia_bridge.jpg",
            backdropUrl = "https://mango.blender.org/wp-content/uploads/2013/05/01_thom_celia_bridge.jpg",
            category = "featured",
            sourcesByTargetId = mapOf(
                "tears" to listOf(
                    CuratedSource(
                        sourceId = "tears-mp4-1080",
                        label = "Direct MP4 1080p",
                        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                        container = MediaContainer.MP4
                    )
                )
            )
        ),
        CuratedItem(
            mediaId = "elephants",
            title = "Elephants Dream",
            mediaType = MediaType.MOVIE,
            year = 2006,
            plot = "Friends Proog and Emo journey inside the folds of a seemingly infinite Machine, exploring the dark and twisted complex of wires, gears, and cogs.",
            tags = listOf("Open Movie", "Creative Commons", "Animation", "1080p"),
            durationMs = 653_000L,
            posterUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/s1_proog.jpg",
            backdropUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/s1_proog.jpg",
            category = "featured",
            sourcesByTargetId = mapOf(
                "elephants" to listOf(
                    CuratedSource(
                        sourceId = "elephants-mp4-1080",
                        label = "Direct MP4 1080p",
                        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
                        container = MediaContainer.MP4
                    )
                )
            )
        ),
        CuratedItem(
            mediaId = "hls-mux",
            title = "Blender HLS Showcase (Series Demo)",
            mediaType = MediaType.SERIES,
            year = 2020,
            plot = "Multi-episode adaptive HLS & MP4 showcase for testing Samsung Tizen AVPlay episode switching and adaptive bitrate.",
            tags = listOf("Open Movie", "HLS", "Demo"),
            durationMs = 596_000L,
            posterUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            backdropUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            category = "hls",
            episodes = listOf(
                EpisodeInfo(
                    id = "hls-mux-ep1",
                    mediaId = "hls-mux-ep1",
                    title = "Big Buck Bunny (Adaptive HLS)",
                    season = 1,
                    episode = 1,
                    durationMs = 596_000L,
                    posterUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
                    plot = "Adaptive HLS stream (.m3u8) for testing Tizen AVPlay."
                ),
                EpisodeInfo(
                    id = "hls-mux-ep2",
                    mediaId = "hls-mux-ep2",
                    title = "Big Buck Bunny (1080p MP4)",
                    season = 1,
                    episode = 2,
                    durationMs = 596_000L,
                    posterUrl = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217",
                    plot = "Direct MP4 stream with bundled English WebVTT subtitles."
                )
            ),
            sourcesByTargetId = mapOf(
                "hls-mux-ep1" to listOf(
                    CuratedSource(
                        sourceId = "hls-mux-ep1-m3u8",
                        label = "HLS Adaptive",
                        url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                        container = MediaContainer.HLS,
                        subtitles = listOf(
                            SubtitleSource(
                                trackId = "en",
                                lang = "en",
                                label = "English",
                                url = "classpath://subtitles/bbb-en.vtt",
                                format = "vtt"
                            )
                        )
                    )
                ),
                "hls-mux-ep2" to listOf(
                    CuratedSource(
                        sourceId = "hls-mux-ep2-mp4",
                        label = "Direct MP4 1080p",
                        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                        container = MediaContainer.MP4,
                        subtitles = listOf(
                            SubtitleSource(
                                trackId = "en",
                                lang = "en",
                                label = "English",
                                url = "classpath://subtitles/bbb-en.vtt",
                                format = "vtt"
                            )
                        )
                    )
                )
            )
        )
    )

    override suspend fun listCatalogCategories(): List<CatalogCategory> = listOf(
        CatalogCategory(id = "featured", title = "Featured Open Movies"),
        CatalogCategory(id = "hls", title = "HLS & Series Demo")
    )

    override suspend fun getCatalog(category: String, page: Int): CatalogPage {
        if (page > 1) {
            return CatalogPage(category = category, page = page, items = emptyList(), hasNext = false)
        }
        val items = when (category.lowercase()) {
            "all" -> curatedCatalog
            "hls" -> curatedCatalog.filter { it.category == "hls" }
            else -> curatedCatalog.filter { it.category == "featured" }
        }.map { it.toMediaResult() }

        return CatalogPage(category = category, page = page, items = items, hasNext = false)
    }

    override suspend fun search(query: String, page: Int): List<MediaResult> {
        val trimmed = query.trim()
        val q = trimmed.lowercase()

        val curatedMatches = if (page <= 1) {
            if (q.isEmpty()) {
                curatedCatalog.map { it.toMediaResult() }
            } else {
                curatedCatalog.filter { item ->
                    item.title.lowercase().contains(q) ||
                        item.plot.lowercase().contains(q) ||
                        item.tags.any { it.lowercase().contains(q) }
                }.map { it.toMediaResult() }
            }
        } else {
            emptyList()
        }

        if (!enableInternetArchive || trimmed.isBlank()) {
            return curatedMatches
        }

        val iaMatches = try {
            kotlinx.coroutines.withTimeout(2_500L) {
                searchInternetArchive(trimmed, page.coerceAtLeast(1))
            }
        } catch (_: TimeoutCancellationException) {
            emptyList()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Graceful offline degradation: return curated Blender Open Movies without failing OpenSources
            emptyList()
        }

        return (curatedMatches + iaMatches).distinctBy { it.canonicalId }
    }

    override suspend fun loadDetails(mediaId: String): MediaDetails {
        curatedCatalog.firstOrNull { it.mediaId == mediaId }?.let {
            return it.toMediaDetails()
        }

        if (enableInternetArchive && mediaId.startsWith(IA_PREFIX)) {
            val identifier = mediaId.removePrefix(IA_PREFIX)
            validateIaIdentifier(identifier)
            return loadInternetArchiveDetails(identifier)
        }

        throw NoSuchElementException("OpenSources media '$mediaId' not found")
    }

    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
        val curated = curatedCatalog.firstOrNull { it.mediaId == mediaId }
        if (curated != null) {
            val targetId = context.episodeId?.takeIf { it.isNotBlank() }
                ?: curated.episodes.firstOrNull()?.id
                ?: curated.mediaId
            val sources = curated.sourcesByTargetId[targetId]
                ?: return emptyList()
            val assetType = if (curated.mediaType == MediaType.MOVIE) "FEATURE_FILM" else "EPISODE"
            return sources.map { src ->
                PlaybackSource(
                    sourceId = src.sourceId,
                    providerId = PROVIDER_ID,
                    url = src.url,
                    container = src.container,
                    videoCodec = src.videoCodec,
                    audioCodec = src.audioCodec,
                    width = src.width,
                    height = src.height,
                    bitrateBps = src.bitrateBps,
                    drm = DrmType.NONE,
                    headers = emptyMap(),
                    subtitles = src.subtitles,
                    audioTracks = listOf(
                        AudioTrack(
                            trackId = "default",
                            lang = "en",
                            label = "English (AAC)",
                            codec = src.audioCodec,
                            channels = 2
                        )
                    ),
                    provenance = SourceProvenance(
                        providerId = PROVIDER_ID,
                        providerName = name,
                        sourceLabel = src.label,
                        isPersonalLibrary = false
                    ),
                    fps = src.fps,
                    assetType = assetType
                )
            }
        }

        if (enableInternetArchive && mediaId.startsWith(IA_PREFIX)) {
            val identifier = mediaId.removePrefix(IA_PREFIX)
            validateIaIdentifier(identifier)
            return resolveInternetArchive(identifier)
        }

        return emptyList()
    }

    override suspend fun healthCheck(): String {
        return "Curated catalog ready (${curatedCatalog.size} titles)"
    }

    private suspend fun fetchIaMetadataCached(identifier: String): JsonObject? {
        val now = clock()
        iaMetadataCache[identifier]?.let { cached ->
            if (now - cached.fetchedAtMs < IA_METADATA_TTL_MS) {
                return cached.root
            }
            iaMetadataCache.remove(identifier)
        }
        val body = httpFetcher.get("https://archive.org/metadata/$identifier")
        val root = json.parseToJsonElement(body) as? JsonObject ?: return null
        if (iaMetadataCache.size >= MAX_METADATA_CACHE_ENTRIES) {
            val expiredKeys = iaMetadataCache.entries
                .filter { now - it.value.fetchedAtMs >= IA_METADATA_TTL_MS }
                .map { it.key }
            expiredKeys.forEach { iaMetadataCache.remove(it) }
            if (iaMetadataCache.size >= MAX_METADATA_CACHE_ENTRIES) {
                iaMetadataCache.keys.firstOrNull()?.let { iaMetadataCache.remove(it) }
            }
        }
        iaMetadataCache[identifier] = CachedMetadata(now, root)
        return root
    }

    private suspend fun searchInternetArchive(query: String, page: Int): List<MediaResult> {
        val encodedQuery = URLEncoder.encode(
            "($query) AND mediatype:(movies)",
            StandardCharsets.UTF_8.name()
        )
        val url = "https://archive.org/advancedsearch.php?q=$encodedQuery" +
            "&fl[]=identifier&fl[]=title&fl[]=year&rows=10&page=$page&output=json"
        val body = httpFetcher.get(url)
        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val responseObj = root["response"] as? JsonObject ?: return emptyList()
        val docs = responseObj["docs"] as? JsonArray ?: return emptyList()

        return docs.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val identifier = obj.stringField("identifier") ?: return@mapNotNull null
            if (!IA_ID_REGEX.matches(identifier)) return@mapNotNull null
            val title = obj.stringField("title") ?: identifier
            if (isPreviewTitle(title) || isPreviewTitle(identifier)) return@mapNotNull null
            val year = (obj["year"] as? JsonPrimitive)?.let { y ->
                y.intOrNull ?: y.contentOrNull?.take(4)?.toIntOrNull()
            }
            val mediaId = "$IA_PREFIX$identifier"
            MediaResult(
                providerId = PROVIDER_ID,
                mediaId = mediaId,
                canonicalId = CanonicalId.format(PROVIDER_ID, mediaId),
                title = title,
                mediaType = MediaType.MOVIE,
                year = year,
                posterUrl = "https://archive.org/services/img/$identifier",
                backdropUrl = "https://archive.org/services/img/$identifier"
            )
        }
    }

    private suspend fun loadInternetArchiveDetails(identifier: String): MediaDetails {
        val root = fetchIaMetadataCached(identifier)
            ?: throw NoSuchElementException("Internet Archive metadata missing for '$identifier'")
        val metadata = root["metadata"] as? JsonObject
            ?: throw NoSuchElementException("Internet Archive metadata missing for '$identifier'")

        val title = metadata.stringField("title") ?: identifier
        val year = (metadata["year"] as? JsonPrimitive)?.let { y ->
            y.intOrNull ?: y.contentOrNull?.take(4)?.toIntOrNull()
        }
        val plot = metadata.stringField("description")
        val tags = when (val subj = metadata["subject"]) {
            is JsonArray -> subj.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }
            is JsonPrimitive -> subj.contentOrNull?.split(',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: emptyList()
            else -> emptyList()
        }

        val mediaId = "$IA_PREFIX$identifier"
        val imgUrl = "https://archive.org/services/img/$identifier"
        return MediaDetails(
            providerId = PROVIDER_ID,
            mediaId = mediaId,
            canonicalId = CanonicalId.format(PROVIDER_ID, mediaId),
            title = title,
            mediaType = MediaType.MOVIE,
            year = year,
            plot = plot,
            tags = tags.take(10),
            posterUrl = imgUrl,
            backdropUrl = imgUrl
        )
    }

    private suspend fun resolveInternetArchive(identifier: String): List<PlaybackSource> {
        val root = fetchIaMetadataCached(identifier) ?: return emptyList()
        val files = root["files"] as? JsonArray ?: return emptyList()

        val subtitles = files.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val fileName = obj.stringField("name") ?: return@mapNotNull null
            val lower = fileName.lowercase()
            val format = when {
                lower.endsWith(".vtt") -> "vtt"
                lower.endsWith(".srt") -> "srt"
                else -> return@mapNotNull null
            }
            SubtitleSource(
                trackId = "ia-sub-${fileName.hashCode().toUInt()}",
                lang = "en",
                label = fileName,
                url = "https://archive.org/download/$identifier/${encodePathSegments(fileName)}",
                format = format
            )
        }

        return files.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val fileName = obj.stringField("name") ?: return@mapNotNull null
            val lower = fileName.lowercase()
            val container = when {
                lower.endsWith(".mp4") -> MediaContainer.MP4
                lower.endsWith(".m3u8") -> MediaContainer.HLS
                lower.endsWith(".mkv") -> MediaContainer.MKV
                lower.endsWith(".ts") -> MediaContainer.TS
                else -> return@mapNotNull null
            }
            val inferredVideoCodec = when {
                lower.contains("av1") || lower.contains("av01") -> "av1"
                lower.contains("hevc") || lower.contains("h265") || lower.contains("x265") -> "hevc"
                else -> "h264"
            }
            val inferredAudioCodec = when {
                lower.contains("dts") -> "dts"
                lower.contains("truehd") -> "truehd"
                lower.contains("eac3") || lower.contains("ddp") -> "eac3"
                lower.contains("ac3") -> "ac3"
                else -> "aac"
            }
            val width = obj.stringField("width")?.toIntOrNull()
            val height = obj.stringField("height")?.toIntOrNull()
            val fps = (obj.stringField("fps") ?: obj.stringField("framerate"))
                ?.toDoubleOrNull()
                ?.roundToInt()
                ?.takeIf { it > 0 }
            val bitrateBps = parseIaBitrateBps(obj)
            val assetType = if (isPreviewTitle(fileName)) "CLIP" else "FEATURE_FILM"
            PlaybackSource(
                sourceId = "ia-$identifier-${fileName.hashCode().toUInt()}",
                providerId = PROVIDER_ID,
                url = "https://archive.org/download/$identifier/${encodePathSegments(fileName)}",
                container = container,
                videoCodec = inferredVideoCodec,
                audioCodec = inferredAudioCodec,
                width = width,
                height = height,
                bitrateBps = bitrateBps,
                drm = DrmType.NONE,
                subtitles = subtitles,
                provenance = SourceProvenance(
                    providerId = PROVIDER_ID,
                    providerName = name,
                    sourceLabel = "Internet Archive ($fileName)",
                    isPersonalLibrary = false,
                    metadataConfidence = SourceMetadataConfidence.HEURISTIC_INFERRED
                ),
                fps = fps,
                assetType = assetType
            )
        }
    }

    private fun parseIaBitrateBps(obj: JsonObject): Long? {
        val rawBitrate = obj.stringField("bitrate")?.toDoubleOrNull()
        if (rawBitrate != null && rawBitrate > 0.0) {
            return if (rawBitrate < 100_000.0) {
                (rawBitrate * 1000.0).toLong()
            } else {
                rawBitrate.toLong()
            }
        }
        val sizeBytes = obj.stringField("size")?.toLongOrNull()
        val lengthSec = obj.stringField("length")?.toDoubleOrNull()
        if (sizeBytes != null && sizeBytes > 0 && lengthSec != null && lengthSec > 1.0) {
            return ((sizeBytes * 8.0) / lengthSec).toLong()
        }
        return null
    }

    private fun validateIaIdentifier(identifier: String) {
        if (!IA_ID_REGEX.matches(identifier)) {
            throw IllegalArgumentException("Invalid Internet Archive identifier")
        }
    }

    private fun encodePathSegments(path: String): String {
        return path.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")
        }
    }

    private fun JsonObject.stringField(key: String): String? {
        val elem: JsonElement = this[key] ?: return null
        return when (elem) {
            is JsonArray -> (elem.firstOrNull() as? JsonPrimitive)?.contentOrNull
            is JsonPrimitive -> elem.contentOrNull
            else -> null
        }?.takeIf { it.isNotBlank() }
    }

    companion object {
        const val PROVIDER_ID = "opensources"
        private const val IA_PREFIX = "ia-"
        private const val IA_METADATA_TTL_MS = 10L * 60L * 1000L
        private const val MAX_METADATA_CACHE_ENTRIES = 128
        private val IA_ID_REGEX = Regex("""^[A-Za-z0-9._-]+$""")
        private val PREVIEW_TITLE_REGEX = Regex("""(?:^|[^a-z0-9])(trailer|teaser|clip|promo|tv\s*spot|sneak\s*peek)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)

        fun isPreviewTitle(text: String): Boolean = PREVIEW_TITLE_REGEX.containsMatchIn(text)
    }
}
