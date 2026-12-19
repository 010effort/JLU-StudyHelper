package cn.jlu.schedule.data

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import cn.jlu.schedule.MainActivity
import cn.jlu.schedule.domain.ScheduleLogic
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** 一条待推送的提醒（上课/考试前）。 */
data class ReminderCandidate(
    val triggerAt: LocalDateTime,
    val title: String,
    val body: String,
    val kind: String
)

/** 纯逻辑：根据当前课表、考试与提醒设置，计算下一次要推送的提醒（便于单元测试）。 */
object ReminderLogic {
    fun nextReminder(user: UserData, settings: SettingsData, now: LocalDateTime): ReminderCandidate? {
        val candidates = ArrayList<ReminderCandidate>()

        if (settings.classReminderEnabled && settings.classReminderMinutes >= 0) {
            val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId } ?: user.semesters.lastOrNull()
            if (sem != null) {
                val courses = user.courses.filter { it.semesterId == sem.id }
                val currentWeek = ScheduleLogic.currentWeek(sem, now.toLocalDate())
                val fromWeek = if (currentWeek < 1) 1 else currentWeek
                val toWeek = minOf(sem.totalWeeks, maxOf(fromWeek + 1, currentWeek + 1))
                if (fromWeek <= toWeek && fromWeek >= 1) {
                    for (week in fromWeek..toWeek) {
                        ScheduleLogic.occurrences(courses, sem, week).forEach { occ ->
                            if (occ.meeting.cancelled) return@forEach
                            val period = ScheduleLogic.periodTime(settings.periodTimes, occ.meeting.startPeriod) ?: return@forEach
                            val startTime = runCatching { LocalTime.parse(period.start) }.getOrNull() ?: return@forEach
                            val start = LocalDateTime.of(occ.date, startTime)
                            val remindAt = start.minusMinutes(settings.classReminderMinutes.toLong())
                            if (!remindAt.isAfter(now)) return@forEach
                            val room = occ.meeting.room.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            candidates.add(
                                ReminderCandidate(
                                    triggerAt = remindAt,
                                    title = "上课提醒 · ${occ.course.name}",
                                    body = "${period.start} 第${occ.meeting.startPeriod}-${occ.meeting.endPeriod}节$room · ${settings.classReminderMinutes} 分钟后上课",
                                    kind = "class"
                                )
                            )
                        }
                    }
                }
            }
        }

        if (settings.examReminderEnabled && settings.examReminderMinutes >= 0) {
            user.exams.forEach { exam ->
                val start = ScheduleLogic.parseDateTime(exam.startTime) ?: return@forEach
                val remindAt = start.minusMinutes(settings.examReminderMinutes.toLong())
                if (!remindAt.isAfter(now)) return@forEach
                val room = exam.room.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                val seat = exam.seatNo.takeIf { it.isNotBlank() }?.let { " · 座位 $it" }.orEmpty()
                candidates.add(
                    ReminderCandidate(
                        triggerAt = remindAt,
                        title = "考试提醒 · ${exam.courseName}",
                        body = "${start.toLocalTime().toString().take(5)}$room$seat · ${settings.examReminderMinutes} 分钟后开考",
                        kind = "exam"
                    )
                )
            }
        }

        return candidates.minByOrNull { it.triggerAt }
    }
}

