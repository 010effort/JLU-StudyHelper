package cn.jlu.schedule.data

/** 教务 EMAP 行字段编解码（与 SuperJLU-atlas jwxt.py 的 parse_weeks_skzc / _weeks_to_csv 对齐）。 */
object JluCodec {
    /** SKZC 是长度约 18–20 的 0/1 字符串，第 i 位为 '1' 表示第 i+1 周上课。 */
    fun parseSkzc(skzc: String): List<Int> {
        if (skzc.isBlank()) return emptyList()
        val digits = skzc.filter { it == '0' || it == '1' }
        if (digits.length < 2) return emptyList()
        return digits.mapIndexedNotNull { i, c -> if (c == '1') i + 1 else null }
    }

    fun weeksToRaw(weeks: List<Int>): String {
        val sorted = weeks.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = ArrayList<String>()
        var start = sorted.first()
        var prev = start
        for (i in 1 until sorted.size) {
            val w = sorted[i]
            if (w == prev + 1) { prev = w; continue }
            parts.add(if (start == prev) "$start" else "$start-$prev")
            start = w; prev = w
        }
        parts.add(if (start == prev) "$start" else "$start-$prev")
        return parts.joinToString(",") + "周"
    }

    /** 解析 "2023-04-27 10:10-12:10(星期四)" 为 ("2023-04-27 10:10", "2023-04-27 12:10")。 */
    fun parseKssjms(text: String): Pair<String, String> {
        val m = Regex("(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?\\s*(\\d{1,2})[:：](\\d{2})\\s*[-~至到]\\s*(\\d{1,2})[:：](\\d{2})").find(text)
            ?: return "" to ""
        val (y, mo, d, h1, m1, h2, m2) = m.destructured
        val day = "%s-%02d-%02d".format(y, mo.toInt(), d.toInt())
        return "$day %02d:%s".format(h1.toInt(), m1) to "$day %02d:%s".format(h2.toInt(), m2)
    }

    /** "2026-2027-1" -> "2026-2027学年第1学期" */
    fun formatTermName(term: String): String {
        val parts = term.split("-")
        return if (parts.size >= 3) "${parts[0]}-${parts[1]}学年第${parts[2]}学期" else term
    }

    /** 估算学期第 1 周周一（9 月 / 3 月的第一个周一）；真实日期可在设置中校准。 */
    fun guessStartMonday(term: String): String {
        val parts = term.split("-")
        return runCatching {
            val y1 = parts[0].toInt()
            val y2 = parts[1].toInt()
            val sem = parts[2].toInt()
            val year = if (sem == 1) y1 else y2
            val month = if (sem == 1) 9 else 3
            var d = java.time.LocalDate.of(year, month, 1)
            while (d.dayOfWeek != java.time.DayOfWeek.MONDAY) d = d.plusDays(1)
            d.toString()
        }.getOrDefault("")
    }
}