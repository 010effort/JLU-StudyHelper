package cn.jlu.schedule.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import cn.jlu.schedule.auth.CasClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Collections
import kotlin.coroutines.resume

object JwApps {
    const val PORTAL = "https://iedu.jlu.edu.cn/jwapp/sys/emaphome/portal/index.do"
    fun appShow(id: String) = "https://iedu.jlu.edu.cn/jwapp/sys/emaphome/appShow.do?id=$id"
    const val SCHEDULE_ID = "377b6493556d4f0b86d116ca00cd1b6e"
    const val EXAM_ID = "b5f84a8ed330481ca1efd1753d95a504"
    const val GRADE_ID = "d71f7b57b4f348368f06c3e9a2a0988f"
    const val CLASSROOM_ID = "89d1a679cdac4ceab0e89a4362f87728"
    const val TEXTBOOK_ID = "fc1f9cfedfe94b8f9ffb026b5ed9cbeb"
    const val TEACH_EVAL_ID = "758b6525f91a43e8866d506c9c9e57d1"
    const val ACADEMIC_ID = "2d855fd0484047518ac8087912ca71e0"
}

class JwWebCapture(private val context: Context, private val casClient: CasClient? = null) {
    data class Captured(val url: String, val body: String)

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun capture(
        url: String,
        settleMs: Long = 4000L,
        timeoutMs: Long = 28000L
    ): List<Captured> = suspendCancellableCoroutine { cont ->
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            val captured = Collections.synchronizedList(mutableListOf<Captured>())
            val appContext = context.applicationContext
            val wv = WebView(appContext)
            var finished = false

            fun finish() {
                if (finished) return
                finished = true
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
                if (cont.isActive) cont.resume(captured.toList())
            }

            runCatching {
                wv.settings.javaScriptEnabled = true
                wv.settings.domStorageEnabled = true
                wv.settings.databaseEnabled = true
                wv.settings.userAgentString = CasClient.UA
                wv.settings.loadsImagesAutomatically = false

                // 同步 OkHttp Cookie 到 WebView
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.acceptThirdPartyCookies(wv)
                runCatching {
                    val httpUrl = url.toHttpUrlOrNull()
                    if (httpUrl != null && casClient != null) {
                        casClient.cookieJar.loadForRequest(httpUrl).forEach { c ->
                            cm.setCookie(url, "${c.name}=${c.value}")
                        }
                    }
                }
            }

            handler.postDelayed({ finish() }, timeoutMs)

            wv.addJavascriptInterface(object {
                @JavascriptInterface
                fun onResponse(respUrl: String, body: String) {
                    if (body.length in 2..2_000_000) {
                        val t = body.trim()
                        if (t.startsWith("{") || t.startsWith("[")) captured.add(Captured(respUrl, body))
                    }
                }
            }, "JLUBridge")

            wv.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                    view?.evaluateJavascript(HOOK_JS, null)
                }

                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    view?.evaluateJavascript(HOOK_JS, null)
                    handler.postDelayed({ finish() }, settleMs)
                }
            }
            wv.loadUrl(url)
        }
    }

    companion object {
        private const val HOOK_JS = """
            (function(){
              if (window.__jluHooked) return;
              window.__jluHooked = true;
              var post = function(u, b){ try { if (window.JLUBridge && b) window.JLUBridge.onResponse(String(u||''), String(b)); } catch(e){} };
              var open = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function(m, u){ this.__jluUrl = u; return open.apply(this, arguments); };
              var send = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.send = function(){ 
                this.addEventListener('load', function(){ post(this.responseURL || this.__jluUrl, this.responseText); });
                return send.apply(this, arguments);
              };
              var ofetch = window.fetch;
              if (ofetch) {
                window.fetch = function(){ 
                  return ofetch.apply(this, arguments).then(function(r){ 
                    try { r.clone().text().then(function(t){ post(r.url, t); }); } catch(e){}
                    return r; 
                  });
                };
              }
            })();
        """
    }
}

