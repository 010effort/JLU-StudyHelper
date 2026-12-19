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

data class WidgetScheduleItem(
    val time: String,
    val title: String,
    val subtitle: String,
    val color: Int,
    val sortMinute: Int
)

object ScheduleWidgetData {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun todayItems(user: UserData, settings: SettingsData, today: LocalDate = LocalDate.now()): List<WidgetScheduleItem> {
        val out = ArrayList<WidgetScheduleItem>()
        val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId } ?: user.semesters.lastOrNull()
        if (sem != null) {
            val courses = user.courses.filter { it.semesterId == sem.id }
            ScheduleLogic.todayOccurrences(courses, sem, today).forEach { occ ->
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
                ex.semesterId == sem.id && ScheduleLogic.parseDateTime(ex.startTime)?.toLocalDate() == today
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
            (it.semesterId.isBlank() || it.semesterId == sem?.id) && it.date == today.toString()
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
        }
    }

    companion object {
        const val ACTION_REFRESH = "cn.jlu.schedule.action.REFRESH_WIDGET"

        fun updateAll(context: Context) {
            val appContext = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appContext)
            val ids = mgr.getAppWidgetIds(ComponentName(appContext, ScheduleWidgetProvider::class.java))
            ids.forEach { id -> updateWidget(appContext, mgr, id) }
        }

        fun updateWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_schedule)
            views.setTextViewText(R.id.widget_header, "今日 · ${ScheduleLogic.formatDate(LocalDate.now())}")
            val listIntent = Intent(context, ScheduleWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            views.setRemoteAdapter(R.id.widget_list, listIntent)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list, pending)
            views.setOnClickPendingIntent(R.id.widget_header, pending)
            mgr.updateAppWidget(widgetId, views)
            mgr.notifyAppWidgetViewDataChanged(widgetId, R.id.widget_list)
        }
    }
}

class ScheduleWidgetService : android.widget.RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext)

    private class Factory(private val context: Context) : RemoteViewsFactory {
        private var items: List<WidgetScheduleItem> = emptyList()

        override fun onCreate() {}
        override fun onDataSetChanged() {
            val app = context.applicationContext as? Application
            val repo = app?.let { AppRepository.get(it) } ?: return
            items = ScheduleWidgetData.todayItems(repo.user.value, repo.settings.value)
        }
        override fun onDestroy() {}
        override fun getCount(): Int = items.size
        override fun getViewAt(position: Int): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_schedule_item)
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