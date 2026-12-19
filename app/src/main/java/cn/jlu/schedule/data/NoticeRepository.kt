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

/** 吉林大学各学院官网（用于按学生基本信息中的学院动态增加通知来源，数据来自 jlu.edu.cn 院系设置）。 */
private val COLLEGE_SITES: Map<String, String> = mapOf(
    "哲学社会学院" to "https://zsy.jlu.edu.cn/",
    "文学院" to "https://wxy.jlu.edu.cn/",
    "考古学院" to "https://kgxy.jlu.edu.cn/",
    "历史文化学院" to "https://hac.jlu.edu.cn/",
    "外国语言文化学院" to "https://sflc.jlu.edu.cn/",
    "艺术学院" to "https://art.jlu.edu.cn/",
    "体育学院" to "https://pe.jlu.edu.cn/",
    "经济学院" to "https://jjxy.jlu.edu.cn/",
    "法学院" to "https://law.jlu.edu.cn/",
    "行政学院" to "https://adm.jlu.edu.cn/",
    "商学与管理学院" to "https://sg.jlu.edu.cn/",
    "商学院" to "https://sg.jlu.edu.cn/",
    "管理学院" to "https://sg.jlu.edu.cn/",
    "马克思主义学院" to "https://marx.jlu.edu.cn/",
    "东北亚学院" to "https://nasa.jlu.edu.cn/",
    "东北亚研究院" to "https://nasa.jlu.edu.cn/",
    "公共外交学院" to "https://sipa.jlu.edu.cn/",
    "数学学院" to "https://math.jlu.edu.cn/",
    "物理学院" to "https://phy.jlu.edu.cn/",
    "化学学院" to "https://chem.jlu.edu.cn/",
    "生命科学学院" to "https://life.jlu.edu.cn/",
    "机械与航空航天工程学院" to "https://mae.jlu.edu.cn/",
    "汽车工程学院" to "https://auto.jlu.edu.cn/",
    "材料科学与工程学院" to "https://dmse.jlu.edu.cn/",
    "交通学院" to "https://jt.jlu.edu.cn/",
    "生物与农业工程学院" to "https://cbae.jlu.edu.cn/",
    "仿生科学与工程学院" to "https://cbae.jlu.edu.cn/",
    "卓越工程师学院" to "https://ees.jlu.edu.cn/",
    "电子科学与工程学院" to "https://ee.jlu.edu.cn/",
    "集成电路学院" to "https://ee.jlu.edu.cn/",
    "通信工程学院" to "https://dce.jlu.edu.cn/",
    "计算机科学与技术学院" to "https://ccst.jlu.edu.cn/",
    "计算机学院" to "https://ccst.jlu.edu.cn/",
    "软件学院" to "https://csw.jlu.edu.cn/",
    "地球科学学院" to "https://geo.jlu.edu.cn/",
    "地球探测科学与技术学院" to "https://gest.jlu.edu.cn/",
    "建设工程学院" to "https://const.jlu.edu.cn/",
    "新能源与环境学院" to "https://cer.jlu.edu.cn/",
    "仪器科学与电气工程学院" to "https://ciee.jlu.edu.cn/",
    "基础医学院" to "https://medicine.jlu.edu.cn/",
    "公共卫生学院" to "https://sph.jlu.edu.cn/",
    "药学院" to "https://yxy.jlu.edu.cn/",
    "护理学院" to "https://hlxy.jlu.edu.cn/",
    "白求恩第一临床医学院" to "https://www.jdyy.cn/",
    "白求恩第二临床医学院" to "https://www.jdey.com.cn/",
    "白求恩第三临床医学院" to "https://www.zrlyyy.com/index.html",
    "白求恩口腔医学院" to "https://jdkq.jlu.edu.cn/",
    "口腔医学院" to "https://jdkq.jlu.edu.cn/",
    "动物医学学院" to "https://dwyx.jlu.edu.cn/",
    "植物科学学院" to "https://zky.jlu.edu.cn/",
    "动物科学学院" to "https://dwkx.jlu.edu.cn/",
    "食品科学与工程学院" to "https://spxy.jlu.edu.cn/",
    "人工智能学院" to "https://sai.jlu.edu.cn/",
    "国际教育学院" to "http://cie.jlu.edu.cn/",
    "国际语言学院" to "http://gjyyxy.jlu.edu.cn/",
    "预科教育学院" to "https://ykjy.jlu.edu.cn/"
)

