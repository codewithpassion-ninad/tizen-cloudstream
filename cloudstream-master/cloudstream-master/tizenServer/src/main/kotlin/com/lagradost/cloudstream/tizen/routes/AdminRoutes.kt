package com.lagradost.cloudstream.tizen.routes

import com.lagradost.cloudstream.tizen.api.AdminLogsResponseDto
import com.lagradost.cloudstream.tizen.api.AdminProviderResetResponse
import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.JellyfinConfigPayload
import com.lagradost.cloudstream.tizen.api.JellyfinConfigRequest
import com.lagradost.cloudstream.tizen.api.LiveTvConfigRequest
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeBridge
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeStatus
import com.lagradost.cloudstream.tizen.api.TelemetryLogDto
import com.lagradost.cloudstream.tizen.catalog.LibrarySyncResultDto
import com.lagradost.cloudstream.tizen.catalog.TmdbConfigPayload
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.MediaItemRecord
import com.lagradost.cloudstream.tizen.db.Migrations
import com.lagradost.cloudstream.tizen.db.ProviderItemMapRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.db.TelemetryLogRecord
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.providers.CanonicalId
import com.lagradost.cloudstream.tizen.providers.JellyfinProvider
import com.lagradost.cloudstream.tizen.providers.LiveTvConfig
import com.lagradost.cloudstream.tizen.providers.LiveTvProvider
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.File
import java.net.URI

@Serializable
private data class TmdbSavedResponse(
    val saved: Boolean,
    val provider: String,
    val enabled: Boolean
)

@Serializable
private data class TmdbConfigRequest(
    val readToken: String? = null,
    val apiKey: String? = null,
    val enabled: Boolean = true
)

@Serializable
private data class AdminOverviewWithFlagsDto(
    val status: String,
    val version: String,
    val dbMigrationVersion: Int,
    val providers: List<ProviderRuntimeStatus>,
    val recentLogsCount: Int,
    val consumerDevicesCount: Int = 0,
    val featureFlags: Map<String, Boolean> = emptyMap()
)

@Serializable
private data class DeviceTokenCreateRequest(
    val name: String? = null,
    val profileId: String? = null
)

@Serializable
private data class DeviceTokenBindingUpdateRequest(
    val profileId: String? = null
)

@Serializable
private data class DeviceTokenCreateResponse(
    val id: String,
    val name: String,
    val token: String,
    val profileId: String? = null,
    val createdAt: Long
)

@Serializable
private data class DeviceTokenListItemDto(
    val id: String,
    val name: String,
    val profileId: String? = null,
    val createdAt: Long,
    val lastUsedAt: Long? = null
)

@Serializable
private data class DeviceTokenRevokeResponse(
    val revoked: Boolean,
    val id: String
)

@Serializable
private data class DeviceTokenBindingUpdateResponse(
    val updated: Boolean,
    val id: String,
    val profileId: String? = null
)

@Serializable
internal data class PairingApprovalRequest(
    val code: String? = null,
    val profileId: String? = null
)

@Serializable
private data class PairingApprovalResponse(
    val approved: Boolean,
    val id: String,
    val deviceTokenId: String,
    val profileId: String? = null,
    val approvedAt: Long,
    val expiresAt: Long
)

@Serializable
private data class PairingPendingItemDto(
    val id: String,
    val code: String,
    val deviceName: String,
    val profileId: String? = null,
    val createdAt: Long,
    val expiresAt: Long,
    val failedPollAttempts: Int
)

@Serializable
private data class PairingRevokeResponse(
    val revoked: Boolean,
    val id: String
)

@Serializable
private data class ArtworkCacheStatsResponse(
    val totalFiles: Int,
    val metadataFiles: Int,
    val imageFiles: Int,
    val totalBytes: Long,
    val maxBytes: Long
)

@Serializable
private data class ArtworkCacheClearResponse(
    val cleared: Boolean,
    val deletedFiles: Int,
    val deletedBytes: Long,
    val remainingFiles: Int,
    val remainingBytes: Long
)

@Serializable
private data class AdminPruneResponse(
    val playbackSessionsDeleted: Int,
    val telemetryLogsDeleted: Int
)

@Serializable
private data class AdminBackupCreateResponse(
    val created: Boolean,
    val backupPath: String,
    val backupFileName: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val migrationVersion: Int
)

@Serializable
private data class AdminBackupListItemDto(
    val backupPath: String,
    val backupFileName: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val recognized: Boolean,
    val migrationVersion: Int,
    val integrityCheck: String
)

@Serializable
private data class RestoreVerifyRequest(
    val dbPath: String? = null
)

@Serializable
private data class RestoreVerifyResponse(
    val verified: Boolean,
    val recognized: Boolean,
    val sourcePath: String,
    val sourceSizeBytes: Long,
    val originalMigrationVersion: Int,
    val migratedVersion: Int? = null,
    val latestSupportedVersion: Int,
    val integrityCheck: String,
    val message: String
)

@Serializable
private data class RestorePlanResponse(
    val planned: Boolean,
    val applyReady: Boolean,
    val requiresDowntime: Boolean,
    val sourcePath: String,
    val liveDbPath: String,
    val preRestoreBackupPath: String,
    val stagedRestorePath: String,
    val sourceSizeBytes: Long,
    val currentMigrationVersion: Int,
    val candidateMigrationVersion: Int,
    val latestSupportedVersion: Int,
    val integrityCheck: String,
    val steps: List<String>,
    val message: String
)

@Serializable
private data class RestoreApplyResponse(
    val applied: Boolean,
    val rolledBack: Boolean,
    val sourcePath: String,
    val liveDbPath: String,
    val safetyBackupPath: String,
    val stagedRestorePath: String,
    val migrationVersion: Int,
    val integrityCheck: String,
    val message: String
)

private data class ValidatedDeviceTokenBinding(
    val accepted: Boolean,
    val profileId: String?
)

private val adminJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
}

