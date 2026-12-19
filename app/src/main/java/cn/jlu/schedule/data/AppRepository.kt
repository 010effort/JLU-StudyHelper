package cn.jlu.schedule.data

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CryptoStore {
    private const val ALIAS = "jlu_schedule_master"

    private fun getKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val existing = ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            "v1:" + Base64.encodeToString(iv + ct, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    fun decrypt(enc: String): String {
        if (!enc.startsWith("v1:")) return ""
        return runCatching {
            val raw = Base64.decode(enc.removePrefix("v1:"), Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val ct = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrDefault("")
    }
}

class AppRepository private constructor(app: Application) {
    private val appContext = app.applicationContext
    private val prefs = appContext.getSharedPreferences("jlu_schedule_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; isLenient = true }
    // 单线程串行落盘，避免并发更新时临时文件互相覆盖/丢失最新数据
    private val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "jlu-store") }
    private val scope = CoroutineScope(SupervisorJob() + ioExecutor.asCoroutineDispatcher())

    val userFile = File(appContext.filesDir, "user_state.json")

    private val _user = MutableStateFlow(loadUser())
    val user: StateFlow<UserData> = _user.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SettingsData> = _settings.asStateFlow()

    private fun loadUser(): UserData {
        val loaded = runCatching {
            if (userFile.exists()) {
                json.decodeFromString<UserData>(userFile.readText())
            } else UserData()
        }.getOrElse { UserData() }
        // 清理旧版本遗留的演示账号/演示通知与临时文件
        if (userFile.resolveSibling("user_state.json.tmp").exists()) {
            runCatching { userFile.resolveSibling("user_state.json.tmp").delete() }
        }
        var data = loaded
        if (data.account?.id == "demo" || data.account?.loginName == "demo") {
            data = UserData(subscriptions = data.subscriptions, events = data.events)
        }
        if (data.notices.any { it.id.startsWith("demo-") }) {
            data = data.copy(notices = data.notices.filterNot { it.id.startsWith("demo-") })
        }
        // v1.5.9：取消旧版内置的默认订阅关键字（仅迁移一次，之后用户手动添加的关键词保留）
        if (!prefs.getBoolean("subs_default_removed_v1", false)) {
            prefs.edit().putBoolean("subs_default_removed_v1", true).apply()
            val legacyDefaults = setOf("推免", "奖学金", "选课", "考试", "停课")
            if (data.subscriptions.any { it.keyword in legacyDefaults }) {
                data = data.copy(subscriptions = data.subscriptions.filterNot { it.keyword in legacyDefaults })
            }
        }
        // 旧版本可能保存了大量通知正文/查询结果，首次加载时压缩落盘
        val compact = compactUserDataForStorage(data)
        if (compact != loaded) persistUser(compact)
        return compact
    }

    private fun loadSettings(): SettingsData {
        val raw = prefs.getString("settings_json", null)
        val base = if (raw != null) runCatching { json.decodeFromString<SettingsData>(raw) }.getOrDefault(SettingsData()) else SettingsData()
        // 旧版本默认作息含 13/14 节，升级后统一迁移为官方 12 节作息
        val migrated = if (base.periodTimes.isEmpty() || base.periodTimes.any { it.index > 12 }) base.copy(periodTimes = defaultPeriodTimes()) else base
        // 体育场馆预约 clubId 固定为 26，旧设置中为空时补齐默认值
        val withSports = if (migrated.sportsClubId.isBlank()) migrated.copy(sportsClubId = "26") else migrated
        val savedAccount = prefs.getString("saved_account", base.savedAccount) ?: ""
        val encPwd = prefs.getString("saved_password_enc", "") ?: ""
        val pwd = if (encPwd.isNotEmpty()) CryptoStore.decrypt(encPwd) else base.savedPassword
        val encSports = prefs.getString("sports_user_id_enc", "") ?: ""
        val sportsUserId = if (encSports.isNotEmpty()) CryptoStore.decrypt(encSports) else base.sportsUserId
        // 体育场馆 userId 使用 Keystore AES-GCM 加密单独保存，旧版明文迁移后从 settings_json 中移除
        if (sportsUserId.isNotEmpty() && encSports.isEmpty()) {
            prefs.edit()
                .putString("sports_user_id_enc", CryptoStore.encrypt(sportsUserId))
                .putString("settings_json", json.encodeToString(withSports.copy(savedPassword = "", sportsUserId = "")))
                .apply()
        }
        return withSports.copy(savedAccount = savedAccount, savedPassword = pwd, sportsUserId = sportsUserId)
    }

    private fun persistUser(data: UserData) {
        val snapshot = compactUserDataForStorage(data)
        scope.launch {
            runCatching {
                val text = json.encodeToString(snapshot)
                val tmp = File(appContext.filesDir, "user_state.json.tmp")
                tmp.writeText(text)
                val src = tmp.toPath()
                val dst = userFile.toPath()
                try {
                    Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }

    private fun persistSettings(data: SettingsData) {
        scope.launch {
            runCatching {
                prefs.edit()
                    .putString("settings_json", json.encodeToString(data.copy(savedPassword = "", sportsUserId = "")))
                    .putString("saved_account", data.savedAccount)
                    .putString("saved_password_enc", if (data.savedPassword.isNotEmpty()) CryptoStore.encrypt(data.savedPassword) else "")
                    .putString("sports_user_id_enc", if (data.sportsUserId.isNotEmpty()) CryptoStore.encrypt(data.sportsUserId) else "")
                    .apply()
            }
        }
    }

    fun updateUser(transform: (UserData) -> UserData): UserData {
        val next = transform(_user.value)
        _user.value = next
        persistUser(next)
        runCatching { ReminderScheduler.scheduleNext(appContext, next, _settings.value) }
        runCatching { cn.jlu.schedule.widget.ScheduleWidgetProvider.updateAll(appContext) }
        return next
    }

    fun updateSettings(transform: (SettingsData) -> SettingsData) {
        val next = transform(_settings.value)
        _settings.value = next
        persistSettings(next)
        runCatching { ReminderScheduler.scheduleNext(appContext, _user.value, next) }
        runCatching { cn.jlu.schedule.widget.ScheduleWidgetProvider.updateAll(appContext) }
    }

    fun logout() {
        updateUser { UserData(notices = _user.value.notices, subscriptions = _user.value.subscriptions) }
        updateSettings { it.copy(rememberPassword = false, savedPassword = "") }
        prefs.edit().remove("saved_password_enc").apply()
    }

    fun saveCredentials(account: String, password: String, remember: Boolean) {
        updateSettings {
            it.copy(rememberPassword = remember, savedAccount = account, savedPassword = if (remember) password else "")
        }
    }

    fun exportBackup(): String {
        val copy = compactUserDataForStorage(_user.value).copy(evalLogs = emptyList())
        return json.encodeToString(copy)
    }

    fun importBackup(text: String): Result<UserData> = runCatching {
        val data = compactUserDataForStorage(json.decodeFromString<UserData>(text))
        updateUser { data }
        data
    }

    companion object {
        @Volatile
        private var instance: AppRepository? = null

        fun get(app: Application): AppRepository =
            instance ?: synchronized(this) {
                instance ?: AppRepository(app).also { instance = it }
            }
    }
}

/** 压缩持久化数据：限制通知条数与正文缓存数量、不保存临时查询结果、限制日志/历史长度。 */
internal fun compactUserDataForStorage(data: UserData): UserData {
    val notices = data.notices
        .distinctBy { it.url.ifBlank { it.id } }
        .sortedWith(compareByDescending<Notice> { it.isPinned }.thenByDescending { it.publishedAt })
        .take(500)
    val keepHtmlIds = notices
        .sortedWith(compareByDescending<Notice> { it.fetchedAt }.thenByDescending { it.publishedAt })
        .take(50)
        .map { it.id }
        .toSet()
    val compactNotices = notices.map { n ->
        val html = if (n.id in keepHtmlIds) n.contentHtml.take(200_000) else ""
        if (html == n.contentHtml) n else n.copy(contentHtml = html)
    }
    return data.copy(
        notices = compactNotices,
        historicalNotices = data.historicalNotices
            .distinctBy { it.url.ifBlank { it.id } }
            .take(200)
            .map { it.copy(contentHtml = "") },
        classroomResults = emptyList(),
        evalLogs = data.evalLogs.takeLast(20),
        hiddenCourseIds = data.hiddenCourseIds.distinct().takeLast(500)
    )
}

class JluApp : Application() {
    val repo: AppRepository by lazy { AppRepository.get(this) }

    override fun onCreate() {
        super.onCreate()
        runCatching { ReminderScheduler.ensureChannel(this) }
        runCatching { ReminderScheduler.scheduleNext(this, repo.user.value, repo.settings.value) }
        // 清理超过 7 天的缓存文件与残留临时文件，降低长期占用
        runCatching {
            Thread {
                runCatching {
                    val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                    cacheDir.listFiles()?.forEach { f ->
                        if (f.lastModified() < cutoff) f.deleteRecursively()
                    }
                    val tmp = File(filesDir, "user_state.json.tmp")
                    if (tmp.exists() && tmp.lastModified() < cutoff) tmp.delete()
                }
            }.start()
        }
    }
}