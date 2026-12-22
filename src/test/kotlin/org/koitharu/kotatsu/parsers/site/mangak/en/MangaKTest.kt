package org.koitharu.kotatsu.parsers.site.mangak.en

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koitharu.kotatsu.parsers.MangaLoaderContext
import org.koitharu.kotatsu.parsers.SourceConfigMock
import org.koitharu.kotatsu.parsers.bitmap.Bitmap
import org.koitharu.kotatsu.parsers.exception.ParseException
import org.koitharu.kotatsu.parsers.model.MangaChapter
import org.koitharu.kotatsu.parsers.model.MangaParserSource

internal class MangaKTest {

	@Test
	fun pagesReadFromPagesField() = runTest {
		val html = """
			<html><body><script id="__NEXT_DATA__" type="application/json">
			{"props":{"pageProps":{"initialChapter":{"pages":[
				{"url":"https://rx.qvzra.org/img1.webp","width":100,"height":200},
				{"url":"https://rx.qvzra.org/img2.webp"}
			]}}}}
			</script></body></html>
		""".trimIndent()
		val context = MockContext(html)
		val parser = MangaK(context)
		context.parser = parser

		val pages = parser.getPages(sampleChapter("/rebirth-monarch-of-the-dead/chapter-0"))
		assertEquals(listOf("https://rx.qvzra.org/img1.webp", "https://rx.qvzra.org/img2.webp"), pages.map { it.url })
	}

	@Test
	fun missingImagesThrows() = runTest {
		val html = """
			<html><body><script id="__NEXT_DATA__" type="application/json">
			{"props":{"pageProps":{"initialChapter":{"id":"x"}}}}
			</script></body></html>
		""".trimIndent()
		val context = MockContext(html)
		val parser = MangaK(context)
		context.parser = parser

		org.junit.jupiter.api.Assertions.assertThrows(ParseException::class.java) {
			runBlocking { parser.getPages(sampleChapter("/rebirth-monarch-of-the-dead/chapter-0")) }
		}
	}

	private fun sampleChapter(url: String) = MangaChapter(
		id = 1L,
		title = "Chapter 1",
		number = 1f,
		volume = 0,
		url = url,
		scanlator = null,
		uploadDate = 0L,
		branch = null,
		source = MangaParserSource.MANGAKIO,
	)

	private class MockContext(private val html: String) : MangaLoaderContext() {
		override val parsers = org.koitharu.kotatsu.parsers.core.ParsersBundleImpl
		lateinit var parser: MangaK
		val requests = ArrayList<okhttp3.Request>()

		override val httpClient: OkHttpClient = OkHttpClient.Builder()
			.addInterceptor { chain -> parser.intercept(chain) }
			.addInterceptor { chain ->
				val req = chain.request()
				requests += req
				Response.Builder()
					.request(req)
					.protocol(Protocol.HTTP_1_1)
					.code(200)
					.message("OK")
					.body(html.toResponseBody("text/html; charset=utf-8".toMediaType()))
					.build()
			}
			.build()

		override val cookieJar: CookieJar = CookieJar.NO_COOKIES

		@Deprecated("Provide a base url")
		override suspend fun evaluateJs(script: String): String? = null

		override suspend fun evaluateJs(baseUrl: String, script: String, timeout: Long): String? = null

		override fun getDefaultUserAgent(): String = "TestAgent/1.0"

		override fun getConfig(source: org.koitharu.kotatsu.parsers.model.MangaSource) = SourceConfigMock()

		override fun createBitmap(width: Int, height: Int): Bitmap = throw UnsupportedOperationException()

		override fun redrawImageResponse(response: Response, redraw: (Bitmap) -> Bitmap): Response = response
	}
}