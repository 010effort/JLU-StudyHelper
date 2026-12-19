package cn.jlu.schedule.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import cn.jlu.schedule.MainActivity
import cn.jlu.schedule.R
import cn.jlu.schedule.data.AppRepository
import cn.jlu.schedule.data.SettingsData
import cn.jlu.schedule.data.UserData
import cn.jlu.schedule.domain.ScheduleLogic
import cn.jlu.schedule.ui.CoursePalette
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal const val WIDGET_PREFS_NAME = "jlu_widget_state"

internal fun widgetPrefs(context: Context) =
    context.applicationContext.getSharedPreferences(WIDGET_PREFS_NAME, Context.MODE_PRIVATE)

internal fun openAppPendingIntent(context: Context): PendingIntent {
    val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(
        context, 0, openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

data class WidgetScheduleItem(
    val time: String,
    val title: String,
    val subtitle: String,
    val color: Int,
    val sortMinute: Int
)

object ScheduleWidgetData {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun todayItems(user: UserData, settings: SettingsData, today: LocalDate = LocalDate.now()): List<WidgetScheduleItem> =
        itemsForDate(user, settings, today)

    /** 按指定日期构造小组件日程条目（供「今日课表」切换上一天/下一天使用）。 */
    fun itemsForDate(user: UserData, settings: SettingsData, date: LocalDate): List<WidgetScheduleItem> {
        val out = ArrayList<WidgetScheduleItem>()
        val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId } ?: user.semesters.lastOrNull()
        if (sem != null) {
            val courses = user.courses.filter { it.semesterId == sem.id }
            val week = ScheduleLogic.currentWeek(sem, date)
            val occurrences = if (week in 1..sem.totalWeeks) {
                ScheduleLogic.occurrences(courses, sem, week).filter { it.date == date }.sortedBy { it.meeting.startPeriod }
            } else emptyList()
            occurrences.forEach { occ ->
                val start = ScheduleLogic.periodTime(settings.periodTimes, occ.meeting.startPeriod)?.start.orEmpty()
                val end = ScheduleLogic.periodTime(settings.periodTimes, occ.meeting.endPeriod)?.end.orEmpty()
                val idx = courses.indexOfFirst { it.id == occ.course.id }.coerceAtLeast(0)
                val color = CoursePalette[idx % CoursePalette.size].toArgb()
                val sub = listOfNotNull(
                    occ.meeting.room.takeIf { it.isNotBlank() },
                    if (occ.meeting.cancelled) "停课" else occ.meeting.note.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                out.add(
                    WidgetScheduleItem(
                        time = if (start.isNotBlank() && end.isNotBlank()) "$start-$end" else "${occ.meeting.startPeriod}-${occ.meeting.endPeriod}节",
                        title = occ.course.name,
                        subtitle = sub,
                        color = color,
                        sortMinute = parseMinute(start) + occ.meeting.startPeriod
                    )
                )
            }
            user.exams.filter { ex ->
                ex.semesterId == sem.id && ScheduleLogic.parseDateTime(ex.startTime)?.toLocalDate() == date
            }.forEach { ex ->
                val st = ScheduleLogic.parseDateTime(ex.startTime) ?: return@forEach
                val en = ScheduleLogic.parseDateTime(ex.endTime)?.takeIf { it.isAfter(st) } ?: st.plusHours(2)
                val sub = listOfNotNull(
                    ex.room.takeIf { it.isNotBlank() },
                    ex.seatNo.takeIf { it.isNotBlank() }?.let { "座位 $it" }
                ).joinToString(" · ")
                out.add(
                    WidgetScheduleItem(
                        time = "${st.toLocalTime().format(timeFmt)}-${en.toLocalTime().format(timeFmt)}",
                        title = "${ex.courseName}（考试）",
                        subtitle = sub,
                        color = 0xFFD84315.toInt(),
                        sortMinute = st.hour * 60 + st.minute
                    )
                )
            }
        }
        // 自定义日程
        user.events.filter {
            (it.semesterId.isBlank() || it.semesterId == sem?.id) && it.date == date.toString()
        }.forEach { ev ->
            val st = runCatching { LocalTime.parse(ev.startTime) }.getOrNull()
            val en = runCatching { LocalTime.parse(ev.endTime) }.getOrNull()
            val sub = listOfNotNull(
                ev.location.takeIf { it.isNotBlank() },
                ev.note.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            out.add(
                WidgetScheduleItem(
                    time = if (st != null && en != null) "${ev.startTime}-${ev.endTime}" else ev.startTime,
                    title = "日程 · ${ev.title}",
                    subtitle = sub,
                    color = 0xFF00796B.toInt(),
                    sortMinute = (st?.hour ?: 0) * 60 + (st?.minute ?: 0)
                )
            )
        }
        return out.sortedWith(compareBy({ it.sortMinute }, { it.title }))
    }

    private fun parseMinute(hhmm: String): Int {
        val t = runCatching { LocalTime.parse(hhmm) }.getOrNull() ?: return 0
        return t.hour * 60 + t.minute - 1 // 课程时间优先于同分钟日程
    }
}

/** 统一刷新课表相关桌面小组件。 */
object ScheduleWidgets {
    fun updateAll(context: Context) {
        runCatching { ScheduleWidgetProvider.updateAll(context) }
        runCatching { WeekTimetableWidgetProvider.updateAll(context) }
    }
}

class ScheduleWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> updateWidget(context, appWidgetManager, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            ACTION_REFRESH -> updateAll(context)

            ACTION_DAY_PREV, ACTION_DAY_NEXT, ACTION_DAY_TODAY -> {
                val id = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val p = widgetPrefs(context)
                    val key = "day_offset_$id"
                    val old = p.getInt(key, 0)
                    val next = when (intent.action) {
                        ACTION_DAY_PREV -> old - 1
                        ACTION_DAY_NEXT -> old + 1
                        else -> 0
                    }.coerceIn(-365, 365)
                    p.edit().putInt(key, next).apply()
                    val mgr = AppWidgetManager.getInstance(context.applicationContext)
                    updateWidget(context.applicationContext, mgr, id)
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "cn.jlu.schedule.action.REFRESH_WIDGET"
        const val ACTION_DAY_PREV = "cn.jlu.schedule.action.DAY_PREV"
        const val ACTION_DAY_NEXT = "cn.jlu.schedule.action.DAY_NEXT"
        const val ACTION_DAY_TODAY = "cn.jlu.schedule.action.DAY_TODAY"
        const val EXTRA_WIDGET_ID = "widget_id"

        fun dayOffset(context: Context, widgetId: Int): Int =
            widgetPrefs(context).getInt("day_offset_$widgetId", 0)

        fun updateAll(context: Context) {
            val appContext = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appContext)
            val ids = mgr.getAppWidgetIds(ComponentName(appContext, ScheduleWidgetProvider::class.java))
            ids.forEach { id -> updateWidget(appContext, mgr, id) }
        }

        private fun actionPending(context: Context, widgetId: Int, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, ScheduleWidgetProvider::class.java).apply {
                this.action = action
                putExtra(EXTRA_WIDGET_ID, widgetId)
            }
            return PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun updateWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val appContext = context.applicationContext
            val dark = WidgetTheme.isDark(appContext)
            val views = RemoteViews(appContext.packageName, R.layout.widget_schedule)
            views.setInt(R.id.widget_root, "setBackgroundResource", WidgetTheme.backgroundRes(dark))
            views.setTextColor(R.id.widget_header, WidgetTheme.primaryText(dark))
            views.setTextColor(R.id.widget_prev, WidgetTheme.primaryText(dark))
            views.setTextColor(R.id.widget_next, WidgetTheme.primaryText(dark))
            views.setTextColor(R.id.widget_empty, WidgetTheme.secondaryText(dark))
            val offset = dayOffset(appContext, widgetId)
            val date = LocalDate.now().plusDays(offset.toLong())
            val label = if (offset == 0) "今日 · ${ScheduleLogic.formatDate(date)}" else ScheduleLogic.formatDate(date)
            views.setTextViewText(R.id.widget_header, label)
            val listIntent = Intent(appContext, ScheduleWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(EXTRA_WIDGET_ID, widgetId)
            }
            views.setRemoteAdapter(R.id.widget_list, listIntent)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            val pending = openAppPendingIntent(appContext)
            views.setPendingIntentTemplate(R.id.widget_list, pending)
            views.setOnClickPendingIntent(R.id.widget_header, pending)
            views.setOnClickPendingIntent(R.id.widget_prev, actionPending(appContext, widgetId, ACTION_DAY_PREV, widgetId * 10 + 1))
            views.setOnClickPendingIntent(R.id.widget_next, actionPending(appContext, widgetId, ACTION_DAY_NEXT, widgetId * 10 + 2))
            mgr.updateAppWidget(widgetId, views)
            mgr.notifyAppWidgetViewDataChanged(widgetId, R.id.widget_list)
        }
    }
}

class ScheduleWidgetService : android.widget.RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(
            applicationContext,
            intent.getIntExtra(ScheduleWidgetProvider.EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        )

    private class Factory(private val context: Context, private val widgetId: Int) : RemoteViewsFactory {
        private var items: List<WidgetScheduleItem> = emptyList()
        private var dark = false

        override fun onCreate() {}
        override fun onDataSetChanged() {
            dark = WidgetTheme.isDark(context)
            val app = context.applicationContext as? Application
            val repo = app?.let { AppRepository.get(it) } ?: return
            val offset = if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                ScheduleWidgetProvider.dayOffset(context, widgetId)
            } else 0
            items = ScheduleWidgetData.itemsForDate(
                repo.user.value,
                repo.settings.value,
                LocalDate.now().plusDays(offset.toLong())
            )
        }
        override fun onDestroy() {}
        override fun getCount(): Int = items.size
        override fun getViewAt(position: Int): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_schedule_item)
            v.setTextColor(R.id.widget_time, WidgetTheme.timeText(dark))
            v.setTextColor(R.id.widget_title, WidgetTheme.primaryText(dark))
            v.setTextColor(R.id.widget_subtitle, WidgetTheme.secondaryText(dark))
            val item = items.getOrNull(position) ?: return v
            v.setTextViewText(R.id.widget_time, item.time)
            v.setTextViewText(R.id.widget_title, item.title)
            v.setTextViewText(R.id.widget_subtitle, item.subtitle)
            v.setInt(R.id.widget_color, "setBackgroundColor", item.color)
            v.setOnClickFillInIntent(R.id.widget_item_root, Intent())
            return v
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 1
        override fun getItemId(position: Int): Long = position.toLong()
        override fun hasStableIds(): Boolean = false
    }
}