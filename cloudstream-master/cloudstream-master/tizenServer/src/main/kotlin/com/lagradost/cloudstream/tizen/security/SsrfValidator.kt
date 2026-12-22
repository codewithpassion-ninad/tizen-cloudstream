package com.lagradost.cloudstream.tizen.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resumeWithException

class SsrfException(message: String, cause: Throwable? = null) : SecurityException(message, cause)

class SsrfValidator(
    private val dnsLookup: (String) -> List<InetAddress> = { host ->
        InetAddress.getAllByName(host).toList()
    },
    private val allowlistedLocalHosts: () -> Set<String> = { emptySet() }
) {
    fun validate(url: String): URI {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            throw SsrfException("URL must not be blank")
        }

        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            throw SsrfException("Malformed URL", e)
        }

        val httpUrl = trimmed.toHttpUrlOrNull()

        val scheme = uri.scheme?.lowercase() ?: httpUrl?.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw SsrfException("Unsupported URL scheme: ${scheme ?: "none"}")
        }

        val authority = trimmed.substringAfter("://", "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.contains('@') ||
            uri.rawUserInfo != null ||
            uri.userInfo != null ||
            (httpUrl != null && (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()))
        ) {
            throw SsrfException("URL userinfo is not allowed")
        }

        val rawHost = uri.host?.takeIf { it.isNotBlank() }
            ?: httpUrl?.host?.takeIf { it.isNotBlank() }
            ?: throw SsrfException("URL host is missing")

        val normalizedHost = normalizeHost(rawHost)
        val allowlisted = allowlistedLocalHosts()
            .map(::normalizeHost)
            .filter { it.isNotBlank() }
            .toSet()

        val resolvedAddresses = try {
            dnsLookup(normalizedHost)
        } catch (e: Exception) {
            throw SsrfException("DNS lookup failed for host '$normalizedHost'", e)
        }

        if (resolvedAddresses.isEmpty()) {
            throw SsrfException("DNS lookup returned no addresses for host '$normalizedHost'")
        }

        val isAllowlistedLocal = normalizedHost in allowlisted
        for (address in resolvedAddresses) {
            validateAddress(address, normalizedHost, isAllowlistedLocal)
        }

        return uri
    }

    fun executeWithSsrfGuard(
        client: OkHttpClient,
        request: Request,
        maxRedirects: Int = DEFAULT_MAX_REDIRECTS
    ): Response {
        require(maxRedirects >= 0) { "maxRedirects must be >= 0" }
        val safeClient = buildSafeClient(client)

        var currentRequest = request
        var redirectCount = 0

        while (true) {
            val currentUrl = currentRequest.url.toString()
            validate(currentUrl)

            val response = safeClient.newCall(currentRequest).execute()
            if (response.code !in REDIRECT_STATUS_CODES) {
                return response
            }

            val statusCode = response.code
            val location = response.header("Location")
            response.close()

            currentRequest = buildRedirectRequest(
                currentRequest = currentRequest,
                statusCode = statusCode,
                location = location,
                redirectCount = redirectCount,
                maxRedirects = maxRedirects
            )
            redirectCount++
        }
    }

    suspend fun executeWithSsrfGuardSuspend(
        client: OkHttpClient,
        request: Request,
        maxRedirects: Int = DEFAULT_MAX_REDIRECTS
    ): Response {
        require(maxRedirects >= 0) { "maxRedirects must be >= 0" }
        val safeClient = buildSafeClient(client)

        var currentRequest = request
        var redirectCount = 0

        while (true) {
            val currentUrl = currentRequest.url.toString()
            validate(currentUrl)

            val response = awaitCall(safeClient.newCall(currentRequest))
            if (response.code !in REDIRECT_STATUS_CODES) {
                return response
            }

            val statusCode = response.code
            val location = response.header("Location")
            response.close()

            currentRequest = buildRedirectRequest(
                currentRequest = currentRequest,
                statusCode = statusCode,
                location = location,
                redirectCount = redirectCount,
                maxRedirects = maxRedirects
            )
            redirectCount++
        }
    }

    private suspend fun awaitCall(call: Call): Response = suspendCancellableCoroutine { cont ->
        val responseRef = AtomicReference<Response?>(null)
        cont.invokeOnCancellation {
            call.cancel()
            responseRef.getAndSet(null)?.let { runCatching { it.close() } }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                responseRef.set(response)
                if (!cont.isActive) {
                    responseRef.getAndSet(null)?.let { runCatching { it.close() } }
                    return
                }
                cont.resume(response) { _, res, _ ->
                    responseRef.compareAndSet(res, null)
                    runCatching { res.close() }
                }
                responseRef.compareAndSet(response, null)
            }
        })
    }

    private fun buildSafeClient(client: OkHttpClient): OkHttpClient {
        return client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val normalized = normalizeHost(hostname)
                    val allowlisted = allowlistedLocalHosts()
                        .map(::normalizeHost)
                        .filter { it.isNotBlank() }
                        .toSet()
                    val addrs = try {
                        dnsLookup(normalized)
                    } catch (e: Exception) {
                        throw SsrfException("DNS lookup failed for host '$normalized'", e)
                    }
                    if (addrs.isEmpty()) {
                        throw SsrfException("DNS lookup returned no addresses for host '$normalized'")
                    }
                    val isAllowlisted = normalized in allowlisted
                    addrs.forEach { validateAddress(it, normalized, isAllowlisted) }
                    return addrs
                }
            })
            .build()
    }

    private fun buildRedirectRequest(
        currentRequest: Request,
        statusCode: Int,
        location: String?,
        redirectCount: Int,
        maxRedirects: Int
    ): Request {
        if (location.isNullOrBlank()) {
            throw SsrfException("Redirect response ($statusCode) missing Location header")
        }

        if (redirectCount >= maxRedirects) {
            throw SsrfException("Exceeded maximum redirect hops ($maxRedirects)")
        }

        val nextUrl = currentRequest.url.resolve(location)
            ?: throw SsrfException("Malformed redirect Location '$location'")

        validate(nextUrl.toString())

        val hostChanged = !nextUrl.host.equals(currentRequest.url.host, ignoreCase = true)
        val schemeDowngraded = currentRequest.url.isHttps && !nextUrl.isHttps
        val builder = currentRequest.newBuilder().url(nextUrl)

        if (hostChanged || schemeDowngraded) {
            for (headerName in SENSITIVE_CROSS_HOST_HEADERS) {
                builder.removeHeader(headerName)
            }
        }

        if (statusCode == 303 || ((statusCode == 301 || statusCode == 302) &&
                currentRequest.method.equals("POST", ignoreCase = true))
        ) {
            builder.method("GET", null)
        }

        return builder.build()
    }

    private fun validateAddress(
        address: InetAddress,
        host: String,
        isAllowlistedLocal: Boolean
    ) {
        val unwrapped = unwrapIpv4MappedIfPresent(address)
        if (unwrapped != null) {
            validateAddress(unwrapped, host, isAllowlistedLocal)
            return
        }

        // Always block regardless of allowlist
        if (isAlwaysBlocked(address)) {
            throw SsrfException("Blocked forbidden IP address ${address.hostAddress} for host '$host'")
        }

        if (!isAllowlistedLocal && isPrivateOrLocal(address)) {
            throw SsrfException("Blocked private/local IP address ${address.hostAddress} for non-allowlisted host '$host'")
        }
    }

    private fun unwrapIpv4MappedIfPresent(address: InetAddress): InetAddress? {
        if (address !is Inet6Address) return null
        val bytes = address.address
        if (bytes.size != 16) return null

        // ::ffff:0:0/96 (IPv4-mapped IPv6)
        val isIpv4Mapped = (0..9).all { bytes[it] == 0.toByte() } &&
            bytes[10] == 0xFF.toByte() &&
            bytes[11] == 0xFF.toByte()
        if (isIpv4Mapped) {
            return InetAddress.getByAddress(bytes.copyOfRange(12, 16))
        }

        // ::/96 deprecated IPv4-compatible IPv6 (excluding :: and ::1)
        val isAllZeroPrefix = (0..11).all { bytes[it] == 0.toByte() }
        val isUnspecifiedOrLoopback = (12..14).all { bytes[it] == 0.toByte() } &&
            (bytes[15] == 0.toByte() || bytes[15] == 1.toByte())
        if (isAllZeroPrefix && !isUnspecifiedOrLoopback) {
            return InetAddress.getByAddress(bytes.copyOfRange(12, 16))
        }

        return null
    }

    private fun isAlwaysBlocked(address: InetAddress): Boolean {
        if (address.isLoopbackAddress ||
            address.isAnyLocalAddress ||
            address.isLinkLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }

        val bytes = address.address
        return when (address) {
            is Inet4Address -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                // 0.0.0.0/8 ("this" network / unspecified)
                if (b0 == 0) return true
                // 127.0.0.0/8 (loopback)
                if (b0 == 127) return true
                // 169.254.0.0/16 (link-local & cloud metadata 169.254.169.254)
                if (b0 == 169 && b1 == 254) return true
                // 224.0.0.0/4 (multicast) and 240.0.0.0/4 (reserved/broadcast)
                if (b0 >= 224) return true
                false
            }
            is Inet6Address -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                // fe80::/10 link-local
                if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
                // ff00::/8 multicast
                if (b0 == 0xFF) return true
                // AWS EC2 IPv6 metadata fd00:ec2::254 (and fd00:ec2::/32 metadata range)
                if (b0 == 0xFD && b1 == 0x00 &&
                    (bytes[2].toInt() and 0xFF) == 0x0E &&
                    (bytes[3].toInt() and 0xFF) == 0xC2
                ) {
                    return true
                }
                false
            }
            else -> true
        }
    }

    private fun isPrivateOrLocal(address: InetAddress): Boolean {
        if (address.isSiteLocalAddress) return true
        val bytes = address.address
        return when (address) {
            is Inet4Address -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                // 10.0.0.0/8 (RFC 1918)
                if (b0 == 10) return true
                // 172.16.0.0/12 (RFC 1918)
                if (b0 == 172 && b1 in 16..31) return true
                // 192.168.0.0/16 (RFC 1918)
                if (b0 == 192 && b1 == 168) return true
                // 100.64.0.0/10 (CGNAT / Shared Address Space RFC 6598)
                if (b0 == 100 && b1 in 64..127) return true
                false
            }
            is Inet6Address -> {
                val b0 = bytes[0].toInt() and 0xFF
                // fc00::/7 (IPv6 Unique Local Addresses)
                (b0 and 0xFE) == 0xFC
            }
            else -> true
        }
    }

    companion object {
        const val DEFAULT_MAX_REDIRECTS = 5
        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
        private val SENSITIVE_CROSS_HOST_HEADERS = listOf(
            "Authorization",
            "Cookie",
            "X-Emby-Token",
            "X-MediaBrowser-Token",
            "Proxy-Authorization"
        )

        fun normalizeHost(host: String): String {
            return host.trim()
                .removePrefix("[")
                .removeSuffix("]")
                .trimEnd('.')
                .lowercase()
        }
    }
}

internal suspend fun Response.readTextCancellable(): String = withContext(Dispatchers.IO) {
    val handle = coroutineContext[Job]?.invokeOnCompletion { cause ->
        if (cause != null) runCatching { close() }
    }
    try {
        use { resp ->
            coroutineContext.ensureActive()
            resp.body.string()
        }
    } catch (ioe: IOException) {
        coroutineContext.ensureActive()
        throw ioe
    } finally {
        handle?.dispose()
    }
}

internal suspend fun Response.readBytesCancellable(maxBytes: Int = 50 * 1024 * 1024): ByteArray = withContext(Dispatchers.IO) {
    val handle = coroutineContext[Job]?.invokeOnCompletion { cause ->
        if (cause != null) runCatching { close() }
    }
    try {
        use { resp ->
            coroutineContext.ensureActive()
            val buf = ByteArray(16 * 1024)
            val out = ByteArrayOutputStream()
            var total = 0
            resp.body.byteStream().use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) {
                        throw IOException("Response body exceeded maximum allowed size ($maxBytes bytes)")
                    }
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        }
    } catch (ioe: IOException) {
        coroutineContext.ensureActive()
        throw ioe
    } finally {
        handle?.dispose()
    }
}
