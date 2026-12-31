package org.koitharu.kotatsu.parsers.site.iken.en

import org.jsoup.nodes.Document
import org.koitharu.kotatsu.parsers.MangaLoaderContext
import org.koitharu.kotatsu.parsers.MangaSourceParser
import org.koitharu.kotatsu.parsers.config.ConfigKey
import org.koitharu.kotatsu.parsers.core.PagedMangaParser
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaChapter
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.parsers.model.MangaListFilterCapabilities
import org.koitharu.kotatsu.parsers.model.MangaListFilterOptions
import org.koitharu.kotatsu.parsers.model.MangaPage
import org.koitharu.kotatsu.parsers.model.MangaParserSource
import org.koitharu.kotatsu.parsers.model.MangaState
import org.koitharu.kotatsu.parsers.model.RATING_UNKNOWN
import org.koitharu.kotatsu.parsers.model.SortOrder
import org.koitharu.kotatsu.parsers.util.generateUid
import org.koitharu.kotatsu.parsers.util.nullIfEmpty
import org.koitharu.kotatsu.parsers.util.parseSafe
import org.koitharu.kotatsu.parsers.util.json.mapJSON
import org.koitharu.kotatsu.parsers.util.mapChapters
import org.koitharu.kotatsu.parsers.util.parseHtml
import org.koitharu.kotatsu.parsers.util.parseJson
import org.koitharu.kotatsu.parsers.util.toAbsoluteUrl
import java.text.SimpleDateFormat
import java.util.EnumSet
import java.util.Locale

@MangaSourceParser("MAGUSMANGA", "MagusToon", "en")
internal class MagusToon(context: MangaLoaderContext) :
    PagedMangaParser(context, MangaParserSource.MAGUSMANGA, 18) {

    override val configKeyDomain = ConfigKey.Domain("magustoon.org")

    override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.POPULARITY)

    override val filterCapabilities: MangaListFilterCapabilities
        get() = MangaListFilterCapabilities(
            isSearchSupported = false,
            isMultipleTagsSupported = false,
        )

    override suspend fun getFilterOptions() = MangaListFilterOptions()

    override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
        val url = "https://api.magustoon.org/api/v1/series?page=$page&perPage=$pageSize"
        val json = webClient.httpGet(url).parseJson()
        val data = json.optJSONArray("data") ?: return emptyList()
        return data.mapJSON { jo ->
            val slug = jo.getString("slug")
            val mangaUrl = "/series/$slug"
            val status = jo.optString("status")
            val state = when (status) {
                "ONGOING" -> MangaState.ONGOING
                "COMPLETED" -> MangaState.FINISHED
                "DROPPED", "CANCELLED" -> MangaState.ABANDONED
                else -> null
            }
            Manga(
                id = jo.getLong("id"),
                url = mangaUrl,
                publicUrl = mangaUrl.toAbsoluteUrl(domain),
                title = jo.getString("title"),
                altTitles = emptySet(),
                coverUrl = jo.optString("cover").nullIfEmpty(),
                rating = jo.optDouble("avgRating", -1.0).takeIf { it >= 0.0 }?.toFloat() ?: RATING_UNKNOWN,
                tags = emptySet(),
                authors = emptySet(),
                state = state,
                source = source,
                contentRating = null,
            )
        }
    }

    override suspend fun getDetails(manga: Manga): Manga {
        val slug = manga.url.trim('/').substringAfterLast('/')
        val detailsUrl = "https://api.magustoon.org/api/v1/series/$slug"
        val jo = webClient.httpGet(detailsUrl).parseJson()
        val chapters = loadChapters(slug)
        val status = jo.optString("status")
        val state = when (status) {
            "ONGOING" -> MangaState.ONGOING
            "COMPLETED" -> MangaState.FINISHED
            "DROPPED", "CANCELLED" -> MangaState.ABANDONED
            else -> manga.state
        }
        return manga.copy(
            title = jo.optString("title").ifBlank { manga.title },
            altTitles = manga.altTitles,
            description = jo.optString("description").nullIfEmpty() ?: manga.description,
            coverUrl = jo.optString("cover").nullIfEmpty() ?: manga.coverUrl,
            state = state,
            rating = jo.optDouble("avgRating", -1.0).takeIf { it >= 0.0 }?.toFloat() ?: manga.rating,
            chapters = chapters,
        )
    }

    private suspend fun loadChapters(slug: String): List<MangaChapter> {
        val collected = mutableListOf<org.json.JSONObject>()
        var page = 1
        while (true) {
            val url = "https://api.magustoon.org/api/v1/series/$slug/chapters?page=$page&perPage=50"
            val json = webClient.httpGet(url).parseJson()
            val data = json.optJSONArray("data") ?: break
            for (i in 0 until data.length()) {
                collected.add(data.getJSONObject(i))
            }
            val next = json.opt("next")
            if (next == null || next == org.json.JSONObject.NULL) break
            val nextPage = (next as? Number)?.toInt() ?: break
            if (nextPage <= page) break
            page = nextPage
        }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        return collected.map { jo ->
            val chapterSlug = jo.getString("slug")
            val chapterUrl = "/series/$slug/$chapterSlug"
            MangaChapter(
                id = jo.getLong("id"),
                title = jo.optString("title").nullIfEmpty(),
                number = jo.optDouble("number", 0.0).toFloat(),
                volume = 0,
                url = chapterUrl,
                scanlator = null,
                uploadDate = dateFormat.parseSafe(jo.optString("createdAt").substringBefore("T")),
                branch = null,
                source = source,
            )
        }.sortedBy { it.number }
    }

    override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
        val url = chapter.url.toAbsoluteUrl(domain)
        val doc = webClient.httpGet(url).parseHtml()
        val primary = doc.select("img.r-page-img").mapNotNull { img -> img.attr("src").nullIfEmpty() }
        val images = if (primary.isNotEmpty()) primary else doc.select("img").mapNotNull { img -> img.attr("src").nullIfEmpty() }.filter { it.contains("media.magustoon.org") }
        return images.map { imageUrl ->
            MangaPage(
                id = generateUid(imageUrl),
                url = imageUrl,
                preview = null,
                source = source,
            )
        }
    }

}
