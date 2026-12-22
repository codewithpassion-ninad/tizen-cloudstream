package com.lagradost.cloudstream.tizen

import com.lagradost.cloudstream.tizen.api.ErrorResponse
import com.lagradost.cloudstream.tizen.catalog.ContentMatcher
import com.lagradost.cloudstream.tizen.catalog.TmdbClient
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.DatabaseManager
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.ArtworkCache
import com.lagradost.cloudstream.tizen.playback.FfmpegProcessor
import com.lagradost.cloudstream.tizen.playback.HlsAnalyser
import com.lagradost.cloudstream.tizen.playback.HlsRejectionException
import com.lagradost.cloudstream.tizen.playback.StreamGateway
import com.lagradost.cloudstream.tizen.playback.SubtitleNormalizer
import com.lagradost.cloudstream.tizen.playback.isClientDisconnectException
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.routes.adminRoutes
import com.lagradost.cloudstream.tizen.routes.discoveryAndPlaybackRoutes
import com.lagradost.cloudstream.tizen.routes.healthAndStateRoutes
import com.lagradost.cloudstream.tizen.routes.v4Routes
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.HttpRequestLifecycle
import io.ktor.server.http.content.staticFiles
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import java.io.File
import java.net.Inet4Address
import java.net.URI
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.TimeUnit

private val serverLogger = LoggerFactory.getLogger("TizenHubServer")
private val requestIdKey = AttributeKey<String>("requestId")

data class TizenHubServices(
    val config: ServerConfig,
    val crypto: CryptoService,
    val db: DatabaseManager,
    val repositories: Repositories,
    val providerManager: ProviderManager,
    val hlsAnalyser: HlsAnalyser,
    val subtitleNormalizer: SubtitleNormalizer,
    val artworkCache: ArtworkCache,
    val streamGateway: StreamGateway,
    val tmdbClient: TmdbClient,
    val contentMatcher: ContentMatcher,
    val ffmpegProcessor: FfmpegProcessor = FfmpegProcessor()
)

fun createTizenHubServices(
    config: ServerConfig,
    okHttpClient: OkHttpClient? = null,
    ssrfValidator: SsrfValidator? = null,
    ffmpegProcessor: FfmpegProcessor = FfmpegProcessor(),
    gatewayOkHttpClient: OkHttpClient = okHttpClient ?: defaultGatewayHttpClient()
): TizenHubServices {
    config.ensureDirectories()
    val crypto = CryptoService(config)
    val db = DatabaseManager(config)
    db.initialize(crypto)
    val repositories = Repositories(db, crypto, config)
    repositories.profiles.ensureDefaultProfile()

    val serviceOkHttpClient = okHttpClient ?: ProviderManager.defaultProviderOkHttpClient()

    val providerManager = ProviderManager(
        config = config,
        repositories = repositories,
        ssrfValidator = ssrfValidator,
        okHttpClient = serviceOkHttpClient
    )
    val effectiveValidator = providerManager.ssrfValidator
    val hlsAnalyser = HlsAnalyser(crypto)
    val subtitleNormalizer = SubtitleNormalizer(
        okHttpClient = serviceOkHttpClient,
        ssrfValidator = effectiveValidator
    )
    val artworkCache = ArtworkCache(
        config = config,
        crypto = crypto,
        ssrfValidator = effectiveValidator,
        okHttpClient = serviceOkHttpClient
    )
    val streamGateway = StreamGateway(
        repositories = repositories,
        hlsAnalyser = hlsAnalyser,
        ssrfValidator = effectiveValidator,
        okHttpClient = gatewayOkHttpClient,
        ffmpegProcessor = ffmpegProcessor
    )
    val tmdbClient = TmdbClient(
        config = config,
        repositories = repositories,
        artworkCache = artworkCache,
        okHttpClient = serviceOkHttpClient,
        ssrfValidator = effectiveValidator
    )
    val contentMatcher = ContentMatcher(
        config = config,
        repositories = repositories,
        providerManager = providerManager,
        tmdbClient = tmdbClient,
        artworkCache = artworkCache
    )

    return TizenHubServices(
        config = config,
        crypto = crypto,
        db = db,
        repositories = repositories,
        providerManager = providerManager,
        hlsAnalyser = hlsAnalyser,
        subtitleNormalizer = subtitleNormalizer,
        artworkCache = artworkCache,
        streamGateway = streamGateway,
        tmdbClient = tmdbClient,
        contentMatcher = contentMatcher,
        ffmpegProcessor = ffmpegProcessor
    )
}

