package com.lagradost.cloudstream.tizen.m1

import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.net.InetAddress
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SsrfValidatorTest {

    private fun ip(vararg bytes: Int): InetAddress =
        InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test
    fun `allows public IPv4 and IPv6 addresses`() {
        val validator = SsrfValidator(
            dnsLookup = { host ->
                when (host) {
                    "public.example.org" -> listOf(ip(93, 184, 216, 34))
                    "ipv6.example.org" -> listOf(InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946"))
                    else -> emptyList()
                }
            }
        )

        validator.validate("https://public.example.org/video.mp4")
        validator.validate("http://ipv6.example.org/master.m3u8")
    }

    @Test
    fun `rejects invalid schemes, userinfo, and empty DNS`() {
        val validator = SsrfValidator(dnsLookup = { emptyList() })
        assertFailsWith<SsrfException> { validator.validate("file:///etc/passwd") }
        assertFailsWith<SsrfException> { validator.validate("http://user:pass@example.com/") }
        assertFailsWith<SsrfException> { validator.validate("https://missing.example.com/") }
    }

    @Test
    fun `always blocks loopback, link-local, metadata, unspecified, multicast, and IPv4-mapped IPv6 even if allowlisted`() {
        val validator = SsrfValidator(
            dnsLookup = { host ->
                when (host) {
                    "loopback" -> listOf(ip(127, 0, 0, 1))
                    "loopback6" -> listOf(InetAddress.getByName("::1"))
                    "metadata4" -> listOf(ip(169, 254, 169, 254))
                    "linklocal4" -> listOf(ip(169, 254, 10, 20))
                    "linklocal6" -> listOf(InetAddress.getByName("fe80::1"))
                    "metadata6" -> listOf(InetAddress.getByName("fd00:ec2::254"))
                    "unspec4" -> listOf(ip(0, 0, 0, 0))
                    "multicast" -> listOf(ip(224, 0, 0, 1))
                    "mapped-loopback" -> listOf(
                        ip(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF, 127, 0, 0, 1)
                    )
                    "mapped-metadata" -> listOf(
                        ip(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF, 169, 254, 169, 254)
                    )
                    else -> emptyList()
                }
            },
            allowlistedLocalHosts = {
                setOf("loopback", "loopback6", "metadata4", "linklocal4", "linklocal6", "metadata6", "unspec4", "multicast", "mapped-loopback", "mapped-metadata")
            }
        )

        listOf(
            "http://loopback/",
            "http://loopback6/",
            "http://metadata4/latest/meta-data/",
            "http://linklocal4/",
            "http://linklocal6/",
            "http://metadata6/latest/meta-data/",
            "http://unspec4/",
            "http://multicast/",
            "http://mapped-loopback/",
            "http://mapped-metadata/"
        ).forEach { blockedUrl ->
            assertFailsWith<SsrfException>("Expected $blockedUrl to be blocked") {
                validator.validate(blockedUrl)
            }
        }
    }

    @Test
    fun `blocks RFC1918, CGNAT, and ULA unless host is allowlisted`() {
        val dns: (String) -> List<InetAddress> = { host ->
            when (host) {
                "jellyfin.lan" -> listOf(ip(192, 168, 1, 50))
                "rfc10.lan" -> listOf(ip(10, 0, 0, 5))
                "rfc172.lan" -> listOf(ip(172, 16, 5, 10))
                "cgnat.lan" -> listOf(ip(100, 64, 0, 1))
                "ula6.lan" -> listOf(InetAddress.getByName("fc00::1"))
                else -> emptyList()
            }
        }

        val strictValidator = SsrfValidator(dnsLookup = dns, allowlistedLocalHosts = { emptySet() })
        listOf("jellyfin.lan", "rfc10.lan", "rfc172.lan", "cgnat.lan", "ula6.lan").forEach { h ->
            assertFailsWith<SsrfException>("Expected $h to be blocked when not allowlisted") {
                strictValidator.validate("http://$h:8096/Items")
            }
        }

        val jellyfinAllowlistedValidator = SsrfValidator(
            dnsLookup = dns,
            allowlistedLocalHosts = { setOf("jellyfin.lan") }
        )
        jellyfinAllowlistedValidator.validate("http://jellyfin.lan:8096/Items")
        assertFailsWith<SsrfException> {
            jellyfinAllowlistedValidator.validate("http://rfc10.lan:8096/Items")
        }
    }

    @Test
    fun `executeWithSsrfGuard blocks unsafe redirects, enforces hop limit, and strips sensitive headers across hosts`() {
        val seenRequests = mutableListOf<Request>()
        val validator = SsrfValidator(
            dnsLookup = { host ->
                when (host) {
                    "origin.example.com" -> listOf(ip(93, 184, 216, 34))
                    "cdn.example.net" -> listOf(ip(93, 184, 216, 35))
                    "internal.local" -> listOf(ip(192, 168, 1, 10))
                    "169.254.169.254" -> listOf(ip(169, 254, 169, 254))
                    else -> emptyList()
                }
            }
        )

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenRequests += req
                val url = req.url.toString()
                when {
                    url == "https://origin.example.com/start" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://cdn.example.net/final.mp4")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url == "https://cdn.example.net/final.mp4" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("video-bytes".toResponseBody("video/mp4".toMediaType()))
                        .build()
                    url == "https://origin.example.com/to-metadata" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "http://169.254.169.254/latest/meta-data/")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url == "https://origin.example.com/to-lan" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(307)
                        .message("Temporary Redirect")
                        .header("Location", "http://internal.local/secret")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.startsWith("https://origin.example.com/loop/") -> {
                        val hop = url.substringAfterLast('/').toInt()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(302)
                            .message("Found")
                            .header("Location", "https://origin.example.com/loop/${hop + 1}")
                            .body("".toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                    else -> error("Unexpected request to $url")
                }
            })
            .build()

        // 1. Cross-host safe redirect strips Authorization, Cookie, X-Emby-Token
        val initialReq = Request.Builder()
            .url("https://origin.example.com/start")
            .header("Authorization", "Bearer secret-jwt")
            .header("Cookie", "sid=123")
            .header("X-Emby-Token", "emby-secret")
            .header("User-Agent", "CloudStreamTest/1.0")
            .build()

        validator.executeWithSsrfGuard(client, initialReq).use { resp ->
            assertEquals(200, resp.code)
            assertEquals("video-bytes", resp.body.string())
        }
        val cdnReq = seenRequests.last()
        assertEquals("cdn.example.net", cdnReq.url.host)
        assertNull(cdnReq.header("Authorization"))
        assertNull(cdnReq.header("Cookie"))
        assertNull(cdnReq.header("X-Emby-Token"))
        assertEquals("CloudStreamTest/1.0", cdnReq.header("User-Agent"))

        // 2. Redirect to metadata IP is blocked before hitting target
        seenRequests.clear()
        assertFailsWith<SsrfException> {
            validator.executeWithSsrfGuard(
                client,
                Request.Builder().url("https://origin.example.com/to-metadata").build()
            )
        }
        assertTrue(seenRequests.none { it.url.host == "169.254.169.254" })

        // 3. Redirect to private LAN IP is blocked
        seenRequests.clear()
        assertFailsWith<SsrfException> {
            validator.executeWithSsrfGuard(
                client,
                Request.Builder().url("https://origin.example.com/to-lan").build()
            )
        }
        assertTrue(seenRequests.none { it.url.host == "internal.local" })

        // 4. Exceeding maxRedirects = 5 aborts
        assertFailsWith<SsrfException> {
            validator.executeWithSsrfGuard(
                client,
                Request.Builder().url("https://origin.example.com/loop/0").build(),
                maxRedirects = 5
            )
        }
    }
}
