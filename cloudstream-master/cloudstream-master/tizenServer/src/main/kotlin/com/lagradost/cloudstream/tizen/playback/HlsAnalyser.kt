package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.security.CryptoService
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.math.roundToInt

class HlsRejectionException(
    val code: String,
    override val message: String,
    val httpStatus: Int = 422
) : RuntimeException(message)

data class HlsLimits(
    val maxWidth: Int = CodecCompatibility.MAX_WIDTH,
    val maxHeight: Int = CodecCompatibility.MAX_HEIGHT,
    val maxBitrateBps: Long = CodecCompatibility.MAX_BITRATE_BPS,
    val maxFps: Int = CodecCompatibility.MAX_FPS,
    val supportedCodecs: List<String> = emptyList()
)

data class HlsAnalysisResult(
    val rewrittenManifest: String,
    val isMasterPlaylist: Boolean,
    val keptVariants: Int,
    val droppedVariants: Int,
    val selectedVariant: HlsVariantMetadata? = null
)

data class HlsVariantMetadata(
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val fps: Int? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoRange: String? = null,
    val uri: String? = null
)

class HlsAnalyser(
    private val crypto: CryptoService
) {

    fun validate(
        manifestText: String,
        baseUrl: String,
        limits: HlsLimits = HlsLimits()
    ): HlsAnalysisResult {
        return analyseAndRewrite(
            manifestText = manifestText,
            baseUrl = baseUrl,
            sessionToken = "__validate__",
            tokenHash = "__validate__",
            limits = limits
        )
    }

    fun analyseAndRewrite(
        manifestText: String,
        baseUrl: String,
        sessionToken: String,
        tokenHash: String,
        limits: HlsLimits = HlsLimits()
    ): HlsAnalysisResult {
        val normalizedText = manifestText.removePrefix("\uFEFF")
        val baseUri = try {
            URI(baseUrl)
        } catch (e: Exception) {
            throw HlsRejectionException("INVALID_HLS_URL", "Invalid HLS playlist base URL", 422)
        }

        val lines = normalizedText.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val hasExtM3u = lines.any { it.trim().startsWith("#EXTM3U") }
        if (!hasExtM3u && lines.none { it.trim().startsWith("#EXT-X-") || it.trim().startsWith("#EXTINF") }) {
            throw HlsRejectionException("INVALID_HLS_MANIFEST", "Response is not a valid HLS M3U8 playlist")
        }

        val effectiveMaxWidth = limits.maxWidth.coerceIn(1, CodecCompatibility.MAX_WIDTH)
        val effectiveMaxHeight = limits.maxHeight.coerceIn(1, CodecCompatibility.MAX_HEIGHT)
        val effectiveMaxBitrate = limits.maxBitrateBps.coerceIn(1L, CodecCompatibility.MAX_BITRATE_BPS)
        val effectiveMaxFps = limits.maxFps.coerceIn(1, CodecCompatibility.MAX_FPS)

        val output = ArrayList<String>(lines.size)
        var isMaster = false
        var totalVariants = 0
        var keptVariants = 0
        var droppedVariants = 0
        val keptVariantMetadata = mutableListOf<HlsVariantMetadata>()

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                output += line
                i++
                continue
            }

            // 1. Reject LL-HLS tags
            if (isLlHlsTag(trimmed)) {
                throw HlsRejectionException(
                    code = "LL_HLS_UNSUPPORTED",
                    message = "Low-Latency HLS tag '${trimmed.substringBefore(':')}' is unsupported on Tizen 5.5"
                )
            }

            // 2. Validate #EXT-X-KEY and #EXT-X-SESSION-KEY
            if (trimmed.startsWith("#EXT-X-KEY:", ignoreCase = true) ||
                trimmed.startsWith("#EXT-X-SESSION-KEY:", ignoreCase = true)
            ) {
                val rewrittenKeyLine = processKeyTag(
                    line = trimmed,
                    baseUri = baseUri,
                    sessionToken = sessionToken,
                    tokenHash = tokenHash
                )
                output += rewrittenKeyLine
                i++
                continue
            }

            // 3. Handle #EXT-X-MAP:URI="..."
            if (trimmed.startsWith("#EXT-X-MAP:", ignoreCase = true)) {
                val rewrittenMap = rewriteAttributeUri(
                    line = trimmed,
                    baseUri = baseUri,
                    gatewayEndpoint = "/gateway/$sessionToken/hls/map",
                    tokenHash = tokenHash
                )
                output += rewrittenMap
                i++
                continue
            }

            // 4. Handle #EXT-X-MEDIA:... (may contain URI="...")
            if (trimmed.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) {
                val rewrittenMedia = rewriteAttributeUri(
                    line = trimmed,
                    baseUri = baseUri,
                    gatewayEndpoint = "/gateway/$sessionToken/hls/playlist",
                    tokenHash = tokenHash
                )
                output += rewrittenMedia
                i++
                continue
            }

            // 5. Handle #EXT-X-I-FRAME-STREAM-INF:...
            if (trimmed.startsWith("#EXT-X-I-FRAME-STREAM-INF:", ignoreCase = true)) {
                isMaster = true
                val attrs = parseAttributes(trimmed.substringAfter(':'))
                if (isVariantCompatible(attrs, effectiveMaxWidth, effectiveMaxHeight, effectiveMaxBitrate, effectiveMaxFps, limits.supportedCodecs)) {
                    output += rewriteAttributeUri(
                        line = trimmed,
                        baseUri = baseUri,
                        gatewayEndpoint = "/gateway/$sessionToken/hls/playlist",
                        tokenHash = tokenHash
                    )
                }
                i++
                continue
            }

            // 6. Handle #EXT-X-STREAM-INF:... + following variant URI line
            if (trimmed.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                isMaster = true
                totalVariants++
                val attrs = parseAttributes(trimmed.substringAfter(':'))
                val compatible = isVariantCompatible(
                    attrs = attrs,
                    maxWidth = effectiveMaxWidth,
                    maxHeight = effectiveMaxHeight,
                    maxBitrateBps = effectiveMaxBitrate,
                    maxFps = effectiveMaxFps,
                    supportedCodecs = limits.supportedCodecs
                )

                // Locate the next non-blank, non-comment URI line for this variant
                var uriIndex = i + 1
                while (uriIndex < lines.size) {
                    val candidate = lines[uriIndex].trim()
                    if (candidate.isEmpty() || candidate.startsWith("#")) {
                        if (isLlHlsTag(candidate)) {
                            throw HlsRejectionException(
                                code = "LL_HLS_UNSUPPORTED",
                                message = "Low-Latency HLS tag '${candidate.substringBefore(':')}' is unsupported on Tizen 5.5"
                            )
                        }
                        uriIndex++
                    } else {
                        break
                    }
                }

                if (uriIndex >= lines.size) {
                    throw HlsRejectionException("INVALID_HLS_MANIFEST", "Missing variant URI after #EXT-X-STREAM-INF")
                }

                if (compatible) {
                    keptVariants++
                    output += trimmed
                    val resolvedVariantUrl = resolveUri(baseUri, lines[uriIndex].trim())
                    keptVariantMetadata += extractVariantMetadata(attrs, resolvedVariantUrl)
                    val ref = encodeRef(tokenHash, resolvedVariantUrl)
                    output += "/gateway/$sessionToken/hls/playlist?ref=$ref"
                } else {
                    droppedVariants++
                }

                i = uriIndex + 1
                continue
            }

            // 7. Other comment/tag lines
            if (trimmed.startsWith("#")) {
                output += line
                i++
                continue
            }

            // 8. Media segment URI line
            val resolvedSegUrl = resolveUri(baseUri, trimmed)
            val ref = encodeRef(tokenHash, resolvedSegUrl)
            output += "/gateway/$sessionToken/hls/seg?ref=$ref"
            i++
        }

        if (isMaster && totalVariants > 0 && keptVariants == 0) {
            throw HlsRejectionException(
                code = "NO_COMPATIBLE_HLS_VARIANT",
                message = "No compatible HLS variants remain after 20TV_BASIC2 filtering ($droppedVariants rejected)"
            )
        }

        return HlsAnalysisResult(
            rewrittenManifest = output.joinToString("\n"),
            isMasterPlaylist = isMaster,
            keptVariants = keptVariants,
            droppedVariants = droppedVariants,
            selectedVariant = keptVariantMetadata.singleOrNull()
        )
    }

    fun encodeRef(tokenHash: String, targetUrl: String): String {
        return crypto.encryptUrlSafeToken("$tokenHash|$targetUrl")
    }

    fun decryptAndVerifyRef(ref: String, expectedTokenHash: String): String {
        val plaintext = crypto.decryptUrlSafeToken(ref)
        val sepIndex = plaintext.indexOf('|')
        if (sepIndex <= 0 || sepIndex >= plaintext.length - 1) {
            throw SecurityException("Malformed encrypted HLS ref payload")
        }
        val refTokenHash = plaintext.substring(0, sepIndex)
        val targetUrl = plaintext.substring(sepIndex + 1)
        val matches = MessageDigest.isEqual(
            refTokenHash.toByteArray(StandardCharsets.UTF_8),
            expectedTokenHash.toByteArray(StandardCharsets.UTF_8)
        )
        if (!matches) {
            throw SecurityException("HLS ref token does not match active playback session")
        }
        return targetUrl
    }

    private fun isLlHlsTag(trimmedLine: String): Boolean {
        val upper = trimmedLine.uppercase()
        return upper == "#EXT-X-PART" ||
            upper.startsWith("#EXT-X-PART:") ||
            upper == "#EXT-X-PART-INF" ||
            upper.startsWith("#EXT-X-PART-INF:") ||
            upper == "#EXT-X-PRELOAD-HINT" ||
            upper.startsWith("#EXT-X-PRELOAD-HINT:")
    }

    private fun processKeyTag(
        line: String,
        baseUri: URI,
        sessionToken: String,
        tokenHash: String
    ): String {
        val tagPrefix = line.substringBefore(':')
        val attrs = parseAttributes(line.substringAfter(':'))
        val method = attrs["METHOD"]?.trim()?.uppercase()
        val keyFormat = attrs["KEYFORMAT"]?.trim()?.lowercase()

        if (method == "NONE") {
            return line
        }

        if (method != null && method != "AES-128") {
            throw HlsRejectionException(
                code = "UNSUPPORTED_DRM",
                message = "Unsupported HLS encryption method '$method'"
            )
        }

        if (!keyFormat.isNullOrBlank() && keyFormat != "identity") {
            throw HlsRejectionException(
                code = "UNSUPPORTED_DRM",
                message = "Unsupported HLS DRM KEYFORMAT '$keyFormat'"
            )
        }

        val rawUri = attrs["URI"]?.takeIf { it.isNotBlank() }
            ?: throw HlsRejectionException("INVALID_HLS_KEY", "HLS $tagPrefix missing URI")

        val resolvedKeyUrl = resolveUri(baseUri, rawUri)
        val ref = encodeRef(tokenHash, resolvedKeyUrl)
        val gatewayUri = "/gateway/$sessionToken/hls/key?ref=$ref"

        return replaceUriAttribute(line, gatewayUri)
    }

    private fun rewriteAttributeUri(
        line: String,
        baseUri: URI,
        gatewayEndpoint: String,
        tokenHash: String
    ): String {
        val attrs = parseAttributes(line.substringAfter(':'))
        val rawUri = attrs["URI"]?.takeIf { it.isNotBlank() } ?: return line
        val resolved = resolveUri(baseUri, rawUri)
        val ref = encodeRef(tokenHash, resolved)
        return replaceUriAttribute(line, "$gatewayEndpoint?ref=$ref")
    }

    private fun replaceUriAttribute(line: String, replacementUri: String): String {
        val match = URI_ATTR_REGEX.find(line) ?: return line
        val replacement = """${match.groupValues[1]}${match.groupValues[2]}"$replacementUri""""
        return line.replaceRange(match.range, replacement)
    }

    private fun isVariantCompatible(
        attrs: Map<String, String>,
        maxWidth: Int,
        maxHeight: Int,
        maxBitrateBps: Long,
        maxFps: Int,
        supportedCodecs: List<String>
    ): Boolean {
        val resolution = attrs["RESOLUTION"]
        if (!resolution.isNullOrBlank()) {
            val parts = resolution.lowercase().split('x')
            if (parts.size == 2) {
                val width = parts[0].trim().toIntOrNull()
                val height = parts[1].trim().toIntOrNull()
                if (width != null && width > maxWidth) return false
                if (height != null && height > maxHeight) return false
            }
        }

        val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull()
            ?: attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
        if (bandwidth != null && bandwidth > maxBitrateBps) {
            return false
        }

        val frameRate = attrs["FRAME-RATE"]?.toDoubleOrNull()
        if (frameRate != null && frameRate > maxFps.toDouble()) {
            return false
        }

        val videoRange = attrs["VIDEO-RANGE"]
        if (!CodecCompatibility.isVideoRangeSupported(videoRange)) {
            return false
        }

        val codecsAttr = attrs["CODECS"]
        if (!codecsAttr.isNullOrBlank()) {
            val codecTokens = codecsAttr.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            for (codec in codecTokens) {
                if (!isHlsCodecTokenSupported(codec, supportedCodecs)) {
                    return false
                }
            }
        }

        return true
    }

    private fun isHlsCodecTokenSupported(codec: String, requestedVideoCodecs: List<String>): Boolean {
        val lower = codec.trim().lowercase()
        val base = lower.substringBefore('.')

        // Subtitle / caption codecs inside CODECS attribute are harmless
        if (base in SUBTITLE_CODECS) {
            return true
        }

        if (isAudioCodecToken(base)) {
            return CodecCompatibility.isAudioCodecSupported(lower)
        }

        return CodecCompatibility.isVideoCodecSupported(lower, requestedVideoCodecs)
    }

    private fun isAudioCodecToken(base: String): Boolean {
        return base == "mp4a" ||
            base == "aac" ||
            base == "he-aac" ||
            base == "heaac" ||
            base == "ac3" ||
            base == "ac-3" ||
            base == "eac3" ||
            base == "ec-3" ||
            base == "ac4" ||
            base == "ac-4" ||
            base == "mp3" ||
            base == "mp2" ||
            base == "opus" ||
            base == "lpcm" ||
            base.startsWith("pcm") ||
            base.startsWith("dts") ||
            base == "dca" ||
            base.startsWith("truehd") ||
            base == "true-hd" ||
            base == "mlp"
    }

    private fun resolveUri(baseUri: URI, rawRef: String): String {
        val resolved = try {
            baseUri.resolve(rawRef)
        } catch (e: Exception) {
            throw HlsRejectionException("INVALID_HLS_URI", "Malformed URI reference in HLS playlist", 422)
        }
        val scheme = resolved.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw HlsRejectionException("INVALID_HLS_URI", "Unsupported HLS URI scheme '${scheme ?: "none"}'", 422)
        }
        return resolved.toString()
    }

    private fun extractVariantMetadata(attrs: Map<String, String>, resolvedVariantUrl: String): HlsVariantMetadata {
        val resolution = attrs["RESOLUTION"]
        var width: Int? = null
        var height: Int? = null
        if (!resolution.isNullOrBlank()) {
            val parts = resolution.lowercase().split('x')
            if (parts.size == 2) {
                width = parts[0].trim().toIntOrNull()
                height = parts[1].trim().toIntOrNull()
            }
        }

        val bitrateBps = attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
            ?: attrs["BANDWIDTH"]?.toLongOrNull()
        val fps = attrs["FRAME-RATE"]?.toDoubleOrNull()?.roundToInt()
        val codecs = parseVariantCodecs(attrs["CODECS"])

        return HlsVariantMetadata(
            width = width,
            height = height,
            bitrateBps = bitrateBps,
            fps = fps,
            videoCodec = codecs.first,
            audioCodec = codecs.second,
            videoRange = attrs["VIDEO-RANGE"]?.takeIf { it.isNotBlank() },
            uri = resolvedVariantUrl
        )
    }

    private fun parseVariantCodecs(codecsAttr: String?): Pair<String?, String?> {
        if (codecsAttr.isNullOrBlank()) {
            return null to null
        }

        var videoCodec: String? = null
        var audioCodec: String? = null
        for (codec in codecsAttr.split(',')) {
            val normalized = codec.trim().lowercase()
            if (normalized.isEmpty()) {
                continue
            }
            val base = normalized.substringBefore('.')
            when {
                base in SUBTITLE_CODECS -> continue
                isAudioCodecToken(base) && audioCodec == null -> audioCodec = normalized
                !isAudioCodecToken(base) && videoCodec == null -> videoCodec = normalized
            }
        }
        return videoCodec to audioCodec
    }

    internal fun parseAttributes(attrList: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var idx = 0
        val len = attrList.length
        while (idx < len) {
            while (idx < len && (attrList[idx] == ',' || attrList[idx].isWhitespace())) {
                idx++
            }
            if (idx >= len) break
            val eqIdx = attrList.indexOf('=', idx)
            if (eqIdx < 0) break
            val key = attrList.substring(idx, eqIdx).trim().uppercase()
            var valStart = eqIdx + 1
            while (valStart < len && attrList[valStart].isWhitespace()) {
                valStart++
            }
            if (valStart >= len) {
                result[key] = ""
                break
            }
            val value: String
            if (attrList[valStart] == '"') {
                val closeQuote = attrList.indexOf('"', valStart + 1)
                if (closeQuote < 0) {
                    value = attrList.substring(valStart + 1)
                    idx = len
                } else {
                    value = attrList.substring(valStart + 1, closeQuote)
                    idx = closeQuote + 1
                }
            } else {
                val comma = attrList.indexOf(',', valStart)
                if (comma < 0) {
                    value = attrList.substring(valStart).trim()
                    idx = len
                } else {
                    value = attrList.substring(valStart, comma).trim()
                    idx = comma + 1
                }
            }
            result[key] = value
        }
        return result
    }

    companion object {
        private val URI_ATTR_REGEX = Regex("""(^|[:,]|\s)(URI\s*=\s*)"([^"]*)"""", RegexOption.IGNORE_CASE)
        private val SUBTITLE_CODECS = setOf("wvtt", "stpp", "tx3g", "cea608", "cea708")
    }
}
