package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.security.CryptoService
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

@Serializable
data class ArtworkMetadata(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

data class CachedArtwork(
    val bytes: ByteArray,
    val contentType: String
)

data class ArtworkCacheStats(
    val totalFiles: Int,
    val metadataFiles: Int,
    val imageFiles: Int,
    val totalBytes: Long,
    val maxBytes: Long
)

data class ArtworkCacheClearResult(
    val deletedFiles: Int,
    val deletedBytes: Long,
    val remainingFiles: Int,
    val remainingBytes: Long
)

class ArtworkValidationException(message: String) : IllegalArgumentException(message)

class ArtworkCache(
    private val config: ServerConfig,
    private val crypto: CryptoService,
    private val ssrfValidator: SsrfValidator = SsrfValidator(),
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val metaDir = File(config.artworkCacheDir, "meta").apply { mkdirs() }
    private val imgDir = File(config.artworkCacheDir, "img").apply { mkdirs() }
    private val writeLock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun registerArtwork(url: String?, headers: Map<String, String> = emptyMap()): String? {
        val trimmed = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }

        val canonicalKey = buildCanonicalKey(trimmed, headers)
        val token = crypto.sha256Hex(canonicalKey)
        val metaFile = File(metaDir, "$token.enc")

        if (!metaFile.exists()) {
            val payload = json.encodeToString(ArtworkMetadata(url = trimmed, headers = headers))
            val encrypted = crypto.encrypt(payload)
            writeTextAtomic(metaFile, encrypted)
        }

        return token
    }

    fun resolveMetadata(token: String): ArtworkMetadata? {
        val normalized = token.trim().lowercase()
        if (!TOKEN_HEX_REGEX.matches(normalized)) return null
        val metaFile = File(metaDir, "$normalized.enc")
        if (!metaFile.exists() || !metaFile.isFile) return null
        val encrypted = metaFile.readText(StandardCharsets.UTF_8)
        val decrypted = crypto.decrypt(encrypted)
        return json.decodeFromString<ArtworkMetadata>(decrypted)
    }

    suspend fun getArtwork(token: String, requestedWidth: Int? = null): CachedArtwork? = withContext(Dispatchers.IO) {
        val normalized = token.trim().lowercase()
        val metadata = resolveMetadata(normalized) ?: return@withContext null

        val targetWidth = requestedWidth?.takeIf { it > 0 }?.coerceIn(MIN_WIDTH, MAX_WIDTH)
        if (targetWidth != null) {
            val resizedFile = File(imgDir, "${normalized}_w${targetWidth}")
            readCachedFile(resizedFile)?.let { bytes ->
                return@withContext CachedArtwork(bytes, sniffImageContentType(bytes))
            }
        }

        val origFile = File(imgDir, "${normalized}_orig")
        val originalBytes = readCachedFile(origFile) ?: run {
            val downloaded = fetchUpstreamImage(metadata)
            writeBytesWithLru(origFile, downloaded.bytes)
            downloaded.bytes
        }

        val originalContentType = sniffImageContentType(originalBytes)
        if (targetWidth == null) {
            return@withContext CachedArtwork(originalBytes, originalContentType)
        }

        val resized = tryResizeImage(originalBytes, targetWidth)
        if (resized == null) {
            // Graceful passthrough (e.g., WebP where ImageIO.read returns null, or image already <= targetWidth)
            return@withContext CachedArtwork(originalBytes, originalContentType)
        }

        val resizedFile = File(imgDir, "${normalized}_w${targetWidth}")
        writeBytesWithLru(resizedFile, resized.bytes)
        resized
    }

    fun stats(): ArtworkCacheStats = synchronized(writeLock) {
        val metaFiles = metaDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: emptyList()
        val imageFiles = imgDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: emptyList()
        val totalBytes = metaFiles.sumOf { it.length() } + imageFiles.sumOf { it.length() }
        ArtworkCacheStats(
            totalFiles = metaFiles.size + imageFiles.size,
            metadataFiles = metaFiles.size,
            imageFiles = imageFiles.size,
            totalBytes = totalBytes,
            maxBytes = config.artworkCacheMaxBytes.coerceAtLeast(0L)
        )
    }

    fun clear(): ArtworkCacheClearResult = synchronized(writeLock) {
        val before = stats()
        val files = (metaDir.listFiles()?.toList().orEmpty() + imgDir.listFiles()?.toList().orEmpty())
            .filter { it.isFile }
        files.forEach { runCatching { it.delete() } }
        val after = stats()
        ArtworkCacheClearResult(
            deletedFiles = (before.totalFiles - after.totalFiles).coerceAtLeast(0),
            deletedBytes = (before.totalBytes - after.totalBytes).coerceAtLeast(0L),
            remainingFiles = after.totalFiles,
            remainingBytes = after.totalBytes
        )
    }

    private fun fetchUpstreamImage(metadata: ArtworkMetadata): CachedArtwork {
        val reqBuilder = Request.Builder().url(metadata.url).get()
        metadata.headers.forEach { (k, v) ->
            if (k.isNotBlank()) reqBuilder.header(k, v)
        }
        if (metadata.headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            reqBuilder.header("User-Agent", "CloudStreamTizen/3.1")
        }

        ssrfValidator.executeWithSsrfGuard(okHttpClient, reqBuilder.build()).use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Artwork upstream returned HTTP ${resp.code}")
            }

            val rawContentType = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            if (!rawContentType.startsWith("image/")) {
                throw ArtworkValidationException("Upstream artwork Content-Type is not an image: '$rawContentType'")
            }

            val declaredLength = resp.header("Content-Length")?.toLongOrNull()
            if (declaredLength != null && declaredLength > MAX_DOWNLOAD_BYTES) {
                throw ArtworkValidationException("Upstream artwork exceeds maximum 10 MB size ($declaredLength bytes)")
            }

            val bytes = resp.body.byteStream().use { input ->
                val buf = ByteArray(16 * 1024)
                val out = ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw ArtworkValidationException("Upstream artwork download exceeded 10 MB limit")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }

            if (bytes.isEmpty()) {
                throw IOException("Upstream artwork returned empty body")
            }

            return CachedArtwork(bytes = bytes, contentType = rawContentType)
        }
    }

    private fun tryResizeImage(originalBytes: ByteArray, targetWidth: Int): CachedArtwork? {
        val decoded: BufferedImage = try {
            ImageIO.read(ByteArrayInputStream(originalBytes))
        } catch (_: Throwable) {
            null
        } ?: return null

        if (decoded.width <= targetWidth || decoded.width <= 0 || decoded.height <= 0) {
            return null
        }

        val targetHeight = ((decoded.height.toLong() * targetWidth) / decoded.width)
            .toInt()
            .coerceAtLeast(1)

        val hasAlpha = decoded.colorModel.hasAlpha()
        val imageType = if (hasAlpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        val scaled = BufferedImage(targetWidth, targetHeight, imageType)
        val g2d = scaled.createGraphics()
        try {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2d.drawImage(decoded, 0, 0, targetWidth, targetHeight, null)
        } finally {
            g2d.dispose()
        }

        val formatName = if (hasAlpha) "png" else "jpg"
        val out = ByteArrayOutputStream()
        if (!ImageIO.write(scaled, formatName, out)) {
            return null
        }
        val contentType = if (hasAlpha) "image/png" else "image/jpeg"
        return CachedArtwork(bytes = out.toByteArray(), contentType = contentType)
    }

    private fun readCachedFile(file: File): ByteArray? {
        if (!file.exists() || !file.isFile) return null
        return try {
            file.setLastModified(clock())
            file.readBytes()
        } catch (_: IOException) {
            null
        }
    }

    private fun writeBytesWithLru(targetFile: File, bytes: ByteArray) {
        synchronized(writeLock) {
            imgDir.mkdirs()
            writeBytesAtomic(targetFile, bytes)
            targetFile.setLastModified(clock())
            evictLruIfNeededLocked(protectedFile = targetFile)
        }
    }

    private fun evictLruIfNeededLocked(protectedFile: File) {
        val maxBytes = config.artworkCacheMaxBytes.coerceAtLeast(0L)
        val files = imgDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        var totalSize = files.sumOf { it.length() }
        if (totalSize <= maxBytes) return

        val sortedOldestFirst = files
            .filter { it.absolutePath != protectedFile.absolutePath }
            .sortedBy { it.lastModified() }

        for (candidate in sortedOldestFirst) {
            if (totalSize <= maxBytes) break
            val len = candidate.length()
            if (candidate.delete()) {
                totalSize -= len
            }
        }
    }

    private fun writeTextAtomic(target: File, content: String) {
        writeBytesAtomic(target, content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeBytesAtomic(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        tmp.writeBytes(bytes)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun buildCanonicalKey(url: String, headers: Map<String, String>): String {
        if (headers.isEmpty()) return url
        val normalizedHeaders = headers.entries
            .sortedBy { it.key.lowercase() }
            .joinToString("&") { "${it.key.lowercase()}=${it.value}" }
        return "$url|$normalizedHeaders"
    }

    companion object {
        const val MAX_DOWNLOAD_BYTES = 10L * 1024L * 1024L
        private const val MIN_WIDTH = 32
        private const val MAX_WIDTH = 1920
        private val TOKEN_HEX_REGEX = Regex("^[0-9a-f]{64}$")

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        internal fun sniffImageContentType(bytes: ByteArray): String {
            if (bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) {
                return "image/jpeg"
            }
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            ) {
                return "image/png"
            }
            if (bytes.size >= 6 &&
                bytes[0] == 'G'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte()
            ) {
                return "image/gif"
            }
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            ) {
                return "image/webp"
            }
            if (bytes.size >= 2 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
                return "image/bmp"
            }
            return "image/jpeg"
        }
    }
}
