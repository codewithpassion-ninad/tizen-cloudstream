package com.lagradost.cloudstream.tizen.m2

import com.lagradost.cloudstream.tizen.api.JellyfinConfigPayload
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.SourceRankingResult
import com.lagradost.cloudstream.tizen.providers.CatalogPage
import com.lagradost.cloudstream.tizen.providers.DrmType
import com.lagradost.cloudstream.tizen.providers.JellyfinProvider
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.MediaDetails
import com.lagradost.cloudstream.tizen.providers.MediaProvider
import com.lagradost.cloudstream.tizen.providers.MediaResult
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlaybackSource
import com.lagradost.cloudstream.tizen.providers.ProviderCapabilities
import com.lagradost.cloudstream.tizen.providers.ProviderKind
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.providers.SourceProvenance
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class JellyfinProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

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
    fun `JellyfinProvider handles catalog, search, series episodes, playback resolution, and SSRF allowlist`() = runTest {
        val dnsLookup: (String) -> List<InetAddress> = { host ->
            when (host) {
                "jellyfin.lan" -> listOf(ip(192, 168, 1, 50))
                "evil.lan" -> listOf(ip(192, 168, 1, 99))
                else -> emptyList()
            }
        }
        val validator = SsrfValidator(
            dnsLookup = dnsLookup,
            allowlistedLocalHosts = { setOf("jellyfin.lan") }
        )

        val client = mockOkHttpClient { req ->
            assertEquals("jf-secret-key", req.header("X-Emby-Token"))
            val url = req.url.toString()
            when {
                url.contains("/Users/u1/Items/movie-1") -> 200 to """
                    {
                      "Id": "movie-1",
                      "Name": "Big Buck Bunny",
                      "Type": "Movie",
                      "ProductionYear": 2008,
                      "Overview": "Personal library copy.",
                      "Genres": ["Animation"],
                      "RunTimeTicks": 5960000000,
                      "ImageTags": { "Primary": "tag1" },
                      "BackdropImageTags": ["btag1"]
                    }
                """.trimIndent()
                url.contains("/Users/u1/Items/series-1") -> 200 to """
                    {
                      "Id": "series-1",
                      "Name": "Cosmos",
                      "Type": "Series",
                      "ProductionYear": 2014,
                      "Overview": "Space documentary.",
                      "ImageTags": { "Primary": "stag1" }
                    }
                """.trimIndent()
                url.contains("/Shows/series-1/Episodes") -> 200 to """
                    {
                      "Items": [
                        {
                          "Id": "ep-1",
                          "Name": "Standing Up in the Milky Way",
                          "ParentIndexNumber": 1,
                          "IndexNumber": 1,
                          "RunTimeTicks": 26400000000,
                          "ImageTags": { "Primary": "ep1tag" }
                        }
                      ]
                    }
                """.trimIndent()
                url.contains("/Users/u1/Items") && url.contains("SearchTerm=Cosmos") -> 200 to """
                    {
                      "Items": [
                        {
                          "Id": "series-1",
                          "Name": "Cosmos",
                          "Type": "Series",
                          "ProductionYear": 2014,
                          "ImageTags": { "Primary": "stag1" }
                        }
                      ],
                      "TotalRecordCount": 1
                    }
                """.trimIndent()
                url.contains("/Users/u1/Items") -> 200 to """
                    {
                      "Items": [
                        {
                          "Id": "movie-1",
                          "Name": "Big Buck Bunny",
                          "Type": "Movie",
                          "ProductionYear": 2008,
                          "RunTimeTicks": 5960000000,
                          "ImageTags": { "Primary": "tag1" }
                        }
                      ],
                      "TotalRecordCount": 1
                    }
                """.trimIndent()
                url.contains("/Items/movie-1/PlaybackInfo") -> 200 to """
                    {
                      "MediaSources": [
                        {
                          "Id": "ms-1",
                          "Container": "mkv",
                          "SupportsDirectPlay": true,
                          "SupportsDirectStream": true,
                          "Bitrate": 8500000,
                          "MediaStreams": [
                            { "Type": "Video", "Codec": "h264", "Width": 1920, "Height": 1080, "BitRate": 8000000 },
                            { "Type": "Audio", "Index": 1, "Language": "eng", "DisplayTitle": "English DTS", "Codec": "dts", "Channels": 6 },
                            { "Type": "Audio", "Index": 2, "Language": "eng", "DisplayTitle": "English AAC", "Codec": "aac", "Channels": 2 },
                            { "Type": "Subtitle", "Index": 3, "Language": "eng", "DisplayTitle": "English SRT", "Codec": "srt" }
                          ]
                        }
                      ]
                    }
                """.trimIndent()
                url.contains("/System/Info/Public") -> 200 to """
                    { "ServerName": "HomeNAS", "Version": "10.9.11" }
                """.trimIndent()
                else -> 404 to "{}"
            }
        }

        val provider = JellyfinProvider(
            config = JellyfinConfigPayload(
                serverUrl = "http://jellyfin.lan:8096",
                apiKey = "jf-secret-key",
                userId = "u1"
            ),
            okHttpClient = client,
            ssrfValidator = validator
        )

        val catalog = provider.getCatalog("featured", 1)
        assertEquals(1, catalog.items.size)
        assertEquals("jellyfin:movie-1", catalog.items[0].canonicalId)

        val search = provider.search("Cosmos")
        assertEquals(1, search.size)
        assertEquals(MediaType.SERIES, search[0].mediaType)

        val seriesDetails = provider.loadDetails("series-1")
        assertEquals(1, seriesDetails.episodes.size)
        assertEquals("ep-1", seriesDetails.episodes[0].id)

        val sources = provider.resolve("movie-1", PlaybackContext())
        assertEquals(1, sources.size)
        val src = sources[0]
        assertEquals(MediaContainer.MKV, src.container)
        assertEquals("h264", src.videoCodec)
        assertEquals(2, src.audioTracks.size)
        assertEquals(1, src.subtitles.size)
        assertEquals("srt", src.subtitles[0].format)
        assertEquals("jf-secret-key", src.headers["X-Emby-Token"])
        assertTrue(src.provenance.isPersonalLibrary)

        assertTrue(provider.healthCheck().contains("HomeNAS"))

        // Non-allowlisted private LAN host is blocked by SsrfValidator
        val blockedProvider = JellyfinProvider(
            config = JellyfinConfigPayload(
                serverUrl = "http://evil.lan:8096",
                apiKey = "k",
                userId = "u1"
            ),
            okHttpClient = client,
            ssrfValidator = validator
        )
        assertFailsWith<SsrfException> {
            blockedProvider.getCatalog("featured", 1)
        }
    }

    @Test
    fun `ProviderManager dynamically updates Jellyfin SSRF allowlist, isolates dispatchers, deduplicates search, and resets breakers`() = runTest {
        val dir = tempFolder.newFolder("pm-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "pm.db"),
            artworkCacheDir = File(dir, "artwork")
        ).ensureDirectories()
        val crypto = CryptoService(config)
        val db = DatabaseManager(config)
        db.initialize(crypto)
        val repos = Repositories(db, crypto, config)

        val allowlistRef = AtomicReference<Set<String>>(emptySet())
        val validator = SsrfValidator(
            dnsLookup = { host ->
                when (host) {
                    "nas.local" -> listOf(ip(192, 168, 1, 77))
                    "other-lan.local" -> listOf(ip(192, 168, 1, 88))
                    else -> listOf(ip(93, 184, 216, 34))
                }
            },
            allowlistedLocalHosts = { allowlistRef.get() }
        )

        val mockClient = mockOkHttpClient { req ->
            val url = req.url.toString()
            when {
                url.contains("/Users/u1/Items") -> 200 to """
                    {
                      "Items": [
                        {
                          "Id": "jf-bbb",
                          "Name": "Big Buck Bunny",
                          "Type": "Movie",
                          "ProductionYear": 2008,
                          "ImageTags": { "Primary": "t1" }
                        }
                      ],
                      "TotalRecordCount": 1
                    }
                """.trimIndent()
                url.contains("/Items/jf-bbb/PlaybackInfo") -> 200 to """
                    {
                      "MediaSources": [
                        {
                          "Id": "jf-ms-1",
                          "Container": "mp4",
                          "SupportsDirectPlay": true,
                          "MediaStreams": [
                            { "Type": "Video", "Codec": "h264", "Width": 1920, "Height": 1080 },
                            { "Type": "Audio", "Index": 1, "Language": "en", "Codec": "aac" }
                          ]
                        }
                      ]
                    }
                """.trimIndent()
                url.contains("/System/Info/Public") -> 200 to """{"ServerName":"NasJF","Version":"10.9"}"""
                else -> 404 to "{}"
            }
        }

        val manager = ProviderManager(
            config = config,
            repositories = repos,
            ssrfValidator = validator,
            okHttpClient = mockClient,
            openSourcesFactory = { client, valdr ->
                com.lagradost.cloudstream.tizen.providers.OpenSourcesProvider(
                    okHttpClient = client,
                    ssrfValidator = valdr,
                    enableInternetArchive = false
                )
            },
            failureThreshold = 2,
            onAllowlistedHostsChanged = { allowlistRef.set(it) }
        )

        // Initially no Jellyfin configured -> allowlist empty
        assertTrue(manager.currentAllowlistedLocalHosts().isEmpty())
        assertFailsWith<SsrfException> { validator.validate("http://nas.local:8096/Items") }

        // Save encrypted Jellyfin config & reload
        repos.providers.upsertProviderConfig(
            id = "jellyfin",
            adapterType = "jellyfin",
            name = "Home Jellyfin",
            configJson = json.encodeToString(
                JellyfinConfigPayload(
                    serverUrl = "http://nas.local:8096",
                    apiKey = "secret-jf-key",
                    userId = "u1"
                )
            ),
            enabled = true
        )
        val reloaded = manager.reloadProvider("jellyfin")
        assertNotNull(reloaded)
        assertTrue(reloaded.enabled)

        // Allowlist now includes ONLY nas.local, NOT other-lan.local
        assertEquals(setOf("nas.local"), manager.currentAllowlistedLocalHosts())
        validator.validate("http://nas.local:8096/Items")
        assertFailsWith<SsrfException> { validator.validate("http://other-lan.local:8096/Items") }

        // Deduplicated search: Big Buck Bunny exists in both Jellyfin (PERSONAL_LIBRARY) and OpenSources (OPEN_SOURCE);
        // Personal library must win deduplication by (title, year)
        val searchResults = manager.search("Big Buck Bunny")
        assertEquals(1, searchResults.size)
        assertEquals("jellyfin:jf-bbb", searchResults[0].canonicalId)

        // Canonical ID routing & SourceRanker
        val ranked = manager.resolveRanked("jellyfin:jf-bbb", PlaybackContext())
        assertTrue(ranked is SourceRankingResult.Playable)
        assertEquals(MediaContainer.MP4, ranked.selected.container)

        val openDetails = manager.loadDetails("opensources:sintel")
        assertEquals("Sintel", openDetails.title)

        // Register a failing provider to verify isolated failure doesn't break OpenSources/Jellyfin
        val failingProvider = object : MediaProvider {
            override val id = "flaky"
            override val name = "Flaky"
            override val version = "1.0"
            override val kind = ProviderKind.STREMIO_ADDON
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int): CatalogPage = throw IOException("Down")
            override suspend fun search(query: String, page: Int): List<MediaResult> {
                delay(10)
                throw IOException("Flaky search failed")
            }
            override suspend fun loadDetails(mediaId: String): MediaDetails = throw IOException("Down")
            override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> = emptyList()
        }
        manager.registerProvider(failingProvider, enabled = true)

        // Search still succeeds from healthy providers while flaky fails twice -> opens circuit
        val res1 = manager.search("Sintel")
        assertTrue(res1.any { it.canonicalId == "opensources:sintel" })
        val res2 = manager.search("Sintel")
        assertTrue(res2.any { it.canonicalId == "opensources:sintel" })

        val flakyStatus = manager.listStatuses().first { it.id == "flaky" }
        assertEquals("CIRCUIT_OPEN", flakyStatus.healthStatus)

        // Reset circuit breaker restores HEALTHY
        val afterReset = manager.resetCircuitBreaker("flaky")
        assertEquals("HEALTHY", afterReset?.healthStatus)
        assertEquals(0, afterReset?.failureCount)

        // testProvider checks live provider
        val jfTest = manager.testProvider("jellyfin")
        assertTrue(jfTest.ok)
        assertTrue(jfTest.message.contains("NasJF"))
    }
}