fun Route.adminRoutes(
    config: ServerConfig,
    repositories: Repositories,
    providerBridge: ProviderRuntimeBridge,
    artworkCache: ArtworkCache? = null,
    providerManager: com.lagradost.cloudstream.tizen.providers.ProviderManager? = null
) {
    get("/admin/login") {
        if (config.allowUnsafeAdminNoAuth && call.wantsHtml()) {
            call.respondRedirect("/admin", permanent = false)
            return@get
        }
        val error = call.request.queryParameters["error"]
        call.respondText(renderAdminLoginHtml(error), ContentType.Text.Html, HttpStatusCode.OK)
    }

    post("/admin/login") {
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        val suppliedSecret = if (isForm) {
            call.receiveParameters()["adminSecret"].orEmpty().trim()
        } else {
            call.request.headers["X-Admin-Secret"].orEmpty().trim()
        }

        val expectedSecret = config.adminSecret
        if (expectedSecret.isNullOrBlank()) {
            if (isForm && call.wantsHtml()) {
                return@post call.respondRedirect("/admin/login?error=not-configured", permanent = false)
            }
            return@post call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse(
                    "Admin access requires TIZEN_ADMIN_SECRET, or explicit local-only TIZEN_UNSAFE_ADMIN_NO_AUTH=true during development",
                    "ADMIN_AUTH_NOT_CONFIGURED"
                )
            )
        }

        if (suppliedSecret != expectedSecret) {
            if (isForm && call.wantsHtml()) {
                return@post call.respondRedirect("/admin/login?error=invalid", permanent = false)
            }
            return@post call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("Administrator authentication required", "ADMIN_AUTH_REQUIRED")
            )
        }

        call.createAdminSession(config)
        if (isForm && call.wantsHtml()) {
            call.respondRedirect("/admin", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, mapOf("authenticated" to true))
        }
    }

    post("/admin/logout") {
        if (!call.requireAdminCsrf(config)) return@post
        call.clearAdminSession()
        if (call.wantsHtml()) {
            call.respondRedirect("/admin/login", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, mapOf("authenticated" to false))
        }
    }

    get("/admin") {
        if (!call.requireAdminAccess(config)) return@get
        val dbVersion = repositories.db.currentMigrationVersion()
        val providers = providerBridge.listStatuses()
        val recentLogs = repositories.telemetry.listRecent(limit = 20)
        val deviceTokens = repositories.deviceTokens.listActive()
        val backups = listAdminBackups(config)
        val csrfToken = call.adminSessionCsrfToken(config).orEmpty()

        if (call.wantsJson()) {
            return@get call.respond(
                HttpStatusCode.OK,
                AdminOverviewWithFlagsDto(
                    status = "ok",
                    version = config.serverVersion,
                    dbMigrationVersion = dbVersion,
                    providers = providers,
                    recentLogsCount = recentLogs.size,
                    consumerDevicesCount = deviceTokens.size,
                    featureFlags = config.featureFlags.toMap()
                )
            )
        }

        val existingJellyfin = repositories.providers.getProvider("jellyfin")?.let { rec ->
            runCatching { adminJson.decodeFromString<JellyfinConfigPayload>(rec.configJson) }.getOrNull() to rec
        }
        val existingLiveTv = repositories.providers.getProvider(LiveTvProvider.PROVIDER_ID)?.let { rec ->
            runCatching { adminJson.decodeFromString<LiveTvConfig>(rec.configJson) }.getOrNull() to rec
        }
        val liveTvPlaylistUrl = existingLiveTv?.first?.playlistUrl ?: config.liveTvPlaylistUrl.orEmpty()
        val liveTvName = existingLiveTv?.first?.name?.takeIf { it.isNotBlank() }
            ?: existingLiveTv?.second?.name?.takeIf { it.isNotBlank() }
            ?: config.liveTvPlaylistName
        val liveTvEnabled = config.featureFlags.enableLiveTv &&
            (existingLiveTv?.second?.enabled ?: !config.liveTvPlaylistUrl.isNullOrBlank())
        val savedNotice = call.request.queryParameters["saved"]
        val html = renderAdminHtml(
            config = config,
            dbVersion = dbVersion,
            providers = providers,
            jellyfinServerUrl = existingJellyfin?.first?.serverUrl.orEmpty(),
            jellyfinUserId = existingJellyfin?.first?.userId.orEmpty(),
            jellyfinEnabled = existingJellyfin?.second?.enabled ?: false,
            hasExistingApiKey = !existingJellyfin?.first?.apiKey.isNullOrBlank(),
            liveTvPlaylistUrl = liveTvPlaylistUrl,
            liveTvName = liveTvName,
            liveTvEnabled = liveTvEnabled,
            recentLogs = recentLogs,
            deviceTokens = deviceTokens.map {
                DeviceTokenListItemDto(
                    id = it.id,
                    name = it.name,
                    createdAt = it.createdAt,
                    lastUsedAt = it.lastUsedAt
                )
            },
            backups = backups,
            csrfToken = csrfToken,
            notice = savedNotice
        )
        call.respondText(html, ContentType.Text.Html, HttpStatusCode.OK)
    }

    get("/admin/backups") {
        if (!call.requireAdminAccess(config)) return@get
        call.respond(HttpStatusCode.OK, listAdminBackups(config))
    }

    get("/admin/consumer-devices") {
        if (!call.requireAdminAccess(config)) return@get
        val devices = repositories.deviceTokens.listActive().map {
            DeviceTokenListItemDto(
                id = it.id,
                name = it.name,
                profileId = it.profileId,
                createdAt = it.createdAt,
                lastUsedAt = it.lastUsedAt
            )
        }
        call.respond(HttpStatusCode.OK, devices)
    }

    get("/admin/cache/artwork") {
        if (!call.requireAdminAccess(config)) return@get
        val cache = artworkCache
            ?: return@get call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse("Artwork cache is not configured", "ARTWORK_CACHE_UNAVAILABLE")
            )
        val stats = cache.stats()
        call.respond(
            HttpStatusCode.OK,
            ArtworkCacheStatsResponse(
                totalFiles = stats.totalFiles,
                metadataFiles = stats.metadataFiles,
                imageFiles = stats.imageFiles,
                totalBytes = stats.totalBytes,
                maxBytes = stats.maxBytes
            )
        )
    }

    post("/admin/cache/artwork/clear") {
        if (!call.requireAdminAccess(config)) return@post
        val cache = artworkCache
            ?: return@post call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse("Artwork cache is not configured", "ARTWORK_CACHE_UNAVAILABLE")
            )
        val cleared = cache.clear()
        call.respond(
            HttpStatusCode.OK,
            ArtworkCacheClearResponse(
                cleared = true,
                deletedFiles = cleared.deletedFiles,
                deletedBytes = cleared.deletedBytes,
                remainingFiles = cleared.remainingFiles,
                remainingBytes = cleared.remainingBytes
            )
        )
    }

    post("/admin/maintenance/prune") {
        if (!call.requireAdminAccess(config)) return@post
        val deletedPlaybackSessions = repositories.playbackSessions.pruneExpired()
        val deletedTelemetryLogs = repositories.telemetry.pruneExpired()
        call.respond(
            HttpStatusCode.OK,
            AdminPruneResponse(
                playbackSessionsDeleted = deletedPlaybackSessions,
                telemetryLogsDeleted = deletedTelemetryLogs
            )
        )
    }

    post("/admin/backup/create") {
        if (!call.requireAdminAccess(config)) return@post
        val createdAt = System.currentTimeMillis()
        val backupDir = File(config.dataDir, "backups")
        val backupFile = File(backupDir, "tizen-hub-backup-$createdAt.db")
        repositories.db.exportBackup(backupFile)
        call.respond(
            HttpStatusCode.OK,
            AdminBackupCreateResponse(
                created = true,
                backupPath = backupFile.absolutePath,
                backupFileName = backupFile.name,
                sizeBytes = backupFile.length(),
                createdAt = createdAt,
                migrationVersion = repositories.db.currentMigrationVersion()
            )
        )
    }

    post("/admin/restore/verify") {
        if (!call.requireAdminAccess(config)) return@post
        val request = call.receive<RestoreVerifyRequest>()
        val requestedPath = request.dbPath?.trim().orEmpty()
        if (requestedPath.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("dbPath is required", "MISSING_RESTORE_DB_PATH")
            )
        }
        val candidate = resolveAdminDataFile(requestedPath, config)
            ?: return@post call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse("Restore verification only allows files under the configured data directory", "RESTORE_VERIFY_PATH_FORBIDDEN")
            )
        if (!candidate.exists() || !candidate.isFile) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Restore candidate not found at '${candidate.absolutePath}'", "RESTORE_VERIFY_FILE_NOT_FOUND")
            )
        }
        if (candidate.length() <= 0L) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Restore candidate is empty", "RESTORE_VERIFY_EMPTY_FILE")
            )
        }

        val verification = verifyRestoreCandidate(candidate, config)
        if (!verification.recognized) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                verification
            )
        }

        call.respond(HttpStatusCode.OK, verification)
    }

    post("/admin/restore/plan") {
        if (!call.requireAdminAccess(config)) return@post
        val request = call.receive<RestoreVerifyRequest>()
        val requestedPath = request.dbPath?.trim().orEmpty()
        if (requestedPath.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("dbPath is required", "MISSING_RESTORE_DB_PATH")
            )
        }
        val candidate = resolveAdminDataFile(requestedPath, config)
            ?: return@post call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse("Restore planning only allows files under the configured data directory", "RESTORE_PLAN_PATH_FORBIDDEN")
            )
        if (!candidate.exists() || !candidate.isFile) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Restore candidate not found at '${candidate.absolutePath}'", "RESTORE_PLAN_FILE_NOT_FOUND")
            )
        }
        if (candidate.length() <= 0L) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Restore candidate is empty", "RESTORE_PLAN_EMPTY_FILE")
            )
        }

        val verification = verifyRestoreCandidate(candidate, config)
        if (!verification.recognized) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                RestorePlanResponse(
                    planned = false,
                    applyReady = false,
                    requiresDowntime = true,
                    sourcePath = candidate.absolutePath,
                    liveDbPath = config.dbPath.absolutePath,
                    preRestoreBackupPath = suggestedRestoreBackupFile(config).absolutePath,
                    stagedRestorePath = suggestedRestoreStagingFile(config, candidate.name).absolutePath,
                    sourceSizeBytes = candidate.length(),
                    currentMigrationVersion = repositories.db.currentMigrationVersion(),
                    candidateMigrationVersion = verification.originalMigrationVersion,
                    latestSupportedVersion = Migrations.LATEST_VERSION,
                    integrityCheck = verification.integrityCheck,
                    steps = emptyList(),
                    message = verification.message
                )
            )
        }

        val preRestoreBackup = suggestedRestoreBackupFile(config)
        val stagedRestore = suggestedRestoreStagingFile(config, candidate.name)
        val applyReady = verification.verified && verification.migratedVersion != null
        call.respond(
            HttpStatusCode.OK,
            RestorePlanResponse(
                planned = true,
                applyReady = applyReady,
                requiresDowntime = true,
                sourcePath = candidate.absolutePath,
                liveDbPath = config.dbPath.absolutePath,
                preRestoreBackupPath = preRestoreBackup.absolutePath,
                stagedRestorePath = stagedRestore.absolutePath,
                sourceSizeBytes = candidate.length(),
                currentMigrationVersion = repositories.db.currentMigrationVersion(),
                candidateMigrationVersion = verification.migratedVersion ?: verification.originalMigrationVersion,
                latestSupportedVersion = Migrations.LATEST_VERSION,
                integrityCheck = verification.integrityCheck,
                steps = listOf(
                    "Create a safety backup of the current live database at ${preRestoreBackup.absolutePath}",
                    "Copy the selected restore candidate to staging at ${stagedRestore.absolutePath}",
                    "Run migration and integrity checks against the staged copy before any live swap",
                    "Pause writes and replace the live database at ${config.dbPath.absolutePath} only after staged verification succeeds",
                    "If post-swap validation fails, roll back by restoring the safety backup from ${preRestoreBackup.absolutePath}"
                ),
                message = if (applyReady) {
                    "Restore candidate is ready for a future apply workflow after creating the planned safety backup"
                } else {
                    verification.message
                }
            )
        )
    }

    post("/admin/restore/apply") {
        if (!call.requireAdminAccess(config)) return@post
        val request = call.receive<RestoreVerifyRequest>()
        val requestedPath = request.dbPath?.trim().orEmpty()
        if (requestedPath.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("dbPath is required", "MISSING_RESTORE_DB_PATH")
            )
        }
        val candidate = resolveAdminDataFile(requestedPath, config)
            ?: return@post call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse("Restore apply only allows files under the configured data directory", "RESTORE_APPLY_PATH_FORBIDDEN")
            )
        if (!candidate.exists() || !candidate.isFile) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Restore candidate not found at '${candidate.absolutePath}'", "RESTORE_APPLY_FILE_NOT_FOUND")
            )
        }
        if (candidate.length() <= 0L) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Restore candidate is empty", "RESTORE_APPLY_EMPTY_FILE")
            )
        }

        val verification = verifyRestoreCandidate(candidate, config)
        if (!verification.recognized || !verification.verified || verification.migratedVersion == null) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                RestoreApplyResponse(
                    applied = false,
                    rolledBack = false,
                    sourcePath = candidate.absolutePath,
                    liveDbPath = config.dbPath.absolutePath,
                    safetyBackupPath = suggestedRestoreBackupFile(config).absolutePath,
                    stagedRestorePath = suggestedRestoreStagingFile(config, candidate.name).absolutePath,
                    migrationVersion = verification.migratedVersion ?: verification.originalMigrationVersion,
                    integrityCheck = verification.integrityCheck,
                    message = "Restore apply refused because candidate verification did not pass: ${verification.message}"
                )
            )
        }

        val safetyBackup = suggestedRestoreBackupFile(config)
        val stagedRestore = suggestedRestoreStagingFile(config, candidate.name)
        val stageVerification = stageRestoreCandidate(candidate, stagedRestore, config)
        if (!stageVerification.verified || stageVerification.migratedVersion == null) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                RestoreApplyResponse(
                    applied = false,
                    rolledBack = false,
                    sourcePath = candidate.absolutePath,
                    liveDbPath = config.dbPath.absolutePath,
                    safetyBackupPath = safetyBackup.absolutePath,
                    stagedRestorePath = stagedRestore.absolutePath,
                    migrationVersion = stageVerification.migratedVersion ?: stageVerification.originalMigrationVersion,
                    integrityCheck = stageVerification.integrityCheck,
                    message = "Restore apply refused because staged verification did not pass: ${stageVerification.message}"
                )
            )
        }

        val liveDb = config.dbPath
        val rollbackFile = File(config.dataDir, "restore-rollback-live-${System.nanoTime()}.db")
        return@post try {
            repositories.db.exportBackup(safetyBackup)
            replaceFileAtomically(stagedRestore, liveDb, rollbackFile)
            val liveVerification = verifyRestoreCandidate(liveDb, config)
            if (!liveVerification.verified || liveVerification.migratedVersion == null) {
                rollbackRestoreReplacement(rollbackFile, liveDb)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    RestoreApplyResponse(
                        applied = false,
                        rolledBack = true,
                        sourcePath = candidate.absolutePath,
                        liveDbPath = liveDb.absolutePath,
                        safetyBackupPath = safetyBackup.absolutePath,
                        stagedRestorePath = stagedRestore.absolutePath,
                        migrationVersion = liveVerification.migratedVersion ?: liveVerification.originalMigrationVersion,
                        integrityCheck = liveVerification.integrityCheck,
                        message = "Restore apply failed post-swap validation and was rolled back from ${rollbackFile.absolutePath}"
                    )
                )
            } else {
                runCatching { rollbackFile.delete() }
                call.respond(
                    HttpStatusCode.OK,
                    RestoreApplyResponse(
                        applied = true,
                        rolledBack = false,
                        sourcePath = candidate.absolutePath,
                        liveDbPath = liveDb.absolutePath,
                        safetyBackupPath = safetyBackup.absolutePath,
                        stagedRestorePath = stagedRestore.absolutePath,
                        migrationVersion = liveVerification.migratedVersion,
                        integrityCheck = liveVerification.integrityCheck,
                        message = "Restore applied successfully; previous live database preserved at ${safetyBackup.absolutePath}"
                    )
                )
            }
        } catch (t: Throwable) {
            if (rollbackFile.exists()) {
                runCatching { rollbackRestoreReplacement(rollbackFile, liveDb) }
            }
            call.respond(
                HttpStatusCode.InternalServerError,
                RestoreApplyResponse(
                    applied = false,
                    rolledBack = rollbackFile.exists(),
                    sourcePath = candidate.absolutePath,
                    liveDbPath = liveDb.absolutePath,
                    safetyBackupPath = safetyBackup.absolutePath,
                    stagedRestorePath = stagedRestore.absolutePath,
                    migrationVersion = verification.migratedVersion,
                    integrityCheck = verification.integrityCheck,
                    message = "Restore apply failed: ${Redactor.redact(t.message ?: t::class.simpleName ?: "Unknown error")}"
                )
            )
        } finally {
            runCatching { stagedRestore.delete() }
            runCatching { rollbackFile.delete() }
        }
    }

    get("/admin/pairings") {
        if (!call.requireAdminAccess(config)) return@get
        val pending = repositories.pairings.listPending().map {
            PairingPendingItemDto(
                id = it.id,
                code = it.code,
                deviceName = it.deviceName,
                profileId = it.profileId,
                createdAt = it.createdAt,
                expiresAt = it.expiresAt,
                failedPollAttempts = it.failedApprovalAttempts
            )
        }
        call.respond(HttpStatusCode.OK, pending)
    }

    post("/admin/pairings/approve") {
        if (!call.requireAdminAccess(config)) return@post
        val request = call.receive<PairingApprovalRequest>()
        val code = request.code?.trim().orEmpty()
        if (code.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Pairing code is required", "MISSING_PAIRING_CODE")
            )
        }
        val binding = call.validateDeviceTokenProfileBinding(
            requestedProfileId = request.profileId,
            config = config,
            repositories = repositories
        )
        if (!binding.accepted) return@post
        val approved = repositories.pairings.approve(code, binding.profileId)
            ?: run {
                val attemptsRemaining = repositories.pairings.approvalAttemptsRemaining(code)
                val status = if (attemptsRemaining == 0) HttpStatusCode.TooManyRequests else HttpStatusCode.NotFound
                val message = if (attemptsRemaining == 0) {
                    "Too many invalid pairing approval attempts for code '$code'"
                } else {
                    "Pairing code not found or expired"
                }
                val codeName = if (attemptsRemaining == 0) "PAIRING_RATE_LIMITED" else "PAIRING_NOT_FOUND"
                return@post call.respond(
                    status,
                    ErrorResponse(message, codeName, listOf("attemptsRemaining=$attemptsRemaining"))
                )
            }
        call.respond(
            HttpStatusCode.OK,
            PairingApprovalResponse(
                approved = true,
                id = approved.id,
                deviceTokenId = approved.deviceTokenId,
                profileId = approved.profileId,
                approvedAt = approved.approvedAt,
                expiresAt = approved.expiresAt
            )
        )
    }

    post("/admin/pairings/{id}/revoke") {
        if (!call.requireAdminAccess(config)) return@post
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Pairing id is required", "MISSING_PAIRING_ID")
            )
        val revoked = repositories.pairings.revoke(id)
        call.respond(HttpStatusCode.OK, PairingRevokeResponse(revoked = revoked, id = id))
    }

    post("/admin/consumer-devices") {
        if (!call.requireAdminAccess(config)) return@post
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        val request = if (isForm) {
            val params = call.receiveFormParametersWithCsrf(config) ?: return@post
            DeviceTokenCreateRequest(
                name = params["name"],
                profileId = params["profileId"]
            )
        } else {
            call.receive<DeviceTokenCreateRequest>()
        }
        val binding = call.validateDeviceTokenProfileBinding(
            requestedProfileId = request.profileId,
            config = config,
            repositories = repositories
        )
        if (!binding.accepted) return@post
        val issued = repositories.deviceTokens.issueToken(request.name.orEmpty(), binding.profileId)
        if (isForm && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=device-issued", permanent = false)
        } else {
            call.respond(
                HttpStatusCode.OK,
                DeviceTokenCreateResponse(
                    id = issued.id,
                    name = issued.name,
                    token = issued.token,
                    profileId = issued.profileId,
                    createdAt = issued.createdAt
                )
            )
        }
    }

    post("/admin/consumer-devices/{id}/binding") {
        if (!call.requireAdminAccess(config)) return@post
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Device token id is required", "MISSING_DEVICE_TOKEN_ID")
            )
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        val request = if (isForm) {
            val params = call.receiveFormParametersWithCsrf(config) ?: return@post
            DeviceTokenBindingUpdateRequest(profileId = params["profileId"])
        } else {
            call.receive<DeviceTokenBindingUpdateRequest>()
        }
        val binding = call.validateDeviceTokenProfileBinding(
            requestedProfileId = request.profileId,
            config = config,
            repositories = repositories
        )
        if (!binding.accepted) return@post
        val updated = repositories.deviceTokens.updateProfileBinding(id, binding.profileId)
            ?: return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Device token '$id' not found", "DEVICE_TOKEN_NOT_FOUND")
            )
        if (isForm && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=device-updated", permanent = false)
        } else {
            call.respond(
                HttpStatusCode.OK,
                DeviceTokenBindingUpdateResponse(
                    updated = true,
                    id = updated.id,
                    profileId = updated.profileId
                )
            )
        }
    }

    post("/admin/consumer-devices/{id}/revoke") {
        if (!call.requireAdminAccess(config)) return@post
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Device token id is required", "MISSING_DEVICE_TOKEN_ID")
            )
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.requireAdminCsrf(config)) return@post
        val revoked = repositories.deviceTokens.revokeToken(id)
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=device-revoked", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, DeviceTokenRevokeResponse(revoked = revoked, id = id))
        }
    }

    get("/admin/logs") {
        if (!call.requireAdminAccess(config)) return@get
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 100
        val level = call.request.queryParameters["level"]?.takeIf { it.isNotBlank() }
        val logs = repositories.telemetry.listRecent(limit = limit, level = level).map { it.toDto() }

        if (call.wantsJson()) {
            return@get call.respond(HttpStatusCode.OK, AdminLogsResponseDto(logs = logs))
        }

        val html = renderAdminLogsHtml(logs)
        call.respondText(html, ContentType.Text.Html, HttpStatusCode.OK)
    }

    post("/admin/providers/jellyfin") {
        if (!call.requireAdminAccess(config)) return@post
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        val req = if (isForm) {
            val params = call.receiveFormParametersWithCsrf(config) ?: return@post
            JellyfinConfigRequest(
                serverUrl = params["serverUrl"].orEmpty(),
                apiKey = params["apiKey"].orEmpty(),
                userId = params["userId"].orEmpty(),
                enabled = params["enabled"]?.let { it == "true" || it == "on" || it == "1" } ?: false,
                name = params["name"]?.takeIf { it.isNotBlank() } ?: "Jellyfin"
            )
        } else {
            call.receive<JellyfinConfigRequest>()
        }

        val normalizedUrl = req.serverUrl.trim().trimEnd('/')
        val parsedUri = runCatching { URI(normalizedUrl) }.getOrNull()
        val scheme = parsedUri?.scheme?.lowercase()
        if (parsedUri == null || (scheme != "http" && scheme != "https") || parsedUri.host.isNullOrBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Valid http/https Jellyfin serverUrl is required", "INVALID_JELLYFIN_URL")
            )
        }

        val existingPayload = repositories.providers.getProvider("jellyfin")?.let {
            runCatching { adminJson.decodeFromString<JellyfinConfigPayload>(it.configJson) }.getOrNull()
        }
        val effectiveApiKey = req.apiKey.trim().ifEmpty { existingPayload?.apiKey.orEmpty() }
        if (effectiveApiKey.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Jellyfin apiKey is required", "MISSING_JELLYFIN_API_KEY")
            )
        }

        val payloadJson = adminJson.encodeToString(
            JellyfinConfigPayload(
                serverUrl = normalizedUrl,
                apiKey = effectiveApiKey,
                userId = req.userId.trim()
            )
        )

        repositories.providers.upsertProviderConfig(
            id = "jellyfin",
            adapterType = "jellyfin",
            name = req.name.ifBlank { "Jellyfin" },
            configJson = payloadJson,
            enabled = req.enabled
        )

        val reloaded = providerBridge.reloadProvider("jellyfin")
            ?: providerBridge.listStatuses().firstOrNull { it.id == "jellyfin" }

        if (isForm && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=jellyfin", permanent = false)
        } else {
            call.respond(
                HttpStatusCode.OK,
                reloaded ?: ProviderRuntimeStatus(
                    id = "jellyfin",
                    name = req.name.ifBlank { "Jellyfin" },
                    kind = "PERSONAL_LIBRARY",
                    enabled = req.enabled,
                    healthStatus = "HEALTHY",
                    failureCount = 0
                )
            )
        }
    }

    post("/admin/providers/livetv") {
        if (!call.requireAdminAccess(config)) return@post
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        val req = if (isForm) {
            val params = call.receiveFormParametersWithCsrf(config) ?: return@post
            LiveTvConfigRequest(
                playlistUrl = params["playlistUrl"].orEmpty(),
                name = params["name"]?.takeIf { it.isNotBlank() } ?: "Live TV",
                enabled = params["enabled"]?.let { it == "true" || it == "on" || it == "1" } ?: false,
                epgUrl = params["epgUrl"]?.trim()?.takeIf { it.isNotBlank() },
                xtreamServerUrl = params["xtreamServerUrl"]?.trim()?.takeIf { it.isNotBlank() },
                xtreamUsername = params["xtreamUsername"]?.trim()?.takeIf { it.isNotBlank() },
                xtreamPassword = params["xtreamPassword"]?.trim()?.takeIf { it.isNotBlank() }
            )
        } else {
            call.receive<LiveTvConfigRequest>()
        }

        val normalizedUrl = req.playlistUrl.trim()
        val normalizedEpg = req.epgUrl?.trim()?.takeIf { it.isNotBlank() }
        val normalizedXtream = req.xtreamServerUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
        val normalizedUser = req.xtreamUsername?.trim()?.takeIf { it.isNotBlank() }
        val normalizedPass = req.xtreamPassword?.trim()?.takeIf { it.isNotBlank() }
        val hasXtream = normalizedXtream != null && normalizedUser != null && normalizedPass != null

        fun isValidHttpUrl(raw: String): Boolean {
            val uri = runCatching { URI(raw) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase()
            return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        }

        if ((!hasXtream && !isValidHttpUrl(normalizedUrl)) || (hasXtream && !isValidHttpUrl(normalizedXtream!!))) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Valid http/https Live TV playlistUrl or Xtream serverUrl is required", "INVALID_LIVETV_URL")
            )
        }
        if (normalizedEpg != null && !isValidHttpUrl(normalizedEpg)) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Valid http/https XMLTV epgUrl is required", "INVALID_LIVETV_URL")
            )
        }

        val validator = providerManager?.ssrfValidator ?: SsrfValidator(
            allowlistedLocalHosts = { config.allowlistedLocalHosts }
        )
        try {
            if (normalizedUrl.isNotBlank()) validator.validate(normalizedUrl)
            if (normalizedXtream != null) validator.validate(normalizedXtream)
            if (normalizedEpg != null) validator.validate(normalizedEpg)
        } catch (se: SsrfException) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(Redactor.redact(se.message ?: "Blocked Live TV playlist URL"), "SSRF_BLOCKED")
            )
        }

        val effectiveName = req.name.trim().ifBlank { "Live TV" }
        val payloadJson = adminJson.encodeToString(
            LiveTvConfig(
                playlistUrl = normalizedUrl,
                name = effectiveName,
                epgUrl = normalizedEpg,
                xtreamServerUrl = normalizedXtream,
                xtreamUsername = normalizedUser,
                xtreamPassword = normalizedPass
            )
        )

        repositories.providers.upsertProviderConfig(
            id = LiveTvProvider.PROVIDER_ID,
            adapterType = "livetv",
            name = effectiveName,
            configJson = payloadJson,
            enabled = req.enabled
        )

        val reloaded = providerBridge.reloadProvider(LiveTvProvider.PROVIDER_ID)
            ?: providerBridge.listStatuses().firstOrNull { it.id == LiveTvProvider.PROVIDER_ID }

        if (isForm && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=livetv", permanent = false)
        } else {
            call.respond(
                HttpStatusCode.OK,
                reloaded ?: ProviderRuntimeStatus(
                    id = LiveTvProvider.PROVIDER_ID,
                    name = effectiveName,
                    kind = "OFFICIAL_API",
                    enabled = config.featureFlags.enableLiveTv && req.enabled,
                    healthStatus = if (config.featureFlags.enableLiveTv && req.enabled) "HEALTHY" else "DISABLED",
                    failureCount = 0
                )
            )
        }
    }

    post("/admin/providers/livetv/health") {
        if (!call.requireAdminAccess(config)) return@post
        val liveProv = providerManager?.getEnabledCatalogProviders()
            ?.filterIsInstance<LiveTvProvider>()
            ?.firstOrNull()
            ?: return@post call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse("Live TV provider is not enabled", "LIVETV_UNAVAILABLE")
            )
        val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 20
        val results = liveProv.checkChannelHealth(limit)
        call.respond(HttpStatusCode.OK, results)
    }

    post("/admin/providers/jellyfin/sync") {
        if (!call.requireAdminAccess(config)) return@post
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        if (isForm && !call.requireAdminCsrf(config)) return@post
        val jfProvider = providerManager?.getPersonalLibraryProvider(JellyfinProvider.PROVIDER_ID)
            ?: return@post call.respond(
                HttpStatusCode.ServiceUnavailable,
                ErrorResponse("Jellyfin provider is not configured or enabled", "JELLYFIN_NOT_ACTIVE")
            )

        val startMs = System.currentTimeMillis()
        val items = jfProvider.syncLibraryItems(null)
        val now = System.currentTimeMillis()
        var mappedCount = 0
        for (item in items) {
            val canonicalId = if (item.tmdbId != null) {
                val kind = if (item.mediaType == MediaType.MOVIE) "movie" else "tv"
                "tmdb:$kind:${item.tmdbId}"
            } else {
                CanonicalId.format(item.providerId, item.providerItemId)
            }
            val matchMethod = when {
                item.tmdbId != null -> "TMDB_ID"
                !item.imdbId.isNullOrBlank() -> "IMDB_ID"
                else -> "PROVIDER_NATIVE"
            }
            val metadataJson = if (item.genres.isNotEmpty()) {
                buildJsonObject {
                    put("genres", JsonArray(item.genres.map(::JsonPrimitive)))
                }.toString()
            } else null

            repositories.mediaItems.upsert(
                MediaItemRecord(
                    canonicalId = canonicalId,
                    mediaType = item.mediaType.name,
                    tmdbId = item.tmdbId,
                    imdbId = item.imdbId,
                    title = item.title,
                    originalTitle = null,
                    year = item.year,
                    overview = item.overview,
                    posterPath = item.posterUrl,
                    backdropPath = item.backdropUrl,
                    runtimeMs = item.runtimeMs,
                    seasonCount = null,
                    episodeCount = null,
                    certification = null,
                    metadataJson = metadataJson,
                    metadataProvider = item.providerId,
                    updatedAt = now
                )
            )
            repositories.providerItemMap.upsert(
                ProviderItemMapRecord(
                    providerId = item.providerId,
                    providerItemId = item.providerItemId,
                    canonicalId = canonicalId,
                    mediaType = item.mediaType.name,
                    matchMethod = matchMethod,
                    matchConfidence = 1.0,
                    lastVerifiedAt = now
                )
            )
            mappedCount++
        }
        val result = LibrarySyncResultDto(
            syncedCount = items.size,
            mappedCount = mappedCount,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        )
        if (isForm && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=jellyfin-sync", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, result)
        }
    }

    post("/admin/providers/tmdb") {
        if (!call.requireAdminAccess(config)) return@post
        val isForm = call.request.contentType().match(ContentType.Application.FormUrlEncoded)
        val (readToken, apiKey, enabled) = if (isForm) {
            val params = call.receiveFormParametersWithCsrf(config) ?: return@post
            Triple(
                params["readToken"].orEmpty().trim(),
                params["apiKey"].orEmpty().trim(),
                params["enabled"]?.let { it == "true" || it == "on" || it == "1" } ?: true
            )
        } else {
            val rawBody = runCatching { call.receiveText() }.getOrElse { "" }.trim()
            if (rawBody.isEmpty()) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("JSON body is required for TMDB configuration", "INVALID_JSON")
                )
            }
            val payload = runCatching {
                adminJson.decodeFromString<TmdbConfigRequest>(rawBody)
            }.getOrElse {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Invalid JSON payload for TMDB configuration", "INVALID_JSON")
                )
            }
            Triple(payload.readToken.orEmpty().trim(), payload.apiKey.orEmpty().trim(), payload.enabled)
        }

        val existing = repositories.providers.getProvider("tmdb")?.let {
            runCatching {
                adminJson.decodeFromString<TmdbConfigPayload>(it.configJson)
            }.getOrNull()
        }
        val effectiveRead = readToken.ifEmpty { existing?.readToken.orEmpty() }
        val effectiveKey = apiKey.ifEmpty { existing?.apiKey.orEmpty() }
        if (effectiveRead.isEmpty() && effectiveKey.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("TMDB readToken or apiKey is required", "MISSING_TMDB_CREDENTIALS")
            )
        }

        val payloadJson = adminJson.encodeToString(
            TmdbConfigPayload(
                readToken = effectiveRead.ifEmpty { null },
                apiKey = effectiveKey.ifEmpty { null }
            )
        )
        repositories.providers.upsertProviderConfig(
            id = "tmdb",
            adapterType = "metadata",
            name = "TMDB",
            configJson = payloadJson,
            enabled = enabled
        )

        if (isForm && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=tmdb", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, TmdbSavedResponse(saved = true, provider = "tmdb", enabled = enabled))
        }
    }

    post("/admin/providers/{id}/reset") {
        if (!call.requireAdminAccess(config)) return@post
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.requireAdminCsrf(config)) return@post
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Provider id is required", "MISSING_PROVIDER_ID")
            )
        val exists = repositories.providers.getProvider(id) != null ||
            providerBridge.listStatuses().any { it.id == id }
        if (!exists) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("Provider '$id' not found", "PROVIDER_NOT_FOUND")
            )
        }

        val updated = providerBridge.resetCircuitBreaker(id)
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=reset", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, AdminProviderResetResponse(reset = true, provider = updated))
        }
    }

    post("/admin/providers/{id}/toggle") {
        if (!call.requireAdminAccess(config)) return@post
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.requireAdminCsrf(config)) return@post
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing id", "MISSING_PROVIDER_ID"))
        val current = providerBridge.listStatuses().firstOrNull { it.id == id }
            ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Provider not found", "PROVIDER_NOT_FOUND"))
        val nextEnabled = !current.enabled
        val existingRecord = repositories.providers.getProvider(id)
        if (existingRecord == null) {
            val seededConfigJson = if (id == LiveTvProvider.PROVIDER_ID && !config.liveTvPlaylistUrl.isNullOrBlank()) {
                adminJson.encodeToString(
                    LiveTvConfig(
                        playlistUrl = config.liveTvPlaylistUrl.trim(),
                        name = config.liveTvPlaylistName.ifBlank { "Live TV" }
                    )
                )
            } else {
                "{}"
            }
            val adapterType = if (id == LiveTvProvider.PROVIDER_ID) "livetv" else current.kind.lowercase()
            repositories.providers.upsertProviderConfig(
                id = id,
                adapterType = adapterType,
                name = current.name,
                configJson = seededConfigJson,
                enabled = nextEnabled
            )
        } else if (id == LiveTvProvider.PROVIDER_ID &&
            (existingRecord.configJson.isBlank() || existingRecord.configJson.trim() == "{}") &&
            !config.liveTvPlaylistUrl.isNullOrBlank()
        ) {
            val seededName = config.liveTvPlaylistName.ifBlank { existingRecord.name.ifBlank { "Live TV" } }
            repositories.providers.upsertProviderConfig(
                id = id,
                adapterType = "livetv",
                name = seededName,
                configJson = adminJson.encodeToString(
                    LiveTvConfig(
                        playlistUrl = config.liveTvPlaylistUrl.trim(),
                        name = seededName
                    )
                ),
                enabled = nextEnabled
            )
        } else {
            repositories.providers.setEnabled(id, nextEnabled)
        }
        providerBridge.reloadProvider(id)
        providerManager?.syncCloudStreamPlugins()
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.wantsJson()) {
            call.respondRedirect("/admin?saved=toggle", permanent = false)
        } else {
            call.respond(HttpStatusCode.OK, TmdbSavedResponse(saved = true, provider = id, enabled = nextEnabled))
        }
    }

    post("/admin/repos") {
        if (!call.requireAdminAccess(config)) return@post
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.requireAdminCsrf(config)) return@post
        call.respond(
            HttpStatusCode.Forbidden,
            ErrorResponse(
                "Repository installation is disabled while CloudStream plugins execute in-process",
                "PLUGIN_REPOSITORIES_DISABLED"
            )
        )
    }

    post("/admin/plugins/install") {
        if (!call.requireAdminAccess(config)) return@post
        if (call.request.contentType().match(ContentType.Application.FormUrlEncoded) && !call.requireAdminCsrf(config)) return@post
        call.respond(
            HttpStatusCode.Forbidden,
            ErrorResponse(
                "Arbitrary plugin installation is disabled until PluginWorker isolation is implemented",
                "PLUGIN_INSTALL_DISABLED"
            )
        )
    }

    post("/admin/providers/{id}/test") {
        if (!call.requireAdminAccess(config)) return@post
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Provider id is required", "MISSING_PROVIDER_ID")
            )
        val result = providerBridge.testProvider(id)
        call.respond(HttpStatusCode.OK, result)
    }
}

