package com.lagradost.cloudstream.tizen.m1

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Migrations
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.security.CryptoService
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MigrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createRepos(clock: () -> Long = System::currentTimeMillis): Repositories {
        val dataDir = tempFolder.newFolder("data-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dataDir,
            dbPath = java.io.File(dataDir, "test.db"),
            artworkCacheDir = java.io.File(dataDir, "artwork")
        ).ensureDirectories()
        val crypto = CryptoService(config)
        val db = DatabaseManager(config)
        db.initialize(crypto)
        return Repositories(db, crypto, config, clock)
    }

    @Test
    fun `migration creates all 7 SPEC tables, WAL mode, default profile, and opensources provider`() {
        val repos = createRepos()

        val tables = repos.db.withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    buildSet {
                        while (rs.next()) add(rs.getString(1))
                    }
                }
            }
        }

        val expectedTables = setOf(
            "schema_migrations",
            "profiles",
            "provider_registry",
            "watch_history",
            "watchlist",
            "playback_sessions",
            "telemetry_logs"
        )
        assertTrue(tables.containsAll(expectedTables), "Missing tables: ${expectedTables - tables}")

        assertEquals(Migrations.LATEST_VERSION, repos.db.currentMigrationVersion())

        val journalMode = repos.db.withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA journal_mode;").use { rs ->
                    if (rs.next()) rs.getString(1).lowercase() else ""
                }
            }
        }
        assertEquals("wal", journalMode)

        // Idempotent re-run
        val secondVersion = repos.db.initialize(repos.crypto)
        assertEquals(Migrations.LATEST_VERSION, secondVersion)

        // Default zero-login Family profile
        val defaultProfile = repos.profiles.getProfile("default")
        assertNotNull(defaultProfile)
        assertEquals("Family", defaultProfile.name)
        assertFalse(defaultProfile.isKids)

        // Default opensources provider with encrypted config_json
        val opensources = repos.providers.getProvider("opensources")
        assertNotNull(opensources)
        assertEquals("open", opensources.adapterType)
        assertTrue(opensources.enabled)
        assertEquals("HEALTHY", opensources.healthStatus)

        val rawConfig = repos.providers.getRawEncryptedConfigJson("opensources")
        assertNotNull(rawConfig)
        assertTrue(rawConfig.startsWith("v1:"), "Expected encrypted config_json starting with v1:")
    }

    @Test
    fun `foreign keys are enforced on watch_history`() {
        val repos = createRepos()
        assertFailsWith<SQLException> {
            repos.watchHistory.upsertProgress(
                profileId = "nonexistent-profile",
                canonicalId = "opensources:bbb",
                providerId = "opensources",
                mediaId = "bbb",
                episodeId = null,
                title = "Big Buck Bunny",
                positionMs = 1000L,
                durationMs = 60000L
            )
        }
    }

    @Test
    fun `watch_history enforces unique item_key for movies and distinct episodes`() {
        val repos = createRepos()

        // Movie upsert twice should update single row with item_key = 'MOVIE'
        val m1 = repos.watchHistory.upsertProgress(
            profileId = "default",
            canonicalId = "opensources:bbb",
            providerId = "opensources",
            mediaId = "bbb",
            episodeId = null,
            title = "Big Buck Bunny",
            positionMs = 12_000L,
            durationMs = 596_000L
        )
        assertEquals("MOVIE", m1.itemKey)

        val m2 = repos.watchHistory.upsertProgress(
            profileId = "default",
            canonicalId = "opensources:bbb",
            providerId = "opensources",
            mediaId = "bbb",
            episodeId = "",
            title = "Big Buck Bunny",
            positionMs = 45_000L,
            durationMs = 596_000L
        )
        assertEquals("MOVIE", m2.itemKey)
        assertEquals(45_000L, m2.positionMs)

        // Series episodes should stay distinct
        val ep1 = repos.watchHistory.upsertProgress(
            profileId = "default",
            canonicalId = "jellyfin:series-1",
            providerId = "jellyfin",
            mediaId = "series-1",
            episodeId = "s01e01",
            title = "Pilot",
            positionMs = 30_000L,
            durationMs = 1_200_000L
        )
        val ep2 = repos.watchHistory.upsertProgress(
            profileId = "default",
            canonicalId = "jellyfin:series-1",
            providerId = "jellyfin",
            mediaId = "series-1",
            episodeId = "s01e02",
            title = "Episode 2",
            positionMs = 15_000L,
            durationMs = 1_200_000L
        )
        repos.watchHistory.upsertProgress(
            profileId = "default",
            canonicalId = "jellyfin:series-1",
            providerId = "jellyfin",
            mediaId = "series-1",
            episodeId = "s01e01",
            title = "Pilot",
            positionMs = 90_000L,
            durationMs = 1_200_000L
        )

        assertEquals("s01e01", ep1.itemKey)
        assertEquals("s01e02", ep2.itemKey)

        val seriesRows = repos.watchHistory.listByTitle("default", "jellyfin:series-1")
        assertEquals(2, seriesRows.size)
        assertEquals(90_000L, seriesRows.first { it.itemKey == "s01e01" }.positionMs)
        assertEquals(15_000L, seriesRows.first { it.itemKey == "s01e02" }.positionMs)

        val movieRows = repos.watchHistory.listByTitle("default", "opensources:bbb")
        assertEquals(1, movieRows.size)
    }

    @Test
    fun `playback_sessions stores hashed token and encrypted source_json with TTL and close invalidation`() {
        var now = 1_000_000L
        val repos = createRepos { now }

        val secretSourceJson = """{"url":"https://secret.example.com/stream.m3u8","headers":{"X-Emby-Token":"super-secret"}}"""
        val created = repos.playbackSessions.createSession(
            sourceJson = secretSourceJson,
            deviceId = "tv-1",
            ttlMs = 60_000L
        )

        // Raw DB check: token_hash is SHA-256 (not raw token), source_json is encrypted
        val (storedHash, storedSource) = repos.db.withConnection { conn ->
            conn.prepareStatement("SELECT token_hash, source_json FROM playback_sessions WHERE id = ?").use { ps ->
                ps.setString(1, created.id)
                ps.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    rs.getString("token_hash") to rs.getString("source_json")
                }
            }
        }
        assertEquals(repos.crypto.sha256Hex(created.sessionToken), storedHash)
        assertFalse(storedHash == created.sessionToken)
        assertTrue(storedSource.startsWith("v1:"))
        assertFalse(storedSource.contains("super-secret"))

        // Valid lookup decrypts source_json
        val loaded = repos.playbackSessions.findValidByToken(created.sessionToken)
        assertNotNull(loaded)
        assertEquals(secretSourceJson, loaded.sourceJson)

        // Close invalidation
        assertTrue(repos.playbackSessions.invalidateByToken(created.sessionToken))
        assertNull(repos.playbackSessions.findValidByToken(created.sessionToken))

        // TTL expiry
        val expSession = repos.playbackSessions.createSession(sourceJson = secretSourceJson, ttlMs = 5_000L)
        assertNotNull(repos.playbackSessions.findValidByToken(expSession.sessionToken))
        now += 6_000L
        assertNull(repos.playbackSessions.findValidByToken(expSession.sessionToken))
    }

    @Test
    fun `telemetry_logs redacts secrets before insert and prunes old entries`() {
        var now = 100_000_000L
        val repos = createRepos { now }

        repos.telemetry.insert(
            level = "WARN",
            component = "player",
            message = "Failed GET https://nas.local:8096/Items/1/Stream?api_key=abc123 with Bearer tok_999",
            contextJson = """{"X-Emby-Token":"secret-emby-key"}"""
        )

        val logs = repos.telemetry.listRecent(limit = 10)
        assertEquals(1, logs.size)
        val msg = logs[0].message
        val ctx = logs[0].contextJson.orEmpty()
        assertFalse(msg.contains("abc123"), "URL query api_key leaked: $msg")
        assertFalse(msg.contains("tok_999"), "Bearer token leaked: $msg")
        assertTrue(msg.contains("[REDACTED_URL]"))
        assertTrue(msg.contains("Bearer [REDACTED]"))
        assertFalse(ctx.contains("secret-emby-key"), "Header secret leaked: $ctx")
        assertTrue(ctx.contains("[REDACTED]"))

        // Advance clock past default 7-day retention and insert a fresh log
        now += ServerConfig.DEFAULT_TELEMETRY_RETENTION_MS + 1_000L
        repos.telemetry.insert(level = "INFO", component = "app", message = "Fresh log")
        val afterPrune = repos.telemetry.listRecent(limit = 10)
        assertEquals(1, afterPrune.size)
        assertEquals("Fresh log", afterPrune[0].message)
    }
}
