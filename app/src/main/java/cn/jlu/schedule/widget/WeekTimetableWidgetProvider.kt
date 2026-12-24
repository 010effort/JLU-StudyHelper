package cn.jlu.schedule.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import java.time.format.DateTimeFormatter

data class WeekCell(
    val title: String,
    val color: Int,
    val showText: Boolean
)

data class WeekDetail(
    val title: String,
    val subtitle: String,
    val color: Int,
    val sortMinute: Int
)

data class WeekPlan(
    val week: Int,
    val currentWeek: Int,
    val dates: List<LocalDate>,
    val periods: List<Int>,
    val cells: Map<Pair<Int, Int>, WeekCell>,
    val details: List<WeekDetail> = emptyList()
)

object WeekTimetableData {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    /** 基于当前学期生成某一周（currentWeek + offset）的课表网格与课程/考试详情数据。 */
    fun build(user: UserData, settings: SettingsData, offset: Int, today: LocalDate = LocalDate.now()): WeekPlan? {
        val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId } ?: user.semesters.lastOrNull() ?: return null
        val currentWeek = ScheduleLogic.currentWeek(sem, today)
        val total = maxOf(sem.totalWeeks, 1)
        val week = (currentWeek + offset).coerceIn(1, total)
        val dates = ScheduleLogic.datesOfWeek(sem, week)
        val periodTimes = settings.periodTimes.ifEmpty { defaultPeriodTimes() }.sortedBy { it.index }
        val periods = periodTimes.map { it.index }.take(12)
        val periodSpans = periods.mapNotNull { p ->
            val pt = ScheduleLogic.periodTime(periodTimes, p) ?: return@mapNotNull null
            val s = parseMinutes(pt.start) ?: return@mapNotNull null
            val e = parseMinutes(pt.end) ?: return@mapNotNull null
            if (e > s) Triple(p, s, e) else null
        }
        val courses = user.courses.filter { it.semesterId == sem.id }
        val cells = HashMap<Pair<Int, Int>, WeekCell>()
        val details = ArrayList<WeekDetail>()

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
                        cells[key] = WeekCell(title, color, p == start)
                    }
                }
            }
            val startTime = ScheduleLogic.periodTime(periodTimes, start)?.start.orEmpty()
            val endTime = ScheduleLogic.periodTime(periodTimes, end)?.end.orEmpty()
            val timeRange = if (startTime.isNotBlank() && endTime.isNotBlank()) "$startTime-$endTime" else ""
            val subtitle = listOf(
                timeRange,
                m.room.takeIf { it.isNotBlank() },
                m.teacher.ifBlank { occ.course.teacher }.takeIf { it.isNotBlank() },
                m.note.takeIf { it.isNotBlank() }
            ).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
            details.add(
                WeekDetail(
                    title = "${ScheduleLogic.weekdayCn(occ.date)} ${start}-${end}节 · ${occ.course.name}",
                    subtitle = subtitle,
                    color = color,
                    sortMinute = (weekday - 1) * 1440 + (parseMinutes(startTime) ?: ((start - 1) * 60))
                )
            )
        }

        // 当周考试：按考试时间映射到对应节次网格，并补充详情（时间、考场、座位）
        user.exams.filter { it.semesterId == sem.id }.forEach { ex ->
            val st = ScheduleLogic.parseDateTime(ex.startTime) ?: return@forEach
            val dayIndex = dates.indexOf(st.toLocalDate())
            if (dayIndex !in 0..6) return@forEach
            val en = ScheduleLogic.parseDateTime(ex.endTime)?.takeIf { it.isAfter(st) } ?: st.plusHours(2)
            val startMin = st.hour * 60 + st.minute
            val endMin = en.hour * 60 + en.minute
            val matched = periodSpans.filter { it.second < endMin && it.third > startMin }.map { it.first }
            val startPeriod = matched.minOrNull()
                ?: periodSpans.lastOrNull { it.second <= startMin }?.first
                ?: periods.firstOrNull() ?: 1
            val endPeriod = matched.maxOrNull()
                ?: periodSpans.firstOrNull { it.third >= endMin }?.first
                ?: startPeriod
            val color = 0xFFD84315.toInt()
            val cellTitle = ("考" + ex.courseName).take(4)
            val weekday = dayIndex + 1
            for (p in startPeriod..endPeriod) {
                if (p in periods) {
                    cells[weekday to p] = WeekCell(cellTitle, color, p == startPeriod)
                }
            }
            val sub = listOf(
                ex.room.takeIf { it.isNotBlank() }?.let { "考场 $it" },
                ex.seatNo.takeIf { it.isNotBlank() }?.let { "座位 $it" },
                ex.note.takeIf { it.isNotBlank() },
                ex.type.takeIf { it.isNotBlank() && it != "考试" }
            ).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
            details.add(
                WeekDetail(
                    title = "${ScheduleLogic.weekdayCn(st.toLocalDate())} ${st.toLocalTime().format(timeFmt)}-${en.toLocalTime().format(timeFmt)} · ${ex.courseName}（考试）",
                    subtitle = sub,
                    color = color,
                    sortMinute = dayIndex * 1440 + startMin
                )
            )
        }
        details.sortWith(compareBy({ it.sortMinute }, { it.title }))
        return WeekPlan(week, currentWeek, dates, periods, cells, details)
    }

    private fun parseMinutes(text: String): Int? {
        val parts = text.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return h * 60 + m
    }
}

