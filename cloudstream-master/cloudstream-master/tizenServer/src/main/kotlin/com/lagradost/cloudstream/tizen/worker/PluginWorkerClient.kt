package com.lagradost.cloudstream.tizen.worker

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Manages an isolated child-JVM PluginWorker process over authenticated stdin/stdout IPC.
 * Enforces -Xmx memory limits, cleared environment (zero DB/master.key/provider secrets),
 * per-call timeout watchdog, and automatic restart on crash/hang.
 */
open class PluginWorkerClient(
    val maxHeapMb: Int = 128,
    val callTimeoutMs: Long = 5_000L,
    private val workDir: File = File(System.getProperty("java.io.tmpdir"), "tizen-plugin-worker").apply { mkdirs() }
) : AutoCloseable {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var nonce: String = ""

    @Volatile
    var startCount: Int = 0
        private set

    open fun isAlive(): Boolean = synchronized(lock) { process?.isAlive == true }

    open fun ensureStarted() {
        synchronized(lock) {
            if (process?.isAlive == true) return
            startLocked()
        }
    }

    private fun startLocked() {
        stopLocked()
        val randomBytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes)

        val javaBin = File(System.getProperty("java.home"), "bin/java").let { f ->
            if (File(f.absolutePath + ".exe").exists()) f.absolutePath + ".exe" else f.absolutePath
        }
        val classpath = System.getProperty("java.class.path")
        val pb = ProcessBuilder(
            javaBin,
            "-Xmx${maxHeapMb}m",
            "-cp",
            classpath,
            "com.lagradost.cloudstream.tizen.worker.PluginWorkerMain",
            nonce
        )
        pb.directory(workDir)
        // Clear all parent environment secrets (TIZEN_MASTER_KEY, TIZEN_ADMIN_SECRET, TMDB keys, etc.)
        pb.environment().clear()
        // Discard child stderr so pipe buffers never fill and deadlock stdout IPC
        pb.redirectError(ProcessBuilder.Redirect.DISCARD)
        val proc = pb.start()
        process = proc
        writer = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))
        reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
        startCount += 1
    }

    open fun execute(action: String, pluginPath: String? = null, expectedSha256: String? = null): WorkerResponse {
        synchronized(lock) {
            if (process?.isAlive != true) {
                startLocked()
            }
            val req = WorkerRequest(
                id = UUID.randomUUID().toString(),
                nonce = nonce,
                action = action,
                pluginPath = pluginPath,
                expectedSha256 = expectedSha256
            )
            val w = writer ?: error("Worker writer unavailable")
            val r = reader ?: error("Worker reader unavailable")
            w.write(json.encodeToString(req))
            w.newLine()
            w.flush()

            val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                val future = executor.submit<String?> { r.readLine() }
                val line = future.get(callTimeoutMs, TimeUnit.MILLISECONDS)
                    ?: throw IllegalStateException("PluginWorker terminated unexpectedly")
                return json.decodeFromString<WorkerResponse>(line)
            } catch (t: Throwable) {
                // Watchdog: forcibly kill hung/crashed worker so next call restarts cleanly
                stopLocked()
                throw IllegalStateException("PluginWorker call '$action' failed: ${t.message}", t)
            } finally {
                executor.shutdownNow()
            }
        }
    }

    internal fun killProcessForTests() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        runCatching { writer?.close() }
        runCatching { reader?.close() }
        process?.let { p ->
            if (p.isAlive) {
                p.destroyForcibly()
                p.waitFor(2, TimeUnit.SECONDS)
            }
        }
        process = null
        writer = null
        reader = null
        nonce = ""
    }

    override fun close() {
        synchronized(lock) {
            if (process?.isAlive == true) {
                runCatching { execute("shutdown") }
            }
            stopLocked()
        }
    }
}
