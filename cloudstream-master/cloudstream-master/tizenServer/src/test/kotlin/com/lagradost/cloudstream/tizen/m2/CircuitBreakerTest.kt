package com.lagradost.cloudstream.tizen.m2

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.providers.CircuitBreaker
import com.lagradost.cloudstream.tizen.providers.CircuitOpenException
import com.lagradost.cloudstream.tizen.providers.CircuitState
import com.lagradost.cloudstream.tizen.security.CryptoService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CircuitBreakerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createRepos(): Repositories {
        val dir = tempFolder.newFolder("cb-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dir,
            dbPath = File(dir, "cb.db"),
            artworkCacheDir = File(dir, "artwork")
        ).ensureDirectories()
        val crypto = CryptoService(config)
        val db = DatabaseManager(config)
        db.initialize(crypto)
        return Repositories(db, crypto, config)
    }

    @Test
    fun `transitions CLOSED to OPEN to HALF_OPEN to CLOSED with deterministic clock and DB sync`() = runTest {
        val repos = createRepos()
        val now = AtomicLong(1_000L)
        val breaker = CircuitBreaker(
            providerId = "opensources",
            failureThreshold = 3,
            openDurationMs = 30_000L,
            clock = { now.get() },
            repository = repos.providers
        )

        // Initial state
        assertEquals(CircuitState.CLOSED, breaker.snapshot().state)
        assertTrue(breaker.allowRequest())

        // 1st failure -> DEGRADED (still CLOSED)
        breaker.recordFailure(IOException("Timeout connecting to https://secret.example.com/path?api_key=abc123"))
        assertEquals(CircuitState.CLOSED, breaker.snapshot().state)
        assertEquals(CircuitBreaker.STATUS_DEGRADED, breaker.snapshot().healthStatus)
        assertEquals(1, breaker.snapshot().failureCount)

        val dbAfter1 = repos.providers.getProvider("opensources")!!
        assertEquals("DEGRADED", dbAfter1.healthStatus)
        assertEquals(1, dbAfter1.failureCount)
        assertNotNull(dbAfter1.lastError)
        assertFalse(dbAfter1.lastError!!.contains("secret.example.com"))
        assertFalse(dbAfter1.lastError!!.contains("abc123"))

        // 2nd failure -> DEGRADED
        breaker.recordFailure("Bearer my_secret_token")
        assertEquals(CircuitState.CLOSED, breaker.snapshot().state)
        assertEquals(2, breaker.snapshot().failureCount)

        // 3rd failure -> OPEN / CIRCUIT_OPEN
        breaker.recordFailure("HTTP 503")
        assertEquals(CircuitState.OPEN, breaker.snapshot().state)
        assertEquals(CircuitBreaker.STATUS_CIRCUIT_OPEN, breaker.snapshot().healthStatus)
        assertFalse(breaker.allowRequest())

        assertFailsWith<CircuitOpenException> {
            breaker.execute { "should-not-run" }
        }

        val dbOpen = repos.providers.getProvider("opensources")!!
        assertEquals("CIRCUIT_OPEN", dbOpen.healthStatus)
        assertEquals(3, dbOpen.failureCount)

        // Before openDurationMs elapses, still OPEN
        now.addAndGet(29_999L)
        assertFalse(breaker.allowRequest())
        assertEquals(CircuitState.OPEN, breaker.snapshot().state)

        // After openDurationMs elapses -> HALF_OPEN, allows single probe
        now.addAndGet(1L)
        assertEquals(CircuitState.HALF_OPEN, breaker.snapshot().state)
        assertTrue(breaker.allowRequest())
        // Concurrent second request rejected while probe is in flight
        assertFalse(breaker.allowRequest())

        // Probe succeeds -> CLOSED / HEALTHY
        breaker.recordSuccess()
        assertEquals(CircuitState.CLOSED, breaker.snapshot().state)
        assertEquals(CircuitBreaker.STATUS_HEALTHY, breaker.snapshot().healthStatus)
        assertEquals(0, breaker.snapshot().failureCount)
        assertNull(breaker.snapshot().lastError)

        val dbRecovered = repos.providers.getProvider("opensources")!!
        assertEquals("HEALTHY", dbRecovered.healthStatus)
        assertEquals(0, dbRecovered.failureCount)
        assertNull(dbRecovered.lastError)
    }

    @Test
    fun `HALF_OPEN probe failure immediately re-opens circuit and reset restores CLOSED`() = runTest {
        val repos = createRepos()
        val now = AtomicLong(5_000L)
        val breaker = CircuitBreaker(
            providerId = "opensources",
            failureThreshold = 2,
            openDurationMs = 10_000L,
            clock = { now.get() },
            repository = repos.providers
        )

        breaker.recordFailure("err1")
        breaker.recordFailure("err2")
        assertEquals(CircuitState.OPEN, breaker.snapshot().state)

        now.addAndGet(10_000L)
        assertTrue(breaker.allowRequest())
        assertEquals(CircuitState.HALF_OPEN, breaker.snapshot().state)

        // Probe fails -> back to OPEN
        breaker.recordFailure("probe failed")
        assertEquals(CircuitState.OPEN, breaker.snapshot().state)
        assertFalse(breaker.allowRequest())

        // Manual reset restores CLOSED and DB HEALTHY
        breaker.reset()
        assertEquals(CircuitState.CLOSED, breaker.snapshot().state)
        assertEquals(0, breaker.snapshot().failureCount)
        assertTrue(breaker.allowRequest())

        val dbReset = repos.providers.getProvider("opensources")!!
        assertEquals("HEALTHY", dbReset.healthStatus)
        assertEquals(0, dbReset.failureCount)
    }

    @Test
    fun `CancellationException does not trip circuit breaker`() = runTest {
        val breaker = CircuitBreaker(
            providerId = "opensources",
            failureThreshold = 1,
            openDurationMs = 10_000L
        )

        assertFailsWith<CancellationException> {
            breaker.execute {
                throw CancellationException("Client disconnected")
            }
        }
        assertEquals(CircuitState.CLOSED, breaker.snapshot().state)
        assertEquals(0, breaker.snapshot().failureCount)
    }
}
