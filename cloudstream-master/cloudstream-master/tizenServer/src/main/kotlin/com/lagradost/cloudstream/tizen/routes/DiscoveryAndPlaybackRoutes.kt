package com.lagradost.cloudstream.tizen.routes

import com.lagradost.cloudstream.tizen.api.AudioTrackDto
import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.HomeResponseDto
import com.lagradost.cloudstream.tizen.api.HomeSectionDto
import com.lagradost.cloudstream.tizen.api.MediaCardDto
import com.lagradost.cloudstream.tizen.api.PlaybackCloseRequest
import com.lagradost.cloudstream.tizen.api.PlaybackCloseResponse
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.api.SearchResponseDto
import com.lagradost.cloudstream.tizen.api.SourceSummaryDto
import com.lagradost.cloudstream.tizen.api.SubtitleTrackDto
import com.lagradost.cloudstream.tizen.api.TitleDetailsDto
import com.lagradost.cloudstream.tizen.api.TitleProviderOptionDto
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.MediaAssetRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.db.WatchHistoryRepository
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.playback.ArtworkValidationException
import com.lagradost.cloudstream.tizen.playback.CodecCompatibility
import com.lagradost.cloudstream.tizen.playback.FfmpegProcessor
import com.lagradost.cloudstream.tizen.playback.HlsAnalyser
import com.lagradost.cloudstream.tizen.playback.HlsLimits
import com.lagradost.cloudstream.tizen.playback.HlsRejectionException
import com.lagradost.cloudstream.tizen.playback.HlsResourceKind
import com.lagradost.cloudstream.tizen.playback.PlaybackSessionPayload
import com.lagradost.cloudstream.tizen.playback.PlaybackSessionSubtitle
import com.lagradost.cloudstream.tizen.playback.SourceRanker
import com.lagradost.cloudstream.tizen.playback.SourceRankingResult
import com.lagradost.cloudstream.tizen.playback.StreamGateway
import com.lagradost.cloudstream.tizen.playback.SubtitleNormalizer
import com.lagradost.cloudstream.tizen.providers.CanonicalId
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.MediaResult
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackSource
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.providers.SourceMetadataConfidence
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import com.lagradost.cloudstream.tizen.api.EpisodeDto as V2EpisodeDto

