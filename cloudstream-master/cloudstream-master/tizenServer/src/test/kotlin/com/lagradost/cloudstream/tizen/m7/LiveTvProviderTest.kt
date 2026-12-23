package com.lagradost.cloudstream.tizen.m7

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.HealthResponseDto
import com.lagradost.cloudstream.tizen.api.LiveTvConfigRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeStatus
import com.lagradost.cloudstream.tizen.catalog.V4Envelope
import com.lagradost.cloudstream.tizen.catalog.V4SearchItem
import com.lagradost.cloudstream.tizen.catalog.V4TitleDetails
import com.lagradost.cloudstream.tizen.config.FeatureFlags
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.configureTizenHubModule
import com.lagradost.cloudstream.tizen.createTizenHubServices
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.providers.CircuitBreaker
import com.lagradost.cloudstream.tizen.providers.LiveTvConfig
import com.lagradost.cloudstream.tizen.providers.LiveTvProvider
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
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
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val adminSecret = "test-admin-secret"

    private fun testSsrfValidator(): SsrfValidator = SsrfValidator(
        dnsLookup = { host ->
            when (host.lowercase()) {
                "127.0.0.1", "localhost" -> listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1)))
                "169.254.169.254" -> listOf(
                    InetAddress.getByAddress(host, byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))
                )
                "192.168.1.50" -> listOf(InetAddress.getByAddress(host, byteArrayOf(192.toByte(), 168.toByte(), 1, 50)))
                else -> listOf(InetAddress.getByAddress(host, byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34.toByte())))
            }
        }
    )

    @Test
    fun `parses authorized M3U playlist, filters SSRF stream URLs, invalidates cache, and supports search and resolve`() = runBlocking {
        val validator = testSsrfValidator()
        val fetchCount = AtomicInteger(0)
        val m3uFirst = """
            #EXTM3U
            #EXTINF:-1 tvg-id="news1" tvg-logo="https://cdn.public.test/news.png" group-title="News",Public News HD
            https://cdn.public.test/live/news.m3u8
            #EXTINF:-1 tvg-id="bad1" group-title="Blocked",Internal Loopback
            http://127.0.0.1:8080/internal.m3u8
            #EXTINF:-1 tvg-id="bad2" group-title="Blocked",Metadata Endpoint
            http://169.254.169.254/latest/meta-data/
        """.trimIndent()
        val m3uRefreshed = """
            #EXTM3U
            #EXTINF:-1 tvg-id="science1" tvg-logo="https://cdn.public.test/science.png" group-title="Science",Public Science TV
            https://cdn.public.test/live/science.m3u8
        """.trimIndent()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val count = fetchCount.incrementAndGet()
                val body = if (count == 1) m3uFirst else m3uRefreshed
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/x-mpegurl".toMediaType()))
                    .build()
            })
            .build()

        val provider = LiveTvProvider(
            configProvider = { LiveTvConfig("https://cdn.public.test/playlist.m3u", "Authorized Live TV") },
            okHttpClient = mockHttp,
            ssrfValidator = validator
        )

        val cats = provider.listCatalogCategories()
        assertTrue(cats.any { it.id == "News" })

        val catalog = provider.getCatalog("News", 1)
        assertEquals(1, catalog.items.size)
        assertEquals(MediaType.LIVE, catalog.items[0].mediaType)
        assertEquals("Public News HD", catalog.items[0].title)

        val found = provider.search("news", 1)
        assertEquals(1, found.size)
        assertEquals(1, fetchCount.get())

        val sources = provider.resolve("news1", PlaybackContext())
        assertEquals(1, sources.size)
        assertEquals(MediaContainer.HLS, sources[0].container)
        assertEquals("https://cdn.public.test/live/news.m3u8", sources[0].url)

        provider.invalidateCache()
        val refreshed = provider.getCatalog("all", 1)
        assertEquals(2, fetchCount.get())
        assertEquals(1, refreshed.items.size)
        assertEquals("Public Science TV", refreshed.items[0].title)
    }

    @Test
    fun `FeatureFlags and ServerConfig read Live TV env vars with safe defaults`() {
        val defaultFlags = FeatureFlags.fromEnv { null }
        assertFalse(defaultFlags.enableLiveTv)
        assertEquals(false, defaultFlags.toMap()["enableLiveTv"])

        val enabledFlags = FeatureFlags.fromEnv { key ->
            when (key) {
                "TIZEN_FF_LIVE_TV" -> "true"
                else -> null
            }
        }
        assertTrue(enabledFlags.enableLiveTv)
        assertEquals(true, enabledFlags.toMap()["enableLiveTv"])

        val dataDir = tempFolder.newFolder("cfg-env")
        val defaultCfg = ServerConfig.fromEnv(env = { key ->
            if (key == "TIZEN_DATA_DIR") dataDir.absolutePath else null
        })
        assertNull(defaultCfg.liveTvPlaylistUrl)
        assertEquals("Live TV", defaultCfg.liveTvPlaylistName)
        assertFalse(defaultCfg.featureFlags.enableLiveTv)

        val liveCfg = ServerConfig.fromEnv(env = { key ->
            when (key) {
                "TIZEN_DATA_DIR" -> dataDir.absolutePath
                "TIZEN_FF_LIVE_TV" -> "1"
                "TIZEN_LIVE_TV_PLAYLIST_URL" -> " https://cdn.public.test/channels.m3u "
                "TIZEN_LIVE_TV_NAME" -> " Public Channels "
                else -> null
            }
        })
        assertTrue(liveCfg.featureFlags.enableLiveTv)
        assertEquals("https://cdn.public.test/channels.m3u", liveCfg.liveTvPlaylistUrl)
        assertEquals("Public Channels", liveCfg.liveTvPlaylistName)
    }

    @Test
    fun `ProviderManager enforces enableLiveTv gate and SSRF validation cleanly`() {
        val dirDisabled = tempFolder.newFolder("pm-disabled")
        val disabledCfg = ServerConfig(
            dataDir = dirDisabled,
            dbPath = File(dirDisabled, "hub.db"),
            artworkCacheDir = File(dirDisabled, "art"),
            featureFlags = FeatureFlags(enableLiveTv = false),
            liveTvPlaylistUrl = "https://cdn.public.test/playlist.m3u",
            liveTvPlaylistName = "Public Live"
        ).ensureDirectories()
        val crypto1 = CryptoService(disabledCfg)
        val db1 = DatabaseManager(disabledCfg).also { it.initialize(crypto1) }
        val repos1 = Repositories(db1, crypto1, disabledCfg)
        // Even if a DB row exists with enabled = true, enableLiveTv=false must keep Live TV disabled
        repos1.providers.upsertProviderConfig(
            id = LiveTvProvider.PROVIDER_ID,
            adapterType = "livetv",
            name = "Public Live",
            configJson = json.encodeToString(LiveTvConfig("https://cdn.public.test/playlist.m3u", "Public Live")),
            enabled = true
        )
        val pmDisabled = ProviderManager(
            config = disabledCfg,
            repositories = repos1,
            ssrfValidator = testSsrfValidator()
        )
        assertNull(pmDisabled.getProvider(LiveTvProvider.PROVIDER_ID))
        val disabledStatus = pmDisabled.listStatuses().first { it.id == LiveTvProvider.PROVIDER_ID }
        assertFalse(disabledStatus.enabled)
        assertEquals(CircuitBreaker.STATUS_DISABLED, disabledStatus.healthStatus)

        // When enableLiveTv=true and playlistUrl fails SSRF validation, startup does not crash and records CONFIG_ERROR
        val dirSsrf = tempFolder.newFolder("pm-ssrf")
        val ssrfCfg = ServerConfig(
            dataDir = dirSsrf,
            dbPath = File(dirSsrf, "hub.db"),
            artworkCacheDir = File(dirSsrf, "art"),
            featureFlags = FeatureFlags(enableLiveTv = true),
            liveTvPlaylistUrl = "http://127.0.0.1:8080/internal.m3u",
            liveTvPlaylistName = "Blocked Live"
        ).ensureDirectories()
        val crypto2 = CryptoService(ssrfCfg)
        val db2 = DatabaseManager(ssrfCfg).also { it.initialize(crypto2) }
        val repos2 = Repositories(db2, crypto2, ssrfCfg)
        val pmSsrf = ProviderManager(
            config = ssrfCfg,
            repositories = repos2,
            ssrfValidator = testSsrfValidator()
        )
        assertNull(pmSsrf.getProvider(LiveTvProvider.PROVIDER_ID))
        assertFalse("127.0.0.1" in pmSsrf.currentAllowlistedLocalHosts())
        val errStatus = pmSsrf.listStatuses().first { it.id == LiveTvProvider.PROVIDER_ID }
        assertFalse(errStatus.enabled)
        assertEquals(CircuitBreaker.STATUS_CONFIG_ERROR, errStatus.healthStatus)
        assertNotNull(errStatus.lastError)
    }

    @Test
    fun `AdminRoutes enforce auth, CSRF, SSRF validation, encrypted persistence, and toggle seeding`() = testApplication {
        val dir = tempFolder.newFolder("admin-livetv")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "art"),
            adminSecret = adminSecret,
            featureFlags = FeatureFlags(enableLiveTv = true),
            liveTvPlaylistUrl = "https://cdn.public.test/seeded.m3u",
            liveTvPlaylistName = "Seeded Live"
        ).ensureDirectories()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("#EXTM3U\n".toResponseBody("application/x-mpegurl".toMediaType()))
                    .build()
            })
            .build()

        val services = createTizenHubServices(
            config = cfg,
            okHttpClient = mockHttp,
            ssrfValidator = testSsrfValidator()
        )
        application {
            configureTizenHubModule(services = services, installStaticFiles = false, gatewayOkHttpClient = mockHttp)
        }

        // Unauthenticated rejected
        val unauthResp = client.post("/admin/providers/livetv") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LiveTvConfigRequest("https://cdn.public.test/live.m3u")))
        }
        assertEquals(HttpStatusCode.Unauthorized, unauthResp.status)

        // Toggle without existing DB row seeds config.liveTvPlaylistUrl instead of "{}"
        val toggleSeedResp = client.post("/admin/providers/${LiveTvProvider.PROVIDER_ID}/toggle") {
            header("X-Admin-Secret", adminSecret)
        }
        assertEquals(HttpStatusCode.OK, toggleSeedResp.status)
        val seededRecord = services.repositories.providers.getProvider(LiveTvProvider.PROVIDER_ID)
        assertNotNull(seededRecord)
        assertTrue(seededRecord.configJson.contains("https://cdn.public.test/seeded.m3u"))
        assertFalse(seededRecord.enabled)

        // Invalid non-http URL rejected with 400
        val badSchemeResp = client.post("/admin/providers/livetv") {
            header("X-Admin-Secret", adminSecret)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LiveTvConfigRequest("file:///etc/passwd")))
        }
        assertEquals(HttpStatusCode.BadRequest, badSchemeResp.status)
        assertEquals("INVALID_LIVETV_URL", json.decodeFromString<ErrorResponse>(badSchemeResp.bodyAsText()).code)

        // SSRF blocked for loopback, metadata, and non-allowlisted private IP (and never auto-allowlisted)
        for (blockedUrl in listOf(
            "http://127.0.0.1:8080/internal.m3u",
            "http://169.254.169.254/latest/meta-data/",
            "http://192.168.1.50:8080/private.m3u"
        )) {
            val ssrfResp = client.post("/admin/providers/livetv") {
                header("X-Admin-Secret", adminSecret)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(LiveTvConfigRequest(blockedUrl)))
            }
            assertEquals(HttpStatusCode.Forbidden, ssrfResp.status)
            assertEquals("SSRF_BLOCKED", json.decodeFromString<ErrorResponse>(ssrfResp.bodyAsText()).code)
        }
        assertFalse("192.168.1.50" in services.providerManager.currentAllowlistedLocalHosts())

        // Valid authorized URL accepted & encrypted at rest
        val okResp = client.post("/admin/providers/livetv") {
            header("X-Admin-Secret", adminSecret)
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    LiveTvConfigRequest(
                        playlistUrl = "https://cdn.public.test/authorized.m3u",
                        name = "Authorized Public TV",
                        enabled = true
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, okResp.status)
        val status = json.decodeFromString<ProviderRuntimeStatus>(okResp.bodyAsText())
        assertEquals(LiveTvProvider.PROVIDER_ID, status.id)
        assertEquals("OFFICIAL_API", status.kind)
        assertEquals("Authorized Public TV", status.name)
        assertTrue(status.enabled)
        assertTrue("LIVE" in status.capabilities)

        val rawEncrypted = services.repositories.providers.getRawEncryptedConfigJson(LiveTvProvider.PROVIDER_ID)
        assertNotNull(rawEncrypted)
        assertTrue(rawEncrypted.startsWith("v1:"))
        assertFalse(rawEncrypted.contains("https://cdn.public.test/authorized.m3u"))

        // Admin HTML includes Configure Live TV section and enforces CSRF on form POST
        val loginResp = client.submitForm(
            url = "/admin/login",
            formParameters = Parameters.build { append("adminSecret", adminSecret) }
        ) {
            header(HttpHeaders.Accept, "text/html")
        }
        assertEquals(HttpStatusCode.Found, loginResp.status)
        val setCookie = loginResp.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString(";")
        val cookieMatch = Regex("""tizen_admin_session=([^;]+)""").find(setCookie)
        val cookieValue = cookieMatch?.groupValues?.getOrNull(1)
        assertNotNull(cookieValue)

        val adminHtml = client.get("/admin") {
            header(HttpHeaders.Cookie, "tizen_admin_session=$cookieValue")
            header(HttpHeaders.Accept, "text/html")
        }.bodyAsText()
        assertTrue(adminHtml.contains("Configure Live TV (Authorized M3U or Xtream + XMLTV EPG)"))
        assertTrue(adminHtml.contains("action=\"/admin/providers/livetv\""))

        val csrfMatch = Regex("""name="csrfToken" value="([^"]+)"""").find(adminHtml)
        val csrfToken = csrfMatch?.groupValues?.getOrNull(1)
        assertNotNull(csrfToken)

        val missingCsrfForm = client.submitForm(
            url = "/admin/providers/livetv",
            formParameters = Parameters.build {
                append("playlistUrl", "https://cdn.public.test/form.m3u")
                append("name", "Form Live TV")
                append("enabled", "on")
            }
        ) {
            header(HttpHeaders.Cookie, "tizen_admin_session=$cookieValue")
            header(HttpHeaders.Accept, "text/html")
        }
        assertEquals(HttpStatusCode.Forbidden, missingCsrfForm.status)

        val validCsrfForm = client.submitForm(
            url = "/admin/providers/livetv",
            formParameters = Parameters.build {
                append("csrfToken", csrfToken)
                append("playlistUrl", "https://cdn.public.test/form.m3u")
                append("name", "Form Live TV")
                append("enabled", "on")
            }
        ) {
            header(HttpHeaders.Cookie, "tizen_admin_session=$cookieValue")
            header(HttpHeaders.Accept, "text/html")
        }
        assertEquals(HttpStatusCode.Found, validCsrfForm.status)
        assertTrue(validCsrfForm.headers[HttpHeaders.Location]?.contains("saved=livetv") == true)
    }

    @Test
    fun `end-to-end Live TV flow covers health, browse, search, details, playback resolve, and gateway HLS`() = testApplication {
        val dir = tempFolder.newFolder("e2e-livetv")
        val cfg = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "hub.db"),
            artworkCacheDir = File(dir, "art"),
            adminSecret = adminSecret,
            featureFlags = FeatureFlags(enableLiveTv = true)
        ).ensureDirectories()

        val authorizedM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="news1" tvg-logo="https://cdn.public.test/news.png" group-title="News",Public News HD
            https://cdn.public.test/live/news.m3u8
            #EXTINF:-1 tvg-id="sci1" tvg-logo="https://cdn.public.test/science.png" group-title="Science",Public Science TV
            https://cdn.public.test/live/science.m3u8
            #EXTINF:-1 tvg-id="blocked1" group-title="Blocked",Loopback Channel
            http://127.0.0.1:8080/internal.m3u8
        """.trimIndent()

        val newsHlsManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXT-X-MEDIA-SEQUENCE:100
            #EXTINF:4.0,
            https://cdn.public.test/live/seg100.ts
            #EXTINF:4.0,
            https://cdn.public.test/live/seg101.ts
        """.trimIndent()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val (code, contentType, body) = when {
                    url.endsWith("/authorized.m3u") -> Triple(200, "application/x-mpegurl", authorizedM3u)
                    url.endsWith("/live/news.m3u8") -> Triple(200, "application/vnd.apple.mpegurl", newsHlsManifest)
                    url.endsWith("/live/science.m3u8") -> Triple(200, "application/vnd.apple.mpegurl", newsHlsManifest)
                    else -> Triple(404, "text/plain", "Not Found")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Not Found")
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            })
            .build()

        val services = createTizenHubServices(
            config = cfg,
            okHttpClient = mockHttp,
            ssrfValidator = testSsrfValidator(),
            gatewayOkHttpClient = mockHttp
        )
        application {
            configureTizenHubModule(services = services, installStaticFiles = false, gatewayOkHttpClient = mockHttp)
        }

        // 1. Configure Live TV via admin endpoint
        val saveResp = client.post("/admin/providers/livetv") {
            header("X-Admin-Secret", adminSecret)
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    LiveTvConfigRequest(
                        playlistUrl = "https://cdn.public.test/authorized.m3u",
                        name = "Authorized Public TV",
                        enabled = true
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, saveResp.status)

        // 2. Verify /api/v2/health advertises LIVE capability
        val healthResp = client.get("/api/v2/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val health = json.decodeFromString<HealthResponseDto>(healthResp.bodyAsText())
        val liveProviderStatus = health.providers.firstOrNull { it.id == LiveTvProvider.PROVIDER_ID }
        assertNotNull(liveProviderStatus)
        assertTrue(liveProviderStatus.enabled)
        assertEquals("OFFICIAL_API", liveProviderStatus.kind)
        assertEquals("HEALTHY", liveProviderStatus.healthStatus)
        assertTrue("LIVE" in liveProviderStatus.capabilities)

        // 3. Verify /api/v4/browse?type=LIVE returns only authorized LIVE channels
        val browseResp = client.get("/api/v4/browse?type=LIVE")
        assertEquals(HttpStatusCode.OK, browseResp.status)
        val browse = json.decodeFromString<V4Envelope<List<V4SearchItem>>>(browseResp.bodyAsText())
        val browseItems = browse.data.orEmpty()
        assertEquals(2, browseItems.size)
        assertTrue(browseItems.all { it.mediaType == "LIVE" })
        assertTrue(browseItems.any { it.canonicalId == "livetv-m3u:news1" && it.title == "Public News HD" })
        assertTrue(browseItems.any { it.canonicalId == "livetv-m3u:sci1" && it.title == "Public Science TV" })
        assertFalse(browseItems.any { it.title == "Loopback Channel" })

        // 4. Verify /api/v4/search returns matching Live TV channel
        val searchResp = client.get("/api/v4/search?q=Public+News")
        assertEquals(HttpStatusCode.OK, searchResp.status)
        val search = json.decodeFromString<V4Envelope<List<V4SearchItem>>>(searchResp.bodyAsText())
        assertTrue(search.data.orEmpty().any { it.canonicalId == "livetv-m3u:news1" && it.mediaType == "LIVE" })

        // 5. Verify /api/v4/titles/livetv-m3u:news1 returns PLAYABLE_IN_APP LIVE details
        val detailsResp = client.get("/api/v4/titles/livetv-m3u:news1")
        assertEquals(HttpStatusCode.OK, detailsResp.status)
        val details = json.decodeFromString<V4Envelope<V4TitleDetails>>(detailsResp.bodyAsText()).data
        assertNotNull(details)
        assertEquals("LIVE", details.mediaType)
        assertEquals("Public News HD", details.title)
        assertEquals("PLAY", details.primaryAction)
        assertEquals("PLAYABLE_IN_APP", details.availabilityState)
        assertTrue(details.sources.isNotEmpty())

        // 6. Verify /api/v2/playback/resolve and /api/v4/playback/resolve
        val v2ResolveResp = client.post("/api/v2/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    PlaybackResolveRequest(
                        providerId = LiveTvProvider.PROVIDER_ID,
                        mediaId = "news1",
                        canonicalId = "livetv-m3u:news1"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, v2ResolveResp.status)
        val v2Resolved = json.decodeFromString<PlaybackResolveResponse>(v2ResolveResp.bodyAsText())
        assertEquals("OK", v2Resolved.status)
        assertEquals("HLS", v2Resolved.container)
        val v2StreamUrl = v2Resolved.streamUrl
        assertNotNull(v2StreamUrl)
        assertTrue(v2StreamUrl.startsWith("/gateway/"))

        val v4ResolveResp = client.post("/api/v4/playback/resolve") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    PlaybackResolveRequest(
                        canonicalId = "livetv-m3u:news1",
                        mediaId = "news1"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, v4ResolveResp.status)
        val v4Resolved = json.decodeFromString<V4Envelope<PlaybackResolveResponse>>(v4ResolveResp.bodyAsText()).data
        assertNotNull(v4Resolved)
        assertEquals("OK", v4Resolved.status)
        val v4StreamUrl = v4Resolved.streamUrl
        assertNotNull(v4StreamUrl)

        // 7. Verify /gateway/{token}/master returns rewritten HLS playlist
        val gatewayResp = client.get(v4StreamUrl)
        assertEquals(HttpStatusCode.OK, gatewayResp.status)
        val rewrittenPlaylist = gatewayResp.bodyAsText()
        assertTrue(rewrittenPlaylist.contains("#EXTM3U"))
        assertTrue(rewrittenPlaylist.contains("/gateway/${v4Resolved.sessionToken}/hls/seg?ref="))
        assertFalse(rewrittenPlaylist.contains("https://cdn.public.test/live/seg100.ts"))
    }

    @Test
    fun `XmltvEpgParser computes Now Playing and Up Next windows and blocks XXE`() {
        val nowMs = com.lagradost.cloudstream.tizen.providers.XmltvEpgParser.parseXmltvTimestamp("20261222121500 +0000")!!
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <programme start="20261222120000 +0000" stop="20261222130000 +0000" channel="news1">
                <title>Midday Bulletin</title>
                <desc>Top world headlines.</desc>
              </programme>
              <programme start="20261222130000 +0000" stop="20261222140000 +0000" channel="news1">
                <title>Afternoon Analysis</title>
              </programme>
            </tv>
        """.trimIndent()

        val parsed = com.lagradost.cloudstream.tizen.providers.XmltvEpgParser.parse(xml, nowMs)
        val win = parsed["news1"]
        assertNotNull(win)
        assertEquals("Midday Bulletin", win.nowPlaying?.title)
        assertEquals("Afternoon Analysis", win.upNext?.title)

        val xxeXml = """<!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><tv><programme start="20261222120000 +0000" stop="20261222130000 +0000" channel="news1"><title>&xxe;</title></programme></tv>"""
        assertTrue(com.lagradost.cloudstream.tizen.providers.XmltvEpgParser.parse(xxeXml, nowMs).isEmpty())
    }

    @Test
    fun `LiveTvProvider loads user-configured Xtream Codes categories, streams, EPG, and health`() = runBlocking {
        val validator = testSsrfValidator()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.contains("action=get_live_categories") ->
                        """[{"category_id":"10","category_name":"Sports"},{"category_id":"20","category_name":"News"}]"""
                    url.contains("action=get_live_streams") ->
                        """[{"stream_id":101,"name":"Open Sports HD","category_id":"10","stream_icon":"https://cdn.public.test/s.png"},{"stream_id":102,"name":"Open News HD","category_id":"20"}]"""
                    url.endsWith("/epg.xml") ->
                        """<tv><programme start="20200101000000 +0000" stop="20990101000000 +0000" channel="xtream-101"><title>Live Match</title></programme></tv>"""
                    else -> "#EXTM3U"
                }
                val code = if (chain.request().method == "HEAD" && url.contains("102.m3u8")) 404 else 200
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Not Found")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val provider = LiveTvProvider(
            configProvider = {
                LiveTvConfig(
                    name = "Authorized Xtream",
                    epgUrl = "https://cdn.public.test/epg.xml",
                    xtreamServerUrl = "https://xtream.public.test:8080",
                    xtreamUsername = "demo_user",
                    xtreamPassword = "demo_password"
                )
            },
            okHttpClient = mockHttp,
            ssrfValidator = validator
        )

        val grouped = provider.getGroupedChannels()
        assertEquals(listOf("News", "Sports"), grouped.groups)
        assertEquals(2, grouped.channels.size)
        val sportsCh = grouped.channels.first { it.id == "xtream-101" }
        assertEquals("Sports", sportsCh.group)
        assertEquals("Live Match", sportsCh.nowPlaying?.title)

        val filtered = provider.getGroupedChannels("Sports")
        assertEquals(1, filtered.channels.size)

        val health = provider.checkChannelHealth(10)
        assertEquals(2, health.size)
        assertTrue(health.first { it.channelId == "xtream-101" }.healthy)
        assertFalse(health.first { it.channelId == "xtream-102" }.healthy)
    }
}
