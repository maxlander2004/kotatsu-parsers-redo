package org.koitharu.kotatsu.parsers.site.en

import org.koitharu.kotatsu.parsers.MangaLoaderContext
import org.koitharu.kotatsu.parsers.MangaSourceParser
import org.koitharu.kotatsu.parsers.config.ConfigKey
import org.koitharu.kotatsu.parsers.core.PagedMangaParser
import org.koitharu.kotatsu.parsers.model.*
import org.koitharu.kotatsu.parsers.util.*
import java.util.*

@MangaSourceParser("MYCOMICLIST", "MyComicList", "en", ContentType.COMICS)
internal class MyComicList(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.MYCOMICLIST, 24) {

	// The old mycomiclist.org host only sends a 301 redirect to comichubfree.com now.
	// Both stay as presets so the source can be switched back from the source settings.
	override val configKeyDomain = ConfigKey.Domain("comichubfree.com", "mycomiclist.org")

	override fun onCreateConfig(keys: MutableCollection<ConfigKey<*>>) {
		super.onCreateConfig(keys)
		keys.add(userAgentKey)
	}

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.UPDATED,
		SortOrder.POPULARITY,
		SortOrder.NEWEST,
		SortOrder.ALPHABETICAL,
	)

	override val filterCapabilities: MangaListFilterCapabilities
		get() = MangaListFilterCapabilities(
			isSearchSupported = true,
		)

	override suspend fun getFilterOptions() = MangaListFilterOptions(
		availableTags = fetchAvailableTags(),
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED),
	)

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val url = buildString {
			append("https://")
			append(domain)
			when {
				!filter.query.isNullOrEmpty() -> {
					append("/comic-search?key=")
					append(filter.query.urlEncoded())
				}

				filter.tags.isNotEmpty() -> {
					append("/")
					append(filter.tags.first().key)
					append("-comic")
				}

				else -> when (order) {
					SortOrder.UPDATED -> append("/hot-comic")
					SortOrder.POPULARITY -> append("/popular-comic")
					SortOrder.NEWEST -> append("/new-comic")
					else -> append("/ongoing-comic")
				}
			}
			if (page > 1) {
				append("?page=")
				append(page)
			}
		}

		val doc = webClient.httpGet(url).parseHtml()
		return doc.select("div.manga-box").map { div ->
			val href = div.selectFirstOrThrow("a").attrAsRelativeUrl("href")
			val img = div.selectFirst("img.lazyload")
			Manga(
				id = generateUid(href),
				url = href,
				publicUrl = href.toAbsoluteUrl(domain),
				title = div.selectFirst("h3 a")?.text().orEmpty(),
				altTitles = emptySet(),
				authors = emptySet(),
				tags = emptySet(),
				rating = RATING_UNKNOWN,
				contentRating = if (isNsfwSource) ContentRating.ADULT else null,
				coverUrl = img?.attrAsAbsoluteUrlOrNull("data-src"),
				state = null,
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = webClient.httpGet(manga.url.toAbsoluteUrl(domain)).parseHtml()
		val author = doc.selectFirst("td:contains(Author:) + td")?.textOrNull()
		return manga.copy(
			tags = doc.select("td:contains(Genres:) + td a").mapToSet { a ->
				MangaTag(
					key = a.attr("href").substringAfterLast('/').substringBefore("-comic"),
					title = a.text().toTitleCase(sourceLocale),
					source = source,
				)
			},
			authors = setOfNotNull(author),
			state = when (doc.selectFirst("td:contains(Status:) + td a")?.text()?.lowercase()) {
				"ongoing" -> MangaState.ONGOING
				"completed" -> MangaState.FINISHED
				else -> null
			},
			description = doc.selectFirst("div.manga-desc p.pdesc")?.html(),
			chapters = doc.select("table.chapter-list tbody tr, table.chapter-list tr").mapChapters(reversed = true) { i, tr ->
				val a = tr.selectFirst("td a") ?: return@mapChapters null
				val href = a.attrAsRelativeUrl("href")
				val name = a.text()
				val date = tr.selectFirst("time")?.attr("datetime")

				MangaChapter(
					id = generateUid(href),
					title = name,
					number = name.substringAfter('#').toFloatOrNull() ?: (i + 1f),
					url = href,
					scanlator = null,
					uploadDate = date?.let { runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH).parse(it)?.time ?: 0L }.getOrDefault(0L) } ?: 0L,
					branch = null,
					source = source,
					volume = 0,
				)
			},
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val fullUrl = chapter.url.toAbsoluteUrl(domain) + "/all"
		val doc = webClient.httpGet(fullUrl).parseHtml()

		return doc.select("img.chapter_img.lazyload").mapNotNull { img ->
			val imageUrl = img.attrOrNull("data-src") ?: return@mapNotNull null
			MangaPage(
				id = generateUid(imageUrl),
				url = imageUrl,
				preview = null,
				source = source,
			)
		}
	}

	private suspend fun fetchAvailableTags(): Set<MangaTag> {
		val doc = webClient.httpGet("https://$domain").parseHtml()
		return doc.select("div.cr-anime-box.genre-box a.genre-name").mapToSet { a ->
			val href = a.attr("href")
			val key = href.substringAfterLast('/').substringBefore("-comic")
			MangaTag(
				key = key,
				title = a.text().toTitleCase(sourceLocale),
				source = source,
			)
		}
	}
}