private val routesJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun Route.discoveryAndPlaybackRoutes(
    config: ServerConfig,
    repositories: Repositories,
    providerManager: ProviderManager,
    artworkCache: ArtworkCache,
    hlsAnalyser: HlsAnalyser,
    subtitleNormalizer: SubtitleNormalizer,
    streamGateway: StreamGateway,
    ssrfValidator: SsrfValidator = providerManager.ssrfValidator,
    okHttpClient: OkHttpClient = StreamGateway.defaultOkHttpClient(),
    ffmpegProcessor: FfmpegProcessor = FfmpegProcessor()
) {
    get("/api/v2/home") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val profileId = call.request.queryParameters["profileId"]?.takeIf { it.isNotBlank() }
            ?: config.defaultProfileId
        if (profileId == config.defaultProfileId) {
            repositories.profiles.ensureDefaultProfile()
        }

        val sections = mutableListOf<HomeSectionDto>()

        val continueItems = repositories.watchHistory.listContinueWatching(profileId, limit = 20).map { rec ->
            val (posterToken, posterUrl) = resolveOrRegisterArtwork(rec.posterUrl, artworkCache)
            MediaCardDto(
                id = rec.canonicalId,
                canonicalId = rec.canonicalId,
                providerId = rec.providerId,
                mediaId = rec.mediaId,
                title = rec.title,
                mediaType = if (rec.episodeId != null) "SERIES" else "MOVIE",
                posterArtworkToken = posterToken,
                posterArtworkUrl = posterUrl,
                resumePositionMs = rec.positionMs,
                durationMs = rec.durationMs.takeIf { it > 0L }
            )
        }
        if (continueItems.isNotEmpty()) {
            sections += HomeSectionDto(
                id = "continue-watching",
                title = "Continue Watching",
                kind = "CONTINUE_WATCHING",
                items = continueItems
            )
        }

        val watchlistItems = repositories.watchlist.list(profileId).mapNotNull { item ->
            val (provId, medId) = CanonicalId.parse(item.canonicalId) ?: return@mapNotNull null
            val (posterToken, posterUrl) = resolveOrRegisterArtwork(item.posterUrl, artworkCache)
            MediaCardDto(
                id = item.canonicalId,
                canonicalId = item.canonicalId,
                providerId = provId,
                mediaId = medId,
                title = item.title,
                mediaType = item.mediaType,
                posterArtworkToken = posterToken,
                posterArtworkUrl = posterUrl
            )
        }
        if (watchlistItems.isNotEmpty()) {
            sections += HomeSectionDto(
                id = "my-list",
                title = "My List",
                kind = "WATCHLIST",
                items = watchlistItems
            )
        }

        val providerSections = providerManager.getHomeCatalogSections().map { sec ->
            HomeSectionDto(
                id = sec.id,
                title = sec.title,
                kind = sec.kind,
                items = sec.items.map { it.toMediaCardDto(artworkCache) }
            )
        }
        sections += providerSections

        val hero = providerSections.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()
            ?: sections.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()

        call.respond(
            HttpStatusCode.OK,
            HomeResponseDto(
                profileId = profileId,
                hero = hero,
                sections = sections
            )
        )
    }

    get("/api/v2/search") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val query = call.request.queryParameters["q"].orEmpty().trim()
        val page = call.request.queryParameters["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        if (query.isEmpty()) {
            return@get call.respond(HttpStatusCode.OK, SearchResponseDto(query = "", items = emptyList()))
        }

        val results = providerManager.search(query, page).map { it.toMediaCardDto(artworkCache) }
        call.respond(HttpStatusCode.OK, SearchResponseDto(query = query, items = results))
    }

    get("/api/v2/title/{id}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val rawId = call.parameters["id"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Title id is required", "MISSING_TITLE_ID")
            )
        val profileId = call.request.queryParameters["profileId"]?.takeIf { it.isNotBlank() }
            ?: config.defaultProfileId
        if (profileId == config.defaultProfileId) {
            repositories.profiles.ensureDefaultProfile()
        }

        val details = try {
            providerManager.loadDetails(rawId)
        } catch (_: IllegalArgumentException) {
            return@get call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Invalid title id '$rawId'; expected '{providerId}:{mediaId}'", "INVALID_TITLE_ID")
            )
        } catch (_: NoSuchElementException) {
            return@get call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Title '$rawId' not found", "TITLE_NOT_FOUND")
            )
        } catch (e: IllegalStateException) {
            return@get call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse(Redactor.redact(e.message ?: "Provider unavailable"), "PROVIDER_UNAVAILABLE")
            )
        }

        val inWatchlist = repositories.watchlist.contains(profileId, details.canonicalId)
        val historyEntries = repositories.watchHistory.listByTitle(profileId, details.canonicalId)
        val historyByItemKey = historyEntries.associateBy { it.itemKey }
        val latestHistory = historyEntries.firstOrNull()

        val posterToken = artworkCache.registerArtwork(details.posterUrl)
        val backdropToken = artworkCache.registerArtwork(details.backdropUrl)

        val episodeDtos = details.episodes.map { ep ->
            val epPosterToken = artworkCache.registerArtwork(ep.posterUrl)
            val epProgress = historyByItemKey[ep.id]?.positionMs ?: 0L
            V2EpisodeDto(
                id = ep.id,
                mediaId = ep.mediaId,
                title = ep.title,
                season = ep.season,
                episode = ep.episode,
                durationMs = ep.durationMs,
                posterArtworkToken = epPosterToken,
                posterArtworkUrl = epPosterToken?.let { artworkUrl(it, 300) },
                resumePositionMs = epProgress
            )
        }

        val providerOptions = providerManager.listStatuses()
            .filter { it.id == details.providerId }
            .map { TitleProviderOptionDto(id = it.id, name = it.name, kind = it.kind) }

        call.respond(
            HttpStatusCode.OK,
            TitleDetailsDto(
                id = details.canonicalId,
                canonicalId = details.canonicalId,
                providerId = details.providerId,
                mediaId = details.mediaId,
                title = details.title,
                mediaType = details.mediaType.name,
                year = details.year,
                plot = details.plot,
                tags = details.tags,
                durationMs = details.durationMs,
                posterArtworkToken = posterToken,
                posterArtworkUrl = posterToken?.let { artworkUrl(it, 300) },
                backdropArtworkToken = backdropToken,
                backdropArtworkUrl = backdropToken?.let { artworkUrl(it, 1280) },
                inWatchlist = inWatchlist,
                resumePositionMs = latestHistory?.positionMs ?: 0L,
                resumeEpisodeId = latestHistory?.episodeId,
                episodes = episodeDtos,
                providers = providerOptions
            )
        )
    }

    post("/api/v2/playback/resolve") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<PlaybackResolveRequest>()
        val (status, body) = resolvePlaybackSession(
            req = req,
            config = config,
            repositories = repositories,
            providerManager = providerManager,
            hlsAnalyser = hlsAnalyser,
            ssrfValidator = ssrfValidator,
            okHttpClient = okHttpClient,
            ffmpegProcessor = ffmpegProcessor
        )
        call.respond(status, body)
    }

    post("/api/v2/playback/close") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<PlaybackCloseRequest>()
        if (req.sessionToken.isNotBlank()) {
            repositories.playbackSessions.invalidateByToken(req.sessionToken)
        }
        call.respond(HttpStatusCode.OK, PlaybackCloseResponse(closed = true))
    }

    get("/gateway/{token}/master") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val token = call.parameters["token"].orEmpty()
        streamGateway.handleMaster(call, token)
    }

    get("/gateway/{token}/hls/playlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val token = call.parameters["token"].orEmpty()
        val ref = call.request.queryParameters["ref"]
        streamGateway.handleHlsResource(call, token, HlsResourceKind.PLAYLIST, ref)
    }

    get("/gateway/{token}/hls/seg") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val token = call.parameters["token"].orEmpty()
        val ref = call.request.queryParameters["ref"]
        streamGateway.handleHlsResource(call, token, HlsResourceKind.SEGMENT, ref)
    }

    get("/gateway/{token}/hls/key") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val token = call.parameters["token"].orEmpty()
        val ref = call.request.queryParameters["ref"]
        streamGateway.handleHlsResource(call, token, HlsResourceKind.KEY, ref)
    }

    get("/gateway/{token}/hls/map") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val token = call.parameters["token"].orEmpty()
        val ref = call.request.queryParameters["ref"]
        streamGateway.handleHlsResource(call, token, HlsResourceKind.MAP, ref)
    }

    get("/api/v2/subtitles/{token}/{trackId}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val token = call.parameters["token"].orEmpty()
        val trackId = call.parameters["trackId"].orEmpty()
        val (session, payload) = streamGateway.resolveValidSession(token)
            ?: return@get call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("Playback session is missing, expired, or closed", "SESSION_INVALID")
            )
        call.response.header("X-Playback-Session-Id", session.id)

        val sub = payload.subtitles.firstOrNull { it.trackId == trackId }
            ?: return@get call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Subtitle track '$trackId' not found", "SUBTITLE_NOT_FOUND")
            )

        val cues = try {
            subtitleNormalizer.fetchAndNormalize(
                url = sub.url,
                formatHint = sub.format,
                headers = sub.headers
            )
        } catch (_: NoSuchElementException) {
            return@get call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Subtitle source not found", "SUBTITLE_SOURCE_NOT_FOUND")
            )
        } catch (se: SsrfException) {
            return@get call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(Redactor.redact(se.message ?: "Blocked subtitle URL"), "SSRF_BLOCKED")
            )
        } catch (iae: IllegalArgumentException) {
            return@get call.respond(
                HttpStatusCode.UnprocessableEntity,
                ErrorResponse(Redactor.redact(iae.message ?: "Unsupported subtitle format"), "UNSUPPORTED_SUBTITLE_FORMAT")
            )
        } catch (e: IOException) {
            return@get call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse(Redactor.redact(e.message ?: "Failed to fetch subtitle track"), "SUBTITLE_FETCH_FAILED")
            )
        }

        call.respond(HttpStatusCode.OK, cues)
    }

    get("/api/v2/artwork/{artworkToken}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val artworkToken = call.parameters["artworkToken"].orEmpty()
        val width = call.request.queryParameters["w"]?.toIntOrNull()

        val cached = try {
            artworkCache.getArtwork(artworkToken, width)
        } catch (se: SsrfException) {
            return@get call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(Redactor.redact(se.message ?: "Blocked artwork URL"), "SSRF_BLOCKED")
            )
        } catch (ve: ArtworkValidationException) {
            return@get call.respond(
                HttpStatusCode.UnprocessableEntity,
                ErrorResponse(ve.message ?: "Invalid upstream artwork", "INVALID_ARTWORK")
            )
        } catch (e: IOException) {
            return@get call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse(Redactor.redact(e.message ?: "Failed to fetch artwork"), "ARTWORK_FETCH_FAILED")
            )
        }

        if (cached == null) {
            return@get call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Artwork token not found", "ARTWORK_NOT_FOUND")
            )
        }

        val ct = runCatching { ContentType.parse(cached.contentType) }.getOrElse { ContentType.Image.JPEG }
        call.response.header(HttpHeaders.CacheControl, "public, max-age=86400")
        call.respondBytes(cached.bytes, ct, HttpStatusCode.OK)
    }
}

