package cn.jlu.schedule.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 课表调停课合并（对齐 SuperJLU-atlas/jlu_toolkit/adjust.py）。
 *
 * 教务课表 cxxszhxqkb 不包含调课结果：被调走的那周仍留在原 SKZC 里，所以必须合并
 * wdkb 的调课接口 /jwapp/sys/wdkb/modules/xskcb/xsdkkc.do（datas.xsdkkc.rows）：
 *  - SKXQ/KSJC/JSJC/ZCMC + SKZC      调整前 星期/起节/止节/周次
 *  - XSKXQ/XKSJC/XJSJC/XZCMC + XSKZC 调整后 星期/起节/止节/周次
 *  - XJASMC 新教室、XSKJS 新教师、TKLXDM_DISPLAY 类型、SQSJ 申请时间
 * 规则：有「调整前」就从原课对应周次中扣除；有「调整后」就按新时间/教室补一条；
 *      只有调整前=停课（保留灰色条目），只有调整后=补课，时间不变只改教室=换教室。
 */
object ScheduleAdjust {

    data class Slot(val weekday: Int, val start: Int, val end: Int, val weeks: List<Int>)

    data class Adjustment(
        val name: String,
        val jxbid: String = "",
        val kind: String,
        val old: Slot?,
        val new: Slot?,
        val newLocation: String = "",
        val newTeacher: String = "",
        val appliedAt: String = ""
    )

    private fun JsonObject.s(vararg keys: String): String {
        for (k in keys) {
            val v = this[k]
            if (v is JsonPrimitive) {
                val t = v.contentOrNull
                if (!t.isNullOrBlank() && t != "null") {
                    return if (t.endsWith(".0") && t.dropLast(2).toDoubleOrNull() != null) t.dropLast(2) else t.trim()
                }
            }
        }
        return ""
    }

    private fun JsonObject.i(vararg keys: String): Int =
        s(*keys).toDoubleOrNull()?.toInt() ?: 0

