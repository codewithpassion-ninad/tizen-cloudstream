package com.lagradost.cloudstream.tizen.api

import com.lagradost.cloudstream.tizen.db.Repositories
import kotlinx.serialization.Serializable

@Serializable
data class ProviderRuntimeStatus(
    val id: String,
    val name: String,
    val kind: String,
    val enabled: Boolean,
    val healthStatus: String,
    val failureCount: Int,
    val lastError: String? = null,
    val capabilities: List<String> = emptyList()
)

@Serializable
data class ProviderTestResult(
    val id: String,
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

object ProviderKindMapping {
    fun fromAdapterType(adapterType: String): String {
        return when (adapterType.trim().lowercase()) {
            "open", "opensources" -> "OPEN_SOURCE"
            "jellyfin" -> "PERSONAL_LIBRARY"
            "stremio" -> "STREMIO_ADDON"
            "cloudstream" -> "CLOUDSTREAM_COMPAT"
            "official", "livetv", "livetv-m3u" -> "OFFICIAL_API"
            else -> adapterType.trim().uppercase()
        }
    }
}

interface ProviderRuntimeBridge {
    fun listStatuses(): List<ProviderRuntimeStatus>
    suspend fun reloadProvider(id: String): ProviderRuntimeStatus?
    suspend fun resetCircuitBreaker(id: String): ProviderRuntimeStatus?
    suspend fun testProvider(id: String): ProviderTestResult
}

class DatabaseBackedProviderRuntimeBridge(
    private val repositories: Repositories
) : ProviderRuntimeBridge {

    override fun listStatuses(): List<ProviderRuntimeStatus> {
        return repositories.providers.listProviders().map { rec ->
            ProviderRuntimeStatus(
                id = rec.id,
                name = rec.name,
                kind = ProviderKindMapping.fromAdapterType(rec.adapterType),
                enabled = rec.enabled,
                healthStatus = rec.healthStatus,
                failureCount = rec.failureCount,
                lastError = rec.lastError
            )
        }
    }

    override suspend fun reloadProvider(id: String): ProviderRuntimeStatus? {
        return listStatuses().firstOrNull { it.id == id }
    }

    override suspend fun resetCircuitBreaker(id: String): ProviderRuntimeStatus? {
        repositories.providers.resetHealth(id)
        return listStatuses().firstOrNull { it.id == id }
    }

    override suspend fun testProvider(id: String): ProviderTestResult {
        val rec = repositories.providers.getProvider(id)
            ?: return ProviderTestResult(id = id, ok = false, message = "Provider '$id' not found")
        return ProviderTestResult(
            id = id,
            ok = rec.enabled && rec.healthStatus != "CIRCUIT_OPEN",
            message = "Registry status: ${rec.healthStatus} (enabled=${rec.enabled})"
        )
    }
}
