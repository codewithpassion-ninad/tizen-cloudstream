package com.lagradost.cloudstream.tizen.m7

import com.lagradost.cloudstream.tizen.TizenPluginManager
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.PlexConfig
import com.lagradost.cloudstream.tizen.providers.PlexProvider
import com.lagradost.cloudstream.tizen.providers.StremioAddonProvider
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.worker.PluginWorkerClient
import com.lagradost.cloudstream.tizen.worker.WorkerResponse
import kotlinx.coroutines.runBlocking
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
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PluginWorkerAndAdaptersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDownPluginManager() {
        TizenPluginManager.unloadAllForTests()
        TizenPluginManager.shutdownWorker()
        TizenPluginManager.resetWorkerConfigForTests()
    }

    private fun curatedPluginsDir(): File {
        val cwd = File(System.getProperty("user.dir"))
        val candidates = listOf(
            File(cwd, "tizen-server-data/plugins"),
            File(cwd, "../tizen-server-data/plugins")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate curated plugin directory from ${cwd.absolutePath}")
    }

    private fun createZip(file: File, withManifest: Boolean): String {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            if (withManifest) {
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write("""{"name":"SafeTest","version":1,"pluginClassName":"com.example.SafeTest"}""".toByteArray())
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry("dummy.txt"))
            zos.write("hello".toByteArray())
            zos.closeEntry()
        }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(4096)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02X".format(it) }
    }

    @Test
    fun `M7-A PluginWorker runs out-of-process with zero env secrets and enforces manifest and SHA-256`() {
        val validJar = tempFolder.newFile("valid-plugin.jar")
        val validHash = createZip(validJar, withManifest = true)

        val noManifestJar = tempFolder.newFile("no-manifest.jar")
        val noManifestHash = createZip(noManifestJar, withManifest = false)

        PluginWorkerClient(maxHeapMb = 96, callTimeoutMs = 10_000L).use { worker ->
            worker.ensureStarted()
            assertTrue(worker.isAlive(), "PluginWorker child JVM should be running")

            val ping = worker.execute("ping")
            assertTrue(ping.ok)
            assertEquals("PONG", ping.result)

            val envProbe = worker.execute("probeEnv")
            assertTrue(envProbe.ok)
            assertEquals("masterKeyEnv=false,adminSecretEnv=false", envProbe.result)

            val verified = worker.execute("verifyManifest", validJar.absolutePath, validHash)
            assertTrue(verified.ok)
            assertEquals(validHash, verified.result)

            val badHash = worker.execute("verifyManifest", validJar.absolutePath, "0000")
            assertFalse(badHash.ok)
            assertEquals("SHA256_MISMATCH", badHash.error)

            val missingManifest = worker.execute("verifyManifest", noManifestJar.absolutePath, noManifestHash)
            assertFalse(missingManifest.ok)
            assertEquals("MISSING_MANIFEST_JSON", missingManifest.error)

            val verifiedNoManifest = worker.execute("verifyPlugin", noManifestJar.absolutePath, noManifestHash)
            assertTrue(verifiedNoManifest.ok)
            assertEquals(noManifestHash, verifiedNoManifest.result)

            val badPluginHash = worker.execute("verifyPlugin", noManifestJar.absolutePath, "0000")
            assertFalse(badPluginHash.ok)
            assertEquals("SHA256_MISMATCH", badPluginHash.error)

            val noPluginClass = worker.execute("probePlugin", noManifestJar.absolutePath, noManifestHash)
            assertFalse(noPluginClass.ok)
            assertEquals("NO_BASE_PLUGIN_CLASS", noPluginClass.error)

            val corruptJar = tempFolder.newFile("corrupt-plugin.jar").apply {
                writeText("not-a-zip-archive")
            }
            val invalidArchive = worker.execute("verifyPlugin", corruptJar.absolutePath)
            assertFalse(invalidArchive.ok)
            assertEquals("INVALID_ARCHIVE", invalidArchive.error)

            val curatedYoutube = File(curatedPluginsDir(), "YoutubeProvider.jar")
            val verifiedCurated = worker.execute("verifyPlugin", curatedYoutube.absolutePath)
            assertTrue(verifiedCurated.ok)
            val probedCurated = worker.execute("probePlugin", curatedYoutube.absolutePath)
            assertTrue(probedCurated.ok, "Expected probePlugin to load BasePlugin entry class, got ${probedCurated.error}")
            assertTrue(probedCurated.result?.contains("YoutubePlugin") == true)
        }
    }

    @Test
    fun `M7-A WorkerConfig parses env defaults and overrides`() {
        val defaults = TizenPluginManager.WorkerConfig.fromEnv(emptyMap())
        assertTrue(defaults.enabled)
        assertEquals(128, defaults.maxHeapMb)
        assertEquals(5_000L, defaults.callTimeoutMs)
        assertTrue(defaults.fallbackInProcessOnWorkerFailure)

        val custom = TizenPluginManager.WorkerConfig.fromEnv(
            mapOf(
                "TIZEN_FF_PLUGIN_WORKER" to "false",
                "TIZEN_PLUGIN_WORKER_MAX_HEAP_MB" to "96",
                "TIZEN_PLUGIN_WORKER_TIMEOUT_MS" to "3500",
                "TIZEN_PLUGIN_WORKER_FALLBACK" to "false"
            )
        )
        assertFalse(custom.enabled)
        assertEquals(96, custom.maxHeapMb)
        assertEquals(3_500L, custom.callTimeoutMs)
        assertFalse(custom.fallbackInProcessOnWorkerFailure)
    }

    @Test
    fun `M7-A TizenPluginManager wires PluginWorkerClient during init, restarts after crash, and shuts down cleanly`() {
        val curatedDir = curatedPluginsDir()
        val dataDir = tempFolder.newFolder("plugin-mgr-data")
        val isolatedPluginsDir = File(dataDir, "plugins").apply { mkdirs() }
        File(curatedDir, "YoutubeProvider.jar").copyTo(File(isolatedPluginsDir, "YoutubeProvider.jar"), overwrite = true)

        TizenPluginManager.resetWorkerConfigForTests()
        TizenPluginManager.configureWorker(
            enabled = true,
            maxHeapMb = 96,
            callTimeoutMs = 10_000L,
            fallbackInProcessOnWorkerFailure = false
        )

        TizenPluginManager.init(isolatedPluginsDir, dataDir)
        val statusAfterInit = TizenPluginManager.workerStatus()
        assertTrue(statusAfterInit.enabled)
        assertTrue(statusAfterInit.alive, "PluginWorker should be alive after TizenPluginManager.init")
        assertTrue(statusAfterInit.startCount >= 1)

        val envProbe = TizenPluginManager.ensureWorkerStarted().execute("probeEnv")
        assertTrue(envProbe.ok)
        assertEquals("masterKeyEnv=false,adminSecretEnv=false", envProbe.result)

        val providers = TizenPluginManager.providersForPluginsDir(isolatedPluginsDir)
        assertTrue(providers.isNotEmpty(), "Curated plugin MainAPI providers should be loaded")

        // Simulate abrupt child JVM crash and verify watchdog/restart on next init
        val startsBeforeCrash = statusAfterInit.startCount
        TizenPluginManager.killWorkerProcessForTests()
        assertFalse(TizenPluginManager.workerStatus().alive)

        TizenPluginManager.unloadAllForTests()
        TizenPluginManager.init(isolatedPluginsDir, dataDir)
        val statusAfterRestart = TizenPluginManager.workerStatus()
        assertTrue(statusAfterRestart.alive, "PluginWorker should restart cleanly after crash")
        assertTrue(statusAfterRestart.startCount > startsBeforeCrash)
        assertTrue(TizenPluginManager.providersForPluginsDir(isolatedPluginsDir).isNotEmpty())

        TizenPluginManager.shutdownWorker()
        assertFalse(TizenPluginManager.workerStatus().alive)
    }

    @Test
    fun `M7-A TizenPluginManager rejects worker hash or archive errors and enforces fail-closed vs fallback policy`() {
        val curatedDir = curatedPluginsDir()
        val dataDir = tempFolder.newFolder("plugin-policy-data")
        val pluginsDir = File(dataDir, "plugins").apply { mkdirs() }
        val pluginJar = File(pluginsDir, "YoutubeProvider.jar")
        File(curatedDir, "YoutubeProvider.jar").copyTo(pluginJar, overwrite = true)

        // 1. Semantic rejection (SHA256_MISMATCH / INVALID_ARCHIVE) must reject even if fallback is enabled
        TizenPluginManager.configureWorker(
            enabled = true,
            fallbackInProcessOnWorkerFailure = true
        )
        TizenPluginManager.setWorkerClientFactoryForTests { cfg ->
            object : PluginWorkerClient(cfg.maxHeapMb, cfg.callTimeoutMs) {
                override fun isAlive(): Boolean = true
                override fun ensureStarted() {}
                override fun execute(action: String, pluginPath: String?, expectedSha256: String?): WorkerResponse {
                    return WorkerResponse(id = "rej", ok = false, error = "SHA256_MISMATCH")
                }
                override fun close() {}
            }
        }
        assertFailsWith<IllegalArgumentException> {
            TizenPluginManager.loadPluginFile(pluginJar, dataDir)
        }
        TizenPluginManager.init(pluginsDir, dataDir)
        assertTrue(TizenPluginManager.providersForPluginsDir(pluginsDir).isEmpty())

        // 2. Worker crash/timeout with fallbackInProcessOnWorkerFailure = false -> fail closed without crashing init
        TizenPluginManager.unloadAllForTests()
        TizenPluginManager.configureWorker(
            enabled = true,
            fallbackInProcessOnWorkerFailure = false
        )
        TizenPluginManager.setWorkerClientFactoryForTests { cfg ->
            object : PluginWorkerClient(cfg.maxHeapMb, cfg.callTimeoutMs) {
                override fun isAlive(): Boolean = false
                override fun ensureStarted() {}
                override fun execute(action: String, pluginPath: String?, expectedSha256: String?): WorkerResponse {
                    throw IllegalStateException("PluginWorker call '$action' failed: Timed out")
                }
                override fun close() {}
            }
        }
        assertFailsWith<IllegalStateException> {
            TizenPluginManager.loadPluginFile(pluginJar, dataDir)
        }
        TizenPluginManager.init(pluginsDir, dataDir)
        assertTrue(TizenPluginManager.providersForPluginsDir(pluginsDir).isEmpty())

        // 3. Worker crash/timeout with fallbackInProcessOnWorkerFailure = true -> falls back to allowlisted SHA-256
        TizenPluginManager.unloadAllForTests()
        TizenPluginManager.configureWorker(
            enabled = true,
            fallbackInProcessOnWorkerFailure = true
        )
        TizenPluginManager.init(pluginsDir, dataDir)
        assertTrue(TizenPluginManager.providersForPluginsDir(pluginsDir).isNotEmpty())
    }

    @Test
    fun `M7-B PlexProvider syncs libraries, maps TMDB GUIDs, resolves streams, and reports progress`() = runBlocking {
        val validator = SsrfValidator(dnsLookup = { host ->
            listOf(InetAddress.getByAddress(host, byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())))
        })
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.endsWith("/library/sections") -> """{"MediaContainer":{"Directory":[{"key":"1","title":"Movies","type":"movie"}]}}"""
                    url.endsWith("/library/sections/1/all") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"55","title":"Inception","type":"movie","year":2010,"guid":"tmdb://27205"}]}}"""
                    url.endsWith("/library/metadata/55") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"55","title":"Inception","type":"movie","year":2010,"Media":[{"videoCodec":"h264","audioCodec":"aac","width":1920,"height":1080,"bitrate":8000,"container":"mp4","Part":[{"key":"/library/parts/99/file.mp4"}]}]}]}}"""
                    url.contains("/:/timeline") -> "{}"
                    else -> "{}"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val plex = PlexProvider(
            configProvider = { PlexConfig("https://plex.public.test:32400", "plex-tok") },
            okHttpClient = mockHttp,
            ssrfValidator = validator
        )

        val libs = plex.getLibraries()
        assertEquals(1, libs.size)
        assertEquals("Movies", libs[0].name)

        val items = plex.syncLibraryItems("1")
        assertEquals(1, items.size)
        assertEquals(27205, items[0].tmdbId)
        assertEquals(MediaType.MOVIE, items[0].mediaType)

        val sources = plex.resolve("55", PlaybackContext())
        assertEquals(1, sources.size)
        assertTrue(sources[0].url.contains("/library/parts/99/file.mp4"))
        assertTrue(plex.reportPlaybackProgress("55", 12_000L, 100_000L, completed = false))
    }

    @Test
    fun `M7-B StremioAddonProvider enforces SSRF on stream URLs and parses catalogs`() = runBlocking {
        val validator = SsrfValidator(dnsLookup = { host ->
            when (host.lowercase()) {
                "127.0.0.1", "localhost" -> listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1)))
                "169.254.169.254" -> listOf(InetAddress.getByAddress(host, byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())))
                else -> listOf(InetAddress.getByAddress(host, byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())))
            }
        })
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.endsWith("/manifest.json") -> """{"id":"org.test.addon","name":"Test Addon","catalogs":[{"type":"movie","id":"top","name":"Top Movies"}]}"""
                    url.contains("/catalog/movie/top") -> """{"metas":[{"id":"tt1375666","name":"Inception"}]}"""
                    url.contains("/stream/movie/tt1375666.json") -> """{"streams":[
                        {"name":"Private Loopback","url":"http://127.0.0.1:8080/secret.mp4"},
                        {"name":"Metadata SSRF","url":"http://169.254.169.254/latest/meta-data/"},
                        {"name":"Public 1080p","url":"https://cdn.public.test/inception.m3u8"}
                    ]}"""
                    else -> "{}"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val stremio = StremioAddonProvider(
            id = "stremio-test",
            name = "Test Addon",
            manifestUrl = "https://addon.public.test/manifest.json",
            okHttpClient = mockHttp,
            ssrfValidator = validator
        )

        val cats = stremio.listCatalogCategories()
        assertEquals(1, cats.size)
        val results = stremio.search("Inception")
        assertEquals(1, results.size)
        val sources = stremio.resolve("movie:tt1375666", PlaybackContext())
        assertEquals(1, sources.size, "Private/SSRF stream URLs must be filtered out")
        assertEquals("https://cdn.public.test/inception.m3u8", sources[0].url)
    }
}