object ReminderScheduler {
    const val CHANNEL_ID = "jlu_schedule_reminders_v2"
    const val CHANNEL_ID_SILENT = "jlu_schedule_reminders_silent_v1"
    private const val REQUEST_CODE = 4101
    private const val TEST_REQUEST_CODE = 4102
    private const val ACTION_SHOW = "cn.jlu.schedule.action.SHOW_REMINDER"
    private const val ACTION_TEST = "cn.jlu.schedule.action.TEST_REMINDER"
    private const val ACTION_DISMISS = "cn.jlu.schedule.action.DISMISS_REMINDER"
    private const val REMINDER_NOTIFICATION_ID = 5001

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(CHANNEL_ID, "上课与考试提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "上课前、考试前的本地提醒（响铃/震动/锁屏显示）"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400)
                enableLights(true)
                lightColor = Color.CYAN
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
                // 使用闹钟音频通道，尽量绕过静音/勿扰下的静默限制，提升醒目程度
                val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                if (soundUri != null) {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    setSound(soundUri, attrs)
                }
            }
            nm.createNotificationChannel(channel)
        }
        if (nm.getNotificationChannel(CHANNEL_ID_SILENT) == null) {
            val silent = NotificationChannel(CHANNEL_ID_SILENT, "上课与考试提醒（静音）", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "静音模式：提醒仍会弹出但不响铃、不震动"
                setSound(null, null)
                enableVibration(false)
                enableLights(true)
                lightColor = Color.CYAN
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
            }
            nm.createNotificationChannel(silent)
        }
    }

    private fun baseIntent(context: Context): Intent =
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_SHOW)

    private fun pendingFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** 计算并安排下一次提醒；没有待提醒事件时取消已安排的闹钟。 */
    fun scheduleNext(
        context: Context,
        user: UserData,
        settings: SettingsData,
        now: LocalDateTime = LocalDateTime.now()
    ) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val next = ReminderLogic.nextReminder(user, settings, now)
        if (next == null) {
            val cancelPi = PendingIntent.getBroadcast(appContext, REQUEST_CODE, baseIntent(appContext), pendingFlags())
            am.cancel(cancelPi)
            return
        }
        val intent = baseIntent(appContext).apply {
            putExtra("title", next.title)
            putExtra("body", next.body)
            putExtra("kind", next.kind)
            putExtra("silent", settings.silentNotifications)
        }
        val pi = PendingIntent.getBroadcast(appContext, REQUEST_CODE, intent, pendingFlags())
        val triggerAt = next.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
        }
    }

    /** 发送一条示例提醒：delaySeconds 秒后弹出（0 表示立即），用于测试通知权限与提醒效果。 */
    fun scheduleTest(context: Context, delaySeconds: Int, silent: Boolean = false) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        val seconds = delaySeconds.coerceIn(0, 3600)
        if (seconds == 0) {
            showNotification(appContext, "测试提醒", "提醒功能正常", silent)
            return
        }
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appContext, ReminderReceiver::class.java).setAction(ACTION_TEST).apply {
            putExtra("title", "测试提醒")
            putExtra("body", "提醒功能正常")
            putExtra("kind", "test")
            putExtra("silent", silent)
        }
        val pi = PendingIntent.getBroadcast(appContext, TEST_REQUEST_CODE, intent, pendingFlags())
        val triggerAt = System.currentTimeMillis() + seconds * 1000L
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
        }
    }

    fun showNotification(context: Context, title: String, body: String, silent: Boolean = false) {
        val app = context.applicationContext as? android.app.Application
        val prefs = app?.let { AppRepository.get(it).settings.value }
        // 优先使用悬浮窗提醒；未授权或关闭悬浮窗提醒时回退为系统通知
        if (prefs?.overlayReminder != false && ReminderOverlay.show(context, title, body)) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { nm?.cancel(REMINDER_NOTIFICATION_ID) }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val tapPi = PendingIntent.getActivity(context, 0, tapIntent, pendingFlags())
        val dismissIntent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_DISMISS)
        val dismissPi = PendingIntent.getBroadcast(context, REMINDER_NOTIFICATION_ID, dismissIntent, pendingFlags())
        val channelId = if (silent) CHANNEL_ID_SILENT else CHANNEL_ID
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setTicker("$title · $body")
            // 持续通知 + 着色 + 超时自动消失：尽量让 ColorOS 流体云 / OriginOS 原子岛 / HyperOS 焦点通知等识别为实时提醒
            .setOngoing(true)
            .setColorized(true)
            .setColor(0xFF2F5DA8.toInt())
            .setTimeoutAfter(10 * 60 * 1000L)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "知道了", dismissPi)
            .setAutoCancel(true)
            .setContentIntent(tapPi)
        if (silent) {
            builder.setDefaults(0).setSound(null).setVibrate(null)
        } else {
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
        }
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching { notification.flags = notification.flags or android.app.Notification.FLAG_PROMOTED_ONGOING }
        }
        runCatching { nm.notify(REMINDER_NOTIFICATION_ID, notification) }
    }
}

/** 闹钟接收器：弹出提醒后继续安排下一次。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        if (intent.action == "cn.jlu.schedule.action.DISMISS_REMINDER") {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { nm?.cancel(5001) }
            return
        }
        val title = intent.getStringExtra("title") ?: "课程提醒"
        val body = intent.getStringExtra("body").orEmpty()
        val repo = (appContext as? android.app.Application)?.let { AppRepository.get(it) }
        val silent = if (intent.hasExtra("silent")) intent.getBooleanExtra("silent", false)
            else repo?.settings?.value?.silentNotifications ?: false
        ReminderScheduler.showNotification(appContext, title, body, silent)
        if (repo != null) ReminderScheduler.scheduleNext(appContext, repo.user.value, repo.settings.value)
    }
}

/** 开机/应用更新后恢复本地提醒计划。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? android.app.Application ?: return
        val repo = AppRepository.get(app)
        runCatching { ReminderScheduler.scheduleNext(app, repo.user.value, repo.settings.value) }
        runCatching { cn.jlu.schedule.widget.ScheduleWidgetProvider.updateAll(app) }
    }
}