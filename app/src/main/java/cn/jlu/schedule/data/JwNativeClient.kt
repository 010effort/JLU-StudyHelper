package cn.jlu.schedule.data

import cn.jlu.schedule.auth.CasClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.Request
import java.util.Locale

class SessionExpiredException(message: String = "教务会话已过期，请重新登录") : Exception(message)

data class ScheduleFetchResult(val term: String, val courses: List<CourseSection>)

/** 学生基本信息（来自教务「学生基本信息」页面：姓名、学号、现在年级、学院、专业）。 */
data class StudentProfile(
    val name: String = "",
    val studentId: String = "",
    val grade: String = "",
    val college: String = "",
    val major: String = ""
)

/**
 * 吉大教务（iedu.jlu.edu.cn 金智 EMAP）原生 HTTP 客户端。
 * 接口路径、参数与字段映射参考：
 *  - SuperJLU-atlas/jlu_toolkit/endpoints.py + jwxt.py + exams.py + rooms.py
 *  - JFyuhong/JLU_schedule/remote/ScheduleRemoteSource.kt + parser/GradeTranscriptParser.kt + ExamScheduleParser.kt
 */
class JwNativeClient(private val cas: CasClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val base = "https://iedu.jlu.edu.cn"

    /** 最近一次接口返回中携带的学号（考试/成绩/学业完成行内 XH），用于推算入学年份。 */
    @Volatile
    var lastStudentId: String = ""
        private set

    private fun rememberStudentId(row: JsonObject) {
        val xh = row.str("XH")
        if (xh.isNotBlank() && xh.any { it.isDigit() }) lastStudentId = xh
    }

    private data class AppRef(val index: String) {
        /** 对齐 SuperJLU endpoints.REFERER：模块接口 Referer 为应用入口页 + ?EMAP_LANG=zh。 */
        val referer: String get() = "$index?EMAP_LANG=zh"
    }

    private val wdkb = AppRef("$base/jwapp/sys/wdkb/*default/index.do")
    private val cjcx = AppRef("$base/jwapp/sys/cjcx/*default/index.do")
    private val examApp = AppRef("$base/jwapp/sys/studentWdksapApp/*default/index.do")
    private val kxjas = AppRef("$base/jwapp/sys/kxjas/*default/index.do")
    private val xywccx = AppRef("$base/jwapp/sys/xywccx/*default/index.do")
    private val xsfacx = AppRef("$base/jwapp/sys/xsfacx/*default/index.do")
    private val xsjbxxgl = AppRef("$base/jwapp/sys/xsjbxxgl/*default/index.do")
    private val jcgl = AppRef("$base/jwapp/sys/jcgl/*default/index.do")

    // ---------------- 会话与应用上下文 ----------------

    /**
     * 对应 SuperJLU enter_emap_app：
     * 1) 先访问门户补齐通用 Cookie；2) GET 应用入口激活 _WEU；3) 再以应用入口为 Referer 访问门户；
     * 4) 若仍拿不到 _WEU 或入口被踢到 CAS，则用 CAS TGC 对「该应用入口」显式换票后再进。
     */
    private suspend fun ensureApp(app: AppRef): Boolean = withContext(Dispatchers.IO) {
        enterApp(app, allowRefresh = true)
    }

    /**
     * 有隐藏 WebView 页面内请求通道时，跳过 OkHttp 的原生入口探测——
     * 入口页直接由隐藏 WebView 以浏览器身份加载，网关只放行页面自身的请求。
     */
    private suspend fun requireApp(app: AppRef): Boolean {
        if (JwWebBridge.fetcher != null) return true
        return ensureApp(app)
    }

    private suspend fun enterApp(app: AppRef, allowRefresh: Boolean): Boolean {
        runCatching { getRaw("$base/", "https://iedu.jlu.edu.cn/") }
        runCatching { getRaw(CasClient.PORTAL_URL, "$base/") }
        var ok = getAppIndex(app)
        if (!ok && allowRefresh) {
            if (cas.refreshViaCas(app.index)) ok = getAppIndex(app)
        }
        if (!ok) return false
        // 部分部署会在门户请求时补写通用 Cookie
        runCatching { getRaw(CasClient.PORTAL_URL, app.index) }
        if (!hasWeuCookie() && allowRefresh) {
            // 入口页 200 但没有换到 _WEU：显式走一次 CAS 换票
            if (cas.refreshViaCas(app.index)) {
                ok = getAppIndex(app)
                runCatching { getRaw(CasClient.PORTAL_URL, app.index) }
            }
        }
        return ok
    }

    private fun getRaw(url: String, referer: String): Pair<Int, String>? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", CasClient.UA)
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Upgrade-Insecure-Requests", "1")
            .get().build()
        cas.webClient.newCall(req).execute().use { resp -> resp.code to resp.body?.string().orEmpty() }
    }.getOrNull()

    private fun getAppIndex(app: AppRef): Boolean {
        val req = Request.Builder().url(app.index).header("User-Agent", CasClient.UA)
            .header("Referer", CasClient.PORTAL_URL)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Upgrade-Insecure-Requests", "1")
            .get().build()
        return runCatching {
            cas.webClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 403) return@use false
                resp.request.url.host == CasClient.IEDU_HOST && resp.code in 200..299 &&
                    !looksLikeLogin(resp.request.url.toString(), body)
            }
        }.getOrDefault(false)
    }

    private fun hasWeuCookie(): Boolean =
        cas.cookieJar.all().any { it.domain.contains(CasClient.IEDU_HOST) && it.name.equals("_WEU", ignoreCase = true) }

    private fun looksLikeLogin(finalUrl: String, text: String): Boolean {
        val host = finalUrl.substringAfter("://").substringBefore('/').substringBefore(':')
        if (host == "cas.jlu.edu.cn") return true
        val head = text.take(8192).lowercase()
        return head.contains("id=\"loginform\"") || head.contains("id='loginform'") ||
            text.contains("二次认证") || (head.contains("/tpass/login") && head.contains("password"))
    }

    private suspend fun postFormSuspend(app: AppRef, path: String, fields: List<Pair<String, String>>, retried: Boolean = false): JsonObject {
        val url = base + path
        val fetcher = JwWebBridge.fetcher
        var webError: String? = null

        // ---------- 通道一：激活应用入口 + 同源隐藏页内 XHR（对齐 JLU_schedule） ----------
        if (fetcher != null) {
            // ① 原生 HTTP 带 CookieManager 的浏览器 Cookie GET 应用入口：校验 200/iedu，并让服务端签发该应用的 _WEU
            val activation = withContext(Dispatchers.IO) {
                runCatching { fetcher.activateApp(app.index, force = retried) }.getOrNull()
            }
            when {
                activation == null -> webError = "应用入口激活异常"
                activation.status == 401 -> {
                    if (!retried && withContext(Dispatchers.IO) { cas.refreshViaCas(app.index) }) {
                        withContext(Dispatchers.Main.immediate) {
                            cas.syncJarToWebView()
                            fetcher.invalidate()
                        }
                        return postFormSuspend(app, path, fields, true)
                    }
                    throw SessionExpiredException()
                }
                activation.status == 200 -> {
                    // ② 在 origin 为 iedu 的轻量页面内 POST 表单（Cookie/Origin/Referer 由浏览器内核生成）
                    val result = fetcher.postForm(
                        indexUrl = app.index,
                        url = url,
                        fields = fields,
                        forceReload = retried,
                        timeoutMs = if (path.contains("xscjcx")) 60_000L else 40_000L
                    )
                    when {
                        result.error != null -> webError = "页面内请求失败：${result.error}"
                        result.status == 401 || looksLikeLogin(result.finalUrl, result.body) -> {
                            if (!retried && withContext(Dispatchers.IO) { cas.refreshViaCas(app.index) }) {
                                withContext(Dispatchers.Main.immediate) {
                                    cas.syncJarToWebView()
                                    fetcher.invalidate()
                                }
                                return postFormSuspend(app, path, fields, true)
                            }
                            throw SessionExpiredException()
                        }
                        result.status in 200..299 -> {
                            val obj = runCatching { json.parseToJsonElement(result.body).jsonObject }.getOrNull()
                            if (obj != null) {
                                withContext(Dispatchers.IO) { runCatching { cas.importWebViewCookies() } }
                                return obj
                            }
                            webError = "页面内请求返回非 JSON：${responseSnippet(result.body)}"
                        }
                        else -> {
                            webError = "页面内请求 HTTP ${result.status}：${responseSnippet(result.body)}"
                            // 403：清掉入口缓存，下一轮重新激活 _WEU
                            if (result.status == 403) {
                                withContext(Dispatchers.IO) { runCatching { fetcher.activateApp(app.index, force = true) } }
                                withContext(Dispatchers.Main.immediate) { fetcher.invalidate() }
                            }
                        }
                    }
                }
                else -> webError = "应用入口 HTTP ${activation.status}${activation.error?.let { "：$it" }.orEmpty()}：${responseSnippet(activation.body)}"
            }
        }

        // ---------- 通道二：原生 OkHttp（对齐 SuperJLU：CookieJar 按域/路径自动匹配，不手拼 Cookie 头、不混入 CAS 域 Cookie） ----------
        val nativeRes = runCatching { withContext(Dispatchers.IO) { nativePostOnce(app, url, fields) } }
        nativeRes.getOrNull()?.let { return it }
        val nativeErr = nativeRes.exceptionOrNull()
        if (nativeErr is SessionExpiredException) {
            if (!retried && withContext(Dispatchers.IO) { cas.refreshViaCas(app.index) }) {
                fetcher?.let { f ->
                    withContext(Dispatchers.Main.immediate) {
                        cas.syncJarToWebView()
                        f.invalidate()
                    }
                }
                return postFormSuspend(app, path, fields, true)
            }
            throw SessionExpiredException()
        }
        // 403 且尚未重试：用 CAS TGC 对应用入口显式换票，同步 Cookie 到 WebView 后再试一轮
        val got403 = webError?.contains("403") == true || nativeErr?.message?.contains("403") == true
        if (!retried && got403 && withContext(Dispatchers.IO) { cas.refreshViaCas(app.index) }) {
            withContext(Dispatchers.Main.immediate) {
                cas.syncJarToWebView()
                fetcher?.invalidate()
            }
            return postFormSuspend(app, path, fields, true)
        }
        val detail = listOfNotNull(
            webError?.let { "Web通道：$it" },
            fetcher?.lastPageInfo?.takeIf { it.isNotBlank() && webError != null }?.let { "入口：$it" },
            nativeErr?.message?.takeIf { it.isNotBlank() }?.let { "原生通道：$it" }
        ).joinToString("；")
        throw Exception(detail.ifBlank { "教务请求失败（无可用通道）" })
    }

    private suspend fun nativePostOnce(app: AppRef, url: String, fields: List<Pair<String, String>>): JsonObject {
        // 从 CookieManager 导入最新浏览器 Cookie，保持 jar 与 WebView 一致（如活跃的 _WEU）
        withContext(Dispatchers.IO) { runCatching { cas.importWebViewCookies() } }
        if (!ensureApp(app)) throw Exception("无法进入应用入口（原生通道）")
        val builder = FormBody.Builder()
        fields.forEach { builder.add(it.first, it.second) }
        // 注意：不手动设置 Cookie 头，由 PersistentCookieJar 按 URL 域/路径匹配自动附加
        val reqBuilder = Request.Builder().url(url).header("User-Agent", CasClient.UA)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", base)
            .header("Referer", app.referer)
            .post(builder.build())
        cas.webClient.newCall(reqBuilder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 403) throw Exception("HTTP 403（已进应用入口，网关仍拒绝；${responseSnippet(text)}）")
            if (looksLikeLogin(resp.request.url.toString(), text)) throw SessionExpiredException()
            if (resp.code != 200) throw Exception("HTTP ${resp.code}：${responseSnippet(text)}")
            return runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw Exception("返回非 JSON：${responseSnippet(text)}") }
        }
    }

    private fun responseSnippet(text: String): String {
        val plain = text
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return plain.take(140).ifBlank { text.take(80) }
    }

    private fun rows(data: JsonObject, key: String): List<JsonObject> {
        val block = data["datas"]?.let { it as? JsonObject }?.get(key) as? JsonObject ?: return emptyList()
        val arr = block["rows"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it as? JsonObject }
    }

    private fun firstRows(data: JsonObject): List<JsonObject> {
        val datas = data["datas"] as? JsonObject ?: return emptyList()
        datas.values.forEach { v ->
            val arr = (v as? JsonObject)?.get("rows") as? JsonArray
            if (arr != null && arr.isNotEmpty()) return arr.mapNotNull { it as? JsonObject }
        }
        return emptyList()
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k]
            if (v is JsonPrimitive) {
                val s = v.contentOrNull
                if (!s.isNullOrBlank() && s != "null") {
                    return if (s.endsWith(".0") && s.dropLast(2).toDoubleOrNull() != null) s.dropLast(2) else s.trim()
                }
            }
        }
        return ""
    }

    private fun JsonObject.dbl(vararg keys: String): Double? =
        str(*keys).toDoubleOrNull()

    // ---------------- 学期 / 课表 ----------------

    /** 读取教务「学生基本信息」：姓名、学号、现在年级、学院、专业（不再读取页面右上角）。 */
    suspend fun fetchStudentProfile(): StudentProfile {
        var name = ""
        var xh = ""
        var grade = ""
        var college = ""
        var major = ""

        fun hasChinese(s: String): Boolean = s.any { it in '\u4e00'..'\u9fff' }

        fun mergeRow(row: JsonObject?) {
            if (row == null) return
            rememberStudentId(row)
            if (name.isBlank()) name = row.str("XM", "XSXM")
            if (xh.isBlank()) xh = row.str("XH")
            if (grade.isBlank()) {
                grade = row.str(
                    "XZNJ_DISPLAY", "XZNJMC", "XZNJ", "XJNJ_DISPLAY", "XJNJ",
                    "NJMC", "NJDM_DISPLAY", "NJDM", "SZNJ_DISPLAY", "SZNJ", "现在年级", "所处年级"
                )
            }
            if (college.isBlank()) {
                // 优先显示值字段；YXDM/YXMC 只有包含中文时才当作学院名称（避免拿到数字代码）
                val candidates = listOf("YXDM_DISPLAY", "YXMC", "DWMC", "YXBMC", "XYMC", "YXDM", "学院")
                for (key in candidates) {
                    val v = row.str(key)
                    if (v.isNotBlank() && (key.contains("DISPLAY") || key.contains("MC") || hasChinese(v))) {
                        college = v
                        break
                    }
                }
            }
            if (major.isBlank()) {
                val candidates = listOf("ZYDM_DISPLAY", "ZYMC", "ZYBMC", "ZYDM", "专业")
                for (key in candidates) {
                    val v = row.str(key)
                    if (v.isNotBlank() && (key.contains("DISPLAY") || key.contains("MC") || hasChinese(v))) {
                        major = v
                        break
                    }
                }
            }
        }

        // ① 学生基本信息页面（xsjbxxgl/cxxsjbxxlb.do）
        runCatching {
            val d = postFormSuspend(
                xsjbxxgl,
                "/jwapp/sys/xsjbxxgl/modules/xsjbxx/cxxsjbxxlb.do",
                listOf("pageSize" to "10", "pageNumber" to "1")
            )
            val row = rows(d, "cxxsjbxxlb").firstOrNull()
                ?: rows(d, "cxxsjbxx").firstOrNull()
                ?: firstRows(d).firstOrNull()
            mergeRow(row)
        }
        // ② 学业完成应用的学生信息（xywccx/cxxsjbxx.do）
        if (name.isBlank() || xh.isBlank() || grade.isBlank() || college.isBlank() || major.isBlank()) {
            runCatching {
                val d = postFormSuspend(
                    xywccx, "/jwapp/sys/xywccx/modules/xywccx/cxxsjbxx.do",
                    listOf("pageSize" to "10", "pageNumber" to "1")
                )
                val row = rows(d, "cxxsjbxx").firstOrNull() ?: firstRows(d).firstOrNull()
                mergeRow(row)
            }
        }
        // ③ 个人培养方案信息兜底（仅补姓名、学号）
        if (name.isBlank() || xh.isBlank()) {
            runCatching {
                val d = postFormSuspend(xsfacx, "/jwapp/sys/xsfacx/modules/pyfacxepg/grpyfacx.do", emptyList())
                val row = rows(d, "grpyfacx").firstOrNull() ?: firstRows(d).firstOrNull()
                mergeRow(row)
            }
        }
        if (xh.isNotBlank()) lastStudentId = xh
        val normalizedGrade = grade.trim().let { g ->
            if (g.matches(Regex("\\d{4}"))) "${g}级" else g
        }
        return StudentProfile(
            name = name.trim(),
            studentId = xh.trim(),
            grade = normalizedGrade,
            college = college.trim(),
            major = major.trim()
        )
    }

    /** 读取当前学期代码；失败返回 null。 */
    suspend fun currentSemester(): String? {
        if (!requireApp(wdkb)) return null
        return currentSemesterInternal()
    }

    private suspend fun currentSemesterInternal(): String? {
        val data = postFormSuspend(wdkb, "/jwapp/sys/wdkb/modules/jshkcb/dqxnxq.do", emptyList())
        return rows(data, "dqxnxq").firstOrNull()?.str("DM")?.takeIf { it.isNotBlank() }
    }

    suspend fun fetchSchedule(xnxqdm: String? = null): ScheduleFetchResult {
        if (!requireApp(wdkb)) throw SessionExpiredException("无法进入课表应用入口（缺少 _WEU），请重新登录")
        val term = xnxqdm?.takeIf { it.isNotBlank() } ?: currentSemesterInternal() ?: throw Exception("无法取得当前学期代码")
        val data = postFormSuspend(wdkb, "/jwapp/sys/wdkb/modules/xskcb/cxxszhxqkb.do", listOf("XNXQDM" to term))
        val list = rows(data, "cxxszhxqkb")
        val grouped = LinkedHashMap<String, CourseSection>()
        list.forEach { row ->
            val name = row.str("KCM")
            if (name.isBlank()) return@forEach
            val teacher = cleanTeacher(row.str("SKJS"))
            val kch = row.str("KCH").ifBlank { name }
            val jxbid = row.str("JXBID")
            val key = "$kch|$jxbid|$teacher|$name"
            // 优先使用结构化字段 SKZC(位串)/SKXQ/KSJC/JSJC；缺失时回退解析 YPSJDD 文本
            val weekday = row.str("SKXQ").toIntOrNull()
            val start = row.str("KSJC").toIntOrNull()
            val end = row.str("JSJC").toIntOrNull() ?: start
            val weeks = parseSkzc(row.str("SKZC"))
            val meetings: List<Meeting> = when {
                weeks.isNotEmpty() && weekday != null && start != null && weekday in 1..7 -> listOf(
                    Meeting(weeksToRaw(weeks), weekday, minOf(start, end ?: start), maxOf(start, end ?: start),
                        row.str("JASMC").ifBlank { "待定" }, teacher)
                )
                else -> JwParsers.parseYPSJDD(row.str("YPSJDD"), teacher)
            }
            if (meetings.isEmpty()) return@forEach
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = CourseSection(
                    id = "native-$term-$kch-${jxbid.ifBlank { teacher.hashCode().toString() }}",
                    semesterId = term,
                    courseCode = kch,
                    name = name,
                    teacher = teacher,
                    credits = row.dbl("XF") ?: 0.0,
                    nature = row.str("KCXZMC", "KCXZ_DISPLAY", "KCTXMC").ifBlank { "必修" },
                    meetings = meetings,
                    jxbid = jxbid
                )
            } else {
                grouped[key] = existing.copy(meetings = (existing.meetings + meetings).distinct())
            }
        }
        var sections = grouped.values.toList()
        // 课表接口不含调课结果：合并个人调课/停课/补课/换教室（失败不影响主课表）
        val adjustments = runCatching { fetchAdjustments(term) }.getOrElse { emptyList() }
        sections = runCatching { ScheduleAdjust.merge(sections, adjustments) }.getOrDefault(sections)
        return ScheduleFetchResult(term, sections)
    }

    /** 读取 wdkb 个人调课课程 xsdkkc.do（字段与合并规则对齐 SuperJLU adjust.py）。 */
    private suspend fun fetchAdjustments(term: String): List<ScheduleAdjust.Adjustment> {
        val data = postFormSuspend(wdkb, "/jwapp/sys/wdkb/modules/xskcb/xsdkkc.do",
            listOf("XNXQDM" to term, "*order" to "-SQSJ"))
        val list = rows(data, "xsdkkc")
        if (list.isEmpty()) return emptyList()
        return list.mapNotNull { row ->
            runCatching { ScheduleAdjust.parseRow(row) }.getOrNull()
        }
    }

    private fun parseSkzc(skzc: String): List<Int> = JluCodec.parseSkzc(skzc)

    private fun weeksToRaw(weeks: List<Int>): String = JluCodec.weeksToRaw(weeks)

    private fun cleanTeacher(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.split(",").mapNotNull { part ->
            part.split("/").firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        }.joinToString(",")
    }

    // ---------------- 成绩 ----------------

    suspend fun fetchGrades(): List<GradeRecord> {
        if (!requireApp(cjcx)) throw SessionExpiredException("无法进入成绩应用入口（缺少 _WEU），请重新登录")
        val querySetting = """[{"name":"SFYX","caption":"是否有效","linkOpt":"AND","builderList":"cbl_m_List","builder":"m_value_equal","value":"1","value_display":"是"},{"name":"SHOWMAXCJ","caption":"显示最高成绩","linkOpt":"AND","builderList":"cbl_m_List","builder":"m_value_equal","value":"0","value_display":"否"}]"""
        val fields = listOf(
            "querySetting" to querySetting,
            "*order" to "-XNXQDM,-KCH,-KXH",
            "pageSize" to "1000",
            "pageNumber" to "1"
        )
        var data = postFormSuspend(cjcx, "/jwapp/sys/cjcx/modules/cjcx/xscjcx.do", fields)
        var list = rows(data, "xscjcx")
        if (list.isEmpty()) {
            data = postFormSuspend(cjcx, "/jwapp/sys/cjcx/modules/cjcx/xscjcx.do", listOf(
                "querySetting" to "[]", "*order" to "-XNXQDM,-KCH,-KXH", "pageSize" to "1000", "pageNumber" to "1"
            ))
            list = rows(data, "xscjcx")
        }
        return list.mapIndexedNotNull { idx, row ->
            rememberStudentId(row)
            val name = row.str("KCM")
            val credit = row.dbl("XF") ?: 0.0
            if (name.isBlank() || credit <= 0.0) return@mapIndexedNotNull null
            val scoreText = row.str("ZCJ", "XSZCJMC", "DJCJMC")
            if (scoreText.isBlank()) return@mapIndexedNotNull null
            val scoreNum = scoreText.toDoubleOrNull()
            val gpa = row.dbl("XFJD", "JD", "CJJD", "KCJD")
            val passed = when {
                scoreNum != null -> scoreNum >= 60.0
                else -> !(scoreText.contains("不及格") || scoreText.contains("未通过") || scoreText.contains("不合格"))
            }
            val nature = row.str("KCXZDM_DISPLAY", "KCXZMC", "KCXZ_DISPLAY", "KCXZ").substringBefore("-").ifBlank { "必修" }
            val semester = row.str("XNXQDM")
            GradeRecord(
                id = "native-$idx-${row.str("KCH").ifBlank { name }}-${semester.hashCode()}",
                semester = semester,
                courseCode = row.str("KCH").ifBlank { name },
                courseName = name,
                credit = credit,
                score = scoreNum,
                scoreText = scoreText,
                gpa = gpa ?: if (scoreNum != null) cn.jlu.schedule.domain.GpaLogic.gradePointFromScore(scoreNum) else null,
                nature = nature,
                passed = passed,
                retake = row.str("KCXZDM", "KCXZ").contains("重修") || row.str("CJBZ", "BZ").contains("重修")
            )
        }.distinctBy { it.courseCode + it.courseName + it.semester }
    }

    // ---------------- 考试 ----------------

    suspend fun fetchExams(xnxqdm: String? = null): List<Exam> {
        if (!requireApp(examApp)) throw SessionExpiredException("无法进入考试应用入口（缺少 _WEU），请重新登录")
        val term = xnxqdm?.takeIf { it.isNotBlank() } ?: currentSemesterInternal().orEmpty()
        val attempts = listOf(
            // 对齐 SuperJLU jwxt.fetch_exams：cxxsksap.do 用 requestParamStr，wdksap.do 用平铺字段
            Pair(
                "/jwapp/sys/studentWdksapApp/WdksapController/cxxsksap.do",
                listOf("requestParamStr" to """{"XNXQDM":"$term","*order":"-KSRQ,-KSSJMS"}""")
            ),
            Pair(
                "/jwapp/sys/studentWdksapApp/modules/wdksap/wdksap.do",
                listOf("XNXQDM" to term, "*order" to "-KSRQ,-KSSJMS")
            )
        )
        val keys = listOf("cxxsksap", "wdksap")
        var lastError = "无响应"
        for ((idx, item) in attempts.withIndex()) {
            val (path, fields) = item
            try {
                val data = postFormSuspend(examApp, path, fields)
                val list = rows(data, keys[idx]).ifEmpty { rows(data, keys[1 - idx]) }.ifEmpty { firstRows(data) }
                if (list.isEmpty()) { lastError = "$path 返回空"; continue }
                val exams = list.mapIndexedNotNull { i, row -> parseExamRow(row, term, i) }
                if (exams.isNotEmpty()) return exams
                lastError = "$path 无有效考试行"
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: "异常"
            }
        }
        throw Exception("考试安排获取失败：$lastError")
    }

    private fun parseExamRow(row: JsonObject, term: String, idx: Int): Exam? {
        rememberStudentId(row)
        val name = row.str("KCM", "KCMC")
        if (name.isBlank()) return null
        val timeText = row.str("KSSJMS", "KSSJ")
        val (parsedStart, parsedEnd) = JluCodec.parseKssjms(timeText)
        var start = parsedStart
        val end = parsedEnd
        if (start.isBlank()) {
            val ksrq = row.str("KSRQ").take(10)
            if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(ksrq)) start = "$ksrq 00:00"
        }
        val location = row.str("JASMC", "KSCDMC", "KSDD").ifBlank { "待定" }
        return Exam(
            id = "native-exam-$term-$idx-${name.hashCode()}",
            semesterId = term,
            courseName = name,
            startTime = start,
            endTime = end,
            room = location,
            seatNo = row.str("ZWH"),
            type = row.str("KSMC", "KSLX").ifBlank { "考试" },
            note = timeText
        )
    }

    // ---------------- 空闲教室 ----------------

    suspend fun fetchClassrooms(date: String, startPeriod: Int?, endPeriod: Int?): List<ClassroomRoom> {
        if (!requireApp(kxjas)) throw SessionExpiredException("无法进入空教室应用入口（缺少 _WEU），请重新登录")
        val fields = ArrayList<Pair<String, String>>()
        if (date.isNotBlank()) fields.add("KXRQ" to date)
        if (startPeriod != null) fields.add("KSJC" to startPeriod.toString())
        if (endPeriod != null) fields.add("JSJC" to endPeriod.toString())
        fields.add("pageSize" to "200")
        fields.add("pageNumber" to "1")
        val data = postFormSuspend(kxjas, "/jwapp/sys/kxjas/modules/kxjscx/cxkxjs.do", fields)
        val list = firstRows(data)
        return list.mapNotNull { row ->
            val name = row.str("JASMC", "JSMC", "MC")
            if (name.isBlank()) return@mapNotNull null
            ClassroomRoom(
                building = row.str("JXLDM_DISPLAY", "JXLMC", "JZWMC").ifBlank { "未知教学楼" },
                roomName = name,
                type = row.str("JASLXDM_DISPLAY", "JSLXDM_DISPLAY", "JASLXMC", "JSLXMC").ifBlank { "普通教室" },
                freePeriods = row.str("KXJC_DISPLAY", "KXJC", "JC"),
                freeTime = row.str("KXSJ", "SJ").ifBlank { row.str("KXRQ", "RQ") },
                seats = row.str("SKZWS", "ZWS", "RNRS").toIntOrNull() ?: 0,
                examSeats = row.str("KSZWS", "KSRS").toIntOrNull() ?: 0,
                canBorrow = true
            )
        }.distinctBy { it.building + it.roomName + it.freePeriods }
    }

    // ---------------- 学业完成 ----------------

    /**
     * 学业完成同步（对齐 SuperJLU meta.fetch_completion / plan.fetch_known）：
     * 汇总 cxxsscfa.do → 培养方案 grpyfacx.do（可选）→ 课组 cxscfakz.do → 课组课程 cxscfakzkc.do（分页）。
     */
    suspend fun fetchAcademic(currentCourseNames: Set<String> = emptySet()): AcademicSyncResult {
        val summaryData = postFormSuspend(
            xywccx, "/jwapp/sys/xywccx/modules/xywccx/cxxsscfa.do",
            listOf("SCLBDM" to "04", "*order" to "-CZSJ")
        )
        val summary = rows(summaryData, "cxxsscfa").firstOrNull()
        val plan = runCatching {
            val d = postFormSuspend(xsfacx, "/jwapp/sys/xsfacx/modules/pyfacxepg/grpyfacx.do", emptyList())
            rows(d, "grpyfacx").firstOrNull()
        }.getOrNull()
        val xh = (summary?.str("XH").orEmpty().ifBlank { plan?.str("XH").orEmpty() })
        if (xh.isNotBlank()) lastStudentId = xh
        val pyfadm = (summary?.str("PYFADM").orEmpty().ifBlank { plan?.str("PYFADM").orEmpty() })
        val bynjdm = (summary?.str("BYNJDM").orEmpty().ifBlank { plan?.str("BYNJDM").orEmpty() }).ifBlank { "-" }
        val sclbdm = summary?.str("SCLBDM").orEmpty().ifBlank { "04" }
        var groupRows: List<JsonObject> = emptyList()
        var courseRows: List<JsonObject> = emptyList()
        if (xh.isNotBlank() && pyfadm.isNotBlank()) {
            val qsPyfa = """[{"name":"PYFADM","value":"$pyfadm","linkOpt":"AND","builder":"equal"}]"""
            // 学业完成课组（含要求学分/已修学分/是否通过 YQXF/WCXF/SFTG）
            val completionGroups = runCatching {
                val d = postFormSuspend(
                    xywccx, "/jwapp/sys/xywccx/modules/xywccx/cxscfakz.do",
                    listOf("XH" to xh, "PYFADM" to pyfadm, "BYNJDM" to bynjdm, "SCLBDM" to sclbdm)
                )
                rows(d, "cxscfakz")
            }.getOrElse { emptyList() }
            // 个人培养方案独立页面（xsfacx #/ckgrpyfa，jsmindFrame.js）课组树：
            // POST /jwapp/sys/jwpubapp/modules/pyfa/kzcx.do {PYFADM}（页面归属 xsfacx 应用，须以 xsfacx 为 Referer/会话上下文，不能进 jwpubapp 入口）
            // 字段含 ZSXDXF 要求学分；失败回退 xsfacx/pyfacxepg/kzcx.do
            val planTree = runCatching {
                val d = postFormSuspend(
                    xsfacx, "/jwapp/sys/jwpubapp/modules/pyfa/kzcx.do",
                    listOf("PYFADM" to pyfadm)
                )
                rows(d, "kzcx").ifEmpty { firstRows(d) }
            }.getOrElse { emptyList() }.ifEmpty {
                runCatching {
                    val d = postFormSuspend(
                        xsfacx, "/jwapp/sys/xsfacx/modules/pyfacxepg/kzcx.do",
                        listOf("querySetting" to qsPyfa, "pageSize" to "500", "pageNumber" to "1")
                    )
                    rows(d, "kzcx")
                }.getOrElse { emptyList() }
            }
            groupRows = AcademicSync.mergeGroupRows(planTree, completionGroups)

            // ① 学业完成查询课程（xywccx/cxscfakzkc.do：含成绩/修读状态/是否通过）
            val completionCourses = runCatching { fetchPlanCourseRows(xh, pyfadm, bynjdm, sclbdm, qsPyfa) }
                .getOrElse { emptyList() }
            // ② 个人培养方案查询课程（xsfacx 应用内 jwpubapp/pyfa/kzkccx.do：含 XDXQ 建议修读学期、XS 学时等）
            var pageCourses = runCatching { fetchJwpubappPlanCourses(pyfadm) }.getOrElse { emptyList() }
            if (pageCourses.isEmpty() || richness(pageCourses) < 1000) {
                // 个人培养方案页面其它候选接口兜底（哪个含学期/学时更全用哪个）
                val xsfacxPaths = listOf(
                    "/jwapp/sys/xsfacx/modules/ckgrpyfa/kzkccx.do",
                    "/jwapp/sys/xsfacx/modules/ckgrpyfa/cxpyfakz.do",
                    "/jwapp/sys/xsfacx/modules/pyfacxepg/kzkccx.do",
                    "/jwapp/sys/xsfacx/modules/pyfacxepg/grpyfakccx.do",
                    "/jwapp/sys/xsfacx/modules/pyfacxepg/pyfakccx.do",
                    "/jwapp/sys/xsfacx/modules/pyfacxepg/cxfakc.do"
                )
                var best = if (pageCourses.isNotEmpty()) pageCourses else emptyList()
                for (path in xsfacxPaths) {
                    val got = runCatching { fetchPlanPageRows(xsfacx, path, pyfadm, qsPyfa) }.getOrNull()
                    if (!got.isNullOrEmpty() && richness(got) > richness(best)) {
                        best = got
                        if (richness(got) >= 1000) break
                    }
                }
                if (best.isNotEmpty()) pageCourses = best
            }
            // 两项信息合并：学业完成提供成绩/状态，个人培养方案提供学期/学时
            courseRows = AcademicSync.mergeCourseRows(completionCourses, pageCourses)
        }
        return AcademicSync.build(summary, plan, groupRows, courseRows, currentCourseNames)
            ?: throw Exception("教务未返回学业完成数据（可能尚未生成培养方案或未计算）")
    }

    /** 个人培养方案页面（xsfacx 应用内 jwpubapp/pyfa/kzkccx.do）课程：按页面真实调用方式只传 PYFADM，空则带分页参数兜底。 */
    private suspend fun fetchJwpubappPlanCourses(pyfadm: String): List<JsonObject> {
        val path = "/jwapp/sys/jwpubapp/modules/pyfa/kzkccx.do"
        val first = runCatching {
            postFormSuspend(xsfacx, path, listOf("PYFADM" to pyfadm))
        }.getOrNull()
        if (first != null) {
            val list = rows(first, "kzkccx").ifEmpty { firstRows(first) }
            if (list.isNotEmpty()) return list
        }
        val out = ArrayList<JsonObject>()
        for (page in 1..4) {
            val d = runCatching {
                postFormSuspend(xsfacx, path, listOf("PYFADM" to pyfadm, "pageSize" to "500", "pageNumber" to page.toString()))
            }.getOrNull() ?: break
            val list = rows(d, "kzkccx").ifEmpty { firstRows(d) }
            if (list.isEmpty()) break
            out.addAll(list)
            val block = (d["datas"] as? JsonObject)?.get("kzkccx") as? JsonObject
            val total = block?.str("totalSize")?.toIntOrNull() ?: 0
            if (list.size < 500 || (total > 0 && out.size >= total)) break
        }
        return out
    }

    /** 个人培养方案页面（xsfacx）课程接口：尝试 querySetting+PYFADM / querySetting / PYFADM 等参数组合并分页。 */
    private suspend fun fetchPlanPageRows(app: AppRef, path: String, pyfadm: String, qs: String): List<JsonObject> {
        val variants = listOf(
            listOf("querySetting" to qs, "PYFADM" to pyfadm),
            listOf("querySetting" to qs),
            listOf("PYFADM" to pyfadm)
        )
        var best: List<JsonObject> = emptyList()
        var bestScore = -1
        for (base in variants) {
            val out = ArrayList<JsonObject>()
            for (page in 1..8) {
                val d = runCatching {
                    postFormSuspend(app, path, base + listOf("pageSize" to "500", "pageNumber" to page.toString()))
                }.getOrNull() ?: break
                val list = firstRows(d)
                if (list.isEmpty()) break
                // 不接受未过滤的全校数据（行数异常多）
                if (page == 1 && list.size >= 5000) break
                out.addAll(list)
                val block = (d["datas"] as? JsonObject)?.values?.firstOrNull { it is JsonObject && it.containsKey("totalSize") } as? JsonObject
                val total = block?.str("totalSize")?.toIntOrNull() ?: 0
                if (list.size < 500 || (total > 0 && out.size >= total)) break
            }
            if (out.isNotEmpty()) {
                val score = richness(out)
                if (score > bestScore) {
                    best = out
                    bestScore = score
                }
                if (bestScore >= 1000) break
            }
        }
        return best
    }

    /** 行数据丰富度：含学期/学时字段的行越多越优先。 */
    private fun richness(rows: List<JsonObject>): Int {
        val termKeys = listOf(
            "JYXDXQ", "JYXDXQ_DISPLAY", "JYXQ", "ZZXQ", "ZZXQ_DISPLAY", "XDXQ", "XDXQ_DISPLAY",
            "XNXQDM", "XNXQDM_DISPLAY", "XNXQ", "XNXQ_DISPLAY", "JYXDXNXQ", "KKXQ", "KKXQ_DISPLAY", "KCXQ", "KCXQ_DISPLAY", "XQMC"
        )
        val hourKeys = listOf("XS", "XS_DISPLAY", "ZXS", "ZXS_DISPLAY", "KCXS", "KCZXS", "ZHXS", "JXXS", "SYXS", "SLXS", "ZHCXS")
        val rich = rows.count { r -> termKeys.any { r.str(it).isNotBlank() } || hourKeys.any { r.str(it).isNotBlank() } }
        return rich * 1000 + rows.size.coerceAtMost(999)
    }

    private suspend fun fetchFilteredKzkccx(app: AppRef, path: String, pyfadm: String, qs: String): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        for (page in 1..6) {
            val d = postFormSuspend(
                app, path,
                listOf("querySetting" to qs, "PYFADM" to pyfadm, "pageSize" to "500", "pageNumber" to page.toString())
            )
            val key = if (path.contains("jwpubapp")) "kzkccx" else "kzkccx"
            val list = rows(d, key).ifEmpty { firstRows(d) }
            if (list.isEmpty()) break
            out.addAll(list)
            val block = (d["datas"] as? JsonObject)?.get(key) as? JsonObject
            val total = block?.str("totalSize")?.toIntOrNull() ?: 0
            if (list.size < 500 || (total > 0 && out.size >= total)) break
        }
        return out
    }

    private suspend fun fetchPlanCourseRows(
        xh: String, pyfadm: String, bynjdm: String, sclbdm: String, qs: String
    ): List<JsonObject> {
        val variants = listOf(
            listOf("XH" to xh, "PYFADM" to pyfadm, "BYNJDM" to bynjdm, "SCLBDM" to sclbdm),
            listOf("XH" to xh, "PYFADM" to pyfadm, "BYNJDM" to bynjdm, "SCLBDM" to sclbdm, "querySetting" to qs),
            listOf("PYFADM" to pyfadm, "BYNJDM" to bynjdm, "SCLBDM" to sclbdm, "querySetting" to qs)
        )
        var best: List<JsonObject> = emptyList()
        var bestScore = -1
        for (base in variants) {
            val out = ArrayList<JsonObject>()
            for (page in 1..4) {
                val d = postFormSuspend(
                    xywccx, "/jwapp/sys/xywccx/modules/xywccx/cxscfakzkc.do",
                    base + listOf("pageSize" to "500", "pageNumber" to page.toString())
                )
                val list = rows(d, "cxscfakzkc")
                if (list.isEmpty()) break
                out.addAll(list)
                val block = (d["datas"] as? JsonObject)?.get("cxscfakzkc") as? JsonObject
                val total = block?.str("totalSize")?.toIntOrNull() ?: 0
                if (list.size < 500 || (total > 0 && out.size >= total)) break
            }
            val score = richness(out)
            if (out.isNotEmpty() && score > bestScore) {
                best = out
                bestScore = score
            }
            // 已有含学期/学时数据时不再尝试其它变体
            if (bestScore >= 1000) break
        }
        return best
    }

    // ---------------- 教材 ----------------

    /** 同步指定或当前学期教材清单（jcgl 应用：cxdqjcxnxq → modules/jcfycx/xsjcfycx.do）。 */
    suspend fun fetchTextbooks(xnxqdm: String? = null): TextbookSyncResult {
        val requestedTerm = xnxqdm?.trim().orEmpty()
        var term = requestedTerm
        var termName = ""
        if (term.isBlank()) {
            runCatching {
                val d = postFormSuspend(jcgl, "/jwapp/sys/jcgl/modules/jcfycx/cxdqjcxnxq.do", emptyList())
                val block = (d["datas"] as? JsonObject)?.get("cxdqjcxnxq") as? JsonObject
                val row = rows(d, "cxdqjcxnxq").firstOrNull()
                term = block?.str("DM").orEmpty().ifBlank { row?.str("DM").orEmpty() }
                termName = block?.str("MC").orEmpty().ifBlank { row?.str("MC").orEmpty() }
            }
            if (term.isBlank()) {
                term = runCatching {
                    val d = postFormSuspend(wdkb, "/jwapp/sys/wdkb/modules/jshkcb/dqxnxq.do", emptyList())
                    rows(d, "dqxnxq").firstOrNull()?.str("DM").orEmpty()
                }.getOrNull().orEmpty()
            }
        }
        if (term.isBlank()) throw Exception("无法确定教材学年学期")
        if (termName.isBlank()) termName = JluCodec.formatTermName(term)
        val qs = """[{"name":"XNXQDM","value":"$term","linkOpt":"and","builder":"equal"}]"""
        val raw = ArrayList<JsonObject>()
        val baseFields = listOf("pageSize" to "500", "pageNumber" to "1")
        val termAttempts = listOf(
            listOf("querySetting" to qs) + baseFields,
            listOf("querySetting" to qs, "XNXQDM" to term) + baseFields,
            listOf("XNXQDM" to term) + baseFields
        )
        // 指定学年学期时不能回退到无条件查询，否则会拿到其它学期的教材
        val attempts = if (requestedTerm.isNotBlank()) termAttempts else termAttempts + listOf(baseFields)
        for (fields in attempts) {
            val got = fetchTextbookRows(fields)
            if (got.isNotEmpty()) {
                raw.addAll(got)
                break
            }
        }
        val books = TextbookSync.buildTextbooks(term, raw)
        return TextbookSyncResult(term, termName, books)
    }

    private suspend fun fetchTextbookRows(firstFields: List<Pair<String, String>>): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        for (page in 1..5) {
            val fields = firstFields.map { (k, v) -> if (k == "pageNumber") k to page.toString() else k to v }
            val d = postFormSuspend(jcgl, "/jwapp/sys/jcgl/modules/jcfycx/xsjcfycx.do", fields)
            val list = rows(d, "xsjcfycx").ifEmpty { firstRows(d) }
            if (list.isEmpty()) break
            out.addAll(list)
            val block = (d["datas"] as? JsonObject)?.get("xsjcfycx") as? JsonObject
            val total = block?.str("totalSize")?.toIntOrNull() ?: 0
            if (list.size < 500 || (total in 1..out.size)) break
        }
        return out
    }

    /** 同步学生教材评价任务（jcpj 评价学期配置 → modules/xsjcpj/scxsjcpjbg.do）。 */
    suspend fun fetchTextbookEvalTasks(defaultTerm: String): List<TextbookEvalTask> {
        var evalTerm = defaultTerm
        runCatching {
            val d = postFormSuspend(jcgl, "/jwapp/sys/jcgl/modules/jcpj/cxjcpjmrxnxqcs.do", emptyList())
            val map = rows(d, "cxjcpjmrxnxqcs").associate { it.str("CSM") to it.str("CSZ") }
            evalTerm = map["JCPJXNXQDMJLU"].orEmpty().ifBlank { defaultTerm }
        }
        val qs = """[{"name":"XNXQDM","value":"$evalTerm","builder":"equal","linkOpt":"and"}]"""
        val attempts = listOf(
            listOf("querySetting" to qs, "pageSize" to "1000", "pageNumber" to "1"),
            listOf("XNXQDM" to evalTerm, "pageSize" to "1000", "pageNumber" to "1"),
            listOf("pageSize" to "1000", "pageNumber" to "1")
        )
        var list: List<JsonObject> = emptyList()
        for (fields in attempts) {
            val d = postFormSuspend(jcgl, "/jwapp/sys/jcgl/modules/xsjcpj/scxsjcpjbg.do", fields)
            val got = rows(d, "scxsjcpjbg").ifEmpty { firstRows(d) }
            if (got.isNotEmpty()) {
                list = got
                break
            }
        }
        return TextbookSync.buildEvalTasks(evalTerm, list)
    }

    // ---------------- 会话检查 ----------------

    suspend fun ensureSessionAlive(): Boolean {
        // 走与正式同步相同的通道探测一次当前学期接口（含入口激活/CAS 刷新）
        val probeOk = runCatching {
            postFormSuspend(wdkb, "/jwapp/sys/wdkb/modules/jshkcb/dqxnxq.do", emptyList())
            true
        }.getOrDefault(false)
        if (probeOk) return true
        // 通道探测失败时再核实门户会话；门户有效则刷新 CAS 并同步给 WebView
        if (withContext(Dispatchers.IO) { cas.verifyPortalSession() }) return true
        if (withContext(Dispatchers.IO) { cas.refreshViaCas() }) {
            withContext(Dispatchers.Main.immediate) { cas.syncJarToWebView() }
            JwWebBridge.fetcher?.invalidate()
            return withContext(Dispatchers.IO) { cas.verifyPortalSession() }
        }
        return false
    }

    companion object {
        fun formatTermName(term: String): String = JluCodec.formatTermName(term)

        fun guessStartMonday(term: String): String = JluCodec.guessStartMonday(term)
    }
}