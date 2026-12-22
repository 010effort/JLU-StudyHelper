package cn.jlu.schedule.auth

import android.content.Context
import android.webkit.CookieManager
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 与离线样本 des.js 的 strEnc(data,"1","2","3") 逐字节对齐的位级移植。
 * 注意：该网页版 DES 的密钥置换（PC-1 顺序）与标准 DES 不同，不能用 JCE 的 DES 直接替代。
 */
object CasCrypto {
    private val s1 = arrayOf(
        intArrayOf(14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7),
        intArrayOf(0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8),
        intArrayOf(4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0),
        intArrayOf(15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13)
    )
    private val s2 = arrayOf(
        intArrayOf(15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10),
        intArrayOf(3, 13, 4, 7, 15, 2, 8, 14, 12, 0, 1, 10, 6, 9, 11, 5),
        intArrayOf(0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15),
        intArrayOf(13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9)
    )
    private val s3 = arrayOf(
        intArrayOf(10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8),
        intArrayOf(13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1),
        intArrayOf(13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7),
        intArrayOf(1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12)
    )
    private val s4 = arrayOf(
        intArrayOf(7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15),
        intArrayOf(13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9),
        intArrayOf(10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4),
        intArrayOf(3, 15, 0, 6, 10, 1, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14)
    )
    private val s5 = arrayOf(
        intArrayOf(2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9),
        intArrayOf(14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6),
        intArrayOf(4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14),
        intArrayOf(11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3)
    )
    private val s6 = arrayOf(
        intArrayOf(12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11),
        intArrayOf(10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8),
        intArrayOf(9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6),
        intArrayOf(4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13)
    )
    private val s7 = arrayOf(
        intArrayOf(4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1),
        intArrayOf(13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6),
        intArrayOf(1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2),
        intArrayOf(6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12)
    )
    private val s8 = arrayOf(
        intArrayOf(13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7),
        intArrayOf(1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2),
        intArrayOf(7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8),
        intArrayOf(2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11)
    )
    private val sBoxes = arrayOf(s1, s2, s3, s4, s5, s6, s7, s8)

