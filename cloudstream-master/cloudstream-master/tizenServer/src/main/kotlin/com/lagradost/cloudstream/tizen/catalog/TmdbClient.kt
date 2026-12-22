package com.lagradost.cloudstream.tizen.catalog

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.AvailabilityOfferRecord
import com.lagradost.cloudstream.tizen.db.MediaItemRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.MetadataEnrichmentProvider
import com.lagradost.cloudstream.tizen.providers.ProviderCapability
import com.lagradost.cloudstream.tizen.providers.ProviderKind
import com.lagradost.cloudstream.tizen.providers.SsrfAwareOkHttpFetcher
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class TmdbParsedDetails(
    val item: MediaItemRecord,
    val genres: List<String>,
    val voteAverage: Double?,
    val cast: List<V4CastMember>,
    val trailers: List<V4TrailerItem>,
    val episodes: List<V4EpisodeItem>,
    val similar: List<V4SearchItem>,
    val offers: List<AvailabilityOfferRecord>,
    val seasonNumbers: List<Int> = emptyList(),
    val collectionId: Int? = null,
    val collectionName: String? = null
)

class TmdbClient(
    private val config: ServerConfig,
    private val repositories: Repositories,
    private val artworkCache: ArtworkCache,
    private val okHttpClient: OkHttpClient = SsrfAwareOkHttpFetcher.defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator(),
    private val customFetcher: ((String, TmdbConfigPayload) -> String)? = null,
    private val clock: () -> Long = System::currentTimeMillis
) : MetadataEnrichmentProvider {
    override val id: String = PROVIDER_ID
    override val name: String = "TMDB"
    override val version: String = "4.1"
    override val kind: ProviderKind = ProviderKind.OFFICIAL_API
    override val capabilitySet: Set<ProviderCapability> = setOf(ProviderCapability.METADATA_ENRICHMENT)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val homeCacheMutex = Mutex()
    private val homeCache = ConcurrentHashMap<String, Pair<Long, Map<String, List<V4SearchItem>>>>()
    private val detailsCache = ConcurrentHashMap<String, Pair<Long, TmdbParsedDetails>>()
    private val seasonCache = ConcurrentHashMap<String, Pair<Long, List<V4EpisodeItem>>>()

    override suspend fun healthCheck(): String {
        return if (isConfigured()) {
            "TMDB credentials configured"
        } else {
            throw IllegalStateException("TMDB credentials not configured")
        }
    }

    override suspend fun searchMetadata(
        query: String,
        mediaTypeFilter: String?,
        page: Int
    ): Pair<List<V4SearchItem>, Boolean> = search(query, mediaTypeFilter, page)

    override suspend fun enrichDetails(
        title: String,
        year: Int?,
        mediaType: MediaType
    ): TmdbParsedDetails? {
        if (!isConfigured() || title.isBlank()) return null
        val candidates = search(title, mediaType.name, 1).first
        if (candidates.isEmpty()) return null
        val normTarget = normalizeTitle(title)
        val best = candidates
            .filter { cand ->
                year == null || cand.year == null || kotlin.math.abs(year - cand.year) <= 1
            }
            .sortedByDescending { cand ->
                var score = 0
                val normCand = normalizeTitle(cand.title)
                val normOrig = cand.originalTitle?.let(::normalizeTitle)
                if (normCand == normTarget || normOrig == normTarget) score += 100
                if (year != null && cand.year == year) score += 50
                if (cand.mediaType == mediaType.name) score += 20
                score
            }
            .firstOrNull()
            ?: return null
        return getDetails(best.canonicalId, config.defaultRegion)
    }

    private fun normalizeTitle(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun isConfigured(): Boolean {
        val creds = resolveCredentials()
        return !creds.readToken.isNullOrBlank() || !creds.apiKey.isNullOrBlank()
    }

    fun resolveCredentials(): TmdbConfigPayload {
        val record = repositories.providers.getProvider(PROVIDER_ID)
        if (record != null && record.enabled) {
            val parsed = runCatching { json.decodeFromString<TmdbConfigPayload>(record.configJson) }.getOrNull()
            if (parsed != null && (!parsed.readToken.isNullOrBlank() || !parsed.apiKey.isNullOrBlank())) {
                return parsed
            }
        }
        return TmdbConfigPayload(
            readToken = config.tmdbReadToken,
            apiKey = config.tmdbApiKey
        )
    }

    suspend fun search(query: String, mediaTypeFilter: String? = null, page: Int = 1): Pair<List<V4SearchItem>, Boolean> {
        val creds = resolveCredentials()
        if (creds.readToken.isNullOrBlank() && creds.apiKey.isNullOrBlank()) {
            return emptyList<V4SearchItem>() to false
        }
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8)
        val endpoint = when (mediaTypeFilter?.uppercase()) {
            "MOVIE" -> "/search/movie?query=$encoded&page=$page&include_adult=false"
            "SERIES", "TV" -> "/search/tv?query=$encoded&page=$page&include_adult=false"
            "ANIME" -> "/search/tv?query=$encoded&page=$page&include_adult=false"
            else -> "/search/multi?query=$encoded&page=$page&include_adult=false"
        }
        val root = fetchJson(endpoint, creds) ?: return emptyList<V4SearchItem>() to false
        val totalPages = root["total_pages"]?.jsonPrimitive?.intOrNull ?: 1
        val results = root["results"]?.jsonArray.orEmpty()
        val forcedType = when (mediaTypeFilter?.uppercase()) {
            "MOVIE" -> "MOVIE"
            "SERIES", "TV" -> "SERIES"
            "ANIME" -> "ANIME"
            else -> null
        }
        val items = results.mapNotNull { el ->
            parseSearchResult(el.jsonObject, forcedType)
        }
        return items to (page < totalPages)
    }

    suspend fun getHomeCatalogs(region: String): Map<String, List<V4SearchItem>> {
        val creds = resolveCredentials()
        if (creds.readToken.isNullOrBlank() && creds.apiKey.isNullOrBlank()) {
            return emptyMap()
        }
        val normRegion = normalizeRegion(region)
        val now = clock()
        homeCache[normRegion]?.let { (ts, cached) ->
            if (now - ts < HOME_CACHE_TTL_MS) return cached
        }
        return homeCacheMutex.withLock {
            homeCache[normRegion]?.let { (ts, cached) ->
                if (clock() - ts < HOME_CACHE_TTL_MS) return@withLock cached
            }
            val trending = fetchList("/trending/all/day?region=$normRegion", creds, null)
            val popularMovies = fetchList("/movie/popular?region=$normRegion", creds, "MOVIE")
            val popularSeries = fetchList("/tv/popular?region=$normRegion", creds, "SERIES")
            val topRatedMovies = fetchList("/movie/top_rated?region=$normRegion", creds, "MOVIE")
            val anime = fetchList("/discover/tv?with_genres=16&sort_by=popularity.desc", creds, "ANIME")

            val result = linkedMapOf(
                "trending" to trending,
                "popular_movies" to popularMovies,
                "popular_series" to popularSeries,
                "top_rated_movies" to topRatedMovies,
                "anime" to anime
            )
            putBoundedCache(homeCache, normRegion, clock(), result, HOME_CACHE_TTL_MS, MAX_HOME_CACHE_ENTRIES)
            result
        }
    }

    suspend fun getDetails(canonicalId: String, region: String): TmdbParsedDetails? {
        val creds = resolveCredentials()
        if (creds.readToken.isNullOrBlank() && creds.apiKey.isNullOrBlank()) return null

        val parts = canonicalId.split(':')
        if (parts.size != 3 || parts[0] != "tmdb") return null
        val kind = parts[1] // movie or tv
        val tmdbId = parts[2].toIntOrNull() ?: return null

        val normRegion = normalizeRegion(region)
        val cacheKey = "$canonicalId:$normRegion"
        val now = clock()
        detailsCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < DETAILS_CACHE_TTL_MS) return cached
        }

        val includeOffers = config.featureFlags.enableCommercialOffers
        val append = if (kind == "movie") {
            if (includeOffers) "videos,credits,external_ids,recommendations,release_dates,watch/providers"
            else "videos,credits,external_ids,recommendations,release_dates"
        } else {
            if (includeOffers) "videos,credits,external_ids,recommendations,content_ratings,watch/providers"
            else "videos,credits,external_ids,recommendations,content_ratings"
        }
        val root = fetchJson("/$kind/$tmdbId?append_to_response=$append", creds) ?: return null
        val parsed = parseDetails(canonicalId, kind, tmdbId, normRegion, root, creds)
        repositories.mediaItems.upsert(parsed.item)
        if (includeOffers) {
            repositories.availabilityOffers.replaceOffersForTitle(canonicalId, normRegion, parsed.offers)
        }
        putBoundedCache(detailsCache, cacheKey, clock(), parsed, DETAILS_CACHE_TTL_MS, MAX_DETAILS_CACHE_ENTRIES)
        return parsed
    }

    suspend fun getSeasonEpisodes(canonicalId: String, seasonNumber: Int, region: String): List<V4EpisodeItem>? {
        if (seasonNumber <= 0) return null
        val creds = resolveCredentials()
        if (creds.readToken.isNullOrBlank() && creds.apiKey.isNullOrBlank()) return null

        val parts = canonicalId.split(':')
        if (parts.size != 3 || parts[0] != "tmdb" || parts[1] != "tv") return null
        val tmdbId = parts[2].toIntOrNull() ?: return null

        val normRegion = normalizeRegion(region)
        val cacheKey = "$canonicalId:$seasonNumber:$normRegion"
        val now = clock()
        seasonCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < DETAILS_CACHE_TTL_MS) return cached
        }

        val episodes = fetchSeasonEpisodes(tmdbId, seasonNumber, creds) ?: return null
        putBoundedCache(seasonCache, cacheKey, clock(), episodes, DETAILS_CACHE_TTL_MS, MAX_DETAILS_CACHE_ENTRIES)
        return episodes
    }

    private suspend fun fetchList(endpoint: String, creds: TmdbConfigPayload, forcedType: String?): List<V4SearchItem> {
        val root = fetchJson(endpoint, creds) ?: return emptyList()
        return root["results"]?.jsonArray.orEmpty().mapNotNull {
            parseSearchResult(it.jsonObject, forcedType)
        }
    }

    private fun parseSearchResult(obj: JsonObject, forcedType: String?): V4SearchItem? {
        val rawMediaType = obj["media_type"]?.jsonPrimitive?.contentOrNull
        if (rawMediaType == "person") return null

        val tmdbId = obj["id"]?.jsonPrimitive?.intOrNull ?: return null
        val isTv = forcedType == "SERIES" || forcedType == "ANIME" ||
            rawMediaType == "tv" || obj.containsKey("first_air_date") || obj.containsKey("name")
        val mediaType = when {
            forcedType == "ANIME" -> "ANIME"
            isTv -> "SERIES"
            else -> "MOVIE"
        }
        val title = (obj["title"] ?: obj["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val originalTitle = (obj["original_title"] ?: obj["original_name"])?.jsonPrimitive?.contentOrNull
        val dateStr = (obj["release_date"] ?: obj["first_air_date"])?.jsonPrimitive?.contentOrNull
        val year = dateStr?.take(4)?.toIntOrNull()
        val overview = obj["overview"]?.jsonPrimitive?.contentOrNull
        val posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull
        val backdropPath = obj["backdrop_path"]?.jsonPrimitive?.contentOrNull

        val canonicalId = if (isTv) "tmdb:tv:$tmdbId" else "tmdb:movie:$tmdbId"
        val posterUrl = posterPath?.let { registerImage("$IMAGE_BASE_POSTER$it") }
        val backdropUrl = backdropPath?.let { registerImage("$IMAGE_BASE_BACKDROP$it") }

        repositories.mediaItems.upsert(
            MediaItemRecord(
                canonicalId = canonicalId,
                mediaType = mediaType,
                tmdbId = tmdbId,
                imdbId = null,
                title = title,
                originalTitle = originalTitle,
                year = year,
                overview = overview,
                posterPath = posterPath,
                backdropPath = backdropPath,
                runtimeMs = null,
                seasonCount = null,
                episodeCount = null,
                certification = null,
                metadataJson = null,
                metadataProvider = PROVIDER_ID,
                updatedAt = clock()
            )
        )

        return V4SearchItem(
            canonicalId = canonicalId,
            mediaType = mediaType,
            title = title,
            originalTitle = originalTitle,
            year = year,
            overview = overview,
            posterArtworkUrl = posterUrl,
            backdropArtworkUrl = backdropUrl,
            tmdbId = tmdbId,
            availabilitySummary = V4AvailabilitySummary(
                primaryState = AvailabilityState.NO_CONFIRMED_OFFER.name,
                offerCount = 0,
                playableInAppCount = 0,
                externalOfferCount = 0
            ),
            playbackSummary = "CHECK_OPTIONS",
            providerBadges = listOf(V4ProviderBadge("tmdb", "TMDB", "METADATA"))
        )
    }

    private suspend fun parseDetails(
        canonicalId: String,
        kind: String,
        tmdbId: Int,
        region: String,
        root: JsonObject,
        creds: TmdbConfigPayload
    ): TmdbParsedDetails {
        val isTv = kind == "tv"
        val title = (root["title"] ?: root["name"])?.jsonPrimitive?.contentOrNull ?: "Untitled"
        val originalTitle = (root["original_title"] ?: root["original_name"])?.jsonPrimitive?.contentOrNull
        val dateStr = (root["release_date"] ?: root["first_air_date"])?.jsonPrimitive?.contentOrNull
        val year = dateStr?.take(4)?.toIntOrNull()
        val overview = root["overview"]?.jsonPrimitive?.contentOrNull
        val posterPath = root["poster_path"]?.jsonPrimitive?.contentOrNull
        val backdropPath = root["backdrop_path"]?.jsonPrimitive?.contentOrNull
        val imdbId = root["external_ids"]?.jsonObject?.get("imdb_id")?.jsonPrimitive?.contentOrNull
            ?: root["imdb_id"]?.jsonPrimitive?.contentOrNull
        val runtimeMin = root["runtime"]?.jsonPrimitive?.intOrNull
            ?: root["episode_run_time"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull
        val runtimeMs = runtimeMin?.let { it.toLong() * 60_000L }
        val seasonCount = root["number_of_seasons"]?.jsonPrimitive?.intOrNull
        val episodeCount = root["number_of_episodes"]?.jsonPrimitive?.intOrNull
        val allSeasonNumbers = if (isTv) {
            val fromSeasons = root["seasons"]?.jsonArray.orEmpty()
                .mapNotNull { it.jsonObject["season_number"]?.jsonPrimitive?.intOrNull }
                .filter { it > 0 }
                .distinct()
                .sorted()
            if (fromSeasons.isNotEmpty()) {
                fromSeasons
            } else if (seasonCount != null && seasonCount > 0) {
                (1..seasonCount).toList()
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }
        val collectionObj = root["belongs_to_collection"] as? JsonObject
        val collectionId = collectionObj?.get("id")?.jsonPrimitive?.intOrNull
        val collectionName = collectionObj?.get("name")?.jsonPrimitive?.contentOrNull
        val voteAverage = root["vote_average"]?.jsonPrimitive?.doubleOrNull
        val genres = root["genres"]?.jsonArray.orEmpty().mapNotNull {
            it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
        }
        val mediaType = if (isTv) {
            if (genres.any { it.equals("Animation", ignoreCase = true) }) "ANIME" else "SERIES"
        } else {
            "MOVIE"
        }

        val cast = root["credits"]?.jsonObject?.get("cast")?.jsonArray.orEmpty().take(12).mapNotNull { el ->
            val obj = el.jsonObject
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val charName = obj["character"]?.jsonPrimitive?.contentOrNull
            val profilePath = obj["profile_path"]?.jsonPrimitive?.contentOrNull
            V4CastMember(
                name = name,
                character = charName,
                profileArtworkUrl = profilePath?.let { registerImage("$IMAGE_BASE_POSTER$it") }
            )
        }

        val trailers = root["videos"]?.jsonObject?.get("results")?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Trailer"
            val site = obj["site"]?.jsonPrimitive?.contentOrNull ?: "YouTube"
            val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val rawType = obj["type"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "CLIP"
            val assetType = when (rawType) {
                "TRAILER" -> AssetType.TRAILER
                "TEASER" -> AssetType.TEASER
                "CLIP" -> AssetType.CLIP
                else -> AssetType.EXTRA
            }
            val extUrl = if (site.equals("YouTube", ignoreCase = true)) {
                "https://www.youtube.com/watch?v=$key"
            } else {
                "https://www.themoviedb.org/$kind/$tmdbId"
            }
            V4TrailerItem(
                id = id,
                name = name,
                assetType = assetType.name,
                site = site,
                key = key,
                externalUrl = extUrl
            )
        }

        val episodes = if (isTv) {
            val seasons = root["seasons"]?.jsonArray.orEmpty()
                .mapNotNull { it.jsonObject["season_number"]?.jsonPrimitive?.intOrNull }
                .filter { it > 0 }
                .take(3) // First 3 seasons eagerly for fast TV details; more can be added cleanly
            seasons.flatMap { seasonNum ->
                fetchSeasonEpisodes(tmdbId, seasonNum, creds).orEmpty()
            }
        } else {
            emptyList()
        }

        val similar = root["recommendations"]?.jsonObject?.get("results")?.jsonArray.orEmpty()
            .take(10)
            .mapNotNull { parseSearchResult(it.jsonObject, if (isTv) "SERIES" else "MOVIE") }

        val offers = if (config.featureFlags.enableCommercialOffers) {
            parseWatchProviders(canonicalId, region, root)
        } else {
            emptyList()
        }

        val metadataJson = buildJsonObject {
            put("genres", JsonArray(genres.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            if (voteAverage != null) put("voteAverage", voteAverage)
        }.toString()

        val item = MediaItemRecord(
            canonicalId = canonicalId,
            mediaType = mediaType,
            tmdbId = tmdbId,
            imdbId = imdbId,
            title = title,
            originalTitle = originalTitle,
            year = year,
            overview = overview,
            posterPath = posterPath,
            backdropPath = backdropPath,
            runtimeMs = runtimeMs,
            seasonCount = seasonCount,
            episodeCount = episodeCount,
            certification = null,
            metadataJson = metadataJson,
            metadataProvider = PROVIDER_ID,
            updatedAt = clock()
        )

        return TmdbParsedDetails(
            item = item,
            genres = genres,
            voteAverage = voteAverage,
            cast = cast,
            trailers = trailers,
            episodes = episodes,
            similar = similar,
            offers = offers,
            seasonNumbers = allSeasonNumbers,
            collectionId = collectionId,
            collectionName = collectionName
        )
    }

    suspend fun searchPeople(query: String): List<V4PersonResult> {
        if (!isConfigured()) return emptyList()
        val creds = resolveCredentials()
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(q, StandardCharsets.UTF_8.name())
        val root = fetchJson("/search/person?query=$encoded&include_adult=false", creds) ?: return emptyList()
        return root["results"]?.jsonArray.orEmpty().take(18).mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val dept = obj["known_for_department"]?.jsonPrimitive?.contentOrNull
            val profilePath = obj["profile_path"]?.jsonPrimitive?.contentOrNull
            val knownFor = obj["known_for"]?.jsonArray.orEmpty().mapNotNull {
                (it.jsonObject["title"] ?: it.jsonObject["name"])?.jsonPrimitive?.contentOrNull
            }.take(3)
            V4PersonResult(
                personId = id,
                name = name,
                knownForDepartment = dept,
                profileArtworkUrl = profilePath?.let { registerImage("$IMAGE_BASE_POSTER$it") },
                knownForTitles = knownFor
            )
        }
    }

    suspend fun getPersonDetails(personId: Int): V4PersonDetails? {
        if (!isConfigured()) return null
        val creds = resolveCredentials()
        val root = fetchJson("/person/$personId?append_to_response=combined_credits", creds) ?: return null
        val name = root["name"]?.jsonPrimitive?.contentOrNull ?: return null
        val dept = root["known_for_department"]?.jsonPrimitive?.contentOrNull
        val bio = root["biography"]?.jsonPrimitive?.contentOrNull
        val birthday = root["birthday"]?.jsonPrimitive?.contentOrNull
        val placeOfBirth = root["place_of_birth"]?.jsonPrimitive?.contentOrNull
        val profilePath = root["profile_path"]?.jsonPrimitive?.contentOrNull
        val castCredits = root["combined_credits"]?.jsonObject?.get("cast")?.jsonArray.orEmpty()
        val credits = castCredits
            .mapNotNull { el -> parseSearchResult(el.jsonObject, forcedType = null) }
            .distinctBy { it.canonicalId }
            .take(24)
        return V4PersonDetails(
            personId = personId,
            name = name,
            knownForDepartment = dept,
            biography = bio,
            birthday = birthday,
            placeOfBirth = placeOfBirth,
            profileArtworkUrl = profilePath?.let { registerImage("$IMAGE_BASE_POSTER$it") },
            credits = credits
        )
    }

    suspend fun getCollectionDetails(collectionId: Int): V4CollectionDetails? {
        if (!isConfigured()) return null
        val creds = resolveCredentials()
        val root = fetchJson("/collection/$collectionId", creds) ?: return null
        val name = root["name"]?.jsonPrimitive?.contentOrNull ?: return null
        val overview = root["overview"]?.jsonPrimitive?.contentOrNull
        val posterPath = root["poster_path"]?.jsonPrimitive?.contentOrNull
        val backdropPath = root["backdrop_path"]?.jsonPrimitive?.contentOrNull
        val parts = root["parts"]?.jsonArray.orEmpty()
            .mapNotNull { el -> parseSearchResult(el.jsonObject, forcedType = "movie") }
            .sortedBy { it.year ?: Int.MAX_VALUE }
        return V4CollectionDetails(
            collectionId = collectionId,
            name = name,
            overview = overview,
            posterArtworkUrl = posterPath?.let { registerImage("$IMAGE_BASE_POSTER$it") },
            backdropArtworkUrl = backdropPath?.let { registerImage("$IMAGE_BASE_BACKDROP$it") },
            parts = parts
        )
    }

    private fun parseWatchProviders(
        canonicalId: String,
        region: String,
        root: JsonObject
    ): List<AvailabilityOfferRecord> {
        val now = clock()
        val expires = now + OFFERS_TTL_MS
        val regionObj = root["watch/providers"]?.jsonObject
            ?.get("results")?.jsonObject
            ?.get(region)?.jsonObject
            ?: return emptyList()

        val watchLink = regionObj["link"]?.jsonPrimitive?.contentOrNull
        val out = mutableListOf<AvailabilityOfferRecord>()

        fun collect(arrayKey: String, offerType: String) {
            regionObj[arrayKey]?.jsonArray.orEmpty().forEach { el ->
                val obj = el.jsonObject
                val providerId = obj["provider_id"]?.jsonPrimitive?.intOrNull ?: return@forEach
                val providerName = obj["provider_name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val logoPath = obj["logo_path"]?.jsonPrimitive?.contentOrNull
                out += AvailabilityOfferRecord(
                    id = "$canonicalId:$region:$offerType:$providerId",
                    canonicalId = canonicalId,
                    providerId = "tmdb-watch-$providerId",
                    regionCode = region,
                    offerType = offerType,
                    serviceName = providerName,
                    serviceLogoUrl = logoPath?.let { "$IMAGE_BASE_LOGO$it" },
                    deeplinkUrl = watchLink,
                    webUrl = watchLink,
                    priceAmount = null,
                    currency = null,
                    qualityLabel = null,
                    checkedAt = now,
                    expiresAt = expires,
                    sourceAttribution = "TMDB / JustWatch",
                    rawStatus = "CONFIRMED"
                )
            }
        }

        collect("flatrate", "SUBSCRIPTION")
        collect("free", "FREE")
        collect("ads", "FREE_WITH_ADS")
        collect("rent", "RENT")
        collect("buy", "BUY")

        return out
    }

    private fun registerImage(url: String): String {
        val token = artworkCache.registerArtwork(url) ?: return ""
        return "/api/v2/artwork/$token?w=300"
    }

    private suspend fun fetchSeasonEpisodes(
        tmdbId: Int,
        seasonNumber: Int,
        creds: TmdbConfigPayload
    ): List<V4EpisodeItem>? {
        val seasonRoot = fetchJson("/tv/$tmdbId/season/$seasonNumber", creds) ?: return null
        return parseSeasonEpisodes(seasonNumber, seasonRoot)
    }

    private fun parseSeasonEpisodes(
        seasonNumber: Int,
        seasonRoot: JsonObject
    ): List<V4EpisodeItem> {
        return seasonRoot["episodes"]?.jsonArray.orEmpty().mapNotNull { epEl ->
            val ep = epEl.jsonObject
            val epNum = ep["episode_number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val epName = ep["name"]?.jsonPrimitive?.contentOrNull ?: "Episode $epNum"
            val epOverview = ep["overview"]?.jsonPrimitive?.contentOrNull
            val stillPath = ep["still_path"]?.jsonPrimitive?.contentOrNull
            val epRuntime = ep["runtime"]?.jsonPrimitive?.intOrNull
            V4EpisodeItem(
                id = "s${seasonNumber}e$epNum",
                seasonNumber = seasonNumber,
                episodeNumber = epNum,
                name = epName,
                overview = epOverview,
                stillArtworkUrl = stillPath?.let { registerImage("$IMAGE_BASE_BACKDROP$it") },
                durationMs = epRuntime?.let { it.toLong() * 60_000L }
            )
        }
    }

    private fun normalizeRegion(raw: String): String {
        val cleaned = raw.trim().uppercase(Locale.ROOT).replace(REGION_SANITIZE_REGEX, "")
        return cleaned.ifBlank { config.defaultRegion }.take(8)
    }

    private fun <V> putBoundedCache(
        cache: ConcurrentHashMap<String, Pair<Long, V>>,
        key: String,
        nowMs: Long,
        value: V,
        ttlMs: Long,
        maxEntries: Int
    ) {
        if (cache.size >= maxEntries) {
            val expired = cache.entries
                .filter { nowMs - it.value.first >= ttlMs }
                .map { it.key }
            expired.forEach { cache.remove(it) }
            if (cache.size >= maxEntries) {
                val excess = cache.size - maxEntries + 1
                cache.entries
                    .sortedBy { it.value.first }
                    .take(excess)
                    .forEach { cache.remove(it.key) }
            }
        }
        cache[key] = nowMs to value
    }

    private suspend fun fetchJson(endpoint: String, creds: TmdbConfigPayload): JsonObject? {
        val url = if (!creds.readToken.isNullOrBlank()) {
            "$API_BASE$endpoint"
        } else {
            val sep = if ('?' in endpoint) '&' else '?'
            "$API_BASE$endpoint${sep}api_key=${creds.apiKey}"
        }
        val body = if (customFetcher != null) {
            customFetcher.invoke(url, creds)
        } else {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "UniversalEntertainmentHub/4.0")
                .get()
            if (!creds.readToken.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer ${creds.readToken}")
            }
            ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, reqBuilder.build()).use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 404) return null
                    throw IOException("TMDB HTTP ${resp.code}")
                }
                resp.readTextCancellable()
            }
        }
        return json.parseToJsonElement(body).jsonObject
    }

    companion object {
        const val PROVIDER_ID = "tmdb"
        const val API_BASE = "https://api.themoviedb.org/3"
        const val IMAGE_BASE_POSTER = "https://image.tmdb.org/t/p/w500"
        const val IMAGE_BASE_BACKDROP = "https://image.tmdb.org/t/p/w1280"
        const val IMAGE_BASE_LOGO = "https://image.tmdb.org/t/p/w185"
        const val HOME_CACHE_TTL_MS = 20L * 60L * 1000L
        const val DETAILS_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        const val OFFERS_TTL_MS = 6L * 60L * 60L * 1000L
        const val MAX_DETAILS_CACHE_ENTRIES = 256
        const val MAX_HOME_CACHE_ENTRIES = 32
        private val REGION_SANITIZE_REGEX = Regex("[^A-Z0-9_-]")
    }
}
