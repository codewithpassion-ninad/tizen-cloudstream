package com.lagradost.cloudstream.tizen.security

import com.lagradost.cloudstream.tizen.config.ServerConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.LinkedHashMap
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

@Serializable
data class DeviceTokenRecord(
    val id: String,
    val name: String,
    val tokenHash: String,
    val profileId: String? = null,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
    val revokedAt: Long? = null
)

data class IssuedDeviceToken(
    val id: String,
    val name: String,
    val token: String,
    val profileId: String? = null,
    val createdAt: Long
)

class DeviceTokenRegistry(
    private val config: ServerConfig,
    private val crypto: CryptoService,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = ReentrantLock()
    private val pendingIssuedTokens = LinkedHashMap<String, IssuedDeviceToken>()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val registryFile: File
        get() = File(config.dataDir, "device-tokens.json")

    fun listActive(): List<DeviceTokenRecord> = lock.withLock {
        readAll().filter { it.revokedAt == null }.sortedBy { it.createdAt }
    }

    fun issueToken(name: String, profileId: String? = null): IssuedDeviceToken = lock.withLock {
        val normalized = name.trim().ifEmpty { "TV Device" }
        val normalizedProfileId = profileId?.trim()?.takeIf { it.isNotEmpty() && it != config.defaultProfileId }
        val now = clock()
        val rawToken = crypto.generateToken()
        val tokenHash = crypto.sha256Hex(rawToken)
        val record = DeviceTokenRecord(
            id = UUID.randomUUID().toString(),
            name = normalized,
            tokenHash = tokenHash,
            profileId = normalizedProfileId,
            createdAt = now
        )
        val updated = readAll() + record
        writeAll(updated)
        val issued = IssuedDeviceToken(
            id = record.id,
            name = record.name,
            token = rawToken,
            profileId = record.profileId,
            createdAt = record.createdAt
        )
        pendingIssuedTokens[issued.id] = issued
        issued
    }

    fun consumeIssuedToken(id: String): IssuedDeviceToken? = lock.withLock {
        pendingIssuedTokens.remove(id)
    }

    fun updateProfileBinding(id: String, profileId: String?): DeviceTokenRecord? = lock.withLock {
        val normalizedProfileId = profileId?.trim()?.takeIf { it.isNotEmpty() && it != config.defaultProfileId }
        val records = readAll()
        var updatedRecord: DeviceTokenRecord? = null
        val updated = records.map { rec ->
            if (rec.id == id && rec.revokedAt == null) {
                rec.copy(profileId = normalizedProfileId).also { updatedRecord = it }
            } else {
                rec
            }
        }
        if (updatedRecord != null) {
            writeAll(updated)
        }
        updatedRecord
    }

    fun revokeToken(id: String): Boolean = lock.withLock {
        val now = clock()
        val records = readAll()
        var changed = false
        val updated = records.map { rec ->
            if (rec.id == id && rec.revokedAt == null) {
                changed = true
                rec.copy(revokedAt = now)
            } else {
                rec
            }
        }
        if (changed) {
            writeAll(updated)
        }
        changed
    }

    fun authenticate(rawToken: String): DeviceTokenRecord? = lock.withLock {
        if (rawToken.isBlank()) return null
        val now = clock()
        val tokenHash = crypto.sha256Hex(rawToken.trim())
        val records = readAll()
        val matched = records.firstOrNull { it.tokenHash == tokenHash && it.revokedAt == null } ?: return null
        val updated = records.map { rec ->
            if (rec.id == matched.id) rec.copy(lastUsedAt = now) else rec
        }
        writeAll(updated)
        matched.copy(lastUsedAt = now)
    }

    private fun readAll(): List<DeviceTokenRecord> {
        val file = registryFile
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrDefault("").trim()
        if (raw.isEmpty()) return emptyList()
        return runCatching { json.decodeFromString<List<DeviceTokenRecord>>(raw) }.getOrDefault(emptyList())
    }

    private fun writeAll(records: List<DeviceTokenRecord>) {
        val file = registryFile
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(records))
    }
}
