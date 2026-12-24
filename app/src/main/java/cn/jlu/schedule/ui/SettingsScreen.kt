package cn.jlu.schedule.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.BuildConfig
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.data.AppUpdater
import cn.jlu.schedule.data.OemNotificationHelper
import cn.jlu.schedule.data.ReminderScheduler
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(vm: MainViewModel, onOpenLogin: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val syncMessage by vm.syncMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showPeriods by remember { mutableStateOf(false) }
    var pendingBackupText by remember { mutableStateOf("") }
    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val text = pendingBackupText
            if (text.isNotBlank()) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("无法打开输出文件")
                }.onSuccess {
                    vm.notify("备份已保存")
                }.onFailure {
                    vm.notify("保存失败：${it.message ?: "未知错误"}")
                }
            }
        }
        pendingBackupText = ""
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.readBytes().toString(Charsets.UTF_8)
                } ?: error("无法打开备份文件")
            }.onSuccess { text ->
                if (text.isBlank()) vm.notify("备份文件为空") else vm.importBackup(text)
            }.onFailure {
                vm.notify("读取失败：${it.message ?: "未知错误"}")
            }
        }
    }
    val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId }
    val compact = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    var pendingTestSeconds by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    var updateChecking by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdater.UpdateInfo?>(null) }
    var updateMessage by remember { mutableStateOf("") }
    var updateProgress by remember { mutableStateOf(0) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    fun installApk(file: File) {
        if (!file.exists() || file.length() <= 0L) {
            downloadedApk = null
            updateMessage = "安装包不存在，请重新下载"
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            updateMessage = "请允许本应用安装未知应用，然后再次点击“安装更新”"
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure { updateMessage = "无法启动安装：${it.message ?: "未知错误"}" }
    }

    fun checkForUpdate() {
        if (updateChecking || updateDownloading) return
        updateChecking = true
        updateInfo = null
        downloadedApk = null
        updateProgress = 0
        updateMessage = "正在检查更新…"
        scope.launch {
            AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
                .onSuccess { info ->
                    updateChecking = false
                    if (info == null) {
                        updateMessage = "当前已是最新版本"
                    } else {
                        updateInfo = info
                        updateMessage = "发现新版本 v${info.versionName}"
                    }
                }
                .onFailure {
                    updateChecking = false
                    updateMessage = it.message ?: "检查更新失败"
                }
        }
    }

    fun downloadOrInstallUpdate() {
        val info = updateInfo ?: return
        if (updateChecking || updateDownloading) return
        val existing = downloadedApk
        if (existing != null) {
            installApk(existing)
            return
        }
        updateDownloading = true
        updateProgress = 0
        updateMessage = "正在下载 v${info.versionName}…"
        scope.launch {
            val target = File(context.cacheDir, "updates/StudyHelper-v${info.versionName}.apk")
            AppUpdater.downloadApk(info, target) { pct -> updateProgress = pct }
                .onSuccess {
                    downloadedApk = it
                    updateProgress = 100
                    updateMessage = "下载完成，点击“安装更新”"
                }
                .onFailure {
                    updateMessage = it.message ?: "下载失败，请重试"
                }
            updateDownloading = false
        }
    }
    fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingTestSeconds
        pendingTestSeconds = null
        if (granted && pending != null) ReminderScheduler.scheduleTest(context, pending, settings.silentNotifications)
    }
    fun canUseOverlayReminder(): Boolean =
        settings.overlayReminder && OemNotificationHelper.hasOverlayPermission(context)
    fun requestNotificationPermissionIfNeeded() {
        if (!hasNotificationPermission() && !canUseOverlayReminder()) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun scheduleTestReminder(seconds: Int) {
        if (!hasNotificationPermission() && !canUseOverlayReminder()) {
            pendingTestSeconds = 1
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ReminderScheduler.scheduleTest(context, 1, settings.silentNotifications)
            vm.notify("1 秒后发送测试提醒")
        }
    }
    // 从系统设置页返回时刷新权限状态
    val lifecycleOwner = LocalLifecycleOwner.current
    var statusTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) statusTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Text("我的", style = MaterialTheme.typography.headlineSmall)

        SectionCard(title = "账号") {
            val acc = user.account
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(acc?.displayName ?: "未登录", style = MaterialTheme.typography.titleMedium)
                    if (acc != null) {
                        val meta = listOfNotNull(
                            acc.studentNo.takeIf { it.isNotBlank() }?.let { "学号 $it" },
                            acc.college.takeIf { it.isNotBlank() },
                            acc.grade.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        Text(meta.ifBlank { acc.loginName }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Button(onClick = onOpenLogin) { Text(if (acc == null) "登录教务" else "重新登录") }
            }
            if (acc != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { vm.logout() }) { Text("退出登录") }
            }
        }

        SectionCard(title = "教务同步") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.syncAll() },
                        enabled = !syncing,
                        contentPadding = compact,
                        modifier = Modifier.weight(1f)
                    ) { Text("同步全部") }
                    OutlinedButton(
                        onClick = { vm.syncSchedule() },
                        enabled = !syncing,
                        contentPadding = compact,
                        modifier = Modifier.weight(1f)
                    ) { Text("课表") }
                    OutlinedButton(
                        onClick = { vm.syncExams() },
                        enabled = !syncing,
                        contentPadding = compact,
                        modifier = Modifier.weight(1f)
                    ) { Text("考试") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.syncGrades() },
                        enabled = !syncing,
                        contentPadding = compact,
                        modifier = Modifier.weight(1f)
                    ) { Text("成绩") }
                    OutlinedButton(
                        onClick = { vm.syncAcademic() },
                        enabled = !syncing,
                        contentPadding = compact,
                        modifier = Modifier.weight(1f)
                    ) { Text("学业完成") }
                    OutlinedButton(
                        onClick = { vm.syncTextbooks() },
                        enabled = !syncing,
                        contentPadding = compact,
                        modifier = Modifier.weight(1f)
                    ) { Text("教材") }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (syncing) {
                    CircularProgressIndicator(Modifier.height(14.dp).padding(end = 6.dp), strokeWidth = 2.dp)
                }
                val feedback = when {
                    syncing -> syncMessage.ifBlank { "正在同步…" }
                    syncMessage.isNotBlank() -> syncMessage
                    user.lastSyncAt > 0 -> "上次同步：" + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(user.lastSyncAt))
                    else -> "尚未同步"
                }
                Text(
                    feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (syncMessage.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionCard(title = "课表设置") {
            InfoRow("当前学期", sem?.name ?: "—")
            InfoRow("第 1 周周一", sem?.startMonday ?: "—")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        vm.setWeekOne(monday)
                    },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("设本周一为第 1 周") }
                OutlinedButton(
                    onClick = { showPeriods = true },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("查看节次时间") }
            }
        }

        SectionCard(title = "外观与通知") {
            Text("主题", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (value, label) ->
                    val onClick: () -> Unit = { vm.updateSettings { it.copy(themeMode = value) } }
                    if (settings.themeMode == value) {
                        Button(onClick = onClick, contentPadding = compact, modifier = Modifier.weight(1f)) { Text(label) }
                    } else {
                        OutlinedButton(onClick = onClick, contentPadding = compact, modifier = Modifier.weight(1f)) { Text(label) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("主题色", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ThemePresets.forEach { preset ->
                    val selected = settings.themeColor == preset.id
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier.clickable {
                            vm.updateSettings { it.copy(themeColor = preset.id) }
                        }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(preset.swatch))
                            Text(
                                preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("显示非本周课程", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = settings.showNonCurrentWeek, onCheckedChange = { v -> vm.updateSettings { it.copy(showNonCurrentWeek = v) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("动态隐藏底部导航栏", style = MaterialTheme.typography.bodyMedium)
                    Text("点击或滑动内容区域时自动隐藏，点右下角“显示导航”恢复", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = settings.autoHideBottomBar, onCheckedChange = { v -> vm.updateSettings { it.copy(autoHideBottomBar = v) } })
            }
        }

        SectionCard(title = "上课与考试提醒") {
            var classMinText by remember(settings.classReminderMinutes) { mutableStateOf(settings.classReminderMinutes.toString()) }
            var examMinText by remember(settings.examReminderMinutes) { mutableStateOf(settings.examReminderMinutes.toString()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("上课前提醒", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.classReminderEnabled,
                    onCheckedChange = { v ->
                        if (v) requestNotificationPermissionIfNeeded()
                        vm.updateSettings { it.copy(classReminderEnabled = v) }
                    }
                )
            }
            if (settings.classReminderEnabled) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 10, 15, 20, 30).forEach { m ->
                        FilterChip(
                            selected = settings.classReminderMinutes == m,
                            onClick = { vm.updateSettings { it.copy(classReminderMinutes = m) } },
                            label = { Text("提前 $m 分钟") }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = classMinText,
                        onValueChange = { t ->
                            val digits = t.filter { it.isDigit() }.take(3)
                            classMinText = digits
                            digits.toIntOrNull()?.takeIf { it in 1..120 }?.let { m ->
                                vm.updateSettings { it.copy(classReminderMinutes = m) }
                            }
                        },
                        label = { Text("自定义分钟") },
                        singleLine = true,
                        modifier = Modifier.width(130.dp)
                    )
                    Text("1-120 分钟", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("考试前提醒", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.examReminderEnabled,
                    onCheckedChange = { v ->
                        if (v) requestNotificationPermissionIfNeeded()
                        vm.updateSettings { it.copy(examReminderEnabled = v) }
                    }
                )
            }
            if (settings.examReminderEnabled) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(15, 30, 60, 120).forEach { m ->
                        FilterChip(
                            selected = settings.examReminderMinutes == m,
                            onClick = { vm.updateSettings { it.copy(examReminderMinutes = m) } },
                            label = { Text(if (m >= 60 && m % 60 == 0) "${m / 60} 小时" else "$m 分钟") }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = examMinText,
                        onValueChange = { t ->
                            val digits = t.filter { it.isDigit() }.take(3)
                            examMinText = digits
                            digits.toIntOrNull()?.takeIf { it in 1..600 }?.let { m ->
                                vm.updateSettings { it.copy(examReminderMinutes = m) }
                            }
                        },
                        label = { Text("自定义分钟") },
                        singleLine = true,
                        modifier = Modifier.width(130.dp)
                    )
                    Text("1-600 分钟", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { scheduleTestReminder(1) },
                    contentPadding = compact
                ) { Text("发送测试提醒") }
                Text("1 秒后触发", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard(title = "通知与保活") {
            val notifOk = remember(statusTick) { OemNotificationHelper.hasNotificationPermission(context) }
            val exactOk = remember(statusTick) { OemNotificationHelper.canScheduleExactAlarms(context) }
            val batteryOk = remember(statusTick) { OemNotificationHelper.isIgnoringBatteryOptimizations(context) }
            val overlayOk = remember(statusTick) { OemNotificationHelper.hasOverlayPermission(context) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("悬浮窗提醒", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (overlayOk) "提醒优先在屏幕顶部弹出悬浮卡片，不依赖通知栏"
                        else "未授予悬浮窗权限时自动回退为系统通知",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (overlayOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
                Switch(
                    checked = settings.overlayReminder,
                    onCheckedChange = { v -> vm.updateSettings { it.copy(overlayReminder = v) } }
                )
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { OemNotificationHelper.openOverlaySettings(context) },
                contentPadding = compact,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (overlayOk) "悬浮窗权限（已授权）" else "授予悬浮窗权限") }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("静音所有通知", style = MaterialTheme.typography.bodyMedium)
                    Text("提醒仍会弹出，但不响铃、不震动", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.silentNotifications,
                    onCheckedChange = { v ->
                        vm.updateSettings { it.copy(silentNotifications = v) }
                        if (v) runCatching { NotificationManagerCompat.from(context).cancelAll() }
                        vm.notify(if (v) "已静音所有通知" else "已恢复通知声音")
                    }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "通知：${if (notifOk) "已开启" else "未开启"} · 精确闹钟：${if (exactOk) "可用" else "受限"} · 电池优化：${if (batteryOk) "已忽略" else "未忽略"}",
                style = MaterialTheme.typography.bodySmall,
                color = if (notifOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { OemNotificationHelper.openNotificationSettings(context) },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("通知设置") }
                OutlinedButton(
                    onClick = { OemNotificationHelper.openExactAlarmSettings(context) },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("精确闹钟") }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { OemNotificationHelper.requestIgnoreBatteryOptimization(context) },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("忽略电池优化") }
                OutlinedButton(
                    onClick = { OemNotificationHelper.openAutoStartSettings(context) },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("自启动管理") }
            }
            Spacer(Modifier.height(4.dp))
            Text("部分品牌需允许自启动、后台运行并关闭电池限制，提醒才能准时弹出。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionCard(title = "数据与备份") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        runCatching { vm.exportBackup() }
                            .onSuccess { text ->
                                pendingBackupText = text
                                val name = "jlu-learning-assistant-backup-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())}.json"
                                exportBackupLauncher.launch(name)
                            }
                            .onFailure { vm.notify("导出失败：${it.message ?: "未知错误"}") }
                    },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("导出备份") }
                OutlinedButton(
                    onClick = { importBackupLauncher.launch(arrayOf("*/*")) },
                    contentPadding = compact,
                    modifier = Modifier.weight(1f)
                ) { Text("导入备份") }
            }
            Spacer(Modifier.height(6.dp))
            Text("备份不含账号与 Cookie，导出为 JSON 文件", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionCard(title = "关于") {
            Text("jlu学习助手", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("版本 ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { checkForUpdate() },
                    enabled = !updateChecking && !updateDownloading,
                    contentPadding = compact
                ) { Text(if (updateChecking) "检查中…" else "检查更新") }
                val info = updateInfo
                if (info != null) {
                    Button(
                        onClick = { downloadOrInstallUpdate() },
                        enabled = !updateChecking && !updateDownloading,
                        contentPadding = compact
                    ) { Text(if (downloadedApk != null) "安装更新" else "下载并安装") }
                }
            }
            if (updateDownloading) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (updateProgress.coerceIn(0, 100)) / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("正在下载 ${updateProgress.coerceIn(0, 100)}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (updateMessage.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(updateMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            val info = updateInfo
            if (info != null) {
                Spacer(Modifier.height(4.dp))
                Text("新版本 v${info.versionName}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        info.notes.trim().take(600),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "作者：010effort",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/010effort"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
            Spacer(Modifier.height(2.dp))
            Spacer(Modifier.height(8.dp))
            Text("数据声明", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                "所有数据均加密存储于本地，本应用无在线服务器，不上传任何用户数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text("免责声明", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                "本应用为非学校官方工具，仅供个人学习与生活使用。课表、考试、成绩、学业、通知、教材等信息均来源于学校相关网站，仅供参考，最终以学校教务系统及相关部门发布为准；使用本应用产生的任何后果由用户自行承担。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(20.dp))
    }

    if (showPeriods) {
        AlertDialog(
            onDismissRequest = { showPeriods = false },
            title = { Text("吉林大学作息时间") },
            text = {
                Column {
                    settings.periodTimes.forEach { p ->
                        Text("第 ${p.index} 节    ${p.start}-${p.end}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPeriods = false }) { Text("关闭") } }
        )
    }

    }