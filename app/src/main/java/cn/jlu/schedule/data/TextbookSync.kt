package cn.jlu.schedule.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class TextbookSyncResult(val term: String, val termName: String, val textbooks: List<Textbook>)

/**
 * 教材管理与学生教材评价解析（jcgl 应用）：
 *  - 当前教材学年学期 modules/jcfycx/cxdqjcxnxq.do → datas.cxdqjcxnxq {DM, MC}
 *  - 教材查询 modules/jcfycx/xsjcfycx.do（querySetting XNXQDM）→ datas.xsjcfycx.rows
 *  - 教材评价配置 modules/jcpj/cxjcpjmrxnxqcs.do → datas.cxjcpjmrxnxqcs.rows（CSM/CSZ，含 JCPJXNXQDMJLU）
 *  - 学生教材评价列表 modules/xsjcpj/scxsjcpjbg.do → datas.scxsjcpjbg.rows（JCPJWID/KCM/SM/ISBN/ZT…）
 * 字段名按金智 EMAP 常见命名做多候选兼容（含 _DISPLAY 列）。
 */
object TextbookSync {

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

    /** 按候选字段逐个查找，先查 X_DISPLAY 再查 X。 */
    private fun JsonObject.pick(vararg keys: String): String {
        keys.forEach { k ->
            val display = s(k + "_DISPLAY")
            if (display.isNotBlank()) return display
            val raw = s(k)
            if (raw.isNotBlank()) return raw
        }
        return ""
    }

    fun buildTextbooks(term: String, rows: List<JsonObject>): List<Textbook> {
        val out = ArrayList<Textbook>()
        val seen = HashSet<String>()
        rows.forEachIndexed { idx, row ->
            val courseName = row.pick("KCM", "KCMC").ifBlank { "未知课程" }
            val courseCode = row.pick("KCH", "KCDM", "KCH_DISPLAY")
            val bookCode = row.pick("JCBH", "JCDM", "JCBBH", "JCBH_DISPLAY")
            val bookName = row.pick("SM", "JCMC", "JCM", "SCMC", "SJMC", "JCBH_DISPLAY").ifBlank { courseName }
            val isbn = row.pick("ISBN", "ISBNH", "ISBNCODE")
            val nature = row.pick(
                "XJYJCTXZ", "XJYJCTXXZ", "XJYJCXZ", "XJYJCTXZDM", "XJYJCTXZMC",
                "JCXZ", "JCXZDM", "JCLX", "JCLXDM"
            ).ifBlank { "教材" }
            val authorRaw = row.pick("ZZ", "ZZMC", "ZZM", "ZZ_DISPLAY", "ZZMC_DISPLAY", "AUTHOR")
            val teacher = row.pick("SKJS", "SKJS_DISPLAY", "JSXM", "JSXM_DISPLAY")
            val author = authorRaw.ifBlank { teacher }
            val semester = row.pick("XNXQDM", "XNXQ", "XNXQMC").ifBlank { term }
            val publisher = row.pick("CBSMC", "CBS", "CBCD", "CBS_DISPLAY", "CBJG", "CBJG_DISPLAY")
            val remark = row.pick("BZ", "BZ_DISPLAY")
            val key = listOf(courseCode, bookName, isbn, nature).joinToString("|")
            if (key == "|||" || !seen.add(key)) return@forEachIndexed
            out.add(
                Textbook(
                    id = "tb-${key.hashCode()}-$idx",
                    semester = semester,
                    courseCode = courseCode,
                    courseName = courseName,
                    bookCode = bookCode,
                    bookName = bookName,
                    isbn = isbn,
                    nature = nature,
                    remark = remark,
                    reference = publisher,
                    author = author
                )
            )
        }
        return out
    }

    fun buildEvalTasks(term: String, rows: List<JsonObject>): List<TextbookEvalTask> {
        val out = ArrayList<TextbookEvalTask>()
        val seen = HashSet<String>()
        rows.forEachIndexed { idx, row ->
            val wid = row.pick("JCPJWID", "WID", "ID", "PJWID")
            val courseName = row.pick("KCM", "KCMC").ifBlank { "未知课程" }
            val bookName = row.pick("SM", "JCMC", "JCM", "SCMC").ifBlank { "未指定教材" }
            val isbn = row.pick("ISBN", "ISBNH")
            val key = wid.ifBlank { "$courseName|$bookName|$isbn" }
            if (!seen.add(key)) return@forEachIndexed
            val zt = row.pick("ZT", "PJZT", "PJZTDM", "STATUS", "SFTJ")
            val status = if (zt == "1" || zt.contains("已") || zt.contains("完成") || zt == "是") "已评价" else "未评价"
            out.add(
                TextbookEvalTask(
                    wid = wid.ifBlank { "eval-${key.hashCode()}-$idx" },
                    semester = row.pick("XNXQDM", "XNXQ", "XNXQMC").ifBlank { term },
                    courseName = courseName,
                    bookName = bookName,
                    isbn = isbn,
                    teacher = row.pick("SKJS", "SKJS_DISPLAY", "JSXM", "JSXM_DISPLAY", "SKJSM"),
                    status = status
                )
            )
        }
        return out
    }
}