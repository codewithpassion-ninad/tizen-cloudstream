package com.lagradost.cloudstream.tizen.playback

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class PlaybackRuntimeMetricsSnapshot(
    val gateway: GatewayRuntimeMetricsSnapshot,
    val ffmpeg: FfmpegRuntimeMetricsSnapshot
)

data class GatewayRuntimeMetricsSnapshot(
    val reconnectAttempts: Long,
    val reconnectSuccesses: Long,
    val reconnectFailures: Long
)

data class FfmpegRuntimeMetricsSnapshot(
    val activeStreams: Int,
    val startedStreams: Long,
    val errorStreams: Long
)

object PlaybackRuntimeMetrics {
    private val gatewayReconnectAttempts = AtomicLong(0)
    private val gatewayReconnectSuccesses = AtomicLong(0)
    private val gatewayReconnectFailures = AtomicLong(0)

    private val ffmpegActiveStreams = AtomicInteger(0)
    private val ffmpegStartedStreams = AtomicLong(0)
    private val ffmpegErrorStreams = AtomicLong(0)

    fun recordGatewayReconnectAttempt() {
        gatewayReconnectAttempts.incrementAndGet()
    }

    fun recordGatewayReconnectSuccess() {
        gatewayReconnectSuccesses.incrementAndGet()
    }

    fun recordGatewayReconnectFailure() {
        gatewayReconnectFailures.incrementAndGet()
    }

    fun recordFfmpegStreamStarted() {
        ffmpegStartedStreams.incrementAndGet()
        ffmpegActiveStreams.incrementAndGet()
    }

    fun recordFfmpegStreamFinished() {
        ffmpegActiveStreams.updateAndGet { current ->
            if (current > 0) current - 1 else 0
        }
    }

    fun recordFfmpegStreamError() {
        ffmpegErrorStreams.incrementAndGet()
    }

    fun snapshot(): PlaybackRuntimeMetricsSnapshot {
        return PlaybackRuntimeMetricsSnapshot(
            gateway = GatewayRuntimeMetricsSnapshot(
                reconnectAttempts = gatewayReconnectAttempts.get(),
                reconnectSuccesses = gatewayReconnectSuccesses.get(),
                reconnectFailures = gatewayReconnectFailures.get()
            ),
            ffmpeg = FfmpegRuntimeMetricsSnapshot(
                activeStreams = ffmpegActiveStreams.get(),
                startedStreams = ffmpegStartedStreams.get(),
                errorStreams = ffmpegErrorStreams.get()
            )
        )
    }

    fun resetForTests() {
        gatewayReconnectAttempts.set(0)
        gatewayReconnectSuccesses.set(0)
        gatewayReconnectFailures.set(0)
        ffmpegActiveStreams.set(0)
        ffmpegStartedStreams.set(0)
        ffmpegErrorStreams.set(0)
    }
}