    fun parseWeeksText(text: String): List<Int> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        if (Regex("[01]{4,}").matches(t)) {
            return t.mapIndexedNotNull { idx, c -> if (c == '1') idx + 1 else null }
        }
        var s = t.replace("第", "").replace("（", "(").replace("）", ")")
            .replace("，", ",").replace("、", ",").replace("周", "")
        val odd = s.contains("单")
        val even = s.contains("双")
        s = s.replace(Regex("\\((单|双)\\)"), "").replace("单", "").replace("双", "")
        val out = sortedSetOf<Int>()
        Regex("(\\d+)(?:\\s*[-~至]\\s*(\\d+))?").findAll(s).forEach { m ->
            val a = m.groupValues[1].toIntOrNull() ?: return@forEach
            val b = m.groupValues[2].toIntOrNull() ?: a
            for (w in minOf(a, b)..maxOf(a, b)) {
                if (odd && w % 2 == 0) continue
                if (even && w % 2 == 1) continue
                out.add(w)
            }
        }
        return out.toList()
    }

    /** "前卫-第三教学楼-第七阶梯" → "第三教学楼第七阶梯"；不足 3 段时直接拼接。 */
    fun roomName(raw: String): String {
        val parts = raw.split("-").map { it.trim() }.filter { it.isNotEmpty() }
        val kept = if (parts.size >= 3) parts.drop(1) else parts
        return kept.joinToString("")
    }

    private fun slot(row: JsonObject, wd: String, ks: String, js: String, zc: String, bitmap: String): Slot? {
        val weekday = row.i(wd)
        val start = row.i(ks)
        val end = row.i(js)
        val weeks = parseWeeksText(row.s(bitmap)).ifEmpty { parseWeeksText(row.s(zc)) }
        if (weekday !in 1..7 || start < 1 || end < start || weeks.isEmpty()) return null
        return Slot(weekday, start, end, weeks)
    }

    fun parseRow(row: JsonObject): Adjustment? {
        val name = row.s("KCM")
        if (name.isBlank()) return null
        val old = slot(row, "SKXQ", "KSJC", "JSJC", "ZCMC", "SKZC")
        var new = slot(row, "XSKXQ", "XKSJC", "XJSJC", "XZCMC", "XSKZC")
        val loc = roomName(row.s("XJASMC").ifBlank { row.s("XJASDM_DISPLAY") })
        if (new == null && loc.isNotBlank() && old != null) new = old
        if (old == null && new == null) return null
        val kind = row.s("TKLXDM_DISPLAY").ifBlank {
            when {
                new == null -> "停课"
                old == null -> "补课"
                old == new -> "换教室"
                else -> "调课"
            }
        }
        val teacher = row.s("XSKJS").split(",").mapNotNull { p ->
            p.split("/").firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        }.joinToString(",")
        return Adjustment(
            name = name,
            jxbid = row.s("JXBID"),
            kind = kind,
            old = old,
            new = new,
            newLocation = loc,
            newTeacher = teacher,
            appliedAt = row.s("SQSJ")
        )
    }

    private fun same(course: CourseSection, a: Adjustment): Boolean =
        if (a.jxbid.isNotBlank() && course.jxbid.isNotBlank()) course.jxbid == a.jxbid
        else course.name == a.name

    private fun noteText(a: Adjustment, templateRoom: String?): String {
        val sb = StringBuilder(a.kind.ifBlank { "调课" })
        a.old?.let { o ->
            sb.append("：原 周").append(wdCn(o.weekday)).append(" 第").append(o.start).append("-").append(o.end).append("节")
                .append(" 第").append(o.weeks.joinToString(",")).append("周")
            if (!templateRoom.isNullOrBlank()) sb.append(" · ").append(templateRoom)
        }
        if (a.newLocation.isNotBlank() && a.kind == "换教室") sb.append(" → ").append(a.newLocation)
        if (a.appliedAt.length >= 10) sb.append("（").append(a.appliedAt.take(10)).append(" 申请）")
        return sb.toString()
    }

    private fun wdCn(w: Int): String = if (w in 1..7) "一二三四五六日".substring(w - 1, w) else w.toString()

    private data class WorkMeeting(val meeting: Meeting, val weeks: MutableSet<Int>)

    fun merge(courses: List<CourseSection>, adjustments: List<Adjustment>): List<CourseSection> {
        if (adjustments.isEmpty()) return courses
        val out = courses.map { c ->
            c to c.meetings.map { m -> WorkMeeting(m, parseWeeksText(m.weeksRaw).toMutableSet()) }.toMutableList()
        }
        // 用可变列表包装课程，便于补课/调课条目追加到原课程下
        val list = out.map { (c, ms) -> MutableCourse(c, ms) }.toMutableList()

        adjustments.forEach { a ->
            var template: MutableCourse? = null
            if (a.old != null) {
                val gone = a.old.weeks.toSet()
                list.forEach { mc ->
                    if (!same(mc.course, a)) return@forEach
                    mc.meetings.forEach { wm ->
                        val m = wm.meeting
                        val overlap = m.weekday == a.old.weekday && m.startPeriod <= a.old.end && a.old.start <= m.endPeriod
                        if (!overlap) return@forEach
                        val hit = gone.intersect(wm.weeks)
                        if (hit.isEmpty()) return@forEach
                        if (template == null) template = mc
                        wm.weeks.removeAll(gone)
                        if (a.new == null) {
                            // 停课：保留一条仅含停课周次、灰显用的记录
                            val cancelled = Meeting(
                                weeksRaw = JluCodec.weeksToRaw(hit.toList()),
                                weekday = m.weekday, startPeriod = m.startPeriod, endPeriod = m.endPeriod,
                                room = m.room, teacher = m.teacher,
                                note = noteText(a, m.room.ifBlank { null }), cancelled = true
                            )
                            mc.extra += cancelled
                        }
                    }
                }
            }
            if (a.new != null) {
                if (template == null) template = list.firstOrNull { same(it.course, a) }
                val t = template
                val loc = a.newLocation.ifBlank { t?.meetings?.firstOrNull()?.meeting?.room.orEmpty() }.ifBlank { "待定" }
                val newWeeks = a.new.weeks.filterNot { w ->
                    list.any { mc ->
                        same(mc.course, a) && (mc.meetings.any { wm ->
                            val m = wm.meeting
                            m.weekday == a.new.weekday && m.startPeriod == a.new.start && m.endPeriod == a.new.end &&
                                m.room == loc && w in wm.weeks
                        } || mc.extra.any { m ->
                            m.weekday == a.new.weekday && m.startPeriod == a.new.start && m.endPeriod == a.new.end &&
                                m.room == loc && w in parseWeeksText(m.weeksRaw)
                        })
                    }
                }
                if (newWeeks.isNotEmpty()) {
                    val meeting = Meeting(
                        weeksRaw = JluCodec.weeksToRaw(newWeeks),
                        weekday = a.new.weekday, startPeriod = a.new.start, endPeriod = a.new.end,
                        room = loc,
                        teacher = a.newTeacher.ifBlank { t?.course?.teacher.orEmpty() },
                        note = noteText(a, t?.meetings?.firstOrNull()?.meeting?.room),
                        cancelled = false
                    )
                    if (t != null) {
                        t.extra += meeting
                    } else {
                        val base = CourseSection(
                            id = "native-adj-${a.jxbid.ifBlank { a.name.hashCode().toString() }}",
                            semesterId = courses.firstOrNull()?.semesterId.orEmpty(),
                            courseCode = a.name, name = a.name, teacher = a.newTeacher,
                            meetings = emptyList(), jxbid = a.jxbid
                        )
                        list.add(MutableCourse(base, mutableListOf()).also { it.extra += meeting })
                    }
                }
            }
        }

        return list.mapNotNull { mc ->
            val kept = mc.meetings.filter { it.weeks.isNotEmpty() }.map { wm ->
                wm.meeting.copy(weeksRaw = JluCodec.weeksToRaw(wm.weeks.toList()))
            } + mc.extra
            if (kept.isEmpty()) null else mc.course.copy(meetings = kept.distinct())
        }
    }

    private class MutableCourse(val course: CourseSection, val meetings: MutableList<WorkMeeting>) {
        val extra = ArrayList<Meeting>()
    }
}