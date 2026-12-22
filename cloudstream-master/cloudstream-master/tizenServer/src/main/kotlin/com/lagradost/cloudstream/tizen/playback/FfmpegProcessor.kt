package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.security.Redactor
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

data class FfmpegPlan(
    val remuxContainer: MediaContainer? = null,
    val transcodeAudioTo: String? = null,
    val startMs: Long = 0L
) {
    val requiresFfmpeg: Boolean
        get() = remuxContainer != null || !transcodeAudioTo.isNullOrBlank()
}

interface FfmpegProcess {
    val stdin: OutputStream
    val stdout: InputStream
    val stderr: InputStream
    fun waitFor(): Int
    fun destroyForcibly()
    fun isAlive(): Boolean
}

interface FfmpegRunner {
    fun isAvailable(): Boolean
    fun start(command: List<String>): FfmpegProcess
}

typealias FfmpegProcessExecutor = FfmpegRunner

class DefaultFfmpegRunner(
    explicitPath: String? = System.getenv("TIZEN_FFMPEG_PATH"),
    pathEnv: String? = System.getenv("PATH")
) : FfmpegRunner {

    private val resolvedExecutable: String? by lazy {
        discoverExecutable(explicitPath, pathEnv)
    }

    override fun isAvailable(): Boolean = resolvedExecutable != null

    override fun start(command: List<String>): FfmpegProcess {
        val exe = resolvedExecutable
            ?: throw IOException("ffmpeg executable is not available on this host")
        val effectiveCommand = if (command.isNotEmpty() && command[0] == "ffmpeg") {
            listOf(exe) + command.drop(1)
        } else {
            command
        }
        val proc = ProcessBuilder(effectiveCommand)
            .redirectErrorStream(false)
            .start()
        return JvmFfmpegProcess(proc)
    }

    private class JvmFfmpegProcess(private val delegate: Process) : FfmpegProcess {
        override val stdin: OutputStream get() = delegate.outputStream
        override val stdout: InputStream get() = delegate.inputStream
        override val stderr: InputStream get() = delegate.errorStream
        override fun waitFor(): Int = delegate.waitFor()
        override fun destroyForcibly() {
            delegate.destroyForcibly()
        }
        override fun isAlive(): Boolean = delegate.isAlive
    }

    companion object {
        private val logger = LoggerFactory.getLogger("FfmpegRunner")

        internal fun discoverExecutable(
            explicitPath: String?,
            pathEnv: String?
        ): String? {
            val candidates = mutableListOf<File>()
            val trimmedExplicit = explicitPath?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmedExplicit != null) {
                candidates += File(trimmedExplicit)
            }

            val isWindows = System.getProperty("os.name")
                ?.lowercase(Locale.US)
                ?.contains("win") == true
            val exeNames = if (isWindows) listOf("ffmpeg.exe", "ffmpeg") else listOf("ffmpeg")

            pathEnv?.split(File.pathSeparatorChar)
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.forEach { dir ->
                    for (name in exeNames) {
                        candidates += File(dir, name)
                    }
                }

            for (candidate in candidates) {
                if (candidate.exists() && candidate.isFile && probeVersion(candidate.absolutePath)) {
                    logger.info("Detected ffmpeg binary at {}", candidate.absolutePath)
                    return candidate.absolutePath
                }
            }
            return null
        }

        private fun probeVersion(executablePath: String): Boolean {
            return runCatching {
                val process = ProcessBuilder(executablePath, "-version")
                    .redirectErrorStream(true)
                    .start()
                val finished = process.waitFor(2, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    false
                } else {
                    process.exitValue() == 0
                }
            }.getOrDefault(false)
        }
    }
}