    private val pTable = intArrayOf(
        15, 6, 19, 20, 28, 11, 27, 16, 0, 14, 22, 25, 4, 17, 30, 9,
        1, 7, 23, 13, 31, 26, 2, 8, 18, 12, 29, 5, 21, 10, 3, 24
    )
    private val fpTable = intArrayOf(
        39, 7, 47, 15, 55, 23, 63, 31, 38, 6, 46, 14, 54, 22, 62, 30,
        37, 5, 45, 13, 53, 21, 61, 29, 36, 4, 44, 12, 52, 20, 60, 28,
        35, 3, 43, 11, 51, 19, 59, 27, 34, 2, 42, 10, 50, 18, 58, 26,
        33, 1, 41, 9, 49, 17, 57, 25, 32, 0, 40, 8, 48, 16, 56, 24
    )
    private val pc2 = intArrayOf(
        13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9, 22, 18, 11, 3,
        25, 7, 15, 6, 26, 19, 12, 1, 40, 51, 30, 36, 46, 54, 29, 39,
        50, 44, 32, 47, 43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31
    )
    private val loop = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)

    private fun strToBt(str: String): IntArray {
        val bt = IntArray(64)
        val len = minOf(str.length, 4)
        for (i in 0 until len) {
            val k = str[i].code
            for (j in 0 until 16) {
                bt[16 * i + j] = (k shr (15 - j)) and 1
            }
        }
        return bt
    }

    private fun getKeyBytes(key: String): List<IntArray> {
        if (key.isEmpty()) return emptyList()
        val out = ArrayList<IntArray>()
        var i = 0
        while (i < key.length) {
            out.add(strToBt(key.substring(i, minOf(i + 4, key.length))))
            i += 4
        }
        return out
    }

    private fun initPermute(original: IntArray): IntArray {
        val ip = IntArray(64)
        for (i in 0..3) {
            val m = 1 + i * 2
            val n = i * 2
            for (k in 0..7) {
                val j = 7 - k
                ip[i * 8 + k] = original[j * 8 + m]
                ip[i * 8 + k + 32] = original[j * 8 + n]
            }
        }
        return ip
    }

    private fun expandPermute(right: IntArray): IntArray {
        val ep = IntArray(48)
        for (i in 0..7) {
            ep[i * 6] = if (i == 0) right[31] else right[i * 4 - 1]
            ep[i * 6 + 1] = right[i * 4]
            ep[i * 6 + 2] = right[i * 4 + 1]
            ep[i * 6 + 3] = right[i * 4 + 2]
            ep[i * 6 + 4] = right[i * 4 + 3]
            ep[i * 6 + 5] = if (i == 7) right[0] else right[i * 4 + 4]
        }
        return ep
    }

    private fun sBoxPermute(e: IntArray): IntArray {
        val out = IntArray(32)
        for (m in 0..7) {
            val i = e[m * 6] * 2 + e[m * 6 + 5]
            val j = e[m * 6 + 1] * 8 + e[m * 6 + 2] * 4 + e[m * 6 + 3] * 2 + e[m * 6 + 4]
            val v = sBoxes[m][i][j]
            out[m * 4] = (v shr 3) and 1
            out[m * 4 + 1] = (v shr 2) and 1
            out[m * 4 + 2] = (v shr 1) and 1
            out[m * 4 + 3] = v and 1
        }
        return out
    }

    private fun pPermute(input: IntArray): IntArray = IntArray(32) { input[pTable[it]] }

    private fun finallyPermute(input: IntArray): IntArray = IntArray(64) { input[fpTable[it]] }

    private fun generateKeys(keyByte: IntArray): Array<IntArray> {
        val key = IntArray(56)
        for (i in 0..6) {
            for (j in 0..7) {
                val k = 7 - j
                key[i * 8 + j] = keyByte[8 * k + i]
            }
        }
        val keys = Array(16) { IntArray(48) }
        for (i in 0..15) {
            for (step in 0 until loop[i]) {
                val tempLeft = key[0]
                val tempRight = key[28]
                for (k in 0..26) {
                    key[k] = key[k + 1]
                    key[28 + k] = key[29 + k]
                }
                key[27] = tempLeft
                key[55] = tempRight
            }
            for (m in 0..47) keys[i][m] = key[pc2[m]]
        }
        return keys
    }

    private fun enc(dataByte: IntArray, keyByte: IntArray): IntArray {
        val keys = generateKeys(keyByte)
        val ipByte = initPermute(dataByte)
        var ipLeft = ipByte.copyOfRange(0, 32)
        var ipRight = ipByte.copyOfRange(32, 64)
        for (round in 0..15) {
            val tempLeft = ipLeft.copyOf()
            for (j in 0..31) ipLeft[j] = ipRight[j]
            val e = expandPermute(ipRight)
            for (m in 0..47) e[m] = e[m] xor keys[round][m]
            val s = sBoxPermute(e)
            val p = pPermute(s)
            val tempRight = IntArray(32) { p[it] xor tempLeft[it] }
            for (n in 0..31) ipRight[n] = tempRight[n]
        }
        val finalData = IntArray(64)
        for (i in 0..31) {
            finalData[i] = ipRight[i]
            finalData[32 + i] = ipLeft[i]
        }
        return finallyPermute(finalData)
    }

    private fun bt64ToHex(bt: IntArray): String {
        val sb = StringBuilder()
        var i = 0
        while (i < 64) {
            var v = 0
            for (k in 0..3) v = (v shl 1) or bt[i + k]
            sb.append("0123456789ABCDEF"[v])
            i += 4
        }
        return sb.toString()
    }

    fun strEnc(data: String, firstKey: String = "1", secondKey: String = "2", thirdKey: String = "3"): String {
        if (data.isEmpty()) return ""
        val keyBlocks = listOf(getKeyBytes(firstKey), getKeyBytes(secondKey), getKeyBytes(thirdKey))
        val sb = StringBuilder()
        var i = 0
        while (i < data.length) {
            val chunk = data.substring(i, minOf(i + 4, data.length))
            var bt = strToBt(chunk)
            keyBlocks.forEach { list -> list.forEach { k -> bt = enc(bt, k) } }
            sb.append(bt64ToHex(bt))
            i += 4
        }
        return sb.toString()
    }
}

class PersistentCookieJar(context: Context) : CookieJar {
    private val prefs = context.getSharedPreferences("cas_cookies", Context.MODE_PRIVATE)

