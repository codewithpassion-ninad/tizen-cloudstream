package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Wraps a vetted CloudStream [MainAPI] instance into the canonical [MediaProvider] contract.
 * Raw upstream URLs stay server-internal inside [PlaybackSource]; [mediaId]s use URL-safe Base64.
 */
class CloudStreamCompatProvider(
    private val api: MainAPI,
    override val id: String = toProviderId(api.name)
) : MediaProvider {

    override val name: String = api.name
    override val version: String = "cs-compat-1.0"
    override val kind: ProviderKind = ProviderKind.CLOUDSTREAM_COMPAT
    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsSearch = true,
        supportsCatalog = api.hasMainPage,
        supportsPlayback = true,
        supportsSubtitles = true
    )

    override val isVideoClipPlatform: Boolean =
        isVideoClipPluginName(api.name) || api.supportedTypes == setOf(TvType.Live)

    override val capabilitySet: Set<ProviderCapability>
        get() = buildSet {
            addAll(super.capabilitySet)
            if (TvType.Live in api.supportedTypes) {
                add(ProviderCapability.LIVE)
            }
        }

    override suspend fun listCatalogCategories(): List<CatalogCategory> {
        if (!api.hasMainPage) return emptyList()
        return api.mainPage.mapIndexed { idx, mp ->
            CatalogCategory(
                id = idx.toString(),
                title = mp.name.ifBlank { api.name }
            )
        }
    }

    override suspend fun getCatalog(category: String, page: Int): CatalogPage {
        if (!api.hasMainPage) return CatalogPage(category, page, emptyList(), false)
        val idx = category.toIntOrNull() ?: 0
        val mp = api.mainPage.getOrNull(idx) ?: api.mainPage.firstOrNull()
            ?: return CatalogPage(category, page, emptyList(), false)
        val req = MainPageRequest(mp.name, mp.data, mp.horizontalImages)
        val res = api.getMainPage(page, req)
            ?: return CatalogPage(category, page, emptyList(), false)
        val items = res.items.flatMap { it.list }.map { it.toMediaResult() }
        return CatalogPage(category = category, page = page, items = items, hasNext = res.hasNext)
    }

    override suspend fun search(query: String, page: Int): List<MediaResult> {
        if (page > 1) return emptyList()
        val list = api.search(query) ?: return emptyList()
        return list.map { it.toMediaResult() }
    }

    override suspend fun loadDetails(mediaId: String): MediaDetails {
        val rawUrl = decodeId(mediaId)
        val res = api.load(rawUrl)
            ?: throw NoSuchElementException("Title not found in ${api.name}")

        val mediaType = res.type.toCanonicalMediaType()
        val episodes = when (res) {
            is TvSeriesLoadResponse -> res.episodes.mapIndexed { idx, ep ->
                EpisodeInfo(
                    id = encodeId(ep.data),
                    mediaId = encodeId(ep.data),
                    title = ep.name ?: "Episode ${ep.episode ?: (idx + 1)}",
                    season = ep.season,
                    episode = ep.episode,
                    durationMs = ep.runTime?.let { it.toLong() * 60_000L },
                    posterUrl = ep.posterUrl,
                    plot = ep.description
                )
            }
            is AnimeLoadResponse -> res.episodes.entries.flatMap { (dub, list) ->
                list.mapIndexed { idx, ep ->
                    EpisodeInfo(
                        id = encodeId(ep.data),
                        mediaId = encodeId(ep.data),
                        title = "[${dub.name}] ${ep.name ?: "Episode ${ep.episode ?: (idx + 1)}"}",
                        season = ep.season,
                        episode = ep.episode,
                        durationMs = ep.runTime?.let { it.toLong() * 60_000L },
                        posterUrl = ep.posterUrl,
                        plot = ep.description
                    )
                }
            }
            else -> emptyList()
        }

        return MediaDetails(
            providerId = id,
            mediaId = mediaId,
            canonicalId = CanonicalId.format(id, mediaId),
            title = res.name,
            mediaType = mediaType,
            year = res.year,
            plot = res.plot,
            tags = res.tags ?: emptyList(),
            durationMs = res.duration?.let { it.toLong() * 60_000L },
            posterUrl = res.posterUrl,
            backdropUrl = res.backgroundPosterUrl ?: res.posterUrl,
            episodes = episodes
        )
    }

    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
        val targetId = context.episodeId?.takeIf { it.isNotBlank() } ?: run {
            val raw = decodeId(mediaId)
            val loaded = runCatching { api.load(raw) }.getOrNull()
            when (loaded) {
                is MovieLoadResponse -> loaded.dataUrl
                is LiveStreamLoadResponse -> loaded.dataUrl
                else -> raw
            }
        }
        val dataStr = if (targetId == context.episodeId && targetId != null) decodeId(targetId) else (targetId ?: decodeId(mediaId))

        val links = mutableListOf<ExtractorLink>()
        val subs = mutableListOf<SubtitleFile>()
        api.loadLinks(
            data = dataStr,
            isCasting = false,
            subtitleCallback = { sub -> synchronized(subs) { subs += sub } },
            callback = { link -> synchronized(links) { links += link } }
        )

        val subSources = subs.mapIndexed { idx, s ->
            SubtitleSource(
                trackId = "cs-sub-$idx",
                lang = s.lang.ifBlank { "en" },
                label = s.lang.ifBlank { "Subtitle ${idx + 1}" },
                url = s.url,
                format = if (s.url.contains(".srt", ignoreCase = true)) "srt" else "vtt"
            )
        }

        return links.filter { it.url.isNotBlank() }.mapIndexed { idx, link ->
            val headers = buildMap {
                putAll(link.headers)
                if (link.referer.isNotBlank() && !containsKey("Referer")) {
                    put("Referer", link.referer)
                }
            }
            val cleanPath = link.url.substringBefore('?').substringBefore('#').lowercase()
            val container = when {
                link.type == ExtractorLinkType.M3U8 || cleanPath.endsWith(".m3u8") -> MediaContainer.HLS
                link.type == ExtractorLinkType.DASH || cleanPath.endsWith(".mpd") -> MediaContainer.DASH
                cleanPath.endsWith(".mkv") -> MediaContainer.MKV
                cleanPath.endsWith(".ts") -> MediaContainer.TS
                else -> MediaContainer.MP4
            }
            val hints = parseLinkHints(link)
            PlaybackSource(
                sourceId = "$id-$idx-${link.url.hashCode().toUInt()}",
                providerId = id,
                url = link.url,
                container = container,
                videoCodec = hints.videoCodec,
                audioCodec = hints.audioCodec,
                width = hints.width,
                height = hints.height,
                drm = DrmType.NONE,
                headers = headers,
                subtitles = subSources,
                provenance = SourceProvenance(
                    providerId = id,
                    providerName = name,
                    sourceLabel = "${link.source} • ${link.name}",
                    isPersonalLibrary = false,
                    metadataConfidence = SourceMetadataConfidence.HEURISTIC_INFERRED
                ),
                assetType = hints.assetType
            )
        }
    }

    private fun SearchResponse.toMediaResult(): MediaResult {
        val encoded = encodeId(url)
        val pid = this@CloudStreamCompatProvider.id
        return MediaResult(
            providerId = pid,
            mediaId = encoded,
            canonicalId = CanonicalId.format(pid, encoded),
            title = name,
            mediaType = type.toCanonicalMediaType(),
            year = null,
            posterUrl = posterUrl,
            backdropUrl = posterUrl
        )
    }

    private fun TvType?.toCanonicalMediaType(): MediaType = when (this) {
        TvType.TvSeries, TvType.AsianDrama, TvType.Documentary -> MediaType.SERIES
        TvType.Anime, TvType.AnimeMovie, TvType.OVA -> MediaType.ANIME
        TvType.Live -> MediaType.LIVE
        else -> MediaType.MOVIE
    }

    companion object {
        private data class LinkHints(
            val width: Int?,
            val height: Int?,
            val videoCodec: String?,
            val audioCodec: String?,
            val assetType: String
        )

        private val RES_2160_REGEX = Regex("""(?:^|[^a-z0-9])(?:2160p?|4k|uhd)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val RES_1440_REGEX = Regex("""(?:^|[^a-z0-9])1440p?(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val RES_1080_REGEX = Regex("""(?:^|[^a-z0-9])1080p?(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val RES_720_REGEX = Regex("""(?:^|[^a-z0-9])720p?(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val RES_480_REGEX = Regex("""(?:^|[^a-z0-9])480p?(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val RES_360_REGEX = Regex("""(?:^|[^a-z0-9])360p?(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)

        private val AV1_REGEX = Regex("""(?:^|[^a-z0-9])(?:av1|av01)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val DV_REGEX = Regex("""(?:^|[^a-z0-9])(?:dvh1|dvhe|dolby\s*vision|dovi)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val HEVC_REGEX = Regex("""(?:^|[^a-z0-9])(?:hevc|h\.?265|x265|hvc1|hev1)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val VP9_REGEX = Regex("""(?:^|[^a-z0-9])(?:vp9|vp09)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val H264_REGEX = Regex("""(?:^|[^a-z0-9])(?:h\.?264|x264|avc1?)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)

        private val DTS_REGEX = Regex("""(?:^|[^a-z0-9])(?:dts-?hd|dts-?x|dtsx|dtsma|dts)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val TRUEHD_REGEX = Regex("""(?:^|[^a-z0-9])(?:truehd|true-hd|mlp)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val EAC3_REGEX = Regex("""(?:^|[^a-z0-9])(?:eac3|e-ac-3|ddp|dd\+)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val AC3_REGEX = Regex("""(?:^|[^a-z0-9])(?:ac3|ac-3|dd5\.?1)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val OPUS_REGEX = Regex("""(?:^|[^a-z0-9])opus(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val AAC_REGEX = Regex("""(?:^|[^a-z0-9])(?:aac|mp4a)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)

        private val PREVIEW_REGEX = Regex("""(?:^|[^a-z0-9])(?:trailer|teaser|clip|promo|sneak\s*peek)(?=$|[^a-z0-9])""", RegexOption.IGNORE_CASE)
        private val VIDEO_CLIP_PLATFORMS = setOf("youtube", "twitch", "dailymotion", "invidious")

        fun isVideoClipPluginName(name: String): Boolean {
            val lower = name.trim().lowercase()
            return VIDEO_CLIP_PLATFORMS.any { lower.contains(it) }
        }

        private fun parseLinkHints(link: ExtractorLink): LinkHints {
            val hintText = "${link.name} ${link.source} ${link.url}"
            val hintedHeight = when {
                RES_2160_REGEX.containsMatchIn(hintText) -> 2160
                RES_1440_REGEX.containsMatchIn(hintText) -> 1440
                RES_1080_REGEX.containsMatchIn(hintText) -> 1080
                RES_720_REGEX.containsMatchIn(hintText) -> 720
                RES_480_REGEX.containsMatchIn(hintText) -> 480
                RES_360_REGEX.containsMatchIn(hintText) -> 360
                else -> null
            }
            val qualityHeight = link.quality.takeIf { it in 144..4320 }
            val height = when {
                hintedHeight != null && (qualityHeight == null || hintedHeight > qualityHeight) -> hintedHeight
                qualityHeight != null -> qualityHeight
                else -> hintedHeight
            }
            val width = height?.let { (it * 16) / 9 }

            val videoCodec = when {
                AV1_REGEX.containsMatchIn(hintText) -> "av1"
                DV_REGEX.containsMatchIn(hintText) -> "dolbyvision"
                HEVC_REGEX.containsMatchIn(hintText) -> "hevc"
                VP9_REGEX.containsMatchIn(hintText) -> "vp9"
                H264_REGEX.containsMatchIn(hintText) -> "h264"
                else -> null
            }

            val audioCodec = when {
                DTS_REGEX.containsMatchIn(hintText) -> "dts"
                TRUEHD_REGEX.containsMatchIn(hintText) -> "truehd"
                EAC3_REGEX.containsMatchIn(hintText) -> "eac3"
                AC3_REGEX.containsMatchIn(hintText) -> "ac3"
                OPUS_REGEX.containsMatchIn(hintText) -> "opus"
                AAC_REGEX.containsMatchIn(hintText) -> "aac"
                else -> null
            }

            val assetType = if (PREVIEW_REGEX.containsMatchIn(link.name)) "CLIP" else "FEATURE_FILM"
            return LinkHints(
                width = width,
                height = height,
                videoCodec = videoCodec,
                audioCodec = audioCodec,
                assetType = assetType
            )
        }

        fun toProviderId(apiName: String): String {
            val slug = apiName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            return "cs-${slug.ifBlank { "plugin" }}"
        }

        fun encodeId(raw: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))

        fun decodeId(encoded: String): String {
            return runCatching {
                String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8)
            }.getOrDefault(encoded)
        }
    }
}
