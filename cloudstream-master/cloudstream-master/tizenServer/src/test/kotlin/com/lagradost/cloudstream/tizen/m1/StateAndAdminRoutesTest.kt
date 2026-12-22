package com.lagradost.cloudstream.tizen.m1

import com.lagradost.cloudstream.tizen.api.AdminLogsResponseDto
import com.lagradost.cloudstream.tizen.api.AdminOverviewDto
import com.lagradost.cloudstream.tizen.api.AdminProviderResetResponse
import com.lagradost.cloudstream.tizen.api.CreateProfileRequest
import com.lagradost.cloudstream.tizen.api.DatabaseBackedProviderRuntimeBridge
import com.lagradost.cloudstream.tizen.api.HealthResponseDto
import com.lagradost.cloudstream.tizen.api.JellyfinConfigRequest
import com.lagradost.cloudstream.tizen.api.ProfileDto
import com.lagradost.cloudstream.tizen.api.ProfilesResponseDto
import com.lagradost.cloudstream.tizen.api.ProgressUpdateRequest
import com.lagradost.cloudstream.tizen.api.ProgressUpdateResponse
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeStatus
import com.lagradost.cloudstream.tizen.api.TelemetryLogRequest
import com.lagradost.cloudstream.tizen.api.WatchlistAddRequest
import com.lagradost.cloudstream.tizen.api.WatchlistItemDto
import com.lagradost.cloudstream.tizen.config.FeatureFlags
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.routes.adminRoutes
import com.lagradost.cloudstream.tizen.routes.healthAndStateRoutes
import com.lagradost.cloudstream.tizen.routes.isTrustedLoopbackRemote
import com.lagradost.cloudstream.tizen.security.CryptoService
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.header
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StateAndAdminRoutesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val adminSecret = "test-admin-secret"
    private val consumerToken = "test-device-token"

    private fun setupRepos(
        allowUnsafeAdminNoAuth: Boolean = false,
        featureFlags: FeatureFlags = FeatureFlags(),
        consumerSharedToken: String? = null
    ): Pair<ServerConfig, Repositories> {
        val dataDir = tempFolder.newFolder("routes-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dataDir,
            dbPath = java.io.File(dataDir, "routes.db"),
            artworkCacheDir = java.io.File(dataDir, "artwork"),
            adminSecret = adminSecret,
            consumerSharedToken = consumerSharedToken,
            featureFlags = featureFlags,
            allowUnsafeAdminNoAuth = allowUnsafeAdminNoAuth
        ).ensureDirectories()
        val crypto = CryptoService(config)
        val db = DatabaseManager(config)
        db.initialize(crypto)
        return config to Repositories(db, crypto, config)
    }

    private fun withM1App(
        allowUnsafeAdminNoAuth: Boolean = false,
        featureFlags: FeatureFlags = FeatureFlags(),
        consumerSharedToken: String? = null,
        block: suspend ApplicationTestBuilder.(ServerConfig, Repositories) -> Unit
    ) = testApplication {
        val (config, repos) = setupRepos(
            allowUnsafeAdminNoAuth = allowUnsafeAdminNoAuth,
            featureFlags = featureFlags,
            consumerSharedToken = consumerSharedToken
        )
        val bridge = DatabaseBackedProviderRuntimeBridge(repos)
        val artworkCache = ArtworkCache(config, repos.crypto)
        application {
            install(ContentNegotiation) {
                json(json)
            }
            routing {
                healthAndStateRoutes(config, repos, bridge)
                adminRoutes(config, repos, bridge, artworkCache = artworkCache)
            }
        }
        block(config, repos)
    }

    private fun withM1App(
        allowUnsafeAdminNoAuth: Boolean = false,
        featureFlags: FeatureFlags = FeatureFlags(),
        consumerSharedToken: String? = null,
        block: suspend ApplicationTestBuilder.() -> Unit
    ) = withM1App(
        allowUnsafeAdminNoAuth = allowUnsafeAdminNoAuth,
        featureFlags = featureFlags,
        consumerSharedToken = consumerSharedToken
    ) { _, _ ->
        block()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.withAdminAuth() {
        header("X-Admin-Secret", adminSecret)
    }

    private fun io.ktor.client.request.HttpRequestBuilder.withConsumerAuth() {
        header("X-Device-Token", consumerToken)
    }

    @Test
    fun `health and profiles endpoints work with default Family profile`() = withM1App { config, _ ->
        val healthResp = client.get("/api/v2/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val health = json.decodeFromString<HealthResponseDto>(healthResp.bodyAsText())
        assertEquals("ok", health.status)
        assertEquals(config.serverVersion, health.version)
        assertEquals(com.lagradost.cloudstream.tizen.db.Migrations.LATEST_VERSION, health.dbMigrationVersion)
        assertEquals("default", health.defaultProfileId)
        assertTrue(health.providers.any { it.id == "opensources" && it.enabled && it.kind == "OPEN_SOURCE" })

        val profilesResp = client.get("/api/v2/profiles")
        assertEquals(HttpStatusCode.OK, profilesResp.status)
        val profiles = json.decodeFromString<ProfilesResponseDto>(profilesResp.bodyAsText())
        assertEquals("default", profiles.activeProfileId)
        assertEquals(1, profiles.profiles.size)
        assertEquals("Family", profiles.profiles.first().name)

        val createResp = client.post("/api/v2/profiles") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CreateProfileRequest(id = "kids", name = "Kids", isKids = true)))
        }
        assertEquals(HttpStatusCode.Created, createResp.status)
        val created = json.decodeFromString<ProfileDto>(createResp.bodyAsText())
        assertEquals("kids", created.id)
        assertTrue(created.isKids)
    }

    @Test
    fun `watchlist and history progress endpoints persist state cleanly`() = withM1App { _, repos ->
        // Watchlist add -> list -> delete
        val addResp = client.post("/api/v2/watchlist") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    WatchlistAddRequest(
                        canonicalId = "opensources:sintel",
                        title = "Sintel",
                        mediaType = "MOVIE",
                        posterArtworkToken = "abcdef123456"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, addResp.status)

        val listResp = client.get("/api/v2/watchlist?profileId=default")
        assertEquals(HttpStatusCode.OK, listResp.status)
        val items = json.decodeFromString<List<WatchlistItemDto>>(listResp.bodyAsText())
        assertEquals(1, items.size)
        assertEquals("opensources:sintel", items[0].canonicalId)
        assertEquals("abcdef123456", items[0].posterArtworkToken)
        assertEquals("/api/v2/artwork/abcdef123456?w=300", items[0].posterArtworkUrl)

        val delResp = client.delete("/api/v2/watchlist?profileId=default&canonicalId=opensources:sintel")
        assertEquals(HttpStatusCode.OK, delResp.status)
        assertTrue(repos.watchlist.list("default").isEmpty())

        // Progress movie + episode
        val movieProg = client.post("/api/v2/history/progress") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        canonicalId = "opensources:bbb",
                        providerId = "opensources",
                        mediaId = "bbb",
                        title = "Big Buck Bunny",
                        positionMs = 15_000L,
                        durationMs = 596_000L
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, movieProg.status)
        val movieBody = json.decodeFromString<ProgressUpdateResponse>(movieProg.bodyAsText())
        assertEquals("MOVIE", movieBody.itemKey)

        val epProg = client.post("/api/v2/history/progress") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        canonicalId = "jellyfin:show1",
                        providerId = "jellyfin",
                        mediaId = "show1",
                        episodeId = "ep-101",
                        title = "Episode 1",
                        positionMs = 22_000L,
                        durationMs = 1_500_000L
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, epProg.status)
        val epBody = json.decodeFromString<ProgressUpdateResponse>(epProg.bodyAsText())
        assertEquals("ep-101", epBody.itemKey)
    }

    @Test
    fun `telemetry log redacts secrets and admin endpoints manage Jellyfin and circuit breaker reset`() = withM1App { _, repos ->
        // Telemetry log with secrets
        val logResp = client.post("/api/v2/telemetry/log") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    TelemetryLogRequest(
                        deviceId = "samsung-20tv",
                        playbackSessionId = "playback-session-123",
                        level = "ERROR",
                        component = "avplay",
                        message = "Stream error at https://192.168.1.50:8096/Videos/1/stream.mp4?api_key=jf_key_123 Bearer jwt_secret",
                        contextJson = """{"X-Emby-Token":"emby_tok_999"}"""
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.Accepted, logResp.status)
        assertTrue(logResp.bodyAsText().contains("\"playbackSessionId\":\"playback-session-123\""))

        val adminLogsResp = client.get("/admin/logs?format=json") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, adminLogsResp.status)
        val adminLogs = json.decodeFromString<AdminLogsResponseDto>(adminLogsResp.bodyAsText())
        assertEquals(1, adminLogs.logs.size)
        assertEquals("playback-session-123", adminLogs.logs[0].playbackSessionId)
        assertFalse(adminLogs.logs[0].message.contains("jf_key_123"))
        assertFalse(adminLogs.logs[0].message.contains("jwt_secret"))
        assertFalse(adminLogs.logs[0].contextJson.orEmpty().contains("emby_tok_999"))

        // Configure Jellyfin via /admin/providers/jellyfin
        val jfResp = client.post("/admin/providers/jellyfin") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    JellyfinConfigRequest(
                        serverUrl = "http://192.168.1.50:8096",
                        apiKey = "super-secret-jellyfin-key",
                        userId = "user-1",
                        enabled = true
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, jfResp.status)
        val jfStatus = json.decodeFromString<ProviderRuntimeStatus>(jfResp.bodyAsText())
        assertEquals("jellyfin", jfStatus.id)
        assertEquals("PERSONAL_LIBRARY", jfStatus.kind)
        assertTrue(jfStatus.enabled)

        // Verify encrypted at rest in DB and not leaked in /admin HTML
        val rawDbConfig = repos.providers.getRawEncryptedConfigJson("jellyfin")
        assertNotNull(rawDbConfig)
        assertTrue(rawDbConfig.startsWith("v1:"))
        assertFalse(rawDbConfig.contains("super-secret-jellyfin-key"))

        val adminHtml = client.get("/admin") {
            withAdminAuth()
        }.bodyAsText()
        assertTrue(adminHtml.contains("Universal Entertainment Hub"))
        assertFalse(adminHtml.contains("super-secret-jellyfin-key"))

        val adminJson = json.decodeFromString<AdminOverviewDto>(client.get("/admin?format=json") {
            withAdminAuth()
        }.bodyAsText())
        assertTrue(adminJson.providers.any { it.id == "jellyfin" })

        // Simulate CIRCUIT_OPEN and reset via /admin/providers/{id}/reset
        repos.providers.updateHealth("jellyfin", "CIRCUIT_OPEN", 5, "Connection failed at http://192.168.1.50:8096")
        val resetResp = client.post("/admin/providers/jellyfin/reset") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, resetResp.status)
        val resetBody = json.decodeFromString<AdminProviderResetResponse>(resetResp.bodyAsText())
        assertTrue(resetBody.reset)
        assertEquals("HEALTHY", resetBody.provider?.healthStatus)
        assertEquals(0, resetBody.provider?.failureCount)
    }

    @Test
    fun `admin endpoints require configured secret by default`() = withM1App {
        val noAuthResp = client.get("/admin?format=json")
        assertEquals(HttpStatusCode.Unauthorized, noAuthResp.status)

        val wrongSecretResp = client.get("/admin?format=json") {
            header("X-Admin-Secret", "wrong-secret")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrongSecretResp.status)

        val okResp = client.get("/admin?format=json") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, okResp.status)
    }

    @Test
    fun `admin ops endpoints expose artwork cache stats clear and prune expired data`() = withM1App { config, repos ->
        val artworkToken = ArtworkCache(config, repos.crypto).registerArtwork("https://example.com/poster.jpg")
        assertNotNull(artworkToken)

        val cacheStatsResp = client.get("/admin/cache/artwork") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, cacheStatsResp.status)
        assertTrue(cacheStatsResp.bodyAsText().contains("\"totalFiles\":"))

        repos.telemetry.insert(
            level = "INFO",
            component = "test",
            message = "fresh"
        )
        repos.db.withTransaction { conn ->
            conn.prepareStatement(
                "INSERT INTO playback_sessions (id, token_hash, device_id, source_json, expires_at, created_at) VALUES (?, ?, ?, ?, ?, ?)"
            ).use { ps ->
                ps.setString(1, "expired-session")
                ps.setString(2, "expired-token-hash")
                ps.setString(3, "tv-1")
                ps.setString(4, repos.crypto.encrypt("{}"))
                ps.setLong(5, 1L)
                ps.setLong(6, 1L)
                ps.executeUpdate()
            }
            conn.prepareStatement(
                "INSERT INTO telemetry_logs (device_id, level, component, message, context_json, created_at) VALUES (?, ?, ?, ?, ?, ?)"
            ).use { ps ->
                ps.setString(1, "tv-1")
                ps.setString(2, "INFO")
                ps.setString(3, "test")
                ps.setString(4, "old log")
                ps.setString(5, null)
                ps.setLong(6, 1L)
                ps.executeUpdate()
            }
        }

        val pruneResp = client.post("/admin/maintenance/prune") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, pruneResp.status)
        val pruneBody = pruneResp.bodyAsText()
        assertTrue(pruneBody.contains("\"playbackSessionsDeleted\":1"))
        assertTrue(pruneBody.contains("\"telemetryLogsDeleted\":1"))

        val clearResp = client.post("/admin/cache/artwork/clear") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, clearResp.status)
        assertTrue(clearResp.bodyAsText().contains("\"cleared\":true"))

        val cacheStatsAfterResp = client.get("/admin/cache/artwork") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, cacheStatsAfterResp.status)
        assertTrue(cacheStatsAfterResp.bodyAsText().contains("\"totalFiles\":0"))
    }

    @Test
    fun `admin ops endpoints remain admin protected`() = withM1App {
        val noAuthCacheStats = client.get("/admin/cache/artwork")
        assertEquals(HttpStatusCode.Unauthorized, noAuthCacheStats.status)

        val noAuthClear = client.post("/admin/cache/artwork/clear")
        assertEquals(HttpStatusCode.Unauthorized, noAuthClear.status)

        val noAuthPrune = client.post("/admin/maintenance/prune")
        assertEquals(HttpStatusCode.Unauthorized, noAuthPrune.status)

        val noAuthBackup = client.post("/admin/backup/create")
        assertEquals(HttpStatusCode.Unauthorized, noAuthBackup.status)

        val noAuthBackupList = client.get("/admin/backups")
        assertEquals(HttpStatusCode.Unauthorized, noAuthBackupList.status)

        val noAuthRestorePlan = client.post("/admin/restore/plan") {
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"restore-verify.db"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, noAuthRestorePlan.status)

        val noAuthRestoreApply = client.post("/admin/restore/apply") {
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"restore-verify.db"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, noAuthRestoreApply.status)
    }

    @Test
    fun `admin backup create exports a sqlite snapshot inside data dir`() = withM1App { config, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)

        val backupResp = client.post("/admin/backup/create") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, backupResp.status)
        val body = backupResp.bodyAsText()
        assertTrue(body.contains("\"created\":true"))
        assertTrue(body.contains("\"migrationVersion\":2"))

        val backupDir = File(config.dataDir, "backups")
        val backups = backupDir.listFiles().orEmpty()
        assertEquals(1, backups.size)
        val backupFile = backups.first()
        assertTrue(backupFile.isFile)
        assertTrue(backupFile.length() > 0L)

        val backupDb = DatabaseManager(backupFile)
        assertEquals(2, backupDb.currentMigrationVersion())
        val copiedKids = backupDb.withConnection { conn ->
            conn.prepareStatement("SELECT COUNT(*) FROM profiles WHERE id = ?").use { ps ->
                ps.setString(1, "kids")
                ps.executeQuery().use { rs ->
                    if (rs.next()) rs.getInt(1) else 0
                }
            }
        }
        assertEquals(1, copiedKids)

        val backupListResp = client.get("/admin/backups") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, backupListResp.status)
        val backupListBody = backupListResp.bodyAsText()
        assertTrue(backupListBody.contains("tizen-hub-backup-"))
        assertTrue(backupListBody.contains("\"recognized\":true"))
        assertTrue(backupListBody.contains("\"migrationVersion\":2"))

        val adminHtml = client.get("/admin") {
            withAdminAuth()
            header("Accept", "text/html")
        }.bodyAsText()
        assertTrue(adminHtml.contains("Create Backup Snapshot"))
        assertTrue(adminHtml.contains(backupFile.name))
    }

    @Test
    fun `admin restore verify validates a recognized database copy inside data dir`() = withM1App { config, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val backupFile = File(config.dataDir, "restore-verify.db")
        config.dbPath.copyTo(backupFile, overwrite = true)

        val verifyResp = client.post("/admin/restore/verify") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${backupFile.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.OK, verifyResp.status)
        val body = verifyResp.bodyAsText()
        assertTrue(body.contains("\"verified\":true"))
        assertTrue(body.contains("\"recognized\":true"))
        assertTrue(body.contains("\"migratedVersion\":2"))
        assertTrue(body.contains("\"integrityCheck\":\"ok\""))
    }

    @Test
    fun `admin restore plan returns apply-ready paths and steps without mutating live db`() = withM1App { config, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val backupFile = File(config.dataDir, "restore-plan.db")
        config.dbPath.copyTo(backupFile, overwrite = true)
        val liveDbBytesBefore = config.dbPath.readBytes()

        val planResp = client.post("/admin/restore/plan") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${backupFile.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.OK, planResp.status)
        val body = planResp.bodyAsText()
        assertTrue(body.contains("\"planned\":true"))
        assertTrue(body.contains("\"applyReady\":true"))
        assertTrue(body.contains("\"requiresDowntime\":true"))
        assertTrue(body.contains("\"candidateMigrationVersion\":2"))
        assertTrue(body.contains("\"integrityCheck\":\"ok\""))
        assertTrue(body.contains("pre-restore-live-backup-"))
        assertTrue(body.contains("restore-staging"))
        assertTrue(body.contains("Create a safety backup of the current live database"))

        assertTrue(config.dbPath.readBytes().contentEquals(liveDbBytesBefore))
        val stagedDir = File(config.dataDir, "restore-staging")
        assertTrue(stagedDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `admin restore apply swaps live db and preserves prior live db as safety backup`() = withM1App { config, repos ->
        repos.profiles.upsertProfile(id = "live-only", name = "Live Only", isKids = false)

        val candidateDir = tempFolder.newFolder("restore-source-${System.nanoTime()}")
        val candidateConfig = config.copy(
            dataDir = candidateDir,
            dbPath = File(candidateDir, "candidate.db"),
            artworkCacheDir = File(candidateDir, "artwork")
        ).ensureDirectories()
        val candidateCrypto = CryptoService(candidateConfig)
        val candidateDb = DatabaseManager(candidateConfig)
        candidateDb.initialize(candidateCrypto)
        val candidateRepos = Repositories(candidateDb, candidateCrypto, candidateConfig)
        candidateRepos.profiles.upsertProfile(id = "restored-only", name = "Restored Only", isKids = true)

        val candidateCopy = File(config.dataDir, "restore-apply.db")
        candidateConfig.dbPath.copyTo(candidateCopy, overwrite = true)

        val applyResp = client.post("/admin/restore/apply") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${candidateCopy.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.OK, applyResp.status)
        val body = applyResp.bodyAsText()
        assertTrue(body.contains("\"applied\":true"))
        assertTrue(body.contains("\"rolledBack\":false"))
        assertTrue(body.contains("pre-restore-live-backup-"))

        val liveDbAfter = DatabaseManager(config)
        assertEquals(2, liveDbAfter.currentMigrationVersion())
        val restoredOnlyCount = liveDbAfter.withConnection { conn ->
            conn.prepareStatement("SELECT COUNT(*) FROM profiles WHERE id = ?").use { ps ->
                ps.setString(1, "restored-only")
                ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
        }
        val liveOnlyCountAfter = liveDbAfter.withConnection { conn ->
            conn.prepareStatement("SELECT COUNT(*) FROM profiles WHERE id = ?").use { ps ->
                ps.setString(1, "live-only")
                ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
        }
        assertEquals(1, restoredOnlyCount)
        assertEquals(0, liveOnlyCountAfter)

        val safetyBackups = File(config.dataDir, "backups").listFiles { file ->
            file.isFile && file.name.startsWith("pre-restore-live-backup-")
        }.orEmpty()
        assertEquals(1, safetyBackups.size)
        val safetyDb = DatabaseManager(safetyBackups.first())
        val liveOnlyCountBefore = safetyDb.withConnection { conn ->
            conn.prepareStatement("SELECT COUNT(*) FROM profiles WHERE id = ?").use { ps ->
                ps.setString(1, "live-only")
                ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
        }
        val restoredOnlyInBackup = safetyDb.withConnection { conn ->
            conn.prepareStatement("SELECT COUNT(*) FROM profiles WHERE id = ?").use { ps ->
                ps.setString(1, "restored-only")
                ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
        }
        assertEquals(1, liveOnlyCountBefore)
        assertEquals(0, restoredOnlyInBackup)
        assertTrue(File(config.dataDir, "restore-staging").listFiles().isNullOrEmpty())
    }

    @Test
    fun `admin restore verify rejects files outside configured data dir and invalid content`() = withM1App { config, _ ->
        val outsideFile = tempFolder.newFile("outside-restore.db")
        config.dbPath.copyTo(outsideFile, overwrite = true)
        val outsideResp = client.post("/admin/restore/verify") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${outsideFile.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, outsideResp.status)
        assertTrue(outsideResp.bodyAsText().contains("RESTORE_VERIFY_PATH_FORBIDDEN"))

        val invalidFile = File(config.dataDir, "not-a-db.txt")
        invalidFile.writeText("not a sqlite database")
        val invalidResp = client.post("/admin/restore/verify") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${invalidFile.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalidResp.status)
        assertTrue(invalidResp.bodyAsText().contains("\"recognized\":false"))
    }

    @Test
    fun `admin restore plan rejects files outside configured data dir and invalid content`() = withM1App { config, _ ->
        val outsideFile = tempFolder.newFile("outside-restore-plan.db")
        config.dbPath.copyTo(outsideFile, overwrite = true)
        val outsideResp = client.post("/admin/restore/plan") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${outsideFile.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, outsideResp.status)
        assertTrue(outsideResp.bodyAsText().contains("RESTORE_PLAN_PATH_FORBIDDEN"))

        val invalidFile = File(config.dataDir, "not-a-restore-plan-db.txt")
        invalidFile.writeText("not a sqlite database")
        val invalidResp = client.post("/admin/restore/plan") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"${invalidFile.absolutePath.replace("\\", "\\\\")}"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalidResp.status)
        assertTrue(invalidResp.bodyAsText().contains("\"planned\":false"))
        assertTrue(invalidResp.bodyAsText().contains("\"applyReady\":false"))
    }

    @Test
    fun `admin restore verify remains admin protected`() = withM1App {
        val noAuth = client.post("/admin/restore/verify") {
            contentType(ContentType.Application.Json)
            setBody("""{"dbPath":"restore-verify.db"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, noAuth.status)
    }

    @Test
    fun `unsafe local admin bypass ignores forwarded headers and still requires admin secret for non-loopback peers`() = withM1App(
        allowUnsafeAdminNoAuth = true
    ) {
        val spoofedLocalResp = client.get("/admin?format=json") {
            header("X-Forwarded-For", "127.0.0.1")
            header("X-Real-IP", "127.0.0.1")
            header("Host", "localhost")
        }
        assertEquals(HttpStatusCode.Unauthorized, spoofedLocalResp.status)
    }

    @Test
    fun `trusted loopback detection only accepts real loopback addresses`() {
        assertTrue(isTrustedLoopbackRemote("127.0.0.1"))
        assertTrue(isTrustedLoopbackRemote("::1"))
        assertFalse(isTrustedLoopbackRemote("localhost"))
        assertFalse(isTrustedLoopbackRemote("192.168.1.10"))
        assertFalse(isTrustedLoopbackRemote(""))
        assertFalse(isTrustedLoopbackRemote(null))
    }

    @Test
    fun `plugin repository and installation routes stay disabled during in-process plugin mode`() = withM1App {
        val repoResp = client.post("/admin/repos") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("{\"url\":\"https://example.com/repo.json\"}")
        }
        assertEquals(HttpStatusCode.Forbidden, repoResp.status)
        assertTrue(repoResp.bodyAsText().contains("PLUGIN_REPOSITORIES_DISABLED"))

        val installResp = client.post("/admin/plugins/install") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("{\"url\":\"https://example.com/plugin.jar\",\"internalName\":\"example\",\"repositoryUrl\":\"https://example.com/repo.json\"}")
        }
        assertEquals(HttpStatusCode.Forbidden, installResp.status)
        assertTrue(installResp.bodyAsText().contains("PLUGIN_INSTALL_DISABLED"))
    }

    @Test
    fun `admin login issues session cookie and html admin can be opened without header afterwards`() = withM1App {
        val loginPage = client.get("/admin/login")
        assertEquals(HttpStatusCode.OK, loginPage.status)
        assertTrue(loginPage.bodyAsText().contains("Sign in with the configured administrator secret"))

        val loginResp = client.submitForm(
            url = "/admin/login",
            formParameters = Parameters.build {
                append("adminSecret", adminSecret)
            }
        )
        assertEquals(HttpStatusCode.Found, loginResp.status)
        val sessionCookie = loginResp.headers.getAll("Set-Cookie").orEmpty()
            .firstOrNull { it.startsWith("tizen_admin_session=") }
        assertNotNull(sessionCookie)

        val cookieValue = sessionCookie.substringAfter("tizen_admin_session=").substringBefore(';')
        val adminResp = client.get("/admin") {
            header("Cookie", "tizen_admin_session=$cookieValue")
            header("Accept", "text/html")
        }
        assertEquals(HttpStatusCode.OK, adminResp.status)
        assertTrue(adminResp.bodyAsText().contains("Universal Entertainment Hub"))
    }

    @Test
    fun `session-backed admin form posts require csrf token while header-auth json posts remain allowed`() = withM1App { _, _ ->
        val loginResp = client.submitForm(
            url = "/admin/login",
            formParameters = Parameters.build {
                append("adminSecret", adminSecret)
            }
        )
        assertEquals(HttpStatusCode.Found, loginResp.status)
        val sessionCookie = loginResp.headers.getAll("Set-Cookie").orEmpty()
            .firstOrNull { it.startsWith("tizen_admin_session=") }
        assertNotNull(sessionCookie)
        val cookieValue = sessionCookie.substringAfter("tizen_admin_session=").substringBefore(';')

        val adminPage = client.get("/admin") {
            header("Cookie", "tizen_admin_session=$cookieValue")
            header("Accept", "text/html")
        }
        assertEquals(HttpStatusCode.OK, adminPage.status)
        val html = adminPage.bodyAsText()
        val csrfToken = Regex("""name="csrfToken" value="([^"]+)"""")
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
        assertNotNull(csrfToken)

        val missingCsrfLogout = client.submitForm(
            url = "/admin/logout",
            formParameters = Parameters.Empty
        ) {
            header("Cookie", "tizen_admin_session=$cookieValue")
            header("Accept", "text/html")
        }
        assertEquals(HttpStatusCode.Forbidden, missingCsrfLogout.status)
        assertTrue(missingCsrfLogout.bodyAsText().contains("CSRF validation failed"))

        val validCsrfLogout = client.submitForm(
            url = "/admin/logout",
            formParameters = Parameters.build {
                append("csrfToken", csrfToken)
            }
        ) {
            header("Cookie", "tizen_admin_session=$cookieValue")
            header("Accept", "text/html")
        }
        assertEquals(HttpStatusCode.Found, validCsrfLogout.status)

        val headerAuthJson = client.post("/admin/consumer-devices") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Header Auth TV"}""")
        }
        assertEquals(HttpStatusCode.OK, headerAuthJson.status)
    }

    @Test
    fun `consumer auth feature gates non-health v2 endpoints but preserves health`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true),
        consumerSharedToken = consumerToken
    ) {
        val healthResp = client.get("/api/v2/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)

        val unauthorizedProfiles = client.get("/api/v2/profiles")
        assertEquals(HttpStatusCode.Unauthorized, unauthorizedProfiles.status)
        assertTrue(unauthorizedProfiles.bodyAsText().contains("CONSUMER_AUTH_REQUIRED"))

        val authorizedProfiles = client.get("/api/v2/profiles") {
            withConsumerAuth()
        }
        assertEquals(HttpStatusCode.OK, authorizedProfiles.status)
    }

    @Test
    fun `registered consumer device tokens authorize requests and can be revoked`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        val issued = repos.deviceTokens.issueToken("Living Room TV")

        val authorizedProfiles = client.get("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, authorizedProfiles.status)

        val listResp = client.get("/admin/consumer-devices") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, listResp.status)
        assertTrue(listResp.bodyAsText().contains("Living Room TV"))

        val revokeResp = client.post("/admin/consumer-devices/${issued.id}/revoke") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, revokeResp.status)
        assertTrue(revokeResp.bodyAsText().contains("\"revoked\":true"))

        val rejectedProfiles = client.get("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Unauthorized, rejectedProfiles.status)
    }

    @Test
    fun `admin can rebind and unbind consumer device tokens`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val issued = repos.deviceTokens.issueToken("Living Room TV")

        val bindResp = client.post("/admin/consumer-devices/${issued.id}/binding") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"profileId":"kids"}""")
        }
        assertEquals(HttpStatusCode.OK, bindResp.status)
        assertTrue(bindResp.bodyAsText().contains("\"updated\":true"))
        assertTrue(bindResp.bodyAsText().contains("\"profileId\":\"kids\""))

        val listBoundResp = client.get("/admin/consumer-devices") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, listBoundResp.status)
        assertTrue(listBoundResp.bodyAsText().contains("\"profileId\":\"kids\""))

        val unbindResp = client.post("/admin/consumer-devices/${issued.id}/binding") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, unbindResp.status)
        assertTrue(unbindResp.bodyAsText().contains("\"updated\":true"))
        assertTrue(unbindResp.bodyAsText().contains("\"profileId\":null"))

        val listUnboundResp = client.get("/admin/consumer-devices") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, listUnboundResp.status)
        assertFalse(listUnboundResp.bodyAsText().contains("\"profileId\":\"kids\""))
    }

    @Test
    fun `admin device-token rebinding validates target profile and token existence`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        val issued = repos.deviceTokens.issueToken("Living Room TV")

        val missingProfileResp = client.post("/admin/consumer-devices/${issued.id}/binding") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"profileId":"missing"}""")
        }
        assertEquals(HttpStatusCode.NotFound, missingProfileResp.status)
        assertTrue(missingProfileResp.bodyAsText().contains("PROFILE_NOT_FOUND"))

        val missingTokenResp = client.post("/admin/consumer-devices/missing-device-id/binding") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.NotFound, missingTokenResp.status)
        assertTrue(missingTokenResp.bodyAsText().contains("DEVICE_TOKEN_NOT_FOUND"))
    }

    @Test
    fun `rebinding a consumer device token changes legacy v2 profile access immediately`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val issued = repos.deviceTokens.issueToken("Living Room TV")

        val initialDefault = client.get("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, initialDefault.status)
        assertTrue(initialDefault.bodyAsText().contains("\"activeProfileId\":\"default\""))

        val bindResp = client.post("/admin/consumer-devices/${issued.id}/binding") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody("""{"profileId":"kids"}""")
        }
        assertEquals(HttpStatusCode.OK, bindResp.status)

        val boundProfiles = client.get("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, boundProfiles.status)
        assertTrue(boundProfiles.bodyAsText().contains("\"activeProfileId\":\"kids\""))

        val rejectDefault = client.get("/api/v2/watchlist?profileId=default") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Forbidden, rejectDefault.status)
        assertTrue(rejectDefault.bodyAsText().contains("DEVICE_PROFILE_MISMATCH"))
    }

    @Test
    fun `consumer auth limits unbound legacy v2 access to default profile only`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val issued = repos.deviceTokens.issueToken("Living Room TV")

        val profilesResp = client.get("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, profilesResp.status)
        val profiles = json.decodeFromString<ProfilesResponseDto>(profilesResp.bodyAsText())
        assertEquals("default", profiles.activeProfileId)
        assertEquals(listOf("default"), profiles.profiles.map { it.id })

        val forbiddenWatchlist = client.get("/api/v2/watchlist?profileId=kids") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Forbidden, forbiddenWatchlist.status)
        assertTrue(forbiddenWatchlist.bodyAsText().contains("PROFILE_ADMIN_REQUIRED"))

        val forbiddenProgress = client.post("/api/v2/history/progress") {
            header("X-Device-Token", issued.token)
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    ProgressUpdateRequest(
                        profileId = "kids",
                        canonicalId = "opensources:bbb",
                        providerId = "opensources",
                        mediaId = "bbb",
                        title = "Big Buck Bunny",
                        positionMs = 15_000L,
                        durationMs = 596_000L
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.Forbidden, forbiddenProgress.status)
        assertTrue(forbiddenProgress.bodyAsText().contains("DEVICE_PROFILE_MISMATCH"))
    }

    @Test
    fun `bound consumer device token can access only its assigned profile on legacy v2 routes`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)
        val issued = repos.deviceTokens.issueToken("Kids TV", "kids")

        val profilesResp = client.get("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.OK, profilesResp.status)
        val profiles = json.decodeFromString<ProfilesResponseDto>(profilesResp.bodyAsText())
        assertEquals("kids", profiles.activeProfileId)
        assertEquals(listOf("kids"), profiles.profiles.map { it.id })

        val allowedWatchlist = client.post("/api/v2/watchlist") {
            header("X-Device-Token", issued.token)
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    WatchlistAddRequest(
                        profileId = "kids",
                        canonicalId = "opensources:sintel",
                        title = "Sintel",
                        mediaType = "MOVIE"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, allowedWatchlist.status)

        val rejectedDefault = client.get("/api/v2/watchlist?profileId=default") {
            header("X-Device-Token", issued.token)
        }
        assertEquals(HttpStatusCode.Forbidden, rejectedDefault.status)
        assertTrue(rejectedDefault.bodyAsText().contains("DEVICE_PROFILE_MISMATCH"))
    }

    @Test
    fun `admin auth can manage non-default profiles through legacy v2 routes when consumer auth is enabled`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        repos.profiles.upsertProfile(id = "kids", name = "Kids", isKids = true)

        val createProfileResp = client.post("/api/v2/profiles") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CreateProfileRequest(id = "teens", name = "Teens")))
        }
        assertEquals(HttpStatusCode.Created, createProfileResp.status)

        val saveWatchlistResp = client.post("/api/v2/watchlist") {
            withAdminAuth()
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    WatchlistAddRequest(
                        profileId = "kids",
                        canonicalId = "opensources:bbb",
                        title = "Big Buck Bunny",
                        mediaType = "MOVIE"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, saveWatchlistResp.status)

        val readWatchlistResp = client.get("/api/v2/watchlist?profileId=kids") {
            withAdminAuth()
        }
        assertEquals(HttpStatusCode.OK, readWatchlistResp.status)
        val items = json.decodeFromString<List<WatchlistItemDto>>(readWatchlistResp.bodyAsText())
        assertEquals(1, items.size)
        assertEquals("opensources:bbb", items[0].canonicalId)
    }

    @Test
    fun `consumer auth requires admin to create or update legacy profiles`() = withM1App(
        featureFlags = FeatureFlags(enableConsumerAuth = true)
    ) { _, repos ->
        val issued = repos.deviceTokens.issueToken("Living Room TV")

        val forbiddenCreate = client.post("/api/v2/profiles") {
            header("X-Device-Token", issued.token)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CreateProfileRequest(id = "kids", name = "Kids", isKids = true)))
        }
        assertEquals(HttpStatusCode.Forbidden, forbiddenCreate.status)
        assertTrue(forbiddenCreate.bodyAsText().contains("PROFILE_ADMIN_REQUIRED"))
    }
}
