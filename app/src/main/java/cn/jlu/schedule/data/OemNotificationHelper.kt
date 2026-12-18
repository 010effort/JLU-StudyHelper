package cn.jlu.schedule.data

import android.Manifest
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * 各品牌 Android 通知/保活兼容：
 *  - 通知权限状态与系统通知设置页
 *  - 精确闹钟权限状态与申请页（Android 12+）
 *  - 忽略电池优化（防后台闹钟被限制）
 *  - 小米/华为/荣耀/OPPO/一加/realme/vivo/iQOO/三星/魅族等自启动/后台管理页
 */
object OemNotificationHelper {

    fun brandLabel(): String {
        val raw = listOf(Build.MANUFACTURER, Build.BRAND).filter { it.isNotBlank() }.distinct().joinToString(" / ")
        return if (raw.isBlank()) "Android ${Build.VERSION.RELEASE}" else "$raw（${Build.MODEL}）"
    }

    fun hasOverlayPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun openOverlaySettings(context: Context) {
        val intents = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            intents.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        }
        intents.add(appDetailsIntent(context))
        if (!start(context, intents)) {
            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun start(context: Context, intents: List<Intent>): Boolean {
        for (raw in intents) {
            val intent = Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return false
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun openNotificationSettings(context: Context) {
        val setting = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (!start(context, listOf(setting, appDetailsIntent(context)))) {
            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            start(context, listOf(intent, fallback))
        } else {
            start(context, listOf(appDetailsIntent(context)))
        }
    }

    fun requestIgnoreBatteryOptimization(context: Context) {
        if (isIgnoringBatteryOptimizations(context)) {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            start(context, listOf(intent, appDetailsIntent(context)))
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            val settingsList = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            start(context, listOf(request, settingsList, appDetailsIntent(context)))
        } else {
            start(context, listOf(appDetailsIntent(context)))
        }
    }

    /** 按厂商打开自启动/后台管理页，失败回退应用详情。 */
    fun openAutoStartSettings(context: Context) {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val candidates = ArrayList<ComponentName>()
        fun add(pkg: String, cls: String) { candidates.add(ComponentName(pkg, cls)) }
        when {
            manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> {
                add("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                add("com.miui.securitycenter", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
            }
            manufacturer.contains("huawei") || manufacturer.contains("honor") -> {
                add("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                add("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
                add("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                add("com.hihonor.systemmanager", "com.hihonor.systemmanager.optimize.process.ProtectActivity")
            }
            manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> {
                add("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
                add("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity")
                add("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
                add("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity")
            }
            manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> {
                add("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
                add("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
                add("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
            }
            manufacturer.contains("samsung") -> {
                add("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")
                add("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity")
            }
            manufacturer.contains("meizu") -> {
                add("com.meizu.safe", "com.meizu.safe.security.SHOW_APPSEC")
                add("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity")
            }
        }
        val pm = context.packageManager
        for (component in candidates) {
            val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
            if (resolved != null && runCatching { context.startActivity(intent) }.isSuccess) return
        }
        // 通用：应用信息页中可找到电池/后台/自启动入口
        start(context, listOf(appDetailsIntent(context), Intent(Settings.ACTION_SETTINGS)))
    }
}