private suspend fun io.ktor.server.application.ApplicationCall.receiveFormParametersWithCsrf(
    config: ServerConfig
): Parameters? {
    val sessionToken = adminSessionCsrfToken(config)
    val params = receiveParameters()
    if (sessionToken != null) {
        val provided = request.headers["X-CSRF-Token"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: request.queryParameters["csrfToken"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: params["csrfToken"]?.trim()?.takeIf { it.isNotEmpty() }
        if (provided != sessionToken) {
            if (wantsHtml()) {
                respondText(
                    "CSRF validation failed for this administrator action",
                    ContentType.Text.Plain,
                    HttpStatusCode.Forbidden
                )
            } else {
                respond(
                    HttpStatusCode.Forbidden,
                    ErrorResponse("CSRF validation failed for this administrator action", "ADMIN_CSRF_REQUIRED")
                )
            }
            return null
        }
    }
    return params
}

private suspend fun io.ktor.server.application.ApplicationCall.validateDeviceTokenProfileBinding(
    requestedProfileId: String?,
    config: ServerConfig,
    repositories: Repositories
): ValidatedDeviceTokenBinding {
    val profileId = requestedProfileId?.trim()?.takeIf { it.isNotEmpty() }
    if (profileId != null && profileId != config.defaultProfileId && repositories.profiles.getProfile(profileId) == null) {
        respond(
            HttpStatusCode.NotFound,
            ErrorResponse("Profile '$profileId' not found", "PROFILE_NOT_FOUND")
        )
        return ValidatedDeviceTokenBinding(accepted = false, profileId = null)
    }
    return ValidatedDeviceTokenBinding(accepted = true, profileId = profileId)
}

private fun ApplicationCall.wantsJson(): Boolean {
    if (request.queryParameters["format"]?.equals("json", ignoreCase = true) == true) return true
    val accept = request.headers[HttpHeaders.Accept].orEmpty()
    return accept.contains("application/json", ignoreCase = true) &&
        !accept.contains("text/html", ignoreCase = true)
}

private data class RestoreCandidateInspection(
    val recognized: Boolean,
    val migrationVersion: Int,
    val integrityCheck: String
)

private fun resolveAdminDataFile(requestedPath: String, config: ServerConfig): File? {
    val candidate = File(requestedPath).let { if (it.isAbsolute) it else File(config.dataDir, requestedPath) }
    val canonicalDataDir = config.dataDir.canonicalFile
    val canonicalCandidate = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
    return canonicalCandidate.takeIf {
        val path = canonicalCandidate.toPath()
        path == canonicalDataDir.toPath() || path.startsWith(canonicalDataDir.toPath())
    }
}

private fun inspectRestoreCandidate(file: File): RestoreCandidateInspection {
    val db = DatabaseManager(file)
    return try {
        val integrityCheck = db.withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA integrity_check;").use { rs ->
                    if (rs.next()) rs.getString(1) ?: "unknown" else "unknown"
                }
            }
        }
        val tables = db.withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    buildSet {
                        while (rs.next()) {
                            add(rs.getString(1))
                        }
                    }
                }
            }
        }
        val recognized = tables.any { it in recognizedRestoreTables }
        RestoreCandidateInspection(
            recognized = recognized,
            migrationVersion = if (recognized) db.currentMigrationVersion() else 0,
            integrityCheck = integrityCheck
        )
    } catch (_: Throwable) {
        RestoreCandidateInspection(
            recognized = false,
            migrationVersion = 0,
            integrityCheck = "not-a-database"
        )
    }
}

