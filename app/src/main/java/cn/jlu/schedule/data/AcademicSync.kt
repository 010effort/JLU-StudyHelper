package cn.jlu.schedule.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AcademicSyncResult(
    val overview: AcademicOverview,
    val courses: List<AcademicCourse>,
    val studentId: String = ""
)

/**
 * 学业完成数据解析与建模（接口字段与 SuperJLU-atlas meta.parse_completion / plan.py 对齐）：
 *  - 汇总 xywccx/modules/xywccx/cxxsscfa.do：YQXF 要求学分、WCXF 完成学分、XKXF 选课学分、
 *    JSSFTG 是否通过、CZSJ 计算时间、PYFAMC 方案名、XH、PYFADM、BYNJDM、SCLBDM
 *  - 课组 xywccx/modules/xywccx/cxscfakz.do：KZM 课组名、KZH 课组号、FKZH 父课组、YQXF、WCXF、SFTG
 *  - 课程 xywccx/modules/xywccx/cxscfakzkc.do：KCH、KCM、XF、KCXZDM_DISPLAY、KZH、KZM、成绩/状态字段
 */
object AcademicSync {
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

    private fun JsonObject.d(vararg keys: String): Double? =
        s(*keys).toDoubleOrNull()

    private fun JsonObject.anyStr(vararg keys: String): String {
        keys.forEach { k ->
            val v = s(k + "_DISPLAY")
            if (v.isNotBlank()) return v
        }
        return s(*keys)
    }

    fun isPassScore(score: String): Boolean {
        val t = score.trim()
        if (t.isEmpty()) return false
        t.toDoubleOrNull()?.let { return it >= 60.0 }
        if (t.contains("不及格") || t.contains("未通过") || t.contains("不合格")) return false
        if (t.contains("通过") || t.contains("合格") || t.contains("优秀") || t.contains("良好") ||
            t.contains("中等") || t.contains("及格")) return true
        // 等级制 A/B/C/D
        return t.firstOrNull()?.uppercaseChar() in setOf('A', 'B', 'C', 'D')
    }

    private fun statusOf(row: JsonObject, name: String, score: String, currentNames: Set<String>): String {
        val raw = row.anyStr("XDZT", "XDZTDM", "WCZT", "TGZT", "SFTG", "SFWC", "SFXD", "XDZTMC", "XKZT")
        return when {
            raw.contains("在修") || raw.contains("修读中") || raw.contains("正在") -> "修读中"
            raw.contains("未通过") || raw.contains("不及格") -> "未通过"
            raw in listOf("已修", "通过", "已通过", "已完成", "完成") || raw.contains("已修") ||
                (raw.contains("通过") && !raw.contains("未")) || raw == "1" || raw == "是" -> "已完成"
            score.isNotBlank() -> if (isPassScore(score)) "已完成" else "未通过"
            raw == "未修" -> if (name in currentNames) "修读中" else "未修"
            name in currentNames -> "修读中"
            else -> "未修"
        }
    }

    private fun mapNature(row: JsonObject): String {
        val raw = row.anyStr("KCXZDM", "KCXZ", "KCLBDM", "KCLB", "KCXZMC")
        return when {
            raw.contains("必修") || raw == "01" -> "必修"
            raw.contains("限选") || raw.contains("限定") || raw == "02" -> "限选"
            raw.contains("任选") || raw.contains("选修") || raw.contains("通识") || raw.contains("公选") -> "任选"
            raw.isBlank() -> "必修"
            else -> raw
        }
    }

    private val TERM_KEYS = listOf(
        "JYXDXQ", "JYXDXQ_DISPLAY", "JYXQ", "JYXQ_DISPLAY",
        "ZZXQ", "ZZXQ_DISPLAY", "XDXQ", "XDXQ_DISPLAY",
        "XNXQDM", "XNXQDM_DISPLAY", "XNXQ", "XNXQ_DISPLAY",
        "JYXDXNXQ", "KKXQ", "KKXQ_DISPLAY", "KCXQ", "KCXQ_DISPLAY",
        "JYXDXQMC", "XQMC", "XQDM"
    )

    private val CN_NUM = mapOf(
        "一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5, "六" to 6,
        "七" to 7, "八" to 8, "九" to 9, "十" to 10, "十一" to 11, "十二" to 12
    )

    private fun cnNum(s: String): Int? = CN_NUM[s.trim()] ?: s.trim().toIntOrNull()

