package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.db.PlaybackSessionRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.util.cio.ChannelIOException
import io.ktor.util.cio.ChannelWriteException
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.ClosedByteChannelException
import io.ktor.utils.io.ClosedWriteChannelException
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.nio.channels.ClosedChannelException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

@Serializable
data class PlaybackSessionSubtitle(
    val trackId: String,
    val lang: String,
    val label: String,
    val url: String,
    val format: String = "vtt",
    val headers: Map<String, String> = emptyMap()
)

@Serializable
data class PlaybackSessionPayload(
    val sourceId: String,
    val providerId: String,
    val url: String,
    val container: String,
    val mimeType: String,
    val drm: String = "NONE",
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<PlaybackSessionSubtitle> = emptyList(),
    val maxWidth: Int = CodecCompatibility.MAX_WIDTH,
    val maxHeight: Int = CodecCompatibility.MAX_HEIGHT,
    val maxBitrateBps: Long = CodecCompatibility.MAX_BITRATE_BPS,
    val supportedCodecs: List<String> = emptyList(),
    val resumePositionMs: Long = 0L,
    val requiresFfmpeg: Boolean = false,
    val remuxContainer: String? = null,
    val transcodeAudioTo: String? = null
)

enum class HlsResourceKind {
    PLAYLIST,
    SEGMENT,
    KEY,
    MAP
}

internal fun isClientDisconnectException(t: Throwable): Boolean {
    var cur: Throwable? = t
    var depth = 0
    while (cur != null && depth < 16) {
        if (cur is ChannelWriteException ||
            cur is ClosedWriteChannelException ||
            cur is ClosedByteChannelException ||
            cur is ChannelIOException ||
            cur is ClosedChannelException
        ) {
            return true
        }
        if (cur is IOException) {
            val msg = cur.message?.lowercase().orEmpty()
            if (msg.contains("broken pipe") ||
                msg.contains("connection reset") ||
                msg.contains("socket closed") ||
                msg.contains("cannot write to channel") ||
                msg.contains("channel was closed")
            ) {
                return true
            }
        }
        cur = cur.cause
        depth++
    }
    return false
}

