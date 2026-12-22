package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.db.ProviderRegistryRepository
import com.lagradost.cloudstream.tizen.security.Redactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

enum class CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}

class CircuitOpenException(
    val providerId: String,
    message: String = "Circuit breaker is OPEN for provider '$providerId'"
) : RuntimeException(message)

data class CircuitSnapshot(
    val providerId: String,
    val state: CircuitState,
    val healthStatus: String,
    val failureCount: Int,
    val lastError: String?,
    val openedAtMs: Long?
)

class CircuitBreaker(
    val providerId: String,
    private val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    private val openDurationMs: Long = DEFAULT_OPEN_DURATION_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val repository: ProviderRegistryRepository? = null
) {
    init {
        require(failureThreshold >= 1) { "failureThreshold must be >= 1" }
        require(openDurationMs >= 0L) { "openDurationMs must be >= 0" }
    }

    private val lock = Any()
    private var state: CircuitState = CircuitState.CLOSED
    private var failureCount: Int = 0
    private var lastError: String? = null
    private var openedAtMs: Long? = null
    private var probeInFlight: Boolean = false
    private var healthStatusOverride: String? = null

    fun snapshot(): CircuitSnapshot = synchronized(lock) {
        evaluateOpenTimeoutLocked()
        toSnapshotLocked()
    }

    fun allowRequest(): Boolean {
        var transitionToPersist: CircuitSnapshot? = null
        val allowed = synchronized(lock) {
            val transitioned = evaluateOpenTimeoutLocked()
            if (transitioned) {
                transitionToPersist = toSnapshotLocked()
            }
            when (state) {
                CircuitState.CLOSED -> true
                CircuitState.OPEN -> false
                CircuitState.HALF_OPEN -> {
                    if (probeInFlight) {
                        false
                    } else {
                        probeInFlight = true
                        true
                    }
                }
            }
        }
        transitionToPersist?.let(::persistSnapshot)
        return allowed
    }

    fun recordSuccess() {
        val snap = synchronized(lock) {
            val changed = state != CircuitState.CLOSED || failureCount != 0 || lastError != null || healthStatusOverride != null
            state = CircuitState.CLOSED
            failureCount = 0
            lastError = null
            openedAtMs = null
            probeInFlight = false
            healthStatusOverride = null
            if (changed) toSnapshotLocked() else null
        }
        snap?.let(::persistSnapshot)
    }

    fun recordFailure(error: Throwable) {
        val raw = error.message?.takeIf { it.isNotBlank() } ?: error::class.simpleName ?: "Provider failure"
        recordFailure(raw)
    }

    fun recordFailure(errorMessage: String?) {
        val redacted = Redactor.redactNullable(errorMessage?.takeIf { it.isNotBlank() }) ?: "Provider failure"
        val now = clock()
        val snap = synchronized(lock) {
            probeInFlight = false
            healthStatusOverride = null
            failureCount += 1
            lastError = redacted
            when (state) {
                CircuitState.HALF_OPEN -> {
                    state = CircuitState.OPEN
                    openedAtMs = now
                }
                CircuitState.CLOSED -> {
                    if (failureCount >= failureThreshold) {
                        state = CircuitState.OPEN
                        openedAtMs = now
                    }
                }
                CircuitState.OPEN -> {
                    openedAtMs = now
                }
            }
            toSnapshotLocked()
        }
        persistSnapshot(snap)
    }

    fun recordAuthFailure(errorMessage: String?) {
        val redacted = Redactor.redactNullable(errorMessage?.takeIf { it.isNotBlank() }) ?: "Authentication required"
        val snap = synchronized(lock) {
            probeInFlight = false
            healthStatusOverride = STATUS_NEEDS_AUTH
            failureCount += 1
            lastError = redacted
            toSnapshotLocked()
        }
        persistSnapshot(snap)
    }

    fun reset() {
        val snap = synchronized(lock) {
            state = CircuitState.CLOSED
            failureCount = 0
            lastError = null
            openedAtMs = null
            probeInFlight = false
            healthStatusOverride = null
            toSnapshotLocked()
        }
        persistSnapshot(snap)
    }

    fun restoreFromRegistry(
        healthStatus: String,
        failureCount: Int,
        lastError: String?,
        updatedAtMs: Long
    ) {
        synchronized(lock) {
            this.failureCount = failureCount.coerceAtLeast(0)
            this.lastError = Redactor.redactNullable(lastError)
            this.probeInFlight = false
            when (healthStatus.uppercase()) {
                STATUS_CIRCUIT_OPEN -> {
                    this.state = CircuitState.OPEN
                    this.openedAtMs = updatedAtMs
                    this.healthStatusOverride = null
                }
                STATUS_NEEDS_AUTH -> {
                    this.state = CircuitState.CLOSED
                    this.openedAtMs = null
                    this.healthStatusOverride = STATUS_NEEDS_AUTH
                }
                STATUS_CONFIG_ERROR -> {
                    this.state = CircuitState.CLOSED
                    this.openedAtMs = null
                    this.healthStatusOverride = STATUS_CONFIG_ERROR
                }
                STATUS_DEGRADED -> {
                    this.state = CircuitState.CLOSED
                    this.openedAtMs = null
                    this.healthStatusOverride = null
                }
                else -> {
                    this.state = CircuitState.CLOSED
                    this.openedAtMs = null
                    this.healthStatusOverride = null
                }
            }
        }
    }

    suspend fun <T> execute(block: suspend () -> T): T {
        if (!allowRequest()) {
            throw CircuitOpenException(providerId)
        }
        return try {
            val result = block()
            recordSuccess()
            result
        } catch (tce: TimeoutCancellationException) {
            recordFailure(tce)
            throw tce
        } catch (ce: CancellationException) {
            releaseHalfOpenProbeOnCancel()
            throw ce
        } catch (t: Throwable) {
            recordFailure(t)
            throw t
        }
    }

    private fun releaseHalfOpenProbeOnCancel() {
        synchronized(lock) {
            if (state == CircuitState.HALF_OPEN) {
                probeInFlight = false
            }
        }
    }

    private fun evaluateOpenTimeoutLocked(): Boolean {
        if (state == CircuitState.OPEN) {
            val opened = openedAtMs ?: return false
            if (clock() - opened >= openDurationMs) {
                state = CircuitState.HALF_OPEN
                probeInFlight = false
                return true
            }
        }
        return false
    }

    private fun toSnapshotLocked(): CircuitSnapshot {
        val healthStatus = healthStatusOverride ?: when (state) {
            CircuitState.OPEN -> STATUS_CIRCUIT_OPEN
            CircuitState.HALF_OPEN -> STATUS_DEGRADED
            CircuitState.CLOSED -> if (failureCount > 0) STATUS_DEGRADED else STATUS_HEALTHY
        }
        return CircuitSnapshot(
            providerId = providerId,
            state = state,
            healthStatus = healthStatus,
            failureCount = failureCount,
            lastError = lastError,
            openedAtMs = openedAtMs
        )
    }

    private fun persistSnapshot(snapshot: CircuitSnapshot) {
        repository?.updateHealth(
            id = snapshot.providerId,
            healthStatus = snapshot.healthStatus,
            failureCount = snapshot.failureCount,
            lastError = snapshot.lastError
        )
    }

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 5
        const val DEFAULT_OPEN_DURATION_MS = 60_000L

        const val STATUS_HEALTHY = "HEALTHY"
        const val STATUS_DEGRADED = "DEGRADED"
        const val STATUS_CIRCUIT_OPEN = "CIRCUIT_OPEN"
        const val STATUS_DISABLED = "DISABLED"
        const val STATUS_NEEDS_AUTH = "NEEDS_AUTH"
        const val STATUS_CONFIG_ERROR = "CONFIG_ERROR"
    }
}
