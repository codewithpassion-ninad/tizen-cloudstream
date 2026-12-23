package com.lagradost.cloudstream.tizen.routes

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.PlaybackResolveRequest
import com.lagradost.cloudstream.tizen.api.PlaybackResolveResponse
import com.lagradost.cloudstream.tizen.api.ProfileDto
import com.lagradost.cloudstream.tizen.api.ProgressUpdateRequest
import com.lagradost.cloudstream.tizen.api.ProgressUpdateResponse
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeBridge
import com.lagradost.cloudstream.tizen.api.TelemetryLogRequest
import com.lagradost.cloudstream.tizen.api.TelemetryLogResponse
import com.lagradost.cloudstream.tizen.api.WatchlistAddRequest
import com.lagradost.cloudstream.tizen.api.WatchlistDeleteResponse
import com.lagradost.cloudstream.tizen.api.WatchlistItemDto
import com.lagradost.cloudstream.tizen.api.WatchlistSavedResponse
import com.lagradost.cloudstream.tizen.requestId
import com.lagradost.cloudstream.tizen.catalog.ContentMatcher
import com.lagradost.cloudstream.tizen.catalog.ProfilePreferencesRequest
import com.lagradost.cloudstream.tizen.catalog.TmdbClient
import com.lagradost.cloudstream.tizen.catalog.V4AvailabilitySummary
import com.lagradost.cloudstream.tizen.catalog.V4Envelope
import com.lagradost.cloudstream.tizen.catalog.V4Error
import com.lagradost.cloudstream.tizen.catalog.V4HealthPayload
import com.lagradost.cloudstream.tizen.catalog.V4Meta
import com.lagradost.cloudstream.tizen.catalog.V4OfferItem
import com.lagradost.cloudstream.tizen.catalog.V4SearchItem
import com.lagradost.cloudstream.tizen.catalog.WatchedToggleRequest
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.playback.FfmpegProcessor
import com.lagradost.cloudstream.tizen.playback.HlsAnalyser
import com.lagradost.cloudstream.tizen.playback.PlaybackRuntimeMetrics
import com.lagradost.cloudstream.tizen.providers.CanonicalId
import com.lagradost.cloudstream.tizen.providers.JellyfinProvider
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

private val v4SyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val v4PrefJson = Json { ignoreUnknownKeys = true; isLenient = true }
private fun io.ktor.server.application.ApplicationCall.reqId(): String = requestId()

@Serializable
private data class V4PairStartRequest(
    val deviceName: String? = null,
    val profileId: String? = null
)

@Serializable
private data class V4PairStartResponse(
    val pairingId: String,
    val code: String,
    val approvalToken: String,
    val deviceName: String,
    val profileId: String? = null,
    val expiresAt: Long,
    val expiresInMs: Long
)

@Serializable
private data class V4PairPollRequest(
    val approvalToken: String? = null
)

@Serializable
private data class V4PairPollResponse(
    val pairingId: String,
    val status: String,
    val approved: Boolean,
    val completed: Boolean,
    val deviceToken: String? = null,
    val deviceTokenId: String? = null,
    val profileId: String? = null,
    val expiresAt: Long,
    val failedPollAttempts: Int,
    val retryAfterMs: Long? = null
)

@Serializable
private data class V4PairApproveResponse(
    val approved: Boolean,
    val id: String,
    val deviceTokenId: String,
    val profileId: String? = null,
    val approvedAt: Long,
    val expiresAt: Long
)

@Serializable
private data class V4PairRevokeRequest(
    val id: String? = null
)

@Serializable
private data class V4PairRevokeResponse(
    val revoked: Boolean,
    val id: String
)

@Serializable
private data class V4MetricsPayload(
    val requestId: String,
    val timestamp: Long,
    val activePlaybackSessions: Int,
    val telemetryLogsCount: Int,
    val telemetryErrorCount: Int,
    val runtime: V4MetricsRuntime,
    val providerSummary: V4MetricsProviderSummary,
    val providers: List<V4MetricsProviderItem>,
    val artworkCache: V4MetricsArtworkCache,
    val featureFlags: Map<String, Boolean>
)

@Serializable
private data class V4MetricsRuntime(
    val gateway: V4MetricsGatewayRuntime,
    val ffmpeg: V4MetricsFfmpegRuntime
)

@Serializable
private data class V4MetricsGatewayRuntime(
    val reconnectAttempts: Long,
    val reconnectSuccesses: Long,
    val reconnectFailures: Long
)

@Serializable
private data class V4MetricsFfmpegRuntime(
    val activeStreams: Int,
    val startedStreams: Long,
    val errorStreams: Long
)

@Serializable
private data class V4MetricsProviderSummary(
    val total: Int,
    val enabled: Int,
    val healthy: Int,
    val degraded: Int,
    val openCircuit: Int,
    val configError: Int,
    val needsAuth: Int,
    val disabled: Int
)

@Serializable
private data class V4MetricsProviderItem(
    val id: String,
    val kind: String,
    val enabled: Boolean,
    val healthStatus: String,
    val failureCount: Int
)

@Serializable
private data class V4MetricsArtworkCache(
    val totalFiles: Int,
    val metadataFiles: Int,
    val imageFiles: Int,
    val totalBytes: Long,
    val maxBytes: Long
)

