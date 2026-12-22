package com.lagradost.cloudstream.tizen.db

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.DeviceTokenRegistry
import com.lagradost.cloudstream.tizen.security.PairingRegistry
import com.lagradost.cloudstream.tizen.security.Redactor
import java.sql.ResultSet
import java.sql.Types
import java.util.UUID

data class ProfileRecord(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val isKids: Boolean,
    val preferredLang: String,
    val subtitleLang: String?,
    val subtitleStyle: String?,
    val createdAt: Long
)

data class ProviderRegistryRecord(
    val id: String,
    val adapterType: String,
    val name: String,
    val configJson: String,
    val enabled: Boolean,
    val sha256: String?,
    val healthStatus: String,
    val failureCount: Int,
    val lastError: String?,
    val updatedAt: Long
)

data class WatchHistoryRecord(
    val id: String,
    val profileId: String,
    val canonicalId: String,
    val providerId: String,
    val mediaId: String,
    val episodeId: String?,
    val itemKey: String,
    val title: String,
    val posterUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val updatedAt: Long
)

data class WatchlistRecord(
    val profileId: String,
    val canonicalId: String,
    val title: String,
    val mediaType: String,
    val posterUrl: String?,
    val addedAt: Long
)

data class CreatedPlaybackSession(
    val id: String,
    val sessionToken: String,
    val tokenHash: String,
    val expiresAtEpochMs: Long
)

data class PlaybackSessionRecord(
    val id: String,
    val tokenHash: String,
    val deviceId: String?,
    val sourceJson: String,
    val expiresAt: Long,
    val createdAt: Long
)

data class TelemetryLogRecord(
    val id: Long,
    val deviceId: String?,
    val level: String,
    val component: String,
    val message: String,
    val contextJson: String?,
    val createdAt: Long
)

