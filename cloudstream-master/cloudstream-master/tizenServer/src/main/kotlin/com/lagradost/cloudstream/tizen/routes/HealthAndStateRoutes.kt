package com.lagradost.cloudstream.tizen.routes

import com.lagradost.cloudstream.tizen.api.CreateProfileRequest
import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.api.HealthResponseDto
import com.lagradost.cloudstream.tizen.api.ProfileDto
import com.lagradost.cloudstream.tizen.api.ProfilesResponseDto
import com.lagradost.cloudstream.tizen.api.ProgressUpdateRequest
import com.lagradost.cloudstream.tizen.api.ProgressUpdateResponse
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeBridge
import com.lagradost.cloudstream.tizen.api.TelemetryLogRequest
import com.lagradost.cloudstream.tizen.api.TelemetryLogResponse
import com.lagradost.cloudstream.tizen.api.WatchlistAddRequest
import com.lagradost.cloudstream.tizen.api.WatchlistDeleteResponse
import com.lagradost.cloudstream.tizen.api.WatchlistItemDto
import com.lagradost.cloudstream.tizen.api.WatchlistSavedResponse
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.ProfileRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.db.WatchlistRecord
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.healthAndStateRoutes(
    config: ServerConfig,
    repositories: Repositories,
    providerBridge: ProviderRuntimeBridge,
    providerManager: ProviderManager? = providerBridge as? ProviderManager
) {
    get("/api/v2/health") {
        val dbVersion = repositories.db.currentMigrationVersion()
        call.respond(
            HttpStatusCode.OK,
            HealthResponseDto(
                status = "ok",
                version = config.serverVersion,
                dbMigrationVersion = dbVersion,
                defaultProfileId = config.defaultProfileId,
                providers = providerBridge.listStatuses()
            )
        )
    }

    get("/api/v2/profiles") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        repositories.profiles.ensureDefaultProfile()
        val access = call.resolveConsumerAccessContext(config, repositories)
        val profiles = repositories.profiles.listProfiles()
            .asSequence()
            .filter { profile ->
                when {
                    !config.featureFlags.enableConsumerAuth -> true
                    access.admin -> true
                    access.deviceToken?.profileId.isNullOrBlank() -> profile.id == config.defaultProfileId
                    else -> profile.id == access.deviceToken!!.profileId
                }
            }
            .map { it.toDto() }
            .toList()
        val activeProfileId = when {
            access.admin -> config.defaultProfileId
            !config.featureFlags.enableConsumerAuth -> config.defaultProfileId
            !access.deviceToken?.profileId.isNullOrBlank() -> access.deviceToken!!.profileId!!
            else -> config.defaultProfileId
        }
        call.respond(
            HttpStatusCode.OK,
            ProfilesResponseDto(
                activeProfileId = activeProfileId,
                profiles = profiles
            )
        )
    }

    post("/api/v2/profiles") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        if (config.featureFlags.enableConsumerAuth && !call.hasAdminAccess(config)) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(
                    "Admin access is required to create or update profiles when consumer auth is enabled",
                    "PROFILE_ADMIN_REQUIRED"
                )
            )
        }
        val req = call.receive<CreateProfileRequest>()
        val trimmedName = req.name.trim()
        if (trimmedName.isEmpty()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Profile name must not be blank", "INVALID_PROFILE")
            )
        }
        val existed = req.id?.takeIf { it.isNotBlank() }?.let { repositories.profiles.getProfile(it) != null } ?: false
        val saved = repositories.profiles.upsertProfile(
            id = req.id,
            name = trimmedName,
            avatarUrl = req.avatarUrl,
            isKids = req.isKids,
            preferredLang = req.preferredLang,
            subtitleLang = req.subtitleLang,
            subtitleStyle = req.subtitleStyle
        )
        call.respond(
            if (existed) HttpStatusCode.OK else HttpStatusCode.Created,
            saved.toDto()
        )
    }

    post("/api/v2/history/progress") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<ProgressUpdateRequest>()
        if (req.canonicalId.isBlank() || req.providerId.isBlank() || req.mediaId.isBlank() || req.title.isBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("canonicalId, providerId, mediaId, and title are required", "INVALID_PROGRESS")
            )
        }
        val profileId = call.resolveV2ProfileId(
            requestedProfileId = req.profileId,
            config = config,
            repositories = repositories,
            routeParamProfileId = false
        ) ?: return@post

        val saved = repositories.watchHistory.upsertProgress(
            profileId = profileId,
            canonicalId = req.canonicalId,
            providerId = req.providerId,
            mediaId = req.mediaId,
            episodeId = req.episodeId,
            title = req.title,
            posterUrl = sanitizeArtworkToken(req.posterArtworkToken),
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
            ProgressUpdateResponse(saved = true, itemKey = saved.itemKey)
        )
    }

    get("/api/v2/watchlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@get
        val profileId = call.resolveV2ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            routeParamProfileId = true
        ) ?: return@get
        val items = repositories.watchlist.list(profileId).map { it.toDto() }
        call.respond(HttpStatusCode.OK, items)
    }

    post("/api/v2/watchlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<WatchlistAddRequest>()
        if (req.canonicalId.isBlank() || req.title.isBlank() || req.mediaType.isBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("canonicalId, title, and mediaType are required", "INVALID_WATCHLIST_ITEM")
            )
        }
        val profileId = call.resolveV2ProfileId(
            requestedProfileId = req.profileId,
            config = config,
            repositories = repositories,
            routeParamProfileId = false
        ) ?: return@post

        repositories.watchlist.add(
            profileId = profileId,
            canonicalId = req.canonicalId,
            title = req.title,
            mediaType = req.mediaType,
            posterUrl = sanitizeArtworkToken(req.posterArtworkToken)
        )
        call.respond(HttpStatusCode.OK, WatchlistSavedResponse(saved = true))
    }

    delete("/api/v2/watchlist") {
        if (!call.requireConsumerAccess(config, repositories)) return@delete
        val canonicalId = call.request.queryParameters["canonicalId"]?.takeIf { it.isNotBlank() }
            ?: return@delete call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Query parameter 'canonicalId' is required", "MISSING_CANONICAL_ID")
            )
        val profileId = call.resolveV2ProfileId(
            requestedProfileId = call.request.queryParameters["profileId"],
            config = config,
            repositories = repositories,
            routeParamProfileId = true
        ) ?: return@delete
        val deleted = repositories.watchlist.remove(profileId, canonicalId)
        call.respond(HttpStatusCode.OK, WatchlistDeleteResponse(deleted = deleted))
    }

    post("/api/v2/telemetry/log") {
        if (!call.requireConsumerAccess(config, repositories)) return@post
        val req = call.receive<TelemetryLogRequest>()
        if (req.component.isBlank() || req.message.isBlank()) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("component and message are required", "INVALID_TELEMETRY")
            )
        }
        repositories.telemetry.insert(
            level = req.level.ifBlank { "INFO" },
            component = req.component,
            message = formatTelemetryMessage(req.message, req.playbackSessionId),
            deviceId = req.deviceId,
            contextJson = req.contextJson
        )
        call.respond(
            HttpStatusCode.Accepted,
            TelemetryLogResponse(stored = true, playbackSessionId = req.playbackSessionId?.trim()?.takeIf { it.isNotEmpty() })
        )
    }
}

