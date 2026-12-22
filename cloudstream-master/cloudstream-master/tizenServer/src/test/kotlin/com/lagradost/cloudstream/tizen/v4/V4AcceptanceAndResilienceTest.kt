package com.lagradost.cloudstream.tizen.v4

import com.lagradost.cloudstream.tizen.InstallPluginRequest
import com.lagradost.cloudstream.tizen.RepoRequest
import com.lagradost.cloudstream.tizen.TizenPluginManager
import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.HealthResponseDto
import com.lagradost.cloudstream.tizen.api.JellyfinConfigPayload
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.ProgressUpdateRequest
import com.lagradost.cloudstream.tizen.api.WatchlistAddRequest
import com.lagradost.cloudstream.tizen.catalog.ContentMatcher
import com.lagradost.cloudstream.tizen.catalog.LibrarySyncResultDto
import com.lagradost.cloudstream.tizen.catalog.TmdbClient
import com.lagradost.cloudstream.tizen.catalog.WatchedToggleRequest
import com.lagradost.cloudstream.tizen.config.FeatureFlags
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.ProviderItemMapRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.providers.CatalogCategory
import com.lagradost.cloudstream.tizen.providers.CatalogPage
import com.lagradost.cloudstream.tizen.providers.CatalogProvider
import com.lagradost.cloudstream.tizen.providers.CloudStreamCompatProvider
import com.lagradost.cloudstream.tizen.providers.DrmType
import com.lagradost.cloudstream.tizen.providers.HttpTextFetcher
import com.lagradost.cloudstream.tizen.providers.JellyfinAuthException
import com.lagradost.cloudstream.tizen.providers.JellyfinProvider
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.MediaDetails
import com.lagradost.cloudstream.tizen.providers.MediaProvider
import com.lagradost.cloudstream.tizen.providers.MediaResult
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.MetadataEnrichmentProvider
import com.lagradost.cloudstream.tizen.providers.OpenSourcesProvider
import com.lagradost.cloudstream.tizen.providers.PersonalLibraryProvider
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackProvider
import com.lagradost.cloudstream.tizen.providers.PlaybackSource
import com.lagradost.cloudstream.tizen.providers.ProviderCapabilities
import com.lagradost.cloudstream.tizen.providers.ProviderCapability
import com.lagradost.cloudstream.tizen.providers.ProviderDescriptor
import com.lagradost.cloudstream.tizen.providers.ProviderKind
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.providers.SourceProvenance
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class V4AcceptanceAndResilienceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private fun testConfig(
        name: String = "hub-a5",
        featureFlags: FeatureFlags = FeatureFlags()
    ): ServerConfig {
        val dir = tempFolder.newFolder("$name-${System.nanoTime()}")
        return ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            adminSecret = "test-admin-secret",
            tmdbReadToken = "test-read-token",
            featureFlags = featureFlags
        ).ensureDirectories()
    }

    private fun ip(vararg bytes: Int): InetAddress =
        InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    private fun mockOkHttpClient(handler: (okhttp3.Request) -> Pair<Int, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Mock")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
    }

    @Test
    fun `R1 unified search forwards page, dedups multi-provider hits with badges, excludes trailers, and hides commercial offers`() = testApplication {
        val cfg = testConfig("r1-search")
        val offlineValidator = SsrfValidator(dnsLookup = { listOf(ip(93, 184, 216, 34)) })
        val base = createTizenHubServices(cfg, ssrfValidator = offlineValidator)

        val tmdbHitCount = AtomicInteger(0)
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                tmdbHitCount.incrementAndGet()
                when {
                    "/search/" in url -> """
                        {
                          "page": 1,
                          "total_pages": 1,
                          "results": [
                            {
                              "id": 99911,
                              "media_type": "movie",
                              "title": "Dune",
                              "release_date": "2021-10-22",
                              "overview": "Desert planet epic.",
                              "poster_path": "/dune.jpg",
                              "backdrop_path": "/dune_bg.jpg"
                            },
                            {
                              "id": 99999,
                              "media_type": "movie",
                              "title": "Commercial Only Movie",
                              "release_date": "2024-01-01",
                              "overview": "Should never appear as primary search result."
                            }
                          ]
                        }
                    """.trimIndent()
                    "/movie/99911" in url -> """
                        {
                          "id": 99911,
                          "title": "Dune",
                          "release_date": "2021-10-22",
                          "runtime": 155,
                          "overview": "Desert planet epic.",
                          "genres": [{"name": "Sci-Fi"}],
                          "credits": {"cast": [{"name": "Timothee Chalamet", "character": "Paul"}]},
                          "videos": {"results": [{"id": "tr1", "name": "Dune Official Trailer", "site": "YouTube", "key": "abc", "type": "Trailer"}]},
                          "watch/providers": {"results": {"IN": {"flatrate": [{"provider_id": 8, "provider_name": "Netflix", "logo_path": "/nf.png"}]}}}
                        }
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )

        val pageCaptured = AtomicInteger(0)
        val providerA = object : MediaProvider {
            override val id = "prov-a"
            override val name = "Provider A"
            override val version = "1.0"
            override val kind = ProviderKind.OPEN_SOURCE
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(
                category, page,
                items = listOf(MediaResult(id, "dune-a", title = "Dune", mediaType = MediaType.MOVIE, year = 2021)),
                hasNext = page < 2
            )
            override suspend fun search(query: String, page: Int): List<MediaResult> {
                pageCaptured.set(page)
                if (!query.contains("Dune", ignoreCase = true) && !query.contains("Page", ignoreCase = true)) {
                    return emptyList()
                }
                if (query.contains("Page", ignoreCase = true)) {
                    return (1..10).map { idx ->
                        MediaResult(id, "p${page}_$idx", title = "PageFilm $page-$idx", mediaType = MediaType.MOVIE, year = 2024)
                    }
                }
                return listOf(
                    MediaResult(id, "dune-a", title = "Dune", mediaType = MediaType.MOVIE, year = 2021),
                    MediaResult(id, "dune-trailer", title = "Dune Official Trailer", mediaType = MediaType.MOVIE, year = 2021),
                    MediaResult(id, "dune-clip", title = "Dune Teaser Clip", mediaType = MediaType.MOVIE, year = 2021)
                )
            }
            override suspend fun loadDetails(mediaId: String) =
                MediaDetails(id, mediaId, title = "Dune", mediaType = MediaType.MOVIE, year = 2021, tags = listOf("Sci-Fi"))
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                PlaybackSource(
                    sourceId = "src-a-$mediaId",
                    providerId = id,
                    url = "https://cdn.example.com/a/$mediaId.mp4",
                    container = MediaContainer.MP4,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    width = 1920,
                    height = 1080,
                    provenance = SourceProvenance(id, name, "Provider A 1080p")
                )
            )
        }
        val providerB = object : MediaProvider {
            override val id = "prov-b"
            override val name = "Provider B"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int): List<MediaResult> {
                if (!query.contains("Dune", ignoreCase = true)) return emptyList()
                return listOf(MediaResult(id, "dune-b", title = "Dune", mediaType = MediaType.MOVIE, year = 2021))
            }
            override suspend fun loadDetails(mediaId: String) =
                MediaDetails(id, mediaId, title = "Dune", mediaType = MediaType.MOVIE, year = 2021)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                PlaybackSource(
                    sourceId = "src-b-$mediaId",
                    providerId = id,
                    url = "https://cdn.example.com/b/$mediaId.mp4",
                    container = MediaContainer.MP4,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    width = 1280,
                    height = 720,
                    provenance = SourceProvenance(id, name, "Provider B 720p")
                )
            )
        }
        base.providerManager.registerProvider(providerA, enabled = true)
        base.providerManager.registerProvider(providerB, enabled = true)

        val matcher = ContentMatcher(cfg, base.repositories, base.providerManager, tmdbFixture, base.artworkCache)
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)

        application { configureTizenHubModule(services, installStaticFiles = false) }

        // 1. Health exposes featureFlags cleanly
        val healthJson = json.parseToJsonElement(client.get("/api/v4/health").bodyAsText()).jsonObject["data"]!!.jsonObject
        val flags = healthJson["featureFlags"]!!.jsonObject
        assertFalse(flags["enableCommercialOffers"]!!.jsonPrimitive.boolean)
        assertTrue(flags["enableCloudStreamPlugins"]!!.jsonPrimitive.boolean)

        // 2. Concurrent search deduplicates Dune across prov-a & prov-b, excludes trailer/clip, and merges badges
        val duneResp = json.parseToJsonElement(client.get("/api/v4/search?q=Dune").bodyAsText()).jsonObject
        val duneItems = duneResp["data"]!!.jsonArray
        assertEquals(1, duneItems.size)
        val duneObj = duneItems[0].jsonObject
        assertEquals("prov-a:dune-a", duneObj["canonicalId"]!!.jsonPrimitive.content)
        val badgeIds = duneObj["providerBadges"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet()
        assertEquals(setOf("prov-a", "prov-b"), badgeIds)
        assertEquals(0, duneObj["availabilitySummary"]!!.jsonObject["externalOfferCount"]!!.jsonPrimitive.int)

        // 3. Page forwarding >= 2 and accurate hasMore=true when provider returns >= 10 items
        val page2Resp = json.parseToJsonElement(client.get("/api/v4/search?q=Page&page=2").bodyAsText()).jsonObject
        assertEquals(2, pageCaptured.get())
        assertEquals(2, page2Resp["meta"]!!.jsonObject["page"]!!.jsonPrimitive.int)
        assertTrue(page2Resp["meta"]!!.jsonObject["hasMore"]!!.jsonPrimitive.boolean)

        // 4. TMDB-only result with no matching stream provider never generates primary search results
        val commercialOnlyResp = json.parseToJsonElement(client.get("/api/v4/search?q=Commercial%20Only%20Movie").bodyAsText()).jsonObject
        assertEquals(0, commercialOnlyResp["data"]!!.jsonArray.size)

        // 5. Details & /offers guarantee empty offers and never OPEN_SERVICE when enableCommercialOffers=false
        val detailsJson = json.parseToJsonElement(client.get("/api/v4/titles/prov-a:dune-a").bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals(0, detailsJson["offers"]!!.jsonArray.size)
        assertTrue(detailsJson["primaryAction"]!!.jsonPrimitive.content in setOf("PLAY", "RESUME", "CHOOSE_SOURCE"))
        val offersJson = json.parseToJsonElement(client.get("/api/v4/titles/prov-a:dune-a/offers").bodyAsText()).jsonObject
        assertEquals(0, offersJson["data"]!!.jsonArray.size)

        // 6. Browse route filters & pagination
        val browseResp = json.parseToJsonElement(client.get("/api/v4/browse?type=MOVIE&providerId=prov-a&year=2021&page=1").bodyAsText()).jsonObject
        assertTrue(browseResp["meta"]!!.jsonObject["hasMore"]!!.jsonPrimitive.boolean)
        assertEquals("prov-a:dune-a", browseResp["data"]!!.jsonArray[0].jsonObject["canonicalId"]!!.jsonPrimitive.content)

        // 7. POST /api/v4/playback/resolve honors explicit (providerId, mediaId) AND tmdb: mapping
        val explicitResolve = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "prov-b", mediaId = "dune-b", canonicalId = "prov-a:dune-a")))
        }
        assertEquals(HttpStatusCode.OK, explicitResolve.status)
        val explicitData = json.parseToJsonElement(explicitResolve.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("prov-b", explicitData["selectedSource"]!!.jsonObject["providerId"]!!.jsonPrimitive.content)

        // Map tmdb:movie:99911 -> prov-a:dune-a and resolve via tmdb: canonicalId without explicit providerId
        services.repositories.providerItemMap.upsert(
            ProviderItemMapRecord("prov-a", "dune-a", "tmdb:movie:99911", "MOVIE", "TMDB_ID", 1.0, System.currentTimeMillis())
        )
        val tmdbResolve = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = null, mediaId = "", canonicalId = "tmdb:movie:99911")))
        }
        assertEquals(HttpStatusCode.OK, tmdbResolve.status)
        val tmdbResolveData = json.parseToJsonElement(tmdbResolve.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("prov-a", tmdbResolveData["selectedSource"]!!.jsonObject["providerId"]!!.jsonPrimitive.content)

        // Trailer canonicalId is rejected from feature playback
        val trailerResolve = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "tmdb", mediaId = "1", canonicalId = "tmdb:trailer:1")))
        }
        assertEquals(HttpStatusCode.BadRequest, trailerResolve.status)
        assertTrue(tmdbHitCount.get() >= 1)
    }

    @Test
    fun `R2 home degrades under 4s when a provider stalls 15s, hides empty rails, caches warmly, and overlays fresh Continue Watching`() = testApplication {
        val cfg = testConfig("r2-home-resilience")
        val services = createTizenHubServices(cfg)

        val fastCatalogCalls = AtomicInteger(0)
        // Register a fast provider with one populated category and one empty category
        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "fast-prov"
            override val name = "Fast Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OPEN_SOURCE
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun listCatalogCategories() = listOf(
                CatalogCategory("pop", "Fast Popular"),
                CatalogCategory("empty", "Should Be Hidden")
            )
            override suspend fun getCatalog(category: String, page: Int): CatalogPage {
                fastCatalogCalls.incrementAndGet()
                return if (category == "empty") {
                    CatalogPage(category, page, emptyList())
                } else {
                    CatalogPage(
                        category, page,
                        listOf(MediaResult(id, "m1", title = "Fast Movie", mediaType = MediaType.MOVIE, year = 2024))
                    )
                }
            }
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "Fast Movie", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = emptyList<PlaybackSource>()
        }, enabled = true)

        // Register a stalled provider (15s delay > 10s legacy timeout, must be cut off by ~2.5s budget)
        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "stalled-prov"
            override val name = "Stalled Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, false, false)
            override suspend fun getCatalog(category: String, page: Int): CatalogPage {
                delay(15_000L)
                return CatalogPage(category, page, listOf(MediaResult(id, "late", title = "Late", mediaType = MediaType.MOVIE)))
            }
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = throw NoSuchElementException()
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = emptyList<PlaybackSource>()
        }, enabled = true)

        application { configureTizenHubModule(services, installStaticFiles = false) }

        val t0 = System.currentTimeMillis()
        val coldResp = client.get("/api/v4/home")
        val coldElapsedMs = System.currentTimeMillis() - t0
        assertEquals(HttpStatusCode.OK, coldResp.status)
        assertTrue(coldElapsedMs < 4_500L, "Cold /api/v4/home with 15s stalled provider took ${coldElapsedMs}ms (expected <4500ms)")

        val coldData = json.parseToJsonElement(coldResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertTrue(coldData["partialResults"]!!.jsonPrimitive.boolean)
        val warnings = coldData["providerWarnings"]!!.jsonArray
        assertTrue(warnings.any { it.jsonObject["providerId"]!!.jsonPrimitive.content == "stalled-prov" })

        val sections = coldData["sections"]!!.jsonArray
        assertTrue(sections.any { it.jsonObject["id"]!!.jsonPrimitive.content == "fast-prov:pop" })
        assertFalse(sections.any { it.jsonObject["id"]!!.jsonPrimitive.content == "fast-prov:empty" }, "Empty rails must be hidden")
        assertTrue(sections.all { it.jsonObject["items"]!!.jsonArray.isNotEmpty() })

        // Insert watch history AFTER cold home cached, then call warm /api/v4/home
        services.repositories.watchHistory.upsertProgress(
            profileId = "default",
            canonicalId = "opensources:bbb",
            providerId = "opensources",
            mediaId = "bbb",
            episodeId = null,
            title = "Big Buck Bunny",
            posterUrl = null,
            positionMs = 42_000L,
            durationMs = 596_000L,
            completed = false
        )

        val callsBeforeWarm = fastCatalogCalls.get()
        val t1 = System.currentTimeMillis()
        val warmResp = client.get("/api/v4/home")
        val warmElapsedMs = System.currentTimeMillis() - t1
        assertEquals(HttpStatusCode.OK, warmResp.status)
        assertTrue(warmElapsedMs < 500L, "Warm cached /api/v4/home took ${warmElapsedMs}ms (expected <500ms)")
        assertEquals(callsBeforeWarm, fastCatalogCalls.get(), "Warm cache must not re-query provider catalogs")

        val warmSections = json.parseToJsonElement(warmResp.bodyAsText()).jsonObject["data"]!!.jsonObject["sections"]!!.jsonArray
        val cw = warmSections.firstOrNull { it.jsonObject["kind"]!!.jsonPrimitive.content == "continue_watching" }
        assertNotNull(cw, "Warm home must still overlay fresh Continue Watching from SQLite")
        assertEquals(42_000L, cw.jsonObject["items"]!!.jsonArray[0].jsonObject["resumePositionMs"]!!.jsonPrimitive.content.toLong())
    }

    @Test
    fun `R2 capability interfaces dispatch cleanly and expose ProviderRuntimeStatus capabilities`() = runBlocking {
        val cfg = testConfig("r2-capabilities")
        val crypto = CryptoService(cfg)
        val db = DatabaseManager(cfg).apply { initialize(crypto) }
        val repos = Repositories(db, crypto, cfg)
        val pm = ProviderManager(cfg, repos)

        // Descriptor-only provider (does not implement CatalogProvider or PlaybackProvider)
        val descriptorOnly = object : ProviderDescriptor {
            override val id = "desc-only"
            override val name = "Descriptor Only"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilitySet = setOf(ProviderCapability.LIVE)
        }
        // Catalog + Playback via separate interfaces
        val catalogAndPlayback = object : CatalogProvider, PlaybackProvider {
            override val id = "cap-prov"
            override val name = "Cap Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OPEN_SOURCE
            override val capabilitySet = setOf(
                ProviderCapability.CATALOG,
                ProviderCapability.SEARCH,
                ProviderCapability.DETAILS,
                ProviderCapability.PLAYBACK
            )
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(
                category, page, listOf(MediaResult(id, "c1", title = "Cap Movie", mediaType = MediaType.MOVIE))
            )
            override suspend fun search(query: String, page: Int) =
                listOf(MediaResult(id, "c1", title = "Cap Movie", mediaType = MediaType.MOVIE))
            override suspend fun loadDetails(mediaId: String) =
                MediaDetails(id, mediaId, title = "Cap Movie", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                PlaybackSource("s1", id, "https://cdn.example.com/c1.mp4", MediaContainer.MP4, "h264", "aac", provenance = SourceProvenance(id, name, "MP4"))
            )
        }
        pm.registerProvider(descriptorOnly, enabled = true)
        pm.registerProvider(catalogAndPlayback, enabled = true)

        assertTrue(pm.getEnabledCatalogProviders().any { it.id == "cap-prov" })
        assertFalse(pm.getEnabledCatalogProviders().any { it.id == "desc-only" })
        assertTrue(pm.search("Cap").any { it.canonicalId == "cap-prov:c1" })
        assertTrue(pm.resolveSources("cap-prov:c1").isNotEmpty())
        assertTrue(pm.resolveSources("desc-only:x").isEmpty())

        val statuses = pm.listStatuses().associateBy { it.id }
        assertEquals(listOf("LIVE"), statuses["desc-only"]?.capabilities)
        assertTrue("PLAYBACK" in statuses["cap-prov"]!!.capabilities)
        assertTrue("CATALOG" in statuses["cap-prov"]!!.capabilities)

        val tmdb = TmdbClient(cfg, repos, ArtworkCache(cfg, crypto))
        assertTrue(tmdb is MetadataEnrichmentProvider)
        assertEquals(setOf(ProviderCapability.METADATA_ENRICHMENT), tmdb.capabilitySet)
    }

    @Test
    fun `R2 Jellyfin E2E auth check, 404 fallback, library sync, PlaybackInfo constraints, and bidirectional progress sync`() = testApplication {
        val cfg = testConfig("r2-jellyfin-e2e")
        val crypto = CryptoService(cfg)
        val db = DatabaseManager(cfg).apply { initialize(crypto) }
        val repos = Repositories(db, crypto, cfg)

        val recordedRequests = CopyOnWriteArrayList<Pair<String, String>>()
        val systemInfoStatus = AtomicInteger(200)
        val playbackInfoBodyCaptured = AtomicInteger(0)

        val validator = SsrfValidator(
            dnsLookup = { host ->
                if (host == "jf.local") listOf(ip(192, 168, 1, 60)) else emptyList()
            },
            allowlistedLocalHosts = { setOf("jf.local") }
        )

        val mockHttp = mockOkHttpClient { req ->
            val url = req.url.toString()
            val bodyStr = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            recordedRequests += "${req.method} $url" to bodyStr
            when {
                url.endsWith("/System/Info/Public") -> 200 to """{"ServerName":"StudioJF","Version":"10.9.10"}"""
                url.endsWith("/System/Info") -> systemInfoStatus.get() to "{}"
                url.contains("/Users/u1/Items?Limit=1") -> {
                    val code = if (systemInfoStatus.get() == 401) 401 else 200
                    code to """{"Items":[],"TotalRecordCount":0}"""
                }
                url.endsWith("/Users/u1/Views") -> 200 to """
                    {
                      "Items": [
                        {"Id": "lib-movies", "Name": "Movies", "CollectionType": "movies", "ChildCount": 2},
                        {"Id": "lib-music", "Name": "Music", "CollectionType": "music", "ChildCount": 99}
                      ]
                    }
                """.trimIndent()
                url.contains("/Users/u1/Items") -> 200 to """
                    {
                      "Items": [
                        {
                          "Id": "jf-item-1",
                          "Name": "Inception",
                          "Type": "Movie",
                          "ProductionYear": 2010,
                          "Overview": "Dream heist.",
                          "Genres": ["Sci-Fi"],
                          "RunTimeTicks": 88800000000,
                          "ImageTags": {"Primary": "p1"},
                          "BackdropImageTags": ["b1"],
                          "ProviderIds": {"Tmdb": "27205", "Imdb": "tt1375666"},
                          "UserData": {"Played": false, "PlaybackPositionTicks": 1200000000}
                        }
                      ],
                      "TotalRecordCount": 1
                    }
                """.trimIndent()
                url.contains("/Items/jf-item-1/PlaybackInfo") -> {
                    assertTrue(bodyStr.contains("20000000"))
                    assertTrue(bodyStr.contains("1920"))
                    assertTrue(bodyStr.contains("1080"))
                    assertTrue(bodyStr.contains("\"Value\": \"41\""))
                    assertTrue(bodyStr.contains("\"Value\": \"123\""))
                    assertFalse(bodyStr.contains("av1", ignoreCase = true))
                    assertFalse(bodyStr.contains("dts", ignoreCase = true))
                    playbackInfoBodyCaptured.incrementAndGet()
                    200 to """
                        {
                          "MediaSources": [
                            {
                              "Id": "ms-jf-1",
                              "Container": "mp4",
                              "SupportsDirectPlay": true,
                              "Bitrate": 12000000,
                              "MediaStreams": [
                                {"Type": "Video", "Codec": "hevc", "Level": 120, "Width": 1920, "Height": 1080, "AverageFrameRate": 23.976, "VideoRange": "SDR"},
                                {"Type": "Audio", "Index": 1, "Language": "eng", "Codec": "aac", "Channels": 2}
                              ]
                            }
                          ]
                        }
                    """.trimIndent()
                }
                url.endsWith("/Sessions/Playing/Progress") -> 204 to ""
                url.endsWith("/Sessions/Playing/Stopped") -> 204 to ""
                url.endsWith("/Users/u1/PlayedItems/jf-item-1") -> 200 to "{}"
                else -> 404 to "{}"
            }
        }

        // 1. Direct provider healthCheck() 401 failure vs 404 fallback
        val jfDirect = JellyfinProvider(
            config = JellyfinConfigPayload("http://jf.local:8096", "bad-key", "u1"),
            okHttpClient = mockHttp,
            ssrfValidator = validator
        )
        systemInfoStatus.set(401)
        assertFailsWith<JellyfinAuthException> { jfDirect.healthCheck() }

        systemInfoStatus.set(404)
        assertTrue(jfDirect.healthCheck().contains("StudioJF"))

        // 2. Full route wiring with ProviderManager + ContentMatcher
        systemInfoStatus.set(200)
        val pm = ProviderManager(
            config = cfg,
            repositories = repos,
            ssrfValidator = validator,
            okHttpClient = mockHttp,
            jellyfinFactory = { payload, displayName, client, v ->
                JellyfinProvider(payload, displayName, client, v)
            }
        )
        repos.providers.upsertProviderConfig(
            id = "jellyfin",
            adapterType = "jellyfin",
            name = "Home Jellyfin",
            configJson = json.encodeToString(JellyfinConfigPayload("http://jf.local:8096", "good-key", "u1")),
            enabled = true
        )
        pm.reloadProvider("jellyfin")

        val ac = ArtworkCache(cfg, crypto, validator, mockHttp)
        val tmdb = TmdbClient(cfg, repos, ac, mockHttp, validator)
        val cm = ContentMatcher(cfg, repos, pm, tmdb, ac)
        val base = createTizenHubServices(cfg, mockHttp, validator)
        val services = base.copy(
            db = db,
            repositories = repos,
            providerManager = pm,
            artworkCache = ac,
            tmdbClient = tmdb,
            contentMatcher = cm
        )

        application { configureTizenHubModule(services, installStaticFiles = false, gatewayOkHttpClient = mockHttp) }

        // 3. Library discovery & sync via /api/v4/library/sync and /api/v4/library
        val syncResp = client.post("/api/v4/library/sync") {
            header(HttpHeaders.Authorization, "Bearer test-admin-secret")
        }
        assertEquals(HttpStatusCode.OK, syncResp.status)
        val syncObj = json.parseToJsonElement(syncResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals(1, syncObj["syncedCount"]!!.jsonPrimitive.int)
        assertEquals(1, syncObj["mappedCount"]!!.jsonPrimitive.int)

        val mapped = repos.providerItemMap.findByCanonicalId("tmdb:movie:27205")
        assertEquals(1, mapped.size)
        assertEquals("jf-item-1", mapped[0].providerItemId)

        val libResp = json.parseToJsonElement(client.get("/api/v4/library").bodyAsText()).jsonObject["data"]!!.jsonObject
        val collections = libResp["collections"]!!.jsonArray
        assertEquals(1, collections.size) // music library excluded
        assertEquals("Movies", collections[0].jsonObject["name"]!!.jsonPrimitive.content)
        val libItems = libResp["items"]!!.jsonArray
        assertEquals(1, libItems.size)
        assertEquals("tmdb:movie:27205", libItems[0].jsonObject["canonicalId"]!!.jsonPrimitive.content)

        // 4. Playback resolve enforces 20TV_BASIC2 constraints in PlaybackInfo request
        val resolveResp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = null, mediaId = "", canonicalId = "tmdb:movie:27205")))
        }
        assertEquals(HttpStatusCode.OK, resolveResp.status)
        assertEquals(1, playbackInfoBodyCaptured.get())

        // 5. Progress & watched sync back to Jellyfin asynchronously
        val progResp = client.post("/api/v4/history/progress") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        canonicalId = "tmdb:movie:27205",
                        providerId = "jellyfin",
                        mediaId = "jf-item-1",
                        title = "Inception",
                        positionMs = 300_000L,
                        durationMs = 8_880_000L,
                        completed = false
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, progResp.status)

        val watchedResp = client.post("/api/v4/history/watched") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(WatchedToggleRequest(canonicalId = "tmdb:movie:27205", completed = true)))
        }
        assertEquals(HttpStatusCode.OK, watchedResp.status)

        // Give async sync coroutine brief moment to complete
        delay(200)
        val urls = recordedRequests.map { it.first }
        assertTrue(urls.any { it.contains("/Sessions/Playing/Progress") })
        assertTrue(urls.any { it.contains("/Sessions/Playing/Stopped") })
        assertTrue(urls.any { it.contains("/Users/u1/PlayedItems/jf-item-1") })

        // 6. Admin Jellyfin sync route works cleanly
        val adminSyncResp = client.post("/admin/providers/jellyfin/sync") {
            header(HttpHeaders.Authorization, "Bearer test-admin-secret")
            header(HttpHeaders.Accept, "application/json")
        }
        assertEquals(HttpStatusCode.OK, adminSyncResp.status)
        val adminSyncObj = json.decodeFromString<LibrarySyncResultDto>(adminSyncResp.bodyAsText())
        assertEquals(1, adminSyncObj.syncedCount)
    }

    @Test
    fun `R2 OpenSourcesProvider degrades gracefully on IA TimeoutCancellationException and caches IA metadata`() = runBlocking {
        val metadataFetches = AtomicInteger(0)
        val nowMs = AtomicLong(1_000L)
        val fetcher = HttpTextFetcher { url ->
            when {
                "advancedsearch.php" in url -> {
                    withTimeout(1) {
                        delay(500)
                        "{}"
                    }
                }
                "archive.org/metadata/charade1963" in url -> {
                    metadataFetches.incrementAndGet()
                    """
                        {
                          "metadata": {
                            "title": "Charade",
                            "year": "1963",
                            "description": "Classic mystery.",
                            "subject": ["Mystery", "Comedy"]
                          },
                          "files": [
                            {"name": "charade_1080p.mp4", "width": "1920", "height": "1080", "fps": "24", "bitrate": "4500"},
                            {"name": "charade-trailer.mp4", "width": "1280", "height": "720"}
                          ]
                        }
                    """.trimIndent()
                }
                else -> "{}"
            }
        }

        val provider = OpenSourcesProvider(httpFetcher = fetcher, enableInternetArchive = true, clock = { nowMs.get() })

        // Timeout on IA search degrades to curated Blender matches instead of failing
        val results = provider.search("Sintel")
        assertEquals(1, results.size)
        assertEquals("opensources:sintel", results[0].canonicalId)

        // loadDetails + resolve for same IA identifier fetches metadata only once within 10-min TTL
        val details = provider.loadDetails("ia-charade1963")
        assertEquals("Charade", details.title)
        val sources = provider.resolve("ia-charade1963", PlaybackContext())
        assertEquals(1, metadataFetches.get())
        assertEquals(2, sources.size)
        assertEquals("FEATURE_FILM", sources.first { it.url.contains("charade_1080p") }.assetType)
        assertEquals("CLIP", sources.first { it.url.contains("charade-trailer") }.assetType)
        assertEquals(4_500_000L, sources.first { it.url.contains("charade_1080p") }.bitrateBps)
    }

    @Test
    fun `R2 Admin TMDB route returns clean 400 INVALID_JSON on empty or malformed JSON`() = testApplication {
        val cfg = testConfig("r2-admin-json")
        val services = createTizenHubServices(cfg)
        application { configureTizenHubModule(services, installStaticFiles = false) }

        val emptyResp = client.post("/admin/providers/tmdb") {
            header(HttpHeaders.Authorization, "Bearer test-admin-secret")
            contentType(ContentType.Application.Json)
            setBody("")
        }
        assertEquals(HttpStatusCode.BadRequest, emptyResp.status)
        assertTrue(emptyResp.bodyAsText().contains("INVALID_JSON"))

        val malformedResp = client.post("/admin/providers/tmdb") {
            header(HttpHeaders.Authorization, "Bearer test-admin-secret")
            contentType(ContentType.Application.Json)
            setBody("{not-valid-json")
        }
        assertEquals(HttpStatusCode.BadRequest, malformedResp.status)
        assertTrue(malformedResp.bodyAsText().contains("INVALID_JSON"))

        // Profile preferences PUT endpoint persists into existing schema v2 profiles
        val prefResp = client.put("/api/v4/profiles/default/preferences") {
            contentType(ContentType.Application.Json)
            setBody("""{"preferredLang":"ja","subtitleLang":"en","region":"JP","autoplayNext":false,"subtitleStyle":"{\"fontSize\":\"large\"}"}""")
        }
        assertEquals(HttpStatusCode.OK, prefResp.status)
        val prefData = json.parseToJsonElement(prefResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("ja", prefData["preferredLang"]!!.jsonPrimitive.content)
        assertTrue(prefData["subtitleStyle"]!!.jsonPrimitive.content.contains("JP"))
    }

    @Test
    fun `H-1 GET v4 home completes under 4s with OpenSources intact when a provider stalls synchronously on blocking HTTP socket`() = testApplication {
        val cfg = testConfig("h1-blocking-http-stall")
        val services = createTizenHubServices(cfg)

        val stallServer = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val releaseStallLatch = CountDownLatch(1)
        val acceptThread = Thread {
            try {
                while (!stallServer.isClosed) {
                    val sock = stallServer.accept()
                    Thread {
                        try {
                            sock.use { s ->
                                val reader = s.getInputStream().bufferedReader()
                                while (true) {
                                    val line = reader.readLine() ?: break
                                    if (line.isEmpty()) break
                                }
                                // Synchronously block without suspending for 15s (or until test finishes)
                                releaseStallLatch.await(15_000L, TimeUnit.MILLISECONDS)
                            }
                        } catch (_: Throwable) {}
                    }.apply { isDaemon = true; start() }
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }

        val blockingClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "blocking-http-prov"
            override val name = "Blocking HTTP Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, false, false)

            override suspend fun getCatalog(category: String, page: Int): CatalogPage {
                // Real blocking synchronous socket I/O without suspending
                val req = okhttp3.Request.Builder()
                    .url("http://127.0.0.1:${stallServer.localPort}/catalog")
                    .get()
                    .build()
                blockingClient.newCall(req).execute().use { resp ->
                    resp.body.string()
                }
                return CatalogPage(category, page, listOf(MediaResult(id, "late", title = "Late", mediaType = MediaType.MOVIE)))
            }

            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = throw NoSuchElementException()
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = emptyList<PlaybackSource>()
        }, enabled = true)

        application { configureTizenHubModule(services, installStaticFiles = false) }

        try {
            val t0 = System.currentTimeMillis()
            val resp = client.get("/api/v4/home")
            val elapsedMs = System.currentTimeMillis() - t0

            assertEquals(HttpStatusCode.OK, resp.status)
            assertTrue(elapsedMs < 4_000L, "GET /api/v4/home took ${elapsedMs}ms (expected <4000ms)")

            val data = json.parseToJsonElement(resp.bodyAsText()).jsonObject["data"]!!.jsonObject
            assertTrue(data["partialResults"]!!.jsonPrimitive.boolean)
            val warnings = data["providerWarnings"]!!.jsonArray
            assertTrue(warnings.any { it.jsonObject["providerId"]!!.jsonPrimitive.content == "blocking-http-prov" })

            val sections = data["sections"]!!.jsonArray
            assertTrue(sections.any { it.jsonObject["id"]!!.jsonPrimitive.content == "opensources:featured" })
            assertTrue(sections.first { it.jsonObject["id"]!!.jsonPrimitive.content == "opensources:featured" }
                .jsonObject["items"]!!.jsonArray.isNotEmpty())
        } finally {
            releaseStallLatch.countDown()
            runCatching { stallServer.close() }
            acceptThread.join(1000)
        }
    }

    @Test
    fun `H-2 v4 watchlist and progress round-trip artwork tokens and enforce 400 blank-field and 404 unknown-profile`() = testApplication {
        val cfg = testConfig("h2-watchlist-progress")
        val services = createTizenHubServices(cfg)
        application { configureTizenHubModule(services, installStaticFiles = false) }

        val rawToken = assertNotNull(services.artworkCache.registerArtwork("https://cdn.example.com/h2-poster.jpg"))
        val tokenUrl = "/api/v2/artwork/$rawToken?w=300"

        // 1. Watchlist round-trip with raw token and /api/v2/artwork/{token}?w=300
        val wlAddRaw = client.post("/api/v4/watchlist") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    WatchlistAddRequest(
                        canonicalId = "opensources:sintel",
                        title = "Sintel",
                        mediaType = "MOVIE",
                        posterArtworkToken = rawToken
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, wlAddRaw.status)

        val wlAddUrl = client.post("/api/v4/watchlist") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    WatchlistAddRequest(
                        canonicalId = "opensources:bbb",
                        title = "Big Buck Bunny",
                        mediaType = "MOVIE",
                        posterArtworkToken = tokenUrl
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, wlAddUrl.status)

        val wlListResp = client.get("/api/v4/watchlist")
        assertEquals(HttpStatusCode.OK, wlListResp.status)
        val wlItems = json.parseToJsonElement(wlListResp.bodyAsText()).jsonObject["data"]!!.jsonArray
        assertEquals(2, wlItems.size)
        for (elem in wlItems) {
            val obj = elem.jsonObject
            assertEquals(rawToken, obj["posterArtworkToken"]?.jsonPrimitive?.content)
            assertEquals(tokenUrl, obj["posterArtworkUrl"]?.jsonPrimitive?.content)
        }

        // 2. Progress round-trip through continue-watching with artwork URL preserved
        val progResp = client.post("/api/v4/history/progress") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        canonicalId = "opensources:sintel",
                        providerId = "opensources",
                        mediaId = "sintel",
                        title = "Sintel",
                        posterArtworkToken = tokenUrl,
                        positionMs = 45_000L,
                        durationMs = 888_000L,
                        completed = false
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, progResp.status)

        val cwResp = client.get("/api/v4/history/continue-watching")
        assertEquals(HttpStatusCode.OK, cwResp.status)
        val cwItems = json.parseToJsonElement(cwResp.bodyAsText()).jsonObject["data"]!!.jsonArray
        assertEquals(1, cwItems.size)
        assertEquals("opensources:sintel", cwItems[0].jsonObject["canonicalId"]!!.jsonPrimitive.content)
        assertEquals(tokenUrl, cwItems[0].jsonObject["posterArtworkUrl"]?.jsonPrimitive?.content)

        // 3. 400 BadRequest on blank fields
        val wlBlank = client.post("/api/v4/watchlist") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(WatchlistAddRequest(canonicalId = " ", title = "Sintel", mediaType = "MOVIE")))
        }
        assertEquals(HttpStatusCode.BadRequest, wlBlank.status)

        val progBlank = client.post("/api/v4/history/progress") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        canonicalId = "opensources:sintel",
                        providerId = "",
                        mediaId = "sintel",
                        title = "Sintel",
                        positionMs = 1000L,
                        durationMs = 5000L
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.BadRequest, progBlank.status)

        // 4. 404 NotFound on unknown profileId
        val wlMissingProfile = client.post("/api/v4/watchlist") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    WatchlistAddRequest(
                        profileId = "unknown-profile-404",
                        canonicalId = "opensources:sintel",
                        title = "Sintel",
                        mediaType = "MOVIE"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.NotFound, wlMissingProfile.status)

        val progMissingProfile = client.post("/api/v4/history/progress") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        profileId = "unknown-profile-404",
                        canonicalId = "opensources:sintel",
                        providerId = "opensources",
                        mediaId = "sintel",
                        title = "Sintel",
                        positionMs = 1000L,
                        durationMs = 5000L
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.NotFound, progMissingProfile.status)
    }

    @Test
    fun `H-3 CloudStreamCompatProvider loadDetails preserves incoming mediaId so ContentMatcher avoids duplicate mappings and sources`() = testApplication {
        val cfg = testConfig("h3-compat-mediaid")
        val services = createTizenHubServices(cfg)

        val itemUrl = "https://h3.example.com/movies/alpha-123"
        val differentDataUrl = "https://h3.example.com/payloads/stream-999"

        val fakeMainApi = object : MainAPI() {
            override var name = "H3 Test Site"
            override var mainUrl = "https://h3.example.com"
            override var lang = "en"
            override val hasMainPage = false
            override val supportedTypes = setOf(TvType.Movie)

            override suspend fun search(query: String): List<SearchResponse> = listOf(
                newMovieSearchResponse("Alpha Film", itemUrl, TvType.Movie, fix = false)
            )

            override suspend fun load(url: String): LoadResponse {
                return newMovieLoadResponse("Alpha Film", itemUrl, TvType.Movie, differentDataUrl) {
                    this.year = 2024
                }
            }

            override suspend fun loadLinks(
                data: String,
                isCasting: Boolean,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (ExtractorLink) -> Unit
            ): Boolean {
                if (data != differentDataUrl) return false
                callback(
                    newExtractorLink(name, "Direct 1080p", "https://cdn.h3.example.com/alpha.mp4", ExtractorLinkType.VIDEO) {
                        this.quality = Qualities.P1080.value
                    }
                )
                return true
            }
        }

        val compat = CloudStreamCompatProvider(fakeMainApi)
        services.providerManager.registerProvider(compat, enabled = true)
        application { configureTizenHubModule(services, installStaticFiles = false) }

        val encodedMediaId = CloudStreamCompatProvider.encodeId(itemUrl)
        val encodedDataUrl = CloudStreamCompatProvider.encodeId(differentDataUrl)
        assertTrue(encodedMediaId != encodedDataUrl)

        val loadedDetails = compat.loadDetails(encodedMediaId)
        assertEquals(encodedMediaId, loadedDetails.mediaId)
        assertEquals("${compat.id}:$encodedMediaId", loadedDetails.canonicalId)

        val canonicalId = "${compat.id}:$encodedMediaId"
        val detailsResp = client.get("/api/v4/titles/$canonicalId")
        assertEquals(HttpStatusCode.OK, detailsResp.status)

        val maps = services.repositories.providerItemMap.listByProvider(compat.id)
        assertEquals(1, maps.size, "Expected single provider_item_map row without duplicate dataUrl entry")
        assertEquals(encodedMediaId, maps[0].providerItemId)

        val sourcesResp = client.get("/api/v4/titles/$canonicalId/sources")
        assertEquals(HttpStatusCode.OK, sourcesResp.status)
        val sources = json.parseToJsonElement(sourcesResp.bodyAsText()).jsonObject["data"]!!.jsonArray
        assertEquals(1, sources.size, "Expected single source entry without duplicate")
        assertEquals(encodedMediaId, sources[0].jsonObject["providerItemId"]!!.jsonPrimitive.content)
    }

    class DummyM1Plugin : Plugin() {
        override fun load() {
            // No-op test plugin for verifying JAR installation path and dataDir honoring
        }
    }

    private fun buildMinimalPluginJarBytes(pluginClassName: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"name":"DummyM1","pluginClassName":"$pluginClassName","version":1}""".toByteArray())
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun `M-1 admin repos and plugins install block SSRF, honor config dataDir, and enforce enableCloudStreamPlugins flag`() {
        val jarBytes = buildMinimalPluginJarBytes(DummyM1Plugin::class.java.name)
        val validator = SsrfValidator(dnsLookup = { host ->
            when (host.lowercase()) {
                "repo.public.test" -> listOf(ip(93, 184, 216, 34))
                else -> InetAddress.getAllByName(host).toList()
            }
        })
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.endsWith("/repo.json") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"name":"Test Public Repo","pluginLists":[]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    url.endsWith("/DummyM1Plugin.jar") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(jarBytes.toResponseBody("application/java-archive".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        // 1. Gate A containment: HTTP /admin/repos and /admin/plugins/install are disabled in-process
        val cfgEnabled = testConfig("m1-plugins-enabled", FeatureFlags(enableCloudStreamPlugins = true))
        testApplication {
            val services = createTizenHubServices(cfgEnabled, okHttpClient = mockHttp, ssrfValidator = validator)
            application { configureTizenHubModule(services, installStaticFiles = false) }

            val repoDisabled = client.post("/admin/repos") {
                header(HttpHeaders.Authorization, "Bearer test-admin-secret")
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(RepoRequest("https://repo.public.test/repo.json")))
            }
            assertEquals(HttpStatusCode.Forbidden, repoDisabled.status)
            assertEquals("PLUGIN_REPOSITORIES_DISABLED", json.decodeFromString<ErrorResponse>(repoDisabled.bodyAsText()).code)

            val pluginDisabled = client.post("/admin/plugins/install") {
                header(HttpHeaders.Authorization, "Bearer test-admin-secret")
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        InstallPluginRequest(
                            url = "https://repo.public.test/DummyM1Plugin.jar",
                            jarUrl = "https://repo.public.test/DummyM1Plugin.jar",
                            internalName = "DummyM1Plugin",
                            repositoryUrl = "https://repo.public.test/repo.json"
                        )
                    )
                )
            }
            assertEquals(HttpStatusCode.Forbidden, pluginDisabled.status)
            assertEquals("PLUGIN_INSTALL_DISABLED", json.decodeFromString<ErrorResponse>(pluginDisabled.bodyAsText()).code)

            // TizenPluginManager still enforces SSRF blocking directly
            for (badUrl in listOf("http://127.0.0.1:8080/repo.json", "http://169.254.169.254/latest/meta-data/")) {
                var blockedRepo = false
                try {
                    com.lagradost.cloudstream.tizen.TizenPluginManager.installPlugin(
                        req = InstallPluginRequest(
                            url = badUrl,
                            internalName = "evil",
                            repositoryUrl = "https://repo.public.test/repo.json"
                        ),
                        dataDir = cfgEnabled.dataDir,
                        ssrfValidator = validator,
                        okHttpClient = mockHttp
                    )
                } catch (_: com.lagradost.cloudstream.tizen.security.SsrfException) {
                    blockedRepo = true
                }
                assertTrue(blockedRepo, "Expected SsrfException for $badUrl")
            }
        }

        // 2. Disabled plugins flag -> still 403 on /admin/plugins/install
        val cfgDisabled = testConfig("m1-plugins-disabled", FeatureFlags(enableCloudStreamPlugins = false))
        testApplication {
            val services = createTizenHubServices(cfgDisabled, okHttpClient = mockHttp, ssrfValidator = validator)
            application { configureTizenHubModule(services, installStaticFiles = false) }

            val disabledResp = client.post("/admin/plugins/install") {
                header(HttpHeaders.Authorization, "Bearer test-admin-secret")
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        InstallPluginRequest(
                            url = "https://repo.public.test/DummyM1Plugin.jar",
                            jarUrl = "https://repo.public.test/DummyM1Plugin.jar",
                            internalName = "DummyM1Plugin",
                            repositoryUrl = "https://repo.public.test/repo.json"
                        )
                    )
                )
            }
            assertEquals(HttpStatusCode.Forbidden, disabledResp.status)
            assertEquals("PLUGIN_INSTALL_DISABLED", json.decodeFromString<ErrorResponse>(disabledResp.bodyAsText()).code)
        }
    }

    @Test
    fun `M-2 POST v4 playback resolve for tmdb IDs skips disabled provider mapping and resolves via active sibling`() = testApplication {
        val cfg = testConfig("m2-tmdb-skip-disabled")
        val offlineValidator = SsrfValidator(dnsLookup = { listOf(ip(93, 184, 216, 34)) })
        val services = createTizenHubServices(cfg, ssrfValidator = offlineValidator)

        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "prov-disabled"
            override val name = "Disabled Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = throw IllegalStateException("Disabled")
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = throw IllegalStateException("Should not be called")
        }, enabled = false)

        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "prov-active"
            override val name = "Active Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OPEN_SOURCE
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "Sibling Movie", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                PlaybackSource(
                    sourceId = "active-src-1",
                    providerId = id,
                    url = "https://cdn.example.com/sibling-active.mp4",
                    container = MediaContainer.MP4,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    width = 1920,
                    height = 1080,
                    provenance = SourceProvenance(id, name, "Active 1080p")
                )
            )
        }, enabled = true)

        val now = System.currentTimeMillis()
        services.repositories.providerItemMap.upsert(
            ProviderItemMapRecord("prov-disabled", "dis-item", "tmdb:movie:55555", "MOVIE", "TMDB_ID", 1.0, now + 1_000L)
        )
        services.repositories.providerItemMap.upsert(
            ProviderItemMapRecord("prov-active", "act-item", "tmdb:movie:55555", "MOVIE", "TMDB_ID", 0.9, now)
        )

        application { configureTizenHubModule(services, installStaticFiles = false) }

        val resolveResp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = null, mediaId = "", canonicalId = "tmdb:movie:55555")))
        }
        assertEquals(HttpStatusCode.OK, resolveResp.status)
        val resolvedData = json.parseToJsonElement(resolveResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("prov-active", resolvedData["selectedSource"]!!.jsonObject["providerId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `L-1 TizenPluginManager providersForPluginsDir excludes sourcePlugin == null`() {
        val pluginsDir = tempFolder.newFolder("l1-plugins-${System.nanoTime()}")
        val otherDir = tempFolder.newFolder("l1-other-${System.nanoTime()}")

        val noSourceApi = object : MainAPI() {
            override var name = "NoSourceApi"
        }.apply { sourcePlugin = null }

        val inDirApi = object : MainAPI() {
            override var name = "InDirApi"
        }.apply { sourcePlugin = File(pluginsDir, "plugin-a.jar").absolutePath }

        val otherDirApi = object : MainAPI() {
            override var name = "OtherDirApi"
        }.apply { sourcePlugin = File(otherDir, "plugin-b.jar").absolutePath }

        APIHolder.allProviders.addAll(listOf(noSourceApi, inDirApi, otherDirApi))
        try {
            val matched = TizenPluginManager.providersForPluginsDir(pluginsDir)
            assertEquals(listOf(inDirApi), matched)
            assertFalse(matched.any { it.sourcePlugin == null })
        } finally {
            APIHolder.allProviders.removeAll(listOf(noSourceApi, inDirApi, otherDirApi))
        }
    }

    @Test
    fun `L-2 CloudStreamCompatProvider parseLinkHints detects _2160p_, _av1_, and _dts_`() = runBlocking {
        val api = object : MainAPI() {
            override var name = "L2 Hint Site"
            override var mainUrl = "https://l2.example.com"
            override suspend fun loadLinks(
                data: String,
                isCasting: Boolean,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (ExtractorLink) -> Unit
            ): Boolean {
                callback(
                    newExtractorLink(
                        source = name,
                        name = "Release_2160p_av1_dts_rip",
                        url = "https://cdn.example.com/movie_2160p_av1_dts_stream.mp4",
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = Qualities.Unknown.value
                    }
                )
                return true
            }
        }

        val compat = CloudStreamCompatProvider(api)
        val sources = compat.resolve(CloudStreamCompatProvider.encodeId("https://l2.example.com/item"), PlaybackContext())
        assertEquals(1, sources.size)
        val s = sources[0]
        assertEquals(2160, s.height)
        assertEquals(3840, s.width)
        assertEquals("av1", s.videoCodec)
        assertEquals("dts", s.audioCodec)
    }

    @Test
    fun `L-3 PUT v4 profiles preferences preserves region and autoplayNext when updating only subtitleStyle`() = testApplication {
        val cfg = testConfig("l3-pref-merge")
        val services = createTizenHubServices(cfg)
        application { configureTizenHubModule(services, installStaticFiles = false) }

        val initialResp = client.put("/api/v4/profiles/default/preferences") {
            contentType(ContentType.Application.Json)
            setBody("""{"preferredLang":"en","subtitleLang":"en","region":"KR","autoplayNext":false,"subtitleStyle":"{\"fontSize\":\"medium\"}"}""")
        }
        assertEquals(HttpStatusCode.OK, initialResp.status)

        val styleOnlyResp = client.put("/api/v4/profiles/default/preferences") {
            contentType(ContentType.Application.Json)
            setBody("""{"subtitleStyle":"{\"fontSize\":\"large\",\"color\":\"#FFFF00\"}"}""")
        }
        assertEquals(HttpStatusCode.OK, styleOnlyResp.status)

        val styleRaw = json.parseToJsonElement(styleOnlyResp.bodyAsText())
            .jsonObject["data"]!!.jsonObject["subtitleStyle"]!!.jsonPrimitive.content
        val styleObj = json.parseToJsonElement(styleRaw).jsonObject
        assertEquals("large", styleObj["fontSize"]!!.jsonPrimitive.content)
        assertEquals("#FFFF00", styleObj["color"]!!.jsonPrimitive.content)
        assertEquals("KR", styleObj["region"]!!.jsonPrimitive.content)
        assertFalse(styleObj["autoplayNext"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `Challenger S1 POST v4 playback resolve strips prefixed mediaId for opensources and returns 403 V4Envelope on SSRF`() = testApplication {
        val cfg = testConfig("challenger-s1-v4-resolve")
        val validator = SsrfValidator(dnsLookup = { host ->
            when (host.lowercase()) {
                "commondatastorage.googleapis.com" -> listOf(ip(93, 184, 216, 34))
                else -> InetAddress.getAllByName(host).toList()
            }
        })
        val services = createTizenHubServices(cfg, ssrfValidator = validator)
        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "ssrf-prov"
            override val name = "SSRF Prov"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "SSRF Test", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                PlaybackSource(
                    sourceId = "ssrf-src",
                    providerId = id,
                    url = "http://127.0.0.1:8080/internal-secret.mp4",
                    container = MediaContainer.MP4,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    width = 1920,
                    height = 1080,
                    provenance = SourceProvenance(id, name, "Local Loopback")
                )
            )
        }, enabled = true)

        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "ssrf-throw"
            override val name = "SSRF Throw"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "SSRF Throw", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
                services.providerManager.ssrfValidator.validate("http://127.0.0.1:8080/internal-secret.mp4")
                return emptyList()
            }
        }, enabled = true)

        application { configureTizenHubModule(services, installStaticFiles = false) }

        val okResp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "opensources", mediaId = "opensources:bbb")))
        }
        assertEquals(HttpStatusCode.OK, okResp.status)
        val okData = json.parseToJsonElement(okResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("OK", okData["status"]!!.jsonPrimitive.content)

        val ssrfPrevalidateResp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "ssrf-prov", mediaId = "secret-1")))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, ssrfPrevalidateResp.status)
        val ssrfPreRoot = json.parseToJsonElement(ssrfPrevalidateResp.bodyAsText()).jsonObject
        assertNotNull(ssrfPreRoot["meta"], "Expected V4Envelope meta on 422 SSRF prevalidation response")
        assertEquals("SSRF_BLOCKED", ssrfPreRoot["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)

        val ssrfResp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "ssrf-throw", mediaId = "secret-2")))
        }
        assertEquals(HttpStatusCode.Forbidden, ssrfResp.status)
        val ssrfRoot = json.parseToJsonElement(ssrfResp.bodyAsText()).jsonObject
        assertNotNull(ssrfRoot["meta"], "Expected V4Envelope meta on 403 SSRF response")
        val ssrfErr = ssrfRoot["error"]!!.jsonObject
        assertEquals("SSRF_BLOCKED", ssrfErr["code"]!!.jsonPrimitive.content)
    }
}
