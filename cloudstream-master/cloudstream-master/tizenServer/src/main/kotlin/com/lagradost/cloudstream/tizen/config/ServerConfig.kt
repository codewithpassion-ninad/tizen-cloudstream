package com.lagradost.cloudstream.tizen.config

import java.io.File

data class ServerConfig(
    val port: Int = DEFAULT_PORT,
    val dataDir: File = File("tizen-server-data"),
    val dbPath: File = File(dataDir, "tizen-hub.db"),
    val artworkCacheDir: File = File(dataDir, "artwork-cache"),
    val masterKey: String? = null,
    val adminSecret: String? = null,
    val consumerSharedToken: String? = null,
    val allowUnsafeAdminNoAuth: Boolean = false,
    val sessionTtlMs: Long = DEFAULT_SESSION_TTL_MS,
    val telemetryRetentionMs: Long = DEFAULT_TELEMETRY_RETENTION_MS,
    val artworkCacheMaxBytes: Long = DEFAULT_ARTWORK_CACHE_MAX_BYTES,
    val defaultProfileId: String = "default",
    val defaultRegion: String = "IN",
    val serverVersion: String = "4.0",
    val allowlistedLocalHosts: Set<String> = emptySet(),
    val trustedCorsOrigins: Set<String> = emptySet(),
    val tmdbReadToken: String? = null,
    val tmdbApiKey: String? = null,
    val featureFlags: FeatureFlags = FeatureFlags(),
    val liveTvPlaylistUrl: String? = null,
    val liveTvPlaylistName: String = "Live TV"
) {
    val masterKeyFile: File get() = File(dataDir, "master.key")

    fun ensureDirectories(): ServerConfig {
        dataDir.mkdirs()
        dbPath.parentFile?.mkdirs()
        artworkCacheDir.mkdirs()
        return this
    }

    companion object {
        const val DEFAULT_PORT = 8095
        const val DEFAULT_SESSION_TTL_MS = 4L * 60L * 60L * 1000L // 4 hours
        const val DEFAULT_TELEMETRY_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
        const val DEFAULT_ARTWORK_CACHE_MAX_BYTES = 128L * 1024L * 1024L // 128 MB

        fun fromEnv(
            args: Array<String> = emptyArray(),
            env: (String) -> String? = System::getenv
        ): ServerConfig {
            val port = env("PORT")?.toIntOrNull()
                ?: args.firstOrNull()?.toIntOrNull()
                ?: DEFAULT_PORT
            val dataDir = File(env("TIZEN_DATA_DIR")?.takeIf { it.isNotBlank() } ?: "tizen-server-data")
            val dbPath = env("TIZEN_DB_PATH")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(dataDir, "tizen-hub.db")
            val artworkCacheDir = env("TIZEN_ARTWORK_CACHE_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(dataDir, "artwork-cache")
            val masterKey = env("TIZEN_MASTER_KEY")?.takeIf { it.isNotBlank() }
            val adminSecret = env("TIZEN_ADMIN_SECRET")?.takeIf { it.isNotBlank() }
            val consumerSharedToken = env("TIZEN_CONSUMER_SHARED_TOKEN")?.takeIf { it.isNotBlank() }
            val allowUnsafeAdminNoAuth = parseBool(env("TIZEN_UNSAFE_ADMIN_NO_AUTH"), false)
            val sessionTtlMs = env("TIZEN_SESSION_TTL_MS")?.toLongOrNull() ?: DEFAULT_SESSION_TTL_MS
            val telemetryRetentionMs = env("TIZEN_TELEMETRY_RETENTION_MS")?.toLongOrNull() ?: DEFAULT_TELEMETRY_RETENTION_MS
            val artworkCacheMaxBytes = env("TIZEN_ARTWORK_CACHE_MAX_BYTES")?.toLongOrNull() ?: DEFAULT_ARTWORK_CACHE_MAX_BYTES
            val allowlisted = env("TIZEN_ALLOWLISTED_HOSTS")
                ?.split(',')
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotBlank() }
                ?.toSet()
                ?: emptySet()
            val trustedCorsOrigins = env("TIZEN_TRUSTED_ORIGINS")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.toSet()
                ?: emptySet()
            val defaultRegion = env("TIZEN_DEFAULT_REGION")?.takeIf { it.isNotBlank() }?.uppercase() ?: "IN"
            val tmdbReadToken = env("TMDB_READ_TOKEN")?.takeIf { it.isNotBlank() }
            val tmdbApiKey = env("TMDB_API_KEY")?.takeIf { it.isNotBlank() }
            val featureFlags = FeatureFlags.fromEnv(env)
            val liveTvPlaylistUrl = env("TIZEN_LIVE_TV_PLAYLIST_URL")?.trim()?.takeIf { it.isNotBlank() }
            val liveTvPlaylistName = env("TIZEN_LIVE_TV_NAME")?.trim()?.takeIf { it.isNotBlank() } ?: "Live TV"

            return ServerConfig(
                port = port,
                dataDir = dataDir,
                dbPath = dbPath,
                artworkCacheDir = artworkCacheDir,
                masterKey = masterKey,
                adminSecret = adminSecret,
                consumerSharedToken = consumerSharedToken,
                allowUnsafeAdminNoAuth = allowUnsafeAdminNoAuth,
                sessionTtlMs = sessionTtlMs,
                telemetryRetentionMs = telemetryRetentionMs,
                artworkCacheMaxBytes = artworkCacheMaxBytes,
                defaultRegion = defaultRegion,
                allowlistedLocalHosts = allowlisted,
                trustedCorsOrigins = trustedCorsOrigins,
                tmdbReadToken = tmdbReadToken,
                tmdbApiKey = tmdbApiKey,
                featureFlags = featureFlags,
                liveTvPlaylistUrl = liveTvPlaylistUrl,
                liveTvPlaylistName = liveTvPlaylistName
            ).ensureDirectories()
        }

        private fun parseBool(raw: String?, default: Boolean): Boolean {
            val normalized = raw?.trim()?.lowercase() ?: return default
            if (normalized.isEmpty()) return default
            return when (normalized) {
                "1", "true", "yes", "on" -> true
                "0", "false", "no", "off" -> false
                else -> default
            }
        }
    }
}
