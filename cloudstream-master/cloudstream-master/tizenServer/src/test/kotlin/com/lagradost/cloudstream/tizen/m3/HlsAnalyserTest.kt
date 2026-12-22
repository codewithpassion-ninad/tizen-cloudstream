package com.lagradost.cloudstream.tizen.m3

import com.lagradost.cloudstream.tizen.playback.HlsAnalyser
import com.lagradost.cloudstream.tizen.playback.HlsLimits
import com.lagradost.cloudstream.tizen.playback.HlsRejectionException
import com.lagradost.cloudstream.tizen.security.CryptoService
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HlsAnalyserTest {

    private val masterKey = ByteArray(32) { (it + 7).toByte() }
    private val crypto = CryptoService(masterKey)
    private val analyser = HlsAnalyser(crypto)

    @Test
    fun `rejects LL-HLS tags with LL_HLS_UNSUPPORTED`() {
        val partPlaylist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #EXT-X-PART-INF:PART-TARGET=0.5
            #EXTINF:2.0,
            seg1.ts
            #EXT-X-PART:DURATION=0.5,URI="part1.m4s"
            #EXT-X-PRELOAD-HINT:TYPE=PART,URI="part2.m4s"
        """.trimIndent()

        val ex = assertFailsWith<HlsRejectionException> {
            analyser.analyseAndRewrite(
                manifestText = partPlaylist,
                baseUrl = "https://cdn.example.com/live/prog.m3u8",
                sessionToken = "tok-1",
                tokenHash = "hash-1"
            )
        }
        assertEquals("LL_HLS_UNSUPPORTED", ex.code)
        assertEquals(422, ex.httpStatus)
    }

    @Test
    fun `rejects SAMPLE-AES and Widevine or PlayReady or FairPlay DRM keys`() {
        val sampleAes = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="https://drm.example.com/key"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        val ex1 = assertFailsWith<HlsRejectionException> {
            analyser.validate(sampleAes, "https://cdn.example.com/vod.m3u8")
        }
        assertEquals("UNSUPPORTED_DRM", ex1.code)

        val widevineKey = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="https://drm.example.com/wv",KEYFORMAT="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        val ex2 = assertFailsWith<HlsRejectionException> {
            analyser.validate(widevineKey, "https://cdn.example.com/vod.m3u8")
        }
        assertEquals("UNSUPPORTED_DRM", ex2.code)

        val fairplayKey = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="skd://key",KEYFORMAT="com.apple.streamingkeydelivery"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        val ex3 = assertFailsWith<HlsRejectionException> {
            analyser.validate(fairplayKey, "https://cdn.example.com/vod.m3u8")
        }
        assertEquals("UNSUPPORTED_DRM", ex3.code)
    }

    @Test
    fun `filters incompatible master variants and rewrites compatible variant URIs`() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",DEFAULT=YES,URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=25000000,RESOLUTION=3840x2160,CODECS="hev1.1.6.L150.90,mp4a.40.2"
            4k.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080,CODECS="av01.0.08M.08,mp4a.40.2"
            av1.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=1920x1080,CODECS="dvh1.05.06,ec-3"
            dv.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            1080p/index.m3u8
        """.trimIndent()

        val result = analyser.analyseAndRewrite(
            manifestText = master,
            baseUrl = "https://cdn.example.com/movie/master.m3u8",
            sessionToken = "sess-abc",
            tokenHash = "hash-abc",
            limits = HlsLimits()
        )

        assertTrue(result.isMasterPlaylist)
        assertEquals(1, result.keptVariants)
        assertEquals(3, result.droppedVariants)
        assertEquals(1920, result.selectedVariant?.width)
        assertEquals(1080, result.selectedVariant?.height)
        assertEquals(5_000_000L, result.selectedVariant?.bitrateBps)
        assertEquals("avc1.640028", result.selectedVariant?.videoCodec)
        assertEquals("mp4a.40.2", result.selectedVariant?.audioCodec)
        assertEquals("https://cdn.example.com/movie/1080p/index.m3u8", result.selectedVariant?.uri)
        assertFalse(result.rewrittenManifest.contains("4k.m3u8"))
        assertFalse(result.rewrittenManifest.contains("av1.m3u8"))
        assertFalse(result.rewrittenManifest.contains("dv.m3u8"))
        assertFalse(result.rewrittenManifest.contains("audio/en.m3u8"))
        assertFalse(result.rewrittenManifest.contains("1080p/index.m3u8"))
        assertTrue(result.rewrittenManifest.contains("/gateway/sess-abc/hls/playlist?ref="))

        val refs = Regex("""/gateway/sess-abc/hls/playlist\?ref=([A-Za-z0-9_-]+)""")
            .findAll(result.rewrittenManifest)
            .map { it.groupValues[1] }
            .toList()
        assertEquals(2, refs.size)
        val decryptedUrls = refs.map { analyser.decryptAndVerifyRef(it, "hash-abc") }
        assertEquals(
            listOf(
                "https://cdn.example.com/movie/audio/en.m3u8",
                "https://cdn.example.com/movie/1080p/index.m3u8"
            ),
            decryptedUrls
        )
    }

    @Test
    fun `rejects master playlist when all variants exceed 20TV_BASIC2 limits`() {
        val allIncompatible = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=30000000,RESOLUTION=3840x2160,CODECS="hvc1.1.6.L150.90,mp4a.40.2"
            4k.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1280x720,CODECS="av01.0.04M.08,mp4a.40.2"
            720p-av1.m3u8
        """.trimIndent()

        val ex = assertFailsWith<HlsRejectionException> {
            analyser.validate(allIncompatible, "https://cdn.example.com/master.m3u8")
        }
        assertEquals("NO_COMPATIBLE_HLS_VARIANT", ex.code)
    }

    @Test
    fun `rewrites AES-128 key, EXT-X-MAP, and segments with token_hash-bound refs that survive restarts`() {
        val mediaPlaylist = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-KEY:METHOD=AES-128,URI="../keys/stream.key",IV=0x00000000000000000000000000000001
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.0,
            seg_001.m4s
            #EXTINF:6.0,
            https://edge2.example.com/seg_002.m4s
        """.trimIndent()

        val res = analyser.analyseAndRewrite(
            manifestText = mediaPlaylist,
            baseUrl = "https://cdn.example.com/v1/1080p/playlist.m3u8",
            sessionToken = "tok-xyz",
            tokenHash = "hash-xyz"
        )

        assertFalse(res.isMasterPlaylist)
        assertTrue(res.rewrittenManifest.contains("#EXT-X-KEY:METHOD=NONE"))
        assertTrue(res.rewrittenManifest.contains("""URI="/gateway/tok-xyz/hls/key?ref="""))
        assertTrue(res.rewrittenManifest.contains("""URI="/gateway/tok-xyz/hls/map?ref="""))
        assertTrue(res.rewrittenManifest.contains("/gateway/tok-xyz/hls/seg?ref="))

        // Simulate server restart by constructing a new CryptoService & HlsAnalyser with same master key
        val restartedAnalyser = HlsAnalyser(CryptoService(masterKey))
        val keyRef = Regex("""/gateway/tok-xyz/hls/key\?ref=([A-Za-z0-9_-]+)""")
            .find(res.rewrittenManifest)!!.groupValues[1]
        val mapRef = Regex("""/gateway/tok-xyz/hls/map\?ref=([A-Za-z0-9_-]+)""")
            .find(res.rewrittenManifest)!!.groupValues[1]
        val segRefs = Regex("""/gateway/tok-xyz/hls/seg\?ref=([A-Za-z0-9_-]+)""")
            .findAll(res.rewrittenManifest)
            .map { it.groupValues[1] }
            .toList()

        assertEquals("https://cdn.example.com/v1/keys/stream.key", restartedAnalyser.decryptAndVerifyRef(keyRef, "hash-xyz"))
        assertEquals("https://cdn.example.com/v1/1080p/init.mp4", restartedAnalyser.decryptAndVerifyRef(mapRef, "hash-xyz"))
        assertEquals(
            listOf(
                "https://cdn.example.com/v1/1080p/seg_001.m4s",
                "https://edge2.example.com/seg_002.m4s"
            ),
            segRefs.map { restartedAnalyser.decryptAndVerifyRef(it, "hash-xyz") }
        )

        // Cross-session ref reuse is blocked
        assertFailsWith<SecurityException> {
            restartedAnalyser.decryptAndVerifyRef(keyRef, "different-session-hash")
        }
        // Tampered ref is blocked
        assertFailsWith<SecurityException> {
            restartedAnalyser.decryptAndVerifyRef(keyRef + "A", "hash-xyz")
        }
    }
}