private suspend fun selectPrevalidatedSource(
    candidates: List<PlaybackSource>,
    limits: HlsLimits,
    hlsAnalyser: HlsAnalyser,
    ssrfValidator: SsrfValidator,
    okHttpClient: OkHttpClient
): Pair<PlaybackSource?, ErrorResponse?> {
    var lastError: ErrorResponse? = null
    val rejectedDetails = mutableListOf<String>()

    for (candidate in candidates) {
        val isHls = candidate.container == MediaContainer.HLS ||
            candidate.url.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true)

        if (!isHls) {
            try {
                ssrfValidator.validate(candidate.url)
                return candidate to null
            } catch (se: SsrfException) {
                val msg = Redactor.redact(se.message ?: "Blocked stream URL")
                rejectedDetails += msg
                lastError = ErrorResponse(msg, "SSRF_BLOCKED", rejectedDetails.distinct())
                continue
            }
        }

        try {
            val reqBuilder = Request.Builder().url(candidate.url).get()
            candidate.headers.forEach { (k, v) ->
                if (k.isNotBlank()) reqBuilder.header(k, v)
            }
            if (candidate.headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                reqBuilder.header("User-Agent", "CloudStreamTizen/3.1")
            }

            val (finalUrl, manifestText) = withContext(Dispatchers.IO) {
                ssrfValidator.executeWithSsrfGuard(okHttpClient, reqBuilder.build()).use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("HLS upstream returned HTTP ${resp.code}")
                    }
                    val resolved = resp.request.url.toString()
                    val text = readBoundedPlaylistText(resp, MAX_PREVALIDATION_PLAYLIST_BYTES)
                    resolved to text
                }
            }
            val analysis = hlsAnalyser.validate(manifestText, finalUrl, limits)
            return candidate.withManifestVerifiedMetadata(analysis.selectedVariant) to null
        } catch (he: HlsRejectionException) {
            rejectedDetails += he.message
            lastError = ErrorResponse(he.message, he.code, rejectedDetails.distinct())
        } catch (se: SsrfException) {
            val msg = Redactor.redact(se.message ?: "Blocked HLS URL")
            rejectedDetails += msg
            lastError = ErrorResponse(msg, "SSRF_BLOCKED", rejectedDetails.distinct())
        } catch (_: IOException) {
            // If another candidate exists, let loop try it; if this is the last candidate and no explicit
            // HLS/SSRF rejection occurred yet, allow session creation so gateway handles transient upstream I/O.
            if (lastError == null && candidate == candidates.last()) {
                return candidate to null
            }
        }
    }

    return null to lastError?.copy(details = rejectedDetails.distinct())
}

