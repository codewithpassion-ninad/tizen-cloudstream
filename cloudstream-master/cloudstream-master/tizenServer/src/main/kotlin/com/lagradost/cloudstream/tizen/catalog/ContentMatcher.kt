package com.lagradost.cloudstream.tizen.catalog

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.MediaItemRecord
import com.lagradost.cloudstream.tizen.db.ProviderItemMapRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.db.WatchHistoryRecord
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.playback.CodecCompatibility
import com.lagradost.cloudstream.tizen.providers.CanonicalId
import com.lagradost.cloudstream.tizen.providers.CatalogProvider
import com.lagradost.cloudstream.tizen.providers.EpisodeInfo
import com.lagradost.cloudstream.tizen.providers.MediaDetails
import com.lagradost.cloudstream.tizen.providers.MediaResult
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.OpenSourcesProvider
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.ProviderCatalogSection
import com.lagradost.cloudstream.tizen.providers.ProviderKind
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.providers.SourceMetadataConfidence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * v4.1 Stream-First ContentMatcher:
 * Queries enabled content-source providers concurrently, consolidates matching results,
 * and enriches them with TMDB metadata (artwork, overview, cast, trailers) without
 * exposing commercial rental/subscription offers or unplayable TMDB-only entries.
 */
class ContentMatcher(
    private val config: ServerConfig,
    private val repositories: Repositories,
    private val providerManager: ProviderManager,
    private val tmdbClient: TmdbClient,
    private val artworkCache: ArtworkCache,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private data class CachedHomeEntry(
        val fetchedAtMs: Long,
        val enabledIds: Set<String>,
        val sections: List<ProviderCatalogSection>,
        val partialResults: Boolean,
        val warnings: List<V4ProviderWarning>
    )

    private val homeCache = ConcurrentHashMap<String, CachedHomeEntry>()
    private val homeInFlight = ConcurrentHashMap<String, CompletableDeferred<CachedHomeEntry>>()
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun searchUnified(
        query: String,
        mediaTypeFilter: String? = null,
        region: String = config.defaultRegion,
        page: Int = 1,
        profileId: String = config.defaultProfileId,
        includeMetadataFallback: Boolean = false
    ): Pair<List<V4SearchItem>, Boolean> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList<V4SearchItem>() to false
        val safePage = page.coerceAtLeast(1)

        // 1. Query enabled content-source providers concurrently (stream-first)
        val searchResult = providerManager.searchWithStatus(trimmed, safePage)
        val filtered = searchResult.rawItems.filter { item ->
            !OpenSourcesProvider.isPreviewTitle(item.title) &&
                !isNoisySearchResult(item.title) &&
                isRelevantSearchMatch(trimmed, item.title) &&
                matchesMediaTypeFilter(item.mediaType, mediaTypeFilter)
        }
        val isKids = repositories.profiles.getProfile(profileId)?.isKids == true

        // 2. If providers return 0 results, fall back to TMDB metadata discovery only when requested
        if (filtered.isEmpty()) {
            if (includeMetadataFallback && tmdbClient.isConfigured()) {
                val (tmdbFallback, tmdbHasMore) = runCatching {
                    withTimeout(TMDB_ENRICH_TIMEOUT_MS) {
                        tmdbClient.searchMetadata(trimmed, mediaTypeFilter, safePage)
                    }
                }.getOrDefault(emptyList<V4SearchItem>() to false)
                val safeFallback = if (isKids) {
                    tmdbFallback.filter { isKidsSafeItem(it, null) }
                } else {
                    tmdbFallback
                }
                return safeFallback to tmdbHasMore
            }
            return emptyList<V4SearchItem>() to false
        }

        // 2. Batch watch-history & local metadata lookup (zero N+1)
        val historyByCanonical = batchHistoryMap(profileId)
        val localItems = repositories.mediaItems.findByCanonicalIds(filtered.map { it.canonicalId })

        // 3. Concurrent TMDB metadata enrichment with bounded timeout (<= 2000ms)
        val tmdbCandidates = if (tmdbClient.isConfigured()) {
            enrichSearchCandidatesWithTmdb(trimmed, mediaTypeFilter, filtered)
        } else {
            emptyList()
        }

        // 4. Match, persist mapping/metadata, and deduplicate by tmdbId / imdbId / (title, year, mediaType)
        data class EnrichedHit(
            val result: MediaResult,
            val tmdbMatch: V4SearchItem?,
            val localItem: MediaItemRecord?
        )

        val now = clock()
        val enrichedHits = filtered.map { pItem ->
            val local = localItems[pItem.canonicalId]
            val tmdbMatch = findMatchingTmdbCandidate(pItem, tmdbCandidates)
            if (tmdbMatch != null) {
                repositories.providerItemMap.upsert(
                    ProviderItemMapRecord(
                        providerId = pItem.providerId,
                        providerItemId = pItem.mediaId,
                        canonicalId = pItem.canonicalId,
                        mediaType = pItem.mediaType.name,
                        matchMethod = "TMDB_ENRICHED",
                        matchConfidence = 0.85,
                        lastVerifiedAt = now
                    )
                )
                repositories.mediaItems.upsert(
                    MediaItemRecord(
                        canonicalId = pItem.canonicalId,
                        mediaType = pItem.mediaType.name,
                        tmdbId = tmdbMatch.tmdbId ?: local?.tmdbId,
                        imdbId = tmdbMatch.imdbId ?: local?.imdbId,
                        title = pItem.title,
                        originalTitle = tmdbMatch.originalTitle ?: local?.originalTitle,
                        year = pItem.year ?: tmdbMatch.year ?: local?.year,
                        overview = tmdbMatch.overview ?: local?.overview,
                        posterPath = local?.posterPath,
                        backdropPath = local?.backdropPath,
                        runtimeMs = pItem.durationMs ?: local?.runtimeMs,
                        seasonCount = local?.seasonCount,
                        episodeCount = local?.episodeCount,
                        certification = local?.certification,
                        metadataJson = local?.metadataJson,
                        metadataProvider = local?.metadataProvider ?: pItem.providerId,
                        updatedAt = now
                    )
                )
            }
            EnrichedHit(pItem, tmdbMatch, local)
        }

        val deduped = linkedMapOf<String, V4SearchItem>()
        for (hit in enrichedHits) {
            val pItem = hit.result
            val tmdbMatch = hit.tmdbMatch
            val local = hit.localItem
            val effectiveTmdbId = tmdbMatch?.tmdbId ?: local?.tmdbId
            val effectiveImdbId = tmdbMatch?.imdbId ?: local?.imdbId
            val effectiveYear = pItem.year ?: tmdbMatch?.year ?: local?.year
            val dedupKey = when {
                effectiveTmdbId != null -> "tmdb:$effectiveTmdbId:${pItem.mediaType.name}"
                !effectiveImdbId.isNullOrBlank() -> "imdb:$effectiveImdbId:${pItem.mediaType.name}"
                effectiveYear != null -> "ny:${normalizeTitle(pItem.title)}:$effectiveYear:${pItem.mediaType.name}"
                else -> "cid:${pItem.canonicalId}"
            }

            val badge = V4ProviderBadge(
                id = pItem.providerId,
                name = formatProviderName(pItem.providerId),
                kind = "PLAYABLE"
            )
            val existing = deduped[dedupKey]
            if (existing != null) {
                val mergedBadges = (existing.providerBadges + badge).distinctBy { it.id }
                deduped[dedupKey] = existing.copy(
                    providerBadges = mergedBadges,
                    availabilitySummary = existing.availabilitySummary.copy(
                        offerCount = mergedBadges.size,
                        playableInAppCount = mergedBadges.size,
                        externalOfferCount = 0
                    )
                )
            } else {
                deduped[dedupKey] = pItem.toV4SearchItem(
                    history = historyByCanonical[pItem.canonicalId],
                    tmdbEnrich = tmdbMatch,
                    localItem = local
                )
            }
        }

        // 5. Append relevant TMDB discovery cards (truthfully marked non-playable) when requested and provider results are sparse
        val existingTmdbIds = deduped.values.mapNotNull { it.tmdbId }.toSet()
        if (includeMetadataFallback && tmdbClient.isConfigured() && deduped.size < 6) {
            val extraTmdb = tmdbCandidates.filter { cand ->
                cand.tmdbId == null || cand.tmdbId !in existingTmdbIds
            }.take(12)
            for (cand in extraTmdb) {
                val key = cand.tmdbId?.let { "tmdb:$it:${cand.mediaType}" } ?: "cid:${cand.canonicalId}"
                if (!deduped.containsKey(key)) {
                    deduped[key] = cand
                }
            }
        }

        val queryLower = normalizeTitle(trimmed)
        val queryTokens = queryLower.split(' ').filter { it.length >= 2 }
        val finalItems = deduped.values
            .filter { !isKids || isKidsSafeItem(it, localItems[it.canonicalId]) }
            .sortedByDescending { item ->
                val tNorm = normalizeTitle(item.title)
                val exactBonus = if (tNorm == queryLower) 100 else 0
                val startsBonus = if (tNorm.startsWith(queryLower)) 50 else 0
                val containsBonus = if (tNorm.contains(queryLower)) 30 else 0
                val tokenHits = queryTokens.count { tNorm.contains(it) } * 10
                val playableBonus = if (item.playbackSummary == "PLAYABLE_IN_APP") 5 else 0
                exactBonus + startsBonus + containsBonus + tokenHits + playableBonus
            }

        return finalItems to searchResult.hasMore
    }

    suspend fun getHome(
        region: String = config.defaultRegion,
        profileId: String = config.defaultProfileId
    ): V4HomeResponse {
        val normRegion = normalizeCachePart(region, config.defaultRegion, 16).uppercase(Locale.ROOT)
        val normProfile = normalizeCachePart(profileId, config.defaultProfileId, 64)
        val cacheKey = "$normRegion:$normProfile"
        val enabledIds = providerManager.listStatuses().filter { it.enabled }.map { it.id }.toSet()
        val cached = homeCache[cacheKey]
        val now = clock()

        val homeEntry = if (cached != null && cached.enabledIds == enabledIds) {
            val age = now - cached.fetchedAtMs
            if (age < HOME_CACHE_TTL_MS) {
                cached
            } else if (age < HOME_STALE_MAX_MS) {
                triggerBackgroundHomeRefresh(cacheKey, enabledIds)
                cached
            } else {
                fetchHomeSingleFlight(cacheKey, enabledIds)
            }
        } else {
            fetchHomeSingleFlight(cacheKey, enabledIds)
        }

        // Batch watch-history & local cached metadata lookups (zero N+1, zero blocking TMDB network calls)
        val continueHistory = repositories.watchHistory.listContinueWatching(profileId, limit = 12)
        val historyByCanonical = batchHistoryMap(profileId)
        val providerMapsByNativeCid = homeEntry.sections
            .map { it.providerId }
            .distinct()
            .flatMap { pid -> repositories.providerItemMap.listByProvider(pid, limit = 500) }
            .associateBy { CanonicalId.format(it.providerId, it.providerItemId) }
        val allCanonicalIds = buildSet {
            continueHistory.forEach { add(it.canonicalId) }
            homeEntry.sections.forEach { sec ->
                sec.items.forEach { item ->
                    add(item.canonicalId)
                    providerMapsByNativeCid[item.canonicalId]?.canonicalId?.let(::add)
                }
            }
        }
        val localItems = repositories.mediaItems.findByCanonicalIds(allCanonicalIds)

        val sections = mutableListOf<V4HomeSection>()
        if (continueHistory.isNotEmpty()) {
            val cwItems = continueHistory.map { h ->
                val local = localItems[h.canonicalId]
                val artUrl = registerOrTokenArtwork(h.posterUrl, 300)
                    ?: local?.posterPath?.let { registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_POSTER, 300) }
                val backdropUrl = local?.backdropPath?.let { registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_BACKDROP, 1280) }
                V4SearchItem(
                    canonicalId = h.canonicalId,
                    mediaType = local?.mediaType ?: if (h.episodeId != null) "SERIES" else "MOVIE",
                    title = h.title,
                    originalTitle = local?.originalTitle,
                    year = local?.year,
                    overview = local?.overview,
                    posterArtworkUrl = artUrl,
                    backdropArtworkUrl = backdropUrl,
                    tmdbId = local?.tmdbId,
                    imdbId = local?.imdbId,
                    availabilitySummary = V4AvailabilitySummary(
                        primaryState = AvailabilityState.PLAYABLE_IN_APP.name,
                        offerCount = 1,
                        playableInAppCount = 1,
                        externalOfferCount = 0
                    ),
                    playbackSummary = "PLAYABLE_IN_APP",
                    providerBadges = listOf(
                        V4ProviderBadge(h.providerId, formatProviderName(h.providerId), "PLAYABLE")
                    ),
                    resumePositionMs = h.positionMs,
                    durationMs = h.durationMs.takeIf { it > 0L } ?: local?.runtimeMs,
                    genres = parseGenresFromMetadataJson(local?.metadataJson)
                )
            }
            if (cwItems.isNotEmpty()) {
                sections += V4HomeSection(
                    id = "continue_watching",
                    title = "Continue Watching",
                    kind = "continue_watching",
                    items = cwItems
                )
            }
        }

        val isKids = repositories.profiles.getProfile(normProfile)?.isKids == true
        val watchedGenres = continueHistory
            .flatMap { h ->
                val local = localItems[h.canonicalId]
                parseGenresFromMetadataJson(local?.metadataJson)
            }
            .map { it.lowercase(Locale.ROOT) }
            .distinct()

        for (sec in homeEntry.sections) {
            val items = sec.items
                .filter { !OpenSourcesProvider.isPreviewTitle(it.title) }
                .map { item ->
                    val mappedCid = providerMapsByNativeCid[item.canonicalId]?.canonicalId
                    val local = localItems[item.canonicalId] ?: mappedCid?.let { localItems[it] }
                    val history = historyByCanonical[item.canonicalId] ?: mappedCid?.let { historyByCanonical[it] }
                    item.toV4SearchItem(
                        history = history,
                        tmdbEnrich = null,
                        localItem = local
                    )
                }
                .filter { !isKids || isKidsSafeItem(it, localItems[it.canonicalId]) }
            if (items.isNotEmpty()) {
                sections += V4HomeSection(
                    id = sec.id,
                    title = sec.title,
                    kind = sec.kind,
                    items = items
                )
            }
        }

        if (watchedGenres.isNotEmpty()) {
            val watchedIds = continueHistory.map { it.canonicalId }.toSet()
            val candidateItems = sections
                .filter { it.kind != "continue_watching" }
                .flatMap { it.items }
                .distinctBy { it.canonicalId }
                .filter { it.canonicalId !in watchedIds }
                .filter { item ->
                    item.genres.any { g -> g.lowercase(Locale.ROOT) in watchedGenres }
                }
                .take(12)
            if (candidateItems.isNotEmpty()) {
                sections += V4HomeSection(
                    id = "recommended",
                    title = "Recommended for You",
                    kind = "recommended",
                    items = candidateItems
                )
            }
        }

        val hero = sections.firstOrNull { it.kind != "continue_watching" }?.items?.firstOrNull()
            ?: sections.firstOrNull()?.items?.firstOrNull()

        return V4HomeResponse(
            profileId = profileId,
            region = region,
            hero = hero,
            sections = sections,
            partialResults = homeEntry.partialResults,
            providerWarnings = homeEntry.warnings
        )
    }

    suspend fun browse(
        mediaTypeFilter: String? = null,
        genre: String? = null,
        year: Int? = null,
        providerId: String? = null,
        region: String = config.defaultRegion,
        page: Int = 1,
        profileId: String = config.defaultProfileId
    ): Pair<List<V4SearchItem>, Boolean> {
        val safePage = page.coerceAtLeast(1)
        val normalizedGenre = genre?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)
        val requestedProvider = providerId?.trim()?.takeIf { it.isNotEmpty() }

        val providers = providerManager.getEnabledCatalogProviders().filter { p ->
            if (requestedProvider != null) {
                p.id.equals(requestedProvider, ignoreCase = true)
            } else {
                !(p.kind == ProviderKind.CLOUDSTREAM_COMPAT &&
                    p.isVideoClipPlatform &&
                    !config.featureFlags.enableCloudStreamHomeRails)
            }
        }
        if (providers.isEmpty()) return emptyList<V4SearchItem>() to false

        data class BrowsePageResult(
            val items: List<MediaResult>,
            val hasNext: Boolean
        )

        val collected = supervisorScope {
            providers.map { prov ->
                async {
                    try {
                        withTimeout(BROWSE_TIMEOUT_MS) {
                            val categories = prov.listCatalogCategories().take(3)
                            val pages = coroutineScope {
                                categories.map { cat ->
                                    async { prov.getCatalog(cat.id, safePage) }
                                }.awaitAll()
                            }
                            BrowsePageResult(
                                items = pages.flatMap { it.items },
                                hasNext = pages.any { it.hasNext }
                            )
                        }
                    } catch (_: TimeoutCancellationException) {
                        BrowsePageResult(emptyList(), false)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        BrowsePageResult(emptyList(), false)
                    }
                }
            }.awaitAll()
        }

        val allRaw = collected.flatMap { it.items }
            .filter { !OpenSourcesProvider.isPreviewTitle(it.title) }
            .filter { matchesMediaTypeFilter(it.mediaType, mediaTypeFilter) }
            .filter { year == null || it.year == null || it.year == year }
            .distinctBy { it.canonicalId }

        val historyByCanonical = batchHistoryMap(profileId)
        val localItems = repositories.mediaItems.findByCanonicalIds(allRaw.map { it.canonicalId })

        val mapped = allRaw.mapNotNull { item ->
            val local = localItems[item.canonicalId]
            var itemGenres = parseGenresFromMetadataJson(local?.metadataJson)
            if (normalizedGenre != null && itemGenres.isEmpty() &&
                item.providerId == OpenSourcesProvider.PROVIDER_ID && !item.mediaId.startsWith("ia-")
            ) {
                itemGenres = runCatching { providerManager.loadDetails(item.canonicalId).tags }.getOrDefault(emptyList())
            }
            if (normalizedGenre != null) {
                val matchesGenre = itemGenres.any { it.equals(normalizedGenre, ignoreCase = true) || it.lowercase(Locale.ROOT).contains(normalizedGenre) } ||
                    item.title.lowercase(Locale.ROOT).contains(normalizedGenre)
                if (!matchesGenre) return@mapNotNull null
            }
            if (year != null && item.year == null && local?.year != year) {
                return@mapNotNull null
            }
            item.toV4SearchItem(
                history = historyByCanonical[item.canonicalId],
                tmdbEnrich = null,
                localItem = local
            ).let { dto ->
                if (dto.genres.isEmpty() && itemGenres.isNotEmpty()) dto.copy(genres = itemGenres) else dto
            }
        }

        val pageSize = 20
        val hasMore = collected.any { it.hasNext } || mapped.size > pageSize
        return mapped.take(pageSize) to hasMore
    }

    suspend fun getTitleDetails(
        canonicalId: String,
        region: String = config.defaultRegion,
        profileId: String = config.defaultProfileId
    ): V4TitleDetails? {
        val watchlistMatch = repositories.watchlist.contains(profileId, canonicalId)
        val historyRecords = repositories.watchHistory.listByTitle(profileId, canonicalId)
        val historyByItemKey = historyRecords.associateBy { it.itemKey }
        val latestHistory = historyRecords.firstOrNull()

        val isTmdbId = canonicalId.startsWith("tmdb:")
        val parsedTmdbParts = if (isTmdbId) canonicalId.split(':') else emptyList()
        val directTmdbId = if (parsedTmdbParts.size == 3) parsedTmdbParts[2].toIntOrNull() else null

        var providerDetails: MediaDetails? = null
        var tmdbEnrich: TmdbParsedDetails? = null
        var localItem = repositories.mediaItems.findByCanonicalId(canonicalId)

        if (isTmdbId) {
            tmdbEnrich = withTimeoutOrNull(TMDB_DETAILS_TIMEOUT_MS) {
                runCatching { tmdbClient.getDetails(canonicalId, region) }.getOrNull()
            }
            localItem = tmdbEnrich?.item ?: localItem
            if (localItem == null && tmdbEnrich == null) return null

            var mappings = repositories.providerItemMap.findSiblingMappings(canonicalId, directTmdbId)
            if (mappings.isEmpty() && localItem != null) {
                mappings = discoverLiveMappingsForTitle(
                    title = localItem.title,
                    year = localItem.year,
                    mediaType = parseMediaTypeSafe(localItem.mediaType),
                    tmdbId = directTmdbId,
                    canonicalTarget = canonicalId
                )
            }
            val primaryMapping = mappings.firstOrNull { isProviderActive(it.providerId) } ?: mappings.firstOrNull()
            if (primaryMapping != null) {
                providerDetails = runCatching {
                    providerManager.loadDetails(primaryMapping.providerId, primaryMapping.providerItemId)
                }.getOrNull()
            }
        } else {
            providerDetails = runCatching { providerManager.loadDetails(canonicalId) }.getOrNull()
            if (providerDetails == null && localItem == null) return null

            if (providerDetails != null) {
                repositories.providerItemMap.upsert(
                    ProviderItemMapRecord(
                        providerId = providerDetails.providerId,
                        providerItemId = providerDetails.mediaId,
                        canonicalId = canonicalId,
                        mediaType = providerDetails.mediaType.name,
                        matchMethod = "PROVIDER_NATIVE",
                        matchConfidence = 1.0,
                        lastVerifiedAt = clock()
                    )
                )
            }

            val existingTmdbId = localItem?.tmdbId
            tmdbEnrich = if (tmdbClient.isConfigured()) {
                withTimeoutOrNull(TMDB_DETAILS_TIMEOUT_MS) {
                    if (existingTmdbId != null) {
                        val kind = if ((providerDetails?.mediaType ?: parseMediaTypeSafe(localItem?.mediaType)) == MediaType.MOVIE) "movie" else "tv"
                        runCatching { tmdbClient.getDetails("tmdb:$kind:$existingTmdbId", region) }.getOrNull()
                    } else if (providerDetails != null) {
                        runCatching {
                            tmdbClient.enrichDetails(providerDetails.title, providerDetails.year, providerDetails.mediaType)
                        }.getOrNull()
                    } else null
                }
            } else null

            if (tmdbEnrich != null && providerDetails != null) {
                repositories.mediaItems.upsert(
                    MediaItemRecord(
                        canonicalId = canonicalId,
                        mediaType = providerDetails.mediaType.name,
                        tmdbId = tmdbEnrich.item.tmdbId,
                        imdbId = tmdbEnrich.item.imdbId,
                        title = providerDetails.title,
                        originalTitle = tmdbEnrich.item.originalTitle,
                        year = providerDetails.year ?: tmdbEnrich.item.year,
                        overview = providerDetails.plot ?: tmdbEnrich.item.overview,
                        posterPath = tmdbEnrich.item.posterPath,
                        backdropPath = tmdbEnrich.item.backdropPath,
                        runtimeMs = providerDetails.durationMs ?: tmdbEnrich.item.runtimeMs,
                        seasonCount = tmdbEnrich.item.seasonCount,
                        episodeCount = tmdbEnrich.item.episodeCount,
                        certification = tmdbEnrich.item.certification,
                        metadataJson = tmdbEnrich.item.metadataJson,
                        metadataProvider = providerDetails.providerId,
                        updatedAt = clock()
                    )
                )
            }
        }

        val resolvedTitle = providerDetails?.title ?: tmdbEnrich?.item?.title ?: localItem?.title ?: return null
        val resolvedType = providerDetails?.mediaType
            ?: parseMediaTypeSafe(tmdbEnrich?.item?.mediaType ?: localItem?.mediaType)
        val resolvedYear = providerDetails?.year ?: tmdbEnrich?.item?.year ?: localItem?.year
        val resolvedTmdbId = tmdbEnrich?.item?.tmdbId ?: localItem?.tmdbId ?: directTmdbId

        if (providerDetails != null) {
            localItem = persistEpisodeMappings(
                canonicalId = canonicalId,
                providerDetails = providerDetails,
                localItem = localItem,
                fallbackTitle = resolvedTitle,
                fallbackMediaType = resolvedType,
                fallbackYear = resolvedYear
            )
        }

        // Aggregate all verified playable providers from provider_item_map + sibling TMDB mappings + primary details
        val sources = collectTitleSourceSummaries(
            canonicalId = canonicalId,
            tmdbId = resolvedTmdbId,
            primaryDetails = providerDetails,
            title = resolvedTitle,
            year = resolvedYear,
            mediaType = resolvedType,
            includeLiveCodecProbe = false
        )

        val trailers = tmdbEnrich?.trailers ?: emptyList()
        val offers = if (config.featureFlags.enableCommercialOffers) {
            (tmdbEnrich?.offers ?: repositories.availabilityOffers.getOffers(canonicalId, region)).map { o ->
                V4OfferItem(
                    id = o.id,
                    offerType = o.offerType,
                    serviceName = o.serviceName,
                    serviceLogoUrl = o.serviceLogoUrl,
                    webUrl = o.webUrl,
                    deeplinkUrl = o.deeplinkUrl,
                    priceAmount = o.priceAmount,
                    currency = o.currency,
                    qualityLabel = o.qualityLabel,
                    regionCode = o.regionCode,
                    checkedAt = o.checkedAt,
                    expiresAt = o.expiresAt,
                    sourceAttribution = o.sourceAttribution
                )
            }
        } else {
            emptyList()
        }

        val hasResume = (latestHistory?.positionMs ?: 0L) > 5_000L && latestHistory?.completed == false
        val primaryAction = when {
            sources.isNotEmpty() -> if (hasResume) "RESUME" else "PLAY"
            trailers.isNotEmpty() -> "TRAILER_ONLY"
            else -> "UNAVAILABLE"
        }
        val availabilityState = when {
            sources.isNotEmpty() -> AvailabilityState.PLAYABLE_IN_APP.name
            trailers.isNotEmpty() -> AvailabilityState.TRAILER_ONLY.name
            else -> AvailabilityState.NO_CONFIRMED_OFFER.name
        }

        val posterUrl = providerDetails?.posterUrl?.let { registerOrTokenArtwork(it, 300) }
            ?: (tmdbEnrich?.item?.posterPath ?: localItem?.posterPath)?.let {
                registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_POSTER, 300)
            }
        val backdropUrl = providerDetails?.backdropUrl?.let { registerOrTokenArtwork(it, 1280) }
            ?: (tmdbEnrich?.item?.backdropPath ?: localItem?.backdropPath)?.let {
                registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_BACKDROP, 1280)
            }

        val persistedEpisodeMappings = parsePersistedEpisodeMappings(localItem?.metadataJson)
        val episodes = if (providerDetails != null && providerDetails.episodes.isNotEmpty()) {
            providerDetails.episodes.mapIndexed { idx, ep ->
                val epHistory = historyByItemKey[ep.id]
                V4EpisodeItem(
                    id = ep.id,
                    seasonNumber = ep.season ?: 1,
                    episodeNumber = ep.episode ?: (idx + 1),
                    name = ep.title,
                    overview = ep.plot,
                    stillArtworkUrl = registerOrTokenArtwork(ep.posterUrl, 300),
                    durationMs = ep.durationMs,
                    providerId = providerDetails.providerId,
                    providerItemId = ep.mediaId,
                    resumePositionMs = epHistory?.positionMs ?: 0L,
                    completed = epHistory?.completed ?: false
                )
            }
        } else {
            tmdbEnrich?.episodes?.map { ep ->
                val epHistory = historyByItemKey[ep.id]
                val persistedMatch = persistedEpisodeMappings[episodeMappingKey(ep.seasonNumber, ep.episodeNumber)]
                ep.copy(
                    resumePositionMs = epHistory?.positionMs ?: 0L,
                    completed = epHistory?.completed ?: false,
                    providerId = ep.providerId ?: persistedMatch?.providerId,
                    providerItemId = ep.providerItemId ?: persistedMatch?.providerItemId
                )
            } ?: emptyList()
        }
        val nextUpEpisode = computeNextUpEpisode(
            canonicalId = canonicalId,
            episodes = episodes,
            historyRecords = historyRecords,
            region = region,
            profileId = profileId
        )

        val similar = (tmdbEnrich?.similar ?: emptyList()).map { sim ->
            sim.copy(
                availabilitySummary = sim.availabilitySummary.copy(externalOfferCount = 0)
            )
        }

        val genres = ((providerDetails?.tags ?: emptyList()) +
            (tmdbEnrich?.genres ?: parseGenresFromMetadataJson(localItem?.metadataJson)))
            .distinct()

        val allSeasonNumbers = ((tmdbEnrich?.seasonNumbers ?: emptyList()) + episodes.map { it.seasonNumber })
            .filter { it > 0 }
            .distinct()
            .sorted()

        return V4TitleDetails(
            canonicalId = canonicalId,
            mediaType = resolvedType.name,
            title = resolvedTitle,
            originalTitle = tmdbEnrich?.item?.originalTitle ?: localItem?.originalTitle,
            year = resolvedYear,
            overview = providerDetails?.plot ?: tmdbEnrich?.item?.overview ?: localItem?.overview,
            genres = genres,
            runtimeMs = providerDetails?.durationMs ?: tmdbEnrich?.item?.runtimeMs ?: localItem?.runtimeMs,
            voteAverage = tmdbEnrich?.voteAverage,
            posterArtworkUrl = posterUrl,
            backdropArtworkUrl = backdropUrl,
            tmdbId = resolvedTmdbId,
            imdbId = tmdbEnrich?.item?.imdbId ?: localItem?.imdbId,
            inWatchlist = watchlistMatch,
            resumePositionMs = latestHistory?.positionMs ?: 0L,
            resumeEpisodeId = latestHistory?.episodeId,
            primaryAction = primaryAction,
            availabilityState = availabilityState,
            cast = tmdbEnrich?.cast ?: emptyList(),
            trailers = trailers,
            episodes = episodes,
            seasonNumbers = allSeasonNumbers,
            nextUpEpisode = nextUpEpisode,
            collectionId = tmdbEnrich?.collectionId,
            collectionName = tmdbEnrich?.collectionName,
            similar = similar,
            offers = offers,
            sources = sources,
            attribution = if (tmdbEnrich != null) "Metadata enriched by TMDB" else null
        )
    }

    suspend fun getTitleSeason(
        canonicalId: String,
        seasonNumber: Int,
        region: String = config.defaultRegion,
        profileId: String = config.defaultProfileId
    ): V4SeasonDetails? {
        if (seasonNumber <= 0) return null

        val historyByItemKey = repositories.watchHistory.listByTitle(profileId, canonicalId).associateBy { it.itemKey }
        var localItem = repositories.mediaItems.findByCanonicalId(canonicalId)
        val localMediaType = parseMediaTypeSafe(localItem?.mediaType)
        val directTmdbParts = canonicalId.split(':').takeIf { canonicalId.startsWith("tmdb:") }
        val directKind = directTmdbParts?.getOrNull(1)
        val directTmdbId = directTmdbParts?.getOrNull(2)?.toIntOrNull()
        val parsedPair = CanonicalId.parse(canonicalId)
        val providerDetails = if (parsedPair != null && !parsedPair.first.equals("tmdb", ignoreCase = true)) {
            runCatching { providerManager.loadDetails(parsedPair.first, parsedPair.second) }.getOrNull()
        } else {
            null
        }

        if (providerDetails != null) {
            localItem = persistEpisodeMappings(
                canonicalId = canonicalId,
                providerDetails = providerDetails,
                localItem = localItem,
                fallbackTitle = providerDetails.title,
                fallbackMediaType = providerDetails.mediaType,
                fallbackYear = providerDetails.year
            )
        }

        var providerSeasonEpisodes: List<V4EpisodeItem>? = null
        if (providerDetails != null) {
            providerSeasonEpisodes = providerDetails.episodes
                .filter { it.season == seasonNumber }
                .sortedWith(compareBy<EpisodeInfo>({ it.episode ?: Int.MAX_VALUE }, { it.id }))
                .mapIndexed { idx, ep ->
                    val epHistory = historyByItemKey[ep.id]
                    V4EpisodeItem(
                        id = ep.id,
                        seasonNumber = ep.season ?: seasonNumber,
                        episodeNumber = ep.episode ?: (idx + 1),
                        name = ep.title,
                        overview = ep.plot,
                        stillArtworkUrl = registerOrTokenArtwork(ep.posterUrl, 300),
                        durationMs = ep.durationMs,
                        providerId = providerDetails.providerId,
                        providerItemId = ep.mediaId,
                        resumePositionMs = epHistory?.positionMs ?: 0L,
                        completed = epHistory?.completed ?: false
                    )
                }
        }
        val persistedEpisodeMappings = parsePersistedEpisodeMappings(localItem?.metadataJson)

        val tmdbCanonicalId = when {
            directKind == "movie" -> return null
            directKind == "tv" && directTmdbId != null -> canonicalId
            localItem?.tmdbId != null && localMediaType != MediaType.MOVIE -> "tmdb:tv:${localItem.tmdbId}"
            else -> {
                when {
                    providerDetails?.mediaType == MediaType.MOVIE -> return null
                    providerDetails != null && tmdbClient.isConfigured() -> {
                        val enriched = withTimeoutOrNull(TMDB_DETAILS_TIMEOUT_MS) {
                            runCatching {
                                tmdbClient.enrichDetails(providerDetails.title, providerDetails.year, providerDetails.mediaType)
                            }.getOrNull()
                        }
                        val tmdbId = enriched?.item?.tmdbId ?: return null
                        if ((enriched.item.mediaType == "MOVIE") || providerDetails.mediaType == MediaType.MOVIE) return null
                        repositories.mediaItems.upsert(
                            MediaItemRecord(
                                canonicalId = canonicalId,
                                mediaType = providerDetails.mediaType.name,
                                tmdbId = tmdbId,
                                imdbId = enriched.item.imdbId,
                                title = providerDetails.title,
                                originalTitle = enriched.item.originalTitle,
                                year = providerDetails.year ?: enriched.item.year,
                                overview = providerDetails.plot ?: enriched.item.overview,
                                posterPath = enriched.item.posterPath,
                                backdropPath = enriched.item.backdropPath,
                                runtimeMs = providerDetails.durationMs ?: enriched.item.runtimeMs,
                                seasonCount = enriched.item.seasonCount,
                                episodeCount = enriched.item.episodeCount,
                                certification = enriched.item.certification,
                                metadataJson = enriched.item.metadataJson,
                                metadataProvider = providerDetails.providerId,
                                updatedAt = clock()
                            )
                        )
                        "tmdb:tv:$tmdbId"
                    }
                    else -> return null
                }
            }
        }

        val episodes = withTimeoutOrNull(TMDB_DETAILS_TIMEOUT_MS) {
            runCatching { tmdbClient.getSeasonEpisodes(tmdbCanonicalId, seasonNumber, region) }.getOrNull()
        } ?: return null

        return V4SeasonDetails(
            canonicalId = canonicalId,
            seasonNumber = seasonNumber,
            episodes = episodes.map { ep ->
                val epHistory = historyByItemKey[ep.id]
                val liveProviderMatch = providerSeasonEpisodes?.firstOrNull {
                    it.seasonNumber == ep.seasonNumber && it.episodeNumber == ep.episodeNumber
                }
                val persistedProviderMatch = persistedEpisodeMappings[episodeMappingKey(ep.seasonNumber, ep.episodeNumber)]
                ep.copy(
                    resumePositionMs = epHistory?.positionMs ?: 0L,
                    completed = epHistory?.completed ?: false,
                    providerId = liveProviderMatch?.providerId ?: persistedProviderMatch?.providerId,
                    providerItemId = liveProviderMatch?.providerItemId ?: persistedProviderMatch?.providerItemId
                )
            }
        )
    }

    suspend fun getTitleSources(canonicalId: String): List<V4SourceSummary> {
        val localItem = repositories.mediaItems.findByCanonicalId(canonicalId)
        val parsedTmdbParts = if (canonicalId.startsWith("tmdb:")) canonicalId.split(':') else emptyList()
        val directTmdbId = if (parsedTmdbParts.size == 3) parsedTmdbParts[2].toIntOrNull() else null
        val tmdbId = localItem?.tmdbId ?: directTmdbId

        val parsedPair = CanonicalId.parse(canonicalId)
        val primaryDetails = if (parsedPair != null && !parsedPair.first.equals("tmdb", ignoreCase = true)) {
            runCatching { providerManager.loadDetails(parsedPair.first, parsedPair.second) }.getOrNull()
        } else null

        val title = primaryDetails?.title ?: localItem?.title
        val year = primaryDetails?.year ?: localItem?.year
        val mediaType = primaryDetails?.mediaType ?: parseMediaTypeSafe(localItem?.mediaType)

        return collectTitleSourceSummaries(
            canonicalId = canonicalId,
            tmdbId = tmdbId,
            primaryDetails = primaryDetails,
            title = title,
            year = year,
            mediaType = mediaType,
            includeLiveCodecProbe = true
        )
    }

    suspend fun getLibrary(
        providerId: String? = null,
        mediaTypeFilter: String? = null,
        unwatchedOnly: Boolean = false,
        profileId: String = config.defaultProfileId
    ): V4LibraryResponse {
        val requestedPid = providerId?.trim()?.takeIf { it.isNotEmpty() }
        val libProviders = providerManager.getPersonalLibraryProviders().filter { p ->
            requestedPid == null || p.id.equals(requestedPid, ignoreCase = true)
        }
        if (libProviders.isEmpty()) {
            return V4LibraryResponse(collections = emptyList(), items = emptyList())
        }

        val collections = supervisorScope {
            libProviders.map { prov ->
                async {
                    try {
                        withTimeout(BROWSE_TIMEOUT_MS) {
                            prov.getLibraries().map { col ->
                                LibraryCollectionDto(
                                    id = col.id,
                                    name = col.name,
                                    collectionType = col.collectionType,
                                    providerId = prov.id,
                                    itemCount = col.itemCount
                                )
                            }
                        }
                    } catch (_: TimeoutCancellationException) {
                        emptyList()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        // Ensure initial sync if no mapped items exist yet for a connected library provider
        for (prov in libProviders) {
            if (repositories.providerItemMap.listByProvider(prov.id, limit = 1).isEmpty()) {
                runCatching { syncLibrary(prov.id) }
            }
        }

        val mappings = libProviders.flatMap { prov ->
            repositories.providerItemMap.listByProvider(prov.id, limit = 500)
        }
        val mediaItemsByCid = repositories.mediaItems.findByCanonicalIds(mappings.map { it.canonicalId })
        val completedIds = repositories.watchHistory.listCompletedCanonicalIds(profileId)
        val historyByCanonical = batchHistoryMap(profileId)

        val items = mappings.mapNotNull { mapping ->
            val mediaType = parseMediaTypeSafe(mapping.mediaType)
            if (!matchesMediaTypeFilter(mediaType, mediaTypeFilter)) return@mapNotNull null
            if (unwatchedOnly && mapping.canonicalId in completedIds) return@mapNotNull null

            val local = mediaItemsByCid[mapping.canonicalId]
            val history = historyByCanonical[mapping.canonicalId]
            val title = local?.title ?: mapping.providerItemId
            val poster = local?.posterPath?.let { registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_POSTER, 300) }
            val backdrop = local?.backdropPath?.let { registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_BACKDROP, 1280) }

            V4SearchItem(
                canonicalId = mapping.canonicalId,
                mediaType = mediaType.name,
                title = title,
                originalTitle = local?.originalTitle,
                year = local?.year,
                overview = local?.overview,
                posterArtworkUrl = poster,
                backdropArtworkUrl = backdrop,
                tmdbId = local?.tmdbId,
                imdbId = local?.imdbId,
                availabilitySummary = V4AvailabilitySummary(
                    primaryState = AvailabilityState.PLAYABLE_IN_APP.name,
                    offerCount = 1,
                    playableInAppCount = 1,
                    externalOfferCount = 0
                ),
                playbackSummary = "PLAYABLE_IN_APP",
                providerBadges = listOf(
                    V4ProviderBadge(mapping.providerId, formatProviderName(mapping.providerId), "PERSONAL_LIBRARY")
                ),
                resumePositionMs = history?.positionMs,
                durationMs = local?.runtimeMs,
                genres = parseGenresFromMetadataJson(local?.metadataJson)
            )
        }.distinctBy { it.canonicalId }

        return V4LibraryResponse(
            collections = collections,
            items = items
        )
    }

    suspend fun syncLibrary(providerId: String? = null): LibrarySyncResultDto {
        val startMs = clock()
        val requestedPid = providerId?.trim()?.takeIf { it.isNotEmpty() }
        val libProviders = providerManager.getPersonalLibraryProviders().filter { p ->
            requestedPid == null || p.id.equals(requestedPid, ignoreCase = true)
        }
        if (libProviders.isEmpty()) {
            return LibrarySyncResultDto(syncedCount = 0, mappedCount = 0, durationMs = 0L)
        }

        val allItems = supervisorScope {
            libProviders.map { prov ->
                async {
                    prov.syncLibraryItems(null)
                }
            }.awaitAll().flatten()
        }

        var mappedCount = 0
        val now = clock()
        for (item in allItems) {
            val canonicalId = when {
                item.tmdbId != null -> {
                    val kind = if (item.mediaType == MediaType.MOVIE) "movie" else "tv"
                    "tmdb:$kind:${item.tmdbId}"
                }
                else -> CanonicalId.format(item.providerId, item.providerItemId)
            }
            val matchMethod = when {
                item.tmdbId != null -> "TMDB_ID"
                !item.imdbId.isNullOrBlank() -> "IMDB_ID"
                else -> "PROVIDER_NATIVE"
            }
            val metadataJson = if (item.genres.isNotEmpty()) {
                buildJsonObject {
                    put("genres", JsonArray(item.genres.map(::JsonPrimitive)))
                }.toString()
            } else null

            repositories.mediaItems.upsert(
                MediaItemRecord(
                    canonicalId = canonicalId,
                    mediaType = item.mediaType.name,
                    tmdbId = item.tmdbId,
                    imdbId = item.imdbId,
                    title = item.title,
                    originalTitle = null,
                    year = item.year,
                    overview = item.overview,
                    posterPath = item.posterUrl,
                    backdropPath = item.backdropUrl,
                    runtimeMs = item.runtimeMs,
                    seasonCount = null,
                    episodeCount = null,
                    certification = null,
                    metadataJson = metadataJson,
                    metadataProvider = item.providerId,
                    updatedAt = now
                )
            )

            repositories.providerItemMap.upsert(
                ProviderItemMapRecord(
                    providerId = item.providerId,
                    providerItemId = item.providerItemId,
                    canonicalId = canonicalId,
                    mediaType = item.mediaType.name,
                    matchMethod = matchMethod,
                    matchConfidence = 1.0,
                    lastVerifiedAt = now
                )
            )
            mappedCount++

            if (item.played || item.playbackPositionMs > 0L) {
                val existing = repositories.watchHistory.getProgress(config.defaultProfileId, canonicalId, null)
                if (existing == null) {
                    repositories.watchHistory.upsertProgress(
                        profileId = config.defaultProfileId,
                        canonicalId = canonicalId,
                        providerId = item.providerId,
                        mediaId = item.providerItemId,
                        episodeId = null,
                        title = item.title,
                        posterUrl = item.posterUrl,
                        positionMs = item.playbackPositionMs,
                        durationMs = item.runtimeMs ?: 0L,
                        completed = item.played
                    )
                }
            }
        }

        val durationMs = (clock() - startMs).coerceAtLeast(0L)
        return LibrarySyncResultDto(
            syncedCount = allItems.size,
            mappedCount = mappedCount,
            durationMs = durationMs
        )
    }

    private suspend fun collectTitleSourceSummaries(
        canonicalId: String,
        tmdbId: Int?,
        primaryDetails: MediaDetails?,
        title: String?,
        year: Int?,
        mediaType: MediaType,
        includeLiveCodecProbe: Boolean
    ): List<V4SourceSummary> {
        val mappingList = repositories.providerItemMap.findSiblingMappings(canonicalId, tmdbId).toMutableList()

        if (primaryDetails != null && mappingList.none { it.providerId == primaryDetails.providerId && it.providerItemId == primaryDetails.mediaId }) {
            mappingList.add(
                0,
                ProviderItemMapRecord(
                    providerId = primaryDetails.providerId,
                    providerItemId = primaryDetails.mediaId,
                    canonicalId = canonicalId,
                    mediaType = primaryDetails.mediaType.name,
                    matchMethod = "PROVIDER_NATIVE",
                    matchConfidence = 1.0,
                    lastVerifiedAt = clock()
                )
            )
        }

        // Also check live hits across enabled providers when title is known (within a strict short budget)
        if (!title.isNullOrBlank()) {
            val liveHits = withTimeoutOrNull(1_800L) {
                runCatching { providerManager.searchWithStatus(title, 1).rawItems }.getOrDefault(emptyList())
            }.orEmpty()
            val normTarget = normalizeTitle(title)
            for (hit in liveHits) {
                if (OpenSourcesProvider.isPreviewTitle(hit.title)) continue
                val titleOk = normalizeTitle(hit.title) == normTarget
                val yearOk = year == null || hit.year == null || kotlin.math.abs(year - hit.year) <= 1
                val typeOk = hit.mediaType == mediaType ||
                    (hit.mediaType == MediaType.SERIES && mediaType == MediaType.ANIME) ||
                    (hit.mediaType == MediaType.ANIME && mediaType == MediaType.SERIES)
                if (titleOk && yearOk && typeOk &&
                    mappingList.none { it.providerId == hit.providerId && it.providerItemId == hit.mediaId }
                ) {
                    mappingList += ProviderItemMapRecord(
                        providerId = hit.providerId,
                        providerItemId = hit.mediaId,
                        canonicalId = hit.canonicalId,
                        mediaType = hit.mediaType.name,
                        matchMethod = "LIVE_TITLE_MATCH",
                        matchConfidence = 0.8,
                        lastVerifiedAt = clock()
                    )
                }
            }
        }

        val distinctMappings = mappingList.distinctBy { it.providerId to it.providerItemId }
            .filter { isProviderActive(it.providerId) }

        val cachedAssets = repositories.mediaAssets.getAssetsForCanonical(canonicalId)
            .groupBy { it.providerId to it.providerItemId }

        if (!includeLiveCodecProbe) {
            return distinctMappings.map { m ->
                val asset = cachedAssets[m.providerId to m.providerItemId]?.firstOrNull()
                V4SourceSummary(
                    providerId = m.providerId,
                    providerName = formatProviderName(m.providerId),
                    providerItemId = m.providerItemId,
                    assetType = asset?.assetType ?: if (m.mediaType == "MOVIE") AssetType.FEATURE_FILM.name else AssetType.EPISODE.name,
                    authorizationMode = "IN_APP_AUTHORIZED",
                    label = "Play via ${formatProviderName(m.providerId)}",
                    qualityLabel = asset?.height?.let { "${it}p" },
                    container = asset?.container,
                    videoCodec = asset?.videoCodec,
                    audioCodec = asset?.audioCodec,
                    width = asset?.width,
                    height = asset?.height,
                    bitrateBps = asset?.bitrateBps,
                    metadataConfidence = asset?.provenance ?: "UNKNOWN",
                    compatible = true
                )
            }
        }

        // For Source Picker (/sources), probe PlaybackSource details concurrently with strict bounded timeout
        return supervisorScope {
            distinctMappings.map { m ->
                async {
                    val cachedAsset = cachedAssets[m.providerId to m.providerItemId]?.firstOrNull()
                    val resolved = withTimeoutOrNull(2_000L) {
                        runCatching {
                            providerManager.resolveSources(m.providerId, m.providerItemId, PlaybackContext())
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                    if (resolved.isEmpty()) {
                        listOf(
                            V4SourceSummary(
                                providerId = m.providerId,
                                providerName = formatProviderName(m.providerId),
                                providerItemId = m.providerItemId,
                                assetType = cachedAsset?.assetType ?: if (m.mediaType == "MOVIE") AssetType.FEATURE_FILM.name else AssetType.EPISODE.name,
                                authorizationMode = cachedAsset?.authorizationMode ?: "IN_APP_AUTHORIZED",
                                label = "Play via ${formatProviderName(m.providerId)}",
                                qualityLabel = cachedAsset?.height?.let { "${it}p" },
                                container = cachedAsset?.container,
                                videoCodec = cachedAsset?.videoCodec,
                                audioCodec = cachedAsset?.audioCodec,
                                width = cachedAsset?.width,
                                height = cachedAsset?.height,
                                bitrateBps = cachedAsset?.bitrateBps,
                                metadataConfidence = cachedAsset?.provenance ?: "UNKNOWN",
                                compatible = true
                            )
                        )
                    } else {
                        resolved.map { src ->
                            val check = CodecCompatibility.checkSource(src, PlaybackContext())
                            val liveConfidence = src.provenance.metadataConfidence
                            val cachedConfidence = cachedAsset?.provenance
                                ?.let(::parseMetadataConfidence)
                                ?: SourceMetadataConfidence.UNKNOWN
                            val preferCachedVerifiedFields = cachedConfidence.strength() > liveConfidence.strength()
                            V4SourceSummary(
                                providerId = m.providerId,
                                providerName = src.provenance.providerName,
                                providerItemId = m.providerItemId,
                                assetType = cachedAsset?.assetType ?: src.assetType,
                                authorizationMode = if (check.isExternalAppOnly) "EXTERNAL_APP_ONLY" else "IN_APP_AUTHORIZED",
                                label = src.provenance.sourceLabel,
                                qualityLabel = preferredMetadataValue(src.height, cachedAsset?.height, preferCachedVerifiedFields)?.let { "${it}p" },
                                container = preferredMetadataValue(src.container.name, cachedAsset?.container, preferCachedVerifiedFields),
                                videoCodec = preferredMetadataValue(src.videoCodec, cachedAsset?.videoCodec, preferCachedVerifiedFields),
                                audioCodec = preferredMetadataValue(src.audioCodec, cachedAsset?.audioCodec, preferCachedVerifiedFields),
                                width = preferredMetadataValue(src.width, cachedAsset?.width, preferCachedVerifiedFields),
                                height = preferredMetadataValue(src.height, cachedAsset?.height, preferCachedVerifiedFields),
                                bitrateBps = preferredMetadataValue(src.bitrateBps, cachedAsset?.bitrateBps, preferCachedVerifiedFields),
                                metadataConfidence = if (cachedConfidence.strength() > liveConfidence.strength()) {
                                    cachedConfidence.name
                                } else {
                                    liveConfidence.name
                                },
                                compatible = check.compatible,
                                reason = check.reason
                            )
                        }
                    }
                }
            }.awaitAll().flatten()
        }
    }

    private fun parseMetadataConfidence(raw: String): SourceMetadataConfidence {
        return runCatching { SourceMetadataConfidence.valueOf(raw) }
            .getOrDefault(SourceMetadataConfidence.UNKNOWN)
    }

    private fun SourceMetadataConfidence.strength(): Int = when (this) {
        SourceMetadataConfidence.UNKNOWN -> 0
        SourceMetadataConfidence.HEURISTIC_INFERRED -> 1
        SourceMetadataConfidence.PROVIDER_DECLARED -> 2
        SourceMetadataConfidence.MANIFEST_VERIFIED -> 3
        SourceMetadataConfidence.MEDIA_PROBED -> 4
    }

    private fun <T> preferredMetadataValue(liveValue: T?, cachedValue: T?, preferCachedVerifiedFields: Boolean): T? {
        if (preferCachedVerifiedFields && cachedValue != null) return cachedValue
        return liveValue ?: cachedValue
    }

    private suspend fun discoverLiveMappingsForTitle(
        title: String,
        year: Int?,
        mediaType: MediaType,
        tmdbId: Int?,
        canonicalTarget: String
    ): List<ProviderItemMapRecord> {
        val hits = withTimeoutOrNull(1_800L) {
            runCatching { providerManager.searchWithStatus(title, 1).rawItems }.getOrDefault(emptyList())
        }.orEmpty()
        val normTarget = normalizeTitle(title)
        val now = clock()
        val discovered = mutableListOf<ProviderItemMapRecord>()
        for (hit in hits) {
            if (OpenSourcesProvider.isPreviewTitle(hit.title)) continue
            val titleOk = normalizeTitle(hit.title) == normTarget
            val yearOk = year == null || hit.year == null || kotlin.math.abs(year - hit.year) <= 1
            if (titleOk && yearOk) {
                val rec = ProviderItemMapRecord(
                    providerId = hit.providerId,
                    providerItemId = hit.mediaId,
                    canonicalId = canonicalTarget,
                    mediaType = mediaType.name,
                    matchMethod = if (tmdbId != null) "TMDB_TITLE_MATCH" else "TITLE_MATCH",
                    matchConfidence = 0.85,
                    lastVerifiedAt = now
                )
                repositories.providerItemMap.upsert(rec)
                discovered += rec
            }
        }
        return discovered
    }

    private suspend fun enrichSearchCandidatesWithTmdb(
        query: String,
        mediaTypeFilter: String?,
        providerHits: List<MediaResult>
    ): List<V4SearchItem> {
        return try {
            withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                val primary = runCatching { tmdbClient.searchMetadata(query, mediaTypeFilter, 1).first }
                    .getOrDefault(emptyList())
                val unmatchedTitles = providerHits
                    .filter { hit -> findMatchingTmdbCandidate(hit, primary) == null }
                    .map { it.title }
                    .distinctBy { normalizeTitle(it) }
                    .take(4)
                if (unmatchedTitles.isEmpty()) {
                    primary
                } else {
                    val extra = supervisorScope {
                        unmatchedTitles.map { title ->
                            async {
                                runCatching { tmdbClient.searchMetadata(title, mediaTypeFilter, 1).first }
                                    .getOrDefault(emptyList())
                            }
                        }.awaitAll().flatten()
                    }
                    (primary + extra).distinctBy { it.canonicalId }
                }
            } ?: emptyList()
        } catch (_: TimeoutCancellationException) {
            emptyList()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun fetchHomeSingleFlight(
        cacheKey: String,
        enabledIds: Set<String>
    ): CachedHomeEntry {
        val newDeferred = CompletableDeferred<CachedHomeEntry>()
        val existing = homeInFlight.putIfAbsent(cacheKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }
        return try {
            val fresh = buildHomeCacheEntry(enabledIds)
            putBoundedHomeCache(cacheKey, fresh)
            newDeferred.complete(fresh)
            fresh
        } catch (t: Throwable) {
            newDeferred.completeExceptionally(t)
            throw t
        } finally {
            homeInFlight.remove(cacheKey, newDeferred)
        }
    }

    private fun triggerBackgroundHomeRefresh(cacheKey: String, enabledIds: Set<String>) {
        val newDeferred = CompletableDeferred<CachedHomeEntry>()
        if (homeInFlight.putIfAbsent(cacheKey, newDeferred) != null) {
            return
        }
        refreshScope.launch {
            try {
                val fresh = buildHomeCacheEntry(enabledIds)
                putBoundedHomeCache(cacheKey, fresh)
                newDeferred.complete(fresh)
            } catch (t: Throwable) {
                newDeferred.completeExceptionally(t)
            } finally {
                homeInFlight.remove(cacheKey, newDeferred)
            }
        }
    }

    private fun normalizeCachePart(raw: String, fallback: String, maxLen: Int): String {
        val cleaned = raw.trim().replace(CACHE_KEY_SANITIZE_REGEX, "")
        return cleaned.ifBlank { fallback }.take(maxLen)
    }

    private fun putBoundedHomeCache(cacheKey: String, entry: CachedHomeEntry) {
        val now = clock()
        if (homeCache.size >= MAX_HOME_CACHE_ENTRIES) {
            val expired = homeCache.entries
                .filter { now - it.value.fetchedAtMs >= HOME_STALE_MAX_MS }
                .map { it.key }
            expired.forEach { homeCache.remove(it) }
            if (homeCache.size >= MAX_HOME_CACHE_ENTRIES) {
                val excess = homeCache.size - MAX_HOME_CACHE_ENTRIES + 1
                homeCache.entries
                    .sortedBy { it.value.fetchedAtMs }
                    .take(excess)
                    .forEach { homeCache.remove(it.key) }
            }
        }
        homeCache[cacheKey] = entry
    }

    private suspend fun buildHomeCacheEntry(enabledIds: Set<String>): CachedHomeEntry {
        val result = providerManager.getHomeCatalogSectionsWithStatus()
        val warnings = result.warnings.map { w ->
            V4ProviderWarning(
                providerId = w.providerId,
                status = w.status,
                message = w.message
            )
        }
        return CachedHomeEntry(
            fetchedAtMs = clock(),
            enabledIds = enabledIds,
            sections = result.sections,
            partialResults = result.partialResults,
            warnings = warnings
        )
    }

    private fun batchHistoryMap(profileId: String): Map<String, WatchHistoryRecord> {
        val recent = repositories.watchHistory.listRecentByProfile(profileId, limit = 500)
        val map = LinkedHashMap<String, WatchHistoryRecord>(recent.size)
        for (rec in recent) {
            map.putIfAbsent(rec.canonicalId, rec)
        }
        return map
    }

    private fun isProviderActive(providerId: String): Boolean {
        return providerManager.getProvider(providerId) != null ||
            providerManager.getPersonalLibraryProvider(providerId) != null
    }

    private fun findMatchingTmdbCandidate(
        providerItem: MediaResult,
        candidates: List<V4SearchItem>
    ): V4SearchItem? {
        val normTitle = normalizeTitle(providerItem.title)
        val pType = providerItem.mediaType.name
        return candidates.firstOrNull { cand ->
            val typeMatches = cand.mediaType == pType ||
                (cand.mediaType == "ANIME" && pType == "SERIES") ||
                (cand.mediaType == "SERIES" && pType == "ANIME")
            if (!typeMatches) return@firstOrNull false
            val titleMatches = normalizeTitle(cand.title) == normTitle ||
                (cand.originalTitle != null && normalizeTitle(cand.originalTitle) == normTitle)
            if (!titleMatches) return@firstOrNull false
            providerItem.year == null || cand.year == null ||
                kotlin.math.abs(providerItem.year - cand.year) <= 1
        }
    }

    private fun matchesMediaTypeFilter(mediaType: MediaType, filter: String?): Boolean {
        return when (filter?.trim()?.uppercase(Locale.ROOT)) {
            null, "", "ALL" -> true
            "MOVIE", "MOVIES" -> mediaType == MediaType.MOVIE
            "SERIES", "TV", "SHOWS" -> mediaType == MediaType.SERIES
            "ANIME" -> mediaType == MediaType.ANIME
            "LIVE" -> mediaType == MediaType.LIVE
            else -> true
        }
    }

    private fun parseMediaTypeSafe(raw: String?): MediaType {
        return when (raw?.trim()?.uppercase(Locale.ROOT)) {
            "SERIES", "TV" -> MediaType.SERIES
            "ANIME" -> MediaType.ANIME
            "LIVE" -> MediaType.LIVE
            else -> MediaType.MOVIE
        }
    }

    private fun parseGenresFromMetadataJson(metadataJson: String?): List<String> {
        if (metadataJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val obj = json.parseToJsonElement(metadataJson).jsonObject
            obj["genres"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    private data class PersistedEpisodeMapping(
        val providerId: String,
        val providerItemId: String
    )

    private data class EpisodePointer(
        val seasonNumber: Int,
        val episodeNumber: Int
    )

    private fun parsePersistedEpisodeMappings(metadataJson: String?): Map<String, PersistedEpisodeMapping> {
        if (metadataJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.parseToJsonElement(metadataJson).jsonObject["episodeMappings"]
                ?.jsonObject
                ?.mapNotNull { (key, value) ->
                    val mapping = value.jsonObject
                    val providerId = mapping["providerId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    val providerItemId = mapping["providerItemId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    if (providerId == null || providerItemId == null) {
                        null
                    } else {
                        key to PersistedEpisodeMapping(providerId, providerItemId)
                    }
                }
                ?.toMap()
                ?: emptyMap()
        }.getOrDefault(emptyMap())
    }

    private fun episodeMappingKey(seasonNumber: Int, episodeNumber: Int): String = "s${seasonNumber}e${episodeNumber}"

    private fun parseEpisodePointer(raw: String?): EpisodePointer? {
        if (raw.isNullOrBlank()) return null
        val match = EPISODE_POINTER_REGEX.matchEntire(raw.trim().lowercase(Locale.ROOT)) ?: return null
        val season = match.groupValues[1].toIntOrNull() ?: return null
        val episode = match.groupValues[2].toIntOrNull() ?: return null
        if (season <= 0 || episode <= 0) return null
        return EpisodePointer(season, episode)
    }

    private suspend fun computeNextUpEpisode(
        canonicalId: String,
        episodes: List<V4EpisodeItem>,
        historyRecords: List<WatchHistoryRecord>,
        region: String,
        profileId: String
    ): V4EpisodeItem? {
        if (episodes.isEmpty() || historyRecords.isEmpty()) return null

        val orderedEpisodes = episodes.sortedWith(compareBy<V4EpisodeItem>({ it.seasonNumber }, { it.episodeNumber }))
        val watchedPointers = historyRecords.mapNotNull { parseEpisodePointer(it.episodeId) }
        if (watchedPointers.isEmpty()) return orderedEpisodes.firstOrNull { !it.completed }

        val recentPointer = historyRecords.asSequence()
            .mapNotNull { parseEpisodePointer(it.episodeId) }
            .firstOrNull()
            ?: watchedPointers.maxWithOrNull(compareBy<EpisodePointer>({ it.seasonNumber }, { it.episodeNumber }))
            ?: return orderedEpisodes.firstOrNull { !it.completed }

        val nextAfterRecent = orderedEpisodes.firstOrNull {
            !it.completed &&
                (it.seasonNumber > recentPointer.seasonNumber ||
                    (it.seasonNumber == recentPointer.seasonNumber && it.episodeNumber > recentPointer.episodeNumber))
        }
        if (nextAfterRecent != null) return nextAfterRecent

        val deferredSeason = watchedPointers.maxWithOrNull(compareBy<EpisodePointer>({ it.seasonNumber }, { it.episodeNumber }))
        if (deferredSeason != null) {
            val seasonDetails = getTitleSeason(
                canonicalId = canonicalId,
                seasonNumber = deferredSeason.seasonNumber,
                region = region,
                profileId = profileId
            )
            val lazyNext = seasonDetails?.episodes
                ?.sortedWith(compareBy<V4EpisodeItem>({ it.seasonNumber }, { it.episodeNumber }))
                ?.firstOrNull {
                    !it.completed &&
                        (it.seasonNumber > recentPointer.seasonNumber ||
                            (it.seasonNumber == recentPointer.seasonNumber && it.episodeNumber > recentPointer.episodeNumber))
                }
            if (lazyNext != null) return lazyNext

            val followingSeason = getTitleSeason(
                canonicalId = canonicalId,
                seasonNumber = deferredSeason.seasonNumber + 1,
                region = region,
                profileId = profileId
            )
            val nextSeasonStart = followingSeason?.episodes
                ?.sortedWith(compareBy<V4EpisodeItem>({ it.seasonNumber }, { it.episodeNumber }))
                ?.firstOrNull { !it.completed }
            if (nextSeasonStart != null) return nextSeasonStart
        }

        return orderedEpisodes.firstOrNull { !it.completed }
    }

    private fun buildMergedMetadataJson(
        existingMetadataJson: String?,
        episodeMappings: Map<String, PersistedEpisodeMapping>
    ): String? {
        val existing: Map<String, JsonElement> = if (existingMetadataJson.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching { json.parseToJsonElement(existingMetadataJson).jsonObject }.getOrDefault(emptyMap())
        }
        if (existing.isEmpty() && episodeMappings.isEmpty()) return null
        val mergedObject = buildJsonObject {
            for ((key, value) in existing) {
                if (key != "episodeMappings") {
                    put(key, value)
                }
            }
            if (episodeMappings.isNotEmpty()) {
                put("episodeMappings", buildJsonObject {
                    for ((key, mapping) in episodeMappings) {
                        put(key, buildJsonObject {
                            put("providerId", mapping.providerId)
                            put("providerItemId", mapping.providerItemId)
                        })
                    }
                })
            }
        }
        return mergedObject.toString()
    }

    private fun persistEpisodeMappings(
        canonicalId: String,
        providerDetails: MediaDetails,
        localItem: MediaItemRecord?,
        fallbackTitle: String,
        fallbackMediaType: MediaType,
        fallbackYear: Int?
    ): MediaItemRecord {
        val liveMappings = providerDetails.episodes
            .mapNotNull { ep ->
                val season = ep.season
                val episode = ep.episode
                val providerItemId = ep.mediaId.takeIf { it.isNotBlank() }
                if (season == null || episode == null || providerItemId == null) {
                    null
                } else {
                    episodeMappingKey(season, episode) to PersistedEpisodeMapping(
                        providerId = providerDetails.providerId,
                        providerItemId = providerItemId
                    )
                }
            }
            .toMap()
        if (liveMappings.isEmpty()) return localItem ?: MediaItemRecord(
            canonicalId = canonicalId,
            mediaType = fallbackMediaType.name,
            tmdbId = null,
            imdbId = null,
            title = fallbackTitle,
            originalTitle = null,
            year = fallbackYear,
            overview = providerDetails.plot,
            posterPath = null,
            backdropPath = null,
            runtimeMs = providerDetails.durationMs,
            seasonCount = null,
            episodeCount = null,
            certification = null,
            metadataJson = null,
            metadataProvider = providerDetails.providerId,
            updatedAt = clock()
        )

        val baseItem = localItem ?: MediaItemRecord(
            canonicalId = canonicalId,
            mediaType = fallbackMediaType.name,
            tmdbId = null,
            imdbId = null,
            title = fallbackTitle,
            originalTitle = null,
            year = fallbackYear,
            overview = providerDetails.plot,
            posterPath = null,
            backdropPath = null,
            runtimeMs = providerDetails.durationMs,
            seasonCount = null,
            episodeCount = null,
            certification = null,
            metadataJson = null,
            metadataProvider = providerDetails.providerId,
            updatedAt = clock()
        )

        val mergedMappings = parsePersistedEpisodeMappings(baseItem.metadataJson) + liveMappings
        val mergedMetadataJson = buildMergedMetadataJson(baseItem.metadataJson, mergedMappings)
        if (mergedMetadataJson == baseItem.metadataJson) return baseItem

        val updated = MediaItemRecord(
            canonicalId = canonicalId,
            mediaType = baseItem.mediaType,
            tmdbId = baseItem.tmdbId,
            imdbId = baseItem.imdbId,
            title = baseItem.title,
            originalTitle = baseItem.originalTitle,
            year = baseItem.year,
            overview = baseItem.overview,
            posterPath = baseItem.posterPath,
            backdropPath = baseItem.backdropPath,
            runtimeMs = baseItem.runtimeMs,
            seasonCount = baseItem.seasonCount,
            episodeCount = baseItem.episodeCount,
            certification = baseItem.certification,
            metadataJson = mergedMetadataJson,
            metadataProvider = baseItem.metadataProvider,
            updatedAt = clock()
        )
        repositories.mediaItems.upsert(updated)
        return updated
    }

    private fun normalizeTitle(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun formatProviderName(providerId: String): String {
        return when (providerId.lowercase(Locale.ROOT)) {
            "opensources" -> "OpenSources"
            "jellyfin" -> "Jellyfin"
            "tmdb" -> "TMDB"
            else -> providerId.removePrefix("cs-").replace('-', ' ')
                .split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
                .ifBlank { providerId }
        }
    }

    private fun registerOrTokenArtwork(raw: String?, width: Int): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("/api/v2/artwork/")) return trimmed
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val token = artworkCache.registerArtwork(trimmed) ?: return null
            return "/api/v2/artwork/$token?w=$width"
        }
        return "/api/v2/artwork/$trimmed?w=$width"
    }

    private fun registerTmdbImageIfNeeded(pathOrUrl: String, tmdbBase: String, width: Int): String? {
        if (pathOrUrl.isBlank()) return null
        val url = if (pathOrUrl.startsWith("http://", ignoreCase = true) || pathOrUrl.startsWith("https://", ignoreCase = true)) {
            pathOrUrl
        } else {
            "$tmdbBase$pathOrUrl"
        }
        return registerOrTokenArtwork(url, width)
    }

    private fun MediaResult.toV4SearchItem(
        history: WatchHistoryRecord?,
        tmdbEnrich: V4SearchItem?,
        localItem: MediaItemRecord?
    ): V4SearchItem {
        val poster = registerOrTokenArtwork(posterUrl, 300)
            ?: tmdbEnrich?.posterArtworkUrl
            ?: localItem?.posterPath?.let { registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_POSTER, 300) }
        val backdrop = registerOrTokenArtwork(backdropUrl, 1280)
            ?: tmdbEnrich?.backdropArtworkUrl
            ?: localItem?.backdropPath?.let { registerTmdbImageIfNeeded(it, TmdbClient.IMAGE_BASE_BACKDROP, 1280) }
        val genres = parseGenresFromMetadataJson(localItem?.metadataJson)
            .ifEmpty { tmdbEnrich?.genres ?: emptyList() }

        return V4SearchItem(
            canonicalId = canonicalId,
            mediaType = mediaType.name,
            title = title,
            originalTitle = tmdbEnrich?.originalTitle ?: localItem?.originalTitle,
            year = year ?: tmdbEnrich?.year ?: localItem?.year,
            overview = tmdbEnrich?.overview ?: localItem?.overview,
            posterArtworkUrl = poster,
            backdropArtworkUrl = backdrop,
            tmdbId = tmdbEnrich?.tmdbId ?: localItem?.tmdbId,
            imdbId = tmdbEnrich?.imdbId ?: localItem?.imdbId,
            availabilitySummary = V4AvailabilitySummary(
                primaryState = AvailabilityState.PLAYABLE_IN_APP.name,
                offerCount = 1,
                playableInAppCount = 1,
                externalOfferCount = 0
            ),
            playbackSummary = "PLAYABLE_IN_APP",
            providerBadges = listOf(V4ProviderBadge(providerId, formatProviderName(providerId), "PLAYABLE")),
            resumePositionMs = history?.positionMs,
            durationMs = durationMs ?: localItem?.runtimeMs,
            genres = genres
        )
    }

    companion object {
        const val HOME_CACHE_TTL_MS = 60_000L
        const val HOME_STALE_MAX_MS = 10L * 60_000L
        const val MAX_HOME_CACHE_ENTRIES = 32
        const val TMDB_ENRICH_TIMEOUT_MS = 2_000L
        const val TMDB_DETAILS_TIMEOUT_MS = 2_500L
        const val BROWSE_TIMEOUT_MS = 3_000L
        private val CACHE_KEY_SANITIZE_REGEX = Regex("[^A-Za-z0-9._-]")
        private val EPISODE_POINTER_REGEX = Regex("s(\\d+)e(\\d+)")
        private val MATURE_CERTIFICATIONS = setOf("R", "NC-17", "TV-MA", "18", "A", "X", "MA15+", "R18+", "UA 16+")
        private val MATURE_GENRES = setOf("horror", "erotica", "adult")
        private val NOISE_TITLE_REGEX = Regex(
            """\b(drawing|speedpaint|sketch|manga\s*panel|fan\s*art|fanart|amv|gmv|reaction|review|explained|breakdown|tier\s*list|top\s*10|compilation|tutorial|how\s*to\s*draw|gameplay|walkthrough|let'?s\s*play|opening\s*\d*|ending\s*\d*|ost|soundtrack|unboxing|cosplay|edit|shorts?|tiktok|meme)\b""",
            RegexOption.IGNORE_CASE
        )
    }

    private fun isNoisySearchResult(title: String): Boolean {
        return NOISE_TITLE_REGEX.containsMatchIn(title)
    }

    private fun isRelevantSearchMatch(query: String, title: String): Boolean {
        val qNorm = normalizeTitle(query)
        val tNorm = normalizeTitle(title)
        if (qNorm.isBlank() || tNorm.isBlank()) return false
        val qCompact = qNorm.replace(" ", "")
        val tCompact = tNorm.replace(" ", "")
        if (tNorm.contains(qNorm) || tCompact.contains(qCompact)) return true
        val qTokens = qNorm.split(' ').filter { it.length >= 2 }
        if (qTokens.isNotEmpty()) {
            val matchedTokens = qTokens.count { qt ->
                tNorm.contains(qt) || tCompact.contains(qt)
            }
            if (matchedTokens.toDouble() / qTokens.size.toDouble() >= 0.6) return true
        }
        // Lightweight edit-distance check for short single-word typos (e.g., "onepice" vs "onepiece")
        if (qCompact.length in 4..20) {
            val maxDist = if (qCompact.length <= 6) 1 else 2
            val titlePrefixes = tNorm.split(' ').filter { it.length >= 3 }
            if (titlePrefixes.any { tok -> levenshteinBounded(qCompact, tok, maxDist) <= maxDist }) {
                return true
            }
            val joined = tCompact.take(qCompact.length + maxDist)
            if (levenshteinBounded(qCompact, joined, maxDist) <= maxDist) return true
        }
        return false
    }

    private fun levenshteinBounded(a: String, b: String, maxDist: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > maxDist) return maxDist + 1
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    prev[j] + 1,
                    curr[j - 1] + 1,
                    prev[j - 1] + cost
                )
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDist) return maxDist + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    private fun isKidsSafeItem(item: V4SearchItem, localItem: MediaItemRecord?): Boolean {
        val cert = localItem?.certification?.trim()?.uppercase(Locale.ROOT)
        if (!cert.isNullOrBlank() && cert in MATURE_CERTIFICATIONS) {
            return false
        }
        val genresLower = item.genres.map { it.trim().lowercase(Locale.ROOT) }.toSet()
        if (genresLower.any { it in MATURE_GENRES }) {
            return false
        }
        return true
    }
}
