package com.lagradost.cloudstream.tizen.m3

import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.api.SubtitleCueDto
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.playback.HlsAnalyser
import com.lagradost.cloudstream.tizen.playback.HlsRejectionException
import com.lagradost.cloudstream.tizen.playback.SubtitleNormalizer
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
import com.lagradost.cloudstream.tizen.providers.SourceProvenance
import com.lagradost.cloudstream.tizen.providers.SubtitleSource
import com.lagradost.cloudstream.tizen.security.CryptoService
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
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AdversarialGatewayAndHlsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private lateinit var mockServer: HttpServer
    private var mockPort: Int = 0
    private val mockPublicIp: InetAddress = InetAddress.getByAddress(
        "cdn.public.test",
        byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())
    )
    private val mp4Bytes = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(StandardCharsets.US_ASCII)

    @Before
    fun startServer() {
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

        mockServer.createContext("/sub.vtt") { exchange ->
            val vtt = """
                WEBVTT

                00:00:01.000 --> 00:00:03.000
                <img src=x onerror=alert(1)>Safe line
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/vtt; charset=utf-8")
            exchange.sendResponseHeaders(200, vtt.size.toLong())
            exchange.responseBody.use { it.write(vtt) }
        }

        mockServer.start()
    }

    @After
    fun stopServer() {
        mockServer.stop(0)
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

    @Test
    fun `HlsAnalyser rejects case-insensitive LL-HLS tags, resolves dot-dot query URIs, and rewrites exact URI attribute`() {
        val crypto = CryptoService(ByteArray(32) { (it + 3).toByte() })
        val analyser = HlsAnalyser(crypto)

        val lowercasePart = """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #ext-x-part:DURATION=0.5,URI="part1.m4s"
        """.trimIndent()
        assertEquals(
            "LL_HLS_UNSUPPORTED",
            assertFailsWith<HlsRejectionException> {
                analyser.validate(lowercasePart, "https://cdn.example.com/live/master.m3u8")
            }.code
        )

        val mixedPreloadHint = """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #Ext-X-Preload-Hint:TYPE=PART,URI="part2.m4s"
        """.trimIndent()
        assertEquals(
            "LL_HLS_UNSUPPORTED",
            assertFailsWith<HlsRejectionException> {
                analyser.validate(mixedPreloadHint, "https://cdn.example.com/live/master.m3u8")
            }.code
        )

        val widevineName = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="https://drm.example.com/key",KEYFORMAT="com.widevine.alpha"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        assertEquals(
            "UNSUPPORTED_DRM",
            assertFailsWith<HlsRejectionException> {
                analyser.validate(widevineName, "https://cdn.example.com/vod/list.m3u8")
            }.code
        )

        val relativeQueryManifest = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="../keys/vod.key?sig=abc&exp=999"
            #EXTINF:6.0,
            ../segments/seg1.ts?token=seg_tok
        """.trimIndent()
        val rewritten = analyser.analyseAndRewrite(
            manifestText = relativeQueryManifest,
            baseUrl = "https://cdn.example.com/v1/1080p/index.m3u8?ignored=1",
            sessionToken = "sess1",
            tokenHash = "hash1"
        )
        val keyRef = Regex("""/gateway/sess1/hls/key\?ref=([A-Za-z0-9_-]+)""")
            .find(rewritten.rewrittenManifest)!!.groupValues[1]
        val segRef = Regex("""/gateway/sess1/hls/seg\?ref=([A-Za-z0-9_-]+)""")
            .find(rewritten.rewrittenManifest)!!.groupValues[1]
        assertEquals("https://cdn.example.com/v1/keys/vod.key?sig=abc&exp=999", analyser.decryptAndVerifyRef(keyRef, "hash1"))
        assertEquals("https://cdn.example.com/v1/segments/seg1.ts?token=seg_tok", analyser.decryptAndVerifyRef(segRef, "hash1"))

        // Regression: attribute ending in URI before URI="..." must not prevent rewriting URI="..."
        val prefixedAttrManifest = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,X-KEY-URI="https://decoy.example.com/d",URI="https://secret-upstream.example.com/real.key"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        val prefixedResult = analyser.analyseAndRewrite(
            manifestText = prefixedAttrManifest,
            baseUrl = "https://cdn.example.com/vod/index.m3u8",
            sessionToken = "sess2",
            tokenHash = "hash2"
        )
        assertFalse(
            prefixedResult.rewrittenManifest.contains("secret-upstream.example.com"),
            "Real URI attribute leaked unrewritten: ${prefixedResult.rewrittenManifest}"
        )
    }

    @Test
    fun `SubtitleNormalizer strips XSS tags and converts ASS overrides and line breaks`() {
        val normalizer = SubtitleNormalizer()
        val ass = """
            [Script Info]
            Title: XSS & Overrides

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:04.00,Default,,0,0,0,,{\pos(10,10)}Hello\NWorld <img src=x onerror=alert(1)>
        """.trimIndent()
        val cues = normalizer.normalize(ass, "ass")
        assertEquals(1, cues.size)
        assertEquals("Hello\nWorld", cues[0].text)
    }

    @Test
    fun `Gateway supports bytes=0-0 and open-ended Range 206 and rejects expired tokens with 401`() = testApplication {
        val dataDir = tempFolder.newFolder("gw-adv-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dataDir,
            dbPath = File(dataDir, "gw.db"),
            artworkCacheDir = File(dataDir, "artwork"),
            sessionTtlMs = 2_000L
        ).ensureDirectories()

        val httpClient = testOkHttpClient()
        val validator = SsrfValidator(
            dnsLookup = { host ->
                if (host.equals("cdn.public.test", ignoreCase = true)) listOf(mockPublicIp)
                else InetAddress.getAllByName(host).toList()
            }
        )
        val services = createTizenHubServices(config = config, okHttpClient = httpClient, ssrfValidator = validator)
        val baseUrl = "http://cdn.public.test:$mockPort"
        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "advcdn"
            override val name = "AdvCDN"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, true, true)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "T", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                PlaybackSource(
                    sourceId = "s1",
                    providerId = "advcdn",
                    url = "$baseUrl/video.mp4",
                    container = MediaContainer.MP4,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    width = 1920,
                    height = 1080,
                    bitrateBps = 4_000_000L,
                    drm = DrmType.NONE,
                    subtitles = listOf(SubtitleSource("en", "en", "English", "$baseUrl/sub.vtt", "vtt")),
                    audioTracks = listOf(AudioTrack("0", "en", "English", "aac", 2)),
                    provenance = SourceProvenance("advcdn", "AdvCDN", "s1")
                )
            )
        }, enabled = true)

        application {
            configureTizenHubModule(services = services, installStaticFiles = false, gatewayOkHttpClient = httpClient)
        }

        val resolved = json.decodeFromString<PlaybackResolveResponse>(
            client.post("/api/v2/playback/resolve") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(PlaybackResolveRequest(providerId = "advcdn", mediaId = "m1")))
            }.bodyAsText()
        )
        val token = assertNotNull(resolved.sessionToken)

        // bytes=0-0 -> 1 byte
        val r0 = client.get("/gateway/$token/master") {
            header(HttpHeaders.Range, "bytes=0-0")
        }
        assertEquals(HttpStatusCode.PartialContent, r0.status)
        assertEquals("bytes 0-0/${mp4Bytes.size}", r0.headers[HttpHeaders.ContentRange])
        assertEquals("1", r0.headers[HttpHeaders.ContentLength])
        assertContentEquals(mp4Bytes.copyOfRange(0, 1), r0.bodyAsBytes())

        // bytes=30- -> tail 6 bytes
        val rTail = client.get("/gateway/$token/master") {
            header(HttpHeaders.Range, "bytes=30-")
        }
        assertEquals(HttpStatusCode.PartialContent, rTail.status)
        assertEquals("bytes 30-35/${mp4Bytes.size}", rTail.headers[HttpHeaders.ContentRange])
        assertEquals("6", rTail.headers[HttpHeaders.ContentLength])
        assertContentEquals(mp4Bytes.copyOfRange(30, 36), rTail.bodyAsBytes())

        // Subtitle endpoint returns sanitized cues
        val subUrl = assertNotNull(resolved.subtitles.firstOrNull()?.cueUrl)
        val subResp = client.get(subUrl)
        assertEquals(HttpStatusCode.OK, subResp.status)
        val cues = json.decodeFromString<List<SubtitleCueDto>>(subResp.bodyAsText())
        assertEquals("Safe line", cues.first().text)

        // Force session expiry in SQLite and verify 401 on both gateway and subtitles
        val tokenHash = services.crypto.sha256Hex(token)
        services.db.withTransaction { conn ->
            conn.prepareStatement("UPDATE playback_sessions SET expires_at = 1 WHERE token_hash = ?").use { ps ->
                ps.setString(1, tokenHash)
                ps.executeUpdate()
            }
        }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/gateway/$token/master").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(subUrl).status)
    }
}