private fun verifyRestoreCandidate(candidate: File, config: ServerConfig): RestoreVerifyResponse {
    val sourceInspection = inspectRestoreCandidate(candidate)
    if (!sourceInspection.recognized) {
        return RestoreVerifyResponse(
            verified = false,
            recognized = false,
            sourcePath = candidate.absolutePath,
            sourceSizeBytes = candidate.length(),
            originalMigrationVersion = sourceInspection.migrationVersion,
            migratedVersion = null,
            latestSupportedVersion = Migrations.LATEST_VERSION,
            integrityCheck = sourceInspection.integrityCheck,
            message = "Restore candidate is not a recognized Tizen Hub database"
        )
    }

    val crypto = CryptoService(config)
    val tempCopy = File(config.dataDir, "restore-verify-${System.nanoTime()}.db")
    return try {
        candidate.copyTo(tempCopy, overwrite = true)
        val tempDb = DatabaseManager(tempCopy)
        val migratedVersion = tempDb.initialize(crypto)
        val integrityCheck = tempDb.withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA integrity_check;").use { rs ->
                    if (rs.next()) rs.getString(1) ?: "unknown" else "unknown"
                }
            }
        }
        val verified = integrityCheck.equals("ok", ignoreCase = true) && migratedVersion <= Migrations.LATEST_VERSION
        RestoreVerifyResponse(
            verified = verified,
            recognized = true,
            sourcePath = candidate.absolutePath,
            sourceSizeBytes = candidate.length(),
            originalMigrationVersion = sourceInspection.migrationVersion,
            migratedVersion = migratedVersion,
            latestSupportedVersion = Migrations.LATEST_VERSION,
            integrityCheck = integrityCheck,
            message = when {
                !integrityCheck.equals("ok", ignoreCase = true) -> "Integrity check failed after dry-run migration"
                migratedVersion > Migrations.LATEST_VERSION -> "Restore candidate uses unsupported future migration version $migratedVersion"
                else -> "Restore candidate verified successfully"
            }
        )
    } catch (t: Throwable) {
        RestoreVerifyResponse(
            verified = false,
            recognized = sourceInspection.recognized,
            sourcePath = candidate.absolutePath,
            sourceSizeBytes = candidate.length(),
            originalMigrationVersion = sourceInspection.migrationVersion,
            migratedVersion = null,
            latestSupportedVersion = Migrations.LATEST_VERSION,
            integrityCheck = sourceInspection.integrityCheck,
            message = "Restore verification failed: ${Redactor.redact(t.message ?: t::class.simpleName ?: "Unknown error")}"
        )
    } finally {
        runCatching { tempCopy.delete() }
    }
}