class ProfileRepository(
    private val db: DatabaseManager,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun listProfiles(): List<ProfileRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, name, avatar_url, is_kids, preferred_lang, subtitle_lang, subtitle_style, created_at
            FROM profiles
            ORDER BY CASE WHEN id = 'default' THEN 0 ELSE 1 END, created_at ASC
            """.trimIndent()
        ).use { ps ->
            ps.executeQuery().use { rs ->
                val result = mutableListOf<ProfileRecord>()
                while (rs.next()) {
                    result += rs.toProfileRecord()
                }
                result
            }
        }
    }

    fun getProfile(id: String): ProfileRecord? = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, name, avatar_url, is_kids, preferred_lang, subtitle_lang, subtitle_style, created_at
            FROM profiles WHERE id = ?
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toProfileRecord() else null }
        }
    }

    fun upsertProfile(
        id: String? = null,
        name: String,
        avatarUrl: String? = null,
        isKids: Boolean = false,
        preferredLang: String = "en",
        subtitleLang: String? = "en",
        subtitleStyle: String? = null
    ): ProfileRecord {
        val profileId = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = clock()
        db.withTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO profiles (id, name, avatar_url, is_kids, preferred_lang, subtitle_lang, subtitle_style, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    avatar_url = excluded.avatar_url,
                    is_kids = excluded.is_kids,
                    preferred_lang = excluded.preferred_lang,
                    subtitle_lang = excluded.subtitle_lang,
                    subtitle_style = excluded.subtitle_style
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, profileId)
                ps.setString(2, name)
                if (avatarUrl != null) ps.setString(3, avatarUrl) else ps.setNull(3, Types.VARCHAR)
                ps.setInt(4, if (isKids) 1 else 0)
                ps.setString(5, preferredLang.ifBlank { "en" })
                if (subtitleLang != null) ps.setString(6, subtitleLang) else ps.setNull(6, Types.VARCHAR)
                if (subtitleStyle != null) ps.setString(7, subtitleStyle) else ps.setNull(7, Types.VARCHAR)
                ps.setLong(8, now)
                ps.executeUpdate()
            }
        }
        return getProfile(profileId)!!
    }

    fun ensureDefaultProfile(): ProfileRecord {
        return getProfile("default") ?: upsertProfile(
            id = "default",
            name = "Family",
            isKids = false,
            preferredLang = "en",
            subtitleLang = "en"
        )
    }

    fun deleteProfile(id: String): Boolean {
        if (id == "default") return false
        return db.withTransaction { conn ->
            conn.prepareStatement("DELETE FROM profiles WHERE id = ?").use { ps ->
                ps.setString(1, id)
                ps.executeUpdate() > 0
            }
        }
    }

    private fun ResultSet.toProfileRecord() = ProfileRecord(
        id = getString("id"),
        name = getString("name"),
        avatarUrl = getString("avatar_url"),
        isKids = getInt("is_kids") != 0,
        preferredLang = getString("preferred_lang"),
        subtitleLang = getString("subtitle_lang"),
        subtitleStyle = getString("subtitle_style"),
        createdAt = getLong("created_at")
    )
}

class ProviderRegistryRepository(
    private val db: DatabaseManager,
    private val crypto: CryptoService,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun listProviders(): List<ProviderRegistryRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, adapter_type, name, config_json, enabled, sha256, health_status, failure_count, last_error, updated_at
            FROM provider_registry
            ORDER BY id ASC
            """.trimIndent()
        ).use { ps ->
            ps.executeQuery().use { rs ->
                val list = mutableListOf<ProviderRegistryRecord>()
                while (rs.next()) {
                    list += rs.toProviderRecord()
                }
                list
            }
        }
    }

    fun getProvider(id: String): ProviderRegistryRecord? = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, adapter_type, name, config_json, enabled, sha256, health_status, failure_count, last_error, updated_at
            FROM provider_registry WHERE id = ?
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toProviderRecord() else null }
        }
    }

    fun getRawEncryptedConfigJson(id: String): String? = db.withConnection { conn ->
        conn.prepareStatement("SELECT config_json FROM provider_registry WHERE id = ?").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString("config_json") else null }
        }
    }

    fun upsertProviderConfig(
        id: String,
        adapterType: String,
        name: String,
        configJson: String,
        enabled: Boolean,
        sha256: String? = null
    ): ProviderRegistryRecord {
        val encryptedConfig = crypto.encrypt(configJson)
        val now = clock()
        db.withTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO provider_registry (id, adapter_type, name, config_json, enabled, sha256, health_status, failure_count, last_error, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'HEALTHY', 0, NULL, ?)
                ON CONFLICT(id) DO UPDATE SET
                    adapter_type = excluded.adapter_type,
                    name = excluded.name,
                    config_json = excluded.config_json,
                    enabled = excluded.enabled,
                    sha256 = excluded.sha256,
                    updated_at = excluded.updated_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, id)
                ps.setString(2, adapterType)
                ps.setString(3, name)
                ps.setString(4, encryptedConfig)
                ps.setInt(5, if (enabled) 1 else 0)
                if (sha256 != null) ps.setString(6, sha256) else ps.setNull(6, Types.VARCHAR)
                ps.setLong(7, now)
                ps.executeUpdate()
            }
        }
        return getProvider(id)!!
    }

    fun updateHealth(
        id: String,
        healthStatus: String,
        failureCount: Int,
        lastError: String? = null
    ): Boolean {
        val redactedError = Redactor.redactNullable(lastError)
        val now = clock()
        return db.withTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE provider_registry
                SET health_status = ?, failure_count = ?, last_error = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, healthStatus)
                ps.setInt(2, failureCount)
                if (redactedError != null) ps.setString(3, redactedError) else ps.setNull(3, Types.VARCHAR)
                ps.setLong(4, now)
                ps.setString(5, id)
                ps.executeUpdate() > 0
            }
        }
    }

    fun setEnabled(id: String, enabled: Boolean): Boolean {
        val now = clock()
        return db.withTransaction { conn ->
            conn.prepareStatement(
                "UPDATE provider_registry SET enabled = ?, updated_at = ? WHERE id = ?"
            ).use { ps ->
                ps.setInt(1, if (enabled) 1 else 0)
                ps.setLong(2, now)
                ps.setString(3, id)
                ps.executeUpdate() > 0
            }
        }
    }

    fun resetHealth(id: String): Boolean {
        return updateHealth(id = id, healthStatus = "HEALTHY", failureCount = 0, lastError = null)
    }

    private fun ResultSet.toProviderRecord(): ProviderRegistryRecord {
        val rawEncrypted = getString("config_json")
        val decryptedConfig = crypto.decrypt(rawEncrypted)
        return ProviderRegistryRecord(
            id = getString("id"),
            adapterType = getString("adapter_type"),
            name = getString("name"),
            configJson = decryptedConfig,
            enabled = getInt("enabled") != 0,
            sha256 = getString("sha256"),
            healthStatus = getString("health_status"),
            failureCount = getInt("failure_count"),
            lastError = getString("last_error"),
            updatedAt = getLong("updated_at")
        )
    }
}

