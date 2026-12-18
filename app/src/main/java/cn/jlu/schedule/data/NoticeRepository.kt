package cn.jlu.schedule.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

data class NoticeSource(
    val id: String,
    val name: String,
    val category: String,
    val listUrl: String
)

data class NoticeDetail(
    val title: String,
    val html: String,
    val attachments: List<String>
)

class NoticeRepository {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val sources = listOf(
        NoticeSource("jwc", "本科生院", "教务", "https://jwc.jlu.edu.cn/zxzx/tzgg.htm"),
        NoticeSource("jlu", "吉林大学", "学校", "https://www.jlu.edu.cn/index/tzgg.htm"),
        NoticeSource("xsc", "党委学生工作部", "学工", "https://xsc.jlu.edu.cn/index/tzgg.htm"),
        NoticeSource("csw", "软件学院", "学院", "https://csw.jlu.edu.cn/"),
        NoticeSource("oa", OaNoticeParser.SOURCE_NAME, OaNoticeParser.CATEGORY, OaNoticeParser.LIST_URL)
    )

    suspend fun fetchAll(): List<Notice> = withContext(Dispatchers.IO) {
        val out = ArrayList<Notice>()
        sources.forEach { source ->
            val list = runCatching { fetchList(source) }.getOrDefault(emptyList())
            out.addAll(list)
        }
        out
    }

    private fun getHtml(url: String, referer: String? = null): String {
        val builder = Request.Builder().url(url).header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        if (referer != null) builder.header("Referer", referer)
        return http.newCall(builder.get().build()).execute().use { it.body?.string().orEmpty() }
    }

    private fun fetchOaList(source: NoticeSource): List<Notice> {
        val html = getHtml(source.listUrl, "https://oa.jlu.edu.cn/")
        if (html.isBlank()) return emptyList()
        return OaNoticeParser.parseList(html, source.listUrl)
    }

    private fun fetchList(source: NoticeSource): List<Notice> {
        if (source.id == "oa") return fetchOaList(source)
        val req = Request.Builder().url(source.listUrl).header("User-Agent", UA).get().build()
        val html = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, source.listUrl)
        val dateRegex = Regex("(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})")
        val result = LinkedHashMap<String, Notice>()
        val anchors = doc.select("a[href]")
        for (a in anchors) {
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            if (!href.startsWith("http")) continue
            val title = a.text().trim().ifBlank { a.attr("title").trim() }
            if (title.length < 6) continue
            if (!(href.contains("/info/") || href.contains("/content") || href.contains("/tzgg") || href.endsWith(".htm") || href.endsWith(".html"))) continue
            val container = a.parent()?.parent() ?: a.parent() ?: continue
            val text = container.text()
            val m = dateRegex.find(text) ?: continue
            val date = "%s-%02d-%02d".format(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt())
            val summary = text.replace(title, "").replace(m.value, "").trim().take(120)
            val id = "${source.id}-${href.hashCode()}"
            result.putIfAbsent(href, Notice(
                id = id,
                source = source.name,
                category = source.category,
                title = title,
                url = href,
                publishedAt = date,
                summary = summary,
                fetchedAt = System.currentTimeMillis()
            ))
            if (result.size >= 25) break
        }
        return result.values.sortedByDescending { it.publishedAt }
    }

    /** 使用 OA 站内搜索（searchnr/searchlx/searchDate）搜索历史通知，支持分页继续搜索。 */
    suspend fun searchOaHistory(
        keyword: String,
        startPage: Int,
        maxPages: Int = 5,
        searchLx: Int = 0,
        searchDate: String = "",
        excludeUrls: Set<String> = emptySet()
    ): Pair<List<Notice>, Int> = withContext(Dispatchers.IO) {
        val q = keyword.trim()
        if (q.isEmpty()) return@withContext emptyList<Notice>() to startPage
        val found = LinkedHashMap<String, Notice>()
        var page = startPage.coerceAtLeast(1)
        val stopPage = page + maxPages.coerceAtLeast(1) - 1
        val encodedQuery = java.net.URLEncoder.encode(q, "UTF-8")
        val encodedDate = java.net.URLEncoder.encode(searchDate.trim(), "UTF-8")
        val lx = searchLx.coerceIn(0, 2)
        while (page <= stopPage && found.size < 20) {
            val url = "https://oa.jlu.edu.cn/defaultroot/PortalInformation!jldxList.action" +
                "?searchnr=$encodedQuery&searchlx=$lx&searchDate=$encodedDate&startPage=$page"
            val html = runCatching { getHtml(url, "https://oa.jlu.edu.cn/") }.getOrNull().orEmpty()
            if (html.isBlank()) break
            val list = OaNoticeParser.parseList(html, url, limit = 40)
            if (list.isEmpty()) break
            list.filter { it.url !in excludeUrls }
                .forEach { found.putIfAbsent(it.url, it.copy(searchKeyword = q)) }
            page++
        }
        found.values.toList() to page
    }

    suspend fun fetchDetail(url: String): NoticeDetail? = withContext(Dispatchers.IO) {
        runCatching {
            val html = getHtml(url, if (url.contains("oa.jlu.edu.cn")) "https://oa.jlu.edu.cn/" else null)
            if (html.isBlank()) return@runCatching null
            if (url.contains("oa.jlu.edu.cn")) {
                return@runCatching OaNoticeParser.parseDetail(html, url)
            }
            val doc = Jsoup.parse(html, url)
            doc.select("script,style,noscript,iframe").remove()
            val content = doc.selectFirst(".v_news_content, #vsb_content, .wp_articlecontent, .article-content, .content, article")
                ?: doc.body()
            val title = doc.selectFirst("h1, .article-title, title")?.text()?.trim().orEmpty()
            val attachments = doc.select("a[href]").mapNotNull { a ->
                val href = a.absUrl("href")
                val name = a.text().trim()
                if (href.startsWith("http") && Regex("\\.(pdf|docx?|xlsx?|pptx?|zip|rar|7z)$", RegexOption.IGNORE_CASE).containsMatchIn(href)) {
                    if (name.isNotBlank()) "$name|$href" else href
                } else null
            }.distinct()
            val cleaned = content.select("script,style").remove().let { content.html() }
            NoticeDetail(title.ifBlank { url }, cleaned, attachments)
        }.getOrNull()
    }

    companion object {
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    }
}