private const val MAX_PREVALIDATION_PLAYLIST_BYTES = 5 * 1024 * 1024

private fun readBoundedPlaylistText(response: Response, maxBytes: Int): String {
    val buffer = ByteArray(8192)
    val out = ByteArrayOutputStream()
    var total = 0
    response.body.byteStream().use { input ->
        while (true) {
            val n = input.read(buffer)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw HlsRejectionException(
                    code = "INVALID_HLS_MANIFEST",
                    message = "HLS playlist exceeds maximum allowed size ($maxBytes bytes)"
                )
            }
            out.write(buffer, 0, n)
        }
    }
    return String(out.toByteArray(), StandardCharsets.UTF_8)
}

private fun MediaResult.toMediaCardDto(artworkCache: ArtworkCache): MediaCardDto {
    val posterToken = artworkCache.registerArtwork(posterUrl)
    val backdropToken = artworkCache.registerArtwork(backdropUrl)
    return MediaCardDto(
        id = canonicalId,
        canonicalId = canonicalId,
        providerId = providerId,
        mediaId = mediaId,
        title = title,
        mediaType = mediaType.name,
        year = year,
        posterArtworkToken = posterToken,
        posterArtworkUrl = posterToken?.let { artworkUrl(it, 300) },
        backdropArtworkToken = backdropToken,
        backdropArtworkUrl = backdropToken?.let { artworkUrl(it, 1280) },
        durationMs = durationMs
    )
}

