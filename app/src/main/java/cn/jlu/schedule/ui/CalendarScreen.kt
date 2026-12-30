package cn.jlu.schedule.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Brush
import cn.jlu.schedule.data.PeriodTime
import java.time.Duration
import java.time.LocalTime
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.data.CourseSection
import cn.jlu.schedule.data.Meeting
import cn.jlu.schedule.data.ScheduleEvent
import cn.jlu.schedule.domain.CourseOccurrence
import cn.jlu.schedule.domain.ScheduleLogic
import java.time.LocalDate
import java.time.LocalDateTime

fun shareText(context: Context, title: String, text: String, mime: String = "text/plain") {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

@Composable
fun CalendarScreen(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sem = user.semesters.firstOrNull { it.id == user.currentSemesterId } ?: user.semesters.lastOrNull()
    if (sem == null) {
        NoSemesterCalendar(vm)
        return
    }
    var week by remember(sem.id) { mutableIntStateOf(ScheduleLogic.currentWeek(sem).coerceIn(1, sem.totalWeeks)) }
    var editorOpen by remember { mutableStateOf(false) }
    var editingCourse by remember { mutableStateOf<CourseSection?>(null) }
    var selected by remember { mutableStateOf<CourseOccurrence?>(null) }
    var eventEditorOpen by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<ScheduleEvent?>(null) }
    var selectedEvent by remember { mutableStateOf<ScheduleEvent?>(null) }
    var showSemesterDialog by remember { mutableStateOf(false) }
    val switchingSemester by vm.semesterSwitching.collectAsStateWithLifecycle()

    val courses = user.courses.filter { it.semesterId == sem.id }
    val weekOccurrences = remember(courses, sem, week) { ScheduleLogic.occurrences(courses, sem, week) }
    val today = LocalDate.now()
    val todayOcc = remember(courses, sem) { ScheduleLogic.todayOccurrences(courses, sem, today) }
    val dates = remember(sem, week) { ScheduleLogic.datesOfWeek(sem, week) }
    val upcomingExams = remember(user.exams) {
        val now = LocalDateTime.now()
        user.exams.filter { it.semesterId == sem.id }.mapNotNull { e ->
            val dt = ScheduleLogic.parseDateTime(e.startTime) ?: return@mapNotNull null
            if (dt.isAfter(now.minusHours(3))) Triple(e, dt, null) else null
        }.sortedBy { it.second }.take(4)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("日历", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${sem.name} · 切换学期",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { showSemesterDialog = true }
                )
            }
            IconButton(onClick = { editingCourse = null; editorOpen = true }) { Icon(Icons.Default.Add, contentDescription = "添加课程") }
            IconButton(onClick = { editingEvent = null; eventEditorOpen = true }) { Icon(Icons.Default.DateRange, contentDescription = "添加日程") }
        }

        if (showSemesterDialog) {
            TermPickerDialog(
                title = "切换学年学期",
                currentTerm = sem.id,
                busy = switchingSemester,
                confirmText = "切换并同步",
                onDismiss = { showSemesterDialog = false },
                onConfirm = { term ->
                    showSemesterDialog = false
                    vm.switchSemester(term)
                }
            )
        }

        // 今日课程
        SectionCard(title = "今日 · ${ScheduleLogic.formatDate(today)}") {
            if (todayOcc.isEmpty()) {
                Text("今天没有课，好好休息或去自习吧。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    todayOcc.forEach { occ ->
                        val start = ScheduleLogic.periodTime(settings.periodTimes, occ.meeting.startPeriod)?.start ?: ""
                        val end = ScheduleLogic.periodTime(settings.periodTimes, occ.meeting.endPeriod)?.end ?: ""
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tag(if (occ.meeting.cancelled) "停课" else "$start-$end",
                                if (occ.meeting.cancelled) Color(0xFF90A4AE) else MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(occ.course.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                                    textDecoration = if (occ.meeting.cancelled) TextDecoration.LineThrough else null)
                                val extra = listOfNotNull(
                                    occ.meeting.room.takeIf { it.isNotBlank() },
                                    "第${occ.meeting.startPeriod}-${occ.meeting.endPeriod}节",
                                    occ.meeting.note.takeIf { it.isNotBlank() }
                                ).joinToString(" · ")
                                Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 考试倒计时
        SectionCard(title = "考试倒计时") {
            if (upcomingExams.isEmpty()) {
                Text("暂无即将到来的考试", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    upcomingExams.forEach { (exam, dt, _) ->
                        val days = java.time.temporal.ChronoUnit.DAYS.between(today, dt.toLocalDate())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tag(if (days <= 0L) "今天" else "还有 ${days} 天", MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(exam.courseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text("${exam.startTime} · ${exam.room} · 座位 ${exam.seatNo.ifBlank { "待定" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 周切换
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (week > 1) week-- }) { Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "上一周") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("第 $week 周", style = MaterialTheme.typography.titleMedium)
                Text("${dates.first().monthValue}月${dates.first().dayOfMonth}日 - ${dates.last().monthValue}月${dates.last().dayOfMonth}日", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { week = ScheduleLogic.currentWeek(sem).coerceIn(1, sem.totalWeeks) }) { Text("本周") }
            IconButton(onClick = { if (week < sem.totalWeeks) week++ }) { Icon(Icons.Default.KeyboardArrowRight, contentDescription = "下一周") }
        }

// 周历（按真实时间比例排布：课程 + 当周考试）
        val now by produceState(initialValue = LocalDateTime.now()) {
            while (true) { delay(30_000); value = LocalDateTime.now() }
        }
        val weekEvents = remember(courses, sem, week, user.exams, user.events, settings.periodTimes, weekOccurrences, dates) {
            val list = ArrayList<CalEvent>()
            weekOccurrences.forEach { occ ->
                val s = eventDateTime(occ.date, occ.meeting.startPeriod, true, settings.periodTimes)
                val e = eventDateTime(occ.date, occ.meeting.endPeriod, false, settings.periodTimes)
                val idx = courses.indexOfFirst { it.id == occ.course.id }.coerceAtLeast(0)
                list.add(CalEvent(
                    key = "c-${occ.course.id}-${occ.date}-${occ.meeting.startPeriod}",
                    title = occ.course.name,
                    subtitle = listOfNotNull(
                        occ.meeting.room.takeIf { it.isNotBlank() },
                        if (occ.meeting.cancelled) "停课" else occ.meeting.note.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    start = s, end = if (e.isAfter(s)) e else s.plusMinutes(45),
                    isExam = false, color = CoursePalette[idx % CoursePalette.size], occ = occ,
                    cancelled = occ.meeting.cancelled, note = occ.meeting.note
                ))
            }
            val firstDate = dates.first()
            val lastDate = dates.last()
            user.exams.filter { it.semesterId == sem.id }.forEach { ex ->
                val s = ScheduleLogic.parseDateTime(ex.startTime) ?: return@forEach
                if (s.toLocalDate() < firstDate || s.toLocalDate() > lastDate) return@forEach
                val parsedEnd = ScheduleLogic.parseDateTime(ex.endTime)
                val e = if (parsedEnd != null && parsedEnd.isAfter(s)) parsedEnd else s.plusHours(2)
                val sub = listOf("考试", ex.room, if (ex.seatNo.isNotBlank()) "座${ex.seatNo}" else "").filter { it.isNotBlank() }.joinToString(" · ")
                list.add(CalEvent(
                    key = "e-${ex.id}", title = ex.courseName, subtitle = sub,
                    start = s, end = e, isExam = true, color = ExamColor, occ = null,
                    cancelled = false, note = ex.note
                ))
            }
            // 自定义日程：按指定日期与起止时间显示，样式与考试块一致
            user.events.filter { it.semesterId.isBlank() || it.semesterId == sem.id }.forEach { ev ->
                val d = runCatching { LocalDate.parse(ev.date) }.getOrNull() ?: return@forEach
                if (d < firstDate || d > lastDate) return@forEach
                val st = runCatching { LocalTime.parse(ev.startTime) }.getOrNull() ?: return@forEach
                val en0 = runCatching { LocalTime.parse(ev.endTime) }.getOrNull()
                val en = if (en0 != null && en0.isAfter(st)) en0 else st.plusMinutes(45)
                val sub = listOf(
                    ev.location.takeIf { it.isNotBlank() },
                    ev.note.takeIf { it.isNotBlank() }
                ).filterNotNull().joinToString(" · ")
                list.add(CalEvent(
                    key = "ev-${ev.id}", title = ev.title, subtitle = sub,
                    start = LocalDateTime.of(d, st), end = LocalDateTime.of(d, en),
                    isExam = true, color = EventColor, occ = null,
                    cancelled = false, note = ev.note, event = ev
                ))
            }
            list
        }
        // 时间轴：顶 08:00、底 21:30（吉林大学作息末节结束），仅在课程/考试起止时刻处分段
        val minuteScale = 40.dp / 60f
        val axisStart = 8 * 60
        val axisEnd = 21 * 60 + 30
        val boundaries = remember(weekEvents) {
            val set = sortedSetOf(axisStart, axisEnd)
            weekEvents.forEach {
                set.add((it.start.hour * 60 + it.start.minute).coerceIn(axisStart, axisEnd))
                set.add((it.end.hour * 60 + it.end.minute).coerceIn(axisStart, axisEnd))
            }
            set.toList()
        }
        val totalMinutes = (axisEnd - axisStart).coerceAtLeast(60)
        val totalHeight = minuteScale * totalMinutes.toFloat()
        SectionCard(title = "周历 · 第 $week 周") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(36.dp))
                dates.forEach { d ->
                    val isToday = d == today
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(ScheduleLogic.weekdayCn(d), style = MaterialTheme.typography.labelSmall, color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(
                            Modifier.background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(50)).padding(horizontal = 5.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(d.dayOfMonth.toString(), style = MaterialTheme.typography.labelSmall, color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.width(40.dp).height(totalHeight)) {
                    boundaries.forEachIndexed { i, minute ->
                        val y = minuteScale * (minute - axisStart).toFloat()
                        val labelY = if (i == boundaries.lastIndex) (y - 11.dp).coerceAtLeast(0.dp) else y
                        Text(
                            formatMinuteOfDay(minute),
                            style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, lineHeight = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.offset(y = labelY)
                        )
                    }
                }
                dates.forEach { d ->
                    val axisStartDt = LocalDateTime.of(d, LocalTime.of(8, 0))
                    val axisEndDt = LocalDateTime.of(d, LocalTime.of(21, 30))
                    val dayEvents = weekEvents.filter {
                        it.start.toLocalDate() == d && it.end.isAfter(axisStartDt) && it.start.isBefore(axisEndDt)
                    }
                    val lanes = layoutLanes(dayEvents)
                    BoxWithConstraints(
                        Modifier.weight(1f).height(totalHeight)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                    ) {
                        val colWidth = maxWidth
                        // 只在课程/考试的起止时间处画横线
                        boundaries.forEachIndexed { i, minute ->
                            if (i in 1 until boundaries.lastIndex) {
                                val y = minuteScale * (minute - axisStart).toFloat()
                                Box(
                                    Modifier.offset(y = y).fillMaxWidth().height(0.5.dp)
                                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f))
                                )
                            }
                        }
                        dayEvents.forEach { ev ->
                            val laneInfo = lanes[ev.key] ?: (0 to 1)
                            val lane = laneInfo.first
                            val laneCount = laneInfo.second
                            val visStart = if (ev.start.isBefore(axisStartDt)) axisStartDt else ev.start
                            val visEnd = if (ev.end.isAfter(axisEndDt)) axisEndDt else ev.end
                            val startMin = ((visStart.hour * 60 + visStart.minute) - axisStart).coerceIn(0, axisEnd - axisStart)
                            val durMin = Duration.between(visStart, visEnd).toMinutes().coerceAtLeast(1)
                            val top = minuteScale * startMin.toFloat()
                            val blockH = (minuteScale * durMin.toFloat()).coerceAtMost((totalHeight - top).coerceAtLeast(20.dp))
                            val laneW = colWidth / laneCount.toFloat()
                            val shape = RoundedCornerShape(6.dp)
                            val isDone = !ev.end.isAfter(now)
                            val isOngoing = !ev.isExam && !ev.start.isAfter(now) && ev.end.isAfter(now)
                            val fraction = if (isOngoing) {
                                val total = Duration.between(ev.start, ev.end).toMillis().coerceAtLeast(1)
                                (Duration.between(ev.start, now).toMillis().toFloat() / total).coerceIn(0f, 1f)
                            } else 0f
                            val bg = when {
                                ev.cancelled -> Modifier.background(Color(0xFF90A4AE).copy(alpha = 0.14f), shape)
                                    .border(1.dp, Color(0xFF90A4AE), shape)
                                isDone -> Modifier.background(ev.color.copy(alpha = 0.16f), shape)
                                    .border(1.dp, ev.color.copy(alpha = 0.45f), shape)
                                ev.isExam || ev.start.isAfter(now) -> Modifier.background(ev.color, shape)
                                else -> {
                                    // 上课中：已过时间部分从上方开始变为浅色（上方先空、下方后空），
                                    // 刚上课时全实，临近下课时几乎全空
                                    val empty = fraction.coerceIn(0f, 1f)
                                    val light = ev.color.copy(alpha = 0.16f)
                                    val stops = when {
                                        empty <= 0.001f -> arrayOf(0f to ev.color, 1f to ev.color)
                                        empty >= 0.999f -> arrayOf(0f to light, 1f to light)
                                        else -> arrayOf(
                                            0f to light,
                                            empty to light,
                                            (empty + 0.001f).coerceAtMost(0.999f) to ev.color,
                                            1f to ev.color
                                        )
                                    }
                                    Modifier.background(Brush.verticalGradient(*stops), shape)
                                        .border(1.dp, ev.color.copy(alpha = 0.55f), shape)
                                }
                            }
                            val onColor = !ev.cancelled && !isDone &&
                                (ev.isExam || ev.start.isAfter(now) || (isOngoing && fraction < 0.12f))
                            Column(
                                Modifier
                                    .offset(x = laneW * lane.toFloat(), y = top)
                                    .width(laneW - 1.dp)
                                    .height(blockH)
                                    .then(bg)
                                    .clickable(enabled = ev.occ != null || ev.event != null) {
                                        ev.occ?.let { selected = it }
                                        ev.event?.let { selectedEvent = it }
                                    }
                                    .padding(horizontal = 2.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    ev.title, style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, lineHeight = 11.sp,
                                    color = when {
                                        ev.cancelled -> Color(0xFF78909C)
                                        onColor -> Color.White
                                        else -> ev.color.copy(alpha = 0.95f)
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = if (ev.cancelled) TextDecoration.LineThrough else null,
                                    maxLines = if (blockH > 44.dp) 2 else 1, overflow = TextOverflow.Ellipsis
                                )
                                if (blockH > 30.dp) {
                                    Text(
                                        ev.subtitle, style = MaterialTheme.typography.labelSmall, fontSize = 8.sp, lineHeight = 9.sp,
                                        color = when {
                                            ev.cancelled -> Color(0xFF90A4AE)
                                            onColor -> Color.White.copy(alpha = 0.92f)
                                            else -> ev.color.copy(alpha = 0.85f)
                                        },
                                        maxLines = 3, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (editorOpen) {
        CourseEditorDialog(
            initial = editingCourse,
            onDismiss = { editorOpen = false },
            onSave = { edited ->
                vm.saveCourse(editingCourse, edited)
                editorOpen = false
            },
            onDelete = editingCourse?.let { course ->
                {
                    vm.deleteCourse(course.id)
                    editorOpen = false
                }
            }
        )
    }

    if (eventEditorOpen) {
        EventEditorDialog(
            initial = editingEvent,
            defaultDate = today,
            onDismiss = { eventEditorOpen = false },
            onSave = { title, date, start, end, location, note ->
                vm.saveEvent(editingEvent, title, date, start, end, location, note)
                eventEditorOpen = false
            },
            onDelete = editingEvent?.let { ev ->
                {
                    vm.deleteEvent(ev.id)
                    eventEditorOpen = false
                }
            }
        )
    }

    selectedEvent?.let { ev ->
        AlertDialog(
            onDismissRequest = { selectedEvent = null },
            title = { Text(ev.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoRow("日期", ev.date)
                    InfoRow("时间", "${ev.startTime}-${ev.endTime}")
                    if (ev.location.isNotBlank()) InfoRow("地点", ev.location)
                    if (ev.note.isNotBlank()) InfoRow("备注", ev.note)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editingEvent = ev
                    eventEditorOpen = true
                    selectedEvent = null
                }) { Text("编辑") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        vm.deleteEvent(ev.id)
                        selectedEvent = null
                    }) { Text("删除") }
                    TextButton(onClick = { selectedEvent = null }) { Text("关闭") }
                }
            }
        )
    }

    selected?.let { occ ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(occ.course.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoRow("教师", occ.meeting.teacher.ifBlank { occ.course.teacher }.ifBlank { "—" })
                    InfoRow("地点", occ.meeting.room.ifBlank { "—" })
                    InfoRow("时间", "${ScheduleLogic.weekdayCn(occ.date)} 第${occ.meeting.startPeriod}-${occ.meeting.endPeriod}节")
                    InfoRow("周次", occ.meeting.weeksRaw)
                    InfoRow("性质", occ.course.nature)
                    if (occ.course.credits > 0) InfoRow("学分", occ.course.credits.toString())
                    if (occ.meeting.cancelled) InfoRow("状态", "停课")
                    if (occ.meeting.note.isNotBlank()) InfoRow("调整", occ.meeting.note)
                    if (occ.course.note.isNotBlank()) InfoRow("备注", occ.course.note)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editingCourse = occ.course
                    editorOpen = true
                    selected = null
                }) { Text("编辑课程") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        vm.deleteCourse(occ.course.id)
                        selected = null
                    }) { Text("删除") }
                    TextButton(onClick = { selected = null }) { Text("关闭") }
                }
            }
        )
    }
}

/** 未同步学期时仍可查看与管理自定义日程。 */
@Composable
private fun NoSemesterCalendar(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    var eventEditorOpen by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<ScheduleEvent?>(null) }
    var selectedEvent by remember { mutableStateOf<ScheduleEvent?>(null) }
    val events = remember(user.events) { user.events.sortedWith(compareBy({ it.date }, { it.startTime })) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("日历", style = MaterialTheme.typography.headlineSmall)
                Text("登录后同步课表，也可先添加日程", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { editingEvent = null; eventEditorOpen = true }) { Icon(Icons.Default.DateRange, contentDescription = "添加日程") }
        }
        Spacer(Modifier.height(10.dp))
        SectionCard(title = "我的日程") {
            if (events.isEmpty()) {
                Text("暂无日程，点击右上角添加", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    events.forEach { ev ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selectedEvent = ev },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Tag(ev.date, MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ev.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                val sub = listOfNotNull(
                                    "${ev.startTime}-${ev.endTime}",
                                    ev.location.takeIf { it.isNotBlank() },
                                    ev.note.takeIf { it.isNotBlank() }
                                ).joinToString(" · ")
                                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (eventEditorOpen) {
        EventEditorDialog(
            initial = editingEvent,
            defaultDate = today,
            onDismiss = { eventEditorOpen = false },
            onSave = { title, date, start, end, location, note ->
                vm.saveEvent(editingEvent, title, date, start, end, location, note)
                eventEditorOpen = false
            },
            onDelete = editingEvent?.let { ev ->
                {
                    vm.deleteEvent(ev.id)
                    eventEditorOpen = false
                }
            }
        )
    }
    selectedEvent?.let { ev ->
        AlertDialog(
            onDismissRequest = { selectedEvent = null },
            title = { Text(ev.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoRow("日期", ev.date)
                    InfoRow("时间", "${ev.startTime}-${ev.endTime}")
                    if (ev.location.isNotBlank()) InfoRow("地点", ev.location)
                    if (ev.note.isNotBlank()) InfoRow("备注", ev.note)
                }
            },
            confirmButton = {
                TextButton(onClick = { editingEvent = ev; eventEditorOpen = true; selectedEvent = null }) { Text("编辑") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.deleteEvent(ev.id); selectedEvent = null }) { Text("删除") }
                    TextButton(onClick = { selectedEvent = null }) { Text("关闭") }
                }
            }
        )
    }
}

private val ExamColor = Color(0xFFD84315)
private val EventColor = Color(0xFF00796B)

private data class CalEvent(
    val key: String,
    val title: String,
    val subtitle: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val isExam: Boolean,
    val color: Color,
    val occ: CourseOccurrence?,
    val cancelled: Boolean = false,
    val note: String = "",
    val event: ScheduleEvent? = null
)

private fun formatMinuteOfDay(minute: Int): String {
    val m = minute.coerceIn(0, 24 * 60)
    return "%02d:%02d".format(m / 60, m % 60)
}

private fun eventDateTime(date: LocalDate, period: Int, isStart: Boolean, times: List<PeriodTime>): LocalDateTime {
    val pt = times.firstOrNull { it.index == period }
    val raw = if (isStart) pt?.start else pt?.end
    val time = runCatching { raw?.let { LocalTime.parse(it) } }.getOrNull()
        ?: LocalTime.of(8, 0).plusMinutes(((period - 1).coerceAtLeast(0) * 50).toLong())
    return LocalDateTime.of(date, time)
}

/** 同一天内时间重叠的日程按「并排分列」分配宽度（不重叠则占满整列），返回 key -> (列序号, 列数)。 */
private fun layoutLanes(events: List<CalEvent>): Map<String, Pair<Int, Int>> {
    val result = HashMap<String, Pair<Int, Int>>()
    if (events.isEmpty()) return result
    val sorted = events.sortedBy { it.start }
    var cluster = ArrayList<CalEvent>()
    var clusterEnd: LocalDateTime? = null
    fun flush() {
        if (cluster.isEmpty()) return
        val laneEnds = ArrayList<LocalDateTime>()
        val laneOf = HashMap<String, Int>()
        cluster.sortedBy { it.start }.forEach { ev ->
            val idx = laneEnds.indexOfFirst { !it.isAfter(ev.start) }
            if (idx >= 0) {
                laneEnds[idx] = ev.end
                laneOf[ev.key] = idx
            } else {
                laneEnds.add(ev.end)
                laneOf[ev.key] = laneEnds.size - 1
            }
        }
        val lanes = laneEnds.size.coerceAtLeast(1)
        cluster.forEach { result[it.key] = (laneOf[it.key] ?: 0) to lanes }
        cluster = ArrayList()
        clusterEnd = null
    }
    sorted.forEach { ev ->
        val ce = clusterEnd
        if (ce != null && ev.start.isBefore(ce)) {
            cluster.add(ev)
            if (ev.end.isAfter(ce)) clusterEnd = ev.end
        } else {
            flush()
            cluster.add(ev)
            clusterEnd = ev.end
        }
    }
    flush()
    return result
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.background(color, RoundedCornerShape(2.dp)).width(9.dp).height(9.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun AddCourseDialog(onDismiss: () -> Unit, onConfirm: (String, String, String, Int, Int, Int, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var day by remember { mutableIntStateOf(1) }
    var start by remember { mutableStateOf("1") }
    var end by remember { mutableStateOf("2") }
    var weeks by remember { mutableStateOf("1-18周") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动添加课程") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("课程名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(teacher, { teacher = it }, label = { Text("教师") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(room, { room = it }, label = { Text("地点") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..7).forEach { d ->
                        FilterChip(selected = day == d, onClick = { day = d }, label = { Text(ScheduleLogic.weekdayCn(LocalDate.of(2026, 9, 6 + d))) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { start = it.filter { c -> c.isDigit() } }, label = { Text("起始节") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(end, { end = it.filter { c -> c.isDigit() } }, label = { Text("结束节") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(weeks, { weeks = it }, label = { Text("周次（如 1-16周、1-16周(单)）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val s = start.toIntOrNull() ?: 1
                    val e = end.toIntOrNull() ?: s
                    onConfirm(name, teacher, room, day, minOf(s, e), maxOf(s, e), weeks)
                },
                enabled = name.isNotBlank()
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private data class MeetingDraft(
    val weeksRaw: String,
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val room: String,
    val teacher: String,
    val note: String,
    val cancelled: Boolean
)

private val WeekdayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 课程编辑器：可新增/修改课程名、教师、备注，并逐时段编辑周次、星期、起止节、地点、教师、备注或新增时间段。 */
@Composable
private fun CourseEditorDialog(
    initial: CourseSection?,
    onDismiss: () -> Unit,
    onSave: (CourseSection) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val key = initial?.id ?: "new"
    var name by remember(key) { mutableStateOf(initial?.name ?: "") }
    var teacher by remember(key) { mutableStateOf(initial?.teacher ?: "") }
    var note by remember(key) { mutableStateOf(initial?.note ?: "") }
    val meetings = remember(key) {
        mutableStateListOf<MeetingDraft>().apply {
            val src = initial?.meetings.orEmpty()
            if (src.isEmpty()) {
                add(MeetingDraft("1-18周", 1, 1, 2, "", "", "", false))
            } else {
                src.forEach {
                    add(MeetingDraft(it.weeksRaw, it.weekday, it.startPeriod, it.endPeriod, it.room, it.teacher, it.note, it.cancelled))
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加课程" else "编辑课程") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(name, { if (it.length <= 40) name = it }, label = { Text("课程名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(teacher, { teacher = it }, label = { Text("默认教师") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("课程备注") }, modifier = Modifier.fillMaxWidth())
                meetings.forEachIndexed { index, m ->
                    Column(
                        Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("时间段 ${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            if (meetings.size > 1) {
                                TextButton(onClick = { meetings.removeAt(index) }) { Text("删除此时间段") }
                            }
                        }
                        OutlinedTextField(
                            m.weeksRaw,
                            { meetings[index] = m.copy(weeksRaw = it) },
                            label = { Text("周次（如 1-16周、1-16周(单)）") },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..7).forEach { d ->
                                FilterChip(
                                    selected = m.weekday == d,
                                    onClick = { meetings[index] = m.copy(weekday = d) },
                                    label = { Text(WeekdayNames[d - 1]) }
                                )
                            }
                        }
                        Text("起始节", style = MaterialTheme.typography.labelSmall)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..12).forEach { p ->
                                FilterChip(
                                    selected = m.startPeriod == p,
                                    onClick = {
                                        meetings[index] = m.copy(startPeriod = p, endPeriod = m.endPeriod.coerceAtLeast(p))
                                    },
                                    label = { Text("$p") }
                                )
                            }
                        }
                        Text("结束节", style = MaterialTheme.typography.labelSmall)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (m.startPeriod..12).forEach { p ->
                                FilterChip(
                                    selected = m.endPeriod == p,
                                    onClick = { meetings[index] = m.copy(endPeriod = p) },
                                    label = { Text("$p") }
                                )
                            }
                        }
                        OutlinedTextField(
                            m.room, { meetings[index] = m.copy(room = it) },
                            label = { Text("地点") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            m.teacher, { meetings[index] = m.copy(teacher = it) },
                            label = { Text("该时段教师（可留空）") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            m.note, { meetings[index] = m.copy(note = it) },
                            label = { Text("时段备注（如调课说明）") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        val last = meetings.lastOrNull()
                        meetings.add(MeetingDraft("1-18周", last?.weekday ?: 1, 1, 2, last?.room.orEmpty(), "", "", false))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("＋ 新增时间段") }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val list = meetings.mapNotNull { m ->
                        val s = m.startPeriod.coerceIn(1, 12)
                        val e = m.endPeriod.coerceIn(1, 12)
                        Meeting(
                            weeksRaw = m.weeksRaw.trim().ifBlank { "1-18周" },
                            weekday = m.weekday.coerceIn(1, 7),
                            startPeriod = minOf(s, e),
                            endPeriod = maxOf(s, e),
                            room = m.room.trim(),
                            teacher = m.teacher.trim(),
                            note = m.note.trim(),
                            cancelled = m.cancelled
                        )
                    }
                    val base = initial ?: CourseSection(id = "", semesterId = "", courseCode = "", name = "")
                    onSave(base.copy(name = name.trim(), teacher = teacher.trim(), note = note.trim(), meetings = list))
                },
                enabled = name.isNotBlank() && meetings.isNotEmpty()
            ) { Text(if (initial == null) "添加" else "保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

/** 日程编辑器：标题、日期、起止时间、地点、备注。 */
@Composable
private fun EventEditorDialog(
    initial: ScheduleEvent?,
    defaultDate: LocalDate,
    onDismiss: () -> Unit,
    onSave: (title: String, date: String, start: String, end: String, location: String, note: String) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val key = initial?.id ?: "new-${defaultDate}"
    var title by remember(key) { mutableStateOf(initial?.title ?: "") }
    var date by remember(key) { mutableStateOf(initial?.date ?: defaultDate.toString()) }
    var start by remember(key) { mutableStateOf(initial?.startTime ?: "08:00") }
    var end by remember(key) { mutableStateOf(initial?.endTime ?: "09:00") }
    var location by remember(key) { mutableStateOf(initial?.location ?: "") }
    var note by remember(key) { mutableStateOf(initial?.note ?: "") }
    val parsedDate = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
    val parsedStart = runCatching { LocalTime.parse(start.trim()) }.getOrNull()
    val parsedEnd = runCatching { LocalTime.parse(end.trim()) }.getOrNull()
    val valid = title.isNotBlank() && parsedDate != null && parsedStart != null && parsedEnd != null && parsedEnd.isAfter(parsedStart)

    fun pickDate() {
        val base = parsedDate ?: LocalDate.now()
        DatePickerDialog(
            context,
            { _, y, m, d -> date = LocalDate.of(y, m + 1, d).toString() },
            base.year, base.monthValue - 1, base.dayOfMonth
        ).show()
    }

    fun pickTime(current: String, onPicked: (LocalTime) -> Unit) {
        val base = runCatching { LocalTime.parse(current.trim()) }.getOrNull() ?: LocalTime.of(8, 0)
        TimePickerDialog(
            context,
            { _, h, minute -> onPicked(LocalTime.of(h, minute)) },
            base.hour, base.minute, true
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加日程" else "编辑日程") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(title, { if (it.length <= 40) title = it }, label = { Text("日程名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { pickDate() }, modifier = Modifier.fillMaxWidth()) {
                    Text("日期：$date")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            pickTime(start) { t ->
                                start = "%02d:%02d".format(t.hour, t.minute)
                                val curEnd = runCatching { LocalTime.parse(end.trim()) }.getOrNull()
                                if (curEnd == null || !curEnd.isAfter(t)) {
                                    val nextEnd = t.plusMinutes(45)
                                    end = "%02d:%02d".format(nextEnd.hour, nextEnd.minute)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("开始 $start") }
                    OutlinedButton(
                        onClick = { pickTime(end) { t -> end = "%02d:%02d".format(t.hour, t.minute) } },
                        modifier = Modifier.weight(1f)
                    ) { Text("结束 $end") }
                }
                OutlinedTextField(location, { location = it }, label = { Text("地点") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("备注") }, modifier = Modifier.fillMaxWidth())
                if (!valid) {
                    Text(
                        "请填写名称，且结束时间需晚于开始时间",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim(), date.trim(), start.trim(), end.trim(), location.trim(), note.trim()) },
                enabled = valid
            ) { Text(if (initial == null) "添加" else "保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}