private fun stageRestoreCandidate(candidate: File, stagedRestore: File, config: ServerConfig): RestoreVerifyResponse {
    stagedRestore.parentFile?.mkdirs()
    if (stagedRestore.exists()) {
        stagedRestore.delete()
    }
    candidate.copyTo(stagedRestore, overwrite = true)
    return verifyRestoreCandidate(stagedRestore, config)
}

private fun suggestedRestoreBackupFile(config: ServerConfig): File {
    val backupDir = File(config.dataDir, "backups")
    return File(backupDir, "pre-restore-live-backup-${System.currentTimeMillis()}.db")
}

private fun suggestedRestoreStagingFile(config: ServerConfig, sourceName: String): File {
    val stagingDir = File(config.dataDir, "restore-staging")
    val safeSourceName = sourceName.ifBlank { "candidate.db" }
    return File(stagingDir, "planned-$safeSourceName")
}

private fun replaceFileAtomically(source: File, target: File, rollbackFile: File) {
    rollbackFile.parentFile?.mkdirs()
    if (rollbackFile.exists()) {
        rollbackFile.delete()
    }
    if (target.exists()) {
        if (!target.renameTo(rollbackFile)) {
            throw IllegalStateException("Failed to move live database into rollback location")
        }
    }
    try {
        if (!source.renameTo(target)) {
            throw IllegalStateException("Failed to promote staged restore into live database path")
        }
    } catch (t: Throwable) {
        if (!target.exists() && rollbackFile.exists()) {
            rollbackFile.renameTo(target)
        }
        throw t
    }
}

