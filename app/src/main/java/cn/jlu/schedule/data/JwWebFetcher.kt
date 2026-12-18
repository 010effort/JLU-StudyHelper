package cn.jlu.schedule.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import cn.jlu.schedule.auth.CasClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/** 隐藏 WebView 的持有者：由 MainActivity 在 onCreate 中挂载，供 MainViewModel / JwNativeClient 使用。 */
object JwWebBridge {
    @Volatile
    var fetcher: JwWebFetcher? = null
        private set

    fun attach(f: JwWebFetcher) {
        fetcher = f
    }

    fun detach(f: JwWebFetcher) {
        if (fetcher === f) fetcher = null
    }
}

data class WebFetchResult(
    val status: Int,
    val finalUrl: String,
    val body: String,
    val error: String? = null
)

/**
 * 教务 .do 接口通道（参照 JLU_schedule + SuperJLU 的已验证做法）：
 *
 * 1. 应用入口激活：用 CookieManager 当前 Cookie 直接 GET 应用入口页（等价 JLU_schedule
 *    QuickImportActivity/ExamScheduleActivity 的 buildHookedXxxDocument，确认入口返回 200、
 *    落地 iedu，并让服务端签发该应用的 _WEU 等 Cookie；顺手把 Set-Cookie 写回 CookieManager）。
 * 2. 模块接口请求：在隐藏 WebView 里用 loadDataWithBaseURL 建一个 origin 为
 *    https://iedu.jlu.edu.cn 的轻量页面（无需等待沉重的 EMAP 页面脚本加载），在页面上下文内
 *    用 XMLHttpRequest POST 调 .do 接口，Cookie/Origin/Referer/Sec-Fetch-* 由浏览器内核生成，
 *    响应经 @JavascriptInterface 分块回传。
 *
 * 每次成功请求后由 JwNativeClient 调 cas.importWebViewCookies() 保持 OkHttp CookieJar 同步。
 */
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
class JwWebFetcher(context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mutex = Mutex()
    private val nextId = AtomicInteger(0)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<WebFetchResult>>()
    private val chunks = HashMap<String, ArrayList<String>>()
    private val chunksLock = Any()

    private var loadedBase: String? = null
    private var pageLoaded = false
    private var expectingDataLoad = false
    private var loadWaiter: CompletableDeferred<Unit>? = null
    private val activationAt = HashMap<String, Long>()

    /** 最近一次入口/请求的诊断信息，用于错误提示定位问题。 */
    @Volatile
    var lastPageInfo: String = ""
        private set

    val webView: WebView = WebView(context).also { wv ->
        wv.setBackgroundColor(Color.TRANSPARENT)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.userAgentString = CasClient.UA
        wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        wv.addJavascriptInterface(Bridge(), "JluJwBridge")
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!expectingDataLoad && (url.isNullOrBlank() || url.startsWith("about:"))) return
                pageLoaded = true
                loadWaiter?.let { waiter ->
                    if (!waiter.isCompleted) waiter.complete(Unit)
                }
                loadWaiter = null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url ?: return false
                return !(url.scheme == "https" || url.scheme == "http")
            }
        }
        wv.layoutParams = ViewGroup.LayoutParams(1, 1)
    }

    // ---------------- 应用入口激活（原生 HTTP，使用 CookieManager 的浏览器 Cookie） ----------------

    /**
     * GET 应用入口页并跟随重定向（最多 8 跳），每跳响应的 Set-Cookie 写回 CookieManager。
     * 对齐 JLU_schedule 的做法：Cookie 取自 CookieManager，UA 为移动端，Referer 为教务门户。
     */
    fun activateApp(indexUrl: String, force: Boolean = false): WebFetchResult {
        val now = System.currentTimeMillis()
        val last = activationAt[indexUrl] ?: 0L
        if (!force && now - last < 60_000L) {
            return WebFetchResult(200, indexUrl, "")
        }
        val cm = CookieManager.getInstance()
        var current = indexUrl
        var hops = 0
        try {
            while (hops < 8) {
                val conn = (URL(current).openConnection() as HttpURLConnection)
                conn.connectTimeout = 15_000
                conn.readTimeout = 20_000
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", CasClient.UA)
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                conn.setRequestProperty("Upgrade-Insecure-Requests", "1")
                conn.setRequestProperty("Referer", CasClient.PORTAL_URL)
                val cookie = runCatching { cm.getCookie(current) }.getOrNull().orEmpty()
                if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
                val code: Int
                val loc: String?
                val contentType: String?
                val body: String
                try {
                    code = conn.responseCode
                    loc = conn.getHeaderField("Location")
                    contentType = conn.contentType
                    // 回写 Set-Cookie（逐个写法，保证属性完整）
                    runCatching {
                        conn.headerFields?.forEach { (k, values) ->
                            if (k != null && k.equals("Set-Cookie", true)) {
                                values.forEach { value -> runCatching { cm.setCookie(current, value) } }
                            }
                        }
                    }
                    if (code in 300..399 && !loc.isNullOrBlank()) {
                        current = URL(URL(current), loc).toString()
                        conn.disconnect()
                        hops++
                        continue
                    }
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    body = stream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
                } finally {
                    runCatching { conn.disconnect() }
                }
                runCatching { cm.flush() }
                val host = runCatching { Uri.parse(current).host }.getOrNull().orEmpty()
                val snippet = stripHtml(body).take(120)
                lastPageInfo = "入口 GET $current -> HTTP $code, host=$host, type=${contentType.orEmpty().take(40)}, 正文「$snippet」"
                val login = host == "cas.jlu.edu.cn" || body.contains("id=\"loginForm\"") || body.contains("id='loginForm'")
                if (login) return WebFetchResult(401, current, "CAS_LOGIN")
                if (code == 403) return WebFetchResult(403, current, body)
                if (code !in 200..299) return WebFetchResult(code, current, body)
                if (host != "iedu.jlu.edu.cn") {
                    return WebFetchResult(-1, current, "", "应用入口最终落在 $host")
                }
                activationAt[indexUrl] = System.currentTimeMillis()
                return WebFetchResult(200, current, "")
            }
            return WebFetchResult(-1, current, "", "应用入口重定向次数过多")
        } catch (e: Exception) {
            return WebFetchResult(-1, indexUrl, "", "应用入口请求异常：${e.message ?: e.javaClass.simpleName}")
        }
    }

    // ---------------- 轻量同源页面 + 页面内 XHR ----------------

    private suspend fun ensureSyntheticPage(baseUrl: String, forceReload: Boolean): WebFetchResult? {
        if (!forceReload && loadedBase == baseUrl && pageLoaded) return null
        loadedBase = baseUrl
        pageLoaded = false
        expectingDataLoad = true
        val waiter = CompletableDeferred<Unit>()
        loadWaiter?.let { if (!it.isCompleted) it.complete(Unit) }
        loadWaiter = waiter
        webView.stopLoading()
        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>jw-bridge</title></head><body></body></html>"
        webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", baseUrl)
        return try {
            withTimeout(8_000L) { waiter.await() }
            null
        } catch (e: TimeoutCancellationException) {
            WebFetchResult(-1, baseUrl, "", "初始化教务页面上下文超时")
        } finally {
            expectingDataLoad = false
            if (loadWaiter === waiter) loadWaiter = null
        }
    }

    private suspend fun evaluateString(js: String): String? = suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(js) { raw ->
            if (cont.isActive) {
                val decoded = runCatching {
                    JSONTokener(raw).nextValue() as? String
                }.getOrNull() ?: raw.orEmpty()
                cont.resume(decoded)
            }
        }
    }

    private suspend fun fetchOnce(url: String, fields: List<Pair<String, String>>, timeoutMs: Long): WebFetchResult {
        val id = nextId.incrementAndGet().toString()
        val deferred = CompletableDeferred<WebFetchResult>()
        pending[id] = deferred
        val body = fields.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        val js = buildXhrJs(id, url, body)
        withContext(Dispatchers.Main.immediate) {
            webView.evaluateJavascript(js, null)
        }
        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            WebFetchResult(-1, "", "", "请求超时")
        } finally {
            pending.remove(id)
            synchronized(chunksLock) { chunks.remove(id) }
        }
    }

    /** 页面上下文内的 XHR POST（与 JLU_schedule FALLBACK_FETCH_JS 同一思路）。 */
    private fun buildXhrJs(id: String, url: String, body: String): String = """
        (function(){
          var id=${JSONObject.quote(id)};
          var u=${JSONObject.quote(url)};
          var b=${JSONObject.quote(body)};
          function send(s, url2, t){
            try {
              t = t || '';
              var size = 150000;
              if (t.length > size) {
                var n = Math.ceil(t.length / size);
                for (var i = 0; i < n; i++) {
                  JluJwBridge.onChunk(id, i, t.substring(i * size, (i + 1) * size));
                }
                JluJwBridge.onLargeDone(id, s, url2, n);
              } else {
                JluJwBridge.onSmallDone(id, s, url2, t);
              }
            } catch (e) {
              try { JluJwBridge.onFail(id, String(e)); } catch (ignore) {}
            }
          }
          try {
            var xhr = new XMLHttpRequest();
            xhr.open('POST', u, true);
            xhr.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded; charset=UTF-8');
            xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
            xhr.setRequestHeader('Accept', 'application/json, text/javascript, */*; q=0.01');
            xhr.onreadystatechange = function(){
              if (xhr.readyState !== 4) return;
              var ru = u;
              try { if (xhr.responseURL) ru = xhr.responseURL; } catch (e) {}
              send(xhr.status || -1, ru, xhr.responseText || '');
            };
            xhr.onerror = function(){
              JluJwBridge.onFail(id, 'XHR network error, status=' + xhr.status);
            };
            xhr.ontimeout = function(){
              JluJwBridge.onFail(id, 'XHR timeout');
            };
            xhr.send(b);
          } catch (e) {
            JluJwBridge.onFail(id, String(e));
          }
        })()
    """.trimIndent()

    /**
     * 在应用入口页的同源上下文中 POST 表单并返回响应文本。
     * 注意：调用前通常先调用 activateApp(indexUrl) 激活 _WEU 等 Cookie。
     */
    suspend fun postForm(
        indexUrl: String,
        url: String,
        fields: List<Pair<String, String>>,
        forceReload: Boolean = false,
        timeoutMs: Long = 40_000L
    ): WebFetchResult = withContext(Dispatchers.Main.immediate) {
        @Suppress("UNUSED_VARIABLE") val ignored = indexUrl
        val originBase = "https://iedu.jlu.edu.cn/"
        mutex.withLock {
            val prep = ensureSyntheticPage(originBase, forceReload)
            if (prep != null) return@withLock prep
            // 确认页面 origin 正确（loadDataWithBaseURL 的 baseUrl 决定原与 Cookie 域）
            val where = runCatching {
                evaluateString("(function(){return (location.origin||'') + '|' + (location.href||'');})()")
            }.getOrNull().orEmpty()
            if (!where.startsWith("https://iedu.jlu.edu.cn")) {
                return@withLock WebFetchResult(-1, originBase, "", "页面上下文 origin 异常：$where")
            }
            val result = fetchOnce(url, fields, timeoutMs)
            if (result.status in 200..299) {
                val finalHost = runCatching { Uri.parse(result.finalUrl).host }.getOrNull().orEmpty()
                if (finalHost == "cas.jlu.edu.cn") {
                    return@withLock result.copy(status = 401, body = "CAS_LOGIN")
                }
            }
            result
        }
    }

    /** 会话刷新/切换账号后调用：丢弃缓存状态，下一次请求重新初始化。 */
    fun invalidate() {
        val action = Runnable {
            runCatching {
                loadedBase = null
                pageLoaded = false
                expectingDataLoad = false
                lastPageInfo = ""
                activationAt.clear()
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
            webView.removeJavascriptInterface("JluJwBridge")
            webView.destroy()
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onSmallDone(id: String, status: Int, url: String?, body: String?) {
            pending.remove(id)?.complete(WebFetchResult(status, url ?: "", body ?: ""))
        }

        @JavascriptInterface
        fun onChunk(id: String, index: Int, part: String?) {
            synchronized(chunksLock) {
                var list = chunks[id]
                if (list == null) {
                    list = ArrayList()
                    chunks[id] = list
                }
                while (list.size <= index) list.add("")
                list[index] = part ?: ""
            }
        }

        @JavascriptInterface
        fun onLargeDone(id: String, status: Int, url: String?, count: Int) {
            val full = synchronized(chunksLock) {
                val list = chunks.remove(id)
                if (list == null) "" else list.take(count).joinToString("")
            }
            pending.remove(id)?.complete(WebFetchResult(status, url ?: "", full))
        }

        @JavascriptInterface
        fun onFail(id: String, message: String?) {
            pending.remove(id)?.complete(WebFetchResult(-1, "", "", message ?: "页面内请求失败"))
        }
    }

    companion object {
        private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

        private fun stripHtml(text: String): String = text
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}