fun main(args: Array<String>) {
    val config = ServerConfig.fromEnv(args)
    val services = createTizenHubServices(config)

    println("==========================================")
    println(" CloudStream Universal Entertainment Hub v${config.serverVersion}")
    println(" Local URL : http://localhost:${config.port}")
    getLanIps().forEach { ip ->
        println(" LAN URL   : http://$ip:${config.port}  (Use this on your Samsung TV)")
    }
    println(" Admin UI  : http://localhost:${config.port}/admin")
    println(" Data Dir  : ${config.dataDir.absolutePath}")
    println("==========================================")

    embeddedServer(
        Netty,
        configure = {
            connector {
                host = "0.0.0.0"
                port = config.port
            }
            responseWriteTimeoutSeconds = 0
            requestReadTimeoutSeconds = 0
            tcpKeepAlive = true
        }
    ) {
        configureTizenHubModule(services = services, installStaticFiles = true)
    }.start(wait = true)
}

fun Application.configureTizenHubModule(
    services: TizenHubServices,
    installStaticFiles: Boolean = true,
    gatewayOkHttpClient: OkHttpClient = defaultGatewayHttpClient()
) {
    install(HttpRequestLifecycle) {
        cancelCallOnClose = true
    }

    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            ignoreUnknownKeys = true
            encodeDefaults = true
        })
    }

    val trustedCorsOrigins = services.config.trustedCorsOrigins.mapNotNull(::parseTrustedCorsOrigin)
    if (trustedCorsOrigins.isNotEmpty()) {
        install(CORS) {
            trustedCorsOrigins.forEach { origin ->
                allowHost(origin.hostWithPort, schemes = listOf(origin.scheme))
            }
            allowNonSimpleContentTypes = true
            allowMethod(HttpMethod.Get)
            allowMethod(HttpMethod.Post)
            allowMethod(HttpMethod.Delete)
            allowMethod(HttpMethod.Options)
            allowHeader(HttpHeaders.ContentType)
            allowHeader(HttpHeaders.Authorization)
            allowHeader(HttpHeaders.Range)
            allowHeader("X-Admin-Secret")
            exposeHeader(HttpHeaders.ContentRange)
            exposeHeader(HttpHeaders.AcceptRanges)
            exposeHeader(HttpHeaders.ContentLength)
        }
    }

    install(StatusPages) {
        exception<IllegalArgumentException> { call, cause ->
            if (!call.response.isCommitted) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse(Redactor.redact(cause.message ?: "Bad request"), "BAD_REQUEST")
                )
            }
        }
        exception<NoSuchElementException> { call, cause ->
            if (!call.response.isCommitted) {
                call.respond(
                    HttpStatusCode.NotFound,
                    ErrorResponse(Redactor.redact(cause.message ?: "Resource not found"), "NOT_FOUND")
                )
            }
        }
        exception<SsrfException> { call, cause ->
            if (!call.response.isCommitted) {
                call.respond(
                    HttpStatusCode.Forbidden,
                    ErrorResponse(Redactor.redact(cause.message ?: "Blocked upstream URL"), "SSRF_BLOCKED")
                )
            }
        }
        exception<HlsRejectionException> { call, cause ->
            if (!call.response.isCommitted) {
                call.respond(
                    HttpStatusCode.fromValue(cause.httpStatus),
                    ErrorResponse(cause.message, cause.code)
                )
            }
        }
        exception<Throwable> { call, cause ->
            if (cause is CancellationException) throw cause
            if (isClientDisconnectException(cause)) {
                serverLogger.debug("Client disconnected during response on {}", redactRequestPath(call.request.path()))
                return@exception
            }
            if (call.response.isCommitted) {
                serverLogger.warn(
                    "Ignoring post-commit exception on {}: {}",
                    redactRequestPath(call.request.path()),
                    Redactor.redact(cause.message ?: cause::class.simpleName ?: "Unknown error")
                )
                return@exception
            }
            val safeMessage = Redactor.redact(cause.message ?: cause::class.simpleName ?: "Unknown error")
            serverLogger.error("Unhandled request error on {}: {}", redactRequestPath(call.request.path()), safeMessage)
            call.respond(
                HttpStatusCode.InternalServerError,
                ErrorResponse("Internal server error", "INTERNAL_ERROR")
            )
        }
    }

    intercept(ApplicationCallPipeline.Monitoring) {
        val requestId = call.requestId()
        call.response.header("X-Request-Id", requestId)
        val startMs = System.currentTimeMillis()
        try {
            proceed()
        } finally {
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            val method = call.request.httpMethod.value
            val path = redactRequestPath(call.request.path())
            val status = call.response.status()?.value ?: 0
            serverLogger.info("[{}] {} {} -> {} ({}ms)", requestId, method, path, status, elapsedMs)
        }
    }

    routing {
        healthAndStateRoutes(
            config = services.config,
            repositories = services.repositories,
            providerBridge = services.providerManager
        )
        adminRoutes(
            config = services.config,
            repositories = services.repositories,
            providerBridge = services.providerManager,
            artworkCache = services.artworkCache,
            providerManager = services.providerManager
        )
        discoveryAndPlaybackRoutes(
            config = services.config,
            repositories = services.repositories,
            providerManager = services.providerManager,
            artworkCache = services.artworkCache,
            hlsAnalyser = services.hlsAnalyser,
            subtitleNormalizer = services.subtitleNormalizer,
            streamGateway = services.streamGateway,
            ssrfValidator = services.providerManager.ssrfValidator,
            okHttpClient = gatewayOkHttpClient,
            ffmpegProcessor = services.ffmpegProcessor
        )
        v4Routes(
            config = services.config,
            repositories = services.repositories,
            providerManager = services.providerManager,
            providerBridge = services.providerManager,
            tmdbClient = services.tmdbClient,
            contentMatcher = services.contentMatcher,
            artworkCache = services.artworkCache,
            hlsAnalyser = services.hlsAnalyser,
            ssrfValidator = services.providerManager.ssrfValidator,
            okHttpClient = gatewayOkHttpClient,
            ffmpegProcessor = services.ffmpegProcessor
        )

        // Explicitly disable legacy unsafe SSRF / raw-URL routes
        val legacyGoneResponse = ErrorResponse(
            error = "Legacy route removed; use /api/v2/* and /gateway/*",
            code = "LEGACY_ROUTE_REMOVED"
        )
        get("/api/proxy") {
            call.respond(HttpStatusCode.Gone, legacyGoneResponse)
        }
        get("/api/image") {
            call.respond(HttpStatusCode.Gone, legacyGoneResponse)
        }
        get("/api/links") {
            call.respond(HttpStatusCode.Gone, legacyGoneResponse)
        }

        if (installStaticFiles) {
            val webDir = listOf(
                File("../tizen-app/dist"),
                File("tizen-app/dist"),
                File("../tizen-app"),
                File("tizen-app")
            ).firstOrNull { it.exists() && it.isDirectory }
            if (webDir != null) {
                staticFiles("/", webDir)
            }
        }
    }
}