class WatchHistoryRepository(
    private val db: DatabaseManager,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun upsertProgress(
        profileId: String,
        canonicalId: String,
        providerId: String,
        mediaId: String,
        episodeId: String?,
        title: String,
        posterUrl: String? = null,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean = false
    ): WatchHistoryRecord {
        val normalizedEpisodeId = episodeId?.takeIf { it.isNotBlank() }
        val itemKey = computeItemKey(normalizedEpisodeId)
        val now = clock()
        val id = UUID.randomUUID().toString()
        val safePosition = positionMs.coerceAtLeast(0L)
        val safeDuration = durationMs.coerceAtLeast(0L)

        db.withTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO watch_history (
                    id, profile_id, canonical_id, provider_id, media_id, episode_id, item_key,
                    title, poster_url, position_ms, duration_ms, completed, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(profile_id, canonical_id, item_key) DO UPDATE SET
                    provider_id = excluded.provider_id,
                    media_id = excluded.media_id,
                    episode_id = excluded.episode_id,
                    title = excluded.title,
                    poster_url = COALESCE(excluded.poster_url, watch_history.poster_url),
                    position_ms = excluded.position_ms,
                    duration_ms = excluded.duration_ms,
                    completed = excluded.completed,
                    updated_at = excluded.updated_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, id)
                ps.setString(2, profileId)
                ps.setString(3, canonicalId)
                ps.setString(4, providerId)
                ps.setString(5, mediaId)
                if (normalizedEpisodeId != null) ps.setString(6, normalizedEpisodeId) else ps.setNull(6, Types.VARCHAR)
                ps.setString(7, itemKey)
                ps.setString(8, title)
                if (posterUrl != null) ps.setString(9, posterUrl) else ps.setNull(9, Types.VARCHAR)
                ps.setLong(10, safePosition)
                ps.setLong(11, safeDuration)
                ps.setInt(12, if (completed) 1 else 0)
                ps.setLong(13, now)
                ps.executeUpdate()
            }
        }

        return getProgress(profileId, canonicalId, normalizedEpisodeId)!!
    }

    fun getProgress(
        profileId: String,
        canonicalId: String,
        episodeId: String? = null
    ): WatchHistoryRecord? = db.withConnection { conn ->
        val itemKey = computeItemKey(episodeId)
        conn.prepareStatement(
            """
            SELECT id, profile_id, canonical_id, provider_id, media_id, episode_id, item_key,
                   title, poster_url, position_ms, duration_ms, completed, updated_at
            FROM watch_history
            WHERE profile_id = ? AND canonical_id = ? AND item_key = ?
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, profileId)
            ps.setString(2, canonicalId)
            ps.setString(3, itemKey)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toWatchHistoryRecord() else null }
        }
    }

    fun listByTitle(profileId: String, canonicalId: String): List<WatchHistoryRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, profile_id, canonical_id, provider_id, media_id, episode_id, item_key,
                   title, poster_url, position_ms, duration_ms, completed, updated_at
            FROM watch_history
            WHERE profile_id = ? AND canonical_id = ?
            ORDER BY updated_at DESC
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, profileId)
            ps.setString(2, canonicalId)
            ps.executeQuery().use { rs ->
                val list = mutableListOf<WatchHistoryRecord>()
                while (rs.next()) list += rs.toWatchHistoryRecord()
                list
            }
        }
    }

    fun listContinueWatching(profileId: String, limit: Int = 20): List<WatchHistoryRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, profile_id, canonical_id, provider_id, media_id, episode_id, item_key,
                   title, poster_url, position_ms, duration_ms, completed, updated_at
            FROM watch_history
            WHERE profile_id = ? AND completed = 0 AND position_ms > 0
            ORDER BY updated_at DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, profileId)
            ps.setInt(2, limit.coerceIn(1, 100))
            ps.executeQuery().use { rs ->
                val list = mutableListOf<WatchHistoryRecord>()
                while (rs.next()) list += rs.toWatchHistoryRecord()
                list
            }
        }
    }

    fun listRecentByProfile(profileId: String, limit: Int = 200): List<WatchHistoryRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT id, profile_id, canonical_id, provider_id, media_id, episode_id, item_key,
                   title, poster_url, position_ms, duration_ms, completed, updated_at
            FROM watch_history
            WHERE profile_id = ?
            ORDER BY updated_at DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, profileId)
            ps.setInt(2, limit.coerceIn(1, 1000))
            ps.executeQuery().use { rs ->
                val list = mutableListOf<WatchHistoryRecord>()
                while (rs.next()) list += rs.toWatchHistoryRecord()
                list
            }
        }
    }

    fun listCompletedCanonicalIds(profileId: String): Set<String> = db.withConnection { conn ->
        conn.prepareStatement(
            "SELECT DISTINCT canonical_id FROM watch_history WHERE profile_id = ? AND completed = 1"
        ).use { ps ->
            ps.setString(1, profileId)
            ps.executeQuery().use { rs ->
                val set = HashSet<String>()
                while (rs.next()) {
                    set += rs.getString("canonical_id")
                }
                set
            }
        }
    }

    private fun ResultSet.toWatchHistoryRecord() = WatchHistoryRecord(
        id = getString("id"),
        profileId = getString("profile_id"),
        canonicalId = getString("canonical_id"),
        providerId = getString("provider_id"),
        mediaId = getString("media_id"),
        episodeId = getString("episode_id"),
        itemKey = getString("item_key"),
        title = getString("title"),
        posterUrl = getString("poster_url"),
        positionMs = getLong("position_ms"),
        durationMs = getLong("duration_ms"),
        completed = getInt("completed") != 0,
        updatedAt = getLong("updated_at")
    )

    companion object {
        const val MOVIE_ITEM_KEY = "MOVIE"

        fun computeItemKey(episodeId: String?): String =
            episodeId?.takeIf { it.isNotBlank() } ?: MOVIE_ITEM_KEY
    }
}

class WatchlistRepository(
    private val db: DatabaseManager,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun list(profileId: String): List<WatchlistRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT profile_id, canonical_id, title, media_type, poster_url, added_at
            FROM watchlist
            WHERE profile_id = ?
            ORDER BY added_at DESC
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, profileId)
            ps.executeQuery().use { rs ->
                val list = mutableListOf<WatchlistRecord>()
                while (rs.next()) {
                    list += WatchlistRecord(
                        profileId = rs.getString("profile_id"),
                        canonicalId = rs.getString("canonical_id"),
                        title = rs.getString("title"),
                        mediaType = rs.getString("media_type"),
                        posterUrl = rs.getString("poster_url"),
                        addedAt = rs.getLong("added_at")
                    )
                }
                list
            }
        }
    }

    fun add(
        profileId: String,
        canonicalId: String,
        title: String,
        mediaType: String,
        posterUrl: String? = null
    ): WatchlistRecord {
        val now = clock()
        db.withTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO watchlist (profile_id, canonical_id, title, media_type, poster_url, added_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(profile_id, canonical_id) DO UPDATE SET
                    title = excluded.title,
                    media_type = excluded.media_type,
                    poster_url = COALESCE(excluded.poster_url, watchlist.poster_url),
                    added_at = excluded.added_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, profileId)
                ps.setString(2, canonicalId)
                ps.setString(3, title)
                ps.setString(4, mediaType)
                if (posterUrl != null) ps.setString(5, posterUrl) else ps.setNull(5, Types.VARCHAR)
                ps.setLong(6, now)
                ps.executeUpdate()
            }
        }
        return WatchlistRecord(profileId, canonicalId, title, mediaType, posterUrl, now)
    }

    fun remove(profileId: String, canonicalId: String): Boolean = db.withTransaction { conn ->
        conn.prepareStatement(
            "DELETE FROM watchlist WHERE profile_id = ? AND canonical_id = ?"
        ).use { ps ->
            ps.setString(1, profileId)
            ps.setString(2, canonicalId)
            ps.executeUpdate() > 0
        }
    }

    fun contains(profileId: String, canonicalId: String): Boolean = db.withConnection { conn ->
        conn.prepareStatement(
            "SELECT 1 FROM watchlist WHERE profile_id = ? AND canonical_id = ? LIMIT 1"
        ).use { ps ->
            ps.setString(1, profileId)
            ps.setString(2, canonicalId)
            ps.executeQuery().use { rs -> rs.next() }
        }
    }
}

class PlaybackSessionRepository(
    private val db: DatabaseManager,
    private val crypto: CryptoService,
    private val defaultTtlMs: Long = ServerConfig.DEFAULT_SESSION_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun createSession(
        sourceJson: String,
        deviceId: String? = null,
        ttlMs: Long = defaultTtlMs
    ): CreatedPlaybackSession {
        val now = clock()
        val expiresAt = now + ttlMs.coerceAtLeast(1L)
        val id = UUID.randomUUID().toString()
        val rawToken = crypto.generateToken()
        val tokenHash = crypto.sha256Hex(rawToken)
        val encryptedSource = crypto.encrypt(sourceJson)

        db.withTransaction { conn ->
            conn.prepareStatement("DELETE FROM playback_sessions WHERE expires_at < ?").use { ps ->
                ps.setLong(1, now)
                ps.executeUpdate()
            }
            conn.prepareStatement(
                """
                INSERT INTO playback_sessions (id, token_hash, device_id, source_json, expires_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, id)
                ps.setString(2, tokenHash)
                if (deviceId != null) ps.setString(3, deviceId) else ps.setNull(3, Types.VARCHAR)
                ps.setString(4, encryptedSource)
                ps.setLong(5, expiresAt)
                ps.setLong(6, now)
                ps.executeUpdate()
            }
        }

        return CreatedPlaybackSession(
            id = id,
            sessionToken = rawToken,
            tokenHash = tokenHash,
            expiresAtEpochMs = expiresAt
        )
    }

    fun findValidByToken(sessionToken: String): PlaybackSessionRecord? {
        if (sessionToken.isBlank()) return null
        val tokenHash = crypto.sha256Hex(sessionToken)
        return findValidByTokenHash(tokenHash)
    }

    fun findValidByTokenHash(tokenHash: String): PlaybackSessionRecord? {
        val now = clock()
        val row = db.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT id, token_hash, device_id, source_json, expires_at, created_at
                FROM playback_sessions
                WHERE token_hash = ?
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, tokenHash)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) return@withConnection null
                    RawSessionRow(
                        id = rs.getString("id"),
                        tokenHash = rs.getString("token_hash"),
                        deviceId = rs.getString("device_id"),
                        encryptedSourceJson = rs.getString("source_json"),
                        expiresAt = rs.getLong("expires_at"),
                        createdAt = rs.getLong("created_at")
                    )
                }
            }
        } ?: return null

        if (row.expiresAt < now) {
            db.withTransaction { conn ->
                conn.prepareStatement("DELETE FROM playback_sessions WHERE id = ?").use { ps ->
                    ps.setString(1, row.id)
                    ps.executeUpdate()
                }
            }
            return null
        }

        val decryptedSource = crypto.decrypt(row.encryptedSourceJson)
        return PlaybackSessionRecord(
            id = row.id,
            tokenHash = row.tokenHash,
            deviceId = row.deviceId,
            sourceJson = decryptedSource,
            expiresAt = row.expiresAt,
            createdAt = row.createdAt
        )
    }

    fun invalidateByToken(sessionToken: String): Boolean {
        if (sessionToken.isBlank()) return false
        val tokenHash = crypto.sha256Hex(sessionToken)
        return db.withTransaction { conn ->
            conn.prepareStatement("DELETE FROM playback_sessions WHERE token_hash = ?").use { ps ->
                ps.setString(1, tokenHash)
                ps.executeUpdate() > 0
            }
        }
    }

    fun pruneExpired(): Int {
        val now = clock()
        return db.withTransaction { conn ->
            conn.prepareStatement("DELETE FROM playback_sessions WHERE expires_at < ?").use { ps ->
                ps.setLong(1, now)
                ps.executeUpdate()
            }
        }
    }

    fun countActive(): Int {
        val now = clock()
        return db.withConnection { conn ->
            conn.prepareStatement("SELECT COUNT(*) FROM playback_sessions WHERE expires_at >= ?").use { ps ->
                ps.setLong(1, now)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
        }
    }

    private data class RawSessionRow(
        val id: String,
        val tokenHash: String,
        val deviceId: String?,
        val encryptedSourceJson: String,
        val expiresAt: Long,
        val createdAt: Long
    )
}

