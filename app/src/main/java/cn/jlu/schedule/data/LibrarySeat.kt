package cn.jlu.schedule.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

data class LibraryAuth(
    val tenantId: String,
    val userId: String,
    val token: String,
    val displayName: String = ""
)

data class LibraryVenue(val id: Int, val name: String)

data class LibraryFloor(val id: Int, val name: String)

data class LibraryRoomRule(
    val advanceReservationDays: Int = 0,
    val availableStartTime: String = "",
    val availableEndTime: String = "",
    val customStartTime: Boolean = true,
    val minDurationMinutes: Int = 0,
    val maxDurationMinutes: Int = 0,
    val checkInAheadMinutes: Int = 0,
    val inVenueCheck: Boolean = false,
    val needApproval: Boolean = false,
    val needMaterial: Boolean = false,
    val reservationMode: String = "UNLIMITED",
    val slotEnabled: Boolean = false,
    val slotMinutes: Int = 0,
    val minSlots: Int = 0,
    val maxSlots: Int = 0
)

data class LibraryRoom(
    val id: Int,
    val name: String = "",
    val parentNamePath: String = "",
    val openTime: String = "08:00",
    val closeTime: String = "22:00",
    val longTerm: Boolean = false,
    val rule: LibraryRoomRule = LibraryRoomRule()
)

data class LibrarySeat(
    val id: Int,
    val name: String = "",
    val type: String = "SEAT",
    val x: Int = 0,
    val y: Int = 0,
    val enabled: Boolean = true,
    val status: String = ""
)

data class LibraryReservation(
    val id: String,
    val type: String,
    val status: String,
    val time: String,
    val resourceName: String,
    val resourcePath: String
)

data class LibrarySeatReservation(
    val id: String,
    val user: String,
    val startTime: String,
    val endTime: String,
    val time: String = "",
    val status: String = ""
)

fun parseLibraryDateTime(text: String): java.time.LocalDateTime? {
    val t = text.trim()
    val m = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})[ T](\\d{1,2}):(\\d{2})").find(t) ?: return null
    return runCatching {
        java.time.LocalDateTime.of(
            m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
            m.groupValues[4].toInt(), m.groupValues[5].toInt()
        )
    }.getOrNull()
}

/** 判断所选时段是否与座位已有预约冲突（半空闲座位选择时提示并阻止重复预约）。 */
fun librarySeatReservationConflicts(
    reservations: List<LibrarySeatReservation>,
    date: String,
    startTime: String,
    endTime: String
): Boolean {
    val selStart = parseLibraryDateTime("$date $startTime") ?: return false
    val selEnd = parseLibraryDateTime("$date $endTime") ?: return false
    return reservations.any { r ->
        val rs = parseLibraryDateTime(r.startTime) ?: return@any false
        val re = parseLibraryDateTime(r.endTime) ?: return@any false
        rs.isBefore(selEnd) && re.isAfter(selStart)
    }
}

class LibraryAuthExpiredException(message: String = "图书馆登录已过期，请重新登录") : Exception(message)