class StreamGateway(
    private val repositories: Repositories,
    private val hlsAnalyser: HlsAnalyser,
    private val ssrfValidator: SsrfValidator,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val ffmpegProcessor: FfmpegProcessor = FfmpegProcessor()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val gatewayClient: OkHttpClient = okHttpClient.newBuilder()
        .addInterceptor { chain ->
            val req = chain.request()
            req.tag(ActiveCallHolder::class.java)?.attach(chain.call())
            chain.proceed(req)
        }
        .build()

    fun resolveValidSession(token: String): Pair<PlaybackSessionRecord, PlaybackSessionPayload>? {
        val record = repositories.playbackSessions.findValidByToken(token) ?: return null
        val payload = runCatching {
            json.decodeFromString<PlaybackSessionPayload>(record.sourceJson)
        }.getOrNull() ?: return null
        return record to payload
    }

    suspend fun handleMaster(call: ApplicationCall, token: String) {
        val (session, payload) = resolveValidSession(token)
            ?: return call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("Playback session is missing, expired, or closed", "SESSION_INVALID")
            )
        call.response.header("X-Playback-Session-Id", session.id)

        if (!payload.drm.equals("NONE", ignoreCase = true)) {
            return call.respond(
                HttpStatusCode.UnprocessableEntity,
                ErrorResponse("Unsupported DRM session (${payload.drm})", "UNSUPPORTED_DRM")
            )
        }

        if (payload.requiresFfmpeg) {
            if (!ffmpegProcessor.isAvailable()) {
                return call.respond(
                    HttpStatusCode.UnprocessableEntity,
                    ErrorResponse(
                        "FFmpeg is unavailable on this server to remux/transcode this stream",
                        "FFMPEG_UNAVAILABLE"
                    )
                )
            }
            streamFfmpegResource(call, session.id, payload)
            return
        }

        val isHls = payload.container.equals("HLS", ignoreCase = true) ||
            payload.url.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true)

        if (isHls) {
            fetchAndRewriteHlsPlaylist(
                call = call,
                targetUrl = payload.url,
                headers = payload.headers,
                sessionToken = token,
                tokenHash = session.tokenHash,
                limits = payload.toHlsLimits()
            )
        } else {
            val fallbackCt = parseContentTypeOrDefault(payload.mimeType, ContentType.Video.MP4)
            streamUpstreamResource(
                call = call,
                playbackSessionId = session.id,
                targetUrl = payload.url,
                headers = payload.headers,
                forwardRange = true,
                fallbackContentType = fallbackCt
            )
        }
    }

    suspend fun handleHlsResource(
        call: ApplicationCall,
        token: String,
        kind: HlsResourceKind,
        ref: String?
    ) {
        val (session, payload) = resolveValidSession(token)
            ?: return call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("Playback session is missing, expired, or closed", "SESSION_INVALID")
            )
        call.response.header("X-Playback-Session-Id", session.id)

        if (!payload.drm.equals("NONE", ignoreCase = true)) {
            return call.respond(
                HttpStatusCode.UnprocessableEntity,
                ErrorResponse("Unsupported DRM session (${payload.drm})", "UNSUPPORTED_DRM")
            )
        }

        val trimmedRef = ref?.trim()?.takeIf { it.isNotEmpty() }
            ?: return call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Missing encrypted HLS ref parameter", "MISSING_REF")
            )

        val targetUrl = try {
            hlsAnalyser.decryptAndVerifyRef(trimmedRef, session.tokenHash)
        } catch (_: SecurityException) {
            return call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse("Invalid or cross-session HLS ref token", "INVALID_REF")
            )
        }

        when (kind) {
            HlsResourceKind.PLAYLIST -> {
                fetchAndRewriteHlsPlaylist(
                    call = call,
                    targetUrl = targetUrl,
                    headers = payload.headers,
                    sessionToken = token,
                    tokenHash = session.tokenHash,
                    limits = payload.toHlsLimits()
                )
            }
            HlsResourceKind.SEGMENT -> {
                streamUpstreamResource(
                    call = call,
                    targetUrl = targetUrl,
                    headers = payload.headers,
                    forwardRange = true,
                    fallbackContentType = ContentType.parse("video/mp2t")
                )
            }
            HlsResourceKind.KEY -> {
                streamUpstreamResource(
                    call = call,
                    targetUrl = targetUrl,
                    headers = payload.headers,
                    forwardRange = false,
                    fallbackContentType = ContentType.Application.OctetStream
                )
            }
            HlsResourceKind.MAP -> {
                streamUpstreamResource(
                    call = call,
                    targetUrl = targetUrl,
                    headers = payload.headers,
                    forwardRange = true,
                    fallbackContentType = ContentType.Application.OctetStream
                )
            }
        }
    }

    private suspend fun fetchAndRewriteHlsPlaylist(
        call: ApplicationCall,
        targetUrl: String,
        headers: Map<String, String>,
        sessionToken: String,
        tokenHash: String,
        limits: HlsLimits
    ) {
        val activeHolder = ActiveCallHolder()
        val request = buildUpstreamRequest(targetUrl, headers, rangeHeader = null, activeHolder = activeHolder)

        val callerJob = coroutineContext[Job]
        val cancelRegistration = callerJob?.invokeOnCompletion {
            activeHolder.cancel()
        }

        val (finalUrl, rawPlaylist) = try {
            withContext(Dispatchers.IO) {
                ssrfValidator.executeWithSsrfGuard(gatewayClient, request).use { resp ->
                    if (!resp.isSuccessful) {
                        throw UpstreamHttpException(resp.code, "Upstream HLS playlist returned HTTP ${resp.code}")
                    }
                    val resolvedUrl = resp.request.url.toString()
                    val bytes = readBoundedBytes(resp, MAX_PLAYLIST_BYTES)
                    resolvedUrl to String(bytes, StandardCharsets.UTF_8)
                }
            }
        } catch (ce: CancellationException) {
            activeHolder.cancel()
            throw ce
        } catch (se: SsrfException) {
            return call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(Redactor.redact(se.message ?: "Blocked upstream URL"), "SSRF_BLOCKED")
            )
        } catch (ue: UpstreamHttpException) {
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse(ue.message, "UPSTREAM_HTTP_ERROR")
            )
        } catch (e: IOException) {
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse(Redactor.redact(e.message ?: "Failed to fetch HLS playlist"), "UPSTREAM_IO_ERROR")
            )
        } finally {
            cancelRegistration?.dispose()
            activeHolder.cancel()
        }

        val analysis = try {
            hlsAnalyser.analyseAndRewrite(
                manifestText = rawPlaylist,
                baseUrl = finalUrl,
                sessionToken = sessionToken,
                tokenHash = tokenHash,
                limits = limits
            )
        } catch (e: HlsRejectionException) {
            return call.respond(
                HttpStatusCode.fromValue(e.httpStatus),
                ErrorResponse(e.message, e.code)
            )
        }

        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText(
            text = analysis.rewrittenManifest,
            contentType = HLS_CONTENT_TYPE,
            status = HttpStatusCode.OK
        )
    }

    private suspend fun streamFfmpegResource(
        call: ApplicationCall,
        playbackSessionId: String,
        payload: PlaybackSessionPayload
    ) {
        val startMs = call.request.queryParameters["startMs"]?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
        val activeHolder = ActiveCallHolder()
        val request = buildUpstreamRequest(payload.url, payload.headers, rangeHeader = null, activeHolder = activeHolder)

        val callerJob = coroutineContext[Job]
        val preCancelReg = callerJob?.invokeOnCompletion {
            activeHolder.cancel()
        }

        val response: Response = try {
            withContext(Dispatchers.IO) {
                ssrfValidator.executeWithSsrfGuard(gatewayClient, request)
            }
        } catch (ce: CancellationException) {
            activeHolder.cancel()
            throw ce
        } catch (se: SsrfException) {
            preCancelReg?.dispose()
            return call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(Redactor.redact(se.message ?: "Blocked upstream URL"), "SSRF_BLOCKED")
            )
        } catch (e: IOException) {
            preCancelReg?.dispose()
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse(Redactor.redact(e.message ?: "Upstream stream fetch failed"), "UPSTREAM_IO_ERROR")
            )
        } finally {
            preCancelReg?.dispose()
        }

        if (callerJob?.isActive == false) {
            activeHolder.cancel()
            runCatching { response.close() }
            throw CancellationException("Client request cancelled")
        }

        if (response.code >= 400) {
            val code = response.code
            activeHolder.cancel()
            runCatching { response.close() }
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse("Upstream stream returned HTTP $code", "UPSTREAM_HTTP_ERROR")
            )
        }

        val remuxTarget = payload.remuxContainer
            ?.let { runCatching { MediaContainer.valueOf(it.uppercase()) }.getOrNull() }
            ?: MediaContainer.MP4
        val plan = FfmpegPlan(
            remuxContainer = remuxTarget,
            transcodeAudioTo = payload.transcodeAudioTo,
            startMs = startMs
        )
        val outputContentType = parseContentTypeOrDefault(remuxTarget.defaultMimeType(), ContentType.Video.MP4)

        // Live FFmpeg pipe output MUST be served as 200 OK chunked WITHOUT Accept-Ranges: bytes
        call.response.header(HttpHeaders.CacheControl, "no-store")

        var writeToEntered = false
        try {
            call.respond(object : OutgoingContent.WriteChannelContent() {
                override val status: HttpStatusCode = HttpStatusCode.OK
                override val contentType: ContentType = outputContentType
                override val contentLength: Long? = null

                override suspend fun writeTo(channel: ByteWriteChannel) {
                    writeToEntered = true
                    val abortFn = {
                        activeHolder.cancel()
                        runCatching { response.close() }
                        Unit
                    }
                    try {
                        ffmpegProcessor.streamTranscoded(
                            upstreamInput = response.body.byteStream(),
                            channel = channel,
                            plan = plan,
                            startMs = startMs,
                            onAbort = abortFn
                        )
                    } catch (ce: CancellationException) {
                        abortFn()
                        throw ce
                    } catch (t: Throwable) {
                        abortFn()
                        if (isClientDisconnectException(t)) {
                            return
                        }
                        gatewayLogger.warn(
                            "[playbackSessionId={}] FFmpeg stream terminated with error: {}",
                            playbackSessionId,
                            Redactor.redact(t.message ?: t::class.simpleName ?: "FFmpeg error")
                        )
                    } finally {
                        abortFn()
                    }
                }
            })
        } catch (t: Throwable) {
            if (!writeToEntered) {
                activeHolder.cancel()
                runCatching { response.close() }
            }
            if (isClientDisconnectException(t)) {
                return
            }
            throw t
        }
    }

    private suspend fun streamUpstreamResource(
        call: ApplicationCall,
        playbackSessionId: String? = null,
        targetUrl: String,
        headers: Map<String, String>,
        forwardRange: Boolean,
        fallbackContentType: ContentType
    ) {
        val rangeHeader = if (forwardRange) call.request.headers[HttpHeaders.Range] else null
        val parsedClientRange = parseClientByteRange(rangeHeader)
        val initialHolder = ActiveCallHolder()
        val request = buildUpstreamRequest(targetUrl, headers, rangeHeader, initialHolder)

        val callerJob = coroutineContext[Job]
        val preCancelReg = callerJob?.invokeOnCompletion {
            initialHolder.cancel()
        }

        val response: Response = try {
            withContext(Dispatchers.IO) {
                ssrfValidator.executeWithSsrfGuard(gatewayClient, request)
            }
        } catch (ce: CancellationException) {
            initialHolder.cancel()
            throw ce
        } catch (se: SsrfException) {
            preCancelReg?.dispose()
            return call.respond(
                HttpStatusCode.Forbidden,
                ErrorResponse(Redactor.redact(se.message ?: "Blocked upstream URL"), "SSRF_BLOCKED")
            )
        } catch (e: IOException) {
            preCancelReg?.dispose()
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse(Redactor.redact(e.message ?: "Upstream stream fetch failed"), "UPSTREAM_IO_ERROR")
            )
        } finally {
            preCancelReg?.dispose()
        }

        if (callerJob?.isActive == false) {
            initialHolder.cancel()
            runCatching { response.close() }
            throw CancellationException("Client request cancelled")
        }

        if (response.code == HttpStatusCode.RequestedRangeNotSatisfiable.value) {
            val contentRange = response.header(HttpHeaders.ContentRange)
            initialHolder.cancel()
            runCatching { response.close() }
            if (!contentRange.isNullOrBlank()) {
                call.response.header(HttpHeaders.ContentRange, contentRange)
            }
            return call.respond(
                HttpStatusCode.RequestedRangeNotSatisfiable,
                ErrorResponse("Requested byte range is not satisfiable", "RANGE_NOT_SATISFIABLE")
            )
        }

        if (response.code >= 400) {
            val code = response.code
            initialHolder.cancel()
            runCatching { response.close() }
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse("Upstream stream returned HTTP $code", "UPSTREAM_HTTP_ERROR")
            )
        }

        val upstreamContentType = parseContentTypeOrDefault(
            response.header(HttpHeaders.ContentType),
            fallbackContentType
        )
        val upstreamContentLength = response.header(HttpHeaders.ContentLength)?.toLongOrNull()
        val contentRange = response.header(HttpHeaders.ContentRange)
        val rawAcceptRanges = response.header(HttpHeaders.AcceptRanges)
        val acceptRanges = rawAcceptRanges ?: if (forwardRange) "bytes" else null
        val status = HttpStatusCode.fromValue(response.code)

        val parsedRespRange = parseContentRangeHeader(contentRange)
        val startOffset: Long? = parsedRespRange?.first
            ?: parsedClientRange?.first
            ?: if (response.code == HttpStatusCode.OK.value) 0L else null
        val requestedEnd: Long? = parsedClientRange?.second
            ?: if (rangeHeader != null && parsedClientRange == null) parsedRespRange?.second else null

        val supportsRangeResume = forwardRange &&
            startOffset != null &&
            (response.code == HttpStatusCode.PartialContent.value ||
                rawAcceptRanges?.contains("bytes", ignoreCase = true) == true)

        if (!contentRange.isNullOrBlank()) {
            call.response.header(HttpHeaders.ContentRange, contentRange)
        }
        if (!acceptRanges.isNullOrBlank()) {
            call.response.header(HttpHeaders.AcceptRanges, acceptRanges)
        }
        call.response.header(HttpHeaders.CacheControl, "no-store")

        var writeToEntered = false
        try {
            call.respond(object : OutgoingContent.WriteChannelContent() {
                override val status: HttpStatusCode = status
                override val contentType: ContentType = upstreamContentType
                override val contentLength: Long? = upstreamContentLength

                override suspend fun writeTo(channel: ByteWriteChannel) {
                    writeToEntered = true
                    val currentHolderRef = AtomicReference(initialHolder)
                    val currentResponseRef = AtomicReference(response)
                    val clientDisconnected = AtomicBoolean(false)

                    val writeJob = kotlin.coroutines.coroutineContext[Job]
                    val cancelReg = writeJob?.invokeOnCompletion {
                        clientDisconnected.set(true)
                        currentHolderRef.get()?.cancel()
                        runCatching { currentResponseRef.get()?.close() }
                    }

                    try {
                        withContext(Dispatchers.IO) {
                            val buffer = ByteArray(STREAM_BUFFER_BYTES)
                            var currentInput = currentResponseRef.get().body.byteStream()
                            var bytesTransferred = 0L
                            var bytesSinceFlush = 0
                            var reconnectAttempts = 0

                            while (true) {
                                kotlin.coroutines.coroutineContext.ensureActive()
                                val bytesRead = try {
                                    currentInput.read(buffer)
                                } catch (t: Throwable) {
                                    if (clientDisconnected.get() ||
                                        kotlin.coroutines.coroutineContext[Job]?.isActive == false
                                    ) {
                                        return@withContext
                                    }
                                    if (supportsRangeResume &&
                                        isRecoverableUpstreamException(t) &&
                                        bytesTransferred > 0L &&
                                        reconnectAttempts < MAX_RANGE_RECONNECTS
                                    ) {
                                        val nextOffset = startOffset + bytesTransferred
                                        if (requestedEnd != null && nextOffset > requestedEnd) {
                                            break
                                        }
                                        reconnectAttempts++
                                        val resumed = attemptRangeReconnect(
                                            playbackSessionId = playbackSessionId,
                                            targetUrl = targetUrl,
                                            headers = headers,
                                            nextOffset = nextOffset,
                                            requestedEnd = requestedEnd,
                                            clientDisconnected = clientDisconnected,
                                            swapHolder = { newHolder ->
                                                currentHolderRef.getAndSet(newHolder).cancel()
                                                runCatching { currentResponseRef.get()?.close() }
                                            }
                                        )
                                        if (resumed == null) {
                                            break
                                        }
                                        currentResponseRef.set(resumed)
                                        currentInput = resumed.body.byteStream()
                                        continue
                                    }
                                    if (isClientDisconnectException(t)) {
                                        clientDisconnected.set(true)
                                        return@withContext
                                    }
                                    gatewayLogger.warn(
                                        "[playbackSessionId={}] Upstream stream read aborted after {} bytes: {}",
                                        playbackSessionId ?: "unknown",
                                        bytesTransferred,
                                        Redactor.redact(t.message ?: t::class.simpleName ?: "IO error")
                                    )
                                    break
                                }

                                if (bytesRead < 0) break
                                if (bytesRead > 0) {
                                    try {
                                        channel.writeFully(buffer, 0, bytesRead)
                                        bytesTransferred += bytesRead
                                        bytesSinceFlush += bytesRead
                                        if (bytesSinceFlush >= FLUSH_INTERVAL_BYTES) {
                                            channel.flush()
                                            bytesSinceFlush = 0
                                        }
                                    } catch (ce: CancellationException) {
                                        clientDisconnected.set(true)
                                        throw ce
                                    } catch (t: Throwable) {
                                        if (isClientDisconnectException(t)) {
                                            clientDisconnected.set(true)
                                            gatewayLogger.debug(
                                                "[playbackSessionId={}] Client disconnected during stream after {} bytes",
                                                playbackSessionId ?: "unknown",
                                                bytesTransferred
                                            )
                                            return@withContext
                                        }
                                        throw t
                                    }
                                }
                            }

                            try {
                                channel.flush()
                            } catch (t: Throwable) {
                                if (!isClientDisconnectException(t)) {
                                    throw t
                                }
                            }
                        }
                    } finally {
                        cancelReg?.dispose()
                        currentHolderRef.get()?.cancel()
                        runCatching { currentResponseRef.get()?.close() }
                    }
                }
            })
        } catch (t: Throwable) {
            if (!writeToEntered) {
                initialHolder.cancel()
                runCatching { response.close() }
            }
            if (isClientDisconnectException(t)) {
                return
            }
            throw t
        }
    }

    private fun attemptRangeReconnect(
        playbackSessionId: String?,
        targetUrl: String,
        headers: Map<String, String>,
        nextOffset: Long,
        requestedEnd: Long?,
        clientDisconnected: AtomicBoolean,
        swapHolder: (ActiveCallHolder) -> Unit
    ): Response? {
        if (clientDisconnected.get()) return null
        val endPart = requestedEnd?.toString() ?: ""
        val rangeValue = "bytes=$nextOffset-$endPart"
        PlaybackRuntimeMetrics.recordGatewayReconnectAttempt()
        val newHolder = ActiveCallHolder()
        swapHolder(newHolder)

        if (clientDisconnected.get()) {
            newHolder.cancel()
            return null
        }

        val req = buildUpstreamRequest(
            targetUrl = targetUrl,
            headers = headers,
            rangeHeader = rangeValue,
            activeHolder = newHolder
        )

        val retryResp = try {
            ssrfValidator.executeWithSsrfGuard(gatewayClient, req)
        } catch (e: Exception) {
            newHolder.cancel()
            PlaybackRuntimeMetrics.recordGatewayReconnectFailure()
            gatewayLogger.warn(
                "[playbackSessionId={}] Range reconnect ({}) failed: {}",
                playbackSessionId ?: "unknown",
                rangeValue,
                Redactor.redact(e.message ?: e::class.simpleName ?: "reconnect error")
            )
            return null
        }

        if (clientDisconnected.get()) {
            newHolder.cancel()
            runCatching { retryResp.close() }
            return null
        }

        val retryContentRange = retryResp.header(HttpHeaders.ContentRange)?.trim()
        val expectedPrefix = "bytes $nextOffset-"
        if (retryResp.code != HttpStatusCode.PartialContent.value ||
            retryContentRange == null ||
            !retryContentRange.startsWith(expectedPrefix, ignoreCase = true)
        ) {
            PlaybackRuntimeMetrics.recordGatewayReconnectFailure()
            gatewayLogger.warn(
                "[playbackSessionId={}] Aborting range reconnect: expected 206 with Content-Range starting with '{}', got HTTP {} (Content-Range='{}')",
                playbackSessionId ?: "unknown",
                expectedPrefix,
                retryResp.code,
                retryContentRange ?: "missing"
            )
            newHolder.cancel()
            runCatching { retryResp.close() }
            return null
        }

        PlaybackRuntimeMetrics.recordGatewayReconnectSuccess()
        return retryResp
    }

    private fun isRecoverableUpstreamException(t: Throwable): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 16) {
            if (cur is SocketTimeoutException ||
                cur is EOFException ||
                cur is ProtocolException
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun parseClientByteRange(rangeHeader: String?): Pair<Long, Long?>? {
        val raw = rangeHeader?.trim() ?: return null
        val match = CLIENT_RANGE_REGEX.matchEntire(raw) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (end != null && end < start) return null
        return start to end
    }

    private fun parseContentRangeHeader(contentRange: String?): Pair<Long, Long>? {
        val raw = contentRange?.trim() ?: return null
        val match = CONTENT_RANGE_REGEX.matchEntire(raw) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        return start to end
    }

    private fun buildUpstreamRequest(
        targetUrl: String,
        headers: Map<String, String>,
        rangeHeader: String?,
        activeHolder: ActiveCallHolder
    ): Request {
        val builder = Request.Builder()
            .url(targetUrl)
            .get()
            .tag(ActiveCallHolder::class.java, activeHolder)
        headers.forEach { (k, v) ->
            if (k.isNotBlank()) builder.header(k, v)
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", "CloudStreamTizen/3.1")
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header(HttpHeaders.Range, rangeHeader)
        }
        return builder.build()
    }

    private fun readBoundedBytes(response: Response, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        response.body.byteStream().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw IOException("HLS playlist exceeds maximum size ($maxBytes bytes)")
                }
                out.write(buffer, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun parseContentTypeOrDefault(raw: String?, fallback: ContentType): ContentType {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { ContentType.parse(raw) }.getOrElse { fallback }
    }

    private fun PlaybackSessionPayload.toHlsLimits(): HlsLimits = HlsLimits(
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        maxBitrateBps = maxBitrateBps,
        supportedCodecs = supportedCodecs
    )

    private class ActiveCallHolder {
        private val ref = AtomicReference<Call?>(null)
        private val cancelled = AtomicBoolean(false)

        fun attach(call: Call) {
            ref.set(call)
            if (cancelled.get()) {
                call.cancel()
            }
        }

        fun cancel() {
            cancelled.set(true)
            ref.get()?.cancel()
        }
    }

    private class UpstreamHttpException(val statusCode: Int, override val message: String) : IOException(message)

    companion object {
        const val STREAM_BUFFER_BYTES = 64 * 1024
        const val FLUSH_INTERVAL_BYTES = 256 * 1024
        const val MAX_RANGE_RECONNECTS = 2
        private const val MAX_PLAYLIST_BYTES = 5 * 1024 * 1024
        private val HLS_CONTENT_TYPE = ContentType.parse("application/vnd.apple.mpegurl")
        private val CLIENT_RANGE_REGEX = Regex("""^bytes=(\d+)-(\d*)$""", RegexOption.IGNORE_CASE)
        private val CONTENT_RANGE_REGEX = Regex("""^bytes\s+(\d+)-(\d+)/(?:\d+|\*)$""", RegexOption.IGNORE_CASE)
        private val gatewayLogger = LoggerFactory.getLogger("StreamGateway")

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .build()
    }
}