private fun formatTelemetryMessage(message: String, playbackSessionId: String?): String {
    val normalizedSessionId = playbackSessionId?.trim()?.takeIf { it.isNotEmpty() } ?: return message
    return "[playbackSessionId=$normalizedSessionId] $message"
}

private suspend fun ApplicationCall.resolveV2ProfileId(
    requestedProfileId: String?,
    config: ServerConfig,
    repositories: Repositories,
    routeParamProfileId: Boolean
): String? {
    val profileId = requestedProfileId?.takeIf { it.isNotBlank() } ?: config.defaultProfileId
    val access = resolveConsumerAccessContext(config, repositories)
    if (config.featureFlags.enableConsumerAuth && !access.admin) {
        val boundProfileId = access.deviceToken?.profileId
        if (!boundProfileId.isNullOrBlank() && profileId != boundProfileId) {
            respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(
                    "This device token is bound to profile '$boundProfileId' and cannot access profile '$profileId'",
                    "DEVICE_PROFILE_MISMATCH"
                )
            )
            return null
        }
        if (boundProfileId.isNullOrBlank() && profileId != config.defaultProfileId) {
            respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(
                    if (routeParamProfileId) {
                        "Admin access is required to access non-default profiles until this device is bound to one"
                    } else {
                        "Unbound consumer device tokens may only access the default profile"
                    },
                    if (routeParamProfileId) "PROFILE_ADMIN_REQUIRED" else "DEVICE_PROFILE_MISMATCH"
                )
            )
            return null
        }
    }
    if (profileId == config.defaultProfileId) {
        repositories.profiles.ensureDefaultProfile()
        return profileId
    }
    if (repositories.profiles.getProfile(profileId) == null) {
        respond(
            HttpStatusCode.NotFound,
            ErrorResponse("Profile '$profileId' not found", "PROFILE_NOT_FOUND")
        )
        return null
    }
    return profileId
}

private fun ProfileRecord.toDto() = ProfileDto(
    id = id,
    name = name,
    avatarUrl = avatarUrl,
    isKids = isKids,
    preferredLang = preferredLang,
    subtitleLang = subtitleLang,
    subtitleStyle = subtitleStyle
)

internal fun WatchlistRecord.toDto(): WatchlistItemDto {
    val (token, url) = resolveArtworkTokenAndUrl(posterUrl)
    return WatchlistItemDto(
        profileId = profileId,
        canonicalId = canonicalId,
        title = title,
        mediaType = mediaType,
        posterArtworkToken = token,
        posterArtworkUrl = url,
        addedAt = addedAt
    )
}

private val safeArtworkTokenRegex = Regex("^[A-Za-z0-9_-]{6,128}$")

internal fun sanitizeArtworkToken(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    val extracted = if (trimmed.startsWith("/api/v2/artwork/")) {
        trimmed.removePrefix("/api/v2/artwork/").substringBefore('?')
    } else {
        trimmed
    }
    return extracted.takeIf { safeArtworkTokenRegex.matches(it) }
}

internal fun resolveArtworkTokenAndUrl(stored: String?): Pair<String?, String?> {
    val token = sanitizeArtworkToken(stored) ?: return null to null
    return token to "/api/v2/artwork/$token?w=300"
}