    private fun load(): MutableList<Cookie> {
        val list = mutableListOf<Cookie>()
        runCatching {
            val raw = prefs.getString("cookies", "[]") ?: "[]"
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val url = o.optString("url").toHttpUrlOrNull() ?: continue
                val builder = Cookie.Builder()
                    .name(o.optString("name"))
                    .value(o.optString("value"))
                    .domain(o.optString("domain"))
                    .path(o.optString("path", "/"))
                if (o.optBoolean("secure")) builder.secure()
                if (o.optBoolean("httpOnly")) builder.httpOnly()
                val exp = o.optLong("expires", -1)
                if (exp > 0) builder.expiresAt(exp)
                list.add(builder.build())
            }
        }
        return list
    }

    private fun save(list: List<Cookie>) {
        val arr = JSONArray()
        val now = System.currentTimeMillis()
        list.filter { it.expiresAt > now }.forEach { c ->
            val o = JSONObject()
            o.put("name", c.name)
            o.put("value", c.value)
            o.put("domain", c.domain)
            o.put("path", c.path)
            o.put("secure", c.secure)
            o.put("httpOnly", c.httpOnly)
            o.put("expires", c.expiresAt)
            o.put("url", "https://${c.domain.removePrefix(".")}/")
            arr.put(o)
        }
        prefs.edit().putString("cookies", arr.toString()).apply()
    }

    /** 教务 iedu 域的核心会话 Cookie：同名旧值（不同 path 来源）必须先清掉，避免遮蔽新值。 */
    private fun isIeduCore(c: Cookie): Boolean {
        val d = c.domain.lowercase()
        val n = c.name.lowercase()
        return d.contains("iedu.jlu.edu.cn") &&
            (n == "jsessionid" || n == "gs_sessionid" || n == "_weu" || n == "route")
    }

    private fun putReplacing(current: MutableList<Cookie>, nc: Cookie) {
        if (isIeduCore(nc)) {
            current.removeAll { it.name.equals(nc.name, true) && it.domain.equals(nc.domain, true) }
        } else {
            current.removeAll { it.name == nc.name && it.domain == nc.domain && it.path == nc.path }
        }
        if (nc.expiresAt > System.currentTimeMillis()) current.add(nc)
    }

    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val current = load().toMutableList()
        cookies.forEach { nc -> putReplacing(current, nc) }
        save(current)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        // 路径越具体越优先，同名 Cookie 只保留匹配度最高的一个（参照 JLU_schedule CampusCookieJar）
        val matched = load().filter { it.expiresAt > now && it.matches(url) }
            .sortedByDescending { it.path.length }
        val dedup = LinkedHashMap<String, Cookie>()
        matched.forEach { if (!dedup.containsKey(it.name)) dedup[it.name] = it }
        return dedup.values.toList()
    }

    @Synchronized fun add(cookie: Cookie) {
        val current = load().toMutableList()
        putReplacing(current, cookie)
        save(current)
    }

    @Synchronized fun addAll(cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val current = load().toMutableList()
        cookies.forEach { putReplacing(current, it) }
        save(current)
    }

    fun all(): List<Cookie> = load().filter { it.expiresAt > System.currentTimeMillis() }

    /** 目标主机相关 cookie 中最早的过期时间（会话型 cookie 忽略），用于提示会话状态。 */
    fun minExpiryForHosts(hosts: List<String>): Long? =
        all().filter { c -> hosts.any { h -> c.domain.removePrefix(".") == h.removePrefix(".") || h.endsWith(c.domain.removePrefix(".")) } }
            .map { it.expiresAt }.filter { it in 1 until Long.MAX_VALUE / 2 }.minOrNull()

    @Synchronized fun clear() = prefs.edit().remove("cookies").apply()
}

sealed class PrimaryLoginResult {
    data class Success(val finalUrl: String) : PrimaryLoginResult()
    data class NeedSecondFactor(val lt: String, val execution: String, val postUrl: String = "") : PrimaryLoginResult()
    data class Error(val message: String) : PrimaryLoginResult()
}

sealed class QrPollResult {
    object Waiting : QrPollResult()
    object Scanned : QrPollResult()
    object Success : QrPollResult()
    object Expired : QrPollResult()
    data class Error(val message: String) : QrPollResult()
}

