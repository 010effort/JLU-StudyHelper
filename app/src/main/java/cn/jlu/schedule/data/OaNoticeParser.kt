package cn.jlu.schedule.data

import org.jsoup.Jsoup
import java.time.LocalDate

/**
 * 吉林大学电子校务平台（OA，https://oa.jlu.edu.cn/）「校内通知」列表与详情解析。
 * 列表页：/defaultroot/PortalInformation!jldxList.action?channelId=179577
 *  - 每条通知在 div.li.rel 中：a.font14 为标题（置顶带 <font class="red">[置顶]</font>），
 *    a.column 为发布单位，span.time 为时间（"今天 17:08" / "昨天 14:59" / "2026-12-16"）。
 * 详情页：/defaultroot/PortalInformation!getInformation.action?id=...&channelId=179577
 *  - 标题 .content_t，发布时间/单位 .content_time，正文 .content_font，
 *    附件 .news_aboutFile span[title]（OA 附件通过页面 JS 下载，这里仅保留附件名）。
 */
object OaNoticeParser {
    const val LIST_URL = "https://oa.jlu.edu.cn/defaultroot/PortalInformation!jldxList.action?channelId=179577"
    const val SOURCE_NAME = "电子校务平台（OA）"
    const val CATEGORY = "校内"

    fun parseList(html: String, baseUrl: String = LIST_URL, today: LocalDate = LocalDate.now(), limit: Int = 30): List<Notice> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, baseUrl)
        val out = LinkedHashMap<String, Notice>()
        val items = doc.select("div.li.rel, div.li")
        val now = System.currentTimeMillis()
        for (el in items) {
            val a = el.selectFirst("a.font14[href], a[href*=getInformation]") ?: continue
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            if (!href.contains("getInformation.action")) continue
            val rawTitle = a.text().trim()
            val pinned = rawTitle.startsWith("[置顶]") || el.selectFirst("font.red")?.text()?.contains("置顶") == true
            val title = rawTitle.replace("[置顶]", "").trim()
            if (title.length < 4) continue
            val org = el.selectFirst("a.column")?.text()?.trim().orEmpty()
            val timeText = normalizeSpace(el.selectFirst("span.time")?.text().orEmpty())
            val date = parseTime(timeText, today)
            val summary = listOf(org, timeText).filter { it.isNotBlank() }.joinToString(" · ")
            out.putIfAbsent(href, Notice(
                id = "oa-${href.hashCode()}",
                source = SOURCE_NAME,
                category = CATEGORY,
                title = title,
                url = href,
                publishedAt = date,
                summary = summary,
                isPinned = pinned,
                fetchedAt = now
            ))
            if (out.size >= limit) break
        }
        return out.values.sortedWith(compareByDescending<Notice> { it.isPinned }.thenByDescending { it.publishedAt })
    }

    fun parseDetail(html: String, url: String): NoticeDetail? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html, url)
        val title = doc.selectFirst(".content_t")?.text()?.trim()
            ?: doc.selectFirst("h1, .article-title, title")?.text()?.trim().orEmpty()
        val contentEl = doc.selectFirst(".content_font") ?: doc.selectFirst(".content") ?: return null
        val clean = contentEl.clone()
        clean.select("script,style,noscript,iframe").remove()
        val attachments = doc.select(".news_aboutFile span[title], .news_aboutFile a[href]").mapNotNull { el ->
            val name = el.attr("title").ifBlank { el.text().trim() }
            if (name.isBlank()) null else name
        }.distinct()
        val bodyHtml = clean.html().ifBlank { clean.text() }
        if (bodyHtml.isBlank()) return null
        return NoticeDetail(title.ifBlank { url }, bodyHtml, attachments)
    }

    fun parseTime(raw: String, today: LocalDate = LocalDate.now()): String {
        val t = normalizeSpace(raw)
        if (t.isBlank()) return ""
        val ymd = Regex("(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})").find(t)
        if (ymd != null) {
            return runCatching {
                LocalDate.of(ymd.groupValues[1].toInt(), ymd.groupValues[2].toInt(), ymd.groupValues[3].toInt()).toString()
            }.getOrDefault("")
        }
        val relative = when {
            t.contains("今天") || t.contains("刚刚") || Regex("\\d+\\s*分钟前|\\d+\\s*小时前").containsMatchIn(t) -> today
            t.contains("昨天") -> today.minusDays(1)
            t.contains("前天") -> today.minusDays(2)
            else -> {
                val md = Regex("(?<!\\d)(\\d{1,2})-(\\d{1,2})(?!\\d)").find(t)
                if (md != null) runCatching {
                    var d = LocalDate.of(today.year, md.groupValues[1].toInt(), md.groupValues[2].toInt())
                    if (d.isAfter(today.plusDays(1))) d = d.minusYears(1)
                    d
                }.getOrNull() else null
            }
        }
        return relative?.toString().orEmpty()
    }

    private fun normalizeSpace(s: String): String =
        s.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()
}