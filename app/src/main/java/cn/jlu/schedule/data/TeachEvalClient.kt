package cn.jlu.schedule.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigInteger
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

class TeachEvalException(message: String) : Exception(message)
class TeachEvalSessionExpired(message: String = "评教平台会话已过期，请重新登录教务后重试") : Exception(message)

private fun JSONObject.s(key: String): String {
    val v = opt(key) ?: return ""
    if (v == JSONObject.NULL) return ""
    val text = v.toString().trim()
    return if (text == "null") "" else text
}

data class TeachEvalSession(
    var token: String,
    var userCode: String,
    val realCode: String = "",
    var universityCode: String = "10183",
    var semester: String = "",
    var isOpen: Boolean = false,
    var clientId: String = "",
    var clientType: Int = 1
) {
    val personCode: String get() = if (isOpen && realCode.isNotBlank()) realCode else userCode
    var systemSnapshot: JSONObject? = null
    var taskRequestTemplate: JSONObject? = null
    val capturedTasksByStatus: MutableMap<String, JSONArray> = HashMap()
}

data class TeachEvalSyncResult(
    val teacherTasks: List<TeachingEvalTask>,
    val totalTask: TeachingEvalTask?
)

/** 与吉林大学教学质量管理平台（ievaluate.jlu.edu.cn）前端一致的协议加密。 */
object TeachEvalCrypto {
    private const val AES_KEY = "nfZYwnW2ppQc3CXr"
    private const val REQUEST_SUFFIX = "d^PrEK&c"

    /** 请求体 = AES-128/ECB/PKCS7(JSON + "d^PrEK&c")，Base64 编码。 */
    fun encryptRequest(json: String): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        val key = SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val bytes = cipher.doFinal((json + REQUEST_SUFFIX).toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(bytes)
    }

    /** 解密抓取到的平台请求体，便于复用浏览器实际发送的 SystemParams/RequestParams。 */
    fun decryptRequest(base64: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        val key = SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES")
        cipher.init(Cipher.DECRYPT_MODE, key)
        val plain = String(cipher.doFinal(Base64.getDecoder().decode(base64.trim())), Charsets.UTF_8)
        plain.removeSuffix(REQUEST_SUFFIX)
    }.getOrNull()

    /** 与网页 N(e,t,n) 一致的 RSA/PKCS#1 v1.5 加密，返回小写十六进制串（无分隔符）。 */
    fun rsaEncryptHex(plain: String, exponentHex: String, modulusHex: String): String {
        val exponent = BigInteger(exponentHex.ifBlank { "010001" }, 16)
        val modulus = BigInteger(modulusHex, 16)
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(encrypted.size * 2)
        for (b in encrypted) {
            val v = b.toInt() and 0xff
            hex.append("0123456789abcdef"[v ushr 4])
            hex.append("0123456789abcdef"[v and 0x0f])
        }
        return hex.toString()
    }
}

/** 评分题套用与高分/低分原因规则（纯逻辑，便于单元测试）。 */
object TeachEvalScoring {
    data class ReasonRule(
        val minScore: Int = 0,
        val minInclude: Boolean = true,
        val maxScore: Int = 0,
        val maxInclude: Boolean = true,
        val isSetTxtNum: Boolean = false,
        val maxTxtNum: Int = 0
    )

    /**
     * 按顺序把自定义模板成绩套到各评分题上：每项限制在 [min,max]；
     * 模板项数不足时沿用最后一项（缺省按满分 90% 处理），不擅自修改总分。
     */
    fun chooseItemScores(template: List<Int>, maxes: List<Int>, mins: List<Int> = emptyList()): List<Int> {
        if (maxes.isEmpty()) return emptyList()
        return maxes.mapIndexed { i, max ->
            val min = mins.getOrElse(i) { 0 }.coerceIn(0, max)
            val raw = template.getOrNull(i) ?: template.lastOrNull() ?: (max * 9 / 10)
            raw.coerceIn(min, max)
        }
    }

    fun needsHighReason(totalScore: Int, rule: ReasonRule): Boolean =
        rule.maxScore > 0 && if (rule.maxInclude) totalScore >= rule.maxScore else totalScore > rule.maxScore

    fun needsLowReason(totalScore: Int, rule: ReasonRule): Boolean =
        rule.minScore > 0 && if (rule.minInclude) totalScore <= rule.minScore else totalScore < rule.minScore

    fun needsEvaluateReason(totalScore: Int, rule: ReasonRule): Boolean =
        needsHighReason(totalScore, rule) || needsLowReason(totalScore, rule)

    fun buildEvaluateReason(comment: String, high: Boolean, rule: ReasonRule): String {
        // 不提供默认原因：必须由用户填写；超出阈值但未填写时返回空串，由调用方阻止提交
        return comment.trim().take(300)
    }
}