/** 周课表桌面小组件：网格展示某一周的课程与考试，向下滑动可查看完整课程地点与考试详情，点击左右箭头切换周。 */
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
            val dark = WidgetTheme.isDark(appContext)
            val offset = weekOffset(appContext, widgetId)
            val plan = runCatching {
                val app = appContext as? Application
                val repo = app?.let { AppRepository.get(it) }
                repo?.let { WeekTimetableData.build(it.user.value, it.settings.value, offset) }
            }.getOrNull()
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
            val listIntent = Intent(appContext, WeekTimetableWidgetService::class.java).apply {
                putExtra(EXTRA_WIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.week_list, listIntent)
            views.setEmptyView(R.id.week_list, R.id.week_empty)
            views.setPendingIntentTemplate(R.id.week_list, open)
            if (plan == null) {
                views.setTextViewText(R.id.week_title, "周课表")
                views.setViewVisibility(R.id.week_today, View.GONE)
                views.setViewVisibility(R.id.week_days_header, View.GONE)
                views.setViewVisibility(R.id.week_list, View.GONE)
                views.setViewVisibility(R.id.week_empty, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.week_days_header, View.VISIBLE)
                views.setViewVisibility(R.id.week_list, View.VISIBLE)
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
                views.setViewVisibility(R.id.week_today, if (plan.week == plan.currentWeek) View.GONE else View.VISIBLE)
            }
            mgr.updateAppWidget(widgetId, views)
            mgr.notifyAppWidgetViewDataChanged(widgetId, R.id.week_list)
        }
    }
}

/** 周课表集合内容：上方为 12 节 × 7 天网格（含考试），下方为本周课程/考试详情，可上下滑动查看。 */
class WeekTimetableWidgetService : android.widget.RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val widgetId = intent.getIntExtra(
            WeekTimetableWidgetProvider.EXTRA_WIDGET_ID,
            intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        )
        return Factory(applicationContext, widgetId)
    }

    private data class WeekRow(val kind: Int, val period: Int, val detail: WeekDetail?)

    private class Factory(private val context: Context, private val widgetId: Int) : RemoteViewsFactory {
        private var dark = false
        private var plan: WeekPlan? = null
        private var rows: List<WeekRow> = emptyList()

        override fun onCreate() {}

        override fun onDataSetChanged() {
            try {
                dark = WidgetTheme.isDark(context)
                val app = context.applicationContext as? Application
                val repo = app?.let { AppRepository.get(it) }
                if (repo == null) {
                    plan = null
                    rows = emptyList()
                    return
                }
                val offset = if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    WeekTimetableWidgetProvider.weekOffset(context, widgetId)
                } else 0
                val built = WeekTimetableData.build(repo.user.value, repo.settings.value, offset)
                plan = built
                if (built == null) {
                    rows = emptyList()
                } else {
                    val gridRows = built.periods.map { WeekRow(0, it, null) }
                    val detailRows = built.details.map { WeekRow(1, 0, it) }
                    rows = gridRows + detailRows
                }
            } catch (_: Exception) {
                plan = null
                rows = emptyList()
            }
        }

        override fun onDestroy() {
            plan = null
            rows = emptyList()
        }

        override fun getCount(): Int = rows.size

        override fun getViewAt(position: Int): RemoteViews {
            val row = rows.getOrNull(position)
                ?: return RemoteViews(context.packageName, R.layout.widget_week_detail)
            return if (row.kind == 0) gridRow(row.period) else detailRow(row.detail)
        }

        private fun gridRow(period: Int): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_week_row)
            row.setOnClickFillInIntent(R.id.week_row_root, Intent())
            row.setTextViewText(R.id.week_period, period.toString())
            row.setTextColor(R.id.week_period, WidgetTheme.secondaryText(dark))
            val p = plan
            for (d in 1..7) {
                val cellId = CELL_IDS[d - 1]
                val cell = p?.cells?.get(d to period)
                if (cell != null) {
                    row.setTextViewText(cellId, if (cell.showText) cell.title else "")
                    row.setInt(cellId, "setBackgroundColor", cell.color)
                    row.setTextColor(cellId, 0xFFFFFFFF.toInt())
                } else {
                    row.setTextViewText(cellId, "")
                    row.setInt(cellId, "setBackgroundColor", 0x00000000)
                    row.setTextColor(cellId, 0xFFFFFFFF.toInt())
                }
            }
            return row
        }

        private fun detailRow(detail: WeekDetail?): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_week_detail)
            v.setOnClickFillInIntent(R.id.week_detail_root, Intent())
            v.setTextColor(R.id.week_detail_title, WidgetTheme.primaryText(dark))
            v.setTextColor(R.id.week_detail_subtitle, WidgetTheme.secondaryText(dark))
            if (detail != null) {
                v.setTextViewText(R.id.week_detail_title, detail.title)
                v.setTextViewText(R.id.week_detail_subtitle, detail.subtitle.ifBlank { " " })
                v.setInt(R.id.week_detail_color, "setBackgroundColor", detail.color)
            } else {
                v.setTextViewText(R.id.week_detail_title, "")
                v.setTextViewText(R.id.week_detail_subtitle, "")
                v.setInt(R.id.week_detail_color, "setBackgroundColor", 0x00000000)
            }
            return v
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 2
        override fun getItemId(position: Int): Long = position.toLong()
        override fun hasStableIds(): Boolean = false

        companion object {
            private val CELL_IDS = intArrayOf(
                R.id.week_cell_1, R.id.week_cell_2, R.id.week_cell_3, R.id.week_cell_4,
                R.id.week_cell_5, R.id.week_cell_6, R.id.week_cell_7
            )
        }
    }
}