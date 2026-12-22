package com.lagradost.cloudstream.tizen.v4

import com.lagradost.cloudstream.tizen.BuiltInDemoProvider
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.catalog.ContentMatcher
import com.lagradost.cloudstream.tizen.catalog.TmdbClient
import com.lagradost.cloudstream.tizen.catalog.TmdbConfigPayload
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.MediaAssetRecord
import com.lagradost.cloudstream.tizen.db.Migrations
import com.lagradost.cloudstream.tizen.playback.FfmpegProcess
import com.lagradost.cloudstream.tizen.playback.FfmpegProcessor
import com.lagradost.cloudstream.tizen.playback.FfmpegRunner
import com.lagradost.cloudstream.tizen.playback.PlaybackRuntimeMetrics
import com.lagradost.cloudstream.tizen.providers.AudioTrack
import com.lagradost.cloudstream.tizen.providers.CloudStreamCompatProvider
import com.lagradost.cloudstream.tizen.providers.DrmType
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.MediaDetails
import com.lagradost.cloudstream.tizen.providers.MediaProvider
import com.lagradost.cloudstream.tizen.providers.MediaResult
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackSource
import com.lagradost.cloudstream.tizen.providers.ProviderCapabilities
import com.lagradost.cloudstream.tizen.providers.ProviderKind
import com.lagradost.cloudstream.tizen.providers.SourceProvenance
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.long
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import javax.net.SocketFactory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CatalogAndV4RoutesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val adminSecret = "test-admin-secret"
    private val mockPublicIp: InetAddress = InetAddress.getByAddress(
        "cdn.public.test",
        byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())
    )

    private fun testConfig(): ServerConfig {
        val dir = tempFolder.newFolder("hub-v4-test")
        return ServerConfig(
            dataDir = dir,
            tmdbReadToken = "test-read-token",
            adminSecret = adminSecret
        ).ensureDirectories()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.withAdminAuth() {
        header("X-Admin-Secret", adminSecret)
    }

    private fun redirectingOkHttpClient(): OkHttpClient {
        val factory = object : SocketFactory() {
            private val delegate = getDefault()

            override fun createSocket(): Socket = object : Socket() {
                override fun connect(endpoint: SocketAddress, timeout: Int) {
                    val inet = endpoint as? InetSocketAddress
                    if (inet != null && inet.address == mockPublicIp) {
                        super.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), inet.port), timeout)
                    } else {
                        super.connect(endpoint, timeout)
                    }
                }
            }

            override fun createSocket(host: String, port: Int): Socket =
                delegate.createSocket(if (host == "cdn.public.test") "127.0.0.1" else host, port)

            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
                delegate.createSocket(if (host == "cdn.public.test") "127.0.0.1" else host, port, localHost, localPort)

            override fun createSocket(host: InetAddress, port: Int): Socket =
                delegate.createSocket(if (host == mockPublicIp) InetAddress.getLoopbackAddress() else host, port)

            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
                delegate.createSocket(if (address == mockPublicIp) InetAddress.getLoopbackAddress() else address, port, localAddress, localPort)
        }

        return OkHttpClient.Builder()
            .socketFactory(factory)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(8, 1, TimeUnit.MINUTES))
            .build()
    }

    private fun testSsrfValidator(): SsrfValidator {
        return SsrfValidator(
            dnsLookup = { host ->
                if (host.lowercase() == "cdn.public.test") listOf(mockPublicIp) else InetAddress.getAllByName(host).toList()
            }
        )
    }

    @Test
    fun `migration v2 creates all v4 catalog and offer tables`() {
        val cfg = testConfig()
        val services = createTizenHubServices(cfg)
        val tables = services.db.withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    val set = mutableSetOf<String>()
                    while (rs.next()) set += rs.getString(1)
                    set
                }
            }
        }
        assertTrue("media_items" in tables)
        assertTrue("provider_item_map" in tables)
        assertTrue("availability_offers" in tables)
        assertTrue("media_assets" in tables)
        assertEquals(Migrations.LATEST_VERSION, 2)
    }

    @Test
    fun `stream-first search queries content providers and enriches with tmdb metadata`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)

        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                when {
                    "/search/multi" in url || "/search/movie" in url -> """
                        {
                          "page": 1,
                          "total_pages": 1,
                          "results": [
                            {
                              "id": 10378,
                              "media_type": "movie",
                              "title": "Big Buck Bunny",
                              "release_date": "2008-04-10",
                              "overview": "TMDB enriched overview for Big Buck Bunny.",
                              "poster_path": "/bbb.jpg",
                              "backdrop_path": "/bbb_bg.jpg"
                            }
                          ]
                        }
                    """.trimIndent()
                    "/movie/10378" in url -> """
                        {
                          "id": 10378,
                          "title": "Big Buck Bunny",
                          "release_date": "2008-04-10",
                          "runtime": 10,
                          "overview": "TMDB enriched overview for Big Buck Bunny.",
                          "genres": [{"name": "Animation"}],
                          "credits": {"cast": [{"name": "Sacha Goedegebure", "character": "Director"}]},
                          "videos": {"results": [
                            {"id": "v1", "name": "Official Trailer", "site": "YouTube", "key": "abc123", "type": "Trailer"}
                          ]}
                        }
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )

        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        // 1. Search returns playable provider item enriched with TMDB metadata
        val searchResp = client.get("/api/v4/search?q=Big%20Buck%20Bunny")
        assertEquals(HttpStatusCode.OK, searchResp.status)
        val items = json.parseToJsonElement(searchResp.bodyAsText()).jsonObject["data"]!!.jsonArray
        assertTrue(items.any { it.jsonObject["canonicalId"]!!.jsonPrimitive.content == "opensources:bbb" })
        val bbb = items.first { it.jsonObject["canonicalId"]!!.jsonPrimitive.content == "opensources:bbb" }.jsonObject
        assertEquals("PLAYABLE_IN_APP", bbb["playbackSummary"]!!.jsonPrimitive.content)

        // 2. Details are enriched with TMDB cast & trailers, primaryAction is PLAY, no commercial offers
        val detailsResp = client.get("/api/v4/titles/opensources:bbb")
        assertEquals(HttpStatusCode.OK, detailsResp.status)
        val details = json.parseToJsonElement(detailsResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("PLAY", details["primaryAction"]!!.jsonPrimitive.content)
        assertEquals(0, details["offers"]!!.jsonArray.size)
        assertEquals(1, details["cast"]!!.jsonArray.size)
        assertEquals(1, details["trailers"]!!.jsonArray.size)
        assertEquals("TRAILER", details["trailers"]!!.jsonArray[0].jsonObject["assetType"]!!.jsonPrimitive.content)

        // 3. Unplayable TMDB-only titles do not appear in stream-first search
        val noMatchResp = client.get("/api/v4/search?q=NonExistentCommercialTitleXYZ123")
        assertEquals(HttpStatusCode.OK, noMatchResp.status)
        val noMatchItems = json.parseToJsonElement(noMatchResp.bodyAsText()).jsonObject["data"]!!.jsonArray
        assertEquals(0, noMatchItems.size)
    }

    @Test
    fun `cloudstream compat provider wraps MainAPI into MediaProvider`() = runBlocking {
        val compat = CloudStreamCompatProvider(BuiltInDemoProvider())
        val results = compat.search("Sintel")
        assertEquals(1, results.size)
        val details = compat.loadDetails(results.first().mediaId)
        assertEquals("Sintel", details.title)
        val sources = compat.resolve(results.first().mediaId, PlaybackContext())
        assertTrue(sources.isNotEmpty())
        assertTrue(sources.first().url.contains("Sintel.mp4"))
        assertEquals("HEURISTIC_INFERRED", sources.first().provenance.metadataConfidence.name)
    }

    @Test
    fun `cloudstream compat sources mark inferred metadata as heuristic`() = runBlocking {
        val compat = CloudStreamCompatProvider(BuiltInDemoProvider())
        val canonicalId = compat.search("Sintel").first().canonicalId
        val mediaId = canonicalId.substringAfter(':')
        val source = compat.resolve(mediaId, PlaybackContext()).first()

        assertEquals("HEURISTIC_INFERRED", source.provenance.metadataConfidence.name)
    }

    @Test
    fun `cached v4 title sources reuse stored asset provenance`() = testApplication {
        val cfg = testConfig()
        val services = createTizenHubServices(cfg)
        services.repositories.providerItemMap.upsert(
            com.lagradost.cloudstream.tizen.db.ProviderItemMapRecord(
                providerId = "opensources",
                providerItemId = "bbb",
                canonicalId = "opensources:bbb",
                mediaType = "MOVIE",
                matchMethod = "PROVIDER_NATIVE",
                matchConfidence = 1.0,
                lastVerifiedAt = System.currentTimeMillis()
            )
        )
        services.repositories.mediaAssets.replaceAssetsForCanonical(
            "opensources:bbb",
            listOf(
                MediaAssetRecord(
                    id = UUID.randomUUID().toString(),
                    providerId = "opensources",
                    providerItemId = "bbb",
                    canonicalId = "opensources:bbb",
                    assetType = "FEATURE_FILM",
                    title = "Big Buck Bunny",
                    container = "HLS",
                    videoCodec = "avc1.640028",
                    audioCodec = "mp4a.40.2",
                    width = 1920,
                    height = 1080,
                    bitrateBps = 5_000_000L,
                    durationMs = null,
                    drmType = "NONE",
                    authorizationMode = "IN_APP_AUTHORIZED",
                    provenance = "MANIFEST_VERIFIED",
                    externalUrl = null,
                    verifiedAt = System.currentTimeMillis(),
                    expiresAt = null
                )
            )
        )
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val resp = client.get("/api/v4/titles/opensources:bbb/sources")
        assertEquals(HttpStatusCode.OK, resp.status)
        val items = json.parseToJsonElement(resp.bodyAsText()).jsonObject["data"]!!.jsonArray
        val seeded = items.first {
            val obj = it.jsonObject
            obj["providerId"]!!.jsonPrimitive.content == "opensources" &&
                obj["providerItemId"]!!.jsonPrimitive.content == "bbb"
        }.jsonObject
        assertEquals("MANIFEST_VERIFIED", seeded["metadataConfidence"]!!.jsonPrimitive.content)
        assertEquals("HLS", seeded["container"]!!.jsonPrimitive.content)
        assertEquals("avc1.640028", seeded["videoCodec"]!!.jsonPrimitive.content)
    }

    @Test
    fun `v4 title seasons endpoint lazy loads tmdb season beyond eager details limit and merges history`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)
        val tmdbCalls = mutableListOf<String>()
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                tmdbCalls += url
                when {
                    url.contains("/tv/4242?") -> """
                        {
                          "id": 4242,
                          "name": "Five Season Show",
                          "first_air_date": "2020-01-01",
                          "number_of_seasons": 5,
                          "number_of_episodes": 10,
                          "overview": "Series overview",
                          "genres": [{"name": "Drama"}],
                          "credits": {"cast": []},
                          "videos": {"results": []},
                          "recommendations": {"results": []},
                          "seasons": [
                            {"season_number": 1},
                            {"season_number": 2},
                            {"season_number": 3},
                            {"season_number": 4},
                            {"season_number": 5}
                          ]
                        }
                    """.trimIndent()
                    url.endsWith("/tv/4242/season/1") -> """
                        {"episodes":[{"episode_number":1,"name":"S1 Premiere","overview":"Season 1 opener","runtime":45}]}
                    """.trimIndent()
                    url.endsWith("/tv/4242/season/2") -> """
                        {"episodes":[{"episode_number":1,"name":"S2 Premiere","overview":"Season 2 opener","runtime":46}]}
                    """.trimIndent()
                    url.endsWith("/tv/4242/season/3") -> """
                        {"episodes":[{"episode_number":1,"name":"S3 Premiere","overview":"Season 3 opener","runtime":47}]}
                    """.trimIndent()
                    url.endsWith("/tv/4242/season/4") -> """
                        {"episodes":[{"episode_number":1,"name":"S4 Premiere","overview":"Season 4 opener","runtime":48}]}
                    """.trimIndent()
                    url.endsWith("/tv/4242/season/5") -> """
                        {"episodes":[{"episode_number":1,"name":"S5 Premiere","overview":"Season 5 opener","runtime":49}]}
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )
        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)

        services.repositories.watchHistory.upsertProgress(
            profileId = cfg.defaultProfileId,
            canonicalId = "tmdb:tv:4242",
            providerId = "tmdb",
            mediaId = "4242",
            episodeId = "s4e1",
            title = "Five Season Show",
            positionMs = 120_000L,
            durationMs = 2_880_000L,
            completed = false
        )

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val detailsResp = client.get("/api/v4/titles/tmdb:tv:4242")
        assertEquals(HttpStatusCode.OK, detailsResp.status)
        val details = json.parseToJsonElement(detailsResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals(3, details["episodes"]!!.jsonArray.size)
        val nextUp = details["nextUpEpisode"]!!.jsonObject
        assertEquals("S5 Premiere", nextUp["name"]!!.jsonPrimitive.content)
        assertEquals(5, nextUp["seasonNumber"]!!.jsonPrimitive.int)
        assertEquals(1, nextUp["episodeNumber"]!!.jsonPrimitive.int)
        assertEquals(1, tmdbCalls.count { it.endsWith("/tv/4242/season/4") })

        val seasonResp = client.get("/api/v4/titles/tmdb:tv:4242/seasons/4")
        assertEquals(HttpStatusCode.OK, seasonResp.status)
        val season = json.parseToJsonElement(seasonResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("tmdb:tv:4242", season["canonicalId"]!!.jsonPrimitive.content)
        assertEquals(4, season["seasonNumber"]!!.jsonPrimitive.int)
        val episodes = season["episodes"]!!.jsonArray
        assertEquals(1, episodes.size)
        assertEquals("S4 Premiere", episodes[0].jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(120000L, episodes[0].jsonObject["resumePositionMs"]!!.jsonPrimitive.long)
        assertEquals(1, tmdbCalls.count { it.endsWith("/tv/4242/season/4") })
    }

    @Test
    fun `v4 title details exposes next up episode from eager episode payload`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                when {
                    url.contains("/tv/5151?") -> """
                        {
                          "id": 5151,
                          "name": "Next Up Show",
                          "first_air_date": "2020-01-01",
                          "number_of_seasons": 2,
                          "number_of_episodes": 3,
                          "overview": "Series overview",
                          "genres": [{"name": "Drama"}],
                          "credits": {"cast": []},
                          "videos": {"results": []},
                          "recommendations": {"results": []},
                          "seasons": [
                            {"season_number": 1},
                            {"season_number": 2}
                          ]
                        }
                    """.trimIndent()
                    url.endsWith("/tv/5151/season/1") -> """
                        {"episodes":[
                          {"episode_number":1,"name":"S1E1","runtime":45},
                          {"episode_number":2,"name":"S1E2","runtime":45}
                        ]}
                    """.trimIndent()
                    url.endsWith("/tv/5151/season/2") -> """
                        {"episodes":[{"episode_number":1,"name":"S2E1","runtime":45}]}
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )
        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)

        services.repositories.watchHistory.upsertProgress(
            profileId = cfg.defaultProfileId,
            canonicalId = "tmdb:tv:5151",
            providerId = "tmdb",
            mediaId = "5151",
            episodeId = "s1e1",
            title = "Next Up Show",
            positionMs = 2_700_000L,
            durationMs = 2_700_000L,
            completed = true
        )

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val detailsResp = client.get("/api/v4/titles/tmdb:tv:5151")
        assertEquals(HttpStatusCode.OK, detailsResp.status)
        val details = json.parseToJsonElement(detailsResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val nextUp = details["nextUpEpisode"]!!.jsonObject
        assertEquals("S1E2", nextUp["name"]!!.jsonPrimitive.content)
        assertEquals(1, nextUp["seasonNumber"]!!.jsonPrimitive.int)
        assertEquals(2, nextUp["episodeNumber"]!!.jsonPrimitive.int)
    }

    @Test
    fun `v4 title details lazy loads next up season beyond eager payload`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)
        val tmdbCalls = mutableListOf<String>()
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                tmdbCalls += url
                when {
                    url.contains("/tv/6262?") -> """
                        {
                          "id": 6262,
                          "name": "Late Season Next Up",
                          "first_air_date": "2020-01-01",
                          "number_of_seasons": 4,
                          "number_of_episodes": 4,
                          "overview": "Series overview",
                          "genres": [{"name": "Drama"}],
                          "credits": {"cast": []},
                          "videos": {"results": []},
                          "recommendations": {"results": []},
                          "seasons": [
                            {"season_number": 1},
                            {"season_number": 2},
                            {"season_number": 3},
                            {"season_number": 4}
                          ]
                        }
                    """.trimIndent()
                    url.endsWith("/tv/6262/season/1") -> """
                        {"episodes":[{"episode_number":1,"name":"S1E1","runtime":45}]}
                    """.trimIndent()
                    url.endsWith("/tv/6262/season/2") -> """
                        {"episodes":[{"episode_number":1,"name":"S2E1","runtime":45}]}
                    """.trimIndent()
                    url.endsWith("/tv/6262/season/3") -> """
                        {"episodes":[{"episode_number":1,"name":"S3E1","runtime":45}]}
                    """.trimIndent()
                    url.endsWith("/tv/6262/season/4") -> """
                        {"episodes":[
                          {"episode_number":1,"name":"S4E1","runtime":45},
                          {"episode_number":2,"name":"S4E2","runtime":45}
                        ]}
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )
        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)

        services.repositories.watchHistory.upsertProgress(
            profileId = cfg.defaultProfileId,
            canonicalId = "tmdb:tv:6262",
            providerId = "tmdb",
            mediaId = "6262",
            episodeId = "s4e1",
            title = "Late Season Next Up",
            positionMs = 2_700_000L,
            durationMs = 2_700_000L,
            completed = true
        )

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val detailsResp = client.get("/api/v4/titles/tmdb:tv:6262")
        assertEquals(HttpStatusCode.OK, detailsResp.status)
        val details = json.parseToJsonElement(detailsResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val nextUp = details["nextUpEpisode"]!!.jsonObject
        assertEquals("S4E2", nextUp["name"]!!.jsonPrimitive.content)
        assertEquals(4, nextUp["seasonNumber"]!!.jsonPrimitive.int)
        assertEquals(2, nextUp["episodeNumber"]!!.jsonPrimitive.int)
        assertEquals(1, tmdbCalls.count { it.endsWith("/tv/6262/season/4") })
    }

    @Test
    fun `v4 title seasons endpoint resolves provider canonical ids through stored tmdb mapping`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                when {
                    url.contains("/tv/777?") -> """
                        {
                          "id": 777,
                          "name": "Mapped Show",
                          "first_air_date": "2021-01-01",
                          "number_of_seasons": 4,
                          "number_of_episodes": 4,
                          "overview": "Mapped overview",
                          "genres": [{"name": "Drama"}],
                          "credits": {"cast": []},
                          "videos": {"results": []},
                          "recommendations": {"results": []},
                          "seasons": [
                            {"season_number": 1},
                            {"season_number": 2},
                            {"season_number": 3},
                            {"season_number": 4}
                          ]
                        }
                    """.trimIndent()
                    url.endsWith("/tv/777/season/4") -> """
                        {"episodes":[{"episode_number":1,"name":"Mapped Season 4","runtime":50}]}
                    """.trimIndent()
                    url.endsWith("/tv/777/season/1") || url.endsWith("/tv/777/season/2") || url.endsWith("/tv/777/season/3") -> """
                        {"episodes":[{"episode_number":1,"name":"Earlier Season","runtime":50}]}
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )
        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)
        services.repositories.mediaItems.upsert(
            com.lagradost.cloudstream.tizen.db.MediaItemRecord(
                canonicalId = "opensources:mapped-show",
                mediaType = "SERIES",
                tmdbId = 777,
                imdbId = null,
                title = "Mapped Show",
                originalTitle = null,
                year = 2021,
                overview = null,
                posterPath = null,
                backdropPath = null,
                runtimeMs = null,
                seasonCount = 4,
                episodeCount = 4,
                certification = null,
                metadataJson = null,
                metadataProvider = "opensources",
                updatedAt = System.currentTimeMillis()
            )
        )

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val seasonResp = client.get("/api/v4/titles/opensources:mapped-show/seasons/4")
        assertEquals(HttpStatusCode.OK, seasonResp.status)
        val season = json.parseToJsonElement(seasonResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        assertEquals("opensources:mapped-show", season["canonicalId"]!!.jsonPrimitive.content)
        assertEquals("Mapped Season 4", season["episodes"]!!.jsonArray[0].jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `v4 title seasons endpoint carries provider episode mapping when provider details expose season data`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                when {
                    url.contains("/tv/888?") -> """
                        {
                          "id": 888,
                          "name": "Mapped Episode Show",
                          "first_air_date": "2022-01-01",
                          "number_of_seasons": 4,
                          "number_of_episodes": 4,
                          "overview": "Mapped episode overview",
                          "genres": [{"name": "Drama"}],
                          "credits": {"cast": []},
                          "videos": {"results": []},
                          "recommendations": {"results": []},
                          "seasons": [
                            {"season_number": 1},
                            {"season_number": 2},
                            {"season_number": 3},
                            {"season_number": 4}
                          ]
                        }
                    """.trimIndent()
                    url.endsWith("/tv/888/season/4") -> """
                        {"episodes":[{"episode_number":1,"name":"TMDB Season 4","runtime":50}]}
                    """.trimIndent()
                    url.endsWith("/tv/888/season/1") || url.endsWith("/tv/888/season/2") || url.endsWith("/tv/888/season/3") -> """
                        {"episodes":[{"episode_number":1,"name":"Earlier Season","runtime":50}]}
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )
        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)
        services.providerManager.registerProvider(
            object : com.lagradost.cloudstream.tizen.providers.MediaProvider {
                override val id: String = "seasonmap"
                override val name: String = "Season Map"
                override val version: String = "1.0"
                override val kind: com.lagradost.cloudstream.tizen.providers.ProviderKind = com.lagradost.cloudstream.tizen.providers.ProviderKind.OPEN_SOURCE
                override val capabilities = com.lagradost.cloudstream.tizen.providers.ProviderCapabilities(true, true, true, false)

                override suspend fun listCatalogCategories() = emptyList<com.lagradost.cloudstream.tizen.providers.CatalogCategory>()
                override suspend fun getCatalog(category: String, page: Int) = com.lagradost.cloudstream.tizen.providers.CatalogPage(category, page, emptyList())
                override suspend fun search(query: String, page: Int) = emptyList<com.lagradost.cloudstream.tizen.providers.MediaResult>()
                override suspend fun loadDetails(mediaId: String) = com.lagradost.cloudstream.tizen.providers.MediaDetails(
                    providerId = id,
                    mediaId = mediaId,
                    title = "Mapped Episode Show",
                    mediaType = com.lagradost.cloudstream.tizen.providers.MediaType.SERIES,
                    year = 2022,
                    episodes = listOf(
                        com.lagradost.cloudstream.tizen.providers.EpisodeInfo(
                            id = "provider-s4e1",
                            mediaId = "provider-ep-1",
                            title = "Provider Season 4 Episode 1",
                            season = 4,
                            episode = 1,
                            durationMs = 3_000_000L
                        )
                    )
                )
                override suspend fun resolve(mediaId: String, context: PlaybackContext) = emptyList<com.lagradost.cloudstream.tizen.providers.PlaybackSource>()
            },
            enabled = true
        )
        services.repositories.mediaItems.upsert(
            com.lagradost.cloudstream.tizen.db.MediaItemRecord(
                canonicalId = "seasonmap:show-888",
                mediaType = "SERIES",
                tmdbId = 888,
                imdbId = null,
                title = "Mapped Episode Show",
                originalTitle = null,
                year = 2022,
                overview = null,
                posterPath = null,
                backdropPath = null,
                runtimeMs = null,
                seasonCount = 4,
                episodeCount = 4,
                certification = null,
                metadataJson = null,
                metadataProvider = "seasonmap",
                updatedAt = System.currentTimeMillis()
            )
        )

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val seasonResp = client.get("/api/v4/titles/seasonmap:show-888/seasons/4")
        assertEquals(HttpStatusCode.OK, seasonResp.status)
        val season = json.parseToJsonElement(seasonResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val episode = season["episodes"]!!.jsonArray[0].jsonObject
        assertEquals("seasonmap", episode["providerId"]!!.jsonPrimitive.content)
        assertEquals("provider-ep-1", episode["providerItemId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `v4 title seasons endpoint reuses persisted episode mapping when provider details no longer expose episodes`() = testApplication {
        val cfg = testConfig()
        val base = createTizenHubServices(cfg)
        val tmdbFixture = TmdbClient(
            config = cfg,
            repositories = base.repositories,
            artworkCache = base.artworkCache,
            customFetcher = { url, _ ->
                when {
                    url.contains("/tv/889?") -> """
                        {
                          "id": 889,
                          "name": "Persisted Mapping Show",
                          "first_air_date": "2022-01-01",
                          "number_of_seasons": 4,
                          "number_of_episodes": 4,
                          "overview": "Persisted mapping overview",
                          "genres": [{"name": "Drama"}],
                          "credits": {"cast": []},
                          "videos": {"results": []},
                          "recommendations": {"results": []},
                          "seasons": [
                            {"season_number": 1},
                            {"season_number": 2},
                            {"season_number": 3},
                            {"season_number": 4}
                          ]
                        }
                    """.trimIndent()
                    url.endsWith("/tv/889/season/4") -> """
                        {"episodes":[{"episode_number":1,"name":"TMDB Season 4","runtime":50}]}
                    """.trimIndent()
                    url.endsWith("/tv/889/season/1") || url.endsWith("/tv/889/season/2") || url.endsWith("/tv/889/season/3") -> """
                        {"episodes":[{"episode_number":1,"name":"Earlier Season","runtime":50}]}
                    """.trimIndent()
                    else -> """{"results":[]}"""
                }
            }
        )
        val matcher = ContentMatcher(
            config = cfg,
            repositories = base.repositories,
            providerManager = base.providerManager,
            tmdbClient = tmdbFixture,
            artworkCache = base.artworkCache
        )
        val services = base.copy(tmdbClient = tmdbFixture, contentMatcher = matcher)
        var exposeEpisodes = true
        services.providerManager.registerProvider(
            object : com.lagradost.cloudstream.tizen.providers.MediaProvider {
                override val id: String = "persistedmap"
                override val name: String = "Persisted Map"
                override val version: String = "1.0"
                override val kind: com.lagradost.cloudstream.tizen.providers.ProviderKind = com.lagradost.cloudstream.tizen.providers.ProviderKind.OPEN_SOURCE
                override val capabilities = com.lagradost.cloudstream.tizen.providers.ProviderCapabilities(true, true, true, false)

                override suspend fun listCatalogCategories() = emptyList<com.lagradost.cloudstream.tizen.providers.CatalogCategory>()
                override suspend fun getCatalog(category: String, page: Int) = com.lagradost.cloudstream.tizen.providers.CatalogPage(category, page, emptyList())
                override suspend fun search(query: String, page: Int) = emptyList<com.lagradost.cloudstream.tizen.providers.MediaResult>()
                override suspend fun loadDetails(mediaId: String) = com.lagradost.cloudstream.tizen.providers.MediaDetails(
                    providerId = id,
                    mediaId = mediaId,
                    title = "Persisted Mapping Show",
                    mediaType = com.lagradost.cloudstream.tizen.providers.MediaType.SERIES,
                    year = 2022,
                    episodes = if (exposeEpisodes) {
                        listOf(
                            com.lagradost.cloudstream.tizen.providers.EpisodeInfo(
                                id = "provider-s4e1",
                                mediaId = "persisted-ep-1",
                                title = "Provider Season 4 Episode 1",
                                season = 4,
                                episode = 1,
                                durationMs = 3_000_000L
                            )
                        )
                    } else {
                        emptyList()
                    }
                )
                override suspend fun resolve(mediaId: String, context: PlaybackContext) = emptyList<com.lagradost.cloudstream.tizen.providers.PlaybackSource>()
            },
            enabled = true
        )
        services.repositories.mediaItems.upsert(
            com.lagradost.cloudstream.tizen.db.MediaItemRecord(
                canonicalId = "persistedmap:show-889",
                mediaType = "SERIES",
                tmdbId = 889,
                imdbId = null,
                title = "Persisted Mapping Show",
                originalTitle = null,
                year = 2022,
                overview = null,
                posterPath = null,
                backdropPath = null,
                runtimeMs = null,
                seasonCount = 4,
                episodeCount = 4,
                certification = null,
                metadataJson = null,
                metadataProvider = "persistedmap",
                updatedAt = System.currentTimeMillis()
            )
        )

        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val firstResp = client.get("/api/v4/titles/persistedmap:show-889/seasons/4")
        assertEquals(HttpStatusCode.OK, firstResp.status)
        exposeEpisodes = false

        val secondResp = client.get("/api/v4/titles/persistedmap:show-889/seasons/4")
        assertEquals(HttpStatusCode.OK, secondResp.status)
        val secondSeason = json.parseToJsonElement(secondResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val secondEpisode = secondSeason["episodes"]!!.jsonArray[0].jsonObject
        assertEquals("persistedmap", secondEpisode["providerId"]!!.jsonPrimitive.content)
        assertEquals("persisted-ep-1", secondEpisode["providerItemId"]!!.jsonPrimitive.content)

        val storedMetadata = services.repositories.mediaItems.findByCanonicalId("persistedmap:show-889")!!.metadataJson
        val storedMappings = json.parseToJsonElement(storedMetadata!!).jsonObject["episodeMappings"]!!.jsonObject
        assertEquals("persistedmap", storedMappings["s4e1"]!!.jsonObject["providerId"]!!.jsonPrimitive.content)
        assertEquals("persisted-ep-1", storedMappings["s4e1"]!!.jsonObject["providerItemId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `admin tmdb endpoint stores credentials encrypted at rest`() = testApplication {
        val cfg = testConfig()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }
        val resp = client.post("/admin/providers/tmdb") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"readToken":"secret-token-xyz","apiKey":"secret-key-123"}""")
        }
        assertEquals(HttpStatusCode.OK, resp.status)
        val rawEncrypted = services.repositories.providers.getRawEncryptedConfigJson("tmdb")!!
        assertFalse(rawEncrypted.contains("secret-token-xyz"))
        assertFalse(rawEncrypted.contains("secret-key-123"))
        val decrypted = services.repositories.providers.getProvider("tmdb")!!.configJson
        val parsed = json.decodeFromString<TmdbConfigPayload>(decrypted)
        assertEquals("secret-token-xyz", parsed.readToken)
    }

    @Test
    fun `v4 library sync requires admin authentication`() = testApplication {
        val cfg = testConfig()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val noAuthResp = client.post("/api/v4/library/sync")
        assertEquals(HttpStatusCode.Unauthorized, noAuthResp.status)

        val authResp = client.post("/api/v4/library/sync") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, authResp.status)
    }

    @Test
    fun `v4 library sync remains admin-only even when consumer auth is enabled`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-library-sync-admin-only")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            consumerSharedToken = "device-token-123",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val consumerOnlyResp = client.post("/api/v4/library/sync") {
            header("X-Device-Token", "device-token-123")
        }
        assertEquals(HttpStatusCode.Unauthorized, consumerOnlyResp.status)

        val adminOnlyResp = client.post("/api/v4/library/sync") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, adminOnlyResp.status)
    }

    @Test
    fun `consumer auth feature gates v4 content routes but not health`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-consumer-auth")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            consumerSharedToken = "device-token-123",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val healthResp = client.get("/api/v4/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)

        val unauthorizedHome = client.get("/api/v4/home")
        assertEquals(HttpStatusCode.Unauthorized, unauthorizedHome.status)

        val authorizedHome = client.get("/api/v4/home") {
            header("X-Device-Token", "device-token-123")
        }
        assertEquals(HttpStatusCode.OK, authorizedHome.status)
    }

    @Test
    fun `v4 responses expose one stable request id in both header and meta`() = testApplication {
        val cfg = testConfig()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val response = client.get("/api/v4/health")
        assertEquals(HttpStatusCode.OK, response.status)
        val headerRequestId = response.headers["X-Request-Id"]
        assertTrue(!headerRequestId.isNullOrBlank())
        val metaRequestId = json.parseToJsonElement(response.bodyAsText()).jsonObject["meta"]!!
            .jsonObject["requestId"]!!
            .jsonPrimitive
            .content
        assertEquals(headerRequestId, metaRequestId)
    }

    @Test
    fun `v4 metrics is admin only and returns observable backend summary`() = testApplication {
        PlaybackRuntimeMetrics.resetForTests()
        val dir = tempFolder.newFolder("hub-v4-metrics")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        services.repositories.providers.updateHealth(
            id = "opensources",
            healthStatus = "DEGRADED",
            failureCount = 2,
            lastError = "temporary upstream issue"
        )
        services.providerManager.getCircuitBreaker("opensources")?.restoreFromRegistry(
            healthStatus = "DEGRADED",
            failureCount = 2,
            lastError = "temporary upstream issue",
            updatedAtMs = System.currentTimeMillis()
        )
        services.repositories.telemetry.insert(
            level = "ERROR",
            component = "player",
            message = "failed playback"
        )
        services.repositories.playbackSessions.createSession(sourceJson = "{}", deviceId = "tv-1")
        services.artworkCache.registerArtwork("https://example.com/poster.jpg")
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val unauthorized = client.get("/api/v4/metrics")
        assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)

        val metricsResp = client.get("/api/v4/metrics") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, metricsResp.status)
        val parsed = json.parseToJsonElement(metricsResp.bodyAsText()).jsonObject
        val data = parsed["data"]!!.jsonObject
        val meta = parsed["meta"]!!.jsonObject
        assertEquals(metricsResp.headers["X-Request-Id"], meta["requestId"]!!.jsonPrimitive.content)
        assertEquals(1, data["activePlaybackSessions"]!!.jsonPrimitive.int)
        assertEquals(1, data["telemetryLogsCount"]!!.jsonPrimitive.int)
        assertEquals(1, data["telemetryErrorCount"]!!.jsonPrimitive.int)
        val runtime = data["runtime"]!!.jsonObject
        assertEquals(0L, runtime["gateway"]!!.jsonObject["reconnectAttempts"]!!.jsonPrimitive.long)
        assertEquals(0L, runtime["ffmpeg"]!!.jsonObject["startedStreams"]!!.jsonPrimitive.long)
        assertEquals(1, data["providerSummary"]!!.jsonObject["degraded"]!!.jsonPrimitive.int)
        assertTrue(data["providers"]!!.jsonArray.any {
            val item = it.jsonObject
            item["id"]!!.jsonPrimitive.content == "opensources" &&
                item["healthStatus"]!!.jsonPrimitive.content == "DEGRADED" &&
                item["failureCount"]!!.jsonPrimitive.int == 2
        })
        val artworkCache = data["artworkCache"]!!.jsonObject
        assertTrue(artworkCache["metadataFiles"]!!.jsonPrimitive.int >= 1)
        assertTrue(artworkCache["totalBytes"]!!.jsonPrimitive.long > 0L)
    }

    @Test
    fun `v4 metrics exposes gateway reconnect and ffmpeg runtime counters`() = testApplication {
        PlaybackRuntimeMetrics.resetForTests()
        val fullPayload = "A".repeat(512 * 1024).encodeToByteArray()
        val requestCount = AtomicInteger(0)
        val upstreamServer = ServerSocket(0, 20, InetAddress.getLoopbackAddress())
        val serverThread = Thread {
            try {
                while (!upstreamServer.isClosed) {
                    val sock = upstreamServer.accept()
                    Thread {
                        sock.use { s ->
                            val reader = s.getInputStream().bufferedReader()
                            var rangeHdr: String? = null
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                if (line.startsWith("Range:", ignoreCase = true)) {
                                    rangeHdr = line.substringAfter(':').trim()
                                }
                            }
                            val currentRequest = requestCount.incrementAndGet()
                            val start = rangeHdr
                                ?.removePrefix("bytes=")
                                ?.substringBefore('-')
                                ?.trim()
                                ?.toIntOrNull()
                                ?: 0
                            val out = s.getOutputStream()
                            if (currentRequest == 1) {
                                val dropAt = 300 * 1024
                                val hdr = "HTTP/1.1 206 Partial Content\r\n" +
                                    "Content-Type: video/mp4\r\n" +
                                    "Accept-Ranges: bytes\r\n" +
                                    "Content-Range: bytes 0-${fullPayload.size - 1}/${fullPayload.size}\r\n" +
                                    "Content-Length: ${fullPayload.size}\r\n\r\n"
                                out.write(hdr.toByteArray())
                                out.write(fullPayload, 0, dropAt)
                                out.flush()
                                return@use
                            }

                            val remaining = fullPayload.size - start
                            val hdr = "HTTP/1.1 206 Partial Content\r\n" +
                                "Content-Type: video/mp4\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "Content-Range: bytes $start-${fullPayload.size - 1}/${fullPayload.size}\r\n" +
                                "Content-Length: $remaining\r\n\r\n"
                            out.write(hdr.toByteArray())
                            out.write(fullPayload, start, remaining)
                            out.flush()
                        }
                    }.start()
                }
            } catch (_: Throwable) {
            }
        }.apply {
            isDaemon = true
            start()
        }

        val ffmpegErrored = AtomicBoolean(false)
        val ffmpegRunner = object : FfmpegRunner {
            override fun isAvailable(): Boolean = true

            override fun start(command: List<String>): FfmpegProcess {
                val exitCode = if (ffmpegErrored.compareAndSet(false, true)) 1 else 0
                return object : FfmpegProcess {
                    override val stdin: OutputStream = ByteArrayOutputStream()
                    override val stdout: InputStream = ByteArrayInputStream("FFMPEG_METRICS".encodeToByteArray())
                    override val stderr: InputStream = ByteArrayInputStream("simulated ffmpeg error".encodeToByteArray())
                    override fun waitFor(): Int = exitCode
                    override fun destroyForcibly() {}
                    override fun isAlive(): Boolean = false
                }
            }
        }

        try {
            val dir = tempFolder.newFolder("hub-v4-runtime-metrics")
            val cfg = ServerConfig(
                dataDir = dir,
                dbPath = File(dir, "hub.db"),
                artworkCacheDir = File(dir, "artwork"),
                tmdbReadToken = "test-read-token",
                adminSecret = adminSecret
            ).ensureDirectories()
            val httpClient = redirectingOkHttpClient()
            val services = createTizenHubServices(
                config = cfg,
                okHttpClient = httpClient,
                ssrfValidator = testSsrfValidator(),
                ffmpegProcessor = FfmpegProcessor(runner = ffmpegRunner),
                gatewayOkHttpClient = httpClient
            )
            services.providerManager.registerProvider(
                object : MediaProvider {
                    override val id: String = "metricsprov"
                    override val name: String = "Metrics Provider"
                    override val version: String = "1.0"
                    override val kind: ProviderKind = ProviderKind.OFFICIAL_API
                    override val capabilities = ProviderCapabilities(true, true, true, false)

                    override suspend fun listCatalogCategories() = emptyList<com.lagradost.cloudstream.tizen.providers.CatalogCategory>()

                    override suspend fun getCatalog(category: String, page: Int) =
                        com.lagradost.cloudstream.tizen.providers.CatalogPage(category, page, emptyList())

                    override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()

                    override suspend fun loadDetails(mediaId: String) =
                        MediaDetails(id, mediaId, title = "Metrics Title", mediaType = MediaType.MOVIE)

                    override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> {
                        return when (mediaId) {
                            "range" -> listOf(
                                PlaybackSource(
                                    sourceId = "range-source",
                                    providerId = id,
                                    url = "http://cdn.public.test:${upstreamServer.localPort}/range.mp4",
                                    container = MediaContainer.MP4,
                                    videoCodec = "h264",
                                    audioCodec = "aac",
                                    width = 1920,
                                    height = 1080,
                                    bitrateBps = 8_000_000L,
                                    drm = DrmType.NONE,
                                    audioTracks = listOf(AudioTrack("0", "en", "English", "aac", 2)),
                                    provenance = SourceProvenance(id, name, "Range Source")
                                )
                            )
                            else -> listOf(
                                PlaybackSource(
                                    sourceId = "ffmpeg-source",
                                    providerId = id,
                                    url = "http://cdn.public.test:${upstreamServer.localPort}/ffmpeg.mkv",
                                    container = MediaContainer.MKV,
                                    videoCodec = "h264",
                                    audioCodec = "dts",
                                    width = 1920,
                                    height = 1080,
                                    bitrateBps = 8_000_000L,
                                    drm = DrmType.NONE,
                                    audioTracks = listOf(AudioTrack("0", "en", "English DTS", "dts", 6)),
                                    provenance = SourceProvenance(id, name, "FFmpeg Source")
                                )
                            )
                        }
                    }
                },
                enabled = true
            )
            application {
                configureTizenHubModule(services, installStaticFiles = false, gatewayOkHttpClient = httpClient)
            }

            val rangeResolve = client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody("""{"providerId":"metricsprov","mediaId":"range"}""")
            }
            assertEquals(HttpStatusCode.OK, rangeResolve.status)
            val rangeResolved = json.decodeFromString<PlaybackResolveResponse>(rangeResolve.bodyAsText())
            val rangeStream = client.get(assertNotNull(rangeResolved.streamUrl)) {
                header(HttpHeaders.Range, "bytes=0-")
            }
            assertEquals(HttpStatusCode.PartialContent, rangeStream.status)
            assertEquals(fullPayload.size, rangeStream.bodyAsBytes().size)

            val ffmpegResolve = client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody("""{"providerId":"metricsprov","mediaId":"ffmpeg"}""")
            }
            assertEquals(HttpStatusCode.OK, ffmpegResolve.status)
            val ffmpegResolved = json.decodeFromString<PlaybackResolveResponse>(ffmpegResolve.bodyAsText())
            val ffmpegStream = client.get(assertNotNull(ffmpegResolved.streamUrl))
            assertEquals(HttpStatusCode.OK, ffmpegStream.status)
            assertEquals("FFMPEG_METRICS", ffmpegStream.bodyAsText())

            val metricsResp = client.get("/api/v4/metrics") {
                withAdminAuth()
            }
            assertEquals(HttpStatusCode.OK, metricsResp.status)
            val data = json.parseToJsonElement(metricsResp.bodyAsText()).jsonObject["data"]!!.jsonObject
            val gateway = data["runtime"]!!.jsonObject["gateway"]!!.jsonObject
            val ffmpeg = data["runtime"]!!.jsonObject["ffmpeg"]!!.jsonObject
            assertEquals(1L, gateway["reconnectAttempts"]!!.jsonPrimitive.long)
            assertEquals(1L, gateway["reconnectSuccesses"]!!.jsonPrimitive.long)
            assertEquals(0L, gateway["reconnectFailures"]!!.jsonPrimitive.long)
            assertEquals(0, ffmpeg["activeStreams"]!!.jsonPrimitive.int)
            assertEquals(1L, ffmpeg["startedStreams"]!!.jsonPrimitive.long)
            assertEquals(1L, ffmpeg["errorStreams"]!!.jsonPrimitive.long)
        } finally {
            upstreamServer.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `registered consumer device token authorizes v4 routes without shared fallback`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-device-registry")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        val issued = services.repositories.deviceTokens.issueToken("Bedroom TV")
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val authorizedHome = client.get("/api/v4/home") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, authorizedHome.status)
    }

    @Test
    fun `consumer auth blocks non-default profile access on v4 routes without admin auth`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-profile-boundary")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        services.repositories.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val issued = services.repositories.deviceTokens.issueToken("Living Room TV")
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val forbiddenHome = client.get("/api/v4/home?profileId=kids") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Forbidden, forbiddenHome.status)

        val forbiddenWatchlist = client.get("/api/v4/watchlist?profileId=kids") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Forbidden, forbiddenWatchlist.status)
    }

    @Test
    fun `admin auth can manage non-default profiles through consumer-gated v4 routes when consumer auth is enabled`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-profile-admin-override")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        services.repositories.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val watchlistSave = client.post("/api/v4/watchlist") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"profileId":"kids","canonicalId":"opensources:bbb","title":"Big Buck Bunny","mediaType":"MOVIE"}""")
        }
        assertEquals(HttpStatusCode.OK, watchlistSave.status)

        val watchlistRead = client.get("/api/v4/watchlist?profileId=kids") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, watchlistRead.status)
        val items = json.parseToJsonElement(watchlistRead.bodyAsText()).jsonObject["data"]!!.jsonArray
        assertEquals(1, items.size)
        assertEquals("opensources:bbb", items[0].jsonObject["canonicalId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `bound consumer device token can access only its assigned non-default profile`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-profile-binding")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        services.repositories.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val issued = services.repositories.deviceTokens.issueToken("Kids TV", "kids")
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val allowed = client.get("/api/v4/watchlist?profileId=kids") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, allowed.status)

        val rejectedDefault = client.get("/api/v4/watchlist?profileId=default") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Forbidden, rejectedDefault.status)
        assertTrue(rejectedDefault.bodyAsText().contains("DEVICE_PROFILE_MISMATCH"))
    }

    @Test
    fun `admin device-token creation persists profile binding metadata`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-admin-device-binding")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(enableConsumerAuth = true),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        services.repositories.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val createResp = client.post("/admin/consumer-devices") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Kids TV","profileId":"kids"}""")
        }
        assertEquals(HttpStatusCode.OK, createResp.status)
        val created = json.parseToJsonElement(createResp.bodyAsText()).jsonObject
        assertEquals("kids", created["profileId"]!!.jsonPrimitive.content)

        val listResp = client.get("/admin/consumer-devices") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, listResp.status)
        val items = json.parseToJsonElement(listResp.bodyAsText()).jsonArray
        val createdItem = items.first { it.jsonObject["name"]!!.jsonPrimitive.content == "Kids TV" }.jsonObject
        assertEquals("kids", createdItem["profileId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `tv pairing start approve and poll issues persistent consumer device token`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-tv-pairing")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(
                enableConsumerAuth = true,
                enableTvPairing = true
            ),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val startResp = client.post("/api/v4/auth/pair/start") {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceName":"Living Room TV"}""")
        }
        assertEquals(HttpStatusCode.OK, startResp.status)
        val started = json.parseToJsonElement(startResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val pairingId = started["pairingId"]!!.jsonPrimitive.content
        val code = started["code"]!!.jsonPrimitive.content
        val approvalToken = started["approvalToken"]!!.jsonPrimitive.content
        assertEquals(6, code.length)

        val pendingPoll = client.post("/api/v4/auth/pair/poll") {
            contentType(ContentType.Application.Json)
            setBody("""{"approvalToken":"$approvalToken"}""")
        }
        assertEquals(HttpStatusCode.Accepted, pendingPoll.status)

        val approveResp = client.post("/api/v4/auth/pair/approve") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$code"}""")
        }
        assertEquals(HttpStatusCode.OK, approveResp.status)

        val pollResp = client.post("/api/v4/auth/pair/poll") {
            contentType(ContentType.Application.Json)
            setBody("""{"approvalToken":"$approvalToken"}""")
        }
        assertEquals(HttpStatusCode.OK, pollResp.status)
        val polled = json.parseToJsonElement(pollResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val issuedToken = polled["deviceToken"]!!.jsonPrimitive.content
        assertEquals(pairingId, polled["pairingId"]!!.jsonPrimitive.content)
        assertEquals("APPROVED", polled["status"]!!.jsonPrimitive.content)
        assertTrue(polled["completed"]!!.jsonPrimitive.content.toBoolean())
        assertTrue(issuedToken.isNotBlank())

        val authorizedHome = client.get("/api/v4/home") {
            header("X-Device-Token", issuedToken)
        }
        assertEquals(HttpStatusCode.OK, authorizedHome.status)
    }

    @Test
    fun `tv pairing approval can bind issued token to a non-default profile`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-tv-pairing-profile")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(
                enableConsumerAuth = true,
                enableTvPairing = true
            ),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        services.repositories.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val startResp = client.post("/api/v4/auth/pair/start") {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceName":"Kids TV","profileId":"kids"}""")
        }
        assertEquals(HttpStatusCode.OK, startResp.status)
        val started = json.parseToJsonElement(startResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val code = started["code"]!!.jsonPrimitive.content
        val approvalToken = started["approvalToken"]!!.jsonPrimitive.content

        val approveResp = client.post("/api/v4/auth/pair/approve") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$code","profileId":"kids"}""")
        }
        assertEquals(HttpStatusCode.OK, approveResp.status)

        val pollResp = client.post("/api/v4/auth/pair/poll") {
            contentType(ContentType.Application.Json)
            setBody("""{"approvalToken":"$approvalToken"}""")
        }
        assertEquals(HttpStatusCode.OK, pollResp.status)
        val deviceToken = json.parseToJsonElement(pollResp.bodyAsText()).jsonObject["data"]!!.jsonObject["deviceToken"]!!.jsonPrimitive.content

        val allowedKids = client.get("/api/v4/watchlist?profileId=kids") {
            header("X-Device-Token", deviceToken)
        }
        assertEquals(HttpStatusCode.OK, allowedKids.status)

        val rejectedDefault = client.get("/api/v4/watchlist?profileId=default") {
            header("X-Device-Token", deviceToken)
        }
        assertEquals(HttpStatusCode.Forbidden, rejectedDefault.status)
        assertTrue(rejectedDefault.bodyAsText().contains("DEVICE_PROFILE_MISMATCH"))
    }

    @Test
    fun `tv pairing can be revoked before approval and polling stays blocked`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-tv-pairing-revoke")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(
                enableConsumerAuth = true,
                enableTvPairing = true
            ),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        val startResp = client.post("/api/v4/auth/pair/start") {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceName":"Hallway TV"}""")
        }
        assertEquals(HttpStatusCode.OK, startResp.status)
        val started = json.parseToJsonElement(startResp.bodyAsText()).jsonObject["data"]!!.jsonObject
        val pairingId = started["pairingId"]!!.jsonPrimitive.content
        val approvalToken = started["approvalToken"]!!.jsonPrimitive.content

        val revokeResp = client.post("/api/v4/auth/pair/revoke") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"id":"$pairingId"}""")
        }
        assertEquals(HttpStatusCode.OK, revokeResp.status)

        val pollResp = client.post("/api/v4/auth/pair/poll") {
            contentType(ContentType.Application.Json)
            setBody("""{"approvalToken":"$approvalToken"}""")
        }
        assertEquals(HttpStatusCode.TooManyRequests, pollResp.status)
        assertTrue(pollResp.bodyAsText().contains("REVOKED"))
    }

    @Test
    fun `tv pairing approval rejects repeated invalid code guesses with rate limit`() = testApplication {
        val dir = tempFolder.newFolder("hub-v4-tv-pairing-limits")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            tmdbReadToken = "test-read-token",
            featureFlags = com.lagradost.cloudstream.tizen.config.FeatureFlags(
                enableConsumerAuth = true,
                enableTvPairing = true
            ),
            adminSecret = adminSecret
        ).ensureDirectories()
        val services = createTizenHubServices(cfg)
        application {
            configureTizenHubModule(services, installStaticFiles = false)
        }

        repeat(7) {
            val invalid = client.post("/api/v4/auth/pair/approve") {
                withAdminAuth()
                contentType(ContentType.Application.Json)
                setBody("""{"code":"999999"}""")
            }
            assertEquals(HttpStatusCode.NotFound, invalid.status)
        }

        val limited = client.post("/api/v4/auth/pair/approve") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"code":"999999"}""")
        }
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertTrue(limited.bodyAsText().contains("PAIRING_RATE_LIMITED"))
    }
}