class FfmpegProcessor(
    private val runner: FfmpegRunner = DefaultFfmpegRunner(),
    maxConcurrent: Int = DEFAULT_MAX_CONCURRENT
) {
    private val semaphore = Semaphore(maxConcurrent.coerceAtLeast(1))

    fun isAvailable(): Boolean = runner.isAvailable()

    fun buildCommand(plan: FfmpegPlan, startMs: Long = plan.startMs): List<String> {
        val cmd = mutableListOf(
            "ffmpeg",
            "-hide_banner",
            "-loglevel", "error",
            "-nostdin",
            "-i", "pipe:0"
        )
        if (startMs > 0L) {
            val seconds = String.format(Locale.US, "%.3f", startMs / 1000.0)
            cmd += listOf("-ss", seconds)
        }
        val audioCodec = plan.transcodeAudioTo?.trim()?.takeIf { it.isNotEmpty() } ?: "copy"
        cmd += listOf(
            "-c:v", "copy",
            "-c:a", audioCodec,
            "-f", "mp4",
            "-movflags", "frag_keyframe+empty_moov+default_base_moof",
            "pipe:1"
        )
        return cmd
    }

    suspend fun streamTranscoded(
        upstreamInput: InputStream,
        channel: ByteWriteChannel,
        plan: FfmpegPlan,
        startMs: Long = plan.startMs,
        onAbort: () -> Unit = {}
    ) {
        if (!isAvailable()) {
            onAbort()
            throw IOException("FFmpeg is unavailable")
        }

        semaphore.withPermit {
            withContext(Dispatchers.IO) {
                var process: FfmpegProcess? = null
                var started = false
                var countedError = false
                try {
                    val command = buildCommand(plan, startMs)
                    process = runner.start(command)
                    started = true
                    PlaybackRuntimeMetrics.recordFfmpegStreamStarted()

                    val activeProcess = process
                    val parentJob = coroutineContext[Job]
                    val cancelReg = parentJob?.invokeOnCompletion {
                        onAbort()
                        runCatching { activeProcess.destroyForcibly() }
                    }
                    val stderrTail = ByteArrayOutputStream()

                    try {
                        coroutineScope {
                            val feederJob = launch(Dispatchers.IO) {
                                val inBuf = ByteArray(StreamGateway.STREAM_BUFFER_BYTES)
                                try {
                                    activeProcess.stdin.use { stdin ->
                                        upstreamInput.use { src ->
                                            while (true) {
                                                ensureActive()
                                                val n = src.read(inBuf)
                                                if (n < 0) break
                                                if (n > 0) {
                                                    stdin.write(inBuf, 0, n)
                                                }
                                            }
                                            stdin.flush()
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: IOException) {
                                    // Expected when client disconnects or ffmpeg exits early
                                }
                            }

                            val stderrJob = launch(Dispatchers.IO) {
                                val errBuf = ByteArray(2048)
                                try {
                                    activeProcess.stderr.use { errStream ->
                                        while (true) {
                                            val n = errStream.read(errBuf)
                                            if (n < 0) break
                                            if (n > 0 && stderrTail.size() < MAX_STDERR_BYTES) {
                                                val remaining = MAX_STDERR_BYTES - stderrTail.size()
                                                stderrTail.write(errBuf, 0, n.coerceAtMost(remaining))
                                            }
                                        }
                                    }
                                } catch (_: IOException) {
                                    // Ignore stream close on process termination
                                }
                            }

                            try {
                                val outBuf = ByteArray(StreamGateway.STREAM_BUFFER_BYTES)
                                var bytesSinceFlush = 0
                                activeProcess.stdout.use { stdout ->
                                    while (true) {
                                        ensureActive()
                                        val bytesRead = stdout.read(outBuf)
                                        if (bytesRead < 0) break
                                        if (bytesRead > 0) {
                                            channel.writeFully(outBuf, 0, bytesRead)
                                            bytesSinceFlush += bytesRead
                                            if (bytesSinceFlush >= StreamGateway.FLUSH_INTERVAL_BYTES) {
                                                channel.flush()
                                                bytesSinceFlush = 0
                                            }
                                        }
                                    }
                                }
                                channel.flush()
                            } catch (ce: CancellationException) {
                                onAbort()
                                activeProcess.destroyForcibly()
                                throw ce
                            } catch (t: Throwable) {
                                if (isClientDisconnectException(t)) {
                                    logger.debug("Client disconnected during FFmpeg stream; terminating process")
                                    onAbort()
                                    activeProcess.destroyForcibly()
                                    return@coroutineScope
                                }
                                throw t
                            } finally {
                                onAbort()
                                runCatching { activeProcess.stdin.close() }
                                runCatching { activeProcess.stderr.close() }
                                feederJob.cancel()
                                stderrJob.cancel()
                            }
                        }
                        val exitCode = runCatching { activeProcess.waitFor() }.getOrDefault(0)
                        if (exitCode != 0) {
                            countedError = true
                            PlaybackRuntimeMetrics.recordFfmpegStreamError()
                            val errText = Redactor.redact(stderrTail.toString(Charsets.UTF_8.name()).trim())
                            if (errText.isNotEmpty()) {
                                logger.warn("ffmpeg exited with code {}: {}", exitCode, errText)
                            }
                        }
                    } finally {
                        cancelReg?.dispose()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    if (!countedError && !isClientDisconnectException(t)) {
                        countedError = true
                        PlaybackRuntimeMetrics.recordFfmpegStreamError()
                    }
                    throw t
                } finally {
                    if (started) {
                        PlaybackRuntimeMetrics.recordFfmpegStreamFinished()
                    }
                    val activeProcess = process
                    if (activeProcess != null) {
                        runCatching { activeProcess.stdin.close() }
                        runCatching { activeProcess.stdout.close() }
                        runCatching { activeProcess.stderr.close() }
                        onAbort()
                        runCatching {
                            if (activeProcess.isAlive()) {
                                activeProcess.destroyForcibly()
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT = 2
        private const val MAX_STDERR_BYTES = 8 * 1024
        private val logger = LoggerFactory.getLogger("FfmpegProcessor")
    }
}