private val COLLEGE_ALIASES = setOf("商学院", "管理学院", "计算机学院", "口腔医学院", "东北亚研究院")

/** 已知学院列表（用于通知页选择指定学院单独获取通知；无官网映射的学院会在获取时跳过）。 */
val knownCollegeNames: List<String> = COLLEGE_SITES.keys.filter { it !in COLLEGE_ALIASES }

fun collegeSiteUrl(college: String): String? {
    val raw = college.trim()
    if (raw.isEmpty()) return null
    val normalized = raw.replace("吉林大学", "").trim()
    COLLEGE_SITES[raw]?.let { return it }
    COLLEGE_SITES[normalized]?.let { return it }
    val compact = normalized.replace("、", "").replace(" ", "")
    return COLLEGE_SITES.entries.firstOrNull { (k, _) -> compact.contains(k) }?.value
}

fun collegeNoticeSource(college: String): NoticeSource? {
    val url = collegeSiteUrl(college) ?: return null
    val name = college.trim().replace("吉林大学", "").ifBlank { "学院" }
    return NoticeSource("college", name, "学院", url)
}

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
        NoticeSource("oa", OaNoticeParser.SOURCE_NAME, OaNoticeParser.CATEGORY, OaNoticeParser.LIST_URL)
    )

    suspend fun fetchAll(college: String = ""): List<Notice> = withContext(Dispatchers.IO) {
        val out = ArrayList<Notice>()
        val active = LinkedHashMap<String, NoticeSource>()
        val dynamic = collegeNoticeSource(college)
        // 学院官网来源优先（列表页结构兼容时即可抓到学院通知），其余通用来源随后按 URL 去重
        if (dynamic != null) active[dynamic.listUrl] = dynamic
        sources.forEach { active.putIfAbsent(it.listUrl, it) }
        active.values.forEach { source ->
            val list = runCatching { fetchList(source) }.getOrDefault(emptyList())
            out.addAll(list)
        }
        out
    }

    /** 单独获取指定学院官网通知；学院不存在或无官网映射时返回空列表（调用方据此跳过/提示）。 */
    suspend fun fetchCollegeNotices(college: String): List<Notice> = withContext(Dispatchers.IO) {
        val source = collegeNoticeSource(college) ?: return@withContext emptyList()
        runCatching { fetchList(source) }.getOrDefault(emptyList())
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
        val html = runCatching { getHtml(source.listUrl) }.getOrNull().orEmpty()
        if (html.isBlank()) return emptyList()
        var list = parseNoticeListHtml(html, source, source.listUrl)
        // 学院官网首页通知通常只有 4 条且可能只有月-日，尝试自动发现「学院通知/通知公告」列表页补充
        if (list.size < 5 && (source.category == "学院" || source.id == "college")) {
            val doc = Jsoup.parse(html, source.listUrl)
            val candidates = doc.select("a[href]").mapNotNull { a ->
                val href = a.absUrl("href").ifBlank { a.attr("href") }
                if (!href.startsWith("http") || href == source.listUrl) return@mapNotNull null
                val lower = href.lowercase()
                if (lower.contains("xytz") || lower.contains("tzgg") || lower.contains("jbtz") ||
                    lower.contains("xbtz") || lower.contains("ybtz") || lower.contains("gonggao") ||
                    lower.contains("/notice")
                ) href else null
            }.distinct().take(3)
            for (candidate in candidates) {
                val listHtml = runCatching { getHtml(candidate, source.listUrl) }.getOrNull().orEmpty()
                if (listHtml.isBlank()) continue
                val parsed = parseNoticeListHtml(listHtml, source, candidate)
                if (parsed.isNotEmpty()) {
                    list = parsed
                    break
                }
            }
        }
        return list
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
        private val fullDateRegex = Regex("(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})")
        private val shortDateRegex = Regex("(?:^|[\\s\\[【(（])(\\d{1,2})[-/.月](\\d{1,2})(?=$|[\\s\\]】）])")
        private val monthDayRegex = Regex("(\\d{1,2})[-/.月](\\d{1,2})")

        internal fun parseNoticeDate(text: String, now: java.time.LocalDate = java.time.LocalDate.now()): String? {
            val t = text.trim()
            fullDateRegex.find(t)?.let { m ->
                return "%s-%02d-%02d".format(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt())
            }
            val m = shortDateRegex.find(t) ?: return null
            val month = m.groupValues[1].toIntOrNull() ?: return null
            val day = m.groupValues[2].toIntOrNull() ?: return null
            var d = runCatching { java.time.LocalDate.of(now.year, month, day) }.getOrNull() ?: return null
            if (d.isAfter(now.plusDays(31))) d = d.minusYears(1)
            return d.toString()
        }

        internal fun parseNoticeListHtml(
            html: String,
            source: NoticeSource,
            baseUrl: String = source.listUrl,
            now: java.time.LocalDate = java.time.LocalDate.now()
        ): List<Notice> {
            val doc = Jsoup.parse(html, baseUrl)
            val result = LinkedHashMap<String, Notice>()
            fun findDateForAnchor(a: Element): Pair<String, Element>? {
                // 优先在 1~3 层祖先里找带日期 class 的元素（仅限只包含 1~2 个链接的条目容器，防止 ul 命中首条日期）
                var p: Element? = a.parent()
                var depth = 0
                while (p != null && depth < 3) {
                    if (p.tagName() !in setOf("ul", "ol", "tbody", "table", "body", "html") &&
                        p.select("a[href]").size <= 2
                    ) {
                        val dateEl = p.selectFirst(".time, .date, .rq, .list-date, .pubtime, time, [class*=time], [class*=date]")
                        val dt = dateEl?.let { parseNoticeDate(it.text(), now) }
                        if (!dt.isNullOrBlank()) return dt to p
                    }
                    p = p.parent()
                    depth++
                }
                // 兜底：向祖先（最多 4 层）找完整日期/月-日，仍排除包含多个链接的大容器
                p = a.parent()
                depth = 0
                while (p != null && depth < 4) {
                    if (p.tagName() !in setOf("ul", "ol", "tbody", "table", "body", "html") &&
                        p.select("a[href]").size <= 2
                    ) {
                        parseNoticeDate(p.text(), now)?.let { return it to p }
                    }
                    p = p.parent()
                    depth++
                }
                return null
            }

            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href").ifBlank { a.attr("href") }
                if (!href.startsWith("http")) continue
                if (href == baseUrl || href == source.listUrl) continue
                val title = a.text().replace(Regex("\\s+"), " ").trim().ifBlank { a.attr("title").trim() }
                if (title.length < 6) continue
                val lower = href.lowercase()
                if (!(lower.contains("/info/") || lower.contains("/content") || lower.contains("/tzgg") ||
                        lower.contains("/xytz") || lower.contains("/jbtz") || lower.contains("/xbtz") ||
                        lower.contains("/ybtz") || lower.endsWith(".htm") || lower.endsWith(".html"))
                ) continue
                val found = findDateForAnchor(a) ?: continue
                val date = found.first
                val container = found.second
                val summary = container.text().replace(title, "").trim().take(120)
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
                if (result.size >= 30) break
            }
            return result.values.sortedByDescending { it.publishedAt }
        }
    }
}