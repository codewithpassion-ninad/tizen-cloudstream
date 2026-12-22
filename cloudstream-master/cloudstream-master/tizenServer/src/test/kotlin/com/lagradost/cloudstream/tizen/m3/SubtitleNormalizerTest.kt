package com.lagradost.cloudstream.tizen.m3

import com.lagradost.cloudstream.tizen.playback.SubtitleNormalizer
import com.lagradost.cloudstream.tizen.security.SsrfException
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubtitleNormalizerTest {

    private val normalizer = SubtitleNormalizer()

    @Test
    fun `loads bundled classpath WebVTT fixtures`() = runTest {
        val bbbCues = normalizer.fetchAndNormalize("classpath://subtitles/bbb-en.vtt", "vtt")
        assertTrue(bbbCues.size >= 5)
        assertEquals(500L, bbbCues.first().startMs)
        assertEquals(4500L, bbbCues.first().endMs)
        assertTrue(bbbCues.first().text.contains("Big Buck Bunny"))

        val sintelCues = normalizer.fetchAndNormalize("classpath://subtitles/sintel-en.vtt", "vtt")
        assertTrue(sintelCues.size >= 5)
        assertTrue(sintelCues.first().text.contains("Sintel"))
    }

    @Test
    fun `blocks path traversal on classpath subtitle URLs`() = runTest {
        assertFailsWith<SecurityException> {
            normalizer.fetchAndNormalize("classpath://subtitles/../../etc/passwd")
        }
    }

    @Test
    fun `parses SRT with BOM, CRLF, inline HTML tags, and sorts out-of-order cues`() {
        val srt = "\uFEFF" +
            "2\r\n" +
            "00:00:05,250 --> 00:00:08,500\r\n" +
            "<i>Second cue</i> &amp; more\r\n\r\n" +
            "1\r\n" +
            "00:00:01,000 --> 00:00:03,100\r\n" +
            "<b>First line</b>\r\nSecond line\r\n"

        val cues = normalizer.normalize(srt, "srt")
        assertEquals(2, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals(3100L, cues[0].endMs)
        assertEquals("First line\nSecond line", cues[0].text)

        assertEquals(5250L, cues[1].startMs)
        assertEquals(8500L, cues[1].endMs)
        assertEquals("Second cue & more", cues[1].text)
    }

    @Test
    fun `parses WebVTT skipping NOTE, STYLE, REGION blocks, hour-less timestamps, and cue settings`() {
        val vtt = """
            WEBVTT - Demo

            STYLE
            ::cue { color: yellow; }

            REGION
            id:bottom

            NOTE This is a comment block
            that spans two lines

            cue-1
            00:01.200 --> 00:04.800 align:start position:10% line:90%
            <c.yellow><v Narrator>Hello</v></c> world!

            01:02:03.000 --> 01:02:05.500
            Full hour cue
        """.trimIndent()

        val cues = normalizer.normalize(vtt, "vtt")
        assertEquals(2, cues.size)
        assertEquals(1200L, cues[0].startMs)
        assertEquals(4800L, cues[0].endMs)
        assertEquals("Hello world!", cues[0].text)

        assertEquals(3723000L, cues[1].startMs)
        assertEquals(3725500L, cues[1].endMs)
        assertEquals("Full hour cue", cues[1].text)
    }

    @Test
    fun `parses ASS and SSA Dialogue lines stripping override tags and preserving commas`() {
        val ass = """
            [Script Info]
            Title: Test ASS

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:02.50,0:00:05.75,Default,,0,0,0,,{\i1}Hello, world!{\i0}\NNext line here
            Dialogue: 0,0:01:00.00,0:01:03.20,Default,,0,0,0,,{\pos(100,200)}Second\nLine
        """.trimIndent()

        val cues = normalizer.normalize(ass, "ass")
        assertEquals(2, cues.size)
        assertEquals(2500L, cues[0].startMs)
        assertEquals(5750L, cues[0].endMs)
        assertEquals("Hello, world!\nNext line here", cues[0].text)

        assertEquals(60_000L, cues[1].startMs)
        assertEquals(63_200L, cues[1].endMs)
        assertEquals("Second\nLine", cues[1].text)
    }

    @Test
    fun `rejects unsupported bitmap subtitle formats explicitly`() {
        val pgsPayload = "binary-pgs-payload-placeholder"
        val ex = assertFailsWith<IllegalArgumentException> {
            normalizer.normalize(pgsPayload, "pgs")
        }
        assertTrue(ex.message.orEmpty().contains("not supported", ignoreCase = true))

        assertFailsWith<IllegalArgumentException> {
            normalizer.normalize(pgsPayload, "vobsub")
        }
    }

    @Test
    fun `preserves unicode rtl text and overlapping cues`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:04,000
            مرحبا بالعالم

            2
            00:00:02,500 --> 00:00:05,000
            こんにちは世界 🌍
        """.trimIndent()

        val cues = normalizer.normalize(srt, "srt")
        assertEquals(2, cues.size)
        assertEquals("مرحبا بالعالم", cues[0].text)
        assertEquals("こんにちは世界 🌍", cues[1].text)
        assertTrue(cues[0].endMs > cues[1].startMs)
    }

    @Test
    fun `drops malformed and zero duration cues while keeping valid ones`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:01,000
            Zero duration

            2
            00:00:BAD --> 00:00:04,000
            Broken timestamp

            3
            00:00:05,000 --> 00:00:07,250
            Valid cue
        """.trimIndent()

        val cues = normalizer.normalize(srt, "srt")
        assertEquals(1, cues.size)
        assertEquals(5000L, cues[0].startMs)
        assertEquals("Valid cue", cues[0].text)
    }

    @Test
    fun `keeps malformed ass dialogue rows from polluting valid cues`() {
        val ass = """
            [Script Info]
            Title: Test ASS

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,broken,0:00:05.75,Default,,0,0,0,,Discard me
            Dialogue: 0,0:00:02.50,0:00:05.75,Default,,0,0,0,,Keep me
        """.trimIndent()

        val cues = normalizer.normalize(ass, "ass")
        assertEquals(1, cues.size)
        assertEquals("Keep me", cues[0].text)
    }

    @Test
    fun `returns empty cues for non subtitle garbage without crashing`() {
        val cues = normalizer.normalize("this is not a subtitle file", null)
        assertTrue(cues.isEmpty())
        assertFalse(cues.any { it.text.isNotBlank() })
    }

    @Test
    fun `blocks SSRF URLs on HTTP subtitle fetch`() = runTest {
        val guardedNormalizer = SubtitleNormalizer(ssrfValidator = SsrfValidator())
        assertFailsWith<SsrfException> {
            guardedNormalizer.fetchAndNormalize("http://169.254.169.254/latest/meta-data", "vtt")
        }
        assertFailsWith<SsrfException> {
            guardedNormalizer.fetchAndNormalize("http://127.0.0.1:8080/sub.vtt", "vtt")
        }
    }
}
