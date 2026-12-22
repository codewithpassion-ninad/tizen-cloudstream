package com.lagradost.cloudstream.tizen.m3

import com.lagradost.cloudstream.tizen.playback.DefaultFfmpegRunner
import com.lagradost.cloudstream.tizen.playback.FfmpegPlan
import com.lagradost.cloudstream.tizen.playback.FfmpegProcessor
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.readByteArray
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FfmpegRealBinaryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun generateSampleMkv(targetFile: File, audioCodec: String = "ac3", durationSeconds: Int = 4) {
        val cmd = listOf(
            "ffmpeg",
            "-y",
            "-f", "lavfi", "-i", "testsrc=size=320x240:rate=24:duration=$durationSeconds",
            "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=$durationSeconds",
            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "ultrafast",
            "-c:a", audioCodec,
            targetFile.absolutePath
        )
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        assertTrue(proc.waitFor(30, TimeUnit.SECONDS), "ffmpeg fixture generation timed out")
        assertEquals(0, proc.exitValue(), "ffmpeg fixture failed: $output")
        assertTrue(targetFile.exists() && targetFile.length() > 1000L)
    }

    @Test
    fun `real ffmpeg remuxes MKV to fragmented MP4 and supports startMs seek`() = runBlocking {
        val runner = DefaultFfmpegRunner()
        assumeTrue("Host ffmpeg binary not installed", runner.isAvailable())

        val mkv = tempFolder.newFile("sample-remux.mkv")
        generateSampleMkv(mkv, audioCodec = "aac", durationSeconds = 4)

        val processor = FfmpegProcessor(runner = runner, maxConcurrent = 2)

        // 1. Remux from 0ms
        val out1 = ByteArrayOutputStream()
        val ch1 = ByteChannel(autoFlush = true)
        val reader1 = launch {
            while (!ch1.isClosedForRead) {
                val pkt = ch1.readRemaining(8192)
                if (pkt.exhausted()) break
                out1.write(pkt.readByteArray())
            }
        }
        mkv.inputStream().use { input ->
            processor.streamTranscoded(
                upstreamInput = input,
                channel = ch1,
                plan = FfmpegPlan(remuxContainer = MediaContainer.MP4, transcodeAudioTo = null, startMs = 0L)
            )
        }
        ch1.close()
        reader1.join()
        val bytesFull = out1.toByteArray()
        assertTrue(bytesFull.size > 1000, "Expected fragmented MP4 output, got ${bytesFull.size} bytes")
        assertTrue(bytesFull.decodeToString(0, minOf(64, bytesFull.size)).contains("ftyp"), "Expected ftyp MP4 header")

        // 2. Remux + audio-only transcode (AC-3 -> AAC) with startMs=2000 seek
        val mkvAc3 = tempFolder.newFile("sample-ac3.mkv")
        generateSampleMkv(mkvAc3, audioCodec = "ac3", durationSeconds = 4)
        val outSeek = ByteArrayOutputStream()
        val ch2 = ByteChannel(autoFlush = true)
        val reader2 = launch {
            while (!ch2.isClosedForRead) {
                val pkt = ch2.readRemaining(8192)
                if (pkt.exhausted()) break
                outSeek.write(pkt.readByteArray())
            }
        }
        mkvAc3.inputStream().use { input ->
            processor.streamTranscoded(
                upstreamInput = input,
                channel = ch2,
                plan = FfmpegPlan(remuxContainer = MediaContainer.MP4, transcodeAudioTo = "aac", startMs = 2000L)
            )
        }
        ch2.close()
        reader2.join()
        val bytesSeek = outSeek.toByteArray()
        assertTrue(bytesSeek.size > 500, "Expected seeked AAC/MP4 output, got ${bytesSeek.size} bytes")
        assertEquals(0, com.lagradost.cloudstream.tizen.playback.PlaybackRuntimeMetrics.snapshot().ffmpeg.activeStreams, "Expected zero active FFmpeg workers after completion")
    }

    @Test
    fun `real ffmpeg cancellation terminates process cleanly with zero active workers`() = runBlocking {
        val runner = DefaultFfmpegRunner()
        assumeTrue("Host ffmpeg binary not installed", runner.isAvailable())

        val mkv = tempFolder.newFile("sample-cancel.mkv")
        generateSampleMkv(mkv, audioCodec = "aac", durationSeconds = 10)

        val processor = FfmpegProcessor(runner = runner, maxConcurrent = 2)
        val ch = ByteChannel(autoFlush = true)
        val job = launch {
            mkv.inputStream().use { input ->
                processor.streamTranscoded(
                    upstreamInput = input,
                    channel = ch,
                    plan = FfmpegPlan(remuxContainer = MediaContainer.MP4, transcodeAudioTo = "aac")
                )
            }
        }
        // Read first chunk then cancel mid-stream
        ch.readRemaining(1024)
        job.cancelAndJoin()
        ch.close()
        assertEquals(0, com.lagradost.cloudstream.tizen.playback.PlaybackRuntimeMetrics.snapshot().ffmpeg.activeStreams, "Expected zero orphaned FFmpeg workers after cancellation")
    }
}
