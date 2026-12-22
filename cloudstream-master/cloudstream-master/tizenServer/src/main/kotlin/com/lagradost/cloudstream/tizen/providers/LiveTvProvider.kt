package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class LiveTvConfig(
    val playlistUrl: String,
    val name: String = "Live TV"
)

data class LiveChannelEntry(
    val id: String,
    val name: String,
    val group: String,
    val logoUrl: String?,
    val streamUrl: String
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

    @Volatile
    private var cachedChannels: List<LiveChannelEntry> = emptyList()

    @Volatile
    private var cachedPlaylistUrl: String? = null

    fun invalidateCache() {
        synchronized(cacheLock) {
            cachedChannels = emptyList()
            cachedPlaylistUrl = null
        }
    }

    private suspend fun loadChannels(): List<LiveChannelEntry> {
        val cfg = configProvider()?.takeIf { it.playlistUrl.isNotBlank() } ?: return emptyList()
        val targetUrl = cfg.playlistUrl.trim()
        synchronized(cacheLock) {
            if (cachedPlaylistUrl == targetUrl && cachedChannels.isNotEmpty()) {
                return cachedChannels
            }
        }
        ssrfValidator.validate(targetUrl)
        val req = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", "CloudStreamTizen/4.1")
            .get()
            .build()
        val text = ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Live TV playlist HTTP ${resp.code}")
            resp.readTextCancellable()
        }
        val parsed = parseM3uPlaylist(text, ssrfValidator)
        synchronized(cacheLock) {
            cachedPlaylistUrl = targetUrl
            cachedChannels = parsed
        }
        return parsed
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
