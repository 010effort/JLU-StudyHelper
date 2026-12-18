package cn.jlu.schedule.domain

import cn.jlu.schedule.data.CourseSection
import cn.jlu.schedule.data.Exam
import cn.jlu.schedule.data.Meeting
import cn.jlu.schedule.data.PeriodTime
import cn.jlu.schedule.data.Semester
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class CourseOccurrence(
    val course: CourseSection,
    val meeting: Meeting,
    val date: LocalDate,
    val week: Int
)

object ScheduleLogic {

    fun parseStartMonday(sem: Semester): LocalDate =
        runCatching { LocalDate.parse(sem.startMonday) }.getOrDefault(LocalDate.of(2026, 9, 7))

    fun currentWeek(sem: Semester, today: LocalDate = LocalDate.now()): Int {
        val start = parseStartMonday(sem)
        val diff = ChronoUnit.DAYS.between(start, today)
        return Math.floorDiv(diff.toInt(), 7) + 1
    }

    fun mondayOfWeek(sem: Semester, week: Int): LocalDate =
        parseStartMonday(sem).plusDays(((week - 1) * 7).toLong())

    fun datesOfWeek(sem: Semester, week: Int): List<LocalDate> {
        val monday = mondayOfWeek(sem, week)
        return (0..6).map { monday.plusDays(it.toLong()) }
    }

    fun occurrences(courses: List<CourseSection>, sem: Semester, week: Int): List<CourseOccurrence> {
        val monday = mondayOfWeek(sem, week)
        val result = ArrayList<CourseOccurrence>()
        courses.forEach { course ->
            course.meetings.forEach { m ->
                val weeks = WeekPattern.parse(m.weeksRaw, sem.totalWeeks)
                if (week in weeks) {
                    val date = monday.plusDays((m.weekday - 1).toLong())
                    result.add(CourseOccurrence(course, m, date, week))
                }
            }
        }
        return result
    }

    fun todayOccurrences(courses: List<CourseSection>, sem: Semester, today: LocalDate = LocalDate.now()): List<CourseOccurrence> {
        val week = currentWeek(sem, today)
        if (week < 1 || week > sem.totalWeeks) return emptyList()
        return occurrences(courses, sem, week).filter { it.date == today }.sortedBy { it.meeting.startPeriod }
    }

    fun formatDate(date: LocalDate): String =
        "${date.monthValue}月${date.dayOfMonth}日 ${weekdayCn(date)}"

    fun weekdayCn(date: LocalDate): String = when (date.dayOfWeek.value) {
        1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"; 5 -> "周五"; 6 -> "周六"; else -> "周日"
    }

    fun periodTime(periodTimes: List<PeriodTime>, period: Int): PeriodTime? =
        periodTimes.firstOrNull { it.index == period }

    fun parseDateTime(text: String): LocalDateTime? {
        val t = text.trim().replace('/', '-')
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd"
        )
        for (p in patterns) {
            runCatching { return LocalDateTime.parse(t, DateTimeFormatter.ofPattern(p)) }
            if (p == "yyyy-MM-dd") runCatching { return LocalDate.parse(t).atStartOfDay() }
        }
        // 2026年12月22日 09:00
        val m = Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日\\s*(\\d{1,2})[:：](\\d{2})").find(t)
        if (m != null) {
            val (y, mo, d, h, mi) = m.destructured
            return runCatching {
                LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt())
            }.getOrNull()
        }
        return null
    }
}

object WeekPattern {
    private val rangeRegex = Regex("(\\d{1,2})\\s*[-~—至]\\s*(\\d{1,2})")
    private val numRegex = Regex("\\d{1,2}")

    fun parse(raw: String, totalWeeks: Int = 18): Set<Int> {
        if (raw.isBlank()) return emptySet()
        var text = raw.replace("第", "").replace("周", "").replace("，", ",").replace(" ", "")
        val oddOnly = text.contains("单")
        val evenOnly = text.contains("双")
        text = text.replace("单", "").replace("双", "").replace("(", "").replace(")", "").replace("（", "").replace("）", "")

        val result = sortedSetOf<Int>()
        rangeRegex.findAll(text).forEach { m ->
            val a = m.groupValues[1].toIntOrNull() ?: return@forEach
            val b = m.groupValues[2].toIntOrNull() ?: return@forEach
            for (i in minOf(a, b)..maxOf(a, b)) if (i in 1..totalWeeks) result.add(i)
        }
        val leftover = rangeRegex.replace(text, ",")
        numRegex.findAll(leftover).forEach { m ->
            val n = m.value.toIntOrNull() ?: return@forEach
            if (n in 1..totalWeeks) result.add(n)
        }
        if (result.isEmpty()) {
            // “单周/双周” alone means whole semester
            if (oddOnly || evenOnly) return (1..totalWeeks).filter { if (oddOnly) it % 2 == 1 else it % 2 == 0 }.toSet()
            return emptySet()
        }
        return result.filter { w ->
            when {
                oddOnly -> w % 2 == 1
                evenOnly -> w % 2 == 0
                else -> true
            }
        }.toSet()
    }
}

