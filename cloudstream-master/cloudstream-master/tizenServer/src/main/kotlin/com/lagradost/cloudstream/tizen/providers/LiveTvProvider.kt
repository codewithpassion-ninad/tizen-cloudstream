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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@Serializable
data class LiveTvConfig(
    val playlistUrl: String = "",
    val name: String = "Live TV",
    val epgUrl: String? = null,
    val xtreamServerUrl: String? = null,
    val xtreamUsername: String? = null,
    val xtreamPassword: String? = null
)

data class LiveChannelEntry(
    val id: String,
    val name: String,
    val group: String,
    val logoUrl: String?,
    val streamUrl: String
)

@Serializable
data class V4LiveChannelDto(
    val id: String,
    val canonicalId: String,
    val providerId: String,
    val name: String,
    val group: String,
    val logoUrl: String? = null,
    val nowPlaying: EpgProgramInfo? = null,
    val upNext: EpgProgramInfo? = null
)

@Serializable
data class V4LiveChannelsResponse(
    val groups: List<String> = emptyList(),
    val channels: List<V4LiveChannelDto> = emptyList()
)

@Serializable
data class ChannelHealthResult(
    val channelId: String,
    val name: String,
    val healthy: Boolean,
    val httpStatus: Int? = null,
    val error: String? = null
)

/**
 * Generic, user-configured M3U Live TV adapter implementing ProviderCapability.LIVE.
 * Only loads operator-configured authorized playlists and enforces SsrfValidator on
 * both the playlist URL and every parsed stream URL.
 */