private fun rollbackRestoreReplacement(rollbackFile: File, liveDb: File) {
    if (liveDb.exists()) {
        liveDb.delete()
    }
    if (rollbackFile.exists() && !rollbackFile.renameTo(liveDb)) {
        throw IllegalStateException("Failed to restore rollback database into live path")
    }
}

private val recognizedRestoreTables = setOf(
    "profiles",
    "provider_registry",
    "watch_history",
    "watchlist",
    "playback_sessions",
    "telemetry_logs",
    "media_items",
    "provider_item_map",
    "availability_offers",
    "media_assets"
)

private fun listAdminBackups(config: ServerConfig): List<AdminBackupListItemDto> {
    val backupDir = File(config.dataDir, "backups")
    return backupDir.listFiles { file -> file.isFile && file.name.endsWith(".db") }
        .orEmpty()
        .sortedByDescending { it.lastModified() }
        .map { file ->
            val inspection = inspectRestoreCandidate(file)
            AdminBackupListItemDto(
                backupPath = file.absolutePath,
                backupFileName = file.name,
                sizeBytes = file.length(),
                createdAt = file.lastModified(),
                recognized = inspection.recognized,
                migrationVersion = inspection.migrationVersion,
                integrityCheck = inspection.integrityCheck
            )
        }
}

