package com.lagradost.cloudstream.tizen.catalog

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.providers.SsrfAwareOkHttpFetcher
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentLinkedQueue

@Serializable
data class TraktStatusDto(
    val enabled: Boolean,
    val connected: Boolean,
    val queuedScrobbles: Int
)

@Serializable
data class TraktDeviceCodeDto(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresIn: Int,
    val interval: Int
)

@Serializable
data class TraktPollRequest(
    val deviceCode: String
)

@Serializable
data class TraktScrobbleRequest(
    val canonicalId: String,
    val action: String = "stop", // start, pause, stop
    val progress: Double = 0.0
)

@Serializable
data class TraktScrobbleResultDto(
    val scrobbled: Boolean,
    val queued: Boolean,
    val message: String
)

class TraktSyncService(
    private val config: ServerConfig,
    private val repositories: Repositories,
    private val okHttpClient: OkHttpClient = SsrfAwareOkHttpFetcher.defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val offlineQueue = ConcurrentLinkedQueue<TraktScrobbleRequest>()

    fun isEnabled(): Boolean = config.featureFlags.enableTraktSync

    fun status(): TraktStatusDto {
        val reg = repositories.providers.getProvider(PROVIDER_ID)
        val connected = reg?.enabled == true && !reg.configJson.isNullOrBlank()
        return TraktStatusDto(
            enabled = isEnabled(),
            connected = connected,
            queuedScrobbles = offlineQueue.size
        )
    }

    suspend fun requestDeviceCode(clientId: String = DEFAULT_TRAKT_CLIENT_ID): TraktDeviceCodeDto? {
        if (!isEnabled()) return null
        val payload = buildJsonObject { put("client_id", clientId) }.toString()
        val req = Request.Builder()
            .url("$TRAKT_API_BASE/oauth/device/code")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                if (!resp.isSuccessful) return null
                val obj = json.parseToJsonElement(resp.readTextCancellable()).jsonObject
                TraktDeviceCodeDto(
                    deviceCode = obj["device_code"]?.jsonPrimitive?.contentOrNull ?: return null,
                    userCode = obj["user_code"]?.jsonPrimitive?.contentOrNull ?: return null,
                    verificationUrl = obj["verification_url"]?.jsonPrimitive?.contentOrNull ?: "https://trakt.tv/activate",
                    expiresIn = obj["expires_in"]?.jsonPrimitive?.intOrNull ?: 600,
                    interval = obj["interval"]?.jsonPrimitive?.intOrNull ?: 5
                )
            }
        }.getOrNull()
    }

    suspend fun pollDeviceToken(
        deviceCode: String,
        clientId: String = DEFAULT_TRAKT_CLIENT_ID,
        clientSecret: String = ""
    ): Boolean {
        if (!isEnabled() || deviceCode.isBlank()) return false
        val payload = buildJsonObject {
            put("code", deviceCode)
            put("client_id", clientId)
            put("client_secret", clientSecret)
        }.toString()
        val req = Request.Builder()
            .url("$TRAKT_API_BASE/oauth/device/token")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                if (!resp.isSuccessful) return false
                val obj = json.parseToJsonElement(resp.readTextCancellable()).jsonObject
                val accessToken = obj["access_token"]?.jsonPrimitive?.contentOrNull ?: return false
                repositories.providers.upsertProviderConfig(
                    id = PROVIDER_ID,
                    adapterType = "TRAKT",
                    name = "Trakt",
                    configJson = json.encodeToString(mapOf("accessToken" to accessToken)),
                    enabled = true
                )
                true
            }
        }.getOrDefault(false)
    }

    suspend fun scrobble(reqBody: TraktScrobbleRequest): TraktScrobbleResultDto {
        if (!isEnabled()) {
            return TraktScrobbleResultDto(scrobbled = false, queued = false, message = "Trakt sync disabled")
        }
        val reg = repositories.providers.getProvider(PROVIDER_ID)
        val tokenObj = runCatching {
            reg?.configJson?.let { json.parseToJsonElement(it) as? JsonObject }
        }.getOrNull()
        val accessToken = tokenObj?.get("accessToken")?.jsonPrimitive?.contentOrNull
        if (accessToken.isNullOrBlank()) {
            return TraktScrobbleResultDto(scrobbled = false, queued = false, message = "Trakt not connected")
        }

        val item = repositories.mediaItems.findByCanonicalId(reqBody.canonicalId)
        val tmdbId = item?.tmdbId
        val payload = buildJsonObject {
            put("progress", reqBody.progress.coerceIn(0.0, 100.0))
            if (tmdbId != null) {
                val key = if (item.mediaType.equals("MOVIE", ignoreCase = true)) "movie" else "show"
                put(key, buildJsonObject {
                    put("ids", buildJsonObject { put("tmdb", tmdbId) })
                })
            }
        }.toString()

        val action = when (reqBody.action.lowercase()) {
            "start", "pause", "stop" -> reqBody.action.lowercase()
            else -> "stop"
        }
        val req = Request.Builder()
            .url("$TRAKT_API_BASE/scrobble/$action")
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $accessToken")
            .header("trakt-api-version", "2")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        return runCatching {
            ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
                if (resp.isSuccessful) {
                    TraktScrobbleResultDto(scrobbled = true, queued = false, message = "Scrobbled")
                } else {
                    if (offlineQueue.size < 100) offlineQueue.add(reqBody)
                    TraktScrobbleResultDto(scrobbled = false, queued = true, message = "Queued after HTTP ${resp.code}")
                }
            }
        }.getOrElse {
            if (offlineQueue.size < 100) offlineQueue.add(reqBody)
            TraktScrobbleResultDto(scrobbled = false, queued = true, message = "Queued offline")
        }
    }

    companion object {
        const val PROVIDER_ID = "trakt"
        private const val TRAKT_API_BASE = "https://api.trakt.tv"
        private const val DEFAULT_TRAKT_CLIENT_ID = "cloudstream-tizen-hub"
    }
}
