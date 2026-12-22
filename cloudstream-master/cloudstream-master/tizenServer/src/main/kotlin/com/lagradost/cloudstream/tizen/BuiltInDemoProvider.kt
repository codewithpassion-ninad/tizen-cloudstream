package com.lagradost.cloudstream.tizen

import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink

/**
 * Built-in public-domain / Creative Commons demo provider (Blender Open Movies & HLS test streams)
 * so the Samsung Tizen TV app can be tested end-to-end immediately without external repositories.
 */
class BuiltInDemoProvider : MainAPI() {
    override var name = "Demo (Open Movies)"
    override var mainUrl = "https://commondatastorage.googleapis.com"
    override var lang = "en"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private data class DemoItem(
        val id: String,
        val title: String,
        val type: TvType,
        val year: Int,
        val plot: String,
        val poster: String,
        val videoUrl: String,
        val isHls: Boolean = false
    )

    private val catalog = listOf(
        DemoItem(
            id = "bbb",
            title = "Big Buck Bunny",
            type = TvType.Movie,
            year = 2008,
            plot = "A large and lovable rabbit deals with three tiny bullies, led by a flying squirrel, who are determined to squelch his happiness.",
            poster = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
        ),
        DemoItem(
            id = "sintel",
            title = "Sintel",
            type = TvType.Movie,
            year = 2010,
            plot = "A lonely young woman, Sintel, helps and befriends a dragon, whom she calls Scales. But when he is kidnapped by an adult dragon, Sintel decides to embark on a dangerous quest to find her lost friend.",
            poster = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4"
        ),
        DemoItem(
            id = "tears",
            title = "Tears of Steel",
            type = TvType.Movie,
            year = 2012,
            plot = "In an apocalyptic future, a group of soldiers and scientists takes refuge in Amsterdam to try to stop an army of robots.",
            poster = "https://mango.blender.org/wp-content/uploads/2013/05/01_thom_celia_bridge.jpg",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
        ),
        DemoItem(
            id = "elephants",
            title = "Elephants Dream",
            type = TvType.Movie,
            year = 2006,
            plot = "Friends Proog and Emo journey inside the folds of a seemingly infinite Machine, exploring the dark and twisted complex of wires, gears, and cogs.",
            poster = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/s1_proog.jpg",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
        ),
        DemoItem(
            id = "hls-mux",
            title = "Blender HLS Showcase (Series Demo)",
            type = TvType.TvSeries,
            year = 2020,
            plot = "Multi-episode adaptive HLS & MP4 showcase for testing Samsung Tizen AVPlay episode switching and adaptive bitrate.",
            poster = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            videoUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            isHls = true
        )
    )

    override val mainPage = listOf(
        MainPageData(name = "Featured Open Movies", data = "featured", horizontalImages = false),
        MainPageData(name = "HLS & Series Demo", data = "hls", horizontalImages = false)
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        if (page > 1) return newHomePageResponse(HomePageList(request.name, emptyList()), hasNext = false)
        val items = when (request.data) {
            "hls" -> catalog.filter { it.type == TvType.TvSeries }
            else -> catalog.filter { it.type == TvType.Movie }
        }.map { it.toSearchResponse() }
        return newHomePageResponse(HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().lowercase()
        return catalog.filter {
            it.title.lowercase().contains(q) || it.plot.lowercase().contains(q)
        }.map { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val id = url.removePrefix("demo://")
        val item = catalog.firstOrNull { it.id == id } ?: return null
        return if (item.type == TvType.TvSeries) {
            newTvSeriesLoadResponse(item.title, url, TvType.TvSeries, listOf(
                newEpisode("demo-ep://hls-mux") {
                    this.name = "Big Buck Bunny (Adaptive HLS)"
                    this.season = 1
                    this.episode = 1
                    this.posterUrl = item.poster
                    this.description = "Adaptive HLS stream (.m3u8) for testing Tizen AVPlay."
                },
                newEpisode("demo-ep://bbb") {
                    this.name = "Big Buck Bunny (1080p MP4)"
                    this.season = 1
                    this.episode = 2
                    this.posterUrl = item.poster
                    this.description = "Direct MP4 stream."
                }
            )) {
                this.posterUrl = item.poster
                this.backgroundPosterUrl = item.poster
                this.year = item.year
                this.plot = item.plot
                this.tags = listOf("Open Movie", "HLS", "Demo")
            }
        } else {
            newMovieLoadResponse(item.title, url, TvType.Movie, "demo-ep://${item.id}") {
                this.posterUrl = item.poster
                this.backgroundPosterUrl = item.poster
                this.year = item.year
                this.plot = item.plot
                this.tags = listOf("Open Movie", "Creative Commons", "1080p")
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val id = data.removePrefix("demo-ep://")
        val item = catalog.firstOrNull { it.id == id } ?: return false
        callback.invoke(
            newExtractorLink(
                source = name,
                name = if (item.isHls) "HLS Adaptive" else "Direct MP4 1080p",
                url = item.videoUrl,
                type = if (item.isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = mainUrl
                this.quality = Qualities.P1080.value
            }
        )
        return true
    }

    private fun DemoItem.toSearchResponse(): SearchResponse {
        return newMovieSearchResponse(title, "demo://$id", type, fix = false) {
            this.posterUrl = poster
        }
    }
}
