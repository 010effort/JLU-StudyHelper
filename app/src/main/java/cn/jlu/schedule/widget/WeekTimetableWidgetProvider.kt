package cn.jlu.schedule.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import cn.jlu.schedule.R
import cn.jlu.schedule.data.AppRepository
import cn.jlu.schedule.data.SettingsData
import cn.jlu.schedule.data.UserData
import cn.jlu.schedule.data.defaultPeriodTimes
import cn.jlu.schedule.domain.ScheduleLogic
import cn.jlu.schedule.ui.CoursePalette
import java.time.LocalDate

data class WeekCell(
    val title: String,
    val color: Int,
    val showText: Boolean
)

data class WeekPlan(
    val week: Int,
    val currentWeek: Int,
    val dates: List<LocalDate>,
    val periods: List<Int>,
    val cells: Map<Pair<Int, Int>, WeekCell>
)

object WeekTimetableData {
    /** 基于当前学期生成某一周（currentWeek + offset）的课表网格数据。 */
    fun build(user: UserData, settings: SettingsData, offset: Int, today: LocalDate = LocalDate.now()): WeekPlan? {
        val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId } ?: user.semesters.lastOrNull() ?: return null
        val currentWeek = ScheduleLogic.currentWeek(sem, today)
        val total = maxOf(sem.totalWeeks, 1)
        val week = (currentWeek + offset).coerceIn(1, total)
        val dates = ScheduleLogic.datesOfWeek(sem, week)
        val periods = settings.periodTimes.ifEmpty { defaultPeriodTimes() }
            .sortedBy { it.index }.map { it.index }.take(12)
        val courses = user.courses.filter { it.semesterId == sem.id }
        val cells = HashMap<Pair<Int, Int>, WeekCell>()
        ScheduleLogic.occurrences(courses, sem, week).forEach { occ ->
            val m = occ.meeting
            if (m.cancelled) return@forEach
            val weekday = m.weekday
            if (weekday !in 1..7) return@forEach
            val idx = courses.indexOfFirst { it.id == occ.course.id }.coerceAtLeast(0)
            val color = CoursePalette[idx % CoursePalette.size].toArgb()
            val title = occ.course.name.take(4)
            val start = minOf(m.startPeriod, m.endPeriod)
            val end = maxOf(m.startPeriod, m.endPeriod)
            for (p in start..end) {
                if (p in periods) {
                    val key = weekday to p
                    if (!cells.containsKey(key)) {
                        cells[key] = WeekCell(title, color, p == m.startPeriod)
                    }
                }
            }
        }
        return WeekPlan(week, currentWeek, dates, periods, cells)
    }
}

/** 周课表桌面小组件：网格展示当前学期某一周的课程，点击左右箭头切换周。 */
class WeekTimetableWidgetProvider : AppWidgetProvider() {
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

            ACTION_WEEK_PREV, ACTION_WEEK_NEXT, ACTION_WEEK_CURRENT -> {
                val id = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val p = widgetPrefs(context)
                    val key = "week_offset_$id"
                    val old = p.getInt(key, 0)
                    val next = when (intent.action) {
                        ACTION_WEEK_PREV -> old - 1
                        ACTION_WEEK_NEXT -> old + 1
                        else -> 0
                    }.coerceIn(-200, 200)
                    p.edit().putInt(key, next).apply()
                    val mgr = AppWidgetManager.getInstance(context.applicationContext)
                    updateWidget(context.applicationContext, mgr, id)
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "cn.jlu.schedule.action.REFRESH_WEEK_WIDGET"
        const val ACTION_WEEK_PREV = "cn.jlu.schedule.action.WEEK_PREV"
        const val ACTION_WEEK_NEXT = "cn.jlu.schedule.action.WEEK_NEXT"
        const val ACTION_WEEK_CURRENT = "cn.jlu.schedule.action.WEEK_CURRENT"
        const val EXTRA_WIDGET_ID = "widget_id"

        private val DAY_IDS = intArrayOf(
            R.id.week_day_1, R.id.week_day_2, R.id.week_day_3, R.id.week_day_4,
            R.id.week_day_5, R.id.week_day_6, R.id.week_day_7
        )
        private val CELL_IDS = intArrayOf(
            R.id.week_cell_1, R.id.week_cell_2, R.id.week_cell_3, R.id.week_cell_4,
            R.id.week_cell_5, R.id.week_cell_6, R.id.week_cell_7
        )
        private val WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")

        fun weekOffset(context: Context, widgetId: Int): Int =
            widgetPrefs(context).getInt("week_offset_$widgetId", 0)

        fun updateAll(context: Context) {
            val appContext = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appContext)
            val ids = mgr.getAppWidgetIds(ComponentName(appContext, WeekTimetableWidgetProvider::class.java))
            ids.forEach { id -> updateWidget(appContext, mgr, id) }
        }