private fun PlaybackSource.toSummaryDto(effectiveContainer: MediaContainer = container): SourceSummaryDto = SourceSummaryDto(
    sourceId = sourceId,
    providerId = providerId,
    label = provenance.sourceLabel,
    container = effectiveContainer.name,
    videoCodec = videoCodec,
    audioCodec = audioCodec,
    width = width,
    height = height,
    bitrateBps = bitrateBps,
    metadataConfidence = provenance.metadataConfidence.name
)

private fun PlaybackSource.withManifestVerifiedMetadata(
    selectedVariant: com.lagradost.cloudstream.tizen.playback.HlsVariantMetadata?
): PlaybackSource {
    val mayOverrideExistingMetadata = provenance.metadataConfidence == SourceMetadataConfidence.HEURISTIC_INFERRED ||
        provenance.metadataConfidence == SourceMetadataConfidence.UNKNOWN

    fun <T> preferVerified(current: T?, verified: T?): T? {
        if (verified == null) return current
        return if (current == null || mayOverrideExistingMetadata) verified else current
    }

    return copy(
        videoCodec = preferVerified(videoCodec, selectedVariant?.videoCodec),
        audioCodec = preferVerified(audioCodec, selectedVariant?.audioCodec),
        width = preferVerified(width, selectedVariant?.width),
        height = preferVerified(height, selectedVariant?.height),
        bitrateBps = preferVerified(bitrateBps, selectedVariant?.bitrateBps),
        fps = preferVerified(fps, selectedVariant?.fps),
        videoRange = preferVerified(videoRange, selectedVariant?.videoRange),
        provenance = provenance.copy(metadataConfidence = SourceMetadataConfidence.MANIFEST_VERIFIED)
    )
}

private fun resolveOrRegisterArtwork(stored: String?, artworkCache: ArtworkCache): Pair<String?, String?> {
    if (stored.isNullOrBlank()) return null to null
    val trimmed = stored.trim()
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        val token = artworkCache.registerArtwork(trimmed)
        return token to token?.let { artworkUrl(it, 300) }
    }
    return resolveArtworkTokenAndUrl(trimmed)
}

private fun artworkUrl(token: String, width: Int): String = "/api/v2/artwork/$token?w=$width"

