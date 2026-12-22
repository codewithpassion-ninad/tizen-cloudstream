package com.lagradost.cloudstream.tizen.m3

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.HomeResponseDto
import com.lagradost.cloudstream.tizen.api.PlaybackCloseRequest
import com.lagradost.cloudstream.tizen.api.PlaybackCloseResponse
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.api.SearchResponseDto
import com.lagradost.cloudstream.tizen.api.SubtitleCueDto
import com.lagradost.cloudstream.tizen.api.TitleDetailsDto
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.providers.AudioTrack
import com.lagradost.cloudstream.tizen.providers.CatalogCategory
import com.lagradost.cloudstream.tizen.providers.CatalogPage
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
import com.lagradost.cloudstream.tizen.providers.SourceMetadataConfidence
import com.lagradost.cloudstream.tizen.providers.SourceProvenance
import com.lagradost.cloudstream.tizen.providers.SubtitleSource
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.sun.net.httpserver.HttpServer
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
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import javax.net.SocketFactory
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackAndGatewayIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private lateinit var mockServer: HttpServer
    private var mockPort: Int = 0
    private val secretEndpointHit = AtomicBoolean(false)

    private val mockPublicIp: InetAddress = InetAddress.getByAddress(
        "cdn.public.test",
        byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())
    )

    private val mp4Bytes = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(StandardCharsets.US_ASCII)
    private val aesKeyBytes = ByteArray(16) { (it + 1).toByte() }
    private val initMapBytes = "FTYPISOM".toByteArray(StandardCharsets.US_ASCII)
    private val seg1Bytes = "SEGMENT_ONE_PAYLOAD_DATA".toByteArray(StandardCharsets.US_ASCII)
    private val seg2Bytes = "SEGMENT_TWO_PAYLOAD_DATA".toByteArray(StandardCharsets.US_ASCII)
    private val pngArtworkBytes: ByteArray = createTestPng(400, 600)

    @Before
    fun startMockUpstream() {
        secretEndpointHit.set(false)
        mockServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        mockPort = mockServer.address.port

        mockServer.createContext("/video.mp4") { exchange ->
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").trim()
                val parts = spec.split('-', limit = 2)
                val start = parts[0].toIntOrNull() ?: 0
                val requestedEnd = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toIntOrNull()
                    ?: (mp4Bytes.size - 1)
                if (start >= mp4Bytes.size || start < 0 || requestedEnd < start) {
                    exchange.responseHeaders.add("Content-Range", "bytes */${mp4Bytes.size}")
                    exchange.sendResponseHeaders(416, -1)
                    exchange.close()
                    return@createContext
                }
                val end = requestedEnd.coerceAtMost(mp4Bytes.size - 1)
                val slice = mp4Bytes.copyOfRange(start, end + 1)
                exchange.responseHeaders.add("Content-Type", "video/mp4")
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${mp4Bytes.size}")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.responseHeaders.add("Content-Type", "video/mp4")
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.sendResponseHeaders(200, mp4Bytes.size.toLong())
                exchange.responseBody.use { it.write(mp4Bytes) }
            }
        }

        mockServer.createContext("/hls/master.m3u8") { exchange ->
            val body = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=25000000,RESOLUTION=3840x2160,CODECS="av01.0.08M.08,mp4a.40.2"
                4k_av1.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,FRAME-RATE=59.94,CODECS="avc1.640028,mp4a.40.2"
                1080p/media.m3u8
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        mockServer.createContext("/hls/1080p/media.m3u8") { exchange ->
            val body = """
                #EXTM3U
                #EXT-X-VERSION:6
                #EXT-X-TARGETDURATION:6
                #EXT-X-KEY:METHOD=AES-128,URI="../keys/vod.key"
                #EXT-X-MAP:URI="init.mp4"
                #EXTINF:6.0,
                seg1.ts
                #EXTINF:6.0,
                seg2.ts
                #EXT-X-ENDLIST
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        mockServer.createContext("/hls/keys/vod.key") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, aesKeyBytes.size.toLong())
            exchange.responseBody.use { it.write(aesKeyBytes) }
        }

        mockServer.createContext("/hls/1080p/init.mp4") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.sendResponseHeaders(200, initMapBytes.size.toLong())
            exchange.responseBody.use { it.write(initMapBytes) }
        }

        mockServer.createContext("/hls/1080p/seg1.ts") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/mp2t")
            exchange.sendResponseHeaders(200, seg1Bytes.size.toLong())
            exchange.responseBody.use { it.write(seg1Bytes) }
        }

        mockServer.createContext("/hls/1080p/seg2.ts") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/mp2t")
            exchange.sendResponseHeaders(200, seg2Bytes.size.toLong())
            exchange.responseBody.use { it.write(seg2Bytes) }
        }

        mockServer.createContext("/hls/llhls.m3u8") { exchange ->
            val body = """
                #EXTM3U
                #EXT-X-PART-INF:PART-TARGET=0.5
                #EXT-X-PART:DURATION=0.5,URI="part1.m4s"
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        mockServer.createContext("/hls/drm.m3u8") { exchange ->
            val body = """
                #EXTM3U
                #EXT-X-KEY:METHOD=SAMPLE-AES,URI="https://cdn.public.test:$mockPort/hls/keys/vod.key"
                #EXTINF:6.0,
                seg1.ts
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        mockServer.createContext("/sub.srt") { exchange ->
            val srt = """
                1
                00:00:01,000 --> 00:00:03,500
                <b>Mock</b> HTTP subtitle
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/x-subrip; charset=utf-8")
            exchange.sendResponseHeaders(200, srt.size.toLong())
            exchange.responseBody.use { it.write(srt) }
        }

        mockServer.createContext("/poster.png") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, pngArtworkBytes.size.toLong())
            exchange.responseBody.use { it.write(pngArtworkBytes) }
        }

        mockServer.createContext("/redirect-metadata") { exchange ->
            exchange.responseHeaders.add("Location", "http://169.254.169.254/latest/meta-data/")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }

        mockServer.createContext("/redirect-loopback") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$mockPort/secret")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }

        mockServer.createContext("/secret") { exchange ->
            secretEndpointHit.set(true)
            val bytes = "SECRET".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        mockServer.start()
    }

    @After
    fun stopMockUpstream() {
        mockServer.stop(0)
    }

    private fun testSsrfValidator(): SsrfValidator {
        return SsrfValidator(
            dnsLookup = { host ->
                when (host.lowercase()) {
                    "cdn.public.test",
                    "commondatastorage.googleapis.com" -> listOf(mockPublicIp)
                    else -> InetAddress.getAllByName(host).toList()
                }
            }
        )
    }

    private fun testOkHttpClient(): OkHttpClient {
        val redirectingFactory = object : SocketFactory() {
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
            .socketFactory(redirectingFactory)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private fun withHubApp(
        extraProviders: List<MediaProvider> = emptyList(),
        block: suspend ApplicationTestBuilder.(com.lagradost.cloudstream.tizen.TizenHubServices) -> Unit
    ) = testApplication {
        val dataDir = tempFolder.newFolder("hub-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dataDir,
            dbPath = File(dataDir, "hub.db"),
            artworkCacheDir = File(dataDir, "artwork-cache")
        ).ensureDirectories()

        val httpClient = testOkHttpClient()
        val validator = testSsrfValidator()
        val services = createTizenHubServices(
            config = config,
            okHttpClient = httpClient,
            ssrfValidator = validator
        )
        extraProviders.forEach { services.providerManager.registerProvider(it, enabled = true) }

        application {
            configureTizenHubModule(
                services = services,
                installStaticFiles = false,
                gatewayOkHttpClient = httpClient
            )
        }
        block(services)
    }

    private fun mockProvider(
        id: String = "mockcdn",
        sourcesByMedia: Map<String, List<PlaybackSource>>
    ): MediaProvider {
        val baseUrl = "http://cdn.public.test:$mockPort"
        return object : MediaProvider {
            override val id: String = id
            override val name: String = "MockCDN"
            override val version: String = "1.0"
            override val kind: ProviderKind = ProviderKind.OFFICIAL_API
            override val capabilities: ProviderCapabilities = ProviderCapabilities(true, true, true, true)

            override suspend fun listCatalogCategories(): List<CatalogCategory> =
                listOf(CatalogCategory("featured", "Mock Featured"))

            override suspend fun getCatalog(category: String, page: Int): CatalogPage {
                val items = sourcesByMedia.keys.map { mId ->
                    MediaResult(
                        providerId = id,
                        mediaId = mId,
                        title = "Title $mId",
                        mediaType = MediaType.MOVIE,
                        year = 2024,
                        posterUrl = "$baseUrl/poster.png"
                    )
                }
                return CatalogPage(category, page, items, hasNext = false)
            }

            override suspend fun search(query: String, page: Int): List<MediaResult> =
                getCatalog("featured", page).items.filter { it.title.contains(query, ignoreCase = true) }

            override suspend fun loadDetails(mediaId: String): MediaDetails = MediaDetails(
                providerId = id,
                mediaId = mediaId,
                title = "Title $mediaId",
                mediaType = MediaType.MOVIE,
                year = 2024,
                posterUrl = "$baseUrl/poster.png"
            )

            override suspend fun resolve(mediaId: String, context: PlaybackContext): List<PlaybackSource> =
                sourcesByMedia[mediaId] ?: emptyList()
        }
    }

    private fun source(
        id: String,
        url: String,
        container: MediaContainer,
        drm: DrmType = DrmType.NONE,
        subtitles: List<SubtitleSource> = emptyList()
    ) = PlaybackSource(
        sourceId = id,
        providerId = "mockcdn",
        url = url,
        container = container,
        videoCodec = "h264",
        audioCodec = "aac",
        width = 1920,
        height = 1080,
        bitrateBps = 5_000_000L,
        drm = drm,
        subtitles = subtitles,
        audioTracks = listOf(AudioTrack("0", "en", "English", "aac", 2)),
        provenance = SourceProvenance("mockcdn", "MockCDN", id)
    )

    @Test
    fun `discovery endpoints never leak raw upstream URLs and artwork endpoint resizes and caches`() = withHubApp(
        extraProviders = listOf(
            mockProvider(
                sourcesByMedia = mapOf(
                    "demo1" to listOf(
                        source("s1", "http://cdn.public.test:$mockPort/video.mp4", MediaContainer.MP4)
                    )
                )
            )
        )
    ) { services ->
        val homeBody = client.get("/api/v2/home").bodyAsText()
        assertFalse(homeBody.contains("cdn.public.test"))
        assertFalse(homeBody.contains("commondatastorage.googleapis.com"))
        assertFalse(homeBody.contains("peach.blender.org"))
        assertFalse(homeBody.contains("?url="))

        val home = json.decodeFromString<HomeResponseDto>(homeBody)
        assertNotNull(home.hero)
        val mockCard = home.sections.flatMap { it.items }.first { it.providerId == "mockcdn" }
        assertNotNull(mockCard.posterArtworkToken)
        assertTrue(mockCard.posterArtworkUrl!!.startsWith("/api/v2/artwork/"))

        val searchBody = client.get("/api/v2/search?q=Bunny").bodyAsText()
        assertFalse(searchBody.contains("commondatastorage.googleapis.com"))
        val search = json.decodeFromString<SearchResponseDto>(searchBody)
        assertTrue(search.items.any { it.canonicalId == "opensources:bbb" })

        val detailsBody = client.get("/api/v2/title/opensources:bbb").bodyAsText()
        assertFalse(detailsBody.contains("commondatastorage.googleapis.com"))
        assertFalse(detailsBody.contains("peach.blender.org"))
        val details = json.decodeFromString<TitleDetailsDto>(detailsBody)
        assertEquals("Big Buck Bunny", details.title)

        // Fetch & resize artwork via opaque token
        val artResp = client.get("/api/v2/artwork/${mockCard.posterArtworkToken}?w=120")
        assertEquals(HttpStatusCode.OK, artResp.status)
        assertTrue(artResp.headers[HttpHeaders.CacheControl]?.contains("max-age=86400") == true)
        assertTrue(artResp.contentType()?.match(ContentType.Image.Any) == true)
        val resizedImage = ImageIO.read(artResp.bodyAsBytes().inputStream())
        assertEquals(120, resizedImage.width)

        // Legacy unsafe endpoints must return 410 Gone
        assertEquals(HttpStatusCode.Gone, client.get("/api/proxy?url=http://127.0.0.1").status)
        assertEquals(HttpStatusCode.Gone, client.get("/api/image?url=http://127.0.0.1").status)
        assertEquals(HttpStatusCode.Gone, client.get("/api/links?data=foo").status)
    }

    @Test
    fun `progressive MP4 gateway returns 206 Partial Content, 416 out-of-range, and 401 after playback close`() = withHubApp(
        extraProviders = listOf(
            mockProvider(
                sourcesByMedia = mapOf(
                    "mp4movie" to listOf(
                        source(
                            "mp4-1080",
                            "http://cdn.public.test:$mockPort/video.mp4",
                            MediaContainer.MP4,
                            subtitles = listOf(
                                SubtitleSource(
                                    trackId = "en-srt",
                                    lang = "en",
                                    label = "English SRT",
                                    url = "http://cdn.public.test:$mockPort/sub.srt",
                                    format = "srt"
                                )
                            )
                        )
                    )
                )
            )
        )
    ) { services ->
        val resolveResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "mp4movie")))
        }
        assertEquals(HttpStatusCode.OK, resolveResp.status)
        val resolved = json.decodeFromString<PlaybackResolveResponse>(resolveResp.bodyAsText())
        assertEquals("OK", resolved.status)
        assertNotNull(resolved.playbackSessionId)
        val token = assertNotNull(resolved.sessionToken)
        assertEquals("/gateway/$token/master", resolved.streamUrl)

        // Verify DB stores hashed token & encrypted source_json
        val dbRow = services.repositories.playbackSessions.findValidByToken(token)
        assertNotNull(dbRow)
        assertFalse(dbRow.tokenHash == token)
        val rawEncryptedJson = services.db.withConnection { conn ->
            conn.prepareStatement("SELECT source_json FROM playback_sessions WHERE token_hash = ?").use { ps ->
                ps.setString(1, dbRow.tokenHash)
                ps.executeQuery().use { rs -> rs.next(); rs.getString("source_json") }
            }
        }
        assertTrue(rawEncryptedJson.startsWith("v1:"))
        assertFalse(rawEncryptedJson.contains("cdn.public.test"))

        // HTTP Range 206 Partial Content
        val rangeResp = client.get(resolved.streamUrl!!) {
            header(HttpHeaders.Range, "bytes=0-9")
        }
        assertEquals(HttpStatusCode.PartialContent, rangeResp.status)
        assertEquals(resolved.playbackSessionId, rangeResp.headers["X-Playback-Session-Id"])
        assertEquals("bytes 0-9/${mp4Bytes.size}", rangeResp.headers[HttpHeaders.ContentRange])
        assertEquals("bytes", rangeResp.headers[HttpHeaders.AcceptRanges])
        assertEquals("10", rangeResp.headers[HttpHeaders.ContentLength])
        assertContentEquals(mp4Bytes.copyOfRange(0, 10), rangeResp.bodyAsBytes())

        // Out-of-bounds Range -> 416
        val invalidRangeResp = client.get(resolved.streamUrl!!) {
            header(HttpHeaders.Range, "bytes=999999-")
        }
        assertEquals(HttpStatusCode.RequestedRangeNotSatisfiable, invalidRangeResp.status)

        // Subtitle JSON cues normalized from HTTP SRT
        val subCueUrl = assertNotNull(resolved.subtitles.firstOrNull()?.cueUrl)
        val subResp = client.get(subCueUrl)
        assertEquals(HttpStatusCode.OK, subResp.status)
        assertEquals(resolved.playbackSessionId, subResp.headers["X-Playback-Session-Id"])
        val cues = json.decodeFromString<List<SubtitleCueDto>>(subResp.bodyAsText())
        assertEquals(1, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals(3500L, cues[0].endMs)
        assertEquals("Mock HTTP subtitle", cues[0].text)

        // Close session -> subsequent gateway & subtitle calls must return 401
        val closeResp = client.post("/api/v2/playback/close") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackCloseRequest(token)))
        }
        assertEquals(HttpStatusCode.OK, closeResp.status)
        assertTrue(json.decodeFromString<PlaybackCloseResponse>(closeResp.bodyAsText()).closed)

        assertEquals(HttpStatusCode.Unauthorized, client.get(resolved.streamUrl!!).status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(subCueUrl).status)
    }

    @Test
    fun `subtitle endpoint rejects unsupported bitmap subtitle formats with 422`() = withHubApp(
        extraProviders = listOf(
            mockProvider(
                sourcesByMedia = mapOf(
                    "bitmapsubs" to listOf(
                        source(
                            "mp4-bitmap-subs",
                            "http://cdn.public.test:$mockPort/video.mp4",
                            MediaContainer.MP4,
                            subtitles = listOf(
                                SubtitleSource(
                                    trackId = "bitmap-sub",
                                    lang = "en",
                                    label = "English PGS",
                                    url = "http://cdn.public.test:$mockPort/sub.srt",
                                    format = "pgs"
                                )
                            )
                        )
                    )
                )
            )
        )
    ) { services ->
        val resolveResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "bitmapsubs")))
        }
        assertEquals(HttpStatusCode.OK, resolveResp.status)
        val resolved = json.decodeFromString<PlaybackResolveResponse>(resolveResp.bodyAsText())
        val subCueUrl = assertNotNull(resolved.subtitles.firstOrNull()?.cueUrl)

        val subResp = client.get(subCueUrl)
        assertEquals(HttpStatusCode.UnprocessableEntity, subResp.status)
        val error = json.decodeFromString<ErrorResponse>(subResp.bodyAsText())
        assertEquals("UNSUPPORTED_SUBTITLE_FORMAT", error.code)
    }

    @Test
    fun `HLS VOD rewriting filters 4K AV1, proxies key-map-segments, and blocks cross-session ref reuse`() = withHubApp(
        extraProviders = listOf(
            mockProvider(
                sourcesByMedia = mapOf(
                    "hls1" to listOf(
                        source("hls-src", "http://cdn.public.test:$mockPort/hls/master.m3u8", MediaContainer.HLS).copy(
                            videoCodec = null,
                            audioCodec = null,
                            width = null,
                            height = null,
                            bitrateBps = null,
                            fps = null,
                            provenance = SourceProvenance(
                                providerId = "mockcdn",
                                providerName = "MockCDN",
                                sourceLabel = "hls-src",
                                metadataConfidence = SourceMetadataConfidence.HEURISTIC_INFERRED
                            )
                        )
                    ),
                    "mp4other" to listOf(
                        source("mp4-other", "http://cdn.public.test:$mockPort/video.mp4", MediaContainer.MP4)
                    )
                )
            )
        )
    ) { services ->
        val res1 = json.decodeFromString<PlaybackResolveResponse>(
            client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "hls1")))
            }.bodyAsText()
        )
        val token1 = assertNotNull(res1.sessionToken)
        assertEquals("MANIFEST_VERIFIED", res1.selectedSource?.metadataConfidence)
        assertEquals(1920, res1.selectedSource?.width)
        assertEquals(1080, res1.selectedSource?.height)
        assertEquals(5_000_000L, res1.selectedSource?.bitrateBps)
        assertEquals("avc1.640028", res1.selectedSource?.videoCodec)
        assertEquals("mp4a.40.2", res1.selectedSource?.audioCodec)

        val persistedAssets = services.repositories.mediaAssets.getAssetsForCanonical("mockcdn:hls1")
        assertEquals(1, persistedAssets.size)
        assertEquals("MANIFEST_VERIFIED", persistedAssets.first().provenance)
        assertEquals("HLS", persistedAssets.first().container)
        assertEquals(1920, persistedAssets.first().width)
        assertEquals(1080, persistedAssets.first().height)
        assertEquals(5_000_000L, persistedAssets.first().bitrateBps)
        assertEquals("avc1.640028", persistedAssets.first().videoCodec)
        assertEquals("mp4a.40.2", persistedAssets.first().audioCodec)

        val masterResp = client.get("/gateway/$token1/master")
        assertEquals(HttpStatusCode.OK, masterResp.status)
        val masterBody = masterResp.bodyAsText()
        assertFalse(masterBody.contains("4k_av1.m3u8"))
        assertFalse(masterBody.contains("1080p/media.m3u8"))
        val playlistPath = Regex("""(/gateway/$token1/hls/playlist\?ref=[A-Za-z0-9_-]+)""")
            .find(masterBody)!!.groupValues[1]

        val mediaResp = client.get(playlistPath)
        assertEquals(HttpStatusCode.OK, mediaResp.status)
        val mediaBody = mediaResp.bodyAsText()

        val keyPath = Regex("""(/gateway/$token1/hls/key\?ref=[A-Za-z0-9_-]+)""").find(mediaBody)!!.groupValues[1]
        val mapPath = Regex("""(/gateway/$token1/hls/map\?ref=[A-Za-z0-9_-]+)""").find(mediaBody)!!.groupValues[1]
        val segPaths = Regex("""(/gateway/$token1/hls/seg\?ref=[A-Za-z0-9_-]+)""")
            .findAll(mediaBody).map { it.groupValues[1] }.toList()
        assertEquals(2, segPaths.size)

        assertContentEquals(aesKeyBytes, client.get(keyPath).bodyAsBytes())
        assertContentEquals(initMapBytes, client.get(mapPath).bodyAsBytes())
        assertContentEquals(seg1Bytes, client.get(segPaths[0]).bodyAsBytes())
        assertContentEquals(seg2Bytes, client.get(segPaths[1]).bodyAsBytes())

        // Cross-session ref reuse with a second valid session must be rejected (403)
        val res2 = json.decodeFromString<PlaybackResolveResponse>(
            client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "mp4other")))
            }.bodyAsText()
        )
        val token2 = assertNotNull(res2.sessionToken)
        val segRefFromSession1 = segPaths[0].substringAfter("?ref=")
        val crossSessionResp = client.get("/gateway/$token2/hls/seg?ref=$segRefFromSession1")
        assertEquals(HttpStatusCode.Forbidden, crossSessionResp.status)
    }

    @Test
    fun `rejects LL-HLS EXT-X-PART, SAMPLE-AES DRM, and respects EXTERNAL_APP_ONLY and fallback`() = withHubApp(
        extraProviders = listOf(
            mockProvider(
                sourcesByMedia = mapOf(
                    "llhls-only" to listOf(
                        source("ll", "http://cdn.public.test:$mockPort/hls/llhls.m3u8", MediaContainer.HLS)
                    ),
                    "drm-only" to listOf(
                        source("drm", "http://cdn.public.test:$mockPort/hls/drm.m3u8", MediaContainer.HLS)
                    ),
                    "llhls-with-fallback" to listOf(
                        source("ll", "http://cdn.public.test:$mockPort/hls/llhls.m3u8", MediaContainer.HLS),
                        source("mp4-ok", "http://cdn.public.test:$mockPort/video.mp4", MediaContainer.MP4)
                    ),
                    "ext-only" to listOf(
                        source("ext", "https://app.example.com/watch/123", MediaContainer.HLS, drm = DrmType.EXTERNAL_APP_ONLY)
                            .copy(externalActionLabel = "Open in External App", externalAppId = "com.example.tv")
                    )
                )
            )
        )
    ) { _ ->
        val llResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "llhls-only")))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, llResp.status)
        assertEquals("LL_HLS_UNSUPPORTED", json.decodeFromString<ErrorResponse>(llResp.bodyAsText()).code)

        val drmResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "drm-only")))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, drmResp.status)
        assertEquals("UNSUPPORTED_DRM", json.decodeFromString<ErrorResponse>(drmResp.bodyAsText()).code)

        // Fallback from LL-HLS to compatible MP4
        val fallbackResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "llhls-with-fallback")))
        }
        assertEquals(HttpStatusCode.OK, fallbackResp.status)
        val fallbackBody = json.decodeFromString<PlaybackResolveResponse>(fallbackResp.bodyAsText())
        assertEquals("mp4-ok", fallbackBody.selectedSource?.sourceId)

        // EXTERNAL_APP_ONLY never creates a gateway session
        val extResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "ext-only")))
        }
        assertEquals(HttpStatusCode.OK, extResp.status)
        val extBody = json.decodeFromString<PlaybackResolveResponse>(extResp.bodyAsText())
        assertEquals("EXTERNAL_APP_ONLY", extBody.status)
        assertEquals("Open in External App", extBody.externalActionLabel)
        assertEquals("com.example.tv", extBody.externalAppId)
        assertNull(extBody.sessionToken)
        assertNull(extBody.streamUrl)
    }

    @Test
    fun `blocks SSRF 3xx redirects to metadata and loopback targets`() = withHubApp(
        extraProviders = listOf(
            mockProvider(
                sourcesByMedia = mapOf(
                    "ssrf-meta" to listOf(
                        source("r1", "http://cdn.public.test:$mockPort/redirect-metadata", MediaContainer.MP4)
                    ),
                    "ssrf-loopback" to listOf(
                        source("r2", "http://cdn.public.test:$mockPort/redirect-loopback", MediaContainer.MP4)
                    )
                )
            )
        )
    ) { _ ->
        val res1 = json.decodeFromString<PlaybackResolveResponse>(
            client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "ssrf-meta")))
            }.bodyAsText()
        )
        val gw1 = client.get(res1.streamUrl!!)
        assertEquals(HttpStatusCode.Forbidden, gw1.status)
        assertEquals("SSRF_BLOCKED", json.decodeFromString<ErrorResponse>(gw1.bodyAsText()).code)

        val res2 = json.decodeFromString<PlaybackResolveResponse>(
            client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mockcdn", mediaId = "ssrf-loopback")))
            }.bodyAsText()
        )
        val gw2 = client.get(res2.streamUrl!!)
        assertEquals(HttpStatusCode.Forbidden, gw2.status)
        assertEquals("SSRF_BLOCKED", json.decodeFromString<ErrorResponse>(gw2.bodyAsText()).code)
        assertFalse(secretEndpointHit.get(), "Gateway must never follow 3xx redirect to loopback /secret")
    }

    @Test
    fun `OpenSources Sintel bundled classpath subtitle endpoint returns JSON cues`() = withHubApp { _ ->
        val resolveResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(canonicalId = "opensources:sintel", mediaId = "sintel")))
        }
        assertEquals(HttpStatusCode.OK, resolveResp.status)
        val resolved = json.decodeFromString<PlaybackResolveResponse>(resolveResp.bodyAsText())
        val cueUrl = assertNotNull(resolved.subtitles.firstOrNull()?.cueUrl)

        val cueResp = client.get(cueUrl)
        assertEquals(HttpStatusCode.OK, cueResp.status)
        val cues = json.decodeFromString<List<SubtitleCueDto>>(cueResp.bodyAsText())
        assertTrue(cues.size >= 5)
        assertTrue(cues.first().text.contains("Sintel"))
    }

    private fun createTestPng(width: Int, height: Int): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x1f, 0x6f, 0xeb)
        g.fillRect(0, 0, width, height)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }
}