/** 吉林大学图书馆座位预约系统（libseat.jlu.edu.cn）原生客户端。 */
class LibrarySeatClient(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("jlu_library_seat", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val userAgent = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    // ---------------- 会话保存（Keystore AES-GCM 加密） ----------------

    fun loadAuth(): LibraryAuth? {
        val enc = prefs.getString("auth_enc", "").orEmpty()
        if (enc.isBlank()) return null
        val plain = CryptoStore.decrypt(enc)
        if (plain.isBlank()) return null
        return runCatching {
            val o = JSONObject(plain)
            val tenantId = o.optString("tenantId")
            val userId = o.optString("userId")
            val token = o.optString("token")
            if (tenantId.isBlank() || userId.isBlank() || token.isBlank()) null
            else LibraryAuth(tenantId, userId, token, o.optString("displayName"))
        }.getOrNull()
    }

    fun saveAuth(auth: LibraryAuth) {
        val o = JSONObject()
            .put("tenantId", auth.tenantId)
            .put("userId", auth.userId)
            .put("token", auth.token)
            .put("displayName", auth.displayName)
        prefs.edit().putString("auth_enc", CryptoStore.encrypt(o.toString())).apply()
    }

    fun clearAuth() {
        prefs.edit().remove("auth_enc").apply()
    }

    /** 兼容直接粘贴 `Authorization: junyue-server ...` 请求头，也支持只粘贴 base64 部分。 */
    fun parseManualToken(raw: String): LibraryAuth? {
        var s = raw.trim()
        if (s.startsWith("Authorization:", ignoreCase = true)) s = s.substringAfter(":").trim()
        if (s.startsWith("junyue-server", ignoreCase = true)) s = s.substringAfter(" ").trim()
        s = s.substringAfterLast(" ") // 允许粘贴 "junyue-server xxx" 中带空格的情况后再取最后一段
        if (s.isBlank()) return null
        return runCatching {
            val decoded = String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8).trim()
            val parts = decoded.split(":", limit = 3)
            if (parts.size < 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) return null
            LibraryAuth(
                tenantId = parts[0],
                userId = parts[1],
                token = runCatching { Uri.decode(parts[2]) }.getOrDefault(parts[2]),
                displayName = ""
            )
        }.getOrNull()
    }

    /** 对齐前端 weBtoa(encodeURI("tenantId:id:token"))，用于构造 Authorization 请求头。 */
    private fun authorization(auth: LibraryAuth): String {
        val raw = "${auth.tenantId}:${auth.userId}:${auth.token}"
        val encoded = encodeUri(raw)
        return "junyue-server " + Base64.encodeToString(encoded.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun encodeUri(s: String): String {
        val safe = ";/?:@&=+\$,#-_.!~*'()"
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val v = b.toInt() and 0xFF
            val ch = v.toChar()
            if ((ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') || safe.indexOf(ch) >= 0) {
                sb.append(ch)
            } else {
                sb.append('%').append(String.format("%02X", v))
            }
        }
        return sb.toString()
    }

    // ---------------- 登录 ----------------

    /** 获取图书馆后端配置的 CAS 登录地址（包含精确的 service 参数）。 */
    suspend fun fetchCasAuthUrl(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$BASE/third-party-auth/cas/url")
            .header("Authorization", DEFAULT_AUTH)
            .header("SPACE", "LIBRARY")
            .header("Accept", "*/*")
            .header("User-Agent", userAgent)
            .get().build()
        executeRaw(req).trim().trim('"')
    }

    suspend fun exchangeCasTicket(ticket: String): LibraryAuth = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().add("type", "cas").add("certificate", ticket).build()
        val req = Request.Builder()
            .url("$BASE/third-party-auth/cas/auth")
            .header("Authorization", DEFAULT_AUTH)
            .header("SPACE", "LIBRARY")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .post(form)
            .build()
        val text = executeRaw(req)
        val root = JSONObject(text)
        val src = root.optJSONObject("data")?.takeIf { it.has("token") || it.has("tenantId") } ?: root
        val tenantId = strOf(src, "tenantId")
        val userId = strOf(src, "id", "userId")
        val token = strOf(src, "token")
        if (tenantId.isBlank() || userId.isBlank() || token.isBlank()) {
            val msg = strOf(root, "message", "msg", "data")
            error(msg.ifBlank { "统一身份认证授权失败" })
        }
        LibraryAuth(tenantId, userId, token, strOf(src, "nickname", "name", "userName"))
    }

    suspend fun verifyAuth(auth: LibraryAuth): String = withContext(Dispatchers.IO) {
        val res = apiGet("/users/${auth.userId}/detail", auth)
        val o = res as? JSONObject ?: error("用户信息响应异常")
        val nickname = strOf(o, "nickname", "name", "userName")
        if (nickname.isBlank()) error(strOf(o, "message", "msg").ifBlank { "Token 无效或已过期" })
        nickname
    }

    // ---------------- 场馆 / 阅览室 ----------------

    suspend fun fetchVenues(auth: LibraryAuth): List<LibraryVenue> = withContext(Dispatchers.IO) {
        listFrom(apiGet("/venues", auth)).mapNotNull { o ->
            val id = o.optInt("id", 0)
            val name = strOf(o, "name", "venueName")
            if (id > 0 && name.isNotBlank()) LibraryVenue(id, name) else null
        }
    }

    suspend fun fetchFloors(auth: LibraryAuth, venueId: Int): List<LibraryFloor> = withContext(Dispatchers.IO) {
        listFrom(apiGet("/venues/$venueId/floors", auth)).mapNotNull { o ->
            val id = o.optInt("id", 0)
            val name = strOf(o, "name", "floorName")
            if (id > 0 && name.isNotBlank()) LibraryFloor(id, name) else null
        }
    }

    suspend fun fetchRooms(auth: LibraryAuth, parentIdPath: String?): List<LibraryRoom> = withContext(Dispatchers.IO) {
        val path = if (parentIdPath.isNullOrBlank()) "" else parentIdPath
        val res = apiGet("/reading-rooms?limit=100&offset=0&longTerm=false&parentIdPath=${Uri.encode(path)}", auth)
        listFrom(res).map { parseRoom(it) }.filter { it.id > 0 }
    }

    suspend fun fetchRoom(auth: LibraryAuth, roomId: Int): LibraryRoom = withContext(Dispatchers.IO) {
        val res = apiGet("/reading-rooms/$roomId", auth)
        val o = res as? JSONObject ?: error("阅览室信息响应异常")
        val data = o.optJSONObject("data")?.takeIf { it.has("id") } ?: o
        parseRoom(data)
    }

    suspend fun fetchSeats(
        auth: LibraryAuth,
        roomId: Int,
        date: String,
        startTime: String,
        endTime: String
    ): List<LibrarySeat> = withContext(Dispatchers.IO) {
        val start = Uri.encode("$date $startTime")
        val end = Uri.encode("$date $endTime")
        val res = apiGet("/reading-rooms/$roomId/seats?startTime=$start&endTime=$end", auth)
        listFrom(res).mapNotNull { o ->
            val id = o.optInt("id", 0)
            if (id <= 0) return@mapNotNull null
            LibrarySeat(
                id = id,
                name = if (o.isNull("name")) "" else o.optString("name", ""),
                type = strOf(o, "type").ifBlank { "SEAT" },
                x = o.optInt("x", 0),
                y = o.optInt("y", 0),
                enabled = if (o.isNull("enabled")) true else o.optBoolean("enabled", true),
                status = strOf(o, "status")
            )
        }
    }

    // ---------------- 预约 ----------------

    suspend fun fetchSeatReservations(auth: LibraryAuth, seatId: Int, date: String): List<LibrarySeatReservation> =
        withContext(Dispatchers.IO) {
            val res = apiGet("/seats/$seatId/reservations?date=${Uri.encode(date)}", auth)
            listFrom(res).mapNotNull { o ->
                val start = strOf(o, "startTime")
                val end = strOf(o, "endTime")
                val user = strOf(o, "user", "userName", "name", "nickname", "studentName")
                val id = strOf(o, "id", "reservationId")
                if (start.isBlank() && end.isBlank() && strOf(o, "time").isBlank()) return@mapNotNull null
                LibrarySeatReservation(
                    id = id,
                    user = user,
                    startTime = start,
                    endTime = end,
                    time = strOf(o, "time"),
                    status = strOf(o, "status")
                )
            }.sortedBy { it.startTime }
        }

    suspend fun fetchActiveReservations(auth: LibraryAuth): List<LibraryReservation> = withContext(Dispatchers.IO) {
        listFrom(apiGet("/users/reservations/active", auth)).mapNotNull { o ->
            val id = strOf(o, "reservationId", "id")
            if (id.isBlank()) return@mapNotNull null
            val res = o.optJSONObject("resource")
            LibraryReservation(
                id = id,
                type = strOf(o, "type").ifBlank { "SEAT" },
                status = strOf(o, "status"),
                time = strOf(o, "time"),
                resourceName = res?.let { strOf(it, "name") }.orEmpty(),
                resourcePath = res?.let { strOf(it, "parentNamePath") }.orEmpty()
            )
        }
    }

    suspend fun reserveSeat(
        auth: LibraryAuth,
        seatId: Int,
        date: String,
        startTime: String,
        endTime: String
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("seatId", seatId)
            .put("startTime", "$date $startTime")
            .put("endTime", "$date $endTime")
            .put("needMaterial", false)
            .put("scan", false)
            .put("use", false)
        val res = apiPost("/seat-applications", auth, body)
        res as? JSONObject ?: JSONObject()
    }

    suspend fun cancelSeatReservation(auth: LibraryAuth, reservationId: String): JSONObject = withContext(Dispatchers.IO) {
        val res = apiPost("/seat-reservations/$reservationId/cancel", auth, null)
        res as? JSONObject ?: JSONObject()
    }

    suspend fun checkInSeatReservation(auth: LibraryAuth, reservationId: String): JSONObject = withContext(Dispatchers.IO) {
        val res = apiPost("/seat-reservations/$reservationId/check-in", auth, null)
        res as? JSONObject ?: JSONObject()
    }

    // ---------------- HTTP / JSON ----------------

    private suspend fun apiGet(path: String, auth: LibraryAuth): Any? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(BASE + path)
            .header("Authorization", authorization(auth))
            .header("SPACE", "LIBRARY")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .get().build()
        parseResponse(executeRaw(req))
    }

    private suspend fun apiPost(path: String, auth: LibraryAuth, body: JSONObject?): Any? = withContext(Dispatchers.IO) {
        val reqBody = (body?.toString() ?: "").toRequestBody(jsonType)
        val req = Request.Builder()
            .url(BASE + path)
            .header("Authorization", authorization(auth))
            .header("SPACE", "LIBRARY")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("User-Agent", userAgent)
            .post(reqBody)
            .build()
        parseResponse(executeRaw(req))
    }

    private fun executeRaw(req: Request): String {
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) throw LibraryAuthExpiredException()
            if (resp.code !in 200..299) {
                throw Exception(errorMessage(text).ifBlank { "请求失败（HTTP ${resp.code}）" })
            }
            return text
        }
    }

    private fun errorMessage(text: String): String {
        if (text.isBlank()) return ""
        return runCatching {
            val o = JSONObject(text)
            strOf(o, "message", "msg", "error").ifBlank {
                if (!o.isNull("data") && o.opt("data") is String) o.optString("data") else ""
            }
        }.getOrDefault("")
    }

    private fun parseResponse(text: String): Any? {
        if (text.isBlank()) return JSONObject()
        return JSONTokener(text).nextValue()
    }

    private fun listFrom(v: Any?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun addArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        }
        fun walk(x: Any?, depth: Int) {
            if (x == null || depth > 3) return
            when (x) {
                is JSONArray -> addArray(x)
                is JSONObject -> {
                    for (key in listOf("list", "content", "data", "rows", "items", "records")) {
                        val c = if (x.has(key)) x.opt(key) else null
                        if (c != null && c != JSONObject.NULL) {
                            if (c is JSONArray) { addArray(c); return }
                            if (c is JSONObject) { walk(c, depth + 1); if (out.isNotEmpty()) return }
                        }
                    }
                }
            }
        }
        walk(v, 0)
        return out
    }

    private fun strOf(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val s = o.opt(k)?.toString()?.trim().orEmpty()
            if (s.isNotBlank() && s != "null") return s
        }
        return ""
    }

    private fun parseRoom(o: JSONObject): LibraryRoom {
        val r = o.optJSONObject("rule") ?: JSONObject()
        return LibraryRoom(
            id = o.optInt("id", 0),
            name = strOf(o, "name"),
            parentNamePath = strOf(o, "parentNamePath"),
            openTime = strOf(o, "openTime").ifBlank { "08:00" },
            closeTime = strOf(o, "closeTime").ifBlank { "22:00" },
            longTerm = if (o.isNull("longTerm")) false else o.optBoolean("longTerm", false),
            rule = LibraryRoomRule(
                advanceReservationDays = r.optInt("advanceReservationDays", 0),
                availableStartTime = strOf(r, "availableStartTime"),
                availableEndTime = strOf(r, "availableEndTime"),
                customStartTime = if (r.isNull("customStartTime")) true else r.optBoolean("customStartTime", true),
                minDurationMinutes = r.optInt("minDurationMinutes", 0),
                maxDurationMinutes = r.optInt("maxDurationMinutes", 0),
                checkInAheadMinutes = r.optInt("checkInAheadMinutes", 0),
                inVenueCheck = if (r.isNull("inVenueCheck")) false else r.optBoolean("inVenueCheck", false),
                needApproval = if (r.isNull("needApproval")) false else r.optBoolean("needApproval", false),
                needMaterial = if (r.isNull("needMaterial")) false else r.optBoolean("needMaterial", false),
                reservationMode = strOf(r, "reservationMode").ifBlank { "UNLIMITED" },
                slotEnabled = if (r.isNull("slotEnabled")) false else r.optBoolean("slotEnabled", false),
                slotMinutes = r.optInt("slotMinutes", 0),
                minSlots = r.optInt("minSlots", 0),
                maxSlots = r.optInt("maxSlots", 0)
            )
        )
    }

    companion object {
        private const val BASE = "https://libseat.jlu.edu.cn/v1"
        private const val DEFAULT_AUTH = "junyue-server MToxOjIyZDJlNTdmNGNmZTc2NWQwMTM3MjFlNGQ4YWI1MzE5"
    }
}