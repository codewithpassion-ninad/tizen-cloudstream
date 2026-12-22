package com.lagradost.cloudstream.tizen.m1

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.Redactor
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CryptoAndRedactorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `CryptoService generates high-entropy Base64Url tokens and SHA-256 hex`() {
        val dataDir = tempFolder.newFolder("crypto")
        val crypto = CryptoService(ServerConfig(dataDir = dataDir).ensureDirectories())

        val t1 = crypto.generateToken()
        val t2 = crypto.generateToken()
        assertEquals(43, t1.length)
        assertFalse(t1.contains("="))
        assertFalse(t1.contains("+"))
        assertFalse(t1.contains("/"))
        assertNotEquals(t1, t2)

        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            crypto.sha256Hex("abc")
        )
    }

    @Test
    fun `CryptoService AES-256-GCM round-trips, persists master key, and rejects tampering`() {
        val dataDir = tempFolder.newFolder("crypto-persist")
        val config = ServerConfig(dataDir = dataDir).ensureDirectories()

        val crypto1 = CryptoService(config)
        assertTrue(config.masterKeyFile.exists())

        val plaintext = """{"serverUrl":"http://192.168.1.50:8096","apiKey":"jellyfin-secret-key"}"""
        val enc1 = crypto1.encrypt(plaintext)
        val enc2 = crypto1.encrypt(plaintext)
        assertTrue(enc1.startsWith("v1:"))
        assertNotEquals(enc1, enc2, "Random 12-byte IV should produce distinct ciphertexts")

        // Reload from persisted master.key
        val crypto2 = CryptoService(config)
        assertEquals(plaintext, crypto2.decrypt(enc1))
        assertEquals(plaintext, crypto2.decrypt(enc2))

        // Tamper with payload
        val tampered = enc1.dropLast(2) + if (enc1.endsWith("AA")) "BB" else "AA"
        assertFailsWith<SecurityException> {
            crypto2.decrypt(tampered)
        }
        assertFailsWith<SecurityException> {
            crypto2.decrypt("v0:notvalid")
        }

        // Different key rejects ciphertext
        val otherHexKey = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val cryptoOther = CryptoService(ServerConfig(dataDir = dataDir, masterKey = otherHexKey))
        assertFailsWith<SecurityException> {
            cryptoOther.decrypt(enc1)
        }
    }

    @Test
    fun `Redactor redacts URLs, Bearer tokens, and sensitive headers or query values`() {
        val raw = """
            Fetching https://cdn.provider.example/hls/master.m3u8?token=abc123&expires=999
            Headers: Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig, X-Emby-Token: myEmbySecret, Cookie: session=xyz987
            JSON: {"api_key":"k_secret","password":"pw123","secret":"s_val","safe":"hello"}
        """.trimIndent()

        val redacted = Redactor.redact(raw)

        assertFalse(redacted.contains("cdn.provider.example"))
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(redacted.contains("myEmbySecret"))
        assertFalse(redacted.contains("xyz987"))
        assertFalse(redacted.contains("k_secret"))
        assertFalse(redacted.contains("pw123"))
        assertFalse(redacted.contains("s_val"))

        assertTrue(redacted.contains("[REDACTED_URL]"))
        assertTrue(redacted.contains("[REDACTED]"))
        assertTrue(redacted.contains(""""safe":"hello""""))
    }
}