/** 隐藏 WebView：打开评教移动端入口，借助教务 CAS 会话自动登录后读取 sessionStorage 中的 Token。 */
@SuppressLint("SetJavaScriptEnabled")
class TeachEvalWebFetcher(context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mutex = Mutex()
    private var loadWaiter: CompletableDeferred<Unit>? = null

    val webView: WebView = WebView(context).also { wv ->
        wv.setBackgroundColor(Color.TRANSPARENT)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
        wv.settings.javaScriptCanOpenWindowsAutomatically = true
        wv.settings.userAgentString = USER_AGENT
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                loadWaiter?.let { if (!it.isCompleted) it.complete(Unit) }
                loadWaiter = null
            }
        }
        wv.layoutParams = ViewGroup.LayoutParams(1, 1)
    }

    private suspend fun evaluateJs(script: String): String? = suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(script) { raw ->
            if (cont.isActive) {
                val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
                cont.resume(decoded)
            }
        }
    }

    suspend fun fetchSession(): TeachEvalSession = mutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            // 先在同源轻量页中清掉上一次登录留下的 sessionStorage Token，避免误用过期或旧账号会话
            runCatching {
                webView.stopLoading()
                val clearWaiter = CompletableDeferred<Unit>()
                loadWaiter?.let { if (!it.isCompleted) it.complete(Unit) }
                loadWaiter = clearWaiter
                webView.loadUrl("https://ievaluate.jlu.edu.cn/wx/ver4.7.1/browser.js")
                try {
                    withTimeout(6_000L) { clearWaiter.await() }
                } catch (_: TimeoutCancellationException) {
                } finally {
                    if (loadWaiter === clearWaiter) loadWaiter = null
                }
                evaluateJs(
                    "(function(){try{sessionStorage.removeItem('current-user');sessionStorage.removeItem('expertTask');}catch(e){}})()"
                )
            }

            webView.stopLoading()
            val waiter = CompletableDeferred<Unit>()
            loadWaiter?.let { if (!it.isCompleted) it.complete(Unit) }
            loadWaiter = waiter
            webView.loadUrl(ENTRY_URL)
            try {
                withTimeout(18_000L) { waiter.await() }
            } catch (_: TimeoutCancellationException) {
            } finally {
                if (loadWaiter === waiter) loadWaiter = null
            }

            val deadline = System.currentTimeMillis() + 30_000L
            val startedAt = System.currentTimeMillis()
            var triedFallback = false
            var loginSeenAt = 0L
            var lastHref = ""
            var lastText = ""
            var found: TeachEvalSession? = null
            while (System.currentTimeMillis() < deadline) {
                val raw = evaluateJs(PROBE_JS).orEmpty()
                val probe = runCatching { JSONObject(raw) }.getOrNull()
                if (probe != null) {
                    val userStr = probe.s("user")
                    if (userStr.isNotBlank()) {
                        val user = runCatching { JSONObject(userStr) }.getOrNull()
                        val token = user?.s("Token").orEmpty()
                        if (token.isNotBlank()) {
                            val code = user?.s("Code").orEmpty()
                                .ifBlank { user?.s("UserCode").orEmpty() }
                                .ifBlank { user?.s("code").orEmpty() }
                            val realCode = user?.s("realCode").orEmpty()
                            val university = user?.s("UniversityCode").orEmpty().ifBlank { "10183" }
                            val semester = user?.s("CurrentSemester").orEmpty().ifBlank { guessSemester() }
                            val isOpen = user?.optInt("isOpen", 0) == 1
                            found = TeachEvalSession(
                                token = token,
                                userCode = code.ifBlank { realCode },
                                realCode = realCode,
                                universityCode = university,
                                semester = semester,
                                isOpen = isOpen,
                                clientId = probe.s("clientId")
                            )
                            break
                        }
                    }
                    lastHref = probe.s("href")
                    lastText = probe.s("text")
                }
                val onLogin = lastHref.contains("/tpass/login", true) ||
                    lastHref.contains("#/user/login", true) ||
                    (lastText.contains("用户名") && lastText.contains("密码") && lastText.contains("登录"))
                if (onLogin) {
                    if (loginSeenAt == 0L) loginSeenAt = System.currentTimeMillis()
                    if (System.currentTimeMillis() - loginSeenAt > 7_000L) {
                        throw TeachEvalSessionExpired("评教平台未登录：请先在教务重新登录后再试")
                    }
                } else if (!triedFallback && System.currentTimeMillis() - startedAt > 12_000L) {
                    // 如果直接入口未跳到移动端，改走教务“评教移动端”应用入口（与网页点击一致）
                    triedFallback = true
                    runCatching { webView.loadUrl(JW_EVAL_ENTRY_URL) }
                }
                delay(450L)
            }
            val base = found
            if (base == null) {
                val hint = when {
                    lastHref.contains("/tpass/login", true) || lastText.contains("用户名") ->
                        "评教平台登录已失效，请重新登录教务后重试"
                    else -> "打开评教平台超时，请检查网络后重试"
                }
                throw TeachEvalSessionExpired(hint)
            }
            return@withContext base
        }
    }

    /** 让 WebView 中的真实页面自己请求一次任务列表，捕获其请求参数与响应，避免原生参数与服务端不一致。 */
    private suspend fun captureSpaRequests(session: TeachEvalSession): TeachEvalSession {
        return try {
            evaluateJs(HOOK_JS)
            val gotPending = captureTaskList(session, "UnFinished", "#/my-task/main/UnFinished", 14_000L)
            if (gotPending) {
                delay(400L)
                captureTaskList(session, "Finished", "#/my-task/main/Finished", 8_000L)
            }
            session
        } catch (_: Exception) {
            session
        }
    }

    private suspend fun readPageLog(): JSONArray {
        val raw = evaluateJs(
            "(function(){try{return JSON.stringify(window.__jluEvalLog||[]);}catch(e){return '[]';}})()"
        ).orEmpty()
        return runCatching { JSONArray(raw) }.getOrNull() ?: JSONArray()
    }

    private suspend fun captureTaskList(session: TeachEvalSession, status: String, hash: String, timeoutMs: Long): Boolean {
        val before = readPageLog().length()
        evaluateJs(
            """
            (function(){
              try {
                var t=${JSONObject.quote(hash)};
                if (location.hash === t) {
                  location.hash = '#/home/homepage/main';
                  setTimeout(function(){ location.hash = t; }, 350);
                } else {
                  location.hash = t;
                }
              } catch (e) {}
              return true;
            })()
            """.trimIndent()
        )
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val log = readPageLog()
            for (i in before until log.length()) {
                val entry = log.optJSONObject(i) ?: continue
                if (!entry.optString("u").contains("GetMyTaskItemByAnswerStatus")) continue
                val respText = entry.optString("r")
                if (respText.isBlank()) continue
                val resp = runCatching { JSONObject(respText) }.getOrNull() ?: continue
                var reqStatus = status
                var applied = false
                val plain = TeachEvalCrypto.decryptRequest(entry.optString("b"))
                if (plain != null) {
                    val req = runCatching { JSONObject(plain) }.getOrNull()
                    if (req != null) {
                        reqStatus = req.optJSONObject("RequestParams")?.s("Status").orEmpty().ifBlank { status }
                        applyCapturedRequest(session, req, resp)
                        applied = true
                    }
                }
                if (!applied) {
                    resp.s("Token").takeIf { it.isNotBlank() }?.let { session.token = it }
                }
                val value = resp.opt("Value")
                val items = when (value) {
                    is JSONArray -> value
                    is JSONObject -> value.optJSONArray("Items") ?: JSONArray()
                    else -> null
                }
                if (items != null) session.capturedTasksByStatus[reqStatus] = items
                if (reqStatus == status) return true
            }
            delay(400L)
        }
        return false
    }

    private fun applyCapturedRequest(session: TeachEvalSession, req: JSONObject, resp: JSONObject) {
        val sp = req.optJSONObject("SystemParams")
        if (sp != null) {
            session.systemSnapshot = JSONObject(sp.toString())
            sp.s("Token").takeIf { it.isNotBlank() }?.let { session.token = it }
            sp.s("UserCode").takeIf { it.isNotBlank() }?.let { session.userCode = it }
            sp.s("UniversityCode").takeIf { it.isNotBlank() }?.let { session.universityCode = it }
            sp.s("Semester").takeIf { it.isNotBlank() }?.let { session.semester = it }
            sp.s("ClientId").takeIf { it.isNotBlank() }?.let { session.clientId = it }
            val ct = sp.optInt("ClientType", 0)
            if (ct > 0) session.clientType = ct
        }
        req.optJSONObject("RequestParams")?.let {
            session.taskRequestTemplate = JSONObject(it.toString())
        }
        resp.s("Token").takeIf { it.isNotBlank() }?.let { session.token = it }
    }
    fun invalidate() {
        val action = Runnable {
            runCatching {
                loadWaiter?.let { if (!it.isCompleted) it.complete(Unit) }
                loadWaiter = null
                webView.stopLoading()
                webView.loadUrl("about:blank")
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) action.run() else mainHandler.post(action)
    }

    fun destroy() {
        runCatching {
            webView.stopLoading()
            webView.removeJavascriptInterface("JluEvalBridge")
            webView.destroy()
        }
    }

    companion object {
        const val ENTRY_URL = "https://ievaluate.jlu.edu.cn/wx/?universitycode=10183"
        const val JW_EVAL_ENTRY_URL = "https://iedu.jlu.edu.cn/jwapp/sys/emaphome/appShow.do?id=cd6212685e454a899d6c0b8dec288897"
        const val SPA_URL = "https://ievaluate.jlu.edu.cn/wx/ver4.7.1/index.html?v=4.7.1"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        private val HOOK_JS = """
            (function(){
              if (window.__jluEvalHookInstalled) return true;
              window.__jluEvalHookInstalled = true;
              window.__jluEvalLog = [];
              var push = function(entry){
                try {
                  window.__jluEvalLog.push(entry);
                  if (window.__jluEvalLog.length > 40) window.__jluEvalLog.shift();
                } catch (e) {}
              };
              var XO = XMLHttpRequest.prototype.open;
              var XS = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(m, u){
                try { this.__jluM = m; this.__jluU = u; } catch (e) {}
                return XO.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function(b){
                var xhr = this;
                var entry = {
                  m: xhr.__jluM || '',
                  u: String(xhr.__jluU || ''),
                  b: (typeof b === 'string' ? b : ''),
                  s: 0,
                  r: ''
                };
                push(entry);
                try {
                  xhr.addEventListener('loadend', function(){
                    entry.s = xhr.status || 0;
                    try { entry.r = xhr.responseText || ''; } catch (e) {}
                  });
                } catch (e) {}
                return XS.apply(this, arguments);
              };
              if (window.fetch) {
                var OF = window.fetch;
                window.fetch = function(input, init){
                  var u = (typeof input === 'string') ? input : ((input && input.url) || '');
                  var b = (init && typeof init.body === 'string') ? init.body : '';
                  var entry = { m: (init && init.method) || 'GET', u: String(u), b: b, s: 0, r: '' };
                  push(entry);
                  return OF.apply(this, arguments).then(function(resp){
                    try {
                      entry.s = resp.status;
                      var cl = resp.clone();
                      cl.text().then(function(t){ entry.r = t; });
                    } catch (e) {}
                    return resp;
                  });
                };
              }
              return true;
            })()
        """.trimIndent()

        private val PROBE_JS = """
            (function(){
              try {
                var u = sessionStorage.getItem('current-user') || '';
                var vid = '';
                try {
                  var vo = JSON.parse(localStorage.getItem('visitorObj') || '{}');
                  vid = vo && vo.ClientId ? String(vo.ClientId) : '';
                } catch (e) {}
                return JSON.stringify({
                  user: u,
                  clientId: vid,
                  href: location.href || '',
                  title: document.title || '',
                  text: (document.body ? document.body.innerText : '').slice(0, 400)
                });
              } catch (e) {
                return JSON.stringify({user:'',clientId:'',href:location.href||'',title:'',text:String(e)});
              }
            })()
        """.trimIndent()

        private fun guessSemester(): String {
            val now = java.time.LocalDate.now()
            val y = now.year
            return if (now.monthValue >= 8) "$y-${y + 1}-1" else "${y - 1}-${y}-2"
        }
    }
}

