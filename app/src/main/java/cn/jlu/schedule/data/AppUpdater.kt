package cn.jlu.schedule.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** 通过 GitHub Release 检查、下载并安装新版本。 */
object AppUpdater {
    const val REPO = "010effort/JLU-StudyHelper"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val UA = "JLU-StudyHelper-Android"

    data class UpdateInfo(
        val versionName: String,
        val tagName: String,
        val releaseTitle: String,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore("-").substringBefore(" ")

    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = Regex("\\d+").findAll(normalizeVersion(v)).map { it.value.toIntOrNull() ?: 0 }.toList()
        val pa = parts(a)
        val pb = parts(b)
        val size = maxOf(pa.size, pb.size, 1)
        for (i in 0 until size) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun isNewerVersion(current: String, latest: String): Boolean = compareVersions(latest, current) > 0

    /** 解析 GitHub /releases/latest 返回的 JSON，优先选择包含 release 的 APK 附件。 */
    fun parseLatestRelease(jsonText: String): UpdateInfo? {
        val root = runCatching { json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null
        val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tag.isBlank()) return null
        val title = root["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { tag }
        val notes = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val assets = root["assets"]?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty()
        val apks = assets.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = o["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val size = o["size"]?.jsonPrimitive?.longOrNull ?: 0L
            if (url.isNotBlank() && name.endsWith(".apk", ignoreCase = true)) Triple(name, url, size) else null
        }
        val chosen = apks.firstOrNull { it.first.contains("release", ignoreCase = true) } ?: apks.firstOrNull() ?: return null
        return UpdateInfo(
            versionName = normalizeVersion(tag),
            tagName = tag,
            releaseTitle = title,
            notes = notes,
            apkUrl = chosen.second,
            apkSize = chosen.third
        )
    }

    suspend fun checkForUpdate(currentVersion: String): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("User-Agent", UA)
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("检查更新失败（HTTP ${resp.code}）")
                val text = resp.body?.string().orEmpty()
                val info = parseLatestRelease(text) ?: error("未能解析新版本信息")
                if (isNewerVersion(currentVersion, info.versionName)) info else null
            }
        }
    }

    suspend fun downloadApk(
        info: UpdateInfo,
        target: File,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", UA)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("下载失败（HTTP ${resp.code}）")
                val body = resp.body ?: error("下载内容为空")
                val total = body.contentLength().takeIf { it > 0 } ?: info.apkSize
                target.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    FileOutputStream(target).use { out ->
                        val buf = ByteArray(16 * 1024)
                        var read: Int
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                            done += read
                            if (total > 0) {
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                        out.flush()
                    }
                }
            }
            withContext(Dispatchers.Main) { onProgress(100) }
            target
        }
    }
}