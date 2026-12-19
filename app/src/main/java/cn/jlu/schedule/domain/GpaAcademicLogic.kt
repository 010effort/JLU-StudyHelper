package cn.jlu.schedule.domain

import cn.jlu.schedule.data.AcademicCourse
import cn.jlu.schedule.data.AcademicNode
import cn.jlu.schedule.data.AcademicOverview
import cn.jlu.schedule.data.GradeRecord
import kotlin.math.max

enum class GpaScheme(val label: String, val desc: String) {
    OFFICIAL("教务单科绩点", "采用教务返回的单科绩点，按学分加权"),
    ALL("全部课程", "全部已通过课程，按学分加权平均分"),
    CUSTOM("自定义", "按课程列表中的“计入”开关计算")
}

object GpaLogic {
    /** 单科绩点映射（百分制 -> 4.0 制），仅在教务未返回单科绩点时兜底，界面标注为估算。 */
    fun gradePointFromScore(score: Double): Double = when {
        score >= 90 -> 4.0
        score >= 85 -> 3.7
        score >= 82 -> 3.3
        score >= 78 -> 3.0
        score >= 75 -> 2.7
        score >= 72 -> 2.3
        score >= 68 -> 2.0
        score >= 64 -> 1.5
        score >= 60 -> 1.0
        else -> 0.0
    }

    fun effectiveGpa(r: GradeRecord): Double? {
        if (!r.passed) return 0.0
        r.gpa?.let { return it }
        val s = r.score ?: return null
        return gradePointFromScore(s)
    }

    /** 同一课程号多次修读默认取最高分，返回用于计算的去重记录列表。 */
    fun dedupeBest(records: List<GradeRecord>): List<GradeRecord> {
        val grouped = records.groupBy { it.courseCode.ifBlank { it.courseName } }
        return grouped.values.map { list ->
            list.maxByOrNull { (it.score ?: -1.0) } ?: list.first()
        }
    }

    fun schemeRecords(records: List<GradeRecord>, scheme: GpaScheme): List<GradeRecord> {
        val deduped = dedupeBest(records)
        return deduped.filter { r ->
            when (scheme) {
                GpaScheme.OFFICIAL -> r.included && r.passed
                GpaScheme.ALL -> r.included && r.passed
                GpaScheme.CUSTOM -> r.included && r.passed
            }
        }
    }

    fun gpa(records: List<GradeRecord>, scheme: GpaScheme): Double? {
        val list = schemeRecords(records, scheme).filter { effectiveGpa(it) != null }
        val totalCredit = list.sumOf { it.credit }
        if (totalCredit <= 0.0) return null
        val sum = list.sumOf { it.credit * (effectiveGpa(it) ?: 0.0) }
        return round2(sum / totalCredit)
    }

    fun weightedAverage(records: List<GradeRecord>, scheme: GpaScheme): Double? {
        val list = schemeRecords(records, scheme).filter { it.score != null }
        val totalCredit = list.sumOf { it.credit }
        if (totalCredit <= 0.0) return null
        return round2(list.sumOf { it.credit * (it.score ?: 0.0) } / totalCredit)
    }

    fun arithmeticAverage(records: List<GradeRecord>, scheme: GpaScheme): Double? {
        val list = schemeRecords(records, scheme).filter { it.score != null }
        if (list.isEmpty()) return null
        return round2(list.sumOf { it.score ?: 0.0 } / list.size)
    }

    fun earnedCredits(records: List<GradeRecord>): Double =
        round1(records.filter { it.passed }.sumOf { it.credit })

    fun failedCount(records: List<GradeRecord>): Int = records.count { !it.passed }

    fun semesterTrend(records: List<GradeRecord>, scheme: GpaScheme): List<Pair<String, Double>> =
        records.filter { it.passed }.groupBy { it.semester }.toSortedMap().entries.mapNotNull { (sem, list) ->
            gpa(list, scheme)?.let { sem to it }
        }

    fun excludedReasons(records: List<GradeRecord>, scheme: GpaScheme): List<Pair<GradeRecord, String>> {
        val includedIds = schemeRecords(records, scheme).map { it.id }.toSet()
        return records.filter { it.id !in includedIds }.map { r ->
            val reason = when {
                !r.passed -> "未通过（不计入）"
                !r.included -> "已手动排除"
                else -> "未计入"
            }
            r to reason
        }
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
    private fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0
}

object AcademicLogic {

    data class FlatNode(val node: AcademicNode, val depth: Int)

    fun flatten(tree: List<AcademicNode>, depth: Int = 0): List<FlatNode> =
        tree.flatMap { node -> listOf(FlatNode(node, depth)) + flatten(node.children, depth + 1) }

    /** 按展开状态生成可见层级：未展开的节点不输出其子项（点击展开/收起用）。 */
    fun visibleFlat(tree: List<AcademicNode>, expanded: Set<String>, depth: Int = 0): List<FlatNode> =
        tree.flatMap { node ->
            val head = FlatNode(node, depth)
            if (node.children.isNotEmpty() && node.id in expanded) {
                listOf(head) + visibleFlat(node.children, expanded, depth + 1)
            } else {
                listOf(head)
            }
        }