object IcsBuilder {
    private val dtf = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\n", "\\n")

    fun build(
        courses: List<CourseSection>,
        sem: Semester,
        periodTimes: List<PeriodTime>,
        exams: List<Exam>
    ): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCALENDAR\r\n")
        sb.append("VERSION:2.0\r\n")
        sb.append("PRODID:-//JLU Schedule//CN\r\n")
        sb.append("CALSCALE:GREGORIAN\r\n")
        sb.append("X-WR-CALNAME:").append(esc(sem.name)).append("\r\n")
        sb.append("X-WR-TIMEZONE:Asia/Shanghai\r\n")

        val stamp = LocalDateTime.now().format(dtf)
        courses.forEach { c ->
            c.meetings.forEach { m ->
                if (m.cancelled) return@forEach
                val weeks = WeekPattern.parse(m.weeksRaw, sem.totalWeeks)
                val startTime = ScheduleLogic.periodTime(periodTimes, m.startPeriod)?.start ?: "08:00"
                val endTime = ScheduleLogic.periodTime(periodTimes, m.endPeriod)?.end ?: "09:40"
                weeks.sorted().forEach { w ->
                    val date = ScheduleLogic.mondayOfWeek(sem, w).plusDays((m.weekday - 1).toLong())
                    val start = LocalDateTime.of(date, java.time.LocalTime.parse(startTime))
                    val end = LocalDateTime.of(date, java.time.LocalTime.parse(endTime))
                    sb.append("BEGIN:VEVENT\r\n")
                    sb.append("UID:").append(c.id).append('-').append(m.weekday).append('-').append(m.startPeriod).append('-').append(w).append("@jlu.schedule\r\n")
                    sb.append("DTSTAMP:").append(stamp).append("\r\n")
                    sb.append("DTSTART;TZID=Asia/Shanghai:").append(start.format(dtf)).append("\r\n")
                    sb.append("DTEND;TZID=Asia/Shanghai:").append(end.format(dtf)).append("\r\n")
                    sb.append("SUMMARY:").append(esc(c.name)).append("\r\n")
                    if (m.room.isNotBlank()) sb.append("LOCATION:").append(esc(m.room)).append("\r\n")
                    val desc = buildString {
                        append(c.name)
                        if (c.teacher.isNotBlank()) append(" / ").append(c.teacher)
                        if (c.nature.isNotBlank()) append(" / ").append(c.nature)
                        if (m.weeksRaw.isNotBlank()) append(" / ").append(m.weeksRaw)
                        append(" / 第").append(m.startPeriod).append('-').append(m.endPeriod).append("节")
                        if (m.note.isNotBlank()) append(" / ").append(m.note)
                        if (c.note.isNotBlank()) append(" / ").append(c.note)
                    }
                    sb.append("DESCRIPTION:").append(esc(desc)).append("\r\n")
                    sb.append("BEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT15M\r\nDESCRIPTION:").append(esc(c.name)).append(" 即将上课\r\nEND:VALARM\r\n")
                    sb.append("END:VEVENT\r\n")
                }
            }
        }

        exams.forEach { e ->
            val s = ScheduleLogic.parseDateTime(e.startTime) ?: return@forEach
            val en = ScheduleLogic.parseDateTime(e.endTime)?.let { if (it.isBefore(s)) s.plusHours(2) else it } ?: s.plusHours(2)
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:").append(e.id).append("@jlu.exam\r\n")
            sb.append("DTSTAMP:").append(stamp).append("\r\n")
            sb.append("DTSTART;TZID=Asia/Shanghai:").append(s.format(dtf)).append("\r\n")
            sb.append("DTEND;TZID=Asia/Shanghai:").append(en.format(dtf)).append("\r\n")
            sb.append("SUMMARY:").append(esc("[考试] ${e.courseName}")).append("\r\n")
            if (e.room.isNotBlank()) sb.append("LOCATION:").append(esc(e.room)).append("\r\n")
            val desc = "考试类型：${e.type}；座位号：${e.seatNo.ifBlank { "待定" }}；${e.note}"
            sb.append("DESCRIPTION:").append(esc(desc)).append("\r\n")
            sb.append("BEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT60M\r\nDESCRIPTION:").append(esc(e.courseName)).append(" 即将开考\r\nEND:VALARM\r\n")
            sb.append("END:VEVENT\r\n")
        }

        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }
}