object TeachEvalWebBridge {
    @Volatile
    var fetcher: TeachEvalWebFetcher? = null
        private set

    fun attach(f: TeachEvalWebFetcher) { fetcher = f }
    fun detach(f: TeachEvalWebFetcher) { if (fetcher === f) fetcher = null }
}

/**
 * 吉林大学教学质量管理平台（ievaluate.jlu.edu.cn）客户端。
 * 说明：平台请求体 AES-ECB 加密，响应明文 JSON，且每个响应都会轮换 Token。
 */
class TeachEvalClient(
    val session: TeachEvalSession,
    private val http: OkHttpClient = defaultHttp()
) {
    private val lock = Mutex()
    private var rsaPublic: Pair<String, String>? = null

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun buildSystemParams(
        apiName: String,
        serviceType: String?,
        semester: String?,
        pageContext: JSONObject?
    ): JSONObject {
        val sp = JSONObject()
        val base = session.systemSnapshot
        if (base != null) {
            val keys = base.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = base.opt(k)
                if (v != null && v != JSONObject.NULL) sp.put(k, v)
            }
        } else {
            sp.put("DegreeLevel", 0)
        }
        val sem = (semester ?: session.semester).trim()
        if (sem.isNotBlank() && sem != "null") sp.put("Semester", sem) else sp.remove("Semester")
        sp.put("Token", session.token)
        sp.put("UserCode", session.personCode)
        sp.put("UniversityCode", session.universityCode.ifBlank { "10183" })
        sp.put("ClientTime", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
        if (session.clientId.isNotBlank()) sp.put("ClientId", session.clientId) else sp.remove("ClientId")
        sp.put("ClientType", session.clientType)
        if (serviceType.isNullOrBlank()) sp.remove("SERVICE_TYPE") else sp.put("SERVICE_TYPE", serviceType)
        sp.put("ApiName", apiName)
        if (pageContext != null) sp.put("PageContext", pageContext) else sp.remove("PageContext")
        sp.put("RequestOriginPageAddress", "${TeachEvalWebFetcher.SPA_URL}#/my-task/main/UnFinished")
        return sp
    }

    private fun urlFor(apiName: String, serviceType: String?): String {
        val encoded = URLEncoder.encode(apiName, "UTF-8")
        return when (serviceType) {
            "apiservice" -> "$EVAL_BASE/apiservice/$apiName"
            "questionnaire" -> "$EVAL_BASE/questionnaire/$apiName"
            else -> "$EVAL_BASE/service/apis.do?ApiName=$encoded"
        }
    }

    suspend fun call(
        apiName: String,
        requestParams: Any? = JSONObject(),
        serviceType: String? = null,
        semester: String? = null
    ): JSONObject = lock.withLock {
        withContext(Dispatchers.IO) {
            // 与网页 R(e) 一致：PageContext 属于 SystemParams，不放在 RequestParams 中
            val rawParams = requestParams as? JSONObject
            val pageContext = rawParams?.optJSONObject("PageContext")
            val cleanParams: Any = if (rawParams != null) {
                val clean = JSONObject()
                val keys = rawParams.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == "PageContext") continue
                    val v = rawParams.opt(k)
                    if (v != null && v != JSONObject.NULL) clean.put(k, v)
                }
                clean
            } else {
                requestParams ?: JSONObject()
            }
            val bodyObj = JSONObject()
            bodyObj.put("SystemParams", buildSystemParams(apiName, serviceType, semester, pageContext))
            bodyObj.put("RequestParams", cleanParams)
            val encrypted = TeachEvalCrypto.encryptRequest(bodyObj.toString())
            val request = Request.Builder()
                .url(urlFor(apiName, serviceType))
                .header("Accept", "application/json")
                .header("Origin", EVAL_BASE)
                .header("Referer", TeachEvalWebFetcher.SPA_URL)
                .header("User-Agent", TeachEvalWebFetcher.USER_AGENT)
                .post(encrypted.toRequestBody(jsonType))
                .build()
            val raw = http.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw TeachEvalException("评教平台请求失败（HTTP ${resp.code}）")
                text
            }
            val json = runCatching { JSONObject(raw) }.getOrElse {
                throw TeachEvalException("评教平台返回格式异常：${raw.take(120)}")
            }
            json.s("Token").takeIf { it.isNotBlank() }?.let { session.token = it }
            val code = json.s("Code")
            if (code == "-3" || code == "-4") {
                throw TeachEvalSessionExpired(json.s("Message").ifBlank { "评教平台会话已过期" })
            }
            val successFlag = if (json.has("Success")) json.optBoolean("Success", true) else true
            if (!successFlag || (code.isNotBlank() && code != "200" && code != "0")) {
                val rawMsg = json.s("Message")
                val msg = rawMsg.ifBlank { "评教平台请求失败（$code）" }
                if (msg.contains("token", true) || msg.contains("会话", true) || msg.contains("登录", true)) {
                    throw TeachEvalSessionExpired(msg)
                }
                val detail = if (rawMsg.equals("Application Exception", true)) {
                    "评教接口异常（$apiName）：$rawMsg"
                } else {
                    msg
                }
                throw TeachEvalException(detail)
            }
            json
        }
    }

    private fun itemsFrom(value: Any?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) value.optJSONObject(i)?.let { out.add(it) }
            is JSONObject -> {
                val arr = value.optJSONArray("Items") ?: value.optJSONArray("items") ?: value.optJSONArray("List")
                if (arr != null) {
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
                }
            }
        }
        return out
    }

    suspend fun fetchTasks(status: String, semester: String? = null): List<JSONObject> {
        val all = ArrayList<JSONObject>()
        var page = 1
        while (page <= 5) {
            val pageParams = JSONObject()
            val tpl = session.taskRequestTemplate
            if (tpl != null) {
                val keys = tpl.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = tpl.opt(k)
                    if (v != null && v != JSONObject.NULL) pageParams.put(k, v)
                }
            }
            pageParams.put("Status", status)
            pageParams.put("Source", "wx")
            pageParams.put("IsIncludeHistorySemester", 1)
            pageParams.put("PageContext", JSONObject().put("PageIndex", page).put("PageSize", 50))
            val sem = (semester ?: session.semester).trim()
            if (sem.isNotBlank() && sem != "null") pageParams.put("Semester", sem)
            val json = call("Mycos.JP.MyTask.MyTask.GetMyTaskItemByAnswerStatus", pageParams, null, semester)
            val value = json.opt("Value")
            val list = itemsFrom(value)
            all.addAll(list)
            val total = (value as? JSONObject)?.optInt("TotalCount", -1) ?: -1
            if (list.isEmpty()) break
            if (total >= 0 && all.size >= total) break
            if (list.size < 50) break
            page++
        }
        return all
    }

    private fun isFinalTask(task: JSONObject): Boolean {
        val code = task.s("EvaCode")
        val type = task.s("TypeCode")
        val evaType = task.s("EvaType")
        val name = task.s("EvaTypeName")
        if (code.equals("Final", true) || type.equals("Final", true)) return true
        if (evaType == "1" || evaType == "11") return true
        return name.contains("期末")
    }

    suspend fun fetchFinalRows(
        taskId: String,
        evaType: String,
        statusNew: Int,
        semester: String?
    ): List<JSONObject> {
        val params = JSONObject()
            .put("TaskId", taskId)
            .put("EvaType", evaType.toIntOrNull() ?: evaType)
            .put("EvaCode", "Final")
            .put("StatusNew", statusNew)
            .put("PageContext", JSONObject().put("PageIndex", 1).put("PageSize", 200))
        val api = if (statusNew == 2) {
            "FinalMyTask/GetMyTaskItemDetailHadAnswerAsync"
        } else {
            "FinalMyTask/GetMyTaskItemDetailAsync"
        }
        val json = call(api, params, "questionnaire", semester)
        return itemsFrom(json.opt("Value"))
    }

    suspend fun fetchHeader(
        taskId: String,
        questionnaireId: String,
        courseCode: String,
        semester: String?
    ): JSONObject {
        val qid = questionnaireId.toIntOrNull()
        val params = JSONObject()
            .put("PersonCode", session.personCode)
            .put("QuestionnaireId", qid ?: questionnaireId)
            .put("QId", qid ?: questionnaireId)
            .put("QuestionnaireType", "Final")
            .put("CourseCode", courseCode)
            .put("TaskId", taskId)
        val json = call("FinalTaskAndQuestionnaire/GetFinalQuestionnaireHeaderAsync", params, "questionnaire", semester)
        return json.optJSONObject("Value")
            ?: throw TeachEvalException(json.s("Message").ifBlank { "未获取到评教课程信息" })
    }

    suspend fun fetchAnswer(
        header: JSONObject,
        questionnaireId: String,
        detailId: String,
        semester: String?
    ): JSONObject {
        // 期末评教题目模板：与网页通用答卷组件一致，Final 类型走 GetFinalQuestionnaireAsync。
        // GetFinalQuestionnaireAnswerAsync 只返回已填写/草稿答案，未评价时 Items 为空。
        val qid: Any = questionnaireId.toIntOrNull() ?: questionnaireId
        val params = JSONObject()
            .put("QuestionnaireType", "Final")
            .put("Id", qid)
        val json = call("FinalTaskAndQuestionnaire/GetFinalQuestionnaireAsync", params, "questionnaire", semester)
        return json.optJSONObject("Value")
            ?: throw TeachEvalException(json.s("Message").ifBlank { "未获取到评教问卷内容" })
    }

    /**
     * 同步所有期末教师评价任务，展开为“课程 + 教师”条目；仅 AnswerStatus=0 的为待评价。
     */
    suspend fun syncFinalTasks(): TeachEvalSyncResult {
        val out = LinkedHashMap<String, TeachingEvalTask>()
        var totalTask: TeachingEvalTask? = null
        for (status in listOf("UnFinished", "Finished")) {
            val captured = session.capturedTasksByStatus[status]
            val tasks = when {
                captured != null -> itemsFrom(captured)
                status == "UnFinished" -> fetchTasks(status)
                else -> runCatching { fetchTasks(status) }.getOrElse { e ->
                    if (e is TeachEvalSessionExpired) throw e
                    emptyList()
                }
            }
            for (task in tasks) {
                val evaTypeRaw = task.s("EvaType")
                val evaCodeRaw = task.s("EvaCode")
                val questionnaireNameRaw = task.s("QuestionnaireName")
                val isTotal = evaTypeRaw == "7" || evaCodeRaw.equals("D11069_3244", true) ||
                    questionnaireNameRaw.contains("总评")
                if (isTotal) {
                    val tqid = task.s("QuestionnaireId").ifBlank { task.s("Id") }
                    if (tqid.isNotBlank() && (status == "Finished" || totalTask == null)) {
                        val tsem = task.s("Semester").ifBlank { session.semester }
                        var candidate = TeachingEvalTask(
                            id = "total|$tqid",
                            semester = tsem,
                            courseName = questionnaireNameRaw.ifBlank { "教学质量总评表" },
                            teacher = "",
                            questionnaire = questionnaireNameRaw.ifBlank { "教学质量总评表" },
                            status = if (status == "UnFinished") "未评价" else "已评价",
                            taskId = task.s("TaskId"),
                            questionnaireId = tqid,
                            evaType = evaTypeRaw.ifBlank { "7" },
                            evaCode = evaCodeRaw.ifBlank { "D11069_3244" },
                            startTime = task.s("StartTime"),
                            endTime = task.s("EndTime")
                        )
                        // 总评提交后仍可能留在“未完成”任务列表里，需要以问卷头部的 AnswerStatus 为准
                        if (status == "UnFinished") {
                            val byHeader = runCatching { fetchTotalHeader(candidate).optInt("AnswerStatus", 0) > 0 }.getOrNull()
                            val totalCount = task.optInt("TotalAnswerCount", 0)
                            val answeredCount = task.optInt("AnsweredCount", 0)
                            val byCount = totalCount > 0 && answeredCount >= totalCount
                            if (byHeader == true || (byHeader == null && byCount)) {
                                candidate = candidate.copy(status = "已评价")
                            }
                        }
                        totalTask = candidate
                    }
                    continue
                }
                if (!isFinalTask(task)) continue
                val taskId = task.s("TaskId").ifBlank { task.s("Id") }
                if (taskId.isBlank()) continue
                val qid = task.s("QuestionnaireId").ifBlank { task.s("QId") }.ifBlank { task.s("Id") }
                val evaType = task.s("EvaType").ifBlank { "1" }
                val taskSemester = task.s("Semester").ifBlank { session.semester }
                val statusNew = if (status == "UnFinished") 1 else 2
                var rows = runCatching { fetchFinalRows(taskId, evaType, statusNew, taskSemester) }.getOrElse { e ->
                    if (e is TeachEvalSessionExpired) throw e
                    emptyList()
                }
                if (rows.isEmpty() && status == "Finished") {
                    rows = runCatching { fetchFinalRows(taskId, evaType, 1, taskSemester) }.getOrElse { e ->
                        if (e is TeachEvalSessionExpired) throw e
                        emptyList()
                    }
                }
                if (rows.isEmpty()) rows = listOf(task)

                for (row in rows) {
                    val courseCode = row.s("CourseCode").ifBlank { task.s("CourseCode") }
                    val courseName = row.s("CourseName").ifBlank { task.s("CourseName") }.ifBlank { task.s("QuestionnaireName") }
                    val rowSemester = row.s("Semester").ifBlank { taskSemester }
                    // 课程级评教条目自带各自的问卷 ID（如 20），不能使用任务列表里的汇总问卷 ID（如 16）
                    val rowQid = row.s("QuestionnaireId").ifBlank { row.s("QId") }.ifBlank { qid }
                    var expanded = false

                    if (courseCode.isNotBlank()) {
                        val header = runCatching { fetchHeader(taskId, rowQid, courseCode, rowSemester) }.getOrElse { e ->
                            if (e is TeachEvalSessionExpired) throw e
                            null
                        }
                        if (header != null) {
                            val qName = header.s("Name").ifBlank { task.s("QuestionnaireName") }
                            val headerQid = rowQid.ifBlank { header.s("Id") }.ifBlank { qid }
                            val courses = header.optJSONArray("CourseList") ?: JSONArray()
                            for (ci in 0 until courses.length()) {
                                val cObj = courses.optJSONObject(ci) ?: continue
                                val cCourseCode = cObj.s("CourseCode")
                                if (cCourseCode.isNotBlank() && cCourseCode != courseCode) continue
                                val teachers = cObj.optJSONArray("TeacherList") ?: JSONArray()
                                for (ti in 0 until teachers.length()) {
                                    val tObj = teachers.optJSONObject(ti) ?: continue
                                    val detailId = tObj.s("DetailId")
                                    if (detailId.isBlank()) continue
                                    val ans = tObj.optInt("AnswerStatus", 0)
                                    val label = when (ans) {
                                        0 -> "未评价"
                                        2 -> "已评价"
                                        else -> if (ans > 0) "已处理" else "未评价"
                                    }
                                    val id = "$taskId|$detailId"
                                    out[id] = TeachingEvalTask(
                                        id = id,
                                        semester = rowSemester,
                                        courseName = cObj.s("CourseName").ifBlank { courseName },
                                        teacher = tObj.s("TeacherName"),
                                        questionnaire = qName,
                                        status = label,
                                        taskId = taskId,
                                        questionnaireId = headerQid,
                                        courseCode = cCourseCode.ifBlank { courseCode },
                                        detailId = detailId,
                                        teacherCode = tObj.s("TeacherCode"),
                                        evaType = evaType,
                                        startTime = tObj.s("StartTime").ifBlank { header.s("StartTime") },
                                        endTime = tObj.s("EndTime").ifBlank { header.s("EndTime") }
                                    )
                                    expanded = true
                                }
                            }
                        }
                    }

                    if (!expanded) {
                        val detailId = row.s("DetailId")
                        if (detailId.isBlank()) continue
                        val teacher = row.s("TeacherName").ifBlank { row.s("TeacherNames") }
                        val ans = row.optInt("AnswerStatus", -1)
                        val label = when (ans) {
                            0 -> "未评价"
                            2 -> "已评价"
                            else -> if (status == "Finished") "已评价" else "未评价"
                        }
                        val id = "$taskId|$detailId"
                        out[id] = TeachingEvalTask(
                            id = id,
                            semester = rowSemester,
                            courseName = courseName,
                            teacher = teacher,
                            questionnaire = task.s("QuestionnaireName"),
                            status = label,
                            taskId = taskId,
                            questionnaireId = rowQid.ifBlank { row.s("QuestionnaireId") },
                            courseCode = courseCode,
                            detailId = detailId,
                            teacherCode = row.s("TeacherCode"),
                            evaType = evaType,
                            startTime = row.s("StartTime"),
                            endTime = row.s("EndTime")
                        )
                    }
                }
            }
        }
        return TeachEvalSyncResult(out.values.toList(), totalTask)
    }

    private suspend fun fetchTotalHeader(task: TeachingEvalTask): JSONObject {
        val qid = task.questionnaireId.toIntOrNull() ?: task.questionnaireId
        val evaCode = task.evaCode.ifBlank { "D11069_3244" }
        val params = JSONObject()
            .put("PersonCode", session.personCode)
            .put("QuestionnaireId", qid)
            .put("QId", qid)
            .put("QuestionnaireType", evaCode)
            .put("EvaluationRole", 1)
        if (task.taskId.isNotBlank()) params.put("TaskId", task.taskId)
        val json = call("Mycos.JP.Questionnaire.GetStudentQuestionnaireHeader", params, null, task.semester)
        return json.optJSONObject("Value")
            ?: throw TeachEvalException(json.s("Message").ifBlank { "未获取到总评问卷信息" })
    }

    private suspend fun fetchTotalQuestionnaire(task: TeachingEvalTask): JSONObject {
        val qid = task.questionnaireId.toIntOrNull() ?: task.questionnaireId
        val evaCode = task.evaCode.ifBlank { "D11069_3244" }
        val params = JSONObject()
            .put("QuestionnaireType", evaCode)
            .put("Id", qid)
        val json = call("Mycos.JP.Questionnaire.GetQuestionnaire", params, null, task.semester)
        return json.optJSONObject("Value")
            ?: throw TeachEvalException(json.s("Message").ifBlank { "未获取到总评问卷题目" })
    }

    /**
     * 提交教学质量总评：2 个满意度单选、1 个建议文本（可选）、4 个 0~10 认同度打分。
     * 与网页详情页一致使用 GetStudentQuestionnaireHeader + GetQuestionnaire + Mycos.JP.Questionnaire.SaveAnswer。
     */
    suspend fun submitTotalEval(
        task: TeachingEvalTask,
        firstChoice: Int,
        secondChoice: Int,
        suggestion: String,
        scores: List<Int>
    ): String {
        val startedAt = System.currentTimeMillis()
        if (task.questionnaireId.isBlank()) throw TeachEvalException("总评任务缺少问卷编号，请重新同步")
        val header = fetchTotalHeader(task)
        val ansStatus = header.optInt("AnswerStatus", 0)
        if (ansStatus == 2 || ansStatus == 3) return "已评价"
        val detailId = header.s("DetailId")
        if (detailId.isBlank()) throw TeachEvalException("总评任务缺少答卷编号，请重新同步")
        val questionnaire = fetchTotalQuestionnaire(task)

        val items = ArrayList<JSONObject>()
        val rawItems = questionnaire.optJSONArray("Items") ?: JSONArray()
        for (i in 0 until rawItems.length()) rawItems.optJSONObject(i)?.let { items.add(it) }
        items.sortWith(compareBy<JSONObject> { it.optInt("SortNumber", 0) }.thenBy { it.optLong("Id") })

        val singles = items.filter { it.optInt("SubjectType", 0) == 1 }
        if (singles.size < 2) throw TeachEvalException("总评问卷题目结构异常（缺少满意度单选）")
        fun validOption(item: JSONObject, choice: Int): Boolean {
            val opts = item.optJSONObject("Props")?.optJSONObject("Items")?.optJSONArray("Options") ?: return false
            for (i in 0 until opts.length()) if (opts.optJSONObject(i)?.optInt("Id") == choice) return true
            return false
        }
        if (!validOption(singles[0], firstChoice) || !validOption(singles[1], secondChoice)) {
            throw TeachEvalException("请选择学院和学校教学管理工作的满意度")
        }

        val subjects = JSONArray()
        subjects.put(
            JSONObject().put("SubjectId", singles[0].optLong("Id"))
                .put("SubjectItems", JSONArray().put(JSONObject().put("OptionId", firstChoice)))
        )
        subjects.put(
            JSONObject().put("SubjectId", singles[1].optLong("Id"))
                .put("SubjectItems", JSONArray().put(JSONObject().put("OptionId", secondChoice)))
        )

        val suggestionTitle = suggestion.trim()
        if (suggestionTitle.isNotEmpty()) {
            val textItem = items.firstOrNull { it.optInt("SubjectType", 0) == 4 || it.optInt("SubjectType", 0) == 0 }
            if (textItem != null) {
                val optionId = firstOptionId(textItem)
                subjects.put(
                    JSONObject().put("SubjectId", textItem.optLong("Id"))
                        .put(
                            "SubjectItems",
                            JSONArray().put(
                                JSONObject().put("OptionId", optionId)
                                    .put("ItemValue", suggestionTitle.take(3000))
                            )
                        )
                )
            }
        }

        val markItems = items.filter { it.optInt("SubjectType", 0) == 7 }
        if (markItems.size < 4) throw TeachEvalException("总评问卷题目结构异常（缺少认同度打分）")
        for (i in 0 until markItems.size) {
            val item = markItems[i]
            val max = scoreMax(item).let { if (it in 1..10) it else 10 }
            val raw = scores.getOrNull(i) ?: throw TeachEvalException("请填写全部 4 项认同度得分")
            val score = raw.coerceIn(0, max)
            subjects.put(
                JSONObject().put("SubjectId", item.optLong("Id"))
                    .put(
                        "SubjectItems",
                        JSONArray().put(
                            JSONObject().put("OptionId", firstOptionId(item))
                                .put("ItemScore", score)
                                .put("ItemValue", "")
                        )
                    )
            )
        }

        val evaCode = task.evaCode.ifBlank { "D11069_3244" }
        val qid = task.questionnaireId.toIntOrNull() ?: task.questionnaireId
        val version = questionnaire.optInt("Version", header.optInt("Version", 1)).let { if (it > 0) it else 1 }
        val authKey = rsaPublicKey().let { (exp, mod) ->
            TeachEvalCrypto.rsaEncryptHex("$detailId&${session.personCode}", exp, mod)
        }
        val params = JSONObject()
        params.put("DetailId", detailId.toLongOrNull() ?: detailId)
        params.put("QuestionnaireId", qid)
        params.put("QuestionnaireType", evaCode)
        params.put("Version", version)
        params.put("PersonCode", session.personCode)
        params.put("TotalAnsweredSecond", max(1, ((System.currentTimeMillis() - startedAt) / 1000L).toInt()))
        params.put("ClientType", 1)
        params.put("Subjects", subjects)
        params.put("AuthKey", authKey)
        params.put("IsChange", 0)

        val resp = call("Mycos.JP.Questionnaire.SaveAnswer", params, null, task.semester)
        val value = resp.opt("Value")
        val ok = value == true || value?.toString() == "true" || resp.optBoolean("Value", false)
        if (!ok) throw TeachEvalException(resp.s("Message").ifBlank { "总评提交未成功" })
        return "已评价"
    }

    private suspend fun rsaPublicKey(): Pair<String, String> {
        rsaPublic?.let { return it }
        val json = call("Login/GetPublicKey", JSONObject(), "apiservice", session.semester)
        val value = json.optJSONObject("Value") ?: throw TeachEvalException("未获取到评教公钥")
        val exp = value.s("PublicKey").ifBlank { "010001" }
        val mod = value.s("PublicValue")
        if (mod.isBlank()) throw TeachEvalException("评教公钥为空")
        return Pair(exp, mod).also { rsaPublic = it }
    }

    private fun parseReasonRule(header: JSONObject): TeachEvalScoring.ReasonRule {
        val raw = header.opt("ReasonSetting") ?: return TeachEvalScoring.ReasonRule()
        val obj = when (raw) {
            is JSONObject -> raw
            is String -> runCatching { JSONObject(raw) }.getOrNull()
            else -> null
        } ?: return TeachEvalScoring.ReasonRule()
        return TeachEvalScoring.ReasonRule(
            minScore = obj.optDouble("MinScore", 0.0).let { if (it > 0) it.roundToInt() else 0 },
            minInclude = obj.optBoolean("MinInclude", true),
            maxScore = obj.optDouble("MaxScore", 0.0).let { if (it > 0) it.roundToInt() else 0 },
            maxInclude = obj.optBoolean("MaxInclude", true),
            isSetTxtNum = obj.optBoolean("IsSetTxtNum", false),
            maxTxtNum = obj.optInt("MaxTxtNum", 0)
        )
    }

    private fun firstOptionId(item: JSONObject): Int {
        val options = item.optJSONObject("Props")?.optJSONObject("Items")?.optJSONArray("Options")
        return options?.optJSONObject(0)?.optInt("Id", 1) ?: 1
    }

    private fun scoreMax(item: JSONObject): Int {
        val props = item.optJSONObject("Props")
        val custom = props?.optJSONObject("CustomAttr")?.optJSONObject("DataOptions")
        val maxValue = custom?.optDouble("MaxValue", 0.0)?.roundToInt() ?: 0
        if (maxValue > 0) return maxValue
        val score = item.optDouble("Score", 0.0).roundToInt()
        if (score > 0) return score
        val band = props?.optJSONObject("Items")?.optJSONArray("Options")?.optJSONObject(0)
            ?.optDouble("BandScore", 0.0)?.roundToInt() ?: 0
        return if (band > 0) band else 100
    }

    private fun scoreMin(item: JSONObject): Int {
        val custom = item.optJSONObject("Props")?.optJSONObject("CustomAttr")?.optJSONObject("DataOptions")
        return custom?.optDouble("MinValue", 0.0)?.roundToInt()?.coerceAtLeast(0) ?: 0
    }

    private fun orderedItems(answer: JSONObject): List<JSONObject> {
        val items = answer.optJSONArray("Items") ?: return emptyList()
        val byId = HashMap<Long, JSONObject>()
        val original = ArrayList<JSONObject>()
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            original.add(it)
            byId[it.optLong("Id")] = it
        }
        val order = answer.optJSONArray("PositionOrder")
        if (order == null || order.length() == 0) return original
        val ordered = ArrayList<JSONObject>()
        val used = HashSet<Long>()
        for (i in 0 until order.length()) {
            val id = order.optLong(i, -1L)
            val it = byId[id] ?: continue
            ordered.add(it)
            used.add(id)
        }
        for (it in original) if (it.optLong("Id") !in used) ordered.add(it)
        return ordered
    }

    private data class BuiltAnswers(
        val subjects: JSONArray,
        val totalScore: Int,
        val textUsed: Boolean
    )

    private fun buildAnswers(
        answer: JSONObject,
        template: List<Int>,
        comment: String,
        rule: TeachEvalScoring.ReasonRule
    ): BuiltAnswers {
        val items = orderedItems(answer)
        val scoreItems = items.filter { it.optInt("SubjectType", 0) == 7 }
        val maxes = scoreItems.map { scoreMax(it) }
        val mins = scoreItems.map { scoreMin(it) }
        val chosen = TeachEvalScoring.chooseItemScores(template, maxes, mins)
        val scoreByItem = HashMap<Long, Int>()
        scoreItems.forEachIndexed { idx, item -> scoreByItem[item.optLong("Id")] = chosen[idx] }

        val defaultComment = "老师授课认真负责，讲解清晰，收获很大。"
        val textValue = comment.trim().ifBlank { defaultComment }
        val subjects = JSONArray()
        var totalScore = 0
        var textUsed = false

        for (item in items) {
            val id = item.optLong("Id")
            val type = item.optInt("SubjectType", 0)
            val optionId = firstOptionId(item)
            when (type) {
                7 -> { // MarkScore 打分题
                    val score = scoreByItem[id] ?: chosen.lastOrNull() ?: 0
                    totalScore += score
                    val sub = JSONObject().put("SubjectId", id)
                    val arr = JSONArray().put(
                        JSONObject().put("OptionId", optionId).put("ItemScore", score)
                    )
                    sub.put("SubjectItems", arr)
                    subjects.put(sub)
                }
                4, 0 -> { // UEdito / FeedBack 文本题
                    textUsed = true
                    val maxLen = item.optJSONObject("Props")?.optJSONObject("CustomAttr")
                        ?.optJSONObject("DataOptions")?.optInt("MaxValue", 0) ?: 0
                    val text = if (maxLen > 0) textValue.take(maxLen) else textValue
                    val sub = JSONObject().put("SubjectId", id)
                    sub.put(
                        "SubjectItems",
                        JSONArray().put(JSONObject().put("OptionId", optionId).put("ItemValue", text))
                    )
                    subjects.put(sub)
                }
                1 -> { // SingleSelect 选择题：按模板值匹配最接近的选项
                    val options = item.optJSONObject("Props")?.optJSONObject("Items")?.optJSONArray("Options")
                    if (options != null && options.length() > 0) {
                        val target = template.getOrNull(scoreItems.size) ?: template.lastOrNull() ?: 0
                        var bestId = options.optJSONObject(0)?.optInt("Id", optionId) ?: optionId
                        var bestDiff = Double.MAX_VALUE
                        var bestBand = -1.0
                        for (i in 0 until options.length()) {
                            val opt = options.optJSONObject(i) ?: continue
                            val band = opt.optDouble("BandScore", 0.0)
                            if (band > bestBand) bestBand = band
                            val diff = kotlin.math.abs(band - target)
                            if (diff < bestDiff) {
                                bestDiff = diff
                                bestId = opt.optInt("Id", bestId)
                            }
                        }
                        totalScore += bestBand.coerceAtLeast(0.0).roundToInt()
                        val sub = JSONObject().put("SubjectId", id)
                        sub.put("SubjectItems", JSONArray().put(JSONObject().put("OptionId", bestId)))
                        subjects.put(sub)
                    }
                }
                2 -> { // MultiSelect：选取最高分选项
                    val options = item.optJSONObject("Props")?.optJSONObject("Items")?.optJSONArray("Options")
                    if (options != null && options.length() > 0) {
                        var bestId = optionId
                        var bestBand = Double.MIN_VALUE
                        for (i in 0 until options.length()) {
                            val opt = options.optJSONObject(i) ?: continue
                            val band = opt.optDouble("BandScore", 0.0)
                            if (band > bestBand) { bestBand = band; bestId = opt.optInt("Id", optionId) }
                        }
                        totalScore += bestBand.coerceAtLeast(0.0).roundToInt()
                        val sub = JSONObject().put("SubjectId", id)
                        sub.put("SubjectItems", JSONArray().put(JSONObject().put("OptionId", bestId)))
                        subjects.put(sub)
                    }
                }
            }
        }
        return BuiltAnswers(subjects, totalScore, textUsed)
    }

    /** 提交单个教师的期末评价；模板成绩按评分题顺序套用，若达到高分/低分阈值使用提交时单独填写的原因。 */
    suspend fun submitTask(
        task: TeachingEvalTask,
        templateScores: List<Int>,
        comment: String,
        reason: String = ""
    ): String {
        val startedAt = System.currentTimeMillis()
        if (task.detailId.isBlank()) throw TeachEvalException("任务缺少教师评教编号，请重新同步")
        if (task.courseCode.isBlank()) throw TeachEvalException("任务缺少课程代码，请重新同步")
        if (task.questionnaireId.isBlank()) throw TeachEvalException("任务缺少问卷编号，请重新同步")
        if (comment.trim().isBlank()) throw TeachEvalException("请先填写对课程或老师的建议")

        val header = fetchHeader(task.taskId, task.questionnaireId, task.courseCode, task.semester)
        // 以最新 Header 中的状态为准：若已不是待评价则跳过提交
        var latestStatus = -1
        val courses = header.optJSONArray("CourseList") ?: JSONArray()
        for (ci in 0 until courses.length()) {
            if (latestStatus >= 0) break
            val cObj = courses.optJSONObject(ci) ?: continue
            if (cObj.s("CourseCode").isNotBlank() && cObj.s("CourseCode") != task.courseCode) continue
            val teachers = cObj.optJSONArray("TeacherList") ?: JSONArray()
            for (ti in 0 until teachers.length()) {
                val t = teachers.optJSONObject(ti) ?: continue
                if (t.s("DetailId") == task.detailId) {
                    latestStatus = t.optInt("AnswerStatus", 0)
                    break
                }
            }
        }
        if (latestStatus > 0) return "已评价"

        val answer = fetchAnswer(header, task.questionnaireId, task.detailId, task.semester)
        val rule = parseReasonRule(header)
        val built = buildAnswers(answer, templateScores, comment, rule)
        if (built.subjects.length() == 0) throw TeachEvalException("评教问卷没有可提交的题目")

        val authKey = rsaPublicKey().let { (exp, mod) ->
            TeachEvalCrypto.rsaEncryptHex("${task.detailId}&${session.personCode}", exp, mod)
        }
        val qid = task.questionnaireId.toIntOrNull()
        val version = answer.optInt("Version", header.optInt("Version", 1)).let { if (it > 0) it else 1 }

        val params = JSONObject()
        params.put("DetailId", task.detailId.toLongOrNull() ?: task.detailId)
        params.put("QuestionnaireId", qid ?: task.questionnaireId)
        params.put("QuestionnaireType", "Final")
        params.put("Version", version)
        params.put("PersonCode", session.personCode)
        params.put("TotalAnsweredSecond", max(10, ((System.currentTimeMillis() - startedAt) / 1000L).toInt()))
        params.put("ClientType", 1)
        params.put("Subjects", built.subjects)
        params.put("AuthKey", authKey)
        params.put("IsChange", 0)

        if (header.optInt("IsScore", 1) == 1 && TeachEvalScoring.needsEvaluateReason(built.totalScore, rule)) {
            val high = TeachEvalScoring.needsHighReason(built.totalScore, rule)
            val reasonText = TeachEvalScoring.buildEvaluateReason(reason, high, rule)
            if (reasonText.isBlank()) {
                val label = if (high) "高分" else "低分"
                throw TeachEvalException("评教总分触发${label}评价原因要求，请先在提交弹窗中填写评教原因")
            }
            if (rule.isSetTxtNum && rule.maxTxtNum > 0 && reasonText.length < rule.maxTxtNum) {
                throw TeachEvalException("评教原因不少于 ${rule.maxTxtNum} 字")
            }
            params.put("QTResultValue", JSONObject().put("EvaluateReason", reasonText).toString())
        }

        val resp = call("Mycos.JP.Questionnaire.SaveAnswer", params, null, task.semester)
        val value = resp.opt("Value")
        val ok = value == true || value?.toString() == "true" || resp.optBoolean("Value", false)
        if (!ok) {
            val msg = resp.s("Message").ifBlank { "提交未成功" }
            throw TeachEvalException(msg)
        }
        return "已评价"
    }

    companion object {
        private const val EVAL_BASE = "https://ievaluate.jlu.edu.cn"

        private fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}