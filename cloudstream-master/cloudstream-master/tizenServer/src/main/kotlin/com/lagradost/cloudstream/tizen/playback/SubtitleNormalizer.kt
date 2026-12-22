package com.lagradost.cloudstream.tizen.playback

import com.lagradost.cloudstream.tizen.api.SubtitleCueDto
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class SubtitleNormalizer(
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val ssrfValidator: SsrfValidator = SsrfValidator()
) {

    suspend fun fetchAndNormalize(
        url: String,
        formatHint: String? = null,
        headers: Map<String, String> = emptyMap()
    ): List<SubtitleCueDto> = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        val rawText = when {
            trimmed.startsWith(CLASSPATH_PREFIX, ignoreCase = true) -> loadClasspathSubtitle(trimmed)
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) ->
                fetchHttpSubtitle(trimmed, headers)
            else -> throw IllegalArgumentException("Unsupported subtitle URL scheme")
        }
        normalize(rawText, formatHint ?: inferFormatFromUrl(trimmed))
    }

    fun normalize(rawText: String, formatHint: String? = null): List<SubtitleCueDto> {
        val cleaned = rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")

        if (cleaned.isBlank()) return emptyList()

        val format = detectFormat(cleaned, formatHint)
        val cues = when (format) {
            SubtitleFormat.VTT -> parseVtt(cleaned)
            SubtitleFormat.SRT -> parseSrt(cleaned)
            SubtitleFormat.ASS -> parseAss(cleaned)
        }

        return cues
            .filter { it.text.isNotBlank() && it.endMs > it.startMs }
            .sortedWith(compareBy<SubtitleCueDto>({ it.startMs }, { it.endMs }))
    }

    private fun loadClasspathSubtitle(url: String): String {
        val rawPath = url.substring(CLASSPATH_PREFIX.length).trimStart('/')
        if (rawPath.isBlank() || rawPath.contains("..") || !rawPath.startsWith("subtitles/")) {
            throw SecurityException("Invalid classpath subtitle resource '$url'")
        }
        val stream = this::class.java.classLoader.getResourceAsStream(rawPath)
            ?: throw NoSuchElementException("Classpath subtitle resource not found: $rawPath")
        return stream.use { input ->
            val bytes = readBoundedBytes(input, MAX_SUBTITLE_BYTES)
            String(bytes, StandardCharsets.UTF_8)
        }
    }

    private fun fetchHttpSubtitle(url: String, headers: Map<String, String>): String {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank()) reqBuilder.header(k, v)
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            reqBuilder.header("User-Agent", "CloudStreamTizen/3.1")
        }
        ssrfValidator.executeWithSsrfGuard(okHttpClient, reqBuilder.build()).use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Subtitle upstream returned HTTP ${resp.code}")
            }
            val bytes = resp.body.byteStream().use { input ->
                readBoundedBytes(input, MAX_SUBTITLE_BYTES)
            }
            return String(bytes, StandardCharsets.UTF_8)
        }
    }

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IOException("Subtitle payload exceeds maximum allowed size ($maxBytes bytes)")
            }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private enum class SubtitleFormat {
        VTT,
        SRT,
        ASS
    }

    private fun inferFormatFromUrl(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".vtt") -> "vtt"
            path.endsWith(".srt") -> "srt"
            path.endsWith(".ass") || path.endsWith(".ssa") -> "ass"
            path.endsWith(".pgs") || path.endsWith(".sup") || path.endsWith(".sub") || path.endsWith(".idx") -> "bitmap"
            else -> null
        }
    }

    private fun detectFormat(text: String, hint: String?): SubtitleFormat {
        val normalizedHint = hint?.trim()?.lowercase()
        if (normalizedHint in UNSUPPORTED_BITMAP_HINTS) {
            throw IllegalArgumentException("Subtitle format '${hint?.trim()}' is not supported on this TV")
        }

        val trimmedStart = text.trimStart()
        if (trimmedStart.startsWith("WEBVTT", ignoreCase = true)) {
            return SubtitleFormat.VTT
        }
        if (trimmedStart.contains("[Script Info]", ignoreCase = true) ||
            trimmedStart.lines().any { it.trimStart().startsWith("Dialogue:", ignoreCase = true) }
        ) {
            return SubtitleFormat.ASS
        }

        return when (hint?.trim()?.lowercase()) {
            "vtt", "webvtt" -> SubtitleFormat.VTT
            "ass", "ssa" -> SubtitleFormat.ASS
            "srt", "subrip" -> SubtitleFormat.SRT
            else -> {
                val hasSrtCommaTimestamp = SRT_TIMESTAMP_LINE_REGEX.containsMatchIn(text)
                if (hasSrtCommaTimestamp) SubtitleFormat.SRT else SubtitleFormat.VTT
            }
        }
    }

    private fun parseSrt(text: String): List<SubtitleCueDto> {
        val blocks = text.split(BLANK_LINE_SPLIT_REGEX)
        val cues = ArrayList<SubtitleCueDto>(blocks.size)

        for (block in blocks) {
            val lines = block.lines()
            val timeIdx = lines.indexOfFirst { TIMESTAMP_RANGE_REGEX.matches(it.trim()) }
            if (timeIdx < 0) continue

            val match = TIMESTAMP_RANGE_REGEX.matchEntire(lines[timeIdx].trim()) ?: continue
            val startMs = parseTimestampGroups(match, startGroupOffset = 1)
            val endMs = parseTimestampGroups(match, startGroupOffset = 5)

            val rawCueText = lines.drop(timeIdx + 1).joinToString("\n")
            val cleanText = cleanCueText(rawCueText)
            if (cleanText.isNotEmpty() && endMs > startMs) {
                cues += SubtitleCueDto(startMs = startMs, endMs = endMs, text = cleanText)
            }
        }
        return cues
    }

    private fun parseVtt(text: String): List<SubtitleCueDto> {
        val blocks = text.split(BLANK_LINE_SPLIT_REGEX)
        val cues = ArrayList<SubtitleCueDto>(blocks.size)

        for (block in blocks) {
            val lines = block.lines()
            val firstNonBlank = lines.firstOrNull { it.isNotBlank() }?.trim() ?: continue

            if (firstNonBlank.startsWith("WEBVTT", ignoreCase = true)) continue
            if (isVttMetaBlock(firstNonBlank, "NOTE")) continue
            if (isVttMetaBlock(firstNonBlank, "STYLE")) continue
            if (isVttMetaBlock(firstNonBlank, "REGION")) continue

            val timeIdx = lines.indexOfFirst { TIMESTAMP_RANGE_REGEX.matches(it.trim()) }
            if (timeIdx < 0) continue

            val match = TIMESTAMP_RANGE_REGEX.matchEntire(lines[timeIdx].trim()) ?: continue
            val startMs = parseTimestampGroups(match, startGroupOffset = 1)
            val endMs = parseTimestampGroups(match, startGroupOffset = 5)

            val rawCueText = lines.drop(timeIdx + 1).joinToString("\n")
            val cleanText = cleanCueText(rawCueText)
            if (cleanText.isNotEmpty() && endMs > startMs) {
                cues += SubtitleCueDto(startMs = startMs, endMs = endMs, text = cleanText)
            }
        }
        return cues
    }

    private fun parseAss(text: String): List<SubtitleCueDto> {
        val cues = ArrayList<SubtitleCueDto>()
        var startIdx = 1
        var endIdx = 2
        var textIdx = 9
        var columnCount = 10

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("Format:", ignoreCase = true)) {
                val cols = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                if (cols.isNotEmpty()) {
                    val s = cols.indexOf("start")
                    val e = cols.indexOf("end")
                    val t = cols.indexOf("text")
                    if (s >= 0 && e >= 0 && t >= 0) {
                        startIdx = s
                        endIdx = e
                        textIdx = t
                        columnCount = cols.size
                    }
                }
                continue
            }

            if (line.startsWith("Dialogue:", ignoreCase = true)) {
                val payload = line.substringAfter(':').trimStart()
                val fields = payload.split(',', limit = columnCount)
                if (fields.size <= maxOf(startIdx, endIdx, textIdx)) continue

                val startMs = parseAssTimestamp(fields[startIdx].trim()) ?: continue
                val endMs = parseAssTimestamp(fields[endIdx].trim()) ?: continue
                val rawDialogue = fields[textIdx]

                val withoutOverrides = ASS_OVERRIDE_REGEX.replace(rawDialogue, "")
                    .replace("\\N", "\n")
                    .replace("\\n", "\n")
                    .replace("\\h", " ")
                val cleanText = cleanCueText(withoutOverrides)

                if (cleanText.isNotEmpty() && endMs > startMs) {
                    cues += SubtitleCueDto(startMs = startMs, endMs = endMs, text = cleanText)
                }
            }
        }

        return cues
    }

    private fun isVttMetaBlock(firstLine: String, keyword: String): Boolean {
        if (!firstLine.startsWith(keyword, ignoreCase = true)) return false
        if (firstLine.length == keyword.length) return true
        val next = firstLine[keyword.length]
        return next.isWhitespace() || next == ':'
    }

    private fun parseTimestampGroups(match: MatchResult, startGroupOffset: Int): Long {
        val hours = match.groupValues[startGroupOffset].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val minutes = match.groupValues[startGroupOffset + 1].toLongOrNull() ?: 0L
        val seconds = match.groupValues[startGroupOffset + 2].toLongOrNull() ?: 0L
        val millis = match.groupValues[startGroupOffset + 3].toLongOrNull() ?: 0L
        return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
    }

    private fun parseAssTimestamp(raw: String): Long? {
        val m = ASS_TIMESTAMP_REGEX.matchEntire(raw) ?: return null
        val hours = m.groupValues[1].toLongOrNull() ?: return null
        val minutes = m.groupValues[2].toLongOrNull() ?: return null
        val seconds = m.groupValues[3].toLongOrNull() ?: return null
        val fracStr = m.groupValues[4]
        val frac = fracStr.toLongOrNull() ?: return null
        val millis = if (fracStr.length == 2) frac * 10L else frac
        return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
    }

    private fun cleanCueText(raw: String): String {
        val withoutTags = INLINE_HTML_TAG_REGEX.replace(raw, "")
        val decoded = withoutTags
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        return decoded
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()
    }

    companion object {
        private const val CLASSPATH_PREFIX = "classpath://"
        private const val MAX_SUBTITLE_BYTES = 5 * 1024 * 1024

        private val BLANK_LINE_SPLIT_REGEX = Regex("""\n{2,}""")
        private val TIMESTAMP_RANGE_REGEX = Regex(
            """^\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})(?:[\t ].*)?$"""
        )
        private val SRT_TIMESTAMP_LINE_REGEX = Regex(
            """^\s*\d{1,2}:\d{2}:\d{2},\d{3}\s*-->\s*\d{1,2}:\d{2}:\d{2},\d{3}""",
            RegexOption.MULTILINE
        )
        private val ASS_TIMESTAMP_REGEX = Regex("""^(\d+):(\d{2}):(\d{2})[.:](\d{2,3})$""")
        private val ASS_OVERRIDE_REGEX = Regex("""\{[^}]*\}""")
        private val INLINE_HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val UNSUPPORTED_BITMAP_HINTS = setOf("bitmap", "pgs", "sup", "vobsub", "idx", "sub")

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
