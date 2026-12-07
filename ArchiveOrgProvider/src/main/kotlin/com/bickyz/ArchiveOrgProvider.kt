package com.bickyz

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Public-domain movies from the Internet Archive.
 * Uses archive.org's public JSON APIs:
 *  - advancedsearch.php  -> lists / search
 *  - metadata/{id}       -> details + video files
 */
class ArchiveOrgProvider : MainAPI() {
    override var mainUrl = "https://archive.org"
    override var name = "Internet Archive Films"
    override val supportedTypes = setOf(TvType.Movie)
    override var lang = "en"
    override val hasMainPage = true

    // Home page rows: search query to row title
    override val mainPage = mainPageOf(
        "collection:(feature_films)" to "Popular Feature Films",
        "collection:(Film_Noir)" to "Film Noir",
        "collection:(SciFi_Horror)" to "Sci-Fi & Horror",
        "collection:(Comedy_Films)" to "Comedy",
        "collection:(silent_films)" to "Silent Films",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val items = fetchItems(request.data, page)
        return newHomePageResponse(request.name, items, hasNext = items.size >= PAGE_SIZE)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        // Strip characters that have special meaning in archive.org's query syntax
        val cleaned = query.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        if (cleaned.isBlank()) return emptyList()
        return fetchItems("collection:(feature_films) AND title:($cleaned)", 1)
    }

    override suspend fun load(url: String): LoadResponse? {
        val id = identifierFrom(url)
        val meta = app.get("$mainUrl/metadata/$id").parsedSafe<MetadataResult>()?.metadata
            ?: return null

        return newMovieLoadResponse(meta.title.firstString() ?: id, url, TvType.Movie, id) {
            posterUrl = posterFor(id)
            plot = meta.description.firstString()?.let { Jsoup.parse(it).text() }
            year = (meta.year.firstString() ?: meta.date.firstString())?.take(4)?.toIntOrNull()
            tags = meta.subject.allStrings()
        }
    }

    override suspend fun loadLinks(
        data: String, // the archive.org identifier passed from load()
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val files = app.get("$mainUrl/metadata/$data").parsedSafe<MetadataResult>()?.files
            ?: return false

        val videos = files
            .filter { file -> file.name != null && VIDEO_EXTENSIONS.any { file.name.endsWith(it, true) } }
            .sortedByDescending { it.height?.toIntOrNull() ?: 0 }

        videos.forEach { file ->
            val fileName = file.name ?: return@forEach
            val path = fileName.split("/").joinToString("/") {
                URLEncoder.encode(it, "UTF-8").replace("+", "%20")
            }
            callback(
                newExtractorLink(
                    source = name,
                    name = "$name - ${file.format ?: fileName.substringAfterLast('.')}",
                    url = "$mainUrl/download/$data/$path",
                    type = ExtractorLinkType.VIDEO
                ) {
                    quality = file.height?.toIntOrNull() ?: Qualities.Unknown.value
                }
            )
        }
        return videos.isNotEmpty()
    }

    // ---------- helpers ----------

    private suspend fun fetchItems(query: String, page: Int): List<SearchResponse> {
        val q = URLEncoder.encode("$query AND mediatype:(movies)", "UTF-8")
        val url = "$mainUrl/advancedsearch.php?q=$q" +
                "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year" +
                "&sort%5B%5D=downloads+desc&rows=$PAGE_SIZE&page=$page&output=json"

        val docs = app.get(url).parsedSafe<SearchResult>()?.response?.docs ?: return emptyList()
        return docs.mapNotNull { doc ->
            val id = doc.identifier ?: return@mapNotNull null
            newMovieSearchResponse(doc.title.firstString() ?: id, "$mainUrl/details/$id", TvType.Movie) {
                posterUrl = posterFor(id)
                year = doc.year.firstString()?.take(4)?.toIntOrNull()
            }
        }
    }

    private fun identifierFrom(url: String) =
        url.substringAfter("/details/").substringBefore("/").substringBefore("?")

    private fun posterFor(id: String) = "$mainUrl/services/img/$id"

    // archive.org fields can be either a single value or a list
    private fun Any?.firstString(): String? = when (this) {
        null -> null
        is List<*> -> firstOrNull()?.toString()
        else -> toString()
    }?.takeIf { it.isNotBlank() }

    private fun Any?.allStrings(): List<String>? = when (this) {
        null -> null
        is List<*> -> mapNotNull { it?.toString() }
        else -> toString().split(";").map { it.trim() }.filter { it.isNotEmpty() }
    }

    companion object {
        private const val PAGE_SIZE = 30
        private val VIDEO_EXTENSIONS = listOf(".mp4", ".m4v", ".mkv", ".webm", ".ogv")
    }

    // ---------- JSON models ----------

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SearchResult(val response: SearchBody? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SearchBody(val docs: List<SearchDoc>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SearchDoc(
        val identifier: String? = null,
        val title: Any? = null,
        val year: Any? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class MetadataResult(
        val metadata: Metadata? = null,
        val files: List<ArchiveFile>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Metadata(
        val title: Any? = null,
        val description: Any? = null,
        val year: Any? = null,
        val date: Any? = null,
        val subject: Any? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ArchiveFile(
        val name: String? = null,
        val format: String? = null,
        val size: String? = null,
        val height: String? = null,
    )
}
