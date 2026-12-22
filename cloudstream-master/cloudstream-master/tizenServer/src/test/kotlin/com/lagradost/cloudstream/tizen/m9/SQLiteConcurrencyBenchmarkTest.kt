package com.lagradost.cloudstream.tizen.m9

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.security.CryptoService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.max
import kotlin.system.measureTimeMillis
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SQLiteConcurrencyBenchmarkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `sqlite wal benchmark handles concurrent watch history telemetry and playback writes`() = runBlocking {
        val dataDir = tempFolder.newFolder("sqlite-benchmark-${System.nanoTime()}")
        val config = ServerConfig(
            dataDir = dataDir,
            dbPath = java.io.File(dataDir, "benchmark.db"),
            artworkCacheDir = java.io.File(dataDir, "artwork")
        ).ensureDirectories()
        val crypto = CryptoService(config)
        val db = DatabaseManager(config)
        db.initialize(crypto)
        val repos = Repositories(db, crypto, config)

        val concurrency = 6
        val iterationsPerWorker = 20
        val totalOperations = concurrency * iterationsPerWorker
        val durations = java.util.Collections.synchronizedList(mutableListOf<Long>())

        val wallMs = measureTimeMillis {
            withContext(Dispatchers.IO) {
                (0 until concurrency).map { workerIndex ->
                    async {
                        repeat(iterationsPerWorker) { iteration ->
                            val opMs = measureTimeMillis {
                                repos.watchHistory.upsertProgress(
                                    profileId = "default",
                                    canonicalId = "bench:movie:${workerIndex}_${iteration}",
                                    providerId = "bench",
                                    mediaId = "media-${workerIndex}-${iteration}",
                                    episodeId = null,
                                    title = "Bench Movie ${workerIndex}-${iteration}",
                                    positionMs = ((iteration + 1) * 1_000L),
                                    durationMs = 7_200_000L,
                                    completed = iteration % 3 == 0
                                )
                                repos.telemetry.insert(
                                    level = if (iteration % 5 == 0) "ERROR" else "INFO",
                                    component = "sqlite-benchmark",
                                    message = "worker=$workerIndex iteration=$iteration",
                                    deviceId = "device-$workerIndex"
                                )
                                repos.playbackSessions.createSession(
                                    sourceJson = "{\"worker\":$workerIndex,\"iteration\":$iteration}",
                                    deviceId = "device-$workerIndex",
                                    ttlMs = 60_000L
                                )
                            }
                            durations += opMs
                        }
                    }
                }.awaitAll()
            }
        }

        val sorted = durations.sorted()
        val p95Index = max(((sorted.size - 1) * 95) / 100, 0)
        val p95Ms = sorted[p95Index]
        val maxMs = sorted.lastOrNull() ?: 0L

        assertEquals(totalOperations, repos.watchHistory.listRecentByProfile("default", limit = totalOperations + 10).size)
        assertEquals(totalOperations, repos.telemetry.countRecent())
        assertEquals(totalOperations, repos.playbackSessions.countActive())

        // Benchmark guardrail for the current serialized SQLite/WAL design in this environment.
        assertTrue(p95Ms < 1_500L, "Expected p95 write bundle latency under 1500ms, got ${p95Ms}ms")
        assertTrue(maxMs < 5_000L, "Expected max write bundle latency under SQLite busy timeout, got ${maxMs}ms")
        assertTrue(wallMs < 30_000L, "Expected benchmark wall time under 30s, got ${wallMs}ms")
    }
}
