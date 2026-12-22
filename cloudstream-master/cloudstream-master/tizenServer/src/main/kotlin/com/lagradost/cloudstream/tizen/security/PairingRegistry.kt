package com.lagradost.cloudstream.tizen.security

import com.lagradost.cloudstream.tizen.config.ServerConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

@Serializable
data class PairingRequestRecord(
    val id: String,
    val code: String,
    val deviceName: String,
    val profileId: String? = null,
    val approvalTokenHash: String,
    val createdAt: Long,
    val expiresAt: Long,
    val approvedAt: Long? = null,
    val revokedAt: Long? = null,
    val completedAt: Long? = null,
    val failedApprovalAttempts: Int = 0,
    val lastFailedApprovalAt: Long? = null,
    val issuedDeviceTokenId: String? = null
)

data class StartedPairingRequest(
    val id: String,
    val code: String,
    val approvalToken: String,
    val deviceName: String,
    val profileId: String?,
    val expiresAt: Long,
    val createdAt: Long
)

data class ApprovedPairingRequest(
    val id: String,
    val deviceTokenId: String,
    val profileId: String?,
    val approvedAt: Long,
    val expiresAt: Long
)

data class PairingPollResult(
    val request: PairingRequestRecord,
    val completed: Boolean,
    val issuedToken: IssuedDeviceToken?
)

class PairingRegistry(
    private val config: ServerConfig,
    private val crypto: CryptoService,
    private val deviceTokens: DeviceTokenRegistry,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 5L * 60L * 1000L,
    private val maxFailedPollAttempts: Int = 8
) {
    private val lock = ReentrantLock()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
    private val approvalFailuresByCode = LinkedHashMap<String, Int>()

    private val registryFile: File
        get() = File(config.dataDir, "pairing-requests.json")

    fun start(deviceName: String, profileId: String? = null): StartedPairingRequest = lock.withLock {
        val now = clock()
        val normalizedName = deviceName.trim().ifEmpty { "TV Device" }
        val normalizedProfileId = profileId?.trim()?.takeIf { it.isNotEmpty() && it != config.defaultProfileId }
        val active = pruneLocked(now)
        val code = generateCode(active)
        val approvalToken = crypto.generateToken()
        val record = PairingRequestRecord(
            id = UUID.randomUUID().toString(),
            code = code,
            deviceName = normalizedName,
            profileId = normalizedProfileId,
            approvalTokenHash = crypto.sha256Hex(approvalToken),
            createdAt = now,
            expiresAt = now + ttlMs.coerceAtLeast(10_000L)
        )
        writeAll(active + record)
        StartedPairingRequest(
            id = record.id,
            code = record.code,
            approvalToken = approvalToken,
            deviceName = record.deviceName,
            profileId = record.profileId,
            expiresAt = record.expiresAt,
            createdAt = record.createdAt
        )
    }

    fun listPending(): List<PairingRequestRecord> = lock.withLock {
        val now = clock()
        pruneLocked(now)
            .filter { it.approvedAt == null && it.revokedAt == null }
            .sortedByDescending { it.createdAt }
    }

    fun approve(code: String, profileId: String? = null): ApprovedPairingRequest? = lock.withLock {
        val now = clock()
        val normalizedCode = normalizeCode(code) ?: return null
        val normalizedProfileId = profileId?.trim()?.takeIf { it.isNotEmpty() && it != config.defaultProfileId }
        val records = pruneLocked(now)
        val existing = records.firstOrNull {
            it.code == normalizedCode && it.revokedAt == null && it.approvedAt == null && it.completedAt == null
        }
        if (existing == null) {
            val failures = ((approvalFailuresByCode[normalizedCode] ?: 0) + 1).coerceAtMost(maxFailedPollAttempts)
            approvalFailuresByCode[normalizedCode] = failures
            return null
        }
        approvalFailuresByCode.remove(normalizedCode)
        var approved: ApprovedPairingRequest? = null
        val updated = records.map { record ->
            if (record.id == existing.id) {
                val issued = deviceTokens.issueToken(record.deviceName, normalizedProfileId ?: record.profileId)
                val approvedRecord = record.copy(
                    profileId = normalizedProfileId ?: record.profileId,
                    approvedAt = now,
                    issuedDeviceTokenId = issued.id
                )
                approved = ApprovedPairingRequest(
                    id = approvedRecord.id,
                    deviceTokenId = issued.id,
                    profileId = approvedRecord.profileId,
                    approvedAt = now,
                    expiresAt = approvedRecord.expiresAt
                )
                approvedRecord
            } else {
                record
            }
        }
        if (approved != null) {
            writeAll(updated)
        }
        approved
    }

    fun approvalAttemptsRemaining(code: String): Int {
        val normalizedCode = normalizeCode(code) ?: return maxFailedPollAttempts
        return lock.withLock {
            val failures = approvalFailuresByCode[normalizedCode] ?: 0
            (maxFailedPollAttempts - failures).coerceAtLeast(0)
        }
    }

    fun poll(approvalToken: String): PairingPollResult? = lock.withLock {
        val now = clock()
        val normalizedToken = approvalToken.trim().takeIf { it.isNotEmpty() } ?: return null
        val tokenHash = crypto.sha256Hex(normalizedToken)
        val records = pruneLocked(now)
        var result: PairingPollResult? = null
        var changed = false
        val updated = records.map { record ->
            if (record.approvalTokenHash != tokenHash) {
                return@map record
            }
            if (record.revokedAt != null || record.expiresAt <= now) {
                result = PairingPollResult(record, completed = false, issuedToken = null)
                return@map record
            }
            if (record.approvedAt == null) {
                result = PairingPollResult(record, completed = false, issuedToken = null)
                return@map record
            }
            if (record.completedAt != null) {
                result = PairingPollResult(record, completed = true, issuedToken = null)
                return@map record
            }

            val issuedToken = record.issuedDeviceTokenId?.let(deviceTokens::consumeIssuedToken)
            val completedRecord = record.copy(completedAt = now)
            changed = true
            result = PairingPollResult(completedRecord, completed = true, issuedToken = issuedToken)
            completedRecord
        }
        if (changed) {
            writeAll(updated)
        }
        result
    }

    fun revoke(id: String): Boolean = lock.withLock {
        val now = clock()
        val records = pruneLocked(now)
        var changed = false
        val updated = records.map { record ->
            if (record.id == id && record.revokedAt == null && record.completedAt == null) {
                changed = true
                record.copy(revokedAt = now)
            } else {
                record
            }
        }
        if (changed) {
            writeAll(updated)
        }
        changed
    }

    private fun pruneLocked(now: Long): List<PairingRequestRecord> {
        val current = readAll()
        val kept = current.filterNot { it.expiresAt <= now }
        if (kept.size != current.size) {
            writeAll(kept)
        }
        return kept
    }

    private fun readAll(): List<PairingRequestRecord> {
        val file = registryFile
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrDefault("").trim()
        if (raw.isEmpty()) return emptyList()
        return runCatching { json.decodeFromString<List<PairingRequestRecord>>(raw) }.getOrDefault(emptyList())
    }

    private fun writeAll(records: List<PairingRequestRecord>) {
        val file = registryFile
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(records))
    }

    private fun generateCode(existing: List<PairingRequestRecord>): String {
        repeat(32) {
            val candidate = (100000..999999).random().toString()
            if (existing.none { it.code == candidate }) {
                return candidate
            }
        }
        return (100000 + existing.size % 900000).toString().padStart(6, '0')
    }

    private fun normalizeCode(code: String): String? {
        val digits = code.filter(Char::isDigit)
        return digits.takeIf { it.length == 6 }
    }
}