/** 从 CAS 重定向地址或自动跳转页面中提取 service ticket。 */
internal fun extractCasTicket(text: String): String? {
    val raw = Regex("[?&]ticket=([^&#\\s\"'<>]+)").find(text)?.groupValues?.get(1) ?: return null
    val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    return decoded.trim().takeIf { it.isNotBlank() }
}

class CasClient(context: Context) {
    val cookieJar = PersistentCookieJar(context.applicationContext)

    /** 不自动跟随重定向，用于手动处理 CAS 的 302 / 换票 / 二次认证。 */
    val casHttp: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    /** 自动跟随重定向的业务客户端（统一身份认证已登录状态下用于访问教务）。 */
    val webClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val serviceEncoded = URLEncoder.encode(CAS_SERVICE, "UTF-8")
    val loginUrl: String = "$CAS_BASE/login?service=$serviceEncoded"

    data class LoginSession(val lt: String, val execution: String, val postUrl: String = "")

    /** 与网页 login10.js 一致：账号先 trim；若粘贴完整吉大邮箱，取 @ 之前的邮箱前缀。 */
    fun normalizeUsername(raw: String): String {
        val u = raw.trim()
        return if (u.contains("@")) u.substringBefore("@") else u
    }

    suspend fun loadLoginPage(): Result<LoginSession> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(loginUrl).header("User-Agent", UA).header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8").get().build()
            casHttp.newCall(req).execute().use { resp ->
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, CAS_BASE)
                val lt = doc.getElementById("lt")?.attr("value")?.takeIf { it.isNotBlank() }
                    ?: doc.selectFirst("input[name=lt]")?.attr("value").orEmpty()
                val execution = doc.selectFirst("input[name=execution]")?.attr("value").orEmpty().ifBlank { "e1s1" }
                if (lt.isBlank()) error("无法解析登录票据 lt（登录页可能已改版）")
                val postUrl = doc.selectFirst("form#loginForm")?.absUrl("action")?.takeIf { it.startsWith("http") } ?: loginUrl
                LoginSession(lt, execution, postUrl)
            }
        }
    }

    suspend fun fetchCaptcha(): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$CAS_BASE/code?t=${System.currentTimeMillis()}").header("User-Agent", UA).get().build()
            casHttp.newCall(req).execute().use { resp -> resp.body?.bytes() }
        }.getOrNull()
    }

    suspend fun requestWxCode(imageCode: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$CAS_BASE/recheckcode?code=${URLEncoder.encode(imageCode, "UTF-8")}&t=${System.currentTimeMillis()}"
            val req = Request.Builder().url(url).header("User-Agent", UA).header("X-Requested-With", "XMLHttpRequest").get().build()
            casHttp.newCall(req).execute().use { resp -> resp.body?.string().orEmpty() }
        }
    }

    suspend fun submitPrimary(session: LoginSession, usernameRaw: String, passwordRaw: String): PrimaryLoginResult =
        withContext(Dispatchers.IO) {
            val username = normalizeUsername(usernameRaw)
            val password = passwordRaw.trim()
            if (username.isBlank() || password.isBlank()) return@withContext PrimaryLoginResult.Error("账号和密码不能为空")
            try {
                val form = FormBody.Builder()
                    .add("rsa", CasCrypto.strEnc(username + password + session.lt))
                    .add("ul", username.length.toString())
                    .add("pl", password.length.toString())
                    .add("sl", "0")
                    .add("lt", session.lt)
                    .add("execution", session.execution)
                    .add("_eventId", "submit")
                    .build()
                val postUrl = session.postUrl.ifBlank { loginUrl }
                val req = Request.Builder().url(postUrl).header("User-Agent", UA)
                    .header("Referer", loginUrl).header("Origin", "https://cas.jlu.edu.cn").post(form).build()
                casHttp.newCall(req).execute().use { resp ->
                    val location = resp.header("Location")
                    if (resp.isRedirect && location != null) {
                        return@withContext followRedirects(resolve(location), session)
                    }
                    val html = resp.body?.string().orEmpty()
                    classifyPage(CAS_BASE, html, session)
                }
            } catch (e: Exception) {
                PrimaryLoginResult.Error("网络错误：${e.message ?: "未知"}")
            }
        }

    suspend fun submitSecondFactor(
        session: LoginSession,
        usernameRaw: String,
        passwordRaw: String,
        imageCode: String,
        wxCode: String
    ): PrimaryLoginResult = withContext(Dispatchers.IO) {
        val username = normalizeUsername(usernameRaw)
        val password = passwordRaw.trim()
        try {
            val form = FormBody.Builder()
                .add("rsa", CasCrypto.strEnc(username + password + session.lt))
                .add("ul", username.length.toString())
                .add("pl", password.length.toString())
                .add("sl", "0")
                .add("lt", session.lt)
                .add("execution", session.execution)
                .add("_eventId", "submit")
                .add("code", imageCode.trim())
                .add("WxCode", wxCode.trim())
                .build()
            val postUrl = session.postUrl.ifBlank { loginUrl }
            val req = Request.Builder().url(postUrl).header("User-Agent", UA)
                .header("Referer", loginUrl).header("Origin", "https://cas.jlu.edu.cn").post(form).build()
            casHttp.newCall(req).execute().use { resp ->
                val location = resp.header("Location")
                if (resp.isRedirect && location != null) {
                    return@withContext followRedirects(resolve(location), session)
                }
                val html = resp.body?.string().orEmpty()
                classifyPage(CAS_BASE, html, session)
            }
        } catch (e: Exception) {
            PrimaryLoginResult.Error("网络错误：${e.message ?: "未知"}")
        }
    }

    /** 手动跟随 302 链（CAS 票据 → 教务门户），用 CAS 客户端保持不丢中间 Set-Cookie。 */
    private fun followRedirects(startUrl: String, fallbackSession: LoginSession): PrimaryLoginResult {
        var current = startUrl
        for (i in 0 until 8) {
            val req = Request.Builder().url(current).header("User-Agent", UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8").get().build()
            casHttp.newCall(req).execute().use { resp ->
                val loc = resp.header("Location")
                if (resp.isRedirect && loc != null) {
                    current = resolve(loc)
                    return@use
                }
                val html = resp.body?.string().orEmpty()
                return classifyPage(current, html, fallbackSession)
            }
        }
        return PrimaryLoginResult.Error("重定向次数过多")
    }

    /** 对照 SuperJLU / JLU_schedule 的页面分类：二次认证页 / 错密 / 已到教务即成功。 */
    private fun classifyPage(finalUrl: String, html: String, fallbackSession: LoginSession): PrimaryLoginResult {
        val host = finalUrl.toHttpUrlOrNull()?.host.orEmpty()
        if (host == IEDU_HOST) {
            return PrimaryLoginResult.Success(finalUrl)
        }
        val secondFactor = isSecondFactorPage(html)
        val err = extractError(html)
        if (err != null && (isCredentialError(err) || !secondFactor)) {
            return PrimaryLoginResult.Error(err)
        }
        // 错密响应可能是脚本/弹窗或隐藏字段里的文案，显式命中时直接报错，不能停留在二次认证页
        if (!secondFactor) {
            val credentialError = credentialErrorFromHtml(html)
            if (credentialError != null) return PrimaryLoginResult.Error(credentialError)
        }
        if (secondFactor) {
            val parsed = sessionFromPage(html) ?: fallbackSession
            return PrimaryLoginResult.NeedSecondFactor(parsed.lt, parsed.execution, parsed.postUrl)
        }
        if (hasLoginForm(html)) return PrimaryLoginResult.Error("账号或密码错误，请检查后重试（账号请使用邮箱前缀）")
        if (host == "cas.jlu.edu.cn") return PrimaryLoginResult.Error("登录失败，请检查账号或密码（或页面需要额外验证）")
        return PrimaryLoginResult.Error("未能进入教务门户（当前：$host）")
    }

    suspend fun verifyPortalSession(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(PORTAL_URL).header("User-Agent", UA).get().build()
            webClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                resp.request.url.host == IEDU_HOST && !looksLikeLoginPage(resp.request.url.toString(), body)
            }
        }.getOrDefault(false)
    }

    /** 登录后进入各业务应用入口，激活 _WEU 等业务 Cookie（参照 SuperJLU enter_emap_app）。 */
    suspend fun bootstrapEmapApps(): Boolean = withContext(Dispatchers.IO) {
        var ok = false
        val apps = listOf(
            "https://iedu.jlu.edu.cn/jwapp/sys/wdkb/*default/index.do",
            "https://iedu.jlu.edu.cn/jwapp/sys/cjcx/*default/index.do",
            "https://iedu.jlu.edu.cn/jwapp/sys/studentWdksapApp/*default/index.do",
            "https://iedu.jlu.edu.cn/jwapp/sys/xywccx/*default/index.do",
            "https://iedu.jlu.edu.cn/jwapp/sys/kxjas/*default/index.do",
            "https://iedu.jlu.edu.cn/jwapp/sys/jcgl/*default/index.do",
            PORTAL_URL
        )
        apps.forEach { url ->
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", UA).header("Referer", PORTAL_URL).get().build()
                webClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.request.url.host == IEDU_HOST && !looksLikeLoginPage(resp.request.url.toString(), body)) ok = true
                }
            }
        }
        ok
    }

    /** 业务会话（_WEU 等）过期但 CAS 的 TGC 尚有效时，用 TGC 对指定 service 静默换票。 */
    suspend fun refreshViaCas(service: String = CAS_SERVICE): Boolean = withContext(Dispatchers.IO) {
        if (!hasCasCookie()) return@withContext false
        runCatching {
            val serviceEnc = URLEncoder.encode(service, "UTF-8").replace("+", "%20").replace("*", "%2A")
            val url = "$CAS_BASE/login?service=$serviceEnc"
            val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8").get().build()
            webClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                resp.request.url.host == IEDU_HOST && !looksLikeLoginPage(resp.request.url.toString(), body)
            }
        }.getOrDefault(false)
    }

    /** 使用现有 CAS 会话（TGC）为任意 service 静默换取服务票据；CAS 会话失效时返回 null。 */
    suspend fun fetchServiceTicket(service: String): String? = withContext(Dispatchers.IO) {
        val serviceEnc = URLEncoder.encode(service, "UTF-8").replace("+", "%20").replace("*", "%2A")
        fetchTicketFromLoginUrl("$CAS_BASE/login?service=$serviceEnc")
    }

    /**
     * 访问 CAS 登录地址（可带任意 service），手动逐跳读取 302 的 Location 并提取 ticket。
     * 不跟随到业务回调页面，避免回调页脚本/Cookie 干扰或票根被提前消耗。
     */
    suspend fun fetchTicketFromLoginUrl(loginUrl: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            var current = loginUrl
            for (i in 0 until 10) {
                var nextUrl: String? = null
                var foundTicket: String? = null
                val req = Request.Builder().url(current)
                    .header("User-Agent", UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Referer", "https://cas.jlu.edu.cn/")
                    .get().build()
                casHttp.newCall(req).execute().use { resp ->
                    val loc = resp.header("Location")
                    if (!loc.isNullOrBlank()) {
                        val resolved = resolve(loc)
                        foundTicket = extractCasTicket(resolved)
                        if (foundTicket == null) nextUrl = resolved
                    } else {
                        val body = resp.body?.string().orEmpty()
                        foundTicket = extractCasTicket(body)
                        if (foundTicket == null) {
                            val refresh = Regex("(?i)(?:url\\s*=\\s*[\"']?|location\\.(?:href|replace)\\s*\\(\\s*[\"'])([^\"'\\s>]+)").find(body)?.groupValues?.get(1)
                            if (!refresh.isNullOrBlank()) {
                                val resolved = resolve(refresh)
                                foundTicket = extractCasTicket(resolved) ?: extractCasTicket(resolved.substringAfter('?', ""))
                                if (foundTicket == null && resolved.startsWith("https://cas.jlu.edu.cn/", ignoreCase = true)) {
                                    nextUrl = resolved
                                }
                            }
                        }
                    }
                }
                if (!foundTicket.isNullOrBlank()) return@runCatching foundTicket
                val next = nextUrl ?: break
                if (next == current) break
                current = next
            }
            null
        }.getOrNull()
    }

    suspend fun hasCasCookie(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://cas.jlu.edu.cn/".toHttpUrlOrNull() ?: return@runCatching false
            cookieJar.loadForRequest(url).isNotEmpty()
        }.getOrDefault(false)
    }

    /** 会话失效但本地有保存的凭据时，尝试从登录页重新发起第一步（通常仍会进入二次认证，由界面提示用户输入验证码）。 */
    suspend fun hasSavedCasTicket(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://cas.jlu.edu.cn/".toHttpUrlOrNull() ?: return@runCatching false
            cookieJar.loadForRequest(url).any { it.name.equals("CASTGC", true) || it.name.contains("TGT", true) || it.name.contains("tpt", true) }
        }.getOrDefault(false)
    }

    /** 把原生 CookieJar 同步进 WebView（扫码登录页需要带上已有会话）。 */
    fun syncJarToWebView(urls: List<String> = listOf(CAS_BASE + "/", PORTAL_URL, "https://iedu.jlu.edu.cn/")) {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            val targets = (urls + listOf(
                "https://cas.jlu.edu.cn/", CAS_BASE + "/login",
                "https://iedu.jlu.edu.cn/jwapp/",
                "https://iedu.jlu.edu.cn/jwapp/sys/wdkb/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/cjcx/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/studentWdksapApp/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/kxjas/*default/index.do"
            )).distinct()
            targets.forEach { url ->
                val httpUrl = url.toHttpUrlOrNull() ?: return@forEach
                cookieJar.loadForRequest(httpUrl).forEach { c -> cm.setCookie(url, c.toString()) }
            }
            cookieJar.all().filter { it.domain.contains("jlu.edu.cn") }.forEach { c ->
                val base = "https://" + c.domain.removePrefix(".")
                runCatching { cm.setCookie("$base${c.path}", c.toString()) }
            }
            cm.flush()
        }
    }

    /** 把 WebView 里网站登录/跳转后的 Cookie 导入原生 CookieJar（扫码登录成功后调用）。 */
    fun importWebViewCookies(): Int {
        var count = 0
        runCatching {
            val cm = CookieManager.getInstance()
            val urls = listOf(
                "https://cas.jlu.edu.cn/", "$CAS_BASE/", CAS_BASE + "/login",
                "https://iedu.jlu.edu.cn/", PORTAL_URL,
                "https://iedu.jlu.edu.cn/jwapp/",
                "https://iedu.jlu.edu.cn/jwapp/sys/wdkb/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/wdkb/modules/xskcb/cxxszhxqkb.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/cjcx/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/cjcx/modules/cjcx/xscjcx.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/studentWdksapApp/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/studentWdksapApp/WdksapController/cxxsksap.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/studentWdksapApp/modules/wdksap/wdksap.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/kxjas/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/kxjas/modules/kxjscx/cxkxjs.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/kxjscx/*default/index.do",
                "https://iedu.jlu.edu.cn/jwapp/sys/xywccx/*default/index.do"
            )
            val collected = ArrayList<Cookie>()
            urls.forEach { url ->
                val httpUrl = url.toHttpUrlOrNull() ?: return@forEach
                val header = runCatching { cm.getCookie(url) }.getOrNull().orEmpty()
                if (header.isBlank()) return@forEach
                header.split(';').forEach { part ->
                    val kv = part.trim().split('=', limit = 2)
                    if (kv.size == 2 && kv[0].isNotBlank()) {
                        runCatching {
                            val cookie = Cookie.Builder()
                                .name(kv[0].trim())
                                .value(kv[1].trim())
                                .domain(httpUrl.host)
                                .path("/")
                                .build()
                            collected.add(cookie)
                            count++
                        }
                    }
                }
            }
            if (collected.isNotEmpty()) cookieJar.addAll(collected)
        }
        return count
    }

    fun sessionExpiryHint(): Long? = cookieJar.minExpiryForHosts(listOf("iedu.jlu.edu.cn", "cas.jlu.edu.cn"))

    private fun resolve(url: String): String {
        if (url.startsWith("http")) return url
        val base = "$CAS_BASE/".toHttpUrlOrNull() ?: return url
        return base.resolve(url)?.toString() ?: url
    }

    private fun sessionFromPage(html: String): LoginSession? {
        val doc = Jsoup.parse(html, CAS_BASE)
        val lt = doc.getElementById("lt")?.attr("value")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("input[name=lt]")?.attr("value")?.takeIf { it.isNotBlank() } ?: return null
        val execution = doc.selectFirst("input[name=execution]")?.attr("value").orEmpty().ifBlank { "e4s1" }
        val postUrl = doc.selectFirst("form#loginForm")?.absUrl("action")?.takeIf { it.startsWith("http") } ?: loginUrl
        return LoginSession(lt, execution, postUrl)
    }

    private fun isSecondFactorPage(html: String): Boolean {
        if (Regex("name\\s*=\\s*[\"']WxCode[\"']", RegexOption.IGNORE_CASE).containsMatchIn(html)) return true
        if (html.contains("id=\"WxCode\"", ignoreCase = true) || html.contains("id='WxCode'", ignoreCase = true)) return true
        // 账号密码登录页本身可能带验证码相关脚本字样，存在登录表单时不能判定为二次认证页
        if (hasLoginForm(html)) return false
        return html.contains("recheckcode", ignoreCase = true) ||
            html.contains("二次认证") ||
            html.contains("微信验证码")
    }

    private fun hasLoginForm(html: String): Boolean =
        html.contains("id=\"loginForm\"", ignoreCase = true) ||
            html.contains("id='loginForm'", ignoreCase = true) ||
            html.contains("id=\"loginform\"", ignoreCase = true) ||
            html.contains("id='loginform'", ignoreCase = true)

    private fun isCredentialError(message: String): Boolean {
        val markers = listOf(
            "用户名密码错误", "用户名或密码错误", "账号或密码错误", "账号密码错误", "用户名或密码有误", "账号或密码有误",
            "密码错误", "密码有误", "账号不能为空", "密码不能为空", "账号已锁定", "用户名不存在", "账号不存在"
        )
        return markers.any { message.contains(it) }
    }

    private fun credentialErrorFromHtml(html: String): String? {
        val markers = listOf(
            "用户名密码错误", "用户名或密码错误", "账号或密码错误", "账号密码错误", "用户名或密码有误", "账号或密码有误",
            "密码错误", "密码有误"
        )
        if (markers.none { html.contains(it) }) return null
        val detail = extractError(html)?.takeIf { isCredentialError(it) }
        return detail ?: "账号或密码错误，请检查后重试（账号请使用邮箱前缀）"
    }

    private fun looksLikeLoginPage(finalUrl: String, html: String): Boolean {
        val host = finalUrl.toHttpUrlOrNull()?.host.orEmpty()
        if (host == "cas.jlu.edu.cn" && finalUrl.contains("/tpass/login")) return true
        val head = html.take(8192).lowercase()
        return head.contains("id=\"loginform\"") || head.contains("id='loginform'") || html.contains("二次认证") || (head.contains("/tpass/login") && head.contains("password"))
    }

    private fun extractError(html: String): String? {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull()
        val hide = doc?.selectFirst("#errormsghide")?.text()?.trim().orEmpty()
        if (hide.isNotBlank() && hide != "请输入正确信息") return hide
        val err = doc?.getElementById("errormsg")?.text()?.trim().orEmpty()
        if (err.isNotBlank() && err != "请输入正确信息") return err
        val patterns = listOf(
            "用户名密码错误", "用户名或密码错误", "账号或密码错误", "账号密码错误", "用户名或密码有误", "账号或密码有误",
            "密码错误", "密码有误", "账号不能为空", "密码不能为空", "验证码错误", "验证码已失效", "验证码为空",
            "图形验证码错误", "账号已锁定", "请勿重复获取", "验证码发送失败"
        )
        val text = doc?.text().orEmpty()
        val hit = patterns.firstOrNull { text.contains(it) }
        if (hit != null) {
            val idx = text.indexOf(hit)
            return text.substring(maxOf(0, idx - 20), minOf(text.length, idx + 40)).trim()
        }
        return null
    }

    /** 旧版本地生成二维码方式保留作离线参考；App 界面已改为内嵌 CAS 页面展示网站二维码。 */
    fun qrContent(uuid: String): String = "$CAS_BASE/qyQrLogin?uuid=$uuid&service=${serviceEncoded.take(100)}"

    companion object {
        const val CAS_BASE = "https://cas.jlu.edu.cn/tpass"
        const val IEDU_HOST = "iedu.jlu.edu.cn"
        const val CAS_SERVICE = "https://iedu.jlu.edu.cn/jwapp/sys/emaphome/portal/index.do"
        const val PORTAL_URL = "https://iedu.jlu.edu.cn/jwapp/sys/emaphome/portal/index.do"
        /** 与 JLU_schedule TpassConfig.USER_AGENT 保持一致：Android WebView 使用移动端 UA 更自然。 */
        const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}