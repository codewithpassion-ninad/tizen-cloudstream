package com.lagradost.cloudstream.tizen.routes

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.security.DeviceTokenRecord
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond

internal data class ConsumerAccessContext(
    val admin: Boolean,
    val deviceToken: DeviceTokenRecord?
)

internal fun ApplicationCall.resolveConsumerAccessContext(
    config: ServerConfig,
    repositories: Repositories
): ConsumerAccessContext {
    if (hasAdminAccess(config)) {
        return ConsumerAccessContext(admin = true, deviceToken = null)
    }
    if (!config.featureFlags.enableConsumerAuth) {
        return ConsumerAccessContext(admin = false, deviceToken = null)
    }
    val bearerToken = request.headers[HttpHeaders.Authorization]
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substringAfter(' ')
        ?.trim()
    val headerToken = request.headers["X-Device-Token"]?.trim()
    val providedToken = bearerToken ?: headerToken
    val deviceToken = providedToken?.takeIf { it.isNotBlank() }?.let { repositories.deviceTokens.authenticate(it) }
    return ConsumerAccessContext(admin = false, deviceToken = deviceToken)
}

suspend fun ApplicationCall.requireConsumerAccess(config: ServerConfig, repositories: Repositories): Boolean {
    if (hasAdminAccess(config)) {
        return true
    }

    if (!config.featureFlags.enableConsumerAuth) {
        return true
    }

    val bearerToken = request.headers[HttpHeaders.Authorization]
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substringAfter(' ')
        ?.trim()
    val headerToken = request.headers["X-Device-Token"]?.trim()
    val providedToken = bearerToken ?: headerToken
    if (!providedToken.isNullOrBlank()) {
        if (repositories.deviceTokens.authenticate(providedToken) != null) {
            return true
        }

        val expectedToken = config.consumerSharedToken?.trim()
        if (!expectedToken.isNullOrEmpty() && providedToken == expectedToken) {
            return true
        }

        respond(
            HttpStatusCode.Unauthorized,
            ErrorResponse("Consumer device authentication required", "CONSUMER_AUTH_REQUIRED")
        )
        return false
    }

    val expectedToken = config.consumerSharedToken?.trim()
    if (expectedToken.isNullOrEmpty()) {
        respond(
            HttpStatusCode.ServiceUnavailable,
            ErrorResponse(
                "Consumer authentication is enabled but no registered device token or TIZEN_CONSUMER_SHARED_TOKEN is configured",
                "CONSUMER_AUTH_NOT_CONFIGURED"
            )
        )
        return false
    }

    respond(
        HttpStatusCode.Unauthorized,
        ErrorResponse("Consumer device authentication required", "CONSUMER_AUTH_REQUIRED")
    )
    return false
}
