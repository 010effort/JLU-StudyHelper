package cn.jlu.schedule.data

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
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
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val userFile = File(appContext.filesDir, "user_state.json")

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
        // 清理旧版本遗留的演示账号/演示通知
        var data = loaded
        if (data.account?.id == "demo" || data.account?.loginName == "demo") {
            data = UserData(subscriptions = data.subscriptions, events = data.events)
            persistUser(data)
            return data
        }
        if (data.notices.any { it.id.startsWith("demo-") }) {
            data = data.copy(notices = data.notices.filterNot { it.id.startsWith("demo-") })
            persistUser(data)
        }
        // v1.5.9：取消旧版内置的默认订阅关键字（仅迁移一次，之后用户手动添加的关键词保留）
        if (!prefs.getBoolean("subs_default_removed_v1", false)) {
            prefs.edit().putBoolean("subs_default_removed_v1", true).apply()
            val legacyDefaults = setOf("推免", "奖学金", "选课", "考试", "停课")
            if (data.subscriptions.any { it.keyword in legacyDefaults }) {
                val cleaned = data.copy(subscriptions = data.subscriptions.filterNot { it.keyword in legacyDefaults })
                persistUser(cleaned)
                return cleaned
            }
        }
        return data
    }

    private fun loadSettings(): SettingsData {
        val raw = prefs.getString("settings_json", null)
        val base = if (raw != null) runCatching { json.decodeFromString<SettingsData>(raw) }.getOrDefault(SettingsData()) else SettingsData()
        // 旧版本默认作息含 13/14 节，升级后统一迁移为官方 12 节作息
        val migrated = if (base.periodTimes.isEmpty() || base.periodTimes.any { it.index > 12 }) base.copy(periodTimes = defaultPeriodTimes()) else base
        val savedAccount = prefs.getString("saved_account", base.savedAccount) ?: ""
        val encPwd = prefs.getString("saved_password_enc", "") ?: ""
        val pwd = if (encPwd.isNotEmpty()) CryptoStore.decrypt(encPwd) else base.savedPassword
        return migrated.copy(savedAccount = savedAccount, savedPassword = pwd)
    }

    private fun persistUser(data: UserData) {
        scope.launch {
            runCatching {
                val tmp = File(appContext.filesDir, "user_state.json.tmp")
                tmp.writeText(json.encodeToString(data))
                if (userFile.exists()) userFile.delete()
                tmp.renameTo(userFile)
            }
        }
    }

    private fun persistSettings(data: SettingsData) {
        scope.launch {
            runCatching {
                prefs.edit()
                    .putString("settings_json", json.encodeToString(data.copy(savedPassword = "")))
                    .putString("saved_account", data.savedAccount)
                    .putString("saved_password_enc", if (data.savedPassword.isNotEmpty()) CryptoStore.encrypt(data.savedPassword) else "")
                    .apply()
            }
        }
    }

    fun updateUser(transform: (UserData) -> UserData): UserData {
        val next = transform(_user.value)
        _user.value = next
        persistUser(next)
        runCatching { ReminderScheduler.scheduleNext(appContext, next, _settings.value) }
        return next
    }

    fun updateSettings(transform: (SettingsData) -> SettingsData) {
        val next = transform(_settings.value)
        _settings.value = next
        persistSettings(next)
        runCatching { ReminderScheduler.scheduleNext(appContext, _user.value, next) }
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
        val copy = _user.value.copy(evalLogs = emptyList())
        return json.encodeToString(copy)
    }

    fun importBackup(text: String): Result<UserData> = runCatching {
        val data = json.decodeFromString<UserData>(text)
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

class JluApp : Application() {
    val repo: AppRepository by lazy { AppRepository.get(this) }

    override fun onCreate() {
        super.onCreate()
        runCatching { ReminderScheduler.ensureChannel(this) }
        runCatching { ReminderScheduler.scheduleNext(this, repo.user.value, repo.settings.value) }
    }
}