private data class TrustedCorsOrigin(
    val scheme: String,
    val hostWithPort: String
)

private fun parseTrustedCorsOrigin(raw: String): TrustedCorsOrigin? {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host ?: return null
    val hostWithPort = if (uri.port > 0) "$host:${uri.port}" else host
    return TrustedCorsOrigin(scheme = scheme, hostWithPort = hostWithPort)
}

fun defaultGatewayHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .callTimeout(0, TimeUnit.MILLISECONDS)
    .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
    .retryOnConnectionFailure(true)
    .build()

private val GATEWAY_TOKEN_PATH_REGEX = Regex("""^(/gateway/)([^/]+)(/.*)?$""")
private val SUBTITLE_TOKEN_PATH_REGEX = Regex("""^(/api/v2/subtitles/)([^/]+)(/.*)?$""")

internal fun redactRequestPath(rawPath: String): String {
    var safe = Redactor.redact(rawPath)
    safe = GATEWAY_TOKEN_PATH_REGEX.replace(safe) { m ->
        "${m.groupValues[1]}[REDACTED_TOKEN]${m.groupValues[3]}"
    }
    safe = SUBTITLE_TOKEN_PATH_REGEX.replace(safe) { m ->
        "${m.groupValues[1]}[REDACTED_TOKEN]${m.groupValues[3]}"
    }
    return safe
}

private fun getLanIps(): List<String> {
    return runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress }
    }.getOrDefault(emptyList())
}

fun io.ktor.server.application.ApplicationCall.requestId(): String {
    if (attributes.contains(requestIdKey)) {
        return attributes[requestIdKey]
    }
    val generated = UUID.randomUUID().toString().take(8)
    attributes.put(requestIdKey, generated)
    return generated
}