class LiveTvProvider(
    private val configProvider: () -> LiveTvConfig?,
    private val okHttpClient: OkHttpClient = SsrfAwareOkHttpFetcher.defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) : MediaProvider {

    override val id: String = PROVIDER_ID
    override val name: String
        get() = configProvider()?.name?.takeIf { it.isNotBlank() } ?: "Live TV"
    override val version: String = "1.0"
    override val kind: ProviderKind = ProviderKind.OFFICIAL_API
    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsSearch = true,
        supportsCatalog = true,
        supportsPlayback = true,
        supportsSubtitles = false
    )
    override val capabilitySet: Set<ProviderCapability> = setOf(
        ProviderCapability.CATALOG,
        ProviderCapability.SEARCH,
        ProviderCapability.DETAILS,
        ProviderCapability.PLAYBACK,
        ProviderCapability.LIVE
    )

    private val cacheLock = Any()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var cachedChannels: List<LiveChannelEntry> = emptyList()

    @Volatile
    private var cachedSourceKey: String? = null

    @Volatile
    private var cachedEpg: Map<String, ChannelEpgWindow> = emptyMap()

    @Volatile
    private var cachedEpgUrl: String? = null

    @Volatile
    private var cachedEpgFetchedAtMs: Long = 0L

    fun invalidateCache() {
        synchronized(cacheLock) {
            cachedChannels = emptyList()
            cachedSourceKey = null
            cachedEpg = emptyMap()
            cachedEpgUrl = null
            cachedEpgFetchedAtMs = 0L
        }
    }

    private suspend fun loadChannels(): List<LiveChannelEntry> {
        val cfg = configProvider() ?: return emptyList()
        val playlistUrl = cfg.playlistUrl.trim()
        val xtreamServer = cfg.xtreamServerUrl?.trim()?.trimEnd('/').orEmpty()
        val xtreamUser = cfg.xtreamUsername?.trim().orEmpty()
        val xtreamPass = cfg.xtreamPassword?.trim().orEmpty()

        val useXtream = xtreamServer.isNotBlank() && xtreamUser.isNotBlank() && xtreamPass.isNotBlank()
        if (!useXtream && playlistUrl.isBlank()) return emptyList()

        val sourceKey = if (useXtream) "xtream:$xtreamServer:$xtreamUser" else "m3u:$playlistUrl"
        synchronized(cacheLock) {
            if (cachedSourceKey == sourceKey && cachedChannels.isNotEmpty()) {
                return cachedChannels
            }
        }

        val parsed = if (useXtream) {
            loadXtreamChannels(xtreamServer, xtreamUser, xtreamPass)
        } else {
            ssrfValidator.validate(playlistUrl)
            val req = Request.Builder()
                .url(playlistUrl)
                .header("User-Agent", "CloudStreamTizen/4.1")
                .get()
                .build()
            val text = ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Live TV playlist HTTP ${resp.code}")
                resp.readTextCancellable()
            }
            parseM3uPlaylist(text, ssrfValidator)
        }

        synchronized(cacheLock) {
            cachedSourceKey = sourceKey
            cachedChannels = parsed
        }
        return parsed
    }

    private suspend fun loadXtreamChannels(
        serverBase: String,
        username: String,
        password: String
    ): List<LiveChannelEntry> {
        ssrfValidator.validate(serverBase)
        val encUser = URLEncoder.encode(username, StandardCharsets.UTF_8.name())
        val encPass = URLEncoder.encode(password, StandardCharsets.UTF_8.name())

        val catUrl = "$serverBase/player_api.php?username=$encUser&password=$encPass&action=get_live_categories"
        val catNames = runCatching {
            val req = Request.Builder().url(catUrl).header("Accept", "application/json").get().build()
            ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                if (!resp.isSuccessful) emptyMap()
                else {
                    json.parseToJsonElement(resp.readTextCancellable()).jsonArray.associate { el ->
                        val obj = el.jsonObject
                        val cid = obj["category_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val cname = obj["category_name"]?.jsonPrimitive?.contentOrNull ?: "General"
                        cid to cname
                    }
                }
            }
        }.getOrDefault(emptyMap())

        val streamsUrl = "$serverBase/player_api.php?username=$encUser&password=$encPass&action=get_live_streams"
        val req = Request.Builder().url(streamsUrl).header("Accept", "application/json").get().build()
        val streamsBody = ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Xtream live streams HTTP ${resp.code}")
            resp.readTextCancellable()
        }

        return json.parseToJsonElement(streamsBody).jsonArray.mapNotNull { el ->
            val obj = el.jsonObject
            val streamId = obj["stream_id"]?.jsonPrimitive?.intOrNull?.toString()
                ?: obj["stream_id"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val chName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val catId = obj["category_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val group = catNames[catId] ?: "General"
            val logo = obj["stream_icon"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val streamUrl = "$serverBase/live/$encUser/$encPass/$streamId.m3u8"
            if (runCatching { ssrfValidator.validate(streamUrl) }.isFailure) return@mapNotNull null
            LiveChannelEntry(
                id = "xtream-$streamId",
                name = chName,
                group = group,
                logoUrl = logo,
                streamUrl = streamUrl
            )
        }
    }

    private suspend fun loadEpgMap(): Map<String, ChannelEpgWindow> {
        val epgUrl = configProvider()?.epgUrl?.trim()?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val now = System.currentTimeMillis()
        synchronized(cacheLock) {
            if (cachedEpgUrl == epgUrl && (now - cachedEpgFetchedAtMs) < EPG_CACHE_TTL_MS && cachedEpg.isNotEmpty()) {
                return cachedEpg
            }
        }
        ssrfValidator.validate(epgUrl)
        val req = Request.Builder().url(epgUrl).header("User-Agent", "CloudStreamTizen/4.1").get().build()
        val xmlText = runCatching {
            ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                if (!resp.isSuccessful) return emptyMap()
                resp.readTextCancellable()
            }
        }.getOrNull() ?: return emptyMap()

        val parsed = XmltvEpgParser.parse(xmlText, now)
        synchronized(cacheLock) {
            cachedEpgUrl = epgUrl
            cachedEpg = parsed
            cachedEpgFetchedAtMs = now
        }
        return parsed
    }

    suspend fun getGroupedChannels(groupFilter: String? = null): V4LiveChannelsResponse {
        val all = loadChannels()
        val epgMap = loadEpgMap()
        val groups = all.map { it.group }.distinct().sorted()
        val trimmedGroup = groupFilter?.trim()?.takeIf { it.isNotEmpty() && !it.equals("all", ignoreCase = true) }
        val filtered = if (trimmedGroup == null) {
            all
        } else {
            all.filter { it.group.equals(trimmedGroup, ignoreCase = true) }
        }
        val channels = filtered.map { ch ->
            val epg = epgMap[ch.id]
            V4LiveChannelDto(
                id = ch.id,
                canonicalId = CanonicalId.format(id, ch.id),
                providerId = id,
                name = ch.name,
                group = ch.group,
                logoUrl = ch.logoUrl,
                nowPlaying = epg?.nowPlaying,
                upNext = epg?.upNext
            )
        }
        return V4LiveChannelsResponse(groups = groups, channels = channels)
    }

    suspend fun checkChannelHealth(limit: Int = 20): List<ChannelHealthResult> {
        val sample = loadChannels().take(limit.coerceIn(1, 50))
        return sample.map { ch ->
            try {
                ssrfValidator.validate(ch.streamUrl)
                val req = Request.Builder().url(ch.streamUrl).head().build()
                ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                    ChannelHealthResult(
                        channelId = ch.id,
                        name = ch.name,
                        healthy = resp.isSuccessful || resp.code == 405,
                        httpStatus = resp.code
                    )
                }
            } catch (t: Throwable) {
                ChannelHealthResult(
                    channelId = ch.id,
                    name = ch.name,
                    healthy = false,
                    error = t.message ?: t::class.java.simpleName
                )
            }
        }
    }

    override suspend fun listCatalogCategories(): List<CatalogCategory> {
        val groups = loadChannels().map { it.group }.distinct().sorted()
        return listOf(CatalogCategory(id = "all", title = "All Channels")) +
            groups.map { g -> CatalogCategory(id = g, title = g) }
    }

    override suspend fun getCatalog(category: String, page: Int): CatalogPage {
        val all = loadChannels()
        val filtered = if (category.isBlank() || category == "all" || category == "featured") {
            all
        } else {
            all.filter { it.group.equals(category, ignoreCase = true) }
        }
        val items = filtered.map { ch ->
            MediaResult(
                providerId = id,
                mediaId = ch.id,
                canonicalId = CanonicalId.format(id, ch.id),
                title = ch.name,
                mediaType = MediaType.LIVE,
                posterUrl = ch.logoUrl,
                backdropUrl = ch.logoUrl
            )
        }
        return CatalogPage(category = category, page = page, items = items)
    }

    override suspend fun search(query: String, page: Int): List<MediaResult> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return loadChannels()
            .filter { it.name.lowercase().contains(q) || it.group.lowercase().contains(q) }
            .map { ch ->
                MediaResult(
                    providerId = id,
                    mediaId = ch.id,
                    canonicalId = CanonicalId.format(id, ch.id),
                    title = ch.name,
                    mediaType = MediaType.LIVE,
                    posterUrl = ch.logoUrl,
                    backdropUrl = ch.logoUrl
                )
            }
    }

    override suspend fun loadDetails(mediaId: String): MediaDetails {
        val ch = loadChannels().firstOrNull { it.id == mediaId }
            ?: throw NoSuchElementException("Live channel '$mediaId' not found")
        return MediaDetails(
            providerId = id,
            mediaId = ch.id,
            canonicalId = CanonicalId.format(id, ch.id),
            title = ch.name,
            mediaType = MediaType.LIVE,
            plot = "Live channel • ${ch.group}",
            posterUrl = ch.logoUrl,
            backdropUrl = ch.logoUrl,
            tags = listOf("LIVE", ch.group)
        )
    }

    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
        val ch = loadChannels().firstOrNull { it.id == mediaId } ?: return emptyList()
        if (runCatching { ssrfValidator.validate(ch.streamUrl) }.isFailure) return emptyList()
        val clean = ch.streamUrl.substringBefore('?').lowercase()
        val container = when {
            clean.endsWith(".m3u8") -> MediaContainer.HLS
            clean.endsWith(".ts") -> MediaContainer.TS
            else -> MediaContainer.HLS
        }
        return listOf(
            PlaybackSource(
                sourceId = "live-${ch.id}",
                providerId = id,
                url = ch.streamUrl,
                container = container,
                drm = DrmType.NONE,
                provenance = SourceProvenance(
                    providerId = id,
                    providerName = name,
                    sourceLabel = "${ch.group} • Live",
                    isPersonalLibrary = false,
                    metadataConfidence = SourceMetadataConfidence.PROVIDER_DECLARED
                ),
                assetType = "LIVE"
            )
        )
    }

    companion object {
        const val PROVIDER_ID = "livetv-m3u"
        private const val EPG_CACHE_TTL_MS = 15L * 60L * 1000L
        private val LOGO_REGEX = Regex("""tvg-logo="([^"]*)"""")
        private val GROUP_REGEX = Regex("""group-title="([^"]*)"""")
        private val ID_REGEX = Regex("""tvg-id="([^"]*)"""")

        fun parseM3uPlaylist(
            raw: String,
            ssrfValidator: SsrfValidator = SsrfValidator()
        ): List<LiveChannelEntry> {
            val lines = raw.replace("\r\n", "\n").replace("\r", "\n").lines()
            val out = mutableListOf<LiveChannelEntry>()
            var pendingName: String? = null
            var pendingGroup = "General"
            var pendingLogo: String? = null
            var pendingId: String? = null

            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#EXTM3U")) continue
                if (line.startsWith("#EXTINF:")) {
                    pendingLogo = LOGO_REGEX.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    pendingGroup = GROUP_REGEX.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "General"
                    pendingId = ID_REGEX.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    pendingName = line.substringAfterLast(',').trim().takeIf { it.isNotBlank() }
                } else if (!line.startsWith("#") && pendingName != null) {
                    val isValidUrl = (line.startsWith("http://", true) || line.startsWith("https://", true)) &&
                        runCatching { ssrfValidator.validate(line) }.isSuccess
                    if (isValidUrl) {
                        val safeId = pendingId ?: "ch-${out.size + 1}-${pendingName.hashCode().toUInt()}"
                        out += LiveChannelEntry(
                            id = safeId,
                            name = pendingName,
                            group = pendingGroup,
                            logoUrl = pendingLogo,
                            streamUrl = line
                        )
                    }
                    pendingName = null
                    pendingGroup = "General"
                    pendingLogo = null
                    pendingId = null
                }
            }
            return out
        }
    }
}