class TelemetryLogRepository(
    private val db: DatabaseManager,
    private val retentionMs: Long = ServerConfig.DEFAULT_TELEMETRY_RETENTION_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun insert(
        level: String,
        component: String,
        message: String,
        deviceId: String? = null,
        contextJson: String? = null
    ): Long {
        val now = clock()
        val redactedMessage = Redactor.redact(message)
        val redactedContext = Redactor.redactNullable(contextJson)
        val cutoff = now - retentionMs.coerceAtLeast(0L)

        return db.withTransaction { conn ->
            conn.prepareStatement("DELETE FROM telemetry_logs WHERE created_at < ?").use { ps ->
                ps.setLong(1, cutoff)
                ps.executeUpdate()
            }
            conn.prepareStatement(
                """
                INSERT INTO telemetry_logs (device_id, level, component, message, context_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                java.sql.Statement.RETURN_GENERATED_KEYS
            ).use { ps ->
                if (deviceId != null) ps.setString(1, deviceId) else ps.setNull(1, Types.VARCHAR)
                ps.setString(2, level.uppercase())
                ps.setString(3, component)
                ps.setString(4, redactedMessage)
                if (redactedContext != null) ps.setString(5, redactedContext) else ps.setNull(5, Types.VARCHAR)
                ps.setLong(6, now)
                ps.executeUpdate()
                ps.generatedKeys.use { keys ->
                    if (keys.next()) keys.getLong(1) else 0L
                }
            }
        }
    }

    fun listRecent(limit: Int = 100, level: String? = null): List<TelemetryLogRecord> = db.withConnection { conn ->
        val safeLimit = limit.coerceIn(1, 500)
        val sql = if (!level.isNullOrBlank()) {
            """
            SELECT id, device_id, level, component, message, context_json, created_at
            FROM telemetry_logs
            WHERE level = ?
            ORDER BY created_at DESC, id DESC
            LIMIT ?
            """.trimIndent()
        } else {
            """
            SELECT id, device_id, level, component, message, context_json, created_at
            FROM telemetry_logs
            ORDER BY created_at DESC, id DESC
            LIMIT ?
            """.trimIndent()
        }

        conn.prepareStatement(sql).use { ps ->
            if (!level.isNullOrBlank()) {
                ps.setString(1, level.uppercase())
                ps.setInt(2, safeLimit)
            } else {
                ps.setInt(1, safeLimit)
            }
            ps.executeQuery().use { rs ->
                val list = mutableListOf<TelemetryLogRecord>()
                while (rs.next()) {
                    list += TelemetryLogRecord(
                        id = rs.getLong("id"),
                        deviceId = rs.getString("device_id"),
                        level = rs.getString("level"),
                        component = rs.getString("component"),
                        message = rs.getString("message"),
                        contextJson = rs.getString("context_json"),
                        createdAt = rs.getLong("created_at")
                    )
                }
                list
            }
        }
    }

    fun pruneExpired(): Int {
        val cutoff = clock() - retentionMs.coerceAtLeast(0L)
        return db.withTransaction { conn ->
            conn.prepareStatement("DELETE FROM telemetry_logs WHERE created_at < ?").use { ps ->
                ps.setLong(1, cutoff)
                ps.executeUpdate()
            }
        }
    }

    fun countRecent(level: String? = null): Int = db.withConnection { conn ->
        val sql = if (!level.isNullOrBlank()) {
            "SELECT COUNT(*) FROM telemetry_logs WHERE level = ?"
        } else {
            "SELECT COUNT(*) FROM telemetry_logs"
        }
        conn.prepareStatement(sql).use { ps ->
            if (!level.isNullOrBlank()) {
                ps.setString(1, level.uppercase())
            }
            ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }
}

class Repositories(
    val db: DatabaseManager,
    val crypto: CryptoService,
    val config: ServerConfig = ServerConfig(),
    val clock: () -> Long = System::currentTimeMillis
) {
    val profiles = ProfileRepository(db, clock)
    val providers = ProviderRegistryRepository(db, crypto, clock)
    val watchHistory = WatchHistoryRepository(db, clock)
    val watchlist = WatchlistRepository(db, clock)
    val playbackSessions = PlaybackSessionRepository(db, crypto, config.sessionTtlMs, clock)
    val telemetry = TelemetryLogRepository(db, config.telemetryRetentionMs, clock)
    val mediaItems = MediaItemRepository(db)
    val providerItemMap = ProviderItemMapRepository(db)
    val availabilityOffers = AvailabilityOfferRepository(db)
    val mediaAssets = MediaAssetRepository(db)
    val deviceTokens = DeviceTokenRegistry(config, crypto, clock)
    val pairings = PairingRegistry(config, crypto, deviceTokens, clock)
}