internal suspend fun resolvePlaybackSession(
    req: PlaybackResolveRequest,
    config: ServerConfig,
    repositories: Repositories,
    providerManager: ProviderManager,
    hlsAnalyser: HlsAnalyser,
    ssrfValidator: SsrfValidator,
    okHttpClient: OkHttpClient,
    ffmpegProcessor: FfmpegProcessor = FfmpegProcessor()
): Pair<HttpStatusCode, Any> {
    val explicitProvider = req.providerId?.trim()?.takeIf {
        it.isNotEmpty() && !it.equals("tmdb", ignoreCase = true)
    }
    val explicitMedia = req.mediaId.trim().takeIf { it.isNotEmpty() }
    val rawCanonical = req.canonicalId?.trim()?.takeIf { it.isNotEmpty() }

    val (targetProviderId, targetMediaId) = when {
        explicitProvider != null && explicitMedia != null -> {
            val parsed = CanonicalId.parse(explicitMedia)
            val normalizedMedia = if (parsed != null && parsed.first.equals(explicitProvider, ignoreCase = true)) {
                parsed.second
            } else {
                explicitMedia
            }
            explicitProvider to normalizedMedia
        }
        rawCanonical != null -> {
            val parsed = CanonicalId.parse(rawCanonical)
                ?: return HttpStatusCode.BadRequest to ErrorResponse(
                    "Invalid canonicalId '$rawCanonical'; expected '{providerId}:{mediaId}'",
                    "INVALID_PLAYBACK_REQUEST"
                )
            if (parsed.first.equals("tmdb", ignoreCase = true)) {
                val mappings = repositories.providerItemMap.findByCanonicalId(rawCanonical)
                val mapped = mappings.firstOrNull {
                    providerManager.getProvider(it.providerId) != null ||
                        providerManager.getPersonalLibraryProvider(it.providerId) != null
                } ?: mappings.firstOrNull()
                    ?: return HttpStatusCode.UnprocessableEntity to ErrorResponse(
                        "No playable in-app source is available for '$rawCanonical'.",
                        "NO_IN_APP_SOURCE"
                    )
                mapped.providerId to mapped.providerItemId
            } else {
                parsed.first to parsed.second
            }
        }
        explicitMedia != null -> {
            val parsed = CanonicalId.parse(explicitMedia)
                ?: return HttpStatusCode.BadRequest to ErrorResponse(
                    "Valid providerId and mediaId (or canonicalId) are required",
                    "INVALID_PLAYBACK_REQUEST"
                )
            parsed.first to parsed.second
        }
        else -> {
            return HttpStatusCode.BadRequest to ErrorResponse(
                "mediaId or canonicalId is required",
                "INVALID_PLAYBACK_REQUEST"
            )
        }
    }

    val profileId = req.profileId?.takeIf { it.isNotBlank() } ?: config.defaultProfileId
    val profile = if (profileId == config.defaultProfileId) {
        repositories.profiles.ensureDefaultProfile()
    } else {
        repositories.profiles.getProfile(profileId)
    }

    val context = PlaybackContext(
        profileId = profileId,
        episodeId = req.episodeId?.takeIf { it.isNotBlank() },
        preferredLang = req.lang?.takeIf { it.isNotBlank() } ?: profile?.preferredLang ?: "en",
        subtitleLang = profile?.subtitleLang,
        maxWidth = req.maxWidth.coerceIn(1, CodecCompatibility.MAX_WIDTH),
        maxHeight = req.maxHeight.coerceIn(1, CodecCompatibility.MAX_HEIGHT),
        maxBitrateBps = req.maxBitrateBps.coerceIn(1L, CodecCompatibility.MAX_BITRATE_BPS),
        supportedCodecs = req.supportedCodecs
    )

    val sources = try {
        providerManager.resolveSources(
            providerId = targetProviderId,
            mediaId = targetMediaId,
            context = context
        )
    } catch (_: IllegalArgumentException) {
        return HttpStatusCode.BadRequest to ErrorResponse("Valid providerId and mediaId (or canonicalId) are required", "INVALID_PLAYBACK_REQUEST")
    } catch (_: NoSuchElementException) {
        return HttpStatusCode.NotFound to ErrorResponse("Provider or media not found", "NOT_FOUND")
    } catch (e: IllegalStateException) {
        return HttpStatusCode.ServiceUnavailable to ErrorResponse(Redactor.redact(e.message ?: "Provider unavailable"), "PROVIDER_UNAVAILABLE")
    }

    val ranking = SourceRanker.rank(
        sources = sources,
        context = context,
        ffmpegAvailable = ffmpegProcessor.isAvailable(),
        enableFfmpegRemux = config.featureFlags.enableFfmpegRemux,
        enableFfmpegAudioTranscode = config.featureFlags.enableFfmpegAudioTranscode
    )

    return when (ranking) {
        is SourceRankingResult.ExternalAppOnly -> {
            HttpStatusCode.OK to PlaybackResolveResponse(
                status = "EXTERNAL_APP_ONLY",
                externalActionLabel = ranking.externalActionLabel,
                externalAppId = ranking.externalAppId
            )
        }
        is SourceRankingResult.Incompatible -> {
            HttpStatusCode.UnprocessableEntity to ErrorResponse(
                error = ranking.message,
                code = ranking.code,
                details = ranking.rejectedReasons
            )
        }
        is SourceRankingResult.Playable -> {
            val limits = HlsLimits(
                maxWidth = context.maxWidth,
                maxHeight = context.maxHeight,
                maxBitrateBps = context.maxBitrateBps,
                supportedCodecs = context.supportedCodecs
            )
            val requestedSourceId = req.sourceId?.trim()?.takeIf { it.isNotEmpty() }
            val orderedCandidates = if (requestedSourceId != null) {
                val preferred = ranking.ranked.filter { it.sourceId == requestedSourceId }
                if (preferred.isNotEmpty()) {
                    preferred + ranking.ranked.filter { it.sourceId != requestedSourceId }
                } else {
                    ranking.ranked
                }
            } else {
                ranking.ranked
            }
            val (selected, prevalidationError) = selectPrevalidatedSource(
                candidates = orderedCandidates,
                limits = limits,
                hlsAnalyser = hlsAnalyser,
                ssrfValidator = ssrfValidator,
                okHttpClient = okHttpClient
            )

            if (selected == null) {
                return HttpStatusCode.UnprocessableEntity to (prevalidationError ?: ErrorResponse(
                    "No compatible playback sources passed validation",
                    "INCOMPATIBLE_SOURCE"
                ))
            }

            val selectedPlan = ranking.ffmpegPlans[selected.sourceId]
            val effectiveContainer = selectedPlan?.remuxContainer ?: selected.container
            val alternatives = ranking.ranked.filter { it.sourceId != selected.sourceId }
            val effectiveCanonicalId = rawCanonical
                ?: explicitMedia?.let { CanonicalId.parse(it)?.let { p -> CanonicalId.format(p.first, p.second) } }
                ?: CanonicalId.format(selected.providerId, targetMediaId)

            val resumeMs = repositories.watchHistory
                .getProgress(profileId, effectiveCanonicalId, context.episodeId)
                ?.positionMs ?: 0L

            val sessionPayload = PlaybackSessionPayload(
                sourceId = selected.sourceId,
                providerId = selected.providerId,
                url = selected.url,
                container = selected.container.name,
                mimeType = effectiveContainer.defaultMimeType(),
                drm = selected.drm.name,
                headers = selected.headers,
                subtitles = selected.subtitles.map { sub ->
                    PlaybackSessionSubtitle(
                        trackId = sub.trackId,
                        lang = sub.lang,
                        label = sub.label,
                        url = sub.url,
                        format = sub.format,
                        headers = sub.headers
                    )
                },
                maxWidth = context.maxWidth,
                maxHeight = context.maxHeight,
                maxBitrateBps = context.maxBitrateBps,
                supportedCodecs = context.supportedCodecs,
                resumePositionMs = resumeMs,
                requiresFfmpeg = selectedPlan?.requiresFfmpeg == true,
                remuxContainer = selectedPlan?.remuxContainer?.name,
                transcodeAudioTo = selectedPlan?.transcodeAudioTo
            )

            val createdSession = repositories.playbackSessions.createSession(
                sourceJson = routesJson.encodeToString(sessionPayload),
                ttlMs = config.sessionTtlMs
            )

            val token = createdSession.sessionToken
            val streamUrl = if (selectedPlan?.requiresFfmpeg == true && resumeMs > 0L) {
                "/gateway/$token/master?startMs=$resumeMs"
            } else {
                "/gateway/$token/master"
            }
            persistSelectedAssetMetadata(
                repositories = repositories,
                canonicalId = effectiveCanonicalId,
                mediaId = targetMediaId,
                source = selected,
                effectiveContainer = effectiveContainer
            )
            HttpStatusCode.OK to PlaybackResolveResponse(
                status = "OK",
                playbackSessionId = createdSession.id,
                sessionToken = token,
                expiresAtEpochMs = createdSession.expiresAtEpochMs,
                streamUrl = streamUrl,
                container = effectiveContainer.name,
                mimeType = effectiveContainer.defaultMimeType(),
                selectedSource = selected.toSummaryDto(effectiveContainer),
                alternativeSources = alternatives.map { alt ->
                    val altPlan = ranking.ffmpegPlans[alt.sourceId]
                    alt.toSummaryDto(altPlan?.remuxContainer ?: alt.container)
                },
                audioTracks = selected.audioTracks.map { track ->
                    val transcodedSupported = selectedPlan?.transcodeAudioTo != null
                    AudioTrackDto(
                        trackId = track.trackId,
                        lang = track.lang,
                        label = track.label,
                        codec = if (transcodedSupported && !CodecCompatibility.isAudioCodecSupported(track.codec)) {
                            selectedPlan.transcodeAudioTo
                        } else {
                            track.codec
                        },
                        supported = CodecCompatibility.isAudioCodecSupported(track.codec) || transcodedSupported
                    )
                },
                subtitles = selected.subtitles.map { sub ->
                    val encodedTrack = URLEncoder.encode(sub.trackId, StandardCharsets.UTF_8.name())
                        .replace("+", "%20")
                    SubtitleTrackDto(
                        trackId = sub.trackId,
                        lang = sub.lang,
                        label = sub.label,
                        format = sub.format,
                        cueUrl = "/api/v2/subtitles/$token/$encodedTrack"
                    )
                },
                resumePositionMs = resumeMs
            )
        }
    }
}