private suspend fun io.ktor.server.application.ApplicationCall.resolveV4ProfileId(
    requestedProfileId: String?,
    config: ServerConfig,
    repositories: Repositories,
    reqId: () -> String,
    allowCreateDefault: Boolean = true,
    routeParamProfileId: Boolean = false
): String? {
    val profileId = requestedProfileId?.takeIf { it.isNotBlank() } ?: config.defaultProfileId
    val access = resolveConsumerAccessContext(config, repositories)
    if (config.featureFlags.enableConsumerAuth && !access.admin) {
        val boundProfileId = access.deviceToken?.profileId
        if (!boundProfileId.isNullOrBlank() && profileId != boundProfileId) {
            respond(
                HttpStatusCode.Forbidden,
                V4Envelope<Unit>(
                    meta = V4Meta(this.reqId()),
                    error = V4Error(
                        "DEVICE_PROFILE_MISMATCH",
                        "This device token is bound to profile '$boundProfileId' and cannot access profile '$profileId'"
                    )
                )
            )
            return null
        }
        if (boundProfileId.isNullOrBlank() && profileId != config.defaultProfileId) {
            respond(
                HttpStatusCode.Forbidden,
                V4Envelope<Unit>(
                    meta = V4Meta(this.reqId()),
                    error = V4Error(
                        if (routeParamProfileId) "PROFILE_ADMIN_REQUIRED" else "DEVICE_PROFILE_MISMATCH",
                        if (routeParamProfileId) {
                            "Admin access is required to access non-default profiles until this device is bound to one"
                        } else {
                            "Unbound consumer device tokens may only access the default profile"
                        }
                    )
                )
            )
            return null
        }
    }
    if (profileId == config.defaultProfileId) {
        if (allowCreateDefault) {
            repositories.profiles.ensureDefaultProfile()
        }
        return profileId
    }
    if (repositories.profiles.getProfile(profileId) == null) {
        respond(
            HttpStatusCode.NotFound,
            V4Envelope<Unit>(
                meta = V4Meta(this.reqId()),
                error = V4Error("PROFILE_NOT_FOUND", "Profile '$profileId' not found", false)
            )
        )
        return null
    }
    return profileId
}

