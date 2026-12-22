package com.lagradost.cloudstream.tizen.m3

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.config.FeatureFlags
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.playback.CodecCompatibility
import com.lagradost.cloudstream.tizen.playback.FfmpegPlan
import com.lagradost.cloudstream.tizen.playback.FfmpegProcess
import com.lagradost.cloudstream.tizen.playback.FfmpegProcessor
import com.lagradost.cloudstream.tizen.playback.FfmpegRunner
import com.lagradost.cloudstream.tizen.playback.HlsAnalyser
import com.lagradost.cloudstream.tizen.playback.HlsRejectionException
import com.lagradost.cloudstream.tizen.playback.SourceRanker
import com.lagradost.cloudstream.tizen.playback.SourceRankingResult
import com.lagradost.cloudstream.tizen.providers.AudioTrack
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
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayAndHardwareCompatibilityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private val mockPublicIp: InetAddress = InetAddress.getByAddress(
        "cdn.public.test",
        byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())
    )

    private fun testConfig(
        name: String = "gw-a5",
        featureFlags: FeatureFlags = FeatureFlags()
    ): ServerConfig {
        val dir = tempFolder.newFolder("$name-${System.nanoTime()}")
        return ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "artwork"),
            featureFlags = featureFlags
        ).ensureDirectories()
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

    private fun sampleSource(
        sourceId: String,
        container: MediaContainer = MediaContainer.MP4,
        videoCodec: String? = "h264",
        audioCodec: String? = "aac",
        width: Int? = 1920,
        height: Int? = 1080,
        bitrateBps: Long? = 8_000_000L,
        fps: Int? = 24,
        assetType: String = "FEATURE_FILM",
        videoLevel: Int? = null,
        videoRange: String? = null
    ) = PlaybackSource(
        sourceId = sourceId,
        providerId = "prov",
        url = "https://cdn.example.com/$sourceId.${container.name.lowercase()}",
        container = container,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        width = width,
        height = height,
        bitrateBps = bitrateBps,
        drm = DrmType.NONE,
        audioTracks = listOf(AudioTrack("0", "en", "English", audioCodec, 2)),
        provenance = SourceProvenance("prov", "Prov", sourceId),
        fps = fps,
        assetType = assetType,
        videoLevel = videoLevel,
        videoRange = videoRange
    )

    @Test
    fun `R3 CodecCompatibility enforces H264 HEVC Level 4_1, assetType, range, and direct-play +5000 ranking`() {
        // H.264 L4.1 (0x29 = 41) accepted, L5.1 (0x33 = 51) rejected
        assertTrue(CodecCompatibility.isVideoCodecSupported("avc1.640029"))
        assertTrue(CodecCompatibility.isVideoLevelSupported("h264", 41))
        assertFalse(CodecCompatibility.isVideoCodecSupported("avc1.640033"))
        assertFalse(CodecCompatibility.isVideoLevelSupported("h264", 51))

        // HEVC L4.1 (123 / 41) accepted, L5.0 (150 / 50) rejected
        assertTrue(CodecCompatibility.isVideoCodecSupported("hvc1.1.6.L123.B0"))
        assertTrue(CodecCompatibility.isVideoLevelSupported("hevc", 123))
        assertTrue(CodecCompatibility.isVideoLevelSupported("hevc", 41))
        assertFalse(CodecCompatibility.isVideoCodecSupported("hvc1.1.6.L150.B0"))
        assertFalse(CodecCompatibility.isVideoLevelSupported("hevc", 150))
        assertFalse(CodecCompatibility.isVideoLevelSupported("hevc", 50))

        // Non-feature assets & HDR10+/DoVi & TrueHD rejected
        assertFalse(CodecCompatibility.checkSource(sampleSource("tr", assetType = "TRAILER")).compatible)
        assertFalse(CodecCompatibility.checkSource(sampleSource("ts", assetType = "TEASER")).compatible)
        assertFalse(CodecCompatibility.checkSource(sampleSource("cl", assetType = "CLIP")).compatible)
        assertFalse(CodecCompatibility.checkSource(sampleSource("dv", videoRange = "DOVI")).compatible)
        assertFalse(CodecCompatibility.checkSource(sampleSource("thd", audioCodec = "truehd")).compatible)

        // All-rejected returns structured reasons
        val rejected = SourceRanker.rank(
            listOf(
                sampleSource("l51", videoCodec = "avc1.640033"),
                sampleSource("hevc50", videoCodec = "hvc1.1.6.L150.B0"),
                sampleSource("4k", width = 3840, height = 2160),
                sampleSource("hi-br", bitrateBps = 25_000_000L),
                sampleSource("hi-fps", fps = 120),
                sampleSource("av1", videoCodec = "av01.0.08M.08"),
                sampleSource("dts", audioCodec = "dts"),
                sampleSource("trailer", assetType = "TRAILER")
            )
        )
        assertTrue(rejected is SourceRankingResult.Incompatible)
        assertTrue(rejected.rejectedReasons.size >= 5)

        // Direct play beats FFmpeg-assisted MKV remux / DTS audio transcode (+5000 bonus)
        val directMp4 = sampleSource("direct-720", container = MediaContainer.MP4, width = 1280, height = 720)
        val mkvDts = sampleSource("mkv-dts", container = MediaContainer.MKV, audioCodec = "dts", width = 1920, height = 1080)
        val rankedWithFfmpeg = SourceRanker.rank(
            sources = listOf(mkvDts, directMp4),
            ffmpegAvailable = true,
            enableFfmpegRemux = true,
            enableFfmpegAudioTranscode = true
        )
        assertTrue(rankedWithFfmpeg is SourceRankingResult.Playable)
        assertEquals("direct-720", rankedWithFfmpeg.selected.sourceId)
        assertFalse(rankedWithFfmpeg.requiresFfmpeg)
        assertEquals("mkv-dts", rankedWithFfmpeg.alternatives.first().sourceId)
        assertTrue(rankedWithFfmpeg.ffmpegPlans["mkv-dts"]?.requiresFfmpeg == true)
        assertEquals("aac", rankedWithFfmpeg.ffmpegPlans["mkv-dts"]?.transcodeAudioTo)
    }

    @Test
    fun `R3 resolve returns structured 422 details on v2 and v4 when ffmpeg is absent and sources are unplayable`() = testApplication {
        val cfg = testConfig("r3-422-details").let {
            it.copy(featureFlags = it.featureFlags.copy(enableFfmpegRemux = false, enableFfmpegAudioTranscode = false))
        }
        val services = createTizenHubServices(cfg)
        services.providerManager.registerProvider(object : MediaProvider {
            override val id = "unplayable"
            override val name = "Unplayable"
            override val version = "1.0"
            override val kind = ProviderKind.OFFICIAL_API
            override val capabilities = ProviderCapabilities(true, true, true, false)
            override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
            override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
            override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "4K DTS", mediaType = MediaType.MOVIE)
            override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                sampleSource("s-4k", width = 3840, height = 2160),
                sampleSource("s-l51", videoCodec = "avc1.640033"),
                sampleSource("s-dts", audioCodec = "dts")
            )
        }, enabled = true)

        application { configureTizenHubModule(services, installStaticFiles = false) }

        val v2Resp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "unplayable", mediaId = "m1")))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, v2Resp.status)
        val errV2 = json.decodeFromString<ErrorResponse>(v2Resp.bodyAsText())
        assertTrue(errV2.details.size >= 3, "Expected structured rejection details in v2 ErrorResponse")

        val v4Resp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PlaybackResolveRequest(providerId = "unplayable", mediaId = "m1")))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, v4Resp.status)
        val errV4 = json.parseToJsonElement(v4Resp.bodyAsText()).jsonObject["error"]!!.jsonObject
        assertTrue(errV4["details"]!!.jsonArray.size >= 3, "Expected structured rejection details in v4 V4Error")
    }

    @Test
    fun `R3 FfmpegProcessor remuxes MKV, transcodes DTS to AAC as 200 chunked without Accept-Ranges, and destroys process on cancel`() = testApplication {
        val capturedCommands = CopyOnWriteArrayList<List<String>>()
        val destroyed = AtomicBoolean(false)
        val processStarted = CompletableDeferred<Unit>()
        val allowBlockingExit = AtomicBoolean(false)

        val mockRunner = object : FfmpegRunner {
            override fun isAvailable(): Boolean = true
            override fun start(command: List<String>): FfmpegProcess {
                capturedCommands += command
                val isBlockingTest = command.contains("-ss")
                val outBytes = "FTYP_REMUXED_MP4_PAYLOAD".toByteArray(StandardCharsets.US_ASCII)
                val stdinSink = ByteArrayOutputStream()

                return object : FfmpegProcess {
                    override val stdin: OutputStream = stdinSink
                    override val stdout: InputStream = if (!isBlockingTest) {
                        ByteArrayInputStream(outBytes)
                    } else {
                        processStarted.complete(Unit)
                        object : InputStream() {
                            override fun read(): Int {
                                while (!destroyed.get() && !allowBlockingExit.get()) {
                                    Thread.sleep(20)
                                }
                                return -1
                            }
                        }
                    }
                    override val stderr: InputStream = ByteArrayInputStream(ByteArray(0))
                    override fun waitFor(): Int = 0
                    override fun destroyForcibly() {
                        destroyed.set(true)
                    }
                    override fun isAlive(): Boolean = !destroyed.get()
                }
            }
        }

        val ffmpegProc = FfmpegProcessor(runner = mockRunner)

        // 1. Unit check: cancel coroutine mid-stream triggers destroyForcibly()
        runBlocking {
            val channel = ByteChannel(autoFlush = true)
            val job = launch(Dispatchers.IO) {
                ffmpegProc.streamTranscoded(
                    upstreamInput = ByteArrayInputStream("RAW_MKV".toByteArray()),
                    channel = channel,
                    plan = FfmpegPlan(remuxContainer = MediaContainer.MP4, transcodeAudioTo = "aac", startMs = 5000L)
                )
            }
            processStarted.await()
            job.cancel()
            job.join()
            assertTrue(destroyed.get(), "Cancelling streamTranscoded must call process.destroyForcibly()")
        }

        // 2. Gateway integration: DTS MKV source resolves with FFmpeg plan and serves 200 OK without Accept-Ranges: bytes
        val upstreamServer = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        val serverThread = Thread {
            try {
                while (!upstreamServer.isClosed) {
                    val sock = upstreamServer.accept()
                    Thread {
                        sock.use { s ->
                            val reader = s.getInputStream().bufferedReader()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val payload = "FAKE_MKV_DTS_STREAM".toByteArray()
                            val hdr = "HTTP/1.1 200 OK\r\nContent-Type: video/x-matroska\r\nContent-Length: ${payload.size}\r\n\r\n"
                            s.getOutputStream().write(hdr.toByteArray())
                            s.getOutputStream().write(payload)
                            s.getOutputStream().flush()
                        }
                    }.start()
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }

        try {
            val cfg = testConfig("r3-ffmpeg-gw")
            val httpClient = redirectingOkHttpClient()
            val validator = SsrfValidator(dnsLookup = { host ->
                if (host == "cdn.public.test") listOf(mockPublicIp) else InetAddress.getAllByName(host).toList()
            })
            val services = createTizenHubServices(cfg, httpClient, validator, ffmpegProc)
            services.providerManager.registerProvider(object : MediaProvider {
                override val id = "mkvprov"
                override val name = "MKV Prov"
                override val version = "1.0"
                override val kind = ProviderKind.OFFICIAL_API
                override val capabilities = ProviderCapabilities(true, true, true, false)
                override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
                override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
                override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "MKV DTS", mediaType = MediaType.MOVIE)
                override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                    PlaybackSource(
                        sourceId = "s-mkv-dts",
                        providerId = id,
                        url = "http://cdn.public.test:${upstreamServer.localPort}/movie.mkv",
                        container = MediaContainer.MKV,
                        videoCodec = "h264",
                        audioCodec = "dts",
                        width = 1920,
                        height = 1080,
                        bitrateBps = 8_000_000L,
                        provenance = SourceProvenance(id, name, "MKV DTS"),
                        audioTracks = listOf(AudioTrack("0", "en", "English DTS", "dts", 6))
                    )
                )
            }, enabled = true)

            application { configureTizenHubModule(services, installStaticFiles = false, gatewayOkHttpClient = httpClient) }

            val res = json.decodeFromString<PlaybackResolveResponse>(
                client.post("/api/v2/playback/resolve") {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(PlaybackResolveRequest(providerId = "mkvprov", mediaId = "m1")))
                }.bodyAsText()
            )
            assertEquals("MP4", res.container)
            assertEquals("aac", res.audioTracks.firstOrNull()?.codec)
            assertTrue(res.audioTracks.firstOrNull()?.supported == true)

            val masterResp = client.get(res.streamUrl!!)
            assertEquals(HttpStatusCode.OK, masterResp.status)
            assertNull(masterResp.headers[HttpHeaders.AcceptRanges], "Live FFmpeg pipe must not advertise Accept-Ranges: bytes")
            assertEquals("FTYP_REMUXED_MP4_PAYLOAD", masterResp.bodyAsText())

            val gwCmd = capturedCommands.last()
            assertTrue(gwCmd.contains("-c:v") && gwCmd.contains("copy"))
            assertTrue(gwCmd.contains("-c:a") && gwCmd.contains("aac"))
            assertTrue(gwCmd.contains("frag_keyframe+empty_moov+default_base_moof"))
        } finally {
            allowBlockingExit.set(true)
            upstreamServer.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `R3 FFmpeg-required resumed sessions return startMs gateway URL and gateway applies restart seek`() = testApplication {
        val capturedCommands = CopyOnWriteArrayList<List<String>>()

        val mockRunner = object : FfmpegRunner {
            override fun isAvailable(): Boolean = true
            override fun start(command: List<String>): FfmpegProcess {
                capturedCommands += command
                return object : FfmpegProcess {
                    override val stdin: OutputStream = ByteArrayOutputStream()
                    override val stdout: InputStream = ByteArrayInputStream("FFMPEG_RESUMED".toByteArray(StandardCharsets.US_ASCII))
                    override val stderr: InputStream = ByteArrayInputStream(ByteArray(0))
                    override fun waitFor(): Int = 0
                    override fun destroyForcibly() {}
                    override fun isAlive(): Boolean = false
                }
            }
        }

        val ffmpegProc = FfmpegProcessor(runner = mockRunner)
        val upstreamServer = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        val serverThread = Thread {
            try {
                while (!upstreamServer.isClosed) {
                    val sock = upstreamServer.accept()
                    Thread {
                        sock.use { s ->
                            val reader = s.getInputStream().bufferedReader()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val payload = "FAKE_MKV_DTS_STREAM".toByteArray()
                            val hdr = "HTTP/1.1 200 OK\r\nContent-Type: video/x-matroska\r\nContent-Length: ${payload.size}\r\n\r\n"
                            s.getOutputStream().write(hdr.toByteArray())
                            s.getOutputStream().write(payload)
                            s.getOutputStream().flush()
                        }
                    }.start()
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }

        try {
            val cfg = testConfig("r3-ffmpeg-resume")
            val httpClient = redirectingOkHttpClient()
            val validator = SsrfValidator(dnsLookup = { host ->
                if (host == "cdn.public.test") listOf(mockPublicIp) else InetAddress.getAllByName(host).toList()
            })
            val services = createTizenHubServices(cfg, httpClient, validator, ffmpegProc)
            services.providerManager.registerProvider(object : MediaProvider {
                override val id = "resumeprov"
                override val name = "Resume Prov"
                override val version = "1.0"
                override val kind = ProviderKind.OFFICIAL_API
                override val capabilities = ProviderCapabilities(true, true, true, false)
                override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
                override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
                override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "Resume MKV DTS", mediaType = MediaType.MOVIE)
                override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                    PlaybackSource(
                        sourceId = "resume-mkv-dts",
                        providerId = id,
                        url = "http://cdn.public.test:${upstreamServer.localPort}/resume.mkv",
                        container = MediaContainer.MKV,
                        videoCodec = "h264",
                        audioCodec = "dts",
                        width = 1920,
                        height = 1080,
                        bitrateBps = 8_000_000L,
                        provenance = SourceProvenance(id, name, "Resume MKV DTS"),
                        audioTracks = listOf(AudioTrack("0", "en", "English DTS", "dts", 6))
                    )
                )
            }, enabled = true)

            services.repositories.watchHistory.upsertProgress(
                profileId = "default",
                canonicalId = "resumeprov:m1",
                providerId = "resumeprov",
                mediaId = "m1",
                episodeId = null,
                title = "Resume MKV DTS",
                positionMs = 42_500L,
                durationMs = 100_000L,
                completed = false
            )

            application { configureTizenHubModule(services, installStaticFiles = false, gatewayOkHttpClient = httpClient) }

            val res = json.decodeFromString<PlaybackResolveResponse>(
                client.post("/api/v2/playback/resolve") {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(PlaybackResolveRequest(providerId = "resumeprov", mediaId = "m1")))
                }.bodyAsText()
            )
            assertEquals("/gateway/${res.sessionToken}/master?startMs=42500", res.streamUrl)
            assertEquals(42_500L, res.resumePositionMs)

            val masterResp = client.get(assertNotNull(res.streamUrl))
            assertEquals(HttpStatusCode.OK, masterResp.status)
            assertNull(masterResp.headers[HttpHeaders.AcceptRanges])
            assertEquals("FFMPEG_RESUMED", masterResp.bodyAsText())

            val gwCmd = capturedCommands.last()
            val ssIndex = gwCmd.indexOf("-ss")
            assertTrue(ssIndex >= 0, "Expected FFmpeg command to include -ss for resumed session")
            assertEquals("42.500", gwCmd[ssIndex + 1])
        } finally {
            upstreamServer.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `R3 StreamGateway sustains over 512KB 206 streaming, recovers transparently from mid-stream EOF, and aborts on mismatched range`() = testApplication {
        val totalSize = 768 * 1024 // 768 KB (>512 KB)
        val fullPayload = ByteArray(totalSize) { (it % 251).toByte() }
        val mode = AtomicInteger(0) // 0 = sustained 206, 1 = drop after 300KB then resume 206, 2 = drop then reply 200 mismatch
        val requestCount = AtomicInteger(0)
        val observedRanges = CopyOnWriteArrayList<String?>()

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
                            val reqIdx = requestCount.incrementAndGet()
                            observedRanges += rangeHdr

                            val spec = rangeHdr?.removePrefix("bytes=")?.trim()
                            val start = spec?.substringBefore('-')?.toIntOrNull() ?: 0
                            val end = spec?.substringAfter('-')?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: (totalSize - 1)
                            val clampedEnd = end.coerceAtMost(totalSize - 1)
                            val len = (clampedEnd - start + 1).coerceAtLeast(0)

                            val out = s.getOutputStream()
                            val curMode = mode.get()
                            if (curMode == 2 && reqIdx > 1) {
                                // Mismatched 200 OK instead of 206 on reconnect -> gateway must abort cleanly
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: $totalSize\r\n\r\n"
                                out.write(hdr.toByteArray())
                                out.write(fullPayload, 0, 1024)
                                out.flush()
                                return@use
                            }

                            val hdr = "HTTP/1.1 206 Partial Content\r\n" +
                                "Content-Type: video/mp4\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "Content-Range: bytes $start-$clampedEnd/$totalSize\r\n" +
                                "Content-Length: $len\r\n\r\n"
                            out.write(hdr.toByteArray())

                            if ((curMode == 1 || curMode == 2) && reqIdx == 1) {
                                // Write 300 KB and abruptly close socket mid-body to trigger EOFException
                                val dropAt = (300 * 1024).coerceAtMost(len)
                                out.write(fullPayload, start, dropAt)
                                out.flush()
                                return@use
                            }

                            // Sustained multi-chunk write
                            var offset = start
                            var remaining = len
                            while (remaining > 0) {
                                val chunk = minOf(32 * 1024, remaining)
                                out.write(fullPayload, offset, chunk)
                                out.flush()
                                offset += chunk
                                remaining -= chunk
                            }
                        }
                    }.start()
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }

        try {
            val cfg = testConfig("r3-gw-206")
            val httpClient = redirectingOkHttpClient()
            val validator = SsrfValidator(dnsLookup = { host ->
                if (host == "cdn.public.test") listOf(mockPublicIp) else InetAddress.getAllByName(host).toList()
            })
            val services = createTizenHubServices(cfg, httpClient, validator)
            services.providerManager.registerProvider(object : MediaProvider {
                override val id = "bigcdn"
                override val name = "BigCDN"
                override val version = "1.0"
                override val kind = ProviderKind.OFFICIAL_API
                override val capabilities = ProviderCapabilities(true, true, true, false)
                override suspend fun getCatalog(category: String, page: Int) = CatalogPage(category, page, emptyList())
                override suspend fun search(query: String, page: Int) = emptyList<MediaResult>()
                override suspend fun loadDetails(mediaId: String) = MediaDetails(id, mediaId, title = "Big", mediaType = MediaType.MOVIE)
                override suspend fun resolve(mediaId: String, context: PlaybackContext) = listOf(
                    PlaybackSource(
                        sourceId = "s-big",
                        providerId = id,
                        url = "http://cdn.public.test:${upstreamServer.localPort}/big.mp4",
                        container = MediaContainer.MP4,
                        videoCodec = "h264",
                        audioCodec = "aac",
                        width = 1920,
                        height = 1080,
                        bitrateBps = 8_000_000L,
                        provenance = SourceProvenance(id, name, "Big 1080p")
                    )
                )
            }, enabled = true)

            application { configureTizenHubModule(services, installStaticFiles = false, gatewayOkHttpClient = httpClient) }

            val resolved = json.decodeFromString<PlaybackResolveResponse>(
                client.post("/api/v2/playback/resolve") {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(PlaybackResolveRequest(providerId = "bigcdn", mediaId = "m1")))
                }.bodyAsText()
            )
            val streamPath = resolved.streamUrl!!

            // 1. Sustained 768 KB 206 streaming without drops
            mode.set(0)
            val sustainedResp = client.get(streamPath) {
                header(HttpHeaders.Range, "bytes=0-")
            }
            assertEquals(HttpStatusCode.PartialContent, sustainedResp.status)
            assertContentEquals(fullPayload, sustainedResp.bodyAsBytes())

            // 2. Transparent mid-stream EOF recovery -> gateway reconnects with Range: bytes=307200-
            mode.set(1)
            requestCount.set(0)
            observedRanges.clear()
            val recoveredResp = client.get(streamPath) {
                header(HttpHeaders.Range, "bytes=0-")
            }
            assertEquals(HttpStatusCode.PartialContent, recoveredResp.status)
            assertContentEquals(fullPayload, recoveredResp.bodyAsBytes())
            assertTrue(observedRanges.size >= 2)
            assertEquals("bytes=307200-", observedRanges[1])

            // 3. Abort cleanly if upstream returns 200 instead of 206 on Range reconnect (no silent corruption)
            mode.set(2)
            requestCount.set(0)
            var abortedBytesCount = 0
            client.prepareGet(streamPath) {
                header(HttpHeaders.Range, "bytes=0-")
            }.execute { abortedResp ->
                assertEquals(HttpStatusCode.PartialContent, abortedResp.status)
                val ch = abortedResp.bodyAsChannel()
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = ch.readAvailable(buf)
                    if (n < 0) break
                    abortedBytesCount += n
                }
            }
            assertEquals(300 * 1024, abortedBytesCount, "Must abort at 300KB rather than appending mismatched 200 OK bytes")

            // 4. Client early disconnect (cancelling ByteReadChannel mid-stream) completes cleanly without 500
            mode.set(0)
            client.prepareGet(streamPath) {
                header(HttpHeaders.Range, "bytes=0-")
            }.execute { resp ->
                assertEquals(HttpStatusCode.PartialContent, resp.status)
                val ch = resp.bodyAsChannel()
                val buf = ByteArray(16 * 1024)
                val n = ch.readAvailable(buf)
                assertTrue(n > 0)
                ch.cancel()
            }
        } finally {
            upstreamServer.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `R3 HlsAnalyser filters 2160p, av01, L5_1, and over 20Mbps variants while keeping 1080p L4_1`() {
        val crypto = CryptoService(ByteArray(32) { (it + 7).toByte() })
        val analyser = HlsAnalyser(crypto)

        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=25000000,RESOLUTION=3840x2160,CODECS="hvc1.1.6.L150.B0,mp4a.40.2"
            4k_hevc_l50.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=1920x1080,CODECS="hvc1.1.6.L150.B0,mp4a.40.2"
            1080p_hevc_l50.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080,CODECS="av01.0.08M.08,mp4a.40.2"
            1080p_av1.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=12000000,RESOLUTION=1920x1080,CODECS="avc1.640033,mp4a.40.2"
            1080p_l51.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=22000000,RESOLUTION=1920x1080,CODECS="avc1.640029,mp4a.40.2"
            1080p_highbr.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=1920x1080,FRAME-RATE=60,CODECS="avc1.640029,mp4a.40.2"
            1080p_l41_ok.m3u8
        """.trimIndent()

        val result = analyser.analyseAndRewrite(
            manifestText = master,
            baseUrl = "https://cdn.example.com/hls/master.m3u8",
            sessionToken = "tok1",
            tokenHash = "hash1"
        )
        assertTrue(result.isMasterPlaylist)
        assertEquals(1, result.keptVariants)
        assertEquals(5, result.droppedVariants)
        assertTrue(result.rewrittenManifest.contains("avc1.640029"))
        assertFalse(result.rewrittenManifest.contains("3840x2160"))
        assertFalse(result.rewrittenManifest.contains("L150"))
        assertFalse(result.rewrittenManifest.contains("av01"))
        assertFalse(result.rewrittenManifest.contains("avc1.640033"))

        val allIncompatible = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=28000000,RESOLUTION=3840x2160,CODECS="av01.0.08M.08,mp4a.40.2"
            4k_only.m3u8
        """.trimIndent()
        val ex = assertFailsWith<HlsRejectionException> {
            analyser.validate(allIncompatible, "https://cdn.example.com/hls/bad.m3u8")
        }
        assertEquals("NO_COMPATIBLE_HLS_VARIANT", ex.code)
    }
}