private fun TelemetryLogRecord.toDto() = TelemetryLogDto(
    id = id,
    deviceId = deviceId,
    playbackSessionId = extractPlaybackSessionId(message),
    level = level,
    component = component,
    message = message,
    contextJson = contextJson,
    createdAt = createdAt
)

private fun extractPlaybackSessionId(message: String): String? {
    val prefix = "[playbackSessionId="
    if (!message.startsWith(prefix)) return null
    val endIndex = message.indexOf(']')
    if (endIndex <= prefix.length) return null
    return message.substring(prefix.length, endIndex).takeIf { it.isNotBlank() }
}

private fun escapeHtml(raw: String?): String {
    if (raw == null) return ""
    return buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}

private fun renderAdminHtml(
    config: ServerConfig,
    dbVersion: Int,
    providers: List<ProviderRuntimeStatus>,
    jellyfinServerUrl: String,
    jellyfinUserId: String,
    jellyfinEnabled: Boolean,
    hasExistingApiKey: Boolean,
    liveTvPlaylistUrl: String,
    liveTvName: String,
    liveTvEnabled: Boolean,
    recentLogs: List<TelemetryLogRecord>,
    deviceTokens: List<DeviceTokenListItemDto>,
    backups: List<AdminBackupListItemDto>,
    csrfToken: String,
    notice: String?
): String {
    val noticeHtml = if (!notice.isNullOrBlank()) {
        """<div class="notice">Saved: ${escapeHtml(notice)}</div>"""
    } else ""

    val providerRows = providers.joinToString("\n") { p ->
        """
        <tr>
          <td><code>${escapeHtml(p.id)}</code></td>
          <td>${escapeHtml(p.name)}</td>
          <td>${escapeHtml(p.kind)}</td>
          <td>${if (p.enabled) "Yes" else "No"}</td>
          <td>${escapeHtml(p.healthStatus)}</td>
          <td>${p.failureCount}</td>
          <td>${escapeHtml(p.lastError ?: "-")}</td>
          <td>
            <form method="post" action="/admin/providers/${escapeHtml(p.id)}/reset" style="display:inline">
              <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
              <button type="submit">Reset</button>
            </form>
            <form method="post" action="/admin/providers/${escapeHtml(p.id)}/toggle" style="display:inline;margin-left:6px">
              <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
              <button type="submit">${if (p.enabled) "Disable" else "Enable"}</button>
            </form>
          </td>
        </tr>
        """.trimIndent()
    }

    val logRows = recentLogs.joinToString("\n") { log ->
        """
        <tr>
          <td>${log.createdAt}</td>
          <td>${escapeHtml(log.level)}</td>
          <td>${escapeHtml(log.component)}</td>
          <td>${escapeHtml(log.message)}</td>
        </tr>
        """.trimIndent()
    }

    val deviceRows = if (deviceTokens.isEmpty()) {
        "<tr><td colspan=\"5\">No registered consumer devices.</td></tr>"
    } else {
        deviceTokens.joinToString("\n") { device ->
            """
            <tr>
              <td><code>${escapeHtml(device.id)}</code></td>
              <td>${escapeHtml(device.name)}</td>
              <td>${device.createdAt}</td>
              <td>${device.lastUsedAt ?: '-'}</td>
              <td>
                <form method="post" action="/admin/consumer-devices/${escapeHtml(device.id)}/revoke">
                  <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
                  <button type="submit">Revoke</button>
                </form>
              </td>
            </tr>
            """.trimIndent()
        }
    }

    val backupRows = if (backups.isEmpty()) {
        "<tr><td colspan=\"6\">No backups created yet.</td></tr>"
    } else {
        backups.joinToString("\n") { backup ->
            """
            <tr>
              <td><code>${escapeHtml(backup.backupFileName)}</code></td>
              <td>${backup.sizeBytes}</td>
              <td>${backup.createdAt}</td>
              <td>${if (backup.recognized) "recognized" else "unrecognized"}</td>
              <td>${backup.migrationVersion}</td>
              <td>${escapeHtml(backup.integrityCheck)}</td>
            </tr>
            """.trimIndent()
        }
    }

    val checkedAttr = if (jellyfinEnabled) "checked" else ""
    val liveTvCheckedAttr = if (liveTvEnabled) "checked" else ""
    val apiKeyPlaceholder = if (hasExistingApiKey) "(stored encrypted; enter new key to replace)" else "Enter Jellyfin API key"
    val flagRows = config.featureFlags.toMap().entries.joinToString("\n") { (flagName, flagVal) ->
        "<tr><td><code>${escapeHtml(flagName)}</code></td><td>${if (flagVal) "enabled" else "disabled"}</td></tr>"
    }

    return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8"/>
  <title>Universal Hub Admin</title>
  <style>
    body { font-family: system-ui, sans-serif; margin: 24px; background: #11151c; color: #e6edf3; }
    h1, h2 { color: #f0f6fc; }
    table { border-collapse: collapse; width: 100%; margin: 12px 0 24px; }
    th, td { border: 1px solid #30363d; padding: 8px 10px; text-align: left; }
    th { background: #161b22; }
    input[type=text], input[type=password], input[type=url] { width: 340px; padding: 6px; background: #0d1117; color: #e6edf3; border: 1px solid #30363d; }
    button { padding: 6px 12px; background: #238636; color: #fff; border: 0; border-radius: 4px; cursor: pointer; }
    .notice { padding: 10px; background: #1f6feb33; border: 1px solid #1f6feb; margin-bottom: 16px; }
    a { color: #58a6ff; }
  </style>
</head>
<body>
  <h1>Universal Entertainment Hub — Admin</h1>
  <p>Version: <strong>${escapeHtml(config.serverVersion)}</strong> | DB Migration: <strong>v$dbVersion</strong> | <a href="/admin/logs">All Telemetry Logs</a> | <a href="/api/v2/health">Health JSON</a></p>
  <form method="post" action="/admin/logout" style="margin-bottom:16px"><input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" /><button type="submit">Sign Out</button></form>
  $noticeHtml
  <h2>Providers</h2>
  <table>
    <thead><tr><th>ID</th><th>Name</th><th>Kind</th><th>Enabled</th><th>Health</th><th>Failures</th><th>Last Error</th><th>Action</th></tr></thead>
    <tbody>$providerRows</tbody>
  </table>

  <h2>Configure Jellyfin</h2>
  <form method="post" action="/admin/providers/jellyfin">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <p><label>Server URL:<br/><input type="url" name="serverUrl" value="${escapeHtml(jellyfinServerUrl)}" placeholder="http://192.168.1.50:8096" required/></label></p>
    <p><label>API Key:<br/><input type="password" name="apiKey" value="" placeholder="${escapeHtml(apiKeyPlaceholder)}"/></label></p>
    <p><label>User ID (optional):<br/><input type="text" name="userId" value="${escapeHtml(jellyfinUserId)}" placeholder="optional"/></label></p>
    <p><label><input type="checkbox" name="enabled" $checkedAttr/> Enabled</label></p>
    <button type="submit">Save Jellyfin Config</button>
  </form>
  <form method="post" action="/admin/providers/jellyfin/sync" style="margin-top:8px">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <button type="submit">Sync Jellyfin Library</button>
  </form>

  <h2>Configure Live TV (Authorized M3U or Xtream + XMLTV EPG)</h2>
  <form method="post" action="/admin/providers/livetv">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <p><label>Authorized M3U Playlist URL:<br/><input type="url" name="playlistUrl" value="${escapeHtml(liveTvPlaylistUrl)}" placeholder="https://example.com/authorized-playlist.m3u"/></label></p>
    <p><label>XMLTV EPG URL (optional):<br/><input type="url" name="epgUrl" value="" placeholder="https://example.com/epg.xml"/></label></p>
    <p><label>Xtream Server URL (optional, overrides M3U when filled):<br/><input type="url" name="xtreamServerUrl" value="" placeholder="https://example.com:8080"/></label></p>
    <p><label>Xtream Username (optional):<br/><input type="text" name="xtreamUsername" value=""/></label></p>
    <p><label>Xtream Password (optional, stored encrypted):<br/><input type="password" name="xtreamPassword" value=""/></label></p>
    <p><label>Display Name:<br/><input type="text" name="name" value="${escapeHtml(liveTvName)}" placeholder="Live TV"/></label></p>
    <p><label><input type="checkbox" name="enabled" $liveTvCheckedAttr/> Enabled</label></p>
    <p><small>Note: Requires <code>TIZEN_FF_LIVE_TV=true</code> to activate; <code>SsrfValidator</code> is enforced on playlist, EPG, Xtream, and stream URLs.</small></p>
    <button type="submit">Save Live TV Config</button>
  </form>
  <form method="post" action="/admin/providers/livetv/health" style="margin-top:8px">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <button type="submit">Check Live Channel Health</button>
  </form>

  <h2>Feature Flags</h2>
  <table>
    <thead><tr><th>Flag</th><th>State</th></tr></thead>
    <tbody>$flagRows</tbody>
  </table>

  <h2>Configure TMDB (Metadata &amp; Watch Providers)</h2>
  <form method="post" action="/admin/providers/tmdb">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <p><label>TMDB Read Access Token (v4 Bearer):<br/><input type="password" name="readToken" value="" placeholder="Enter TMDB Read Access Token"/></label></p>
    <p><label>TMDB API Key (v3):<br/><input type="password" name="apiKey" value="" placeholder="Enter TMDB API Key"/></label></p>
    <p><label><input type="checkbox" name="enabled" checked/> Enabled</label></p>
    <button type="submit">Save TMDB Config</button>
  </form>

  <h2>Add CloudStream Plugin Repository</h2>
  <form method="post" action="/admin/repos">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <p><label>Repository <code>repo.json</code> URL:<br/><input type="url" name="url" value="" placeholder="https://raw.githubusercontent.com/.../repo.json"/></label></p>
    <button type="submit">Add Repository</button>
  </form>

  <h2>Consumer Devices</h2>
  <form method="post" action="/admin/consumer-devices">
    <input type="hidden" name="csrfToken" value="${escapeHtml(csrfToken)}" />
    <p><label>Device Name:<br/><input type="text" name="name" value="" placeholder="Living Room TV"/></label></p>
    <button type="submit">Issue Device Token</button>
  </form>
  <table>
    <thead><tr><th>ID</th><th>Name</th><th>Created</th><th>Last Used</th><th>Action</th></tr></thead>
    <tbody>$deviceRows</tbody>
  </table>

  <h2>Backups</h2>
  <form method="post" action="/admin/backup/create">
    <button type="submit">Create Backup Snapshot</button>
  </form>
  <p><a href="/admin/backups?format=json">Backups JSON</a></p>
  <table>
    <thead><tr><th>File</th><th>Bytes</th><th>Created</th><th>Recognized</th><th>Migration</th><th>Integrity</th></tr></thead>
    <tbody>$backupRows</tbody>
  </table>

  <h2>Recent Telemetry Logs (Redacted)</h2>
  <table>
    <thead><tr><th>Timestamp</th><th>Level</th><th>Component</th><th>Message</th></tr></thead>
    <tbody>$logRows</tbody>
  </table>
</body>
</html>
    """.trimIndent()
}

private fun renderAdminLoginHtml(error: String?): String {
    val errorHtml = when (error) {
        "invalid" -> "<div class=\"notice error\">Invalid administrator secret.</div>"
        "not-configured" -> "<div class=\"notice error\">TIZEN_ADMIN_SECRET is not configured on the server.</div>"
        else -> ""
    }
    return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8"/>
  <title>Admin Login</title>
  <style>
    body { font-family: system-ui, sans-serif; margin: 24px; background: #11151c; color: #e6edf3; display:flex; min-height:100vh; align-items:center; justify-content:center; }
    .card { width:min(420px, 92vw); background:#161b22; border:1px solid #30363d; border-radius:12px; padding:24px; }
    h1 { margin-top:0; }
    input[type=password] { width:100%; padding:10px; background:#0d1117; color:#e6edf3; border:1px solid #30363d; border-radius:6px; }
    button { margin-top:16px; width:100%; padding:10px 12px; background:#238636; color:#fff; border:0; border-radius:6px; cursor:pointer; }
    .notice { padding:10px; background:#1f6feb33; border:1px solid #1f6feb; margin-bottom:16px; border-radius:6px; }
    .notice.error { background:#da363333; border-color:#f85149; }
    p { color:#aeb6c2; }
  </style>
</head>
<body>
  <div class="card">
    <h1>Universal Hub Admin</h1>
    <p>Sign in with the configured administrator secret.</p>
    $errorHtml
    <form method="post" action="/admin/login">
      <label for="adminSecret">Administrator Secret</label>
      <input id="adminSecret" type="password" name="adminSecret" autocomplete="current-password" required />
      <button type="submit">Sign In</button>
    </form>
  </div>
</body>
</html>
    """.trimIndent()
}

private fun renderAdminLogsHtml(logs: List<TelemetryLogDto>): String {
    val rows = logs.joinToString("\n") { log ->
        """
        <tr>
          <td>${log.id}</td>
          <td>${log.createdAt}</td>
          <td>${escapeHtml(log.deviceId ?: "-")}</td>
          <td>${escapeHtml(log.level)}</td>
          <td>${escapeHtml(log.component)}</td>
          <td>${escapeHtml(log.message)}</td>
          <td><code>${escapeHtml(log.contextJson ?: "")}</code></td>
        </tr>
        """.trimIndent()
    }
    return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8"/>
  <title>Telemetry Logs — Universal Hub</title>
  <style>
    body { font-family: system-ui, sans-serif; margin: 24px; background: #11151c; color: #e6edf3; }
    table { border-collapse: collapse; width: 100%; }
    th, td { border: 1px solid #30363d; padding: 8px 10px; text-align: left; }
    th { background: #161b22; }
    a { color: #58a6ff; }
  </style>
</head>
<body>
  <h1>Telemetry Logs (Redacted)</h1>
  <p><a href="/admin">Back to Admin</a> | <a href="/admin/logs?format=json">JSON</a></p>
  <table>
    <thead><tr><th>ID</th><th>Created</th><th>Device</th><th>Level</th><th>Component</th><th>Message</th><th>Context</th></tr></thead>
    <tbody>$rows</tbody>
  </table>
</body>
</html>
    """.trimIndent()
}
