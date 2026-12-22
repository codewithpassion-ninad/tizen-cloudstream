package com.lagradost.cloudstream.tizen.m1

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdversarialSecurityAndDbTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun ip(vararg bytes: Int): InetAddress =
        InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    private fun createRepos(): Repositories {
        val dataDir = tempFolder.newFolder("adv-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dataDir,
            dbPath = File(dataDir, "adv.db"),
            artworkCacheDir = File(dataDir, "artwork")
        ).ensureDirectories()
        val crypto = CryptoService(config)
        val db = DatabaseManager(config)
        db.initialize(crypto)
        return Repositories(db, crypto, config)
    }

    @Test
    fun `SsrfValidator blocks decimal, octal, hex, IPv4-mapped IPv6, and userinfo on underscore hosts`() {
        val validator = SsrfValidator(
            dnsLookup = { host ->
                when (host) {
                    "2130706433", "0177.0.0.1", "0x7f000001" -> listOf(ip(127, 0, 0, 1))
                    "sub_domain.example.com" -> listOf(ip(93, 184, 216, 34))
                    "::ffff:127.0.0.1" -> listOf(
                        ip(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF, 127, 0, 0, 1)
                    )
                    "::ffff:169.254.169.254" -> listOf(
                        ip(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF, 169, 254, 169, 254)
                    )
                    else -> emptyList()
                }
            }
        )

        assertFailsWith<SsrfException> { validator.validate("http://2130706433/") }
        assertFailsWith<SsrfException> { validator.validate("http://0177.0.0.1/") }
        assertFailsWith<SsrfException> { validator.validate("http://0x7f000001/") }
        assertFailsWith<SsrfException> { validator.validate("http://[::ffff:127.0.0.1]/") }
        assertFailsWith<SsrfException> { validator.validate("http://[::ffff:169.254.169.254]/") }

        // Regression: java.net.URI returns uri.userInfo == null for underscore hosts; must still reject userinfo
        assertFailsWith<SsrfException> {
            validator.validate("http://user:pass@sub_domain.example.com/video.mp4")
        }
    }

    @Test
    fun `SsrfValidator blocks allowlisted Jellyfin redirect to LAN or metadata and strips headers on downgrade`() {
        val seenRequests = mutableListOf<Request>()
        val validator = SsrfValidator(
            dnsLookup = { host ->
                when (host) {
                    "jellyfin.lan" -> listOf(ip(192, 168, 1, 50))
                    "public.example.com" -> listOf(ip(93, 184, 216, 34))
                    "other-lan.local" -> listOf(ip(192, 168, 1, 99))
                    "169.254.169.254" -> listOf(ip(169, 254, 169, 254))
                    "127.0.0.1" -> listOf(ip(127, 0, 0, 1))
                    else -> emptyList()
                }
            },
            allowlistedLocalHosts = { setOf("jellyfin.lan") }
        )

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenRequests += req
                when (req.url.toString()) {
                    "http://jellyfin.lan:8096/redirect-lan" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                        .header("Location", "http://other-lan.local/secret")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                    "http://jellyfin.lan:8096/redirect-meta" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(307).message("Temporary Redirect")
                        .header("Location", "http://169.254.169.254/latest/meta-data/")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                    "http://jellyfin.lan:8096/redirect-loopback" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                        .header("Location", "http://127.0.0.1:8080/admin")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                    "https://public.example.com/downgrade" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                        .header("Location", "http://public.example.com/plain")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                    "http://public.example.com/plain" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("ok".toResponseBody("text/plain".toMediaType())).build()
                    else -> error("Unexpected request: ${req.url}")
                }
            })
            .build()

        listOf(
            "http://jellyfin.lan:8096/redirect-lan",
            "http://jellyfin.lan:8096/redirect-meta",
            "http://jellyfin.lan:8096/redirect-loopback"
        ).forEach { target ->
            assertFailsWith<SsrfException> {
                validator.executeWithSsrfGuard(client, Request.Builder().url(target).build())
            }
        }

        // Regression: HTTPS -> HTTP scheme downgrade on same host must strip auth/cookie/emby headers
        seenRequests.clear()
        val downgradeReq = Request.Builder()
            .url("https://public.example.com/downgrade")
            .header("Authorization", "Bearer top-secret")
            .header("Cookie", "sid=abc")
            .header("X-Emby-Token", "emby-secret")
            .build()
        validator.executeWithSsrfGuard(client, downgradeReq).use { resp ->
            assertEquals(200, resp.code)
        }
        val plainReq = seenRequests.last()
        assertNull(plainReq.header("Authorization"))
        assertNull(plainReq.header("Cookie"))
        assertNull(plainReq.header("X-Emby-Token"))
    }

    @Test
    fun `Redactor redacts Jellyfin MediaBrowser quoted Token, escaped JSON quotes, and compound query tokens`() {
        val jellyfinAuthHeader =
            """Authorization: MediaBrowser Client="CloudStreamTizen", Device="TizenTV", DeviceId="tizen-hub", Version="3.1", Token="jf_secret_999""""
        val redactedHeader = Redactor.redact(jellyfinAuthHeader)
        assertFalse(redactedHeader.contains("jf_secret_999"), "Leaked Jellyfin Token= in header: $redactedHeader")

        val nestedEscapedJson =
            """{"outer":{"Authorization":"MediaBrowser Client=\"CloudStreamTizen\", Token=\"jf_nested_888\"","password":"pw\"leak_777","url":"https://nas.local/v?X-Emby-Token=q_emby_666"}}"""
        val redactedJson = Redactor.redact(nestedEscapedJson)
        assertFalse(redactedJson.contains("jf_nested_888"), "Leaked nested escaped Token: $redactedJson")
        assertFalse(redactedJson.contains("pw\\\"leak_777"), "Leaked escaped JSON password: $redactedJson")
        assertFalse(redactedJson.contains("leak_777"), "Leaked tail after escaped quote: $redactedJson")
        assertFalse(redactedJson.contains("q_emby_666"), "Leaked URL query token: $redactedJson")

        val relativeQuery = "/Items/1/stream?api_key=rel_key_111&access_token=acc_tok_222&X-Emby-Token=emby_333"
        val redactedRel = Redactor.redact(relativeQuery)
        assertFalse(redactedRel.contains("rel_key_111"), "Leaked relative api_key: $redactedRel")
        assertFalse(redactedRel.contains("acc_tok_222"), "Leaked relative access_token: $redactedRel")
        assertFalse(redactedRel.contains("emby_333"), "Leaked relative X-Emby-Token: $redactedRel")
    }

    @Test
    fun `CryptoService AES-256-GCM round-trips empty plaintext`() {
        val crypto = CryptoService(ByteArray(32) { (it + 1).toByte() })
        val encrypted = crypto.encrypt("")
        assertEquals("", crypto.decrypt(encrypted))
    }

    @Test
    fun `Profile deletion cascades to watch_history and watchlist while default profile is protected`() {
        val repos = createRepos()

        val kids = repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        assertEquals("kids", kids.id)

        repos.watchHistory.upsertProgress(
            profileId = "kids",
            canonicalId = "opensources:bbb",
            providerId = "opensources",
            mediaId = "bbb",
            episodeId = "",
            title = "Big Buck Bunny",
            positionMs = 10_000L,
            durationMs = 596_000L
        )
        repos.watchlist.add(
            profileId = "kids",
            canonicalId = "opensources:bbb",
            title = "Big Buck Bunny",
            mediaType = "MOVIE"
        )

        assertNotNull(repos.watchHistory.getProgress("kids", "opensources:bbb", null))
        assertEquals(1, repos.watchlist.list("kids").size)

        // Default profile cannot be deleted
        assertFalse(repos.profiles.deleteProfile("default"))

        // Deleting non-default profile cascades to watch_history and watchlist
        assertTrue(repos.profiles.deleteProfile("kids"))
        assertNull(repos.profiles.getProfile("kids"))
        assertNull(repos.watchHistory.getProgress("kids", "opensources:bbb", null))
        assertTrue(repos.watchlist.list("kids").isEmpty())
    }
}
