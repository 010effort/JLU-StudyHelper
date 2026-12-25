package cn.jlu.schedule

import cn.jlu.schedule.auth.CasCrypto
import cn.jlu.schedule.data.AcademicCourse
import cn.jlu.schedule.data.AcademicOverview
import cn.jlu.schedule.data.Account
import cn.jlu.schedule.data.CourseSection
import cn.jlu.schedule.data.Exam
import cn.jlu.schedule.data.GradeRecord
import cn.jlu.schedule.data.Meeting
import cn.jlu.schedule.data.ScheduleAdjust
import cn.jlu.schedule.data.Semester
import cn.jlu.schedule.data.SettingsData
import cn.jlu.schedule.data.UserData
import cn.jlu.schedule.data.TeachEvalCrypto
import cn.jlu.schedule.data.TeachEvalScoring
import cn.jlu.schedule.domain.AcademicLogic
import cn.jlu.schedule.domain.GpaLogic
import cn.jlu.schedule.domain.GpaScheme
import cn.jlu.schedule.domain.IcsBuilder
import cn.jlu.schedule.domain.ScheduleLogic
import cn.jlu.schedule.domain.WeekPattern
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class LogicTest {
    @Test fun weekPatternBasic() {
        assertEquals((1..16).toSet(), WeekPattern.parse("1-16周", 18))
        assertEquals(setOf(1, 3, 5, 7), WeekPattern.parse("1-8周(单)", 18))
        assertEquals(setOf(2, 4, 6, 8), WeekPattern.parse("1-8周（双）", 18))
        assertEquals(setOf(1, 3, 5, 9, 10, 11, 12, 13), WeekPattern.parse("第1,3,5,9-13周", 18))
        assertEquals((1..18).filter { it % 2 == 1 }.toSet(), WeekPattern.parse("单周", 18))
        assertTrue(WeekPattern.parse("", 18).isEmpty())
        assertEquals(setOf(9, 10, 11, 12, 13, 14, 15, 16), WeekPattern.parse("9-16周", 18))
    }

    @Test fun scheduleDates() {
        val sem = Fixtures.semester()
        assertEquals(LocalDate.of(2026, 9, 7), ScheduleLogic.parseStartMonday(sem))
        assertEquals(1, ScheduleLogic.currentWeek(sem, LocalDate.of(2026, 9, 7)))
        assertEquals(15, ScheduleLogic.currentWeek(sem, LocalDate.of(2026, 12, 18)))
        assertEquals(LocalDate.of(2026, 12, 14), ScheduleLogic.mondayOfWeek(sem, 15))
    }

    @Test fun casCryptoMatchesChunkedHexFormat() {
        // 期望值由离线样本 des.js（Node 执行 strEnc(data,'1','2','3')）生成，逐字节对拍
        assertEquals("D8D35E5019288C41", CasCrypto.strEnc("test"))
        assertEquals("A9CF2704230383D1EEE0EB174D2B1826B7B9AA475B58A378", CasCrypto.strEnc("abcdefghij"))
        assertEquals(
            "3E53FCADCFCD0EEAA07845792F74F5C676ACBF45213B0E4CE39F1FB90F5BA0E30DE99CC34A76657016D1E65602BB03D6786AD730C29BD47270B0D9E8FEBD34320B3AE4FCB7468C430303D47B562E51A9",
            CasCrypto.strEnc("zhangsp2025MyPass123!LT-774454-abc-tpass")
        )
    }

    @Test fun gpaCalculations() {
        val grades = Fixtures.userData().grades
        val official = GpaLogic.gpa(grades, GpaScheme.OFFICIAL)
        assertNotNull(official)
        assertTrue(official!! in 2.5..3.8)
        // 未通过课程不计入
        val passed = grades.filter { it.passed }
        assertEquals(passed.sumOf { it.credit }, GpaLogic.earnedCredits(grades), 0.001)
        // 学业计算方案不含保研加权
        assertTrue(GpaScheme.entries.none { it.name == "BAOYAN" || it.label.contains("保研") })
        assertTrue(GpaLogic.schemeRecords(grades, GpaScheme.ALL).isNotEmpty())
    }

    @Test fun academicProjection() {
        val data = Fixtures.userData()
        val overview = data.academic!!
        val recs = AcademicLogic.recommendations(data.academicCourses)
        assertTrue(recs.isNotEmpty())
        assertEquals("未通过", recs.first().status)
        val selected = recs.take(3)
        val p = AcademicLogic.project(overview, selected)
        assertTrue(p.projectedEarned > overview.earned + overview.selecting)
        assertTrue(p.remainingGap < overview.required - overview.earned - overview.selecting)
    }

    @Test fun jluCodecMatchesReferenceFields() {
        // 对齐 SuperJLU-atlas jwxt.py：SKZC 位串、考试 KSSJMS、学期格式
        assertEquals(listOf(1, 2, 3, 4, 9, 10, 11, 12), cn.jlu.schedule.data.JluCodec.parseSkzc("111100001111000000"))
        assertEquals("1-4,9-12周", cn.jlu.schedule.data.JluCodec.weeksToRaw(listOf(1, 2, 3, 4, 9, 10, 11, 12)))
        assertEquals("2023-04-27 10:10" to "2023-04-27 12:10", cn.jlu.schedule.data.JluCodec.parseKssjms("2023-04-27 10:10-12:10(星期四)"))
        assertEquals("", cn.jlu.schedule.data.JluCodec.parseKssjms("").first)
        assertEquals("2026-2027学年第1学期", cn.jlu.schedule.data.JluCodec.formatTermName("2026-2027-1"))
        assertEquals("2026-09-07", cn.jlu.schedule.data.JluCodec.guessStartMonday("2026-2027-1"))
    }

    @Test fun ypsjddParsesSplitTeachingFixture() {
        // 来自 JLU_schedule 测试夹具 issue3-split-teaching-arrangements.json 的 YPSJDD 文本
        val ms = cn.jlu.schedule.data.JwParsers.parseYPSJDD("13-14周,星期5,第9节-第10节,线上教学-前卫", "老师A")
        assertEquals(1, ms.size)
        assertEquals(5, ms[0].weekday)
        assertEquals(9, ms[0].startPeriod)
        assertEquals(10, ms[0].endPeriod)
        assertEquals("13-14周", ms[0].weeksRaw)
        assertEquals(setOf(13, 14), WeekPattern.parse(ms[0].weeksRaw, 18))
    }

    @Test fun oaNoticeListAndDetailParse() {
        // 取自离线页 吉林大学电子校务平台2.html / 3.html 的真实结构
        val listHtml = """
            <div class="li rel"><i></i>
              <a class="font14" href="https://oa.jlu.edu.cn/defaultroot/PortalInformation!getInformation.action?id=72673672&amp;channelId=179577"><font class="red">[置顶]</font>关于开展2027年本科生集中考核转专业工作的通知</a>
              <a class="column" href="https://oa.jlu.edu.cn/defaultroot/PortalInformation!jldxList.action?channelId=179577">本科生院</a>
              <span class="time" style="color:gray">2026-12-16</span>
            </div>
            <div class="li rel"><i></i>
              <a class="font14" href="https://oa.jlu.edu.cn/defaultroot/PortalInformation!getInformation.action?id=72900975&amp;channelId=179577">关于公示吉林大学2026年度在籍及注销学生社团名单的通知</a>
              <img src="./new.gif">
              <a class="column" href="#">团委</a>
              <span class="time" style="color:green">今天&nbsp;&nbsp; 17:08</span>
            </div>
        """.trimIndent()
        val today = java.time.LocalDate.of(2026, 12, 18)
        val list = cn.jlu.schedule.data.OaNoticeParser.parseList(listHtml, today = today)
        assertEquals(2, list.size)
        assertTrue(list[0].isPinned)
        assertEquals("关于开展2027年本科生集中考核转专业工作的通知", list[0].title)
        assertEquals("2026-12-16", list[0].publishedAt)
        assertTrue(list[0].summary.contains("本科生院"))
        assertEquals("关于公示吉林大学2026年度在籍及注销学生社团名单的通知", list[1].title)
        assertEquals("2026-12-18", list[1].publishedAt)
        assertEquals("校内", list[1].category)
        assertTrue(list[1].url.contains("id=72900975"))
        assertEquals("2026-12-17", cn.jlu.schedule.data.OaNoticeParser.parseTime("昨天  14:59", today))

        val detailHtml = """
            <div class="content_box"><div class="content">
              <div class="content_t">关于公示吉林大学2026年度在籍及注销学生社团名单的通知</div>
              <div class="content_time">2026年12月18日 17:08&nbsp;&nbsp;<span>团委</span></div>
              <div class="content_font"><p>各基层团委、各学生社团：</p><p>现将名单予以公示。</p></div>
              <div class="news_aboutFile"><span id="a.pdf" title="附件1：2026年吉林大学在籍社团名单.pdf">附件1</span><br><span id="b.pdf" title="附件2：2026年吉林大学注销社团名单.pdf">附件2</span></div>
            </div></div>
        """.trimIndent()
        val d = cn.jlu.schedule.data.OaNoticeParser.parseDetail(detailHtml, "https://oa.jlu.edu.cn/defaultroot/PortalInformation!getInformation.action?id=72900975&channelId=179577")
        assertTrue(d != null)
        assertEquals("关于公示吉林大学2026年度在籍及注销学生社团名单的通知", d!!.title)
        assertTrue(d.html.contains("各基层团委"))
        assertEquals(listOf("附件1：2026年吉林大学在籍社团名单.pdf", "附件2：2026年吉林大学注销社团名单.pdf"), d.attachments)
    }

    @Test fun officialPeriodTimes() {
        val p = cn.jlu.schedule.data.defaultPeriodTimes()
        assertEquals(12, p.size)
        assertEquals("08:00", p[0].start); assertEquals("08:45", p[0].end)
        assertEquals("10:00", p[2].start); assertEquals("11:40", p[3].end)
        assertEquals("13:30", p[4].start); assertEquals("15:10", p[5].end)
        assertEquals("15:30", p[6].start); assertEquals("17:10", p[7].end)
        assertEquals("18:20", p[8].start); assertEquals("19:05", p[8].end)
        assertEquals("19:05", p[9].start); assertEquals("19:50", p[9].end)
        assertEquals("20:00", p[10].start); assertEquals("20:45", p[10].end)
        assertEquals("20:45", p[11].start); assertEquals("21:30", p[11].end)
    }

    @Test fun icsExportContainsEvents() {
        val data = Fixtures.userData()
        val sem = data.semesters.last()
        val ics = IcsBuilder.build(
            data.courses.filter { it.semesterId == sem.id },
            sem,
            data.settingsForTest(),
            data.exams
        )
        assertTrue(ics.startsWith("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("SUMMARY:数据结构"))
        assertTrue(ics.contains("SUMMARY:[考试] 离散数学Ⅱ"))
        assertTrue(ics.contains("END:VCALENDAR"))
    }

    @Test fun scheduleAdjustmentMerge() {
        val json = kotlinx.serialization.json.Json { isLenient = true }
        // 第 1 周停课（仅调整前），第 2 周调到周二 3-4 节、换教室
        val stopRow = json.parseToJsonElement("""{"KCM":"高等数学","JXBID":"J1","SKXQ":"1","KSJC":"1","JSJC":"2","SKZC":"100000000000000000","TKLXDM_DISPLAY":"停课","SQSJ":"2026-10-19 10:00:00"}""").jsonObject
        val moveRow = json.parseToJsonElement("""{"KCM":"高等数学","JXBID":"J1","SKXQ":"1","KSJC":"1","JSJC":"2","SKZC":"010000000000000000","XSKXQ":"2","XKSJC":"3","XJSJC":"4","XSKZC":"010000000000000000","XJASMC":"前卫-第三教学楼-第七阶梯","SQSJ":"2026-10-19 10:00:00"}""").jsonObject
        val adjs = listOfNotNull(ScheduleAdjust.parseRow(stopRow), ScheduleAdjust.parseRow(moveRow))
        assertEquals(2, adjs.size)
        assertEquals("停课", adjs[0].kind)
        assertEquals("调课", adjs[1].kind)
        assertEquals("第三教学楼第七阶梯", adjs[1].newLocation)
        val course = CourseSection(
            id = "c1", semesterId = "2026-2027-1", courseCode = "MATH", name = "高等数学",
            teacher = "张三", meetings = listOf(Meeting("1-16周", 1, 1, 2, "逸夫楼101", "张三")), jxbid = "J1"
        )
        val merged = ScheduleAdjust.merge(listOf(course), adjs)
        assertEquals(1, merged.size)
        val meetings = merged[0].meetings
        val cancelled = meetings.first { it.cancelled }
        assertEquals("1周", cancelled.weeksRaw)
        assertEquals(1, cancelled.weekday)
        val moved = meetings.first { it.weekday == 2 && it.startPeriod == 3 }
        assertEquals("2周", moved.weeksRaw)
        assertEquals("第三教学楼第七阶梯", moved.room)
        assertTrue(moved.note.contains("调课"))
        val remain = meetings.first { !it.cancelled && it.weekday == 1 }
        assertEquals("3-16周", remain.weeksRaw)
        assertFalse(remain.weeksRaw.startsWith("1,"))
    }

    @Test fun adjustmentWeeksParser() {
        assertEquals(listOf(1, 2, 3, 4, 5), ScheduleAdjust.parseWeeksText("1-5周"))
        assertEquals(listOf(1, 3, 5), ScheduleAdjust.parseWeeksText("1-5(单)周"))
        assertEquals(listOf(3, 5, 7), ScheduleAdjust.parseWeeksText("3,5,7"))
        assertEquals(listOf(2, 4), ScheduleAdjust.parseWeeksText("01010"))
    }

    @Test fun academicSyncBuild() {
        val json = kotlinx.serialization.json.Json { isLenient = true }
        fun obj(s: String) = json.parseToJsonElement(s).jsonObject
        val summary = obj("""{"PYFAMC":"软件工程培养方案","YQXF":"160","WCXF":"100","XKXF":"20","CZSJ":"2026-12-18 10:00:00","JSSFTG":"0","XH":"21230415"}""")
        val groups = listOf(
            obj("""{"KZH":"G1","KZM":"通识必修","YQXF":"40","WCXF":"20","SFTG":"0"}"""),
            obj("""{"KZH":"G2","KZM":"专业必修","FKZH":"G1","YQXF":"100","WCXF":"80","SFTG":"1"}""")
        )
        val courses = listOf(
            obj("""{"KCH":"M1","KCM":"高等数学","XF":"5","KZH":"G1","ZCJ":"85","KCXZDM_DISPLAY":"必修","JYXDXQ":"1","XS":"80"}"""),
            obj("""{"KCH":"M2","KCM":"线性代数","XF":"3","KZH":"G1","ZCJ":"55","KCXZDM_DISPLAY":"必修","JYXDXQ":"2","XS":"48"}"""),
            obj("""{"KCH":"M3","KCM":"数据结构","XF":"4","KZH":"G2","SFTG":"是","KCXZDM_DISPLAY":"必修","JYXDXQ":"4","XS":"64"}"""),
            obj("""{"KCH":"M4","KCM":"编译原理","XF":"3.5","KZH":"G2","KCXZDM_DISPLAY":"选修","JYXDXQ":"8","XS":"56"}""")
        )
        val res = cn.jlu.schedule.data.AcademicSync.build(summary, null, groups, courses, setOf("操作系统"))
        assertNotNull(res)
        val ov = res!!.overview
        assertEquals("软件工程培养方案", ov.planName)
        assertEquals(160.0, ov.required, 0.01)
        assertEquals(100.0, ov.earned, 0.01)
        assertEquals(20.0, ov.selecting, 0.01)
        assertEquals(75.0, ov.percent, 0.01)
        assertEquals(1, ov.tree.size)
        assertEquals("G1", ov.tree[0].id)
        assertEquals(1, ov.tree[0].children.size)
        val byName = res.courses.associateBy { it.courseName }
        assertEquals("已完成", byName["高等数学"]?.status)
        assertEquals("未通过", byName["线性代数"]?.status)
        assertEquals("已完成", byName["数据结构"]?.status)
        assertEquals("未修", byName["编译原理"]?.status)
        assertEquals("修读中", byName["操作系统"]?.status)
        assertEquals(2, res.courses.count { it.status == "未修" || it.status == "未通过" })
        assertEquals("21230415", res.studentId)
        assertEquals(8, byName["编译原理"]?.planTermIndex)
        assertEquals(56.0, byName["编译原理"]?.hours ?: 0.0, 0.01)
        assertEquals("第8学期", byName["编译原理"]?.term)
        assertEquals(1, byName["高等数学"]?.planTermIndex)
    }

    @Test fun nextTermPlanLogic() {
        // 学号第3、4位 → 入学年份
        assertEquals(2023, AcademicLogic.enrollYearFromStudentId("21230415"))
        assertEquals(2026, AcademicLogic.enrollYearFromStudentId("53260101"))
        assertNull(AcademicLogic.enrollYearFromStudentId("abc"))
        // 学期码 → 入学以来学期序号
        assertEquals(7, AcademicLogic.semesterIndex("2026-2027-1", 2023))
        assertEquals(8, AcademicLogic.semesterIndex("2026-2027-2", 2023))
        assertNull(AcademicLogic.semesterIndex("2026-2027-3", 2023))
        assertNull(AcademicLogic.semesterIndex("", 2023))
        // 下学期过滤：标注其它学期的滤掉，未标注的保留
        fun c(name: String, idx: Int, nature: String = "必修") = cn.jlu.schedule.data.AcademicCourse(
            id = name, nodeName = "专业选修", courseName = name, credits = 2.0,
            status = "未修", nature = nature, planTermIndex = idx
        )
        val list = listOf(c("下学期课", 8), c("本学期课", 7), c("未标注课", 0), c("远期课", 10))
        val recs = AcademicLogic.nextTermRecommendations(list, 8)
        assertEquals(setOf("下学期课", "未标注课"), recs.map { it.courseName }.toSet())
        // 无法确定下学期时不过滤
        assertEquals(4, AcademicLogic.nextTermRecommendations(list, null).size)
        // 按课组名查找节点（选修类别缺口）
        val tree = listOf(
            cn.jlu.schedule.data.AcademicNode("A", "专业选修", required = 10.0, earned = 4.0, selecting = 2.0, children = listOf(
                cn.jlu.schedule.data.AcademicNode("B", "模块一")
            ))
        )
        val node = AcademicLogic.findNode(tree, "专业选修")
        assertNotNull(node)
        assertEquals(4.0, AcademicLogic.gap(node!!), 0.01)
        assertEquals("B", AcademicLogic.findNode(tree, "模块一")?.id)
        assertNull(AcademicLogic.findNode(tree, "不存在"))
        // 所属类别还差 0.0 学分的选修课从下学期规划去掉；必修课与有缺口选修保留
        val gTree = listOf(
            cn.jlu.schedule.data.AcademicNode("G1", "专业选修", required = 10.0, earned = 4.0, selecting = 2.0),
            cn.jlu.schedule.data.AcademicNode("G2", "通识选修", required = 8.0, earned = 8.0, selecting = 0.0),
            cn.jlu.schedule.data.AcademicNode("G3", "专业必修", required = 30.0, earned = 30.0, selecting = 0.0)
        )
        fun e(name: String, group: String, nature: String) = cn.jlu.schedule.data.AcademicCourse(
            id = name, nodeName = group, courseName = name, credits = 2.0, status = "未修", nature = nature, planTermIndex = 8
        )
        val filtered = AcademicLogic.dropSatisfiedElectives(
            listOf(e("有缺口选修", "专业选修", "选修"), e("已满足选修", "通识选修", "选修"), e("必修课", "专业必修", "必修")),
            gTree
        )
        assertEquals(listOf("有缺口选修", "必修课"), filtered.map { it.courseName })
    }

    @Test fun groupRowsMergeRestoresRequiredCredits() {
        val json = kotlinx.serialization.json.Json { isLenient = true }
        fun obj(s: String) = json.parseToJsonElement(s).jsonObject
        val tree = listOf(
            obj("""{"KZH":"G1","KZM":"通识教育课程"}"""),
            obj("""{"KZH":"G1A","KZM":"思想政治理论","FKZH":"G1"}"""),
            obj("""{"KZH":"X9","KZM":"按名称匹配组"}""")
        )
        val completion = listOf(
            obj("""{"KZH":"G1","KZM":"通识教育课程","YQXF":"50","WCXF":"20","SFTG":"0"}"""),
            obj("""{"KZH":"G1A","KZM":"思想政治理论","FKZH":"G1","YQXF":"17","WCXF":"8","SFTG":"0"}"""),
            obj("""{"KZH":"OTHER","KZM":"按名称匹配组","YQXF":"6","WCXF":"2"}""")
        )
        val merged = cn.jlu.schedule.data.AcademicSync.mergeGroupRows(tree, completion)
        assertEquals(3, merged.size)
        val byCode = merged.associateBy { it["KZH"]?.jsonPrimitive?.content }
        assertEquals("50", byCode["G1"]?.get("YQXF")?.jsonPrimitive?.content)
        assertEquals("17", byCode["G1A"]?.get("YQXF")?.jsonPrimitive?.content)
        assertEquals("6", byCode["X9"]?.get("YQXF")?.jsonPrimitive?.content)
        val res = cn.jlu.schedule.data.AcademicSync.build(
            obj("""{"PYFAMC":"方案","YQXF":"73","WCXF":"30","XKXF":"0","CZSJ":"2026-12-18 10:00:00"}"""),
            null, merged, emptyList()
        )
        assertNotNull(res)
        val root = res!!.overview.tree.first { it.id == "G1" }
        assertEquals(50.0, root.required, 0.01)
        assertEquals(20.0, root.earned, 0.01)

        // 个人培养方案页面 kzcx 课组行仅有 ZSXDXF 要求学分（无 YQXF）时也应正确显示
        val planOnly = listOf(
            obj("""{"KZH":"P1","KZM":"专业选修课组","FKZH":"-1","ZSXDXF":"12","KZLXDM":"01"}"""),
            obj("""{"KZH":"P2","KZM":"实践课组","FKZH":"-1","ZSXDXF":"8","ZDXDXF":"2"}""")
        )
        val res2 = cn.jlu.schedule.data.AcademicSync.build(
            obj("""{"PYFAMC":"方案","YQXF":"20","WCXF":"0","XKXF":"0","CZSJ":"2026-12-18 10:00:00"}"""),
            null, planOnly, emptyList()
        )
        assertNotNull(res2)
        assertEquals(12.0, res2!!.overview.tree.first { it.id == "P1" }.required, 0.01)
        assertEquals(8.0, res2.overview.tree.first { it.id == "P2" }.required, 0.01)
    }

    @Test fun planTermAndHoursParsing() {
        // 入学年份 2023：2024-2025-1 → 第3学期；2026-2027-2 → 第8学期
        assertEquals(1 to "第1学期", cn.jlu.schedule.data.AcademicSync.parseTerm("1", 2023))
        // 学年-学期格式：2-2 = 第四学期，1-2 = 第二学期
        assertEquals(4 to "第4学期", cn.jlu.schedule.data.AcademicSync.parseTerm("2-2", 2023))
        assertEquals(2 to "第2学期", cn.jlu.schedule.data.AcademicSync.parseTerm("1-2", 2023))
        assertEquals(3 to "第3学期", cn.jlu.schedule.data.AcademicSync.parseTerm("2-1", 2023))
        assertEquals(7 to "第7学期", cn.jlu.schedule.data.AcademicSync.parseTerm("4-1", 2023))
        assertEquals(4 to "第4学期", cn.jlu.schedule.data.AcademicSync.parseTerm("2－2", 2023))
        assertEquals(4 to "第4学期", cn.jlu.schedule.data.AcademicSync.parseTerm("第2-2学期", 2023))
        assertEquals(4 to "第4学期", cn.jlu.schedule.data.AcademicSync.parseTerm("2-2,3-1", 2023))
        assertEquals(4 to "第4学期", cn.jlu.schedule.data.AcademicSync.parseTerm("4", 2023))
        assertEquals(3 to "第3学期", cn.jlu.schedule.data.AcademicSync.parseTerm("第三学期", 2023))
        assertEquals(3 to "2024-2025学年第1学期", cn.jlu.schedule.data.AcademicSync.parseTerm("2024-2025-1", 2023))
        assertEquals(8 to "2026-2027学年第2学期", cn.jlu.schedule.data.AcademicSync.parseTerm("2026-2027-2", 2023))
        val (idxFull, labelFull) = cn.jlu.schedule.data.AcademicSync.parseTerm("2026-2027学年第二学期", 2023)
        assertEquals(8, idxFull)
        assertEquals("2026-2027学年第二学期", labelFull)
        val json = kotlinx.serialization.json.Json { isLenient = true }
        fun obj(s: String) = json.parseToJsonElement(s).jsonObject
        // 仅有 *_DISPLAY 学期字段 + KCZXS 学时；无 XH 时显示文本但不过滤
        val summary = obj("""{"PYFAMC":"方案","YQXF":"10","WCXF":"0","XKXF":"0","CZSJ":"2026-12-18 10:00:00","XH":"21230415"}""")
        val rows = listOf(
            obj("""{"KCH":"A1","KCM":"课A","XF":"2","JYXDXQ_DISPLAY":"第三学期","KCZXS":"48"}"""),
            obj("""{"KCH":"A2","KCM":"课B","XF":"2","ZZXQ":"2","ZXS":"32/16"}"""),
            obj("""{"KCH":"A3","KCM":"课C","XF":"2","XNXQDM_DISPLAY":"2026-2027学年第二学期","XS":"64"}""")
        )
        val res = cn.jlu.schedule.data.AcademicSync.build(summary, null, emptyList(), rows)
        assertNotNull(res)
        val byName = res!!.courses.associateBy { it.courseName }
        assertEquals(3, byName["课A"]?.planTermIndex)
        assertEquals("第3学期", byName["课A"]?.term)
        assertEquals(48.0, byName["课A"]?.hours ?: 0.0, 0.01)
        assertEquals(2, byName["课B"]?.planTermIndex)
        assertEquals("第2学期", byName["课B"]?.term)
        assertEquals(32.0, byName["课B"]?.hours ?: 0.0, 0.01)
        assertEquals(8, byName["课C"]?.planTermIndex)
        assertEquals("第8学期", byName["课C"]?.term)
        assertEquals(64.0, byName["课C"]?.hours ?: 0.0, 0.01)
    }

    @Test fun mergeCompletionAndPlanCourses() {
        val json = kotlinx.serialization.json.Json { isLenient = true }
        fun obj(s: String) = json.parseToJsonElement(s).jsonObject
        // 学业完成课程行：有成绩/状态，无学期/学时
        val completion = listOf(
            obj("""{"KCH":"A1","KCM":"高数","XF":"5","KZH":"G1","ZCJ":"85","KCXZDM_DISPLAY":"必修"}"""),
            obj("""{"KCH":"A2","KCM":"体育","XF":"1","KZH":"G2","SFTG":"是"}""")
        )
        // 个人培养方案课程行：有 XDXQ 学期（2-2=第4学期，1-2=第2学期）和 XS 学时，无成绩
        val plan = listOf(
            obj("""{"KCH":"A1","KCM":"高数","XF":"5","KZH":"G1","XDXQ":"2-2","XS":"80","KCXZDM_DISPLAY":"必修"}"""),
            obj("""{"KCH":"A2","KCM":"体育","XF":"1","KZH":"G2","XDXQ":"1-2","XS":"32"}"""),
            obj("""{"KCH":"A3","KCM":"选修课","XF":"2","KZH":"G2","XDXQ":"2-1","XS":"32"}""")
        )
        val merged = cn.jlu.schedule.data.AcademicSync.mergeCourseRows(completion, plan)
        assertEquals(3, merged.size)
        val res = cn.jlu.schedule.data.AcademicSync.build(
            obj("""{"PYFAMC":"方案","YQXF":"8","WCXF":"6","XKXF":"0","CZSJ":"2026-12-18 10:00:00"}"""),
            null, emptyList(), merged
        )
        assertNotNull(res)
        val byName = res!!.courses.associateBy { it.courseName }
        assertEquals("已完成", byName["高数"]?.status)
        assertEquals("已完成", byName["体育"]?.status)
        assertEquals("未修", byName["选修课"]?.status)
        assertEquals(4, byName["高数"]?.planTermIndex)
        assertEquals("第4学期", byName["高数"]?.term)
        assertEquals(80.0, byName["高数"]?.hours ?: 0.0, 0.01)
        assertEquals(2, byName["体育"]?.planTermIndex)
        assertEquals("第2学期", byName["体育"]?.term)
        assertEquals(3, byName["选修课"]?.planTermIndex)
        assertEquals(32.0, byName["选修课"]?.hours ?: 0.0, 0.01)
        // 下学期（第3学期）过滤：只留 选修课（A3）
        val recs = AcademicLogic.nextTermRecommendations(res.courses, 3)
        assertEquals(setOf("选修课"), recs.map { it.courseName }.toSet())
    }

    @Test fun reminderLogic() {
        val data = Fixtures.userData()
        val settings = cn.jlu.schedule.data.SettingsData(
            classReminderEnabled = true, classReminderMinutes = 10, examReminderEnabled = false
        )
        val now = LocalDateTime.of(2026, 9, 7, 7, 0)
        val next = cn.jlu.schedule.data.ReminderLogic.nextReminder(data, settings, now)
        assertNotNull(next)
        assertEquals("class", next!!.kind)
        assertEquals(LocalDateTime.of(2026, 9, 7, 7, 50), next.triggerAt)
        assertTrue(next.title.startsWith("上课提醒"))
        assertTrue(next.body.contains("10 分钟后上课"))
        // 提醒时间已过则跳到下一节课前提醒（第三节 10:00 → 09:50）
        val next2 = cn.jlu.schedule.data.ReminderLogic.nextReminder(data, settings, LocalDateTime.of(2026, 9, 7, 7, 55))
        assertNotNull(next2)
        assertEquals(LocalDateTime.of(2026, 9, 7, 9, 50), next2!!.triggerAt)
        // 考试前提醒
        val examUser = data.copy(exams = listOf(
            cn.jlu.schedule.data.Exam("e1", Fixtures.SEM_ID, "高等数学", "2026-09-10 09:00", "2026-09-10 11:00", "逸夫楼 A101", "12")
        ))
        val examSettings = cn.jlu.schedule.data.SettingsData(classReminderEnabled = false, examReminderEnabled = true, examReminderMinutes = 30)
        val ex = cn.jlu.schedule.data.ReminderLogic.nextReminder(examUser, examSettings, LocalDateTime.of(2026, 9, 10, 8, 0))
        assertNotNull(ex)
        assertEquals("exam", ex!!.kind)
        assertEquals(LocalDateTime.of(2026, 9, 10, 8, 30), ex.triggerAt)
        assertTrue(ex.title.contains("考试提醒"))
        assertTrue(ex.body.contains("座位 12"))
        // 未开启提醒时不产生提醒
        assertNull(cn.jlu.schedule.data.ReminderLogic.nextReminder(data, cn.jlu.schedule.data.SettingsData(), now))
    }

    @Test fun textbookFixedItems() {
        val items = cn.jlu.schedule.data.TEXTBOOK_EVAL_ITEMS
        assertEquals(8, items.size)
        assertEquals(100, items.sumOf { it.maxScore })
        assertEquals(listOf(15, 15, 15, 15, 10, 10, 10, 10), items.map { it.maxScore })
    }

    @Test fun academicTreeCollapseExpand() {
        val tree = listOf(
            cn.jlu.schedule.data.AcademicNode("A", "根", children = listOf(
                cn.jlu.schedule.data.AcademicNode("B", "子组", children = listOf(
                    cn.jlu.schedule.data.AcademicNode("C", "叶子")
                ))
            ))
        )
        assertEquals(listOf("A"), AcademicLogic.visibleFlat(tree, emptySet()).map { it.node.id })
        assertEquals(listOf("A", "B"), AcademicLogic.visibleFlat(tree, setOf("A")).map { it.node.id })
        assertEquals(listOf("A", "B", "C"), AcademicLogic.visibleFlat(tree, setOf("A", "B")).map { it.node.id })
    }

    @Test fun textbookSyncParsing() {
        val json = kotlinx.serialization.json.Json { isLenient = true }
        fun obj(s: String) = json.parseToJsonElement(s).jsonObject
        val rows = listOf(
            obj("""{"KCH":"MATH1","KCM":"高等数学","JCBH":"B001","SM":"高等数学（上册）","ISBN":"9787040561272","XJYJCTXZ_DISPLAY":"主用教材","ZZ_DISPLAY":"张三","XNXQDM":"2026-2027-1"}"""),
            obj("""{"KCH":"CS01","KCM":"数据结构","SM":"数据结构（第3版）","ISBN":"9787302521266","XJYJCTXZ_DISPLAY":"辅用教材","CBSMC":"高等教育出版社"}""")
        )
        val books = cn.jlu.schedule.data.TextbookSync.buildTextbooks("2026-2027-1", rows)
        assertEquals(2, books.size)
        assertEquals("高等数学", books[0].courseName)
        assertEquals("高等数学（上册）", books[0].bookName)
        assertEquals("9787040561272", books[0].isbn)
        assertEquals("主用教材", books[0].nature)
        assertEquals("张三", books[0].author)
        assertEquals("2026-2027-1", books[0].semester)
        assertEquals("辅用教材", books[1].nature)

        val evalRows = listOf(
            obj("""{"JCPJWID":"W1","XNXQDM":"2026-2027-1","KCM":"高等数学","SM":"高等数学（上册）","ISBN":"9787040561272","SKJS":"张三","ZT":"0"}"""),
            obj("""{"JCPJWID":"W2","XNXQDM":"2026-2027-1","KCM":"数据结构","SM":"数据结构（第3版）","ISBN":"9787302521266","SKJS":"李四","ZT":"1"}""")
        )
        val tasks = cn.jlu.schedule.data.TextbookSync.buildEvalTasks("2026-2027-1", evalRows)
        assertEquals(2, tasks.size)
        assertEquals("W1", tasks[0].wid)
        assertEquals("未评价", tasks[0].status)
        assertEquals("已评价", tasks[1].status)
        assertEquals("李四", tasks[1].teacher)
    }

    @Test fun gradeYearFromStudentInfo() {
        assertEquals(2023, AcademicLogic.gradeYearFromText("2023级"))
        assertEquals(2024, AcademicLogic.gradeYearFromText("2024"))
        assertEquals(2023, AcademicLogic.gradeYearFromText("大三", "2025-2026-1"))
        assertEquals(2024, AcademicLogic.gradeYearFromText("大二", "2025-2026-2"))
        assertNull(AcademicLogic.gradeYearFromText(""))
        // 降级后以「现在年级」为准：学号 2023 级，现在年级 2024 级，2026-2027-1 → 第5学期，下一学期第6学期
        val term = "2026-2027-1"
        val byGrade = AcademicLogic.gradeYearFromText("2024级")!!
        assertEquals(5, AcademicLogic.semesterIndex(term, byGrade))
        assertEquals(6, AcademicLogic.semesterIndex(term, byGrade)!! + 1)
        assertEquals(2023, AcademicLogic.enrollYearFromStudentId("21230415"))
    }

    @Test fun collegeOfficialSiteMapping() {
        assertEquals("https://csw.jlu.edu.cn/", cn.jlu.schedule.data.collegeSiteUrl("软件学院"))
        assertEquals("https://ccst.jlu.edu.cn/", cn.jlu.schedule.data.collegeSiteUrl("计算机学院"))
        assertEquals("https://sg.jlu.edu.cn/", cn.jlu.schedule.data.collegeSiteUrl("吉林大学商学与管理学院"))
        assertNull(cn.jlu.schedule.data.collegeSiteUrl("不存在的学院"))
        val src = cn.jlu.schedule.data.collegeNoticeSource("软件学院")
        assertNotNull(src)
        assertEquals("学院", src!!.category)
        assertEquals("https://csw.jlu.edu.cn/", src.listUrl)
        assertTrue(cn.jlu.schedule.data.knownCollegeNames.contains("软件学院"))
        assertTrue(cn.jlu.schedule.data.knownCollegeNames.contains("计算机科学与技术学院"))
        assertFalse(cn.jlu.schedule.data.knownCollegeNames.contains("计算机学院"))
    }

    @Test fun collegeNoticeListParsingSupportsRelativeLinksAndDates() {
        val source = cn.jlu.schedule.data.NoticeSource("college", "软件学院", "学院", "https://csw.jlu.edu.cn/")
        val homeHtml = """
            <ul>
              <li><span class="time">11-04</span> <a href="info/1009/8651.htm">第18届蓝桥杯大赛报名通知</a></li>
              <li><span class="time">12-18</span> <a href="info/1009/9001.htm">软件学院关于课程调整的通知</a></li>
            </ul>
        """.trimIndent()
        val homeList = cn.jlu.schedule.data.NoticeRepository.parseNoticeListHtml(
            homeHtml, source, "https://csw.jlu.edu.cn/", LocalDate.of(2026, 12, 19)
        )
        assertEquals(2, homeList.size)
        val first = homeList.first { it.url.endsWith("8651.htm") }
        assertEquals("https://csw.jlu.edu.cn/info/1009/8651.htm", first.url)
        assertEquals("2026-11-04", first.publishedAt)
        assertEquals("学院", first.category)
        assertEquals("软件学院", first.source)
        // 当前日期 12-19，列表日期 12-18 属于当年
        val second = homeList.first { it.url.endsWith("9001.htm") }
        assertEquals("2026-12-18", second.publishedAt)
        // 年初看到上一年年末的月-日日期时应回退一年
        assertEquals(
            "2025-12-30",
            cn.jlu.schedule.data.NoticeRepository.parseNoticeDate("12-30", LocalDate.of(2026, 1, 5))
        )

        val listHtml = """
            <ul>
              <li><span class="time"> 2025-12-01</span><div class="title"><a href="../info/1009/8158.htm" title="关于申报 2025 年奖励计划的通知">关于申报 2025 年奖励计划的通知</a></div></li>
            </ul>
        """.trimIndent()
        val listPage = cn.jlu.schedule.data.NoticeRepository.parseNoticeListHtml(
            listHtml, source, "https://csw.jlu.edu.cn/index/xytz_.htm", LocalDate.of(2026, 12, 19)
        )
        assertEquals(1, listPage.size)
        assertEquals("https://csw.jlu.edu.cn/info/1009/8158.htm", listPage[0].url)
        assertEquals("2025-12-01", listPage[0].publishedAt)
        assertTrue(listPage[0].title.contains("关于申报"))
    }

    @Test fun sportsVenueParamsAndUserIdParsing() {
        val defaults = SettingsData()
        assertEquals("26", defaults.sportsClubId)
        val parse = { s: String -> cn.jlu.schedule.ui.normalizeSportsUserId(s) }
        assertEquals("abc123", parse("https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?clubId=26&userId=abc123"))
        assertEquals("abc123", parse("https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?userId=abc123&clubId=26"))
        assertEquals("abc123", parse("https://ss.jlu.edu.cn/easyserpApp/index.html#/branch/abc123"))
        assertEquals("abc123", parse("https://ss.jlu.edu.cn/easyserpApp/index.html#/branch/abc123?from=wx"))
        assertEquals("abc+123", parse("https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?clubId=26&userid=abc%2B123"))
        assertEquals("xyz789", parse("https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?loginCode=xyz789"))
        assertEquals("abc123", parse("  \"https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?clubId=26&userId=abc123\"  "))
        assertEquals("plain-code", parse("  plain-code  "))
        assertEquals("", parse(""))
    }

    @Test fun casTicketExtractionSupportsRedirectAndScript() {
        assertEquals("ST-123-abc", cn.jlu.schedule.auth.extractCasTicket("https://libseat.jlu.edu.cn/pages/user/auth?ticket=ST-123-abc"))
        assertEquals("ST-456-xyz", cn.jlu.schedule.auth.extractCasTicket("Location: https://libseat.jlu.edu.cn/pages/user/auth?ticket=ST-456-xyz&x=1"))
        assertEquals("ST-789", cn.jlu.schedule.auth.extractCasTicket("window.location.href='https://libseat.jlu.edu.cn/pages/user/auth?ticket=ST-789';"))
        assertNull(cn.jlu.schedule.auth.extractCasTicket("https://cas.jlu.edu.cn/tpass/login?service=https%3A%2F%2Flibseat.jlu.edu.cn%2Fpages%2Fuser%2Fauth"))
    }

    @Test fun librarySeatReservationConflictDetection() {
        val existing = listOf(
            cn.jlu.schedule.data.LibrarySeatReservation(
                id = "1", user = "张三", startTime = "2026-12-19 14:00:00", endTime = "2026-12-19 16:00:00", status = "IN_USE"
            )
        )
        assertTrue(cn.jlu.schedule.data.librarySeatReservationConflicts(existing, "2026-12-19", "15:00", "17:00"))
        assertTrue(cn.jlu.schedule.data.librarySeatReservationConflicts(existing, "2026-12-19", "13:00", "14:30"))
        assertFalse(cn.jlu.schedule.data.librarySeatReservationConflicts(existing, "2026-12-19", "16:00", "18:00"))
        assertFalse(cn.jlu.schedule.data.librarySeatReservationConflicts(existing, "2026-12-19", "12:00", "14:00"))
        assertFalse(cn.jlu.schedule.data.librarySeatReservationConflicts(existing, "2026-12-20", "14:30", "15:30"))
    }

    @Test fun appUpdaterParsesReleaseAndComparesVersions() {
        val json = """
            {"tag_name":"v1.6.24","name":"jlu学习助手 v1.6.24","body":"更新说明","assets":[
              {"name":"StudyHelper-v1.6.24-debug.apk","browser_download_url":"https://example.com/debug.apk","size":10},
              {"name":"StudyHelper-v1.6.24-release.apk","browser_download_url":"https://example.com/release.apk","size":99}
            ]}
        """.trimIndent()
        val info = cn.jlu.schedule.data.AppUpdater.parseLatestRelease(json)
        assertNotNull(info)
        assertEquals("1.6.24", info!!.versionName)
        assertEquals("https://example.com/release.apk", info.apkUrl)
        assertEquals(99L, info.apkSize)
        assertEquals("更新说明", info.notes)
        assertTrue(cn.jlu.schedule.data.AppUpdater.isNewerVersion("1.6.23", "v1.6.24"))
        assertFalse(cn.jlu.schedule.data.AppUpdater.isNewerVersion("1.6.24", "v1.6.24"))
        assertFalse(cn.jlu.schedule.data.AppUpdater.isNewerVersion("1.7.0", "v1.6.24"))
        assertNull(cn.jlu.schedule.data.AppUpdater.parseLatestRelease("{}"))
    }

    @Test fun widgetDayItemsSupportDateOffset() {
        val u = Fixtures.userData()
        val examDay = cn.jlu.schedule.widget.ScheduleWidgetData.itemsForDate(u, SettingsData(), LocalDate.of(2026, 9, 10))
        assertTrue(examDay.any { it.title.contains("离散数学") && it.title.contains("考试") })
        val otherDay = cn.jlu.schedule.widget.ScheduleWidgetData.itemsForDate(u, SettingsData(), LocalDate.of(2026, 9, 13))
        assertTrue(otherDay.isEmpty())
    }

    @Test fun weekTimetableDataBuildsWeekGrid() {
        val u = Fixtures.userData()
        val today = LocalDate.of(2026, 9, 7)
        val plan = cn.jlu.schedule.widget.WeekTimetableData.build(u, SettingsData(), 0, today)!!
        assertEquals(1, plan.week)
        assertEquals(1, plan.currentWeek)
        assertEquals(7, plan.dates.size)
        assertEquals(12, plan.periods.size)
        val math1 = plan.cells[1 to 1]
        assertNotNull(math1)
        assertTrue(math1!!.title.contains("高等数学"))
        assertTrue(math1.showText)
        val math2 = plan.cells[1 to 2]
        assertNotNull(math2)
        assertFalse(math2!!.showText)
        assertEquals(math1.color, math2.color)
        assertNotNull(plan.cells[1 to 3])
        assertNotNull(plan.cells[1 to 4])
        val cs = plan.cells[2 to 1]
        assertNotNull(cs)
        assertTrue(cs!!.title.contains("数据结构"))
        assertNull(plan.cells[3 to 1])
        val next = cn.jlu.schedule.widget.WeekTimetableData.build(u, SettingsData(), 1, today)!!
        assertEquals(2, next.week)
        assertNotNull(next.cells[1 to 1])
        val prevClamped = cn.jlu.schedule.widget.WeekTimetableData.build(u, SettingsData(), -5, today)!!
        assertEquals(1, prevClamped.week)
        // 当周考试映射到周四节次网格，并进入详情列表
        val examCell = plan.cells[4 to 2]
        assertNotNull(examCell)
        assertTrue(examCell!!.title.contains("考"))
        assertTrue(plan.details.any { it.title.contains("离散数学") && it.title.contains("考试") && it.subtitle.contains("逸夫楼 A101") && it.subtitle.contains("座位 12") })
        assertTrue(plan.details.any { it.title.contains("高等数学") && it.subtitle.contains("逸夫楼101") && it.subtitle.contains("张三") })
    }

    @Test fun widgetTodayItemsCombineCoursesExamAndEvents() {
        val u = Fixtures.userData().copy(
            events = listOf(
                cn.jlu.schedule.data.ScheduleEvent(
                    "ev1", Fixtures.SEM_ID, "社团活动", "2026-09-07", "12:00", "13:00", "活动中心", ""
                )
            )
        )
        val monday = LocalDate.of(2026, 9, 7)
        val items = cn.jlu.schedule.widget.ScheduleWidgetData.todayItems(u, SettingsData(), monday)
        assertTrue(items.any { it.title == "高等数学" })
        assertTrue(items.any { it.title == "大学物理" })
        assertTrue(items.any { it.title.contains("社团活动") })
        val thursday = cn.jlu.schedule.widget.ScheduleWidgetData.todayItems(u, SettingsData(), LocalDate.of(2026, 9, 10))
        assertTrue(thursday.any { it.title.contains("离散数学") && it.title.contains("考试") })
        val emptyDay = cn.jlu.schedule.widget.ScheduleWidgetData.todayItems(u, SettingsData(), LocalDate.of(2026, 9, 13))
        assertTrue(emptyDay.isEmpty())
    }

    @Test fun oaSearchListResolvesRelativeHref() {
        val html = """
            <DIV class="li rel"><I></I>
              <A class="font14" href="PortalInformation!getInformation.action?id=72090316&channelId=179577">关于做好2027年春季学期本科生排课、选课工作的通知</A>
              <A class="column" href="#">本科生院</A>
              <SPAN class="time">2026-11-17</SPAN>
            </DIV>
        """.trimIndent()
        val list = cn.jlu.schedule.data.OaNoticeParser.parseList(
            html,
            "https://oa.jlu.edu.cn/defaultroot/PortalInformation!jldxList.action?searchnr=x&searchlx=0&startPage=1"
        )
        assertEquals(1, list.size)
        assertTrue(list[0].url.startsWith("https://oa.jlu.edu.cn/defaultroot/PortalInformation!getInformation.action"))
        assertEquals("本科生院", list[0].summary.split(" · ").first())
    }

    @Test fun storageCompaction() {
        val notices = (1..550).map { i ->
            cn.jlu.schedule.data.Notice(
                id = "n$i", source = "s", category = "c", title = "t$i", url = "https://example.com/$i",
                publishedAt = "2026-12-01", contentHtml = "<p>x</p>".repeat(50), fetchedAt = i.toLong()
            )
        }
        val data = UserData(
            notices = notices,
            historicalNotices = (1..220).map { i ->
                cn.jlu.schedule.data.Notice(
                    id = "h$i", source = "s", category = "c", title = "h$i", url = "https://example.com/h/$i",
                    publishedAt = "2026-01-01", contentHtml = "<p>h</p>", fetchedAt = 0L
                )
            },
            classroomResults = listOf(cn.jlu.schedule.data.ClassroomRoom("A", "101")),
            evalLogs = (1..150).map { cn.jlu.schedule.data.EvalLog("l$it", "t", "x", "r") },
            hiddenCourseIds = (1..600).map { "c$it" }
        )
        val compact = cn.jlu.schedule.data.compactUserDataForStorage(data)
        assertEquals(500, compact.notices.size)
        assertEquals(50, compact.notices.count { it.contentHtml.isNotEmpty() })
        assertEquals(200, compact.historicalNotices.size)
        assertTrue(compact.historicalNotices.all { it.contentHtml.isEmpty() })
        assertTrue(compact.classroomResults.isEmpty())
        assertEquals(20, compact.evalLogs.size)
        assertEquals(500, compact.hiddenCourseIds.size)
        assertEquals(500, compact.notices.map { it.url }.distinct().size)
    }

    private fun cn.jlu.schedule.data.UserData.settingsForTest() = cn.jlu.schedule.data.defaultPeriodTimes()

/** 单元测试用的最小夹具（不依赖应用内演示数据）。 */
private object Fixtures {
    const val SEM_ID = "2026-2027-1"

    fun semester() = Semester(SEM_ID, "2026-2027学年第1学期", "2026-09-07", 18, true)

    fun userData(): UserData {
        val sem = semester()
        val courses = listOf(
            CourseSection(
                id = "c1", semesterId = SEM_ID, courseCode = "MATH", name = "高等数学",
                teacher = "张三", credits = 5.0, meetings = listOf(
                    Meeting("1-16周", 1, 1, 2, "逸夫楼101", "张三"),
                    Meeting("1-16周", 3, 3, 4, "逸夫楼101", "张三")
                )
            ),
            CourseSection(
                id = "c2", semesterId = SEM_ID, courseCode = "PHYS", name = "大学物理",
                teacher = "王五", credits = 3.0, meetings = listOf(
                    Meeting("1-16周", 1, 3, 4, "第三教学楼201", "王五")
                )
            ),
            CourseSection(
                id = "c3", semesterId = SEM_ID, courseCode = "CS", name = "数据结构",
                teacher = "李四", credits = 4.0, meetings = listOf(
                    Meeting("1-16周", 2, 1, 2, "第三教学楼301", "李四")
                )
            )
        )
        val grades = listOf(
            GradeRecord("g1", "2026-2027-1", "MATH", "高等数学", 5.0, 85.0, "85", 3.6, "必修", true),
            GradeRecord("g2", "2026-2027-1", "CS", "数据结构", 4.0, 92.0, "92", 4.0, "必修", true),
            GradeRecord("g3", "2025-2026-2", "PHYS", "大学物理", 3.0, 55.0, "55", 0.0, "必修", false)
        )
        val academic = AcademicOverview(
            planName = "测试培养方案",
            required = 160.0, earned = 100.0, selecting = 10.0, percent = 68.75,
            calcTime = "2026-12-18 10:00:00"
        )
        val academicCourses = listOf(
            AcademicCourse("a1", "专业必修", "高等数学", 4.0, status = "未通过", nature = "必修"),
            AcademicCourse("a2", "专业必修", "线性代数", 3.0, status = "未修", nature = "必修"),
            AcademicCourse("a3", "通识选修", "音乐鉴赏", 2.0, status = "未修", nature = "选修")
        )
        return UserData(
            account = Account("test", "test", "测试用户", "21230415"),
            semesters = listOf(sem),
            currentSemesterId = SEM_ID,
            courses = courses,
            exams = listOf(Exam("e1", SEM_ID, "离散数学Ⅱ", "2026-09-10 09:00", "2026-09-10 11:00", "逸夫楼 A101", "12")),
            grades = grades,
            academic = academic,
            academicCourses = academicCourses
        )
    }
}
}
class TeachEvalLogicTest {
    @Test fun requestEncryptionMatchesWebProtocol() {
        // 期望值由离线 HAR 相同算法（AES-128-ECB + PKCS7 + "d^PrEK&c" 后缀）生成
        assertEquals(
            "qBldSt1dI1uF1B8L4OkpZ5PWPZI0SWI/Wuz4i72CUBb7XLrW7LoAGuS0i8N9jYHI",
            TeachEvalCrypto.encryptRequest("{\"SystemParams\":{},\"RequestParams\":{}}")
        )
        assertEquals("3bheBStcLVz6/SPwobazBw==", TeachEvalCrypto.encryptRequest("hello"))
    }

    @Test fun rsaAuthKeyUsesPkcs1AndHexFormat() {
        val kp = java.security.KeyPairGenerator.getInstance("RSA")
        kp.initialize(1024)
        val pair = kp.generateKeyPair()
        val pub = pair.public as java.security.interfaces.RSAPublicKey
        val hex = TeachEvalCrypto.rsaEncryptHex(
            "2625861&55250210",
            pub.publicExponent.toString(16),
            pub.modulus.toString(16)
        )
        assertEquals(256, hex.length)
        assertTrue(hex.all { it in '0'..'9' || it in 'a'..'f' })
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, pair.private)
        val plain = String(cipher.doFinal(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()))
        assertEquals("2625861&55250210", plain)
    }

    @Test fun scoreTemplateAndHighReasonThreshold() {
        val rule = TeachEvalScoring.ReasonRule(
            minScore = 70, minInclude = true,
            maxScore = 95, maxInclude = true
        )
        val maxes = listOf(20, 15, 15, 20, 10, 10, 10)
        val scores = TeachEvalScoring.chooseItemScores(listOf(19, 15, 14, 19, 9, 9, 9), maxes)
        assertEquals(listOf(19, 15, 14, 19, 9, 9, 9), scores)
        assertEquals(94, scores.sum())
        assertFalse(TeachEvalScoring.needsEvaluateReason(94, rule))
        assertTrue(TeachEvalScoring.needsEvaluateReason(95, rule))
        assertTrue(TeachEvalScoring.needsHighReason(96, rule))
        // 模板项少于评分题时沿用最后一项，且不超过每题上限
        assertEquals(listOf(20, 15, 15, 20, 10, 10, 10), TeachEvalScoring.chooseItemScores(listOf(70), maxes))
        val reason = TeachEvalScoring.buildEvaluateReason("", true, rule)
        assertEquals("", reason)
        assertEquals("教学认真负责", TeachEvalScoring.buildEvaluateReason(" 教学认真负责 ", true, rule))
    }
}