private fun persistSelectedAssetMetadata(
    repositories: Repositories,
    canonicalId: String,
    mediaId: String,
    source: PlaybackSource,
    effectiveContainer: MediaContainer,
    nowMs: Long = System.currentTimeMillis()
) {
    val existingAssets = repositories.mediaAssets.getAssetsForCanonical(canonicalId)
    val retainedAssets = existingAssets.filterNot {
        it.providerId == source.providerId && it.providerItemId == mediaId
    }
    val selectedAsset = MediaAssetRecord(
        id = UUID.randomUUID().toString(),
        providerId = source.providerId,
        providerItemId = mediaId,
        canonicalId = canonicalId,
        assetType = source.assetType,
        title = source.provenance.sourceLabel,
        container = effectiveContainer.name,
        videoCodec = source.videoCodec,
        audioCodec = source.audioCodec,
        width = source.width,
        height = source.height,
        bitrateBps = source.bitrateBps,
        durationMs = null,
        drmType = source.drm.name,
        authorizationMode = if (source.drm == com.lagradost.cloudstream.tizen.providers.DrmType.EXTERNAL_APP_ONLY) {
            "EXTERNAL_APP_ONLY"
        } else {
            "IN_APP_AUTHORIZED"
        },
        provenance = source.provenance.metadataConfidence.name,
        externalUrl = source.url.takeIf { source.drm == com.lagradost.cloudstream.tizen.providers.DrmType.EXTERNAL_APP_ONLY },
        verifiedAt = nowMs,
        expiresAt = source.expiresAtEpochMs
    )
    repositories.mediaAssets.replaceAssetsForCanonical(canonicalId, retainedAssets + selectedAsset)
}