object JwParsers {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun extractRows(body: String): List<JsonObject> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val rows = ArrayList<JsonObject>()
        fun walk(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    val datas = el["datas"]
                    if (datas is JsonObject) {
                        datas.values.forEach { d ->
                            if (d is JsonObject) {
                                val r = d["rows"]
                                if (r is JsonArray) r.forEach { if (it is JsonObject) rows.add(it) }
                            }
                        }
                    }
                    el.values.forEach { walk(it) }
                }
                is JsonArray -> el.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)
        return rows
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k]
            if (v is JsonPrimitive) {
                val s = v.contentOrNull
                if (!s.isNullOrBlank() && s != "null") return s
            }
        }
        return ""
    }

    private fun JsonObject.dbl(vararg keys: String): Double =
        str(*keys).toDoubleOrNull() ?: 0.0

    fun parseSchedule(responses: List<JwWebCapture.Captured>, semesterId: String): List<CourseSection> {
        val result = LinkedHashMap<String, CourseSection>()
        responses.flatMap { extractRows(it.body) }.forEach { row ->
            val raw = row.str("YPSJDD", "JPSJDD", "YPSJD", "SJDD")
            val name = row.str("KCM", "KCMC", "KC_NAME", "KC")
            if (raw.isBlank() && name.isBlank()) return@forEach
            val code = row.str("KCH", "KCDM", "KCDM_DISPLAY").ifBlank { name }
            val teacher = row.str("XM", "SKJS", "TM", "JSXM", "JS")
            val credits = row.dbl("XF", "XF_DISPLAY")
            val nature = row.str("KCXZMC", "KCXZ", "KCLBMC").ifBlank { "必修" }
            val meetings = parseYPSJDD(raw, teacher)
            val id = "capture-$semesterId-$code-${teacher.hashCode()}"
            val existing = result[id]
            if (existing == null) {
                result[id] = CourseSection(id, semesterId, code, name.ifBlank { "未命名课程" }, teacher, credits, nature, meetings)
            } else if (meetings.isNotEmpty()) {
                result[id] = existing.copy(meetings = existing.meetings + meetings)
            }
        }
        return result.values.toList()
    }

    fun parseYPSJDD(raw: String, defaultTeacher: String = ""): List<Meeting> {
        if (raw.isBlank()) return emptyList()
        val cleaned = raw.replace("&lt;", "<").replace("&gt;", ">")
        val segments = cleaned.split(Regex("(?i)<br\\s*/?>|\\r?\\n|;|；")).map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<Meeting>()
        val weekRegex = Regex("(\\d{1,2})\\s*[-~—至]\\s*(\\d{1,2})\\s*周?\\s*([（(]?[单双][）)]?)?|(\\d{1,2}(?:[,，]\\d{1,2})+)\\s*周|([单双])周")
        val dayRegex = Regex("(?:星期|周)\\s*([一二三四五六日天1-7])")
        val periodRegex = Regex("第?\\s*(\\d{1,2})\\s*节\\s*[-~—至]\\s*第?\\s*(\\d{1,2})\\s*节|(\\d{1,2})\\s*[-~—至]\\s*(\\d{1,2})\\s*节|第?\\s*(\\d{1,2})\\s*节")
        for (seg in segments) {
            val dayM = dayRegex.find(seg) ?: continue
            val day = when (dayM.groupValues[1]) {
                "一", "1" -> 1; "二", "2" -> 2; "三", "3" -> 3; "四", "4" -> 4
                "五", "5" -> 5; "六", "6" -> 6; "日", "天", "7" -> 7; else -> continue
            }
            val weekM = weekRegex.find(seg)?.value ?: ""
            val pM = periodRegex.find(seg)
            val start = pM?.let { it.groupValues[1].toIntOrNull() ?: it.groupValues[3].toIntOrNull() ?: it.groupValues[5].toIntOrNull() } ?: 1
            val end = pM?.let { it.groupValues[2].toIntOrNull() ?: it.groupValues[4].toIntOrNull() ?: it.groupValues[5].toIntOrNull() } ?: start
            val room = seg.replace(weekRegex, "").replace(dayRegex, "").replace(periodRegex, "")
                .replace("节", "").replace(Regex("[()（）]"), "").trim(' ', ',', '，', '-', '—')
            out.add(Meeting(weekM.ifBlank { "1-16周" }, day, minOf(start, end), maxOf(start, end), room, defaultTeacher))
        }
        return out
    }

    fun parseExams(responses: List<JwWebCapture.Captured>, semesterId: String): List<Exam> {
        val out = ArrayList<Exam>()
        responses.flatMap { extractRows(it.body) }.forEachIndexed { idx, row ->
            val name = row.str("KCM", "KCMC", "KC_NAME", "KCMC_DISPLAY", "KC")
            val date = row.str("KSRQ", "KSRQ_DISPLAY", "KSSJ", "KSSJ_DISPLAY", "KS_DATE")
            if (name.isBlank() || date.isBlank()) return@forEachIndexed
            val time = row.str("KSSJ", "KSTS", "KSSJ_DISPLAY", "KS_TIME")
            val combined = if (date.contains(":")) date else "$date $time".trim()
            val normStart = normalizeDateTime(combined) ?: return@forEachIndexed
            val end = row.str("JSJS", "KSSJ_END", "KSJS", "JS_TIME").let { if (it.isBlank()) "" else normalizeDateTime("$date $it") ?: "" }
            out.add(Exam(
                id = "exam-capture-$semesterId-$idx-${name.hashCode()}",
                semesterId = semesterId,
                courseName = name,
                startTime = normStart,
                endTime = end,
                room = row.str("KSDD", "KS_CDMC", "CDMC", "JXDD", "DD"),
                seatNo = row.str("ZWH", "ZW", "ZWD", "ZWH_DISPLAY"),
                type = row.str("KSLX", "KSLX_DISPLAY", "KSFS", "LX").ifBlank { "考试" }
            ))
        }
        return out.distinctBy { it.courseName + it.startTime }
    }

    private fun normalizeDateTime(text: String): String? {
        val m = Regex("(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?\\s*(\\d{1,2})[:：](\\d{2})").find(text)
        if (m != null) {
            val (y, mo, d, h, mi) = m.destructured
            return "%s-%02d-%02d %02d:%s".format(y, mo.toInt(), d.toInt(), h.toInt(), mi)
        }
        val m2 = Regex("(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})").find(text)
        if (m2 != null) {
            val (y, mo, d) = m2.destructured
            return "%s-%02d-%02d 08:00".format(y, mo.toInt(), d.toInt())
        }
        return null
    }

    fun parseGrades(responses: List<JwWebCapture.Captured>): List<GradeRecord> {
        val out = ArrayList<GradeRecord>()
        responses.flatMap { extractRows(it.body) }.forEachIndexed { idx, row ->
            val name = row.str("KCM", "KCMC", "KC_NAME", "KC")
            val scoreText = row.str("CJ", "CJ_DISPLAY", "ZCJ", "CJMC", "ZPCJ")
            if (name.isBlank() || scoreText.isBlank()) return@forEachIndexed
            val score = scoreText.toDoubleOrNull()
            val gpaText = row.str("JD", "GPA", "XFJD", "JDPT")
            val gpa = gpaText.toDoubleOrNull() ?: score?.let { cn.jlu.schedule.domain.GpaLogic.gradePointFromScore(it) }
            val passed = row.str("SFJG", "JG", "PASS").let { if (it.isNotBlank()) it == "1" || it == "true" || it.contains("合格") || it.contains("通过") else (score == null || score >= 60) }
            val semester = row.str("XNXQDM_DISPLAY", "XNXQDM", "XNXQ", "XNXQMC")
            out.add(GradeRecord(
                id = "grade-capture-$idx-${name.hashCode()}-${semester.hashCode()}",
                semester = semester,
                courseCode = row.str("KCH", "KCDM").ifBlank { name },
                courseName = name,
                credit = row.dbl("XF", "XF_DISPLAY"),
                score = score,
                scoreText = scoreText,
                gpa = gpa,
                nature = row.str("KCXZMC", "KCXZ", "KCLBMC").ifBlank { "必修" },
                passed = passed
            ))
        }
        return out.distinctBy { it.courseName + it.semester }
    }
}