fun Route.v4Routes(
    config: ServerConfig,
    repositories: Repositories,
    providerManager: ProviderManager,
    providerBridge: ProviderRuntimeBridge,
    tmdbClient: TmdbClient,
    contentMatcher: ContentMatcher,
    artworkCache: ArtworkCache,
    hlsAnalyser: HlsAnalyser,
    ssrfValidator: SsrfValidator,
    okHttpClient: OkHttpClient,
    ffmpegProcessor: FfmpegProcessor = FfmpegProcessor()
) {
    get("/api/v4/health") {
        val statuses = providerBridge.listStatuses()
        val payload = V4HealthPayload(
            status = "ok",
            version = config.serverVersion,
            tmdbConfigured = tmdbClient.isConfigured(),
            defaultRegion = config.defaultRegion,
            providersCount = statuses.size,
            featureFlags = config.featureFlags.toMap()
        )
        call.respond(HttpStatusCode.OK, V4Envelope(data = payload, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/metrics") {
        if (!call.requireAdminAccess(config)) return@get
        val providerStatuses = providerBridge.listStatuses()
        val artworkStats = artworkCache.stats()
        val runtimeMetrics = PlaybackRuntimeMetrics.snapshot()
        val payload = V4MetricsPayload(
            requestId = call.reqId(),
            timestamp = System.currentTimeMillis(),
            activePlaybackSessions = repositories.playbackSessions.countActive(),
            telemetryLogsCount = repositories.telemetry.countRecent(),
            telemetryErrorCount = repositories.telemetry.countRecent("ERROR"),
            runtime = V4MetricsRuntime(
                gateway = V4MetricsGatewayRuntime(
                    reconnectAttempts = runtimeMetrics.gateway.reconnectAttempts,
                    reconnectSuccesses = runtimeMetrics.gateway.reconnectSuccesses,
                    reconnectFailures = runtimeMetrics.gateway.reconnectFailures
                ),
                ffmpeg = V4MetricsFfmpegRuntime(
                    activeStreams = runtimeMetrics.ffmpeg.activeStreams,
                    startedStreams = runtimeMetrics.ffmpeg.startedStreams,
                    errorStreams = runtimeMetrics.ffmpeg.errorStreams
                )
            ),
            providerSummary = V4MetricsProviderSummary(
                total = providerStatuses.size,
                enabled = providerStatuses.count { it.enabled },
                healthy = providerStatuses.count { it.healthStatus == "HEALTHY" },
                degraded = providerStatuses.count { it.healthStatus == "DEGRADED" },
                openCircuit = providerStatuses.count { it.healthStatus == "CIRCUIT_OPEN" },
                configError = providerStatuses.count { it.healthStatus == "CONFIG_ERROR" },
                needsAuth = providerStatuses.count { it.healthStatus == "NEEDS_AUTH" },
                disabled = providerStatuses.count { it.healthStatus == "DISABLED" }
            ),
            providers = providerStatuses.map {
                V4MetricsProviderItem(
                    id = it.id,
                    kind = it.kind,
                    enabled = it.enabled,
                    healthStatus = it.healthStatus,
                    failureCount = it.failureCount
                )
            },
            artworkCache = V4MetricsArtworkCache(
                totalFiles = artworkStats.totalFiles,
                metadataFiles = artworkStats.metadataFiles,
                imageFiles = artworkStats.imageFiles,
                totalBytes = artworkStats.totalBytes,
                maxBytes = artworkStats.maxBytes
            ),
            featureFlags = config.featureFlags.toMap()
        )
        call.respond(HttpStatusCode.OK, V4Envelope(data = payload, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/home") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val region = call.request.queryParameters["region"]?.takeIf { it.isNotBlank() }?.uppercase()
            ?: config.defaultRegion
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get
        val home = contentMatcher.getHome(region = region, profileId = profileId)
        call.respond(HttpStatusCode.OK, V4Envelope(data = home, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/search") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val query = call.request.queryParameters["q"].orEmpty().trim()
        val type = call.request.queryParameters["type"]?.takeIf { it.isNotBlank() }
        val region = call.request.queryParameters["region"]?.takeIf { it.isNotBlank() }?.uppercase()
            ?: config.defaultRegion
        val page = call.request.queryParameters["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get

        if (query.isBlank()) {
            return@get call.respond(
                HttpStatusCode.OK,
                V4Envelope(
                    data = emptyList<V4SearchItem>(),
                    meta = V4Meta(requestId = call.reqId(), page = page, pageSize = 20, hasMore = false)
                )
            )
        }

        val includeMetadata = call.request.queryParameters["includeMetadata"]?.equals("true", ignoreCase = true) == true
        val (items, hasMore) = contentMatcher.searchUnified(
            query = query,
            mediaTypeFilter = type,
            region = region,
            page = page,
            profileId = profileId,
            includeMetadataFallback = includeMetadata
        )
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(
                data = items,
                meta = V4Meta(requestId = call.reqId(), page = page, pageSize = items.size, hasMore = hasMore)
            )
        )
    }

    post("/api/v4/auth/pair/start") {
        if (!config.featureFlags.enableTvPairing) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PAIRING_DISABLED", "TV pairing is disabled"))
            )
        }
        val request = call.receive<V4PairStartRequest>()
        val profileId = request.profileId?.trim()?.takeIf { it.isNotEmpty() }
        if (profileId != null && profileId != config.defaultProfileId && repositories.profiles.getProfile(profileId) == null) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PROFILE_NOT_FOUND", "Profile '$profileId' not found"))
            )
        }
        val started = repositories.pairings.start(request.deviceName.orEmpty(), profileId)
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(
                data = V4PairStartResponse(
                    pairingId = started.id,
                    code = started.code,
                    approvalToken = started.approvalToken,
                    deviceName = started.deviceName,
                    profileId = started.profileId,
                    expiresAt = started.expiresAt,
                    expiresInMs = (started.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
                ),
                meta = V4Meta(requestId = call.reqId())
            )
        )
    }

    post("/api/v4/auth/pair/poll") {
        if (!config.featureFlags.enableTvPairing) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PAIRING_DISABLED", "TV pairing is disabled"))
            )
        }
        val request = call.receive<V4PairPollRequest>()
        val token = request.approvalToken?.trim().orEmpty()
        if (token.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_APPROVAL_TOKEN", "approvalToken is required"))
            )
        }
        val polled = repositories.pairings.poll(token)
            ?: return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PAIRING_NOT_FOUND", "Pairing request not found"))
            )
        val status = when {
            polled.request.revokedAt != null -> "REVOKED"
            polled.request.approvedAt == null -> "PENDING"
            polled.completed -> "APPROVED"
            else -> "APPROVED"
        }
        val httpStatus = when {
            polled.request.revokedAt != null -> HttpStatusCode.TooManyRequests
            polled.completed -> HttpStatusCode.OK
            else -> HttpStatusCode.Accepted
        }
        call.respond(
            httpStatus,
            V4Envelope(
                data = V4PairPollResponse(
                    pairingId = polled.request.id,
                    status = status,
                    approved = polled.request.approvedAt != null,
                    completed = polled.completed,
                    deviceToken = polled.issuedToken?.token,
                    deviceTokenId = polled.issuedToken?.id ?: polled.request.issuedDeviceTokenId,
                    profileId = polled.issuedToken?.profileId ?: polled.request.profileId,
                    expiresAt = polled.request.expiresAt,
                    failedPollAttempts = polled.request.failedApprovalAttempts,
                    retryAfterMs = if (!polled.completed && polled.request.revokedAt == null) 1_000L else null
                ),
                meta = V4Meta(requestId = call.reqId())
            )
        )
    }

    post("/api/v4/auth/pair/approve") {
        if (!config.featureFlags.enableTvPairing) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PAIRING_DISABLED", "TV pairing is disabled"))
            )
        }
        if (!call.requireAdminAccess(config)) return@post
        val request = call.receive<com.lagradost.cloudstream.tizen.routes.PairingApprovalRequest>()
        val code = request.code?.trim().orEmpty()
        if (code.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_PAIRING_CODE", "code is required"))
            )
        }
        val profileId = request.profileId?.trim()?.takeIf { it.isNotEmpty() }
        if (profileId != null && profileId != config.defaultProfileId && repositories.profiles.getProfile(profileId) == null) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PROFILE_NOT_FOUND", "Profile '$profileId' not found"))
            )
        }
        val approved = repositories.pairings.approve(code, profileId)
            ?: run {
                val attemptsRemaining = repositories.pairings.approvalAttemptsRemaining(code)
                val status = if (attemptsRemaining == 0) HttpStatusCode.TooManyRequests else HttpStatusCode.NotFound
                val errorCode = if (attemptsRemaining == 0) "PAIRING_RATE_LIMITED" else "PAIRING_NOT_FOUND"
                val message = if (attemptsRemaining == 0) {
                    "Too many invalid pairing approval attempts for code '$code'"
                } else {
                    "Pairing code not found or expired"
                }
                return@post call.respond(
                    status,
                    V4Envelope<Unit>(
                        meta = V4Meta(call.reqId()),
                        error = V4Error(errorCode, message, retryable = attemptsRemaining > 0, details = listOf("attemptsRemaining=$attemptsRemaining"))
                    )
                )
            }
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(
                data = V4PairApproveResponse(
                    approved = true,
                    id = approved.id,
                    deviceTokenId = approved.deviceTokenId,
                    profileId = approved.profileId,
                    approvedAt = approved.approvedAt,
                    expiresAt = approved.expiresAt
                ),
                meta = V4Meta(requestId = call.reqId())
            )
        )
    }

    post("/api/v4/auth/pair/revoke") {
        if (!config.featureFlags.enableTvPairing) {
            return@post call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PAIRING_DISABLED", "TV pairing is disabled"))
            )
        }
        if (!call.requireAdminAccess(config)) return@post
        val request = call.receive<V4PairRevokeRequest>()
        val id = request.id?.trim().orEmpty()
        if (id.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_PAIRING_ID", "id is required"))
            )
        }
        val revoked = repositories.pairings.revoke(id)
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(data = V4PairRevokeResponse(revoked = revoked, id = id), meta = V4Meta(requestId = call.reqId()))
        )
    }

    get("/api/v4/browse") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val type = call.request.queryParameters["type"]?.takeIf { it.isNotBlank() }
        val genre = call.request.queryParameters["genre"]?.takeIf { it.isNotBlank() }
        val year = call.request.queryParameters["year"]?.toIntOrNull()
        val providerId = call.request.queryParameters["providerId"]?.takeIf { it.isNotBlank() }
        val region = call.request.queryParameters["region"]?.takeIf { it.isNotBlank() }?.uppercase()
            ?: config.defaultRegion
        val page = call.request.queryParameters["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get

        val (items, hasMore) = contentMatcher.browse(
            mediaTypeFilter = type,
            genre = genre,
            year = year,
            providerId = providerId,
            region = region,
            page = page,
            profileId = profileId
        )
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(
                data = items,
                meta = V4Meta(requestId = call.reqId(), page = page, pageSize = 20, hasMore = hasMore)
            )
        )
    }

    get("/api/v4/library") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val providerId = call.request.queryParameters["providerId"]?.takeIf { it.isNotBlank() }
        val type = call.request.queryParameters["type"]?.takeIf { it.isNotBlank() }
        val unwatchedOnly = call.request.queryParameters["unwatchedOnly"]?.equals("true", ignoreCase = true) == true
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get

        val library = contentMatcher.getLibrary(
            providerId = providerId,
            mediaTypeFilter = type,
            unwatchedOnly = unwatchedOnly,
            profileId = profileId
        )
        call.respond(HttpStatusCode.OK, V4Envelope(data = library, meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/library/sync") {
        if (!call.requireAdminAccess(config)) return@post
        val providerId = call.request.queryParameters["providerId"]?.takeIf { it.isNotBlank() }
        val result = contentMatcher.syncLibrary(providerId = providerId)
        call.respond(HttpStatusCode.OK, V4Envelope(data = result, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/titles/{canonicalId}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val canonicalId = call.parameters["canonicalId"]
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_ID", "Missing canonicalId"))
            )
        val region = call.request.queryParameters["region"]?.takeIf { it.isNotBlank() }?.uppercase()
            ?: config.defaultRegion
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get

        val details = contentMatcher.getTitleDetails(canonicalId, region, profileId)
            ?: return@get call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("TITLE_NOT_FOUND", "Title not found"))
            )

        call.respond(HttpStatusCode.OK, V4Envelope(data = details, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/titles/{canonicalId}/seasons/{seasonNumber}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val canonicalId = call.parameters["canonicalId"]
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_ID", "Missing canonicalId"))
            )
        val seasonNumber = call.parameters["seasonNumber"]?.toIntOrNull()
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("INVALID_SEASON", "Invalid seasonNumber"))
            )
        val region = call.request.queryParameters["region"]?.takeIf { it.isNotBlank() }?.uppercase()
            ?: config.defaultRegion
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get

        val season = contentMatcher.getTitleSeason(canonicalId, seasonNumber, region, profileId)
            ?: return@get call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("SEASON_NOT_FOUND", "Season not found"))
            )

        call.respond(HttpStatusCode.OK, V4Envelope(data = season, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/titles/{canonicalId}/offers") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val canonicalId = call.parameters["canonicalId"]
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_ID", "Missing canonicalId"))
            )
        if (!config.featureFlags.enableCommercialOffers) {
            return@get call.respond(
                HttpStatusCode.OK,
                V4Envelope(data = emptyList<V4OfferItem>(), meta = V4Meta(requestId = call.reqId()))
            )
        }
        val region = call.request.queryParameters["region"]?.takeIf { it.isNotBlank() }?.uppercase()
            ?: config.defaultRegion

        val existing = repositories.availabilityOffers.getOffers(canonicalId, region)
        val offers = if (existing.isEmpty() && canonicalId.startsWith("tmdb:")) {
            tmdbClient.getDetails(canonicalId, region)?.offers ?: emptyList()
        } else {
            existing
        }

        val dtos = offers.map { o ->
            V4OfferItem(
                id = o.id,
                offerType = o.offerType,
                serviceName = o.serviceName,
                serviceLogoUrl = o.serviceLogoUrl,
                webUrl = o.webUrl,
                deeplinkUrl = o.deeplinkUrl,
                priceAmount = o.priceAmount,
                currency = o.currency,
                qualityLabel = o.qualityLabel,
                regionCode = o.regionCode,
                checkedAt = o.checkedAt,
                expiresAt = o.expiresAt,
                sourceAttribution = o.sourceAttribution
            )
        }
        call.respond(HttpStatusCode.OK, V4Envelope(data = dtos, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/titles/{canonicalId}/sources") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val canonicalId = call.parameters["canonicalId"]
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_ID", "Missing canonicalId"))
            )
        val sources = contentMatcher.getTitleSources(canonicalId)
        call.respond(HttpStatusCode.OK, V4Envelope(data = sources, meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/playback/resolve") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<PlaybackResolveRequest>()
        if ((req.canonicalId ?: "").contains(":trailer:")) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(
                    meta = V4Meta(call.reqId()),
                    error = V4Error("TRAILER_NOT_FEATURE", "Trailers cannot be played as feature films", false)
                )
            )
        }

        val explicitProvider = req.providerId?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals("tmdb", ignoreCase = true)
        }
        val rawCid = req.canonicalId.orEmpty().trim()
        val mappedReq = when {
            explicitProvider != null -> {
                val targetMedia = req.mediaId.trim().takeIf { it.isNotEmpty() }
                    ?: rawCid.takeIf { it.startsWith("$explicitProvider:") }?.removePrefix("$explicitProvider:")
                    ?: repositories.providerItemMap.findSiblingMappings(rawCid)
                        .firstOrNull { it.providerId == explicitProvider }?.providerItemId
                    ?: req.mediaId
                req.copy(
                    providerId = explicitProvider,
                    mediaId = targetMedia,
                    canonicalId = rawCid.ifBlank { "$explicitProvider:$targetMedia" }
                )
            }
            rawCid.startsWith("tmdb:") -> {
                val mappings = repositories.providerItemMap.findSiblingMappings(rawCid)
                val mapped = mappings.firstOrNull {
                    providerManager.getProvider(it.providerId) != null ||
                        providerManager.getPersonalLibraryProvider(it.providerId) != null
                } ?: mappings.firstOrNull()
                    ?: return@post call.respond(
                        HttpStatusCode.UnprocessableEntity,
                        V4Envelope<Unit>(
                            meta = V4Meta(call.reqId()),
                            error = V4Error(
                                code = "NO_IN_APP_SOURCE",
                                message = "No playable in-app source available for '$rawCid'.",
                                retryable = false
                            )
                        )
                    )
                req.copy(
                    providerId = mapped.providerId,
                    mediaId = mapped.providerItemId,
                    canonicalId = rawCid
                )
            }
            else -> req
        }

        val (status, body) = try {
            resolvePlaybackSession(
                req = mappedReq,
                config = config,
                repositories = repositories,
                providerManager = providerManager,
                hlsAnalyser = hlsAnalyser,
                ssrfValidator = ssrfValidator,
                okHttpClient = okHttpClient,
                ffmpegProcessor = ffmpegProcessor
            )
        } catch (se: SsrfException) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                V4Envelope<Unit>(
                    meta = V4Meta(call.reqId()),
                    error = V4Error(
                        code = "SSRF_BLOCKED",
                        message = Redactor.redact(se.message ?: "Blocked upstream URL"),
                        retryable = false
                    )
                )
            )
        }

        when (body) {
            is PlaybackResolveResponse -> {
                call.respond(status, V4Envelope(data = body, meta = V4Meta(requestId = call.reqId())))
            }
            is ErrorResponse -> {
                call.respond(
                    status,
                    V4Envelope<Unit>(
                        meta = V4Meta(call.reqId()),
                        error = V4Error(
                            code = body.code ?: "ERROR",
                            message = body.error,
                            retryable = false,
                            details = body.details
                        )
                    )
                )
            }
            else -> call.respond(status, body)
        }
    }

    post("/api/v4/playback/{sessionId}/close") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val token = call.parameters["sessionId"].orEmpty()
        val closed = if (token.isNotBlank()) repositories.playbackSessions.invalidateByToken(token) else false
        call.respond(HttpStatusCode.OK, V4Envelope(data = mapOf("closed" to closed), meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/history/continue-watching") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val profileId = call.request.queryParameters["profileId"]?.takeIf { it.isNotBlank() }
            ?: config.defaultProfileId
        if (profileId == config.defaultProfileId) {
            repositories.profiles.ensureDefaultProfile()
        }
        val items = repositories.watchHistory.listContinueWatching(profileId, limit = 20).map { h ->
            val (_, posterUrl) = resolveV4Artwork(h.posterUrl, artworkCache)
            V4SearchItem(
                canonicalId = h.canonicalId,
                mediaType = if (h.episodeId != null) "SERIES" else "MOVIE",
                title = h.title,
                posterArtworkUrl = posterUrl,
                availabilitySummary = V4AvailabilitySummary(
                    primaryState = "PLAYABLE_IN_APP",
                    offerCount = 1,
                    playableInAppCount = 1,
                    externalOfferCount = 0
                ),
                playbackSummary = "PLAYABLE_IN_APP",
                resumePositionMs = h.positionMs,
                durationMs = h.durationMs
            )
        }
        call.respond(HttpStatusCode.OK, V4Envelope(data = items, meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/history/progress") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<ProgressUpdateRequest>()
        if (req.canonicalId.isBlank() || req.providerId.isBlank() || req.mediaId.isBlank() || req.title.isBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(
                    meta = V4Meta(call.reqId()),
                    error = V4Error("BAD_REQUEST", "canonicalId, providerId, mediaId, and title are required", false)
                )
            )
        }
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = req.profileId,
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@post

        val saved = repositories.watchHistory.upsertProgress(
            profileId = profileId,
            canonicalId = req.canonicalId,
            providerId = req.providerId,
            mediaId = req.mediaId,
            episodeId = req.episodeId,
            title = req.title,
            posterUrl = sanitizeV4ArtworkInput(req.posterArtworkToken, artworkCache),
            positionMs = req.positionMs,
            durationMs = req.durationMs,
            completed = req.completed
        )

        syncProgressToJellyfinAsync(
            repositories = repositories,
            providerManager = providerManager,
            canonicalId = req.canonicalId,
            providerId = req.providerId,
            mediaId = req.mediaId,
            episodeId = req.episodeId,
            positionMs = req.positionMs,
            durationMs = req.durationMs,
            completed = req.completed
        )

        call.respond(
            HttpStatusCode.OK,
            V4Envelope(
                data = ProgressUpdateResponse(
                    saved = true,
                    itemKey = saved.itemKey
                ),
                meta = V4Meta(requestId = call.reqId())
            )
        )
    }

    post("/api/v4/history/watched") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<WatchedToggleRequest>()
        if (req.canonicalId.isBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_ID", "canonicalId is required"))
            )
        }
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = req.profileId,
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@post

        val existingHistory = repositories.watchHistory.getProgress(profileId, req.canonicalId, req.episodeId)
        val localItem = repositories.mediaItems.findByCanonicalId(req.canonicalId)
        val mapped = repositories.providerItemMap.findSiblingMappings(req.canonicalId, localItem?.tmdbId).firstOrNull()
        val parsed = CanonicalId.parse(req.canonicalId)

        val resolvedProviderId = existingHistory?.providerId ?: mapped?.providerId ?: parsed?.first ?: "tmdb"
        val resolvedMediaId = existingHistory?.mediaId ?: mapped?.providerItemId ?: parsed?.second ?: req.canonicalId
        val resolvedTitle = existingHistory?.title ?: localItem?.title ?: req.canonicalId
        val resolvedDuration = (existingHistory?.durationMs?.takeIf { it > 0L } ?: localItem?.runtimeMs ?: 0L)
        val targetPosition = if (req.completed) resolvedDuration else 0L

        repositories.watchHistory.upsertProgress(
            profileId = profileId,
            canonicalId = req.canonicalId,
            providerId = resolvedProviderId,
            mediaId = resolvedMediaId,
            episodeId = req.episodeId,
            title = resolvedTitle,
            posterUrl = existingHistory?.posterUrl,
            positionMs = targetPosition,
            durationMs = resolvedDuration,
            completed = req.completed
        )

        syncProgressToJellyfinAsync(
            repositories = repositories,
            providerManager = providerManager,
            canonicalId = req.canonicalId,
            providerId = resolvedProviderId,
            mediaId = resolvedMediaId,
            episodeId = req.episodeId,
            positionMs = targetPosition,
            durationMs = resolvedDuration,
            completed = req.completed
        )

        call.respond(
            HttpStatusCode.OK,
            V4Envelope(data = mapOf("saved" to true), meta = V4Meta(requestId = call.reqId()))
        )
    }

    put("/api/v4/profiles/{id}/preferences") {
        if (!call.requireConsumerAccess(config, repositories)) return@put
        val id = call.parameters["id"]?.takeIf { it.isNotBlank() }
            ?: return@put call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("MISSING_ID", "Profile id is required"))
            )
        call.resolveV4ProfileId(
            requestedProfileId = id,
            config = config,
            repositories = repositories,
            reqId = { call.reqId() },
            routeParamProfileId = true
        ) ?: return@put
        val existing = if (id == config.defaultProfileId) {
            repositories.profiles.ensureDefaultProfile()
        } else {
            repositories.profiles.getProfile(id)
                ?: return@put call.respond(
                    HttpStatusCode.NotFound,
                    V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PROFILE_NOT_FOUND", "Profile '$id' not found"))
                )
        }

        val req = call.receive<ProfilePreferencesRequest>()
        val mergedStyle = mergeSubtitleStyleJson(
            existingStyle = existing.subtitleStyle,
            incomingStyle = req.subtitleStyle,
            region = req.region,
            autoplayNext = req.autoplayNext
        )
        val saved = repositories.profiles.upsertProfile(
            id = existing.id,
            name = existing.name,
            avatarUrl = existing.avatarUrl,
            isKids = existing.isKids,
            preferredLang = req.preferredLang?.takeIf { it.isNotBlank() } ?: existing.preferredLang,
            subtitleLang = req.subtitleLang ?: existing.subtitleLang,
            subtitleStyle = mergedStyle
        )
        val dto = ProfileDto(
            id = saved.id,
            name = saved.name,
            avatarUrl = saved.avatarUrl,
            isKids = saved.isKids,
            preferredLang = saved.preferredLang,
            subtitleLang = saved.subtitleLang,
            subtitleStyle = saved.subtitleStyle
        )
        call.respond(HttpStatusCode.OK, V4Envelope(data = dto, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/watchlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@get
        val items = repositories.watchlist.list(profileId).map { w ->
            val (token, url) = resolveV4Artwork(w.posterUrl, artworkCache)
            WatchlistItemDto(
                profileId = w.profileId,
                canonicalId = w.canonicalId,
                title = w.title,
                mediaType = w.mediaType,
                posterArtworkToken = token,
                posterArtworkUrl = url,
                addedAt = w.addedAt
            )
        }
        call.respond(HttpStatusCode.OK, V4Envelope(data = items, meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/watchlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<WatchlistAddRequest>()
        if (req.canonicalId.isBlank() || req.title.isBlank() || req.mediaType.isBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(
                    meta = V4Meta(call.reqId()),
                    error = V4Error("BAD_REQUEST", "canonicalId, title, and mediaType are required", false)
                )
            )
        }
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = req.profileId,
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@post
        repositories.watchlist.add(
            profileId = profileId,
            canonicalId = req.canonicalId,
            title = req.title,
            mediaType = req.mediaType,
            posterUrl = sanitizeV4ArtworkInput(req.posterArtworkToken, artworkCache)
        )
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(
                data = WatchlistSavedResponse(saved = true),
                meta = V4Meta(requestId = call.reqId())
            )
        )
    }

    delete("/api/v4/watchlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@delete
        val profileId = call.resolveV4ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            reqId = { call.reqId() }
        ) ?: return@delete
        val canonicalId = call.request.queryParameters["canonicalId"]
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing canonicalId", "MISSING_ID"))
        val removed = repositories.watchlist.remove(profileId, canonicalId)
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(data = WatchlistDeleteResponse(deleted = removed), meta = V4Meta(requestId = call.reqId()))
        )
    }

    get("/api/v4/providers") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val statuses = providerBridge.listStatuses()
        call.respond(HttpStatusCode.OK, V4Envelope(data = statuses, meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/telemetry/client") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<TelemetryLogRequest>()
        repositories.telemetry.insert(
            deviceId = req.deviceId,
            level = req.level,
            component = req.component,
            message = req.message,
            contextJson = req.contextJson
        )
        call.respond(
            HttpStatusCode.OK,
            V4Envelope(data = TelemetryLogResponse(stored = true), meta = V4Meta(requestId = call.reqId()))
        )
    }

    get("/api/v4/people/search") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val query = call.request.queryParameters["q"].orEmpty().trim()
        val people = if (query.isEmpty()) emptyList() else tmdbClient.searchPeople(query)
        call.respond(HttpStatusCode.OK, V4Envelope(data = people, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/people/{personId}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val personId = call.parameters["personId"]?.toIntOrNull()
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("INVALID_PERSON_ID", "Invalid personId"))
            )
        val person = tmdbClient.getPersonDetails(personId)
            ?: return@get call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("PERSON_NOT_FOUND", "Person not found"))
            )
        call.respond(HttpStatusCode.OK, V4Envelope(data = person, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/collections/{collectionId}") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val collectionId = call.parameters["collectionId"]?.toIntOrNull()
            ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("INVALID_COLLECTION_ID", "Invalid collectionId"))
            )
        val collection = tmdbClient.getCollectionDetails(collectionId)
            ?: return@get call.respond(
                HttpStatusCode.NotFound,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("COLLECTION_NOT_FOUND", "Collection not found"))
            )
        call.respond(HttpStatusCode.OK, V4Envelope(data = collection, meta = V4Meta(requestId = call.reqId())))
    }

    get("/api/v4/live/channels") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val group = call.request.queryParameters["group"]?.takeIf { it.isNotBlank() }
        val liveProv = providerManager.getEnabledCatalogProviders()
            .filterIsInstance<com.lagradost.cloudstream.tizen.providers.LiveTvProvider>()
            .firstOrNull()
        val payload = liveProv?.getGroupedChannels(group)
            ?: com.lagradost.cloudstream.tizen.providers.V4LiveChannelsResponse()
        call.respond(HttpStatusCode.OK, V4Envelope(data = payload, meta = V4Meta(requestId = call.reqId())))
    }

    val traktService = com.lagradost.cloudstream.tizen.catalog.TraktSyncService(
        config = config,
        repositories = repositories,
        okHttpClient = okHttpClient,
        ssrfValidator = ssrfValidator
    )

    get("/api/v4/trakt/status") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        call.respond(HttpStatusCode.OK, V4Envelope(data = traktService.status(), meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/trakt/device-code") {
        if (!call.requireAdminAccess(config)) return@post
        if (!traktService.isEnabled()) {
            return@post call.respond(
                HttpStatusCode.ServiceUnavailable,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("TRAKT_DISABLED", "Trakt sync is disabled"))
            )
        }
        val code = traktService.requestDeviceCode()
            ?: return@post call.respond(
                HttpStatusCode.BadGateway,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("TRAKT_UPSTREAM_ERROR", "Unable to obtain Trakt device code"))
            )
        call.respond(HttpStatusCode.OK, V4Envelope(data = code, meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/trakt/poll") {
        if (!call.requireAdminAccess(config)) return@post
        if (!traktService.isEnabled()) {
            return@post call.respond(
                HttpStatusCode.ServiceUnavailable,
                V4Envelope<Unit>(meta = V4Meta(call.reqId()), error = V4Error("TRAKT_DISABLED", "Trakt sync is disabled"))
            )
        }
        val req = call.receive<com.lagradost.cloudstream.tizen.catalog.TraktPollRequest>()
        val linked = traktService.pollDeviceToken(req.deviceCode)
        call.respond(HttpStatusCode.OK, V4Envelope(data = mapOf("connected" to linked), meta = V4Meta(requestId = call.reqId())))
    }

    post("/api/v4/trakt/scrobble") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<com.lagradost.cloudstream.tizen.catalog.TraktScrobbleRequest>()
        val result = traktService.scrobble(req)
        call.respond(HttpStatusCode.OK, V4Envelope(data = result, meta = V4Meta(requestId = call.reqId())))
    }
}