        private fun actionPending(context: Context, widgetId: Int, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, WeekTimetableWidgetProvider::class.java).apply {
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
            val app = appContext as? Application
            val repo = app?.let { AppRepository.get(it) }
            val dark = WidgetTheme.isDark(appContext)
            val offset = weekOffset(appContext, widgetId)
            val plan = repo?.let { WeekTimetableData.build(it.user.value, it.settings.value, offset) }
            val views = RemoteViews(appContext.packageName, R.layout.widget_week)
            views.setInt(R.id.week_root, "setBackgroundResource", WidgetTheme.backgroundRes(dark))
            views.setTextColor(R.id.week_title, WidgetTheme.primaryText(dark))
            views.setTextColor(R.id.week_prev, WidgetTheme.primaryText(dark))
            views.setTextColor(R.id.week_next, WidgetTheme.primaryText(dark))
            views.setTextColor(R.id.week_today, WidgetTheme.accentText(dark))
            views.setTextColor(R.id.week_empty, WidgetTheme.secondaryText(dark))
            val open = openAppPendingIntent(appContext)
            views.setOnClickPendingIntent(R.id.week_title, open)
            views.setOnClickPendingIntent(R.id.week_prev, actionPending(appContext, widgetId, ACTION_WEEK_PREV, widgetId * 10 + 1))
            views.setOnClickPendingIntent(R.id.week_next, actionPending(appContext, widgetId, ACTION_WEEK_NEXT, widgetId * 10 + 2))
            views.setOnClickPendingIntent(R.id.week_today, actionPending(appContext, widgetId, ACTION_WEEK_CURRENT, widgetId * 10 + 3))
            if (plan == null) {
                views.setTextViewText(R.id.week_title, "周课表")
                views.setViewVisibility(R.id.week_today, View.GONE)
                views.setViewVisibility(R.id.week_days_header, View.GONE)
                views.setViewVisibility(R.id.week_rows, View.GONE)
                views.setViewVisibility(R.id.week_empty, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.week_days_header, View.VISIBLE)
                views.setViewVisibility(R.id.week_rows, View.VISIBLE)
                views.setViewVisibility(R.id.week_empty, View.GONE)
                val start = plan.dates.first()
                val end = plan.dates.last()
                val range = "${start.monthValue}/${start.dayOfMonth}-${end.monthValue}/${end.dayOfMonth}"
                views.setTextViewText(R.id.week_title, "第${plan.week}周 · $range")
                val today = LocalDate.now()
                plan.dates.forEachIndexed { i, d ->
                    val colId = DAY_IDS[i]
                    views.setTextViewText(colId, "${WEEKDAYS[i]}\n${d.monthValue}/${d.dayOfMonth}")
                    views.setTextColor(colId, if (d == today) WidgetTheme.accentText(dark) else WidgetTheme.secondaryText(dark))
                }
                views.removeAllViews(R.id.week_rows)
                plan.periods.forEach { p ->
                    val row = RemoteViews(appContext.packageName, R.layout.widget_week_row)
                    row.setTextViewText(R.id.week_period, p.toString())
                    row.setTextColor(R.id.week_period, WidgetTheme.secondaryText(dark))
                    for (d in 1..7) {
                        val cellId = CELL_IDS[d - 1]
                        val cell = plan.cells[d to p]
                        if (cell != null) {
                            row.setTextViewText(cellId, if (cell.showText) cell.title else "")
                            row.setInt(cellId, "setBackgroundColor", cell.color)
                            row.setTextColor(cellId, 0xFFFFFFFF.toInt())
                        } else {
                            row.setTextViewText(cellId, "")
                            row.setInt(cellId, "setBackgroundColor", 0x00000000)
                        }
                    }
                    views.addView(R.id.week_rows, row)
                }
                views.setViewVisibility(R.id.week_today, if (plan.week == plan.currentWeek) View.GONE else View.VISIBLE)
            }
            mgr.updateAppWidget(widgetId, views)
        }
    }
}