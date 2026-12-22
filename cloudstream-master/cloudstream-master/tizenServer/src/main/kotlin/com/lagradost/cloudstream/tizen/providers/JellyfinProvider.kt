package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.api.JellyfinConfigPayload
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

class JellyfinAuthException(
    message: String,
    val statusCode: Int
) : IOException(message)

class JellyfinProvider(
    private val config: JellyfinConfigPayload,
    override val name: String = "Jellyfin",
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) : MediaProvider, PersonalLibraryProvider {

    override val id: String = PROVIDER_ID
    override val version: String = "4.1"
    override val kind: ProviderKind = ProviderKind.PERSONAL_LIBRARY
    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsSearch = true,
        supportsCatalog = true,
        supportsPlayback = true,
        supportsSubtitles = true
    )

    override val capabilitySet: Set<ProviderCapability> = setOf(
        ProviderCapability.SEARCH,
        ProviderCapability.CATALOG,
        ProviderCapability.DETAILS,
        ProviderCapability.PLAYBACK,
        ProviderCapability.SUBTITLES,
        ProviderCapability.PERSONAL_LIBRARY
    )

    private val baseUrl: String = config.serverUrl.trim().trimEnd('/')
    private val cachedUserId = AtomicReference<String?>(config.userId.trim().takeIf { it.isNotEmpty() })

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun listCatalogCategories(): List<CatalogCategory> = listOf(
        CatalogCategory(id = "featured", title = "$name Library"),
        CatalogCategory(id = "movies", title = "$name Movies"),
        CatalogCategory(id = "series", title = "$name Series")
    )

    override suspend fun getCatalog(category: String, page: Int): CatalogPage {
        val safePage = page.coerceAtLeast(1)
        val startIndex = (safePage - 1) * PAGE_SIZE
        val userId = resolveUserId()
        val includeTypes = when (category.lowercase()) {
            "movies" -> "Movie"
            "series" -> "Series"
            else -> "Movie,Series"
        }

        val prefix = if (userId != null) "$baseUrl/Users/${encodeSegment(userId)}/Items" else "$baseUrl/Items"
        val url = "$prefix?IncludeItemTypes=$includeTypes&Recursive=true" +
            "&SortBy=DateCreated,SortName&SortOrder=Descending" +
            "&Fields=Overview,Genres,RunTimeTicks,ProductionYear,ImageTags,BackdropImageTags" +
            "&StartIndex=$startIndex&Limit=$PAGE_SIZE"

        val body = executeGet(url)
        val root = json.parseToJsonElement(body) as? JsonObject ?: return CatalogPage(category, safePage, emptyList(), false)
        val items = (root["Items"] as? JsonArray)?.mapNotNull { elem ->
            (elem as? JsonObject)?.let(::parseMediaResult)
        } ?: emptyList()
        val totalCount = (root["TotalRecordCount"] as? JsonPrimitive)?.intOrNull ?: items.size
        val hasNext = startIndex + items.size < totalCount

        return CatalogPage(
            category = category,
            page = safePage,
            items = items,
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String, page: Int): List<MediaResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val safePage = page.coerceAtLeast(1)
        val startIndex = (safePage - 1) * PAGE_SIZE
        val userId = resolveUserId()
        val encodedQuery = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())

        val prefix = if (userId != null) "$baseUrl/Users/${encodeSegment(userId)}/Items" else "$baseUrl/Items"
        val url = "$prefix?SearchTerm=$encodedQuery&IncludeItemTypes=Movie,Series&Recursive=true" +
            "&Fields=Overview,Genres,RunTimeTicks,ProductionYear,ImageTags,BackdropImageTags" +
            "&StartIndex=$startIndex&Limit=$PAGE_SIZE"

        val body = executeGet(url)
        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        return (root["Items"] as? JsonArray)?.mapNotNull { elem ->
            (elem as? JsonObject)?.let(::parseMediaResult)
        } ?: emptyList()
    }

    override suspend fun loadDetails(mediaId: String): MediaDetails {
        val safeId = sanitizeId(mediaId)
        val userId = resolveUserId()
        val prefix = if (userId != null) {
            "$baseUrl/Users/${encodeSegment(userId)}/Items/${encodeSegment(safeId)}"
        } else {
            "$baseUrl/Items/${encodeSegment(safeId)}"
        }
        val url = "$prefix?Fields=Overview,Genres,RunTimeTicks,ProductionYear,ImageTags,BackdropImageTags"
        val body = executeGet(url)
        val obj = json.parseToJsonElement(body) as? JsonObject
            ?: throw NoSuchElementException("Jellyfin item '$safeId' not found")

        val idVal = obj.str("Id") ?: safeId
        val title = obj.str("Name") ?: idVal
        val typeStr = obj.str("Type") ?: "Movie"
        val mediaType = mapMediaType(typeStr)
        val year = obj.int("ProductionYear")
        val plot = obj.str("Overview")
        val tags = (obj["Genres"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
        val durationMs = obj.long("RunTimeTicks")?.let { it / TICKS_PER_MS }
        val posterUrl = buildPosterUrl(idVal, obj)
        val backdropUrl = buildBackdropUrl(idVal, obj)

        val episodes = if (mediaType == MediaType.SERIES) {
            fetchSeriesEpisodes(idVal, userId)
        } else {
            emptyList()
        }

        return MediaDetails(
            providerId = PROVIDER_ID,
            mediaId = idVal,
            canonicalId = CanonicalId.format(PROVIDER_ID, idVal),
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

    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
        val safeTargetId = sanitizeId(context.episodeId?.takeIf { it.isNotBlank() } ?: mediaId)
        val userId = resolveUserId()
        val userQuery = if (userId != null) "?UserId=${encodeSegment(userId)}" else ""
        val url = "$baseUrl/Items/${encodeSegment(safeTargetId)}/PlaybackInfo$userQuery"

        val maxBitrate = context.maxBitrateBps.coerceAtMost(20_000_000L)
        val maxW = context.maxWidth.coerceAtMost(1920)
        val maxH = context.maxHeight.coerceAtMost(1080)
        val deviceProfileBody = """
            {
              "DeviceProfile": {
                "MaxStreamingBitrate": $maxBitrate,
                "MaxStaticBitrate": $maxBitrate,
                "MusicStreamingTranscodingBitrate": 192000,
                "DirectPlayProfiles": [
                  { "Container": "mp4,m4v,mkv,ts", "Type": "Video", "VideoCodec": "h264,hevc,vp9", "AudioCodec": "aac,ac3,eac3,mp3,opus", "MaxWidth": $maxW, "MaxHeight": $maxH }
                ],
                "TranscodingProfiles": [
                  { "Container": "ts", "Type": "Video", "VideoCodec": "h264", "AudioCodec": "aac", "Protocol": "hls", "MaxWidth": $maxW, "MaxHeight": $maxH, "MaxAudioChannels": "2" }
                ],
                "CodecProfiles": [
                  { "Type": "Video", "Codec": "h264", "Conditions": [{ "Condition": "LessThanEqual", "Property": "VideoLevel", "Value": "41" }, { "Condition": "LessThanEqual", "Property": "Width", "Value": "$maxW" }, { "Condition": "LessThanEqual", "Property": "Height", "Value": "$maxH" }] },
                  { "Type": "Video", "Codec": "hevc", "Conditions": [{ "Condition": "LessThanEqual", "Property": "VideoLevel", "Value": "123" }, { "Condition": "LessThanEqual", "Property": "Width", "Value": "$maxW" }, { "Condition": "LessThanEqual", "Property": "Height", "Value": "$maxH" }] }
                ]
              }
            }
        """.trimIndent()

        val body = executePost(url, deviceProfileBody)
        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val mediaSources = root["MediaSources"] as? JsonArray ?: return emptyList()

        val results = mutableListOf<PlaybackSource>()
        for (msElem in mediaSources) {
            val ms = msElem as? JsonObject ?: continue
            val sourceId = ms.str("Id") ?: safeTargetId
            val rawContainer = ms.str("Container")
            val container = mapContainer(rawContainer)

            val streams = (ms["MediaStreams"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
            val videoStream = streams.firstOrNull { it.str("Type").equals("Video", ignoreCase = true) }
            val audioStreams = streams.filter { it.str("Type").equals("Audio", ignoreCase = true) }
            val subtitleStreams = streams.filter { it.str("Type").equals("Subtitle", ignoreCase = true) }

            val videoCodec = videoStream?.str("Codec")
            val width = videoStream?.int("Width")
            val height = videoStream?.int("Height")
            val bitrateBps = ms.long("Bitrate") ?: videoStream?.long("BitRate")
            val fps = (videoStream?.double("AverageFrameRate") ?: videoStream?.double("RealFrameRate"))
                ?.roundToInt()
                ?.takeIf { it > 0 }
            val videoLevel = videoStream?.double("Level")?.roundToInt() ?: videoStream?.int("Level")
            val videoRangeRaw = videoStream?.str("VideoRange")
            val videoRangeType = videoStream?.str("VideoRangeType")
            val videoRange = when {
                videoRangeType?.contains("DOVI", ignoreCase = true) == true ||
                    videoRangeRaw?.contains("DOVI", ignoreCase = true) == true ||
                    videoRangeRaw?.contains("DolbyVision", ignoreCase = true) == true -> "DOVI"
                !videoRangeRaw.isNullOrBlank() -> videoRangeRaw.uppercase()
                else -> null
            }

            val audioTracks = audioStreams.mapIndexed { idx, a ->
                val trackIndex = a.int("Index")?.toString() ?: idx.toString()
                val lang = a.str("Language") ?: "und"
                val codec = a.str("Codec")
                val label = a.str("DisplayTitle") ?: a.str("Title") ?: "$lang (${codec ?: "audio"})"
                val channels = a.int("Channels")
                AudioTrack(
                    trackId = trackIndex,
                    lang = lang,
                    label = label,
                    codec = codec,
                    channels = channels
                )
            }

            val primaryAudioCodec = audioTracks.firstOrNull()?.codec

            val subtitles = subtitleStreams.mapIndexedNotNull { idx, sub ->
                val subIndex = sub.int("Index") ?: idx
                val rawCodec = sub.str("Codec")?.lowercase()
                val format = when (rawCodec) {
                    "srt", "subrip" -> "srt"
                    "ass", "ssa" -> "ass"
                    "vtt", "webvtt", null -> "vtt"
                    else -> "vtt"
                }
                val deliveryUrl = sub.str("DeliveryUrl")
                val subUrl = if (!deliveryUrl.isNullOrBlank()) {
                    resolveAgainstBase(deliveryUrl)
                } else {
                    "$baseUrl/Videos/${encodeSegment(safeTargetId)}/${encodeSegment(sourceId)}/Subtitles/$subIndex/0/Stream.$format"
                }
                val lang = sub.str("Language") ?: "und"
                val label = sub.str("DisplayTitle") ?: sub.str("Title") ?: lang
                SubtitleSource(
                    trackId = "jf-sub-$subIndex",
                    lang = lang,
                    label = label,
                    url = subUrl,
                    format = format,
                    headers = authHeaders()
                )
            }

            val supportsDirect = ms.bool("SupportsDirectPlay") == true || ms.bool("SupportsDirectStream") == true
            val directStreamUrl = ms.str("DirectStreamUrl")?.let(::resolveAgainstBase)
            val transcodingUrl = ms.str("TranscodingUrl")?.let(::resolveAgainstBase)

            val provenance = SourceProvenance(
                providerId = PROVIDER_ID,
                providerName = name,
                sourceLabel = "Jellyfin (${rawContainer?.uppercase() ?: container.name})",
                isPersonalLibrary = true
            )

            if (supportsDirect || directStreamUrl != null) {
                val streamUrl = directStreamUrl
                    ?: "$baseUrl/Videos/${encodeSegment(safeTargetId)}/stream?Static=true&MediaSourceId=${encodeSegment(sourceId)}"
                results += PlaybackSource(
                    sourceId = sourceId,
                    providerId = PROVIDER_ID,
                    url = streamUrl,
                    container = container,
                    videoCodec = videoCodec,
                    audioCodec = primaryAudioCodec,
                    width = width,
                    height = height,
                    bitrateBps = bitrateBps,
                    drm = DrmType.NONE,
                    headers = authHeaders(),
                    subtitles = subtitles,
                    audioTracks = audioTracks,
                    provenance = provenance,
                    fps = fps,
                    assetType = "FEATURE_FILM",
                    videoLevel = videoLevel,
                    videoRange = videoRange
                )
            }

            if (transcodingUrl != null) {
                val transcodeContainer = if (transcodingUrl.contains(".m3u8", ignoreCase = true)) {
                    MediaContainer.HLS
                } else {
                    MediaContainer.MP4
                }
                results += PlaybackSource(
                    sourceId = "$sourceId-transcode",
                    providerId = PROVIDER_ID,
                    url = transcodingUrl,
                    container = transcodeContainer,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    width = width?.coerceAtMost(maxW),
                    height = height?.coerceAtMost(maxH),
                    bitrateBps = bitrateBps?.coerceAtMost(maxBitrate),
                    drm = DrmType.NONE,
                    headers = authHeaders(),
                    subtitles = subtitles,
                    audioTracks = audioTracks,
                    provenance = provenance.copy(sourceLabel = "Jellyfin (Transcode ${transcodeContainer.name})"),
                    fps = fps?.coerceAtMost(60),
                    assetType = "FEATURE_FILM",
                    videoLevel = 41,
                    videoRange = "SDR"
                )
            }

            if (!supportsDirect && directStreamUrl == null && transcodingUrl == null) {
                results += PlaybackSource(
                    sourceId = sourceId,
                    providerId = PROVIDER_ID,
                    url = "$baseUrl/Videos/${encodeSegment(safeTargetId)}/stream?Static=true&MediaSourceId=${encodeSegment(sourceId)}",
                    container = container,
                    videoCodec = videoCodec,
                    audioCodec = primaryAudioCodec,
                    width = width,
                    height = height,
                    bitrateBps = bitrateBps,
                    drm = DrmType.NONE,
                    headers = authHeaders(),
                    subtitles = subtitles,
                    audioTracks = audioTracks,
                    provenance = provenance,
                    fps = fps,
                    assetType = "FEATURE_FILM",
                    videoLevel = videoLevel,
                    videoRange = videoRange
                )
            }
        }

        return results
    }

    override suspend fun getLibraries(): List<LibraryCollection> {
        val userId = resolveUserId()
        val url = if (userId != null) {
            "$baseUrl/Users/${encodeSegment(userId)}/Views"
        } else {
            "$baseUrl/Library/MediaFolders"
        }
        val body = executeGet(url)
        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val items = root["Items"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val libId = obj.str("Id") ?: return@mapNotNull null
            val libName = obj.str("Name") ?: libId
            val collType = (obj.str("CollectionType") ?: "mixed").lowercase()
            if (collType in setOf("music", "books", "photos", "musicvideos")) {
                return@mapNotNull null
            }
            LibraryCollection(
                id = libId,
                name = libName,
                collectionType = collType,
                itemCount = obj.int("ChildCount")
            )
        }
    }

    override suspend fun syncLibraryItems(libraryId: String?): List<LibrarySyncItem> {
        val userId = resolveUserId()
        val prefix = if (userId != null) "$baseUrl/Users/${encodeSegment(userId)}/Items" else "$baseUrl/Items"
        val parentParam = libraryId?.takeIf { it.isNotBlank() }?.let { "&ParentId=${encodeSegment(sanitizeId(it))}" } ?: ""
        val results = mutableListOf<LibrarySyncItem>()
        var startIndex = 0
        val batchSize = 100

        while (startIndex < MAX_SYNC_ITEMS) {
            val url = "$prefix?IncludeItemTypes=Movie,Series&Recursive=true$parentParam" +
                "&Fields=Overview,Genres,RunTimeTicks,ProductionYear,ImageTags,BackdropImageTags,ProviderIds,UserData" +
                "&StartIndex=$startIndex&Limit=$batchSize"
            val body = executeGet(url)
            val root = json.parseToJsonElement(body) as? JsonObject ?: break
            val items = root["Items"] as? JsonArray ?: break
            if (items.isEmpty()) break

            for (elem in items) {
                val obj = elem as? JsonObject ?: continue
                val itemId = obj.str("Id") ?: continue
                val title = obj.str("Name") ?: continue
                val mediaType = mapMediaType(obj.str("Type") ?: "Movie")
                val year = obj.int("ProductionYear")
                val overview = obj.str("Overview")
                val genres = (obj["Genres"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
                val runtimeMs = obj.long("RunTimeTicks")?.let { it / TICKS_PER_MS }
                val providerIds = obj["ProviderIds"] as? JsonObject
                val tmdbId = providerIds?.str("Tmdb")?.toIntOrNull()
                    ?: providerIds?.str("tmdb")?.toIntOrNull()
                val imdbId = providerIds?.str("Imdb") ?: providerIds?.str("imdb")
                val userData = obj["UserData"] as? JsonObject
                val played = userData?.bool("Played") ?: false
                val positionMs = userData?.long("PlaybackPositionTicks")?.let { it / TICKS_PER_MS } ?: 0L

                results += LibrarySyncItem(
                    providerId = PROVIDER_ID,
                    providerItemId = itemId,
                    title = title,
                    mediaType = mediaType,
                    year = year,
                    overview = overview,
                    genres = genres,
                    runtimeMs = runtimeMs,
                    posterUrl = buildPosterUrl(itemId, obj),
                    backdropUrl = buildBackdropUrl(itemId, obj),
                    tmdbId = tmdbId,
                    imdbId = imdbId,
                    libraryId = libraryId,
                    played = played,
                    playbackPositionMs = positionMs
                )
            }

            val totalCount = root.int("TotalRecordCount") ?: results.size
            startIndex += items.size
            if (startIndex >= totalCount) break
        }
        return results
    }

    override suspend fun reportPlaybackProgress(
        providerItemId: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean
    ): Boolean {
        val safeId = sanitizeId(providerItemId)
        val ticks = positionMs.coerceAtLeast(0L) * TICKS_PER_MS
        val userId = resolveUserId()
        var anyOk = false

        if (completed) {
            val stoppedBody = """{"ItemId":"$safeId","PositionTicks":$ticks}"""
            val (stoppedCode, _) = executePostStatus("$baseUrl/Sessions/Playing/Stopped", stoppedBody)
            if (stoppedCode in 200..299) anyOk = true

            if (userId != null) {
                val (playedCode, _) = executePostStatus(
                    "$baseUrl/Users/${encodeSegment(userId)}/PlayedItems/${encodeSegment(safeId)}",
                    "{}"
                )
                if (playedCode in 200..299) anyOk = true
            }
        } else {
            val progressBody = """{"ItemId":"$safeId","PositionTicks":$ticks,"IsPaused":false}"""
            val (progCode, _) = executePostStatus("$baseUrl/Sessions/Playing/Progress", progressBody)
            if (progCode in 200..299) anyOk = true
        }
        return anyOk
    }

    override suspend fun healthCheck(): String {
        val publicBody = executeGet("$baseUrl/System/Info/Public")
        val obj = runCatching { json.parseToJsonElement(publicBody) as? JsonObject }.getOrNull()
        val serverName = obj?.str("ServerName") ?: "Jellyfin"
        val version = obj?.str("Version") ?: ""

        // Verify authenticated API key via /System/Info, falling back safely on 404 to /Users/{userId}/Items?Limit=1
        val (sysCode, _) = executeGetStatus("$baseUrl/System/Info")
        if (sysCode == 401 || sysCode == 403) {
            throw JellyfinAuthException("Jellyfin authentication failed (HTTP $sysCode): check API key", sysCode)
        }
        if (sysCode == 404) {
            val userId = cachedUserId.get()
            val probeUrl = if (userId != null) {
                "$baseUrl/Users/${encodeSegment(userId)}/Items?Limit=1"
            } else {
                "$baseUrl/Items?Limit=1"
            }
            val (itemsCode, _) = executeGetStatus(probeUrl)
            if (itemsCode == 401 || itemsCode == 403) {
                throw JellyfinAuthException("Jellyfin authentication failed (HTTP $itemsCode): check API key", itemsCode)
            }
            if (itemsCode !in 200..299 && itemsCode != 404) {
                throw IOException("Jellyfin auth probe HTTP $itemsCode")
            }
        } else if (sysCode !in 200..299) {
            throw IOException("Jellyfin auth probe HTTP $sysCode")
        }

        return if (version.isNotBlank()) {
            "Connected to $serverName ($version)"
        } else {
            "Connected to $serverName"
        }
    }

    private suspend fun fetchSeriesEpisodes(seriesId: String, userId: String?): List<EpisodeInfo> {
        val userQuery = if (userId != null) "&UserId=${encodeSegment(userId)}" else ""
        val url = "$baseUrl/Shows/${encodeSegment(seriesId)}/Episodes?Fields=Overview,RunTimeTicks,ImageTags$userQuery"
        val body = executeGet(url)
        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val items = root["Items"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val epId = obj.str("Id") ?: return@mapNotNull null
            EpisodeInfo(
                id = epId,
                mediaId = epId,
                title = obj.str("Name") ?: "Episode",
                season = obj.int("ParentIndexNumber"),
                episode = obj.int("IndexNumber"),
                durationMs = obj.long("RunTimeTicks")?.let { it / TICKS_PER_MS },
                posterUrl = buildPosterUrl(epId, obj),
                plot = obj.str("Overview")
            )
        }
    }

    private suspend fun resolveUserId(): String? {
        cachedUserId.get()?.let { return it }
        return try {
            val body = executeGet("$baseUrl/Users")
            val arr = json.parseToJsonElement(body) as? JsonArray ?: return null
            val firstId = (arr.firstOrNull() as? JsonObject)?.str("Id")
            if (firstId != null) {
                cachedUserId.compareAndSet(null, firstId)
            }
            firstId
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseMediaResult(obj: JsonObject): MediaResult? {
        val itemId = obj.str("Id") ?: return null
        val title = obj.str("Name") ?: return null
        val type = mapMediaType(obj.str("Type") ?: "Movie")
        val year = obj.int("ProductionYear")
        val durationMs = obj.long("RunTimeTicks")?.let { it / TICKS_PER_MS }
        return MediaResult(
            providerId = PROVIDER_ID,
            mediaId = itemId,
            canonicalId = CanonicalId.format(PROVIDER_ID, itemId),
            title = title,
            mediaType = type,
            year = year,
            posterUrl = buildPosterUrl(itemId, obj),
            backdropUrl = buildBackdropUrl(itemId, obj),
            durationMs = durationMs
        )
    }

    private fun buildPosterUrl(itemId: String, obj: JsonObject): String? {
        val imageTags = obj["ImageTags"] as? JsonObject
        val primaryTag = imageTags?.str("Primary")
        return if (primaryTag != null) {
            "$baseUrl/Items/${encodeSegment(itemId)}/Images/Primary?maxWidth=400&tag=${encodeSegment(primaryTag)}"
        } else {
            "$baseUrl/Items/${encodeSegment(itemId)}/Images/Primary?maxWidth=400"
        }
    }

    private fun buildBackdropUrl(itemId: String, obj: JsonObject): String? {
        val backdrops = obj["BackdropImageTags"] as? JsonArray
        val firstTag = (backdrops?.firstOrNull() as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        return if (firstTag != null) {
            "$baseUrl/Items/${encodeSegment(itemId)}/Images/Backdrop?maxWidth=1280&tag=${encodeSegment(firstTag)}"
        } else {
            null
        }
    }

    private fun mapMediaType(jellyfinType: String): MediaType = when (jellyfinType.trim().lowercase()) {
        "series", "season", "episode" -> MediaType.SERIES
        "tvchannel", "program" -> MediaType.LIVE
        else -> MediaType.MOVIE
    }

    private fun mapContainer(raw: String?): MediaContainer = when (raw?.trim()?.lowercase()) {
        "hls", "m3u8" -> MediaContainer.HLS
        "dash", "mpd" -> MediaContainer.DASH
        "mkv", "matroska" -> MediaContainer.MKV
        "ts", "mpegts" -> MediaContainer.TS
        else -> MediaContainer.MP4
    }

    private fun resolveAgainstBase(pathOrUrl: String): String {
        val trimmed = pathOrUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val baseUri = URI("$baseUrl/")
        val relative = trimmed.removePrefix("/")
        return baseUri.resolve(relative).toString()
    }

    private suspend fun executeGet(url: String): String {
        val (code, body) = executeGetStatus(url)
        if (code == 401 || code == 403) {
            throw JellyfinAuthException("Jellyfin HTTP $code", code)
        }
        if (code !in 200..299) {
            throw IOException("Jellyfin HTTP $code")
        }
        return body
    }

    private suspend fun executeGetStatus(url: String): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .apply { authHeaders().forEach { (k, v) -> header(k, v) } }
            .header("Accept", "application/json")
            .get()
            .build()
        return ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            val code = resp.code
            val body = resp.readTextCancellable()
            code to body
        }
    }

    private suspend fun executePost(url: String, jsonBody: String): String {
        val (code, body) = executePostStatus(url, jsonBody)
        if (code == 401 || code == 403) {
            throw JellyfinAuthException("Jellyfin HTTP $code", code)
        }
        if (code !in 200..299) {
            throw IOException("Jellyfin HTTP $code")
        }
        return body
    }

    private suspend fun executePostStatus(url: String, jsonBody: String): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .apply { authHeaders().forEach { (k, v) -> header(k, v) } }
            .header("Accept", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            val code = resp.code
            val body = resp.readTextCancellable()
            code to body
        }
    }

    private fun authHeaders(): Map<String, String> = mapOf(
        "X-Emby-Token" to config.apiKey,
        "Authorization" to "MediaBrowser Client=\"CloudStreamTizen\", Device=\"TizenTV\", DeviceId=\"tizen-hub\", Version=\"4.1\", Token=\"${config.apiKey}\""
    )

    private fun sanitizeId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !SAFE_ID_REGEX.matches(trimmed)) {
            throw IllegalArgumentException("Invalid Jellyfin media identifier")
        }
        return trimmed
    }

    private fun encodeSegment(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        const val PROVIDER_ID = "jellyfin"
        private const val PAGE_SIZE = 30
        private const val MAX_SYNC_ITEMS = 500
        private const val TICKS_PER_MS = 10_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SAFE_ID_REGEX = Regex("""^[A-Za-z0-9._-]+$""")

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