    fun gap(node: AcademicNode): Double = round2(max(0.0, node.required - node.earned - node.selecting))
    fun conservativeGap(node: AcademicNode): Double = round2(max(0.0, node.required - node.earned))
    fun progress(node: AcademicNode): Float =
        if (node.required <= 0.0) 1f else ((node.earned + node.selecting) / node.required).coerceIn(0.0, 1.0).toFloat()

    fun pending(courses: List<AcademicCourse>): List<AcademicCourse> =
        courses.filter { it.status == "未修" || it.status == "未通过" }

    /** 下学期修读建议排序：未通过/必修优先，其次有推荐标记、学分大的优先。 */
    fun recommendations(courses: List<AcademicCourse>): List<AcademicCourse> =
        pending(courses).sortedWith(
            compareBy<AcademicCourse> { if (it.status == "未通过") 0 else 1 }
                .thenBy { if (it.nature == "必修") 0 else if (it.nature == "限选") 1 else 2 }
                .thenByDescending { if (it.recommended) 1 else 0 }
                .thenByDescending { it.credits }
        )

    /** 学号第 3、4 位为入学年份后两位（如 21230415 → 2023 级）。 */
    fun enrollYearFromStudentId(xh: String): Int? {
        val digits = xh.filter { it.isDigit() }
        if (digits.length < 4) return null
        val yy = digits.substring(2, 4).toIntOrNull() ?: return null
        val nowYY = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) % 100
        val year = if (yy <= nowYY + 1) 2000 + yy else 1900 + yy
        return year.takeIf { it in 1990..2100 }
    }

    /** 从「学生基本信息-现在年级」解析年级年份（如 2023级/2023 → 2023；大一~大五结合当前学期学年推算）。 */
    fun gradeYearFromText(text: String, currentTermCode: String = ""): Int? {
        val s = text.trim()
        if (s.isEmpty()) return null
        Regex("(19|20)\\d{2}").find(s)?.let { return it.value.toIntOrNull() }
        val gradeNo = listOf("大一" to 1, "大二" to 2, "大三" to 3, "大四" to 4, "大五" to 5)
            .firstOrNull { s.contains(it.first) }?.second
            ?: Regex("^([1-5])年级?$").find(s)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null
        val startYear = Regex("(\\d{4})-\\d{4}").find(currentTermCode)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return startYear - (gradeNo - 1)
    }

    /** 学期码（2026-2027-1）→ 入学以来第几学期（第 1 学期 = 入学当年秋季）。 */
    fun semesterIndex(termCode: String, enrollYear: Int): Int? {
        val m = Regex("(\\d{4})-(\\d{4})-(\\d)").find(termCode) ?: return null
        val startYear = m.groupValues[1].toIntOrNull() ?: return null
        val t = m.groupValues[3].toIntOrNull() ?: return null
        if (t !in 1..2) return null
        val idx = (startYear - enrollYear) * 2 + t
        return idx.takeIf { it in 1..16 }
    }

    /**
     * 下学期修读建议：培养方案标注了其它学期的课程过滤掉；
     * 未标注学期（planTermIndex=0）的保留（无法判断，界面提示以选课通知为准）。
     */
    fun nextTermRecommendations(courses: List<AcademicCourse>, nextTermIndex: Int?): List<AcademicCourse> {
        val base = recommendations(courses)
        if (nextTermIndex == null || nextTermIndex <= 0) return base
        return base.filter { it.planTermIndex == 0 || it.planTermIndex == nextTermIndex }
    }

    /** 在培养方案树中按课组名查找节点（用于选修课显示所属类别缺口）。 */
    fun findNode(tree: List<AcademicNode>, name: String): AcademicNode? =
        tree.firstNotNullOfOrNull { n -> if (n.name == name) n else findNode(n.children, name) }

    /** 去掉所属类别已无缺口（还差 0.0 学分）的选修课；必修课不受影响，找不到课组节点的保留。 */
    fun dropSatisfiedElectives(courses: List<AcademicCourse>, tree: List<AcademicNode>): List<AcademicCourse> =
        courses.filter { c ->
            if (c.nature == "必修") true
            else {
                val node = findNode(tree, c.nodeName)
                node == null || gap(node) > 0.0
            }
        }

    data class Projection(
        val selectedCredits: Double,
        val projectedEarned: Double,
        val projectedPercent: Double,
        val remainingGap: Double
    )

    fun project(overview: AcademicOverview, selected: List<AcademicCourse>): Projection {
        val add = selected.sumOf { it.credits }
        val projected = round1(overview.earned + overview.selecting + add)
        val pct = if (overview.required <= 0.0) 100.0 else (projected / overview.required * 100.0).coerceAtMost(100.0)
        return Projection(
            selectedCredits = round1(add),
            projectedEarned = projected,
            projectedPercent = Math.round(pct * 10.0) / 10.0,
            remainingGap = round1(max(0.0, overview.required - projected))
        )
    }

    private fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
}