    /**
     * 解析培养方案课程的建议修读学期（对齐 SuperJLU plan.COLS["term"] 与 _col）：
     * 支持 "1"、"第1学期"、"第一学期"、"2024-2025-1"、"2024-2025学年第一学期"、
     * 以及仅有 *_DISPLAY 字段的情况。返回 (入学以来学期序号, 显示文本)。
     */
    fun parseTerm(raw: String, enrollYear: Int?): Pair<Int, String> {
        val t = raw.trim()
        if (t.isEmpty()) return 0 to ""
        // 允许多学期（如 "3,4" / "2-2,3-1"）：取第一个
        if (t.contains(",") || t.contains("，")) {
            val first = t.split(",", "，").map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            if (first.isNotEmpty() && first != t) return parseTerm(first, enrollYear)
        }
        t.toIntOrNull()?.let { if (it in 1..16) return it to "第${it}学期" }
        // 学年-学期格式："2-2" → 第四学期，"1-2" → 第二学期（第一段为学年序号，第二段为学年内学期）
        val gradeSem = Regex("^(?:第\\s*)?(\\d{1,2})\\s*[-－—–_/]\\s*(\\d{1,2})(?:\\s*学期)?$").find(t)
        if (gradeSem != null) {
            val yearNo = gradeSem.groupValues[1].toIntOrNull() ?: 0
            val sem = gradeSem.groupValues[2].toIntOrNull() ?: 0
            if (yearNo in 1..8 && sem in 1..2) {
                val idx = (yearNo - 1) * 2 + sem
                return idx to "第${idx}学期"
            }
        }
        // 2024-2025-1 / 2024-2025学年第一学期
        val code = Regex("(\\d{4})-(\\d{4})-(\\d)").find(t)
        if (code != null) {
            val year = code.groupValues[1].toIntOrNull() ?: 0
            val sem = code.groupValues[3].toIntOrNull() ?: 0
            if (year > 1990 && sem in 1..2) {
                val label = JluCodec.formatTermName("$year-${year + 1}-$sem")
                val idx = enrollYear?.let { (year - it) * 2 + sem }?.takeIf { it in 1..16 } ?: 0
                return idx to label
            }
        }
        val full = Regex("(\\d{4})-(\\d{4})学年.*?第?([一二三四五六七八九十]+|\\d{1,2})学期").find(t)
        if (full != null) {
            val year = full.groupValues[1].toIntOrNull() ?: 0
            val sem = cnNum(full.groupValues[3]) ?: 0
            val idx = if (year > 1990 && sem in 1..2 && enrollYear != null) {
                ((year - enrollYear) * 2 + sem).takeIf { it in 1..16 } ?: 0
            } else 0
            return idx to t
        }
        val cn = Regex("第?([一二三四五六七八九十]+)学期").find(t) ?: Regex("^([一二三四五六七八九十]+)$").matchEntire(t)
        if (cn != null) {
            val n = cnNum(cn.groupValues.getOrNull(1).orEmpty()) ?: 0
            if (n in 1..16) return n to "第${n}学期"
        }
        return 0 to t
    }

    private val HOUR_KEYS = listOf(
        "XS", "ZXS", "KCXS", "KCZXS", "KCZXS_DISPLAY", "ZXS_DISPLAY", "XS_DISPLAY",
        "ZHXS", "KCZHXS", "JXXS", "SYXS", "SLXS", "SJXS", "ZHCXS", "XXS", "KCSX"
    )

    private fun hoursOf(row: JsonObject): Double {
        for (k in HOUR_KEYS) {
            val v = row.s(k)
            if (v.isNotBlank()) {
                Regex("\\d+(?:\\.\\d+)?").find(v)?.value?.toDoubleOrNull()?.let { if (it > 0.0 && it < 5000) return it }
            }
        }
        // 兜底：字段名含「学时」或以 XS 结尾（排除成绩/类型等字段）
        for ((k, v) in row) {
            val uk = k.uppercase()
            if ((k.contains("学时") || (uk.endsWith("XS") && !uk.contains("CJ") && !uk.contains("LX"))) &&
                v is JsonPrimitive
            ) {
                val raw = v.contentOrNull.orEmpty()
                Regex("\\d+(?:\\.\\d+)?").find(raw)?.value?.toDoubleOrNull()?.let { if (it > 0.0 && it < 5000) return it }
            }
        }
        return 0.0
    }

    /**
     * 合并课组树（xsfacx/pyfacxepg/kzcx.do，通常不含 YQXF）与学业完成课组（xywccx/cxscfakz.do，含 YQXF/WCXF/SFTG）：
     * 以课组树的结构/节点为准，用学业完成课组补齐/覆盖要求学分、已修学分、是否通过等字段。
     */
    fun mergeGroupRows(tree: List<JsonObject>, completion: List<JsonObject>): List<JsonObject> {
        if (completion.isEmpty()) return tree
        if (tree.isEmpty()) return completion
        val compByCode = completion.associateBy { it.s("KZH", "KZDM") }
        val out = ArrayList<JsonObject>()
        val seen = HashSet<String>()
        val numericKeys = setOf("YQXF", "ZSYQXF", "XF", "WCXF", "YHXF")
        val compByName = completion.groupBy { it.s("KZM", "KZMC") }.filterKeys { it.isNotBlank() }
        for (r in tree) {
            val code = r.s("KZH", "KZDM")
            if (code.isNotBlank() && !seen.add(code)) continue
            // 课组号对不上时，退而按课组名称匹配（补回 YQXF/WCXF/SFTG）
            val c = compByCode[code] ?: compByName[r.s("KZM", "KZMC")]?.takeIf { it.size == 1 }?.first()
            if (c == null) {
                out.add(r)
                continue
            }
            c.s("KZH", "KZDM").takeIf { it.isNotBlank() }?.let { seen.add(it) }
            val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(r)
            for (k in listOf("KZM", "KZMC", "FKZH", "SJKZH", "FKZDM", "YQXF", "ZSYQXF", "XF", "WCXF", "YHXF", "SFTG", "KCXZDM", "KCXZ")) {
                val cv = c.s(k)
                if (cv.isBlank()) continue
                val tv = r.s(k)
                val need = when {
                    tv.isBlank() -> true
                    k in numericKeys -> (tv.toDoubleOrNull() ?: 0.0) == 0.0 && (cv.toDoubleOrNull() ?: 0.0) > 0.0
                    else -> false
                }
                if (need) {
                    val el = c[k]
                    if (el != null) merged[k] = el
                }
            }
            out.add(JsonObject(merged))
        }
        completion.forEach { c ->
            val code = c.s("KZH", "KZDM")
            if (code.isNotBlank() && !seen.add(code)) return@forEach
            out.add(c)
        }
        return out
    }

    /**
     * 合并「学业完成查询」课程行（含成绩/修读状态/成绩字段）与「个人培养方案」课程行（含 XDXQ 建议修读学期 / XS 学时等）：
     * 同一课程（课程号 + 课组号，退化为课程名）取两边字段并集；学业完成字段优先保留，培养方案中的学期/学时补全或覆盖。
     */
    fun mergeCourseRows(completion: List<JsonObject>, plan: List<JsonObject>): List<JsonObject> {
        if (completion.isEmpty()) return plan
        if (plan.isEmpty()) return completion
        fun keyOf(r: JsonObject): String {
            val code = r.s("KCH", "KCDM").ifBlank { r.s("KCM", "KCMC") }
            val kzh = r.s("KZH", "KZDM")
            return "$code|$kzh"
        }
        fun nameKeyOf(r: JsonObject): String = r.s("KCM", "KCMC")
        val planByKey = LinkedHashMap<String, JsonObject>()
        val planByName = LinkedHashMap<String, JsonObject>()
        plan.forEach { r ->
            planByKey.putIfAbsent(keyOf(r), r)
            val n = nameKeyOf(r)
            if (n.isNotBlank()) planByName.putIfAbsent(n, r)
        }
        val planTermHourKeys = setOf(
            "XDXQ", "XDXQ_DISPLAY", "JYXDXQ", "JYXDXQ_DISPLAY", "JYXQ", "ZZXQ", "ZZXQ_DISPLAY",
            "XNXQ", "XNXQ_DISPLAY", "XNXQDM", "XNXQDM_DISPLAY", "JYXDXNXQ", "KKXQ", "KCXQ",
            "XS", "XS_DISPLAY", "ZXS", "KCXS", "KCZXS", "ZHXS", "KTJSXS", "SYXS", "KCSJXS", "JXXS"
        )
        val out = ArrayList<JsonObject>()
        val usedPlanKeys = HashSet<String>()
        for (c in completion) {
            val pk = keyOf(c)
            val planRow = planByKey[pk] ?: planByName[nameKeyOf(c)]
            if (planRow == null) {
                out.add(c)
                continue
            }
            usedPlanKeys.add(keyOf(planRow))
            val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(c)
            for ((k, v) in planRow) {
                val cur = merged[k]
                val blankOrZero = cur == null || (cur is JsonPrimitive && cur.contentOrNull.orEmpty().let { it.isBlank() || it == "null" })
                if (blankOrZero || (k in planTermHourKeys && v is JsonPrimitive && !v.contentOrNull.isNullOrBlank())) {
                    merged[k] = v
                }
            }
            out.add(JsonObject(merged))
        }
        // 方案里存在但学业完成未列出的课程也保留（状态默认未修，由 AcademicSync 统一判定）
        plan.forEach { r -> if (keyOf(r) !in usedPlanKeys) out.add(r) }
        return out
    }

    /** 学号第 3、4 位 → 入学年份（与 AcademicLogic.enrollYearFromStudentId 同规则）。 */
    private fun enrollYearOf(xh: String): Int? {
        val digits = xh.filter { it.isDigit() }
        if (digits.length < 4) return null
        val yy = digits.substring(2, 4).toIntOrNull() ?: return null
        val nowYY = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) % 100
        return (if (yy <= nowYY + 1) 2000 + yy else 1900 + yy).takeIf { it in 1990..2100 }
    }

    private class GroupInfo(
        val code: String,
        val name: String,
        val parent: String,
        val required: Double,
        val earned: Double,
        val nature: String,
        val passed: Boolean
    )

    private class NodeBuilder(
        val code: String,
        var name: String,
        val parent: String,
        var nature: String,
        val required: Double,
        val earnedServer: Double,
        val passed: Boolean
    ) {
        val children = ArrayList<NodeBuilder>()
        val directCompleted = ArrayList<AcademicCourse>()
        val directStudying = ArrayList<AcademicCourse>()
        var totalCourses = 0
        var doneCourses = 0
    }

    fun build(
        summary: JsonObject?,
        plan: JsonObject?,
        groupRows: List<JsonObject>,
        courseRows: List<JsonObject>,
        currentCourseNames: Set<String> = emptySet()
    ): AcademicSyncResult? {
        val planName = summary?.s("PYFAMC")?.ifBlank { plan?.s("PYFAMC").orEmpty() }.orEmpty()
            .ifBlank { "培养方案" }
        val studentId = summary?.s("XH").orEmpty().ifBlank { plan?.s("XH").orEmpty() }
        val enrollYear = enrollYearOf(studentId)

        val groups = groupRows.mapNotNull { row ->
            val code = row.s("KZH", "KZDM")
            val name = row.s("KZM", "KZMC").ifBlank { code }
            if (code.isBlank() && name.isBlank()) return@mapNotNull null
            GroupInfo(
                code = code.ifBlank { name },
                name = name,
                parent = row.s("FKZH", "SJKZH", "FKZDM"),
                required = listOf("YQXF", "ZSYQXF", "ZSXDXF", "ZDXDXF", "XF")
                    .firstNotNullOfOrNull { k -> row.d(k)?.takeIf { it > 0.0 } } ?: 0.0,
                earned = row.d("WCXF", "YHXF") ?: 0.0,
                nature = row.anyStr("KCXZDM", "KCXZ").ifBlank { "" },
                passed = row.s("SFTG") in listOf("1", "是", "true", "通过")
            )
        }

        val courses = ArrayList<AcademicCourse>()
        val seen = HashSet<String>()
        courseRows.forEachIndexed { idx, row ->
            val name = row.s("KCM", "KCMC")
            if (name.isBlank()) return@forEachIndexed
            val code = row.s("KCH", "KCDM")
            val groupCode = row.s("KZH", "KZDM")
            val key = (code.ifBlank { name }) + "|" + groupCode
            if (key in seen) return@forEachIndexed
            seen.add(key)
            val scoreText = row.anyStr("ZCJ", "CJ", "XSZCJMC", "ZZCJ", "ZSCJ").ifBlank { row.s("ZCJ", "CJ") }
            val status = statusOf(row, name, scoreText, currentCourseNames)
            val credit = row.d("XF", "KCXF") ?: 0.0
            val nature = mapNature(row)
            // 培养方案建议修读学期：兼容 *_DISPLAY、第N学期、第一学期、2024-2025-1 等多种形式
            var planIdx = 0
            var termLabel = ""
            TERM_KEYS.forEach { k ->
                if (planIdx == 0 && termLabel.isBlank()) {
                    val v = row.s(k)
                    if (v.isNotBlank()) {
                        val (idx, label) = parseTerm(v, enrollYear)
                        planIdx = idx
                        if (label.isNotBlank()) termLabel = label
                    }
                }
            }
            // 兼容 KKXN + KKXQ 分列字段（如 "2024-2025" + "1"）
            if (planIdx == 0 && termLabel.isBlank()) {
                val xn = row.s("KKXN", "JYXDXN")
                val xq = row.s("KKXQ", "XDXQ")
                if (xn.isNotBlank() && xq.isNotBlank()) {
                    val (idx, label) = parseTerm("$xn-$xq", enrollYear)
                    planIdx = idx
                    termLabel = label
                }
            }
            // 兜底：扫描字段名中含 XQ（排除校历起始日期/平均分等）或中文「学期」的字段
            if (planIdx == 0 && termLabel.isBlank()) {
                for ((k, v) in row) {
                    val uk = k.uppercase()
                    if (!k.contains("学期") && !((uk.contains("XQ") || uk.contains("JYXDXQ")) &&
                            !uk.contains("XQK") && !uk.contains("XQPJF") && !uk.contains("XQJSRQ") && !uk.contains("XQKSRQ"))) continue
                    val prim = v as? JsonPrimitive ?: continue
                    val raw = prim.contentOrNull?.trim().orEmpty()
                    if (raw.isEmpty() || raw == "null") continue
                    val (idx, label) = parseTerm(raw, enrollYear)
                    if (idx > 0) {
                        planIdx = idx
                        if (label.isNotBlank()) termLabel = label
                        break
                    } else if (termLabel.isBlank() && label.isNotBlank()) {
                        termLabel = label
                    }
                }
            }
            val hours = hoursOf(row)
            val finalTerm = if (planIdx > 0) "第${planIdx}学期" else termLabel
            val groupName = row.s("KZM", "KZMC").ifBlank { groups.firstOrNull { it.code == groupCode }?.name.orEmpty() }
            courses.add(
                AcademicCourse(
                    id = "acad-${code.ifBlank { name }}-${groupCode.ifBlank { idx }}",
                    nodeName = groupName.ifBlank { "未归类课程" },
                    courseName = name,
                    credits = credit,
                    status = status,
                    term = finalTerm,
                    nature = nature,
                    reason = groupCode, // 课组代码（内部归组用，不在界面展示）
                    recommended = status == "未通过" || (status == "未修" && nature == "必修"),
                    hours = hours,
                    planTermIndex = planIdx
                )
            )
        }

        // 课表本学期在修但培养方案明细里没有的课，补为「修读中」
        currentCourseNames.filter { n -> courses.none { it.courseName == n } }.forEachIndexed { i, n ->
            courses.add(
                AcademicCourse(
                    id = "acad-schedule-$i-${n.hashCode()}",
                    nodeName = "本学期课表",
                    courseName = n,
                    credits = 0.0,
                    status = "修读中",
                    term = "",
                    nature = "必修",
                    reason = "schedule"
                )
            )
        }

        // 无课组明细时用课程里的 KZH/KZM 自行归组
        val groupMap = LinkedHashMap<String, NodeBuilder>()
        if (groups.isEmpty()) {
            courseRows.forEach { row ->
                val code = row.s("KZH", "KZDM").ifBlank { row.s("KZM", "KZMC") }
                val name = row.s("KZM", "KZMC").ifBlank { code }
                if (code.isNotBlank() && code !in groupMap) {
                    groupMap[code] = NodeBuilder(code, name, "", row.anyStr("KCXZDM", "KCXZ"), 0.0, 0.0, false)
                }
            }
        } else {
            groups.forEach { g ->
                groupMap[g.code] = NodeBuilder(g.code, g.name, g.parent, g.nature, g.required, g.earned, g.passed)
            }
            // 父课组不存在时提升为根
            groupMap.values.forEach { n ->
                val p = groupMap[n.parent]
                if (p != null && p.code != n.code) p.children.add(n) else Unit
            }
            // 父子环兜底：仅保留从根可达的节点，其余提升为根
            val roots = groupMap.values.filter { n -> n.parent.isBlank() || n.parent == n.code || groupMap[n.parent] == null }
            val reached = HashSet<String>()
            fun mark(n: NodeBuilder) {
                if (!reached.add(n.code)) return
                n.children.forEach { mark(it) }
            }
            roots.forEach { mark(it) }
            groupMap.values.forEach { n ->
                if (n.code !in reached) {
                    groupMap[n.parent]?.children?.remove(n)
                    mark(n)
                }
            }
        }

        // 课程挂到课组并汇总
        courses.forEach { c ->
            val key = c.reason.ifBlank { c.nodeName }
            val node = groupMap[key] ?: groupMap.values.firstOrNull { it.name == c.nodeName }
            if (node != null) {
                node.totalCourses += 1
                if (c.status == "已完成") {
                    node.doneCourses += 1
                    node.directCompleted.add(c)
                } else if (c.status == "修读中") {
                    node.directStudying.add(c)
                }
            }
        }

        fun toNode(nb: NodeBuilder, depth: Int = 0): AcademicNode {
            val childNodes = nb.children.map { toNode(it, depth + 1) }
            val earnedFromCourses = nb.directCompleted.sumOf { it.credits }
            val selecting = nb.directStudying.sumOf { it.credits } + childNodes.sumOf { it.selecting }
            val earned = if (nb.earnedServer > 0) nb.earnedServer else
                earnedFromCourses + childNodes.sumOf { if (it.earned > 0) it.earned else 0.0 }
            val required = if (nb.required > 0) nb.required else childNodes.sumOf { it.required }
            val total = nb.totalCourses + childNodes.sumOf { it.requiredCount }
            val doneCount = nb.doneCourses + childNodes.sumOf { it.earnedCount }
            return AcademicNode(
                id = nb.code,
                name = nb.name,
                nature = nb.nature.ifBlank { if (nb.passed) "已完成" else "" },
                required = round1(required),
                earned = round1(earned),
                selecting = round1(selecting),
                requiredCount = total,
                earnedCount = doneCount,
                optionalCount = 0,
                children = childNodes
            )
        }

        val roots = groupMap.values.filter { n -> n.parent.isBlank() || n.parent == n.code || groupMap[n.parent] == null }.toMutableList()
        // 防止环导致遗漏：仅取可达节点，不可达的提升为根
        val reachable = HashSet<String>()
        fun collect(n: NodeBuilder) {
            if (!reachable.add(n.code)) return
            n.children.forEach { collect(it) }
        }
        roots.forEach { collect(it) }
        groupMap.values.filter { it.code !in reachable }.forEach {
            resolveAsRoot(it, groupMap, reachable)
            roots.add(it)
        }
        val finalRoots = roots.map { toNode(it) }

        val requiredServer = summary?.d("YQXF") ?: plan?.d("ZSYQXF")
        val earnedServer = summary?.d("WCXF") ?: plan?.d("YWCXF")
        val selectingServer = summary?.d("XKXF")
        val computedEarned = courses.filter { it.status == "已完成" }.sumOf { it.credits }
        val computedSelecting = courses.filter { it.status == "修读中" }.sumOf { it.credits }
        val required = requiredServer ?: finalRoots.sumOf { it.required }.takeIf { it > 0 } ?: 0.0
        val earned = earnedServer ?: computedEarned
        val selecting = selectingServer ?: computedSelecting
        if (summary == null && plan == null && groups.isEmpty() && courses.isEmpty()) return null
        val percent = if (required > 0) ((earned + selecting) / required * 100.0).coerceIn(0.0, 100.0) else 0.0
        val calcTime = summary?.s("CZSJ").orEmpty().ifBlank {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
        }
        val tree = if (finalRoots.isNotEmpty()) finalRoots else listOf(
            AcademicNode(
                id = "overview", name = planName,
                required = round1(required), earned = round1(earned), selecting = round1(selecting),
                requiredCount = courses.size,
                earnedCount = courses.count { it.status == "已完成" }
            )
        )
        val passedAll = summary?.s("JSSFTG", "ZSSFTG") in listOf("1", "是", "true", "通过")
        val overview = AcademicOverview(
            planName = planName,
            required = round1(required),
            earned = round1(earned),
            selecting = round1(selecting),
            percent = Math.round(percent * 10.0) / 10.0,
            calcTime = calcTime,
            note = if (passedAll && required > 0) "教务计算结果显示：学业完成情况已通过" else
                "课外 8 学分是毕业资格审核的必要条件，务必在毕业前完成",
            tree = tree
        )
        return AcademicSyncResult(overview, courses, studentId = studentId)
    }

    private fun resolveAsRoot(n: NodeBuilder, map: Map<String, NodeBuilder>, reached: MutableSet<String>) {
        if (!reached.add(n.code)) return
        map[n.parent]?.children?.remove(n)
        n.children.forEach { resolveAsRoot(it, map, reached) }
    }

    private fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0
}