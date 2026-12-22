package com.lagradost.cloudstream.tizen.m7

import com.lagradost.cloudstream.tizen.TizenPluginManager
import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.HealthResponseDto
import com.lagradost.cloudstream.tizen.api.LiveTvConfigRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeStatus
import com.lagradost.cloudstream.tizen.catalog.V4Envelope
import com.lagradost.cloudstream.tizen.catalog.V4SearchItem
import com.lagradost.cloudstream.tizen.config.FeatureFlags
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.providers.CircuitBreaker
import com.lagradost.cloudstream.tizen.providers.LiveTvConfig
import com.lagradost.cloudstream.tizen.providers.LiveTvProvider
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.worker.PluginWorkerClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Gate2AdversarialChallengesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val adminSecret = "gate2-admin-secret"

    @After
    fun tearDown() {
        TizenPluginManager.unloadAllForTests()
        TizenPluginManager.shutdownWorker()
        TizenPluginManager.resetWorkerConfigForTests()
    }

    private fun adversarialSsrfValidator(): SsrfValidator = SsrfValidator(
        dnsLookup = { host ->
            when (host.lowercase()) {
                "127.0.0.1", "localhost" -> listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1)))
                "::1", "ip6-localhost" -> listOf(InetAddress.getByName("::1"))
                "mapped-loopback.test" -> listOf(InetAddress.getByAddress(host, byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, 127, 0, 0, 1)))
                "169.254.169.254", "metadata.test" -> listOf(
                    InetAddress.getByAddress(host, byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))
                )
                "192.168.1.50" -> listOf(InetAddress.getByAddress(host, byteArrayOf(192.toByte(), 168.toByte(), 1, 50)))
                else -> listOf(InetAddress.getByAddress(host, byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())))
            }
        }
    )

    private fun curatedPluginsDir(): File {
        val cwd = File(System.getProperty("user.dir"))
        return listOf(File(cwd, "tizen-server-data/plugins"), File(cwd, "../tizen-server-data/plugins"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not find curated plugins dir from ${cwd.absolutePath}")
    }

    @Test
    fun `R1 malformed M3U without EXTM3U, javascript or file schemes, IPv6 loopback, and redirect SSRF are handled safely`(): Unit = runBlocking {
        val validator = adversarialSsrfValidator()

        // 1. Missing #EXTM3U header, mixed dangerous schemes & IPv6/IPv4-mapped loopback & metadata
        val malformedM3u = """
            #EXTINF:-1 tvg-id="js1" group-title="Evil",JS Alert
            javascript:alert(1)
            #EXTINF:-1 tvg-id="file1" group-title="Evil",Local File
            file:///etc/passwd
            #EXTINF:-1 tvg-id="v6" group-title="Evil",IPv6 Loopback
            http://[::1]:8080/live.m3u8
            #EXTINF:-1 tvg-id="mapped" group-title="Evil",Mapped Loopback
            http://mapped-loopback.test/live.m3u8
            #EXTINF:-1 tvg-id="meta" group-title="Evil",Metadata
            http://metadata.test/latest/meta-data/
            #EXTINF:-1 tvg-id="ok1" group-title="Public",Valid Channel Without Header
            https://cdn.public.test/ok1.m3u8
        """.trimIndent()

        val parsed = LiveTvProvider.parseM3uPlaylist(malformedM3u, validator)
        assertEquals(1, parsed.size)
        assertEquals("ok1", parsed[0].id)
        assertEquals("https://cdn.public.test/ok1.m3u8", parsed[0].streamUrl)

        // 2. Playlist URL redirecting 302 to 169.254.169.254 or [::1] must be blocked by executeWithSsrfGuardSuspend
        val redirectHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url == "https://cdn.public.test/redirect.m3u") {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "http://169.254.169.254/latest/meta-data/")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("#EXTM3U".toResponseBody("application/x-mpegurl".toMediaType()))
                        .build()
                }
            })
            .build()

        val provider = LiveTvProvider(
            configProvider = { LiveTvConfig("https://cdn.public.test/redirect.m3u", "Redirect Test") },
            okHttpClient = redirectHttp,
            ssrfValidator = validator
        )
        assertFailsWith<SsrfException> {
            provider.getCatalog("all", 1)
        }
    }

    @Test
    fun `R1 admin endpoint rejects IPv6 loopback, userinfo, and invalid schemes, and toggle handles absent vs env vs disabled flag`() = testApplication {
        val dir = tempFolder.newFolder("r1-toggle-adversarial")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "art"),
            adminSecret = adminSecret,
            featureFlags = FeatureFlags(enableLiveTv = true),
            liveTvPlaylistUrl = "https://cdn.public.test/env-playlist.m3u",
            liveTvPlaylistName = "Env Live TV"
        ).ensureDirectories()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """
                        #EXTM3U
                        #EXTINF:-1 tvg-id="env1" group-title="Public",Env Channel
                        https://cdn.public.test/env1.m3u8
                        """.trimIndent().toResponseBody("application/x-mpegurl".toMediaType())
                    )
                    .build()
            })
            .build()

        val services = createTizenHubServices(
            config = cfg,
            okHttpClient = mockHttp,
            ssrfValidator = adversarialSsrfValidator(),
            gatewayOkHttpClient = mockHttp
        )
        application {
            configureTizenHubModule(services = services, installStaticFiles = false, gatewayOkHttpClient = mockHttp)
        }

        // 1. javascript: and userinfo and IPv6 loopback rejected
        val jsResp = client.post("/admin/providers/livetv") {
            header("X-Admin-Secret", adminSecret)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LiveTvConfigRequest("javascript:alert(1)")))
        }
        assertEquals(HttpStatusCode.BadRequest, jsResp.status)

        for (blocked in listOf(
            "http://[::1]:8080/playlist.m3u",
            "http://user:pass@cdn.public.test/playlist.m3u",
            "http://mapped-loopback.test/playlist.m3u"
        )) {
            val r = client.post("/admin/providers/livetv") {
                header("X-Admin-Secret", adminSecret)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(LiveTvConfigRequest(blocked)))
            }
            assertEquals(HttpStatusCode.Forbidden, r.status, "Expected 403 for $blocked")
            assertEquals("SSRF_BLOCKED", json.decodeFromString<ErrorResponse>(r.bodyAsText()).code)
        }

        // 2. Toggle when DB row absent but env URL configured: first toggle disables & seeds env URL, second re-enables
        assertNull(services.repositories.providers.getProvider(LiveTvProvider.PROVIDER_ID))
        val toggleOff = client.post("/admin/providers/${LiveTvProvider.PROVIDER_ID}/toggle") {
            header("X-Admin-Secret", adminSecret)
        }
        assertEquals(HttpStatusCode.OK, toggleOff.status)
        val afterOff = services.repositories.providers.getProvider(LiveTvProvider.PROVIDER_ID)
        assertNotNull(afterOff)
        assertFalse(afterOff.enabled)
        assertTrue(afterOff.configJson.contains("https://cdn.public.test/env-playlist.m3u"))

        val toggleOn = client.post("/admin/providers/${LiveTvProvider.PROVIDER_ID}/toggle") {
            header("X-Admin-Secret", adminSecret)
        }
        assertEquals(HttpStatusCode.OK, toggleOn.status)
        val browse = json.decodeFromString<V4Envelope<List<V4SearchItem>>>(
            client.get("/api/v4/browse?type=LIVE").bodyAsText()
        )
        assertEquals(1, browse.data.orEmpty().size)
        assertEquals("livetv-m3u:env1", browse.data!![0].canonicalId)

        // 3. Concurrent reloadProvider + browse(LIVE) + resolve stress
        coroutineScope {
            val tasks = (1..12).map { idx ->
                async(Dispatchers.IO) {
                    when (idx % 3) {
                        0 -> services.providerManager.reloadProvider(LiveTvProvider.PROVIDER_ID)
                        1 -> services.contentMatcher.browse(mediaTypeFilter = "LIVE")
                        else -> services.providerManager.resolveSources(LiveTvProvider.PROVIDER_ID, "env1", PlaybackContext())
                    }
                }
            }
            tasks.awaitAll()
        }
        val health = json.decodeFromString<HealthResponseDto>(client.get("/api/v2/health").bodyAsText())
        val liveStatus = health.providers.first { it.id == LiveTvProvider.PROVIDER_ID }
        assertTrue(liveStatus.enabled)
        assertEquals(CircuitBreaker.STATUS_HEALTHY, liveStatus.healthStatus)
    }

    @Test
    fun `R3 PluginWorkerClient handles concurrent verifyPlugin and probePlugin, timeout recovery, and tampered SHA-256 rejection`() {
        val curatedDir = curatedPluginsDir()
        val dataDir = tempFolder.newFolder("r3-adversarial")
        val pluginsDir = File(dataDir, "plugins").apply { mkdirs() }
        val youtubeSource = File(curatedDir, "YoutubeProvider.jar")
        val youtubeCopy = File(pluginsDir, "YoutubeProvider.jar")
        youtubeSource.copyTo(youtubeCopy, overwrite = true)

        // 1. Concurrent loadPluginFile + verifyPlugin/probePlugin across 8 threads
        TizenPluginManager.configureWorker(
            enabled = true,
            maxHeapMb = 96,
            callTimeoutMs = 10_000L,
            fallbackInProcessOnWorkerFailure = false
        )
        val pool = Executors.newFixedThreadPool(8)
        try {
            val futures = (1..8).map { i ->
                pool.submit(Callable {
                    if (i % 2 == 0) {
                        TizenPluginManager.loadPluginFile(youtubeCopy, dataDir)
                        TizenPluginManager.workerStatus().alive
                    } else {
                        val worker = TizenPluginManager.ensureWorkerStarted()
                        val v = worker.execute("verifyPlugin", youtubeCopy.absolutePath)
                        val p = worker.execute("probePlugin", youtubeCopy.absolutePath)
                        v.ok && p.ok
                    }
                })
            }
            for (f in futures) {
                assertTrue(f.get(30, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdownNow()
        }

        // 2. Real cold-start timeout (callTimeoutMs = 1ms) triggers watchdog kill cleanly, followed by clean restart
        PluginWorkerClient(maxHeapMb = 64, callTimeoutMs = 1L).use { tinyTimeoutWorker ->
            assertFailsWith<IllegalStateException> {
                tinyTimeoutWorker.execute("probePlugin", youtubeCopy.absolutePath)
            }
            assertFalse(tinyTimeoutWorker.isAlive(), "Watchdog must kill worker process after timeout")
        }

        // 3. Tampered curated JAR (1 byte flipped while keeping filename YoutubeProvider.jar) is rejected
        TizenPluginManager.unloadAllForTests()
        val tamperedBytes = youtubeSource.readBytes()
        tamperedBytes[tamperedBytes.size - 1] = (tamperedBytes[tamperedBytes.size - 1].toInt() xor 0xFF).toByte()
        val tamperedDir = tempFolder.newFolder("r3-tampered")
        val tamperedPluginsDir = File(tamperedDir, "plugins").apply { mkdirs() }
        val tamperedJar = File(tamperedPluginsDir, "YoutubeProvider.jar")
        tamperedJar.writeBytes(tamperedBytes)

        assertFalse(TizenPluginManager.isAllowlistedPlugin(tamperedJar))
        assertFailsWith<IllegalArgumentException> {
            TizenPluginManager.loadPluginFile(tamperedJar, tamperedDir)
        }
        TizenPluginManager.init(tamperedPluginsDir, tamperedDir)
        assertTrue(TizenPluginManager.providersForPluginsDir(tamperedPluginsDir).isEmpty())

        // 4. Non-manifest curated JARs all pass verifyPlugin & probePlugin while verifyManifest rejects them
        val worker = TizenPluginManager.ensureWorkerStarted()
        val envProbe = worker.execute("probeEnv")
        assertTrue(envProbe.ok)
        assertEquals("masterKeyEnv=false,adminSecretEnv=false", envProbe.result)

        for (jarName in listOf(
            "DailymotionProvider.jar",
            "InternetArchiveProvider.jar",
            "InvidiousProvider.jar",
            "TwitchProvider.jar",
            "YoutubeProvider.jar"
        )) {
            val jar = File(curatedDir, jarName)
            assertTrue(jar.isFile, "Missing curated jar $jarName")
            val vm = worker.execute("verifyManifest", jar.absolutePath)
            assertFalse(vm.ok)
            assertEquals("MISSING_MANIFEST_JSON", vm.error)
            val vp = worker.execute("verifyPlugin", jar.absolutePath)
            assertTrue(vp.ok, "verifyPlugin failed for $jarName: ${vp.error}")
            val pp = worker.execute("probePlugin", jar.absolutePath)
            assertTrue(pp.ok, "probePlugin failed for $jarName: ${pp.error}")
        }

        // 5. Unknown filename with valid manifest.json is still rejected by curated allowlist
        val unknownJar = tempFolder.newFile("EvilPlugin.jar")
        ZipOutputStream(FileOutputStream(unknownJar)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"name":"Evil","version":1,"pluginClassName":"com.evil.Plugin"}""".toByteArray())
            zos.closeEntry()
        }
        assertFalse(TizenPluginManager.isAllowlistedPlugin(unknownJar))
        assertFailsWith<IllegalArgumentException> {
            TizenPluginManager.loadPluginFile(unknownJar, tamperedDir)
        }
    }
}
