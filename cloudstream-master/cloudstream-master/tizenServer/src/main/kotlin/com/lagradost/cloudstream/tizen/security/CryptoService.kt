package com.lagradost.cloudstream.tizen.security

import com.lagradost.cloudstream.tizen.config.ServerConfig
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class CryptoService(
    masterKeyBytes: ByteArray
) {
    private val secureRandom = SecureRandom()
    private val secretKey: SecretKey

    init {
        require(masterKeyBytes.size == KEY_BYTES) {
            "Master key must be exactly $KEY_BYTES bytes (256-bit), got ${masterKeyBytes.size}"
        }
        secretKey = SecretKeySpec(masterKeyBytes.copyOf(), "AES")
    }

    constructor(config: ServerConfig) : this(
        loadOrCreateMasterKey(config.masterKeyFile, config.masterKey)
    )

    fun generateToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(((b.toInt() ushr 4) and 0xF).toString(16))
                append((b.toInt() and 0xF).toString(16))
            }
        }
    }

    fun encrypt(plaintext: String): String {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PREFIX_V1 + Base64.getEncoder().encodeToString(combined)
    }

    fun decrypt(payload: String): String {
        if (!payload.startsWith(PREFIX_V1)) {
            throw SecurityException("Invalid encrypted payload prefix")
        }
        val encoded = payload.substring(PREFIX_V1.length)
        val combined = try {
            Base64.getDecoder().decode(encoded)
        } catch (e: IllegalArgumentException) {
            throw SecurityException("Invalid Base64 in encrypted payload", e)
        }
        if (combined.size < GCM_IV_BYTES + (GCM_TAG_BITS / 8)) {
            throw SecurityException("Encrypted payload too short")
        }
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintextBytes = cipher.doFinal(ciphertext)
            String(plaintextBytes, StandardCharsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            throw SecurityException("AES-GCM authentication or decryption failed", e)
        }
    }

    fun encryptUrlSafeToken(plaintext: String): String {
        val encrypted = encrypt(plaintext)
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(encrypted.toByteArray(StandardCharsets.UTF_8))
    }

    fun decryptUrlSafeToken(urlSafeToken: String): String {
        val decoded = try {
            String(Base64.getUrlDecoder().decode(urlSafeToken), StandardCharsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            throw SecurityException("Invalid URL-safe token encoding", e)
        }
        return decrypt(decoded)
    }

    companion object {
        const val KEY_BYTES = 32
        const val TOKEN_BYTES = 32
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val PREFIX_V1 = "v1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        fun loadOrCreateMasterKey(keyFile: File, configuredKey: String? = null): ByteArray {
            if (!configuredKey.isNullOrBlank()) {
                return parseKeyMaterial(configuredKey.trim())
            }
            if (keyFile.exists() && keyFile.isFile) {
                val existing = keyFile.readText(StandardCharsets.UTF_8).trim()
                if (existing.isNotEmpty()) {
                    return parseKeyMaterial(existing)
                }
            }
            keyFile.parentFile?.mkdirs()
            val generated = ByteArray(KEY_BYTES)
            SecureRandom().nextBytes(generated)
            val encoded = Base64.getEncoder().encodeToString(generated)
            keyFile.writeText(encoded, StandardCharsets.UTF_8)
            return generated
        }

        fun parseKeyMaterial(raw: String): ByteArray {
            val trimmed = raw.trim()
            if (trimmed.length == KEY_BYTES * 2 && trimmed.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                return ByteArray(KEY_BYTES) { i ->
                    trimmed.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
            }
            val decoded = try {
                Base64.getDecoder().decode(trimmed)
            } catch (e: IllegalArgumentException) {
                try {
                    Base64.getUrlDecoder().decode(trimmed)
                } catch (e2: IllegalArgumentException) {
                    throw IllegalArgumentException("Invalid master key format (expected 64-char hex or Base64 32-byte key)", e2)
                }
            }
            require(decoded.size == KEY_BYTES) {
                "Decoded master key must be $KEY_BYTES bytes, got ${decoded.size}"
            }
            return decoded
        }
    }
}
