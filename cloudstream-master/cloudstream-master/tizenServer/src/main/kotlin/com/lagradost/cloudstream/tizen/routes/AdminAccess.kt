package com.lagradost.cloudstream.tizen.routes

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.config.ServerConfig
import io.ktor.http.Cookie
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

private const val ADMIN_SESSION_COOKIE = "tizen_admin_session"
private const val ADMIN_SESSION_MAX_AGE_SECONDS = 60 * 60 * 12

@Serializable
private data class AdminSessionPayload(
    val subject: String,
    val csrfToken: String,
    val issuedAt: Long,
    val expiresAt: Long
)

private val adminSessionJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

suspend fun ApplicationCall.requireAdminAccess(config: ServerConfig): Boolean {
    if (hasAdminAccess(config)) {
        return true
    }

    val expectedSecret = config.adminSecret
    if (expectedSecret.isNullOrBlank()) {
        respondAdminAuthFailure(
            status = HttpStatusCode.ServiceUnavailable,
            error = ErrorResponse(
                "Admin access requires TIZEN_ADMIN_SECRET, or explicit local-only TIZEN_UNSAFE_ADMIN_NO_AUTH=true during development",
                "ADMIN_AUTH_NOT_CONFIGURED"
            )
        )
        return false
    }

    respondAdminAuthFailure(
        status = HttpStatusCode.Unauthorized,
        error = ErrorResponse("Administrator authentication required", "ADMIN_AUTH_REQUIRED")
    )
    return false
}

internal fun ApplicationCall.hasAdminAccess(config: ServerConfig): Boolean {
    if (config.allowUnsafeAdminNoAuth && isLocalAdminRequest()) {
        return true
    }

    if (hasValidAdminSession(config)) {
        return true
    }

    val expectedSecret = config.adminSecret?.trim()
    if (expectedSecret.isNullOrEmpty()) {
        return false
    }

    val bearerSecret = request.headers[HttpHeaders.Authorization]
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substringAfter(' ')
        ?.trim()
    val headerSecret = request.headers["X-Admin-Secret"]?.trim()
    val providedSecret = bearerSecret ?: headerSecret
    return providedSecret == expectedSecret
}

fun ApplicationCall.createAdminSession(config: ServerConfig, nowMs: Long = System.currentTimeMillis()) {
    val expiresAt = nowMs + ADMIN_SESSION_MAX_AGE_SECONDS * 1000L
    val token = encryptAdminSession(
        config = config,
        payload = AdminSessionPayload(
            subject = "admin",
            csrfToken = UUID.randomUUID().toString(),
            issuedAt = nowMs,
            expiresAt = expiresAt
        )
    )
    response.cookies.append(
        Cookie(
            name = ADMIN_SESSION_COOKIE,
            value = token,
            httpOnly = true,
            maxAge = ADMIN_SESSION_MAX_AGE_SECONDS,
            path = "/",
            extensions = mapOf("SameSite" to "Lax")
        )
    )
}

fun ApplicationCall.clearAdminSession() {
    response.cookies.append(
        Cookie(
            name = ADMIN_SESSION_COOKIE,
            value = "",
            path = "/",
            maxAge = 0,
            httpOnly = true,
            extensions = mapOf("SameSite" to "Lax")
        )
    )
}

internal fun ApplicationCall.adminSessionCsrfToken(config: ServerConfig): String? {
    val encrypted = request.cookies[ADMIN_SESSION_COOKIE]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val payload = decryptAdminSession(config, encrypted) ?: return null
    if (payload.subject != "admin" || payload.expiresAt <= System.currentTimeMillis()) {
        return null
    }
    return payload.csrfToken
}

internal suspend fun ApplicationCall.requireAdminCsrf(config: ServerConfig): Boolean {
    val sessionToken = adminSessionCsrfToken(config) ?: return true
    val provided = request.headers["X-CSRF-Token"]?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: request.queryParameters["csrfToken"]?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (request.contentType().match(ContentType.Application.FormUrlEncoded)) {
            runCatching { receiveParameters()["csrfToken"]?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
        } else {
            null
        }
    if (provided == sessionToken) {
        return true
    }
    respondAdminAuthFailure(
        status = HttpStatusCode.Forbidden,
        error = ErrorResponse("CSRF validation failed for this administrator action", "ADMIN_CSRF_REQUIRED")
    )
    return false
}

private fun ApplicationCall.hasValidAdminSession(config: ServerConfig): Boolean {
    val encrypted = request.cookies[ADMIN_SESSION_COOKIE]?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val payload = decryptAdminSession(config, encrypted) ?: return false
    return payload.subject == "admin" && payload.expiresAt > System.currentTimeMillis()
}

private fun encryptAdminSession(config: ServerConfig, payload: AdminSessionPayload): String {
    val crypto = buildAdminSessionCrypto(config)
    return crypto.encryptUrlSafeToken(adminSessionJson.encodeToString(payload))
}

private fun decryptAdminSession(config: ServerConfig, token: String): AdminSessionPayload? {
    val crypto = runCatching { buildAdminSessionCrypto(config) }.getOrNull() ?: return null
    val json = runCatching { crypto.decryptUrlSafeToken(token) }.getOrNull() ?: return null
    return runCatching { adminSessionJson.decodeFromString<AdminSessionPayload>(json) }.getOrNull()
}

private fun buildAdminSessionCrypto(config: ServerConfig): com.lagradost.cloudstream.tizen.security.CryptoService {
    val secret = config.adminSecret?.trim().takeUnless { it.isNullOrEmpty() }
        ?: config.masterKey?.trim().takeUnless { it.isNullOrEmpty() }
        ?: config.masterKeyFile.readText().trim()

    val keyBytes = if (config.adminSecret.isNullOrBlank()) {
        com.lagradost.cloudstream.tizen.security.CryptoService.parseKeyMaterial(secret)
    } else {
        MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(StandardCharsets.UTF_8))
    }
    return com.lagradost.cloudstream.tizen.security.CryptoService(keyBytes)
}

private suspend fun ApplicationCall.respondAdminAuthFailure(
    status: HttpStatusCode,
    error: ErrorResponse
) {
    if (wantsHtml()) {
        if (status == HttpStatusCode.Unauthorized) {
            respondRedirect("/admin/login", permanent = false)
        } else {
            respondText(error.error, ContentType.Text.Plain, status)
        }
        return
    }
    respond(status, error)
}

fun ApplicationCall.wantsHtml(): Boolean {
    val accept = request.headers[HttpHeaders.Accept].orEmpty()
    return accept.contains("text/html", ignoreCase = true) ||
        (!accept.contains("application/json", ignoreCase = true) &&
            request.contentType().match(ContentType.Application.FormUrlEncoded))
}

private fun ApplicationCall.isLocalAdminRequest(): Boolean {
    return isTrustedLoopbackRemote(request.local.remoteAddress)
}

internal fun isTrustedLoopbackRemote(remoteAddress: String?): Boolean {
    val candidate = remoteAddress?.trim().orEmpty()
    if (candidate.isEmpty()) {
        return false
    }
    val isIpv4Literal = IPV4_LITERAL_REGEX.matches(candidate)
    val isIpv6Literal = IPV6_LITERAL_REGEX.matches(candidate)
    if (!isIpv4Literal && !isIpv6Literal) {
        return false
    }
    return runCatching {
        InetAddress.getByName(candidate).isLoopbackAddress
    }.getOrDefault(false)
}

private val IPV4_LITERAL_REGEX = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")
private val IPV6_LITERAL_REGEX = Regex("""[0-9A-Fa-f:]+""")
