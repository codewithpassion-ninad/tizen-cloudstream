package com.lagradost.cloudstream.tizen.m2

import com.lagradost.cloudstream.tizen.providers.HttpTextFetcher
import com.lagradost.cloudstream.tizen.providers.MediaContainer
import com.lagradost.cloudstream.tizen.providers.MediaType
import com.lagradost.cloudstream.tizen.providers.OpenSourcesProvider
import com.lagradost.cloudstream.tizen.providers.PlaybackContext
import com.lagradost.cloudstream.tizen.providers.ProviderKind
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OpenSourcesProviderTest {

    @Test
    fun `curated Blender Open Movies catalog, details, and bundled classpath subtitles work offline`() = runTest {
        val offlineFetcher = HttpTextFetcher {
            throw IOException("Internet Archive unreachable")
        }
        val provider = OpenSourcesProvider(httpFetcher = offlineFetcher, enableInternetArchive = true)

        assertEquals("opensources", provider.id)
        assertEquals(ProviderKind.OPEN_SOURCE, provider.kind)

        val featured = provider.getCatalog("featured", page = 1)
        assertTrue(featured.items.any { it.mediaId == "bbb" && it.title == "Big Buck Bunny" })
        assertTrue(featured.items.any { it.mediaId == "sintel" && it.title == "Sintel" })
        assertTrue(featured.items.any { it.mediaId == "tears" })
        assertTrue(featured.items.any { it.mediaId == "elephants" })
        assertFalse(featured.hasNext)

        val hlsCatalog = provider.getCatalog("hls", page = 1)
        assertEquals(1, hlsCatalog.items.size)
        assertEquals(MediaType.SERIES, hlsCatalog.items[0].mediaType)

        // Details & resolve Sintel with bundled classpath VTT subtitle
        val sintelDetails = provider.loadDetails("sintel")
        assertEquals("opensources:sintel", sintelDetails.canonicalId)
        assertEquals(2010, sintelDetails.year)

        val sintelSources = provider.resolve("sintel", PlaybackContext())
        assertEquals(1, sintelSources.size)
        assertEquals(MediaContainer.MP4, sintelSources[0].container)
        val sintelSub = sintelSources[0].subtitles.firstOrNull()
        assertNotNull(sintelSub)
        assertEquals("classpath://subtitles/sintel-en.vtt", sintelSub.url)

        // Verify classpath subtitle fixtures actually exist on classpath
        val sintelVttStream = javaClass.classLoader.getResourceAsStream("subtitles/sintel-en.vtt")
        assertNotNull(sintelVttStream)
        assertTrue(sintelVttStream.bufferedReader().readText().startsWith("WEBVTT"))

        val bbbVttStream = javaClass.classLoader.getResourceAsStream("subtitles/bbb-en.vtt")
        assertNotNull(bbbVttStream)
        assertTrue(bbbVttStream.bufferedReader().readText().startsWith("WEBVTT"))

        // Series episodes resolve HLS & MP4
        val hlsDetails = provider.loadDetails("hls-mux")
        assertEquals(2, hlsDetails.episodes.size)
        val ep1Sources = provider.resolve("hls-mux", PlaybackContext(episodeId = "hls-mux-ep1"))
        assertEquals(MediaContainer.HLS, ep1Sources[0].container)

        // Graceful offline degradation during search
        val searchResults = provider.search("Bunny")
        assertTrue(searchResults.any { it.mediaId == "bbb" })
    }

    @Test
    fun `Internet Archive search, details, and playback resolve work with mock HTTP fetcher`() = runTest {
        val mockFetcher = HttpTextFetcher { url ->
            when {
                url.contains("advancedsearch.php") -> """
                    {
                      "response": {
                        "docs": [
                          {
                            "identifier": "night_of_the_living_dead",
                            "title": "Night of the Living Dead",
                            "year": "1968"
                          }
                        ]
                      }
                    }
                """.trimIndent()
                url.endsWith("/metadata/night_of_the_living_dead") -> """
                    {
                      "metadata": {
                        "title": "Night of the Living Dead",
                        "year": "1968",
                        "description": "Classic public domain horror film.",
                        "subject": ["Horror", "Public Domain"]
                      },
                      "files": [
                        { "name": "night_1080p.mp4", "width": "1920", "height": "1080" },
                        { "name": "night_en.vtt" }
                      ]
                    }
                """.trimIndent()
                else -> error("Unexpected URL: $url")
            }
        }

        val provider = OpenSourcesProvider(httpFetcher = mockFetcher, enableInternetArchive = true)
        val results = provider.search("Living Dead")
        val iaResult = results.firstOrNull { it.mediaId == "ia-night_of_the_living_dead" }
        assertNotNull(iaResult)
        assertEquals(1968, iaResult.year)

        val details = provider.loadDetails("ia-night_of_the_living_dead")
        assertEquals("Night of the Living Dead", details.title)
        assertTrue(details.tags.contains("Horror"))

        val sources = provider.resolve("ia-night_of_the_living_dead", PlaybackContext())
        assertEquals(1, sources.size)
        assertEquals(MediaContainer.MP4, sources[0].container)
        assertEquals(1080, sources[0].height)
        assertEquals(1, sources[0].subtitles.size)
        assertTrue(sources[0].subtitles[0].url.endsWith("/night_en.vtt"))
    }

    @Test
    fun `isPreviewTitle detects underscore-delimited trailer and teaser filenames`() {
        assertTrue(OpenSourcesProvider.isPreviewTitle("big_buck_bunny_trailer.mp4"))
        assertTrue(OpenSourcesProvider.isPreviewTitle("movie_teaser_1080p.mp4"))
        assertFalse(OpenSourcesProvider.isPreviewTitle("Big Buck Bunny.mp4"))
    }
}