private fun sanitizeV4ArtworkInput(raw: String?, artworkCache: ArtworkCache): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return artworkCache.registerArtwork(trimmed)
    }
    return sanitizeArtworkToken(trimmed)
}

private fun resolveV4Artwork(stored: String?, artworkCache: ArtworkCache): Pair<String?, String?> {
    if (stored.isNullOrBlank()) return null to null
    val trimmed = stored.trim()
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        val token = artworkCache.registerArtwork(trimmed)
        return token to token?.let { "/api/v2/artwork/$it?w=300" }
    }
    return resolveArtworkTokenAndUrl(trimmed)
}

private fun mergeSubtitleStyleJson(
    existingStyle: String?,
    incomingStyle: String?,
    region: String?,
    autoplayNext: Boolean?
): String? {
    val existingObj = existingStyle?.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching { v4PrefJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }
    val incomingObj = incomingStyle?.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching { v4PrefJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    if (incomingObj == null && region == null && autoplayNext == null) {
        return incomingStyle ?: existingStyle
    }

    val baseObj = incomingObj ?: existingObj ?: JsonObject(emptyMap())
    val preservedRegion = existingObj?.get("region")
    val preservedAutoplay = existingObj?.get("autoplayNext")

    return buildJsonObject {
        baseObj.forEach { (k, v) -> put(k, v) }
        if (!region.isNullOrBlank()) {
            put("region", JsonPrimitive(region.trim().uppercase()))
        } else if (!baseObj.containsKey("region") && preservedRegion != null) {
            put("region", preservedRegion)
        }
        if (autoplayNext != null) {
            put("autoplayNext", JsonPrimitive(autoplayNext))
        } else if (!baseObj.containsKey("autoplayNext") && preservedAutoplay != null) {
            put("autoplayNext", preservedAutoplay)
        }
    }.toString()
}

internal fun syncProgressToJellyfinAsync(
    repositories: Repositories,
    providerManager: ProviderManager?,
    canonicalId: String,
    providerId: String,
    mediaId: String,
    episodeId: String?,
    positionMs: Long,
    durationMs: Long,
    completed: Boolean
) {
    val jfProvider = providerManager?.getPersonalLibraryProvider(JellyfinProvider.PROVIDER_ID) ?: return

    val targetItemId = when {
        !episodeId.isNullOrBlank() && (providerId == JellyfinProvider.PROVIDER_ID || canonicalId.startsWith("jellyfin:")) -> episodeId
        providerId == JellyfinProvider.PROVIDER_ID -> mediaId
        canonicalId.startsWith("jellyfin:") -> canonicalId.removePrefix("jellyfin:")
        else -> {
            val localItem = repositories.mediaItems.findByCanonicalId(canonicalId)
            repositories.providerItemMap.findSiblingMappings(canonicalId, localItem?.tmdbId)
                .firstOrNull { it.providerId == JellyfinProvider.PROVIDER_ID }
                ?.providerItemId
        }
    } ?: return

    v4SyncScope.launch {
        runCatching {
            jfProvider.reportPlaybackProgress(
                providerItemId = targetItemId,
                positionMs = positionMs,
                durationMs = durationMs,
                completed = completed
            )
        }
    }
}
