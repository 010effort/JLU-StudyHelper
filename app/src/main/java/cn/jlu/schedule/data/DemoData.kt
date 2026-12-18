package cn.jlu.schedule.data

object DemoData {
    const val SEM_ID = "2026-2027-1"
    const val SEM_NAME = "2026-2027学年第1学期"
    const val PREV_ID = "2025-2026-2"
    const val PREV2_ID = "2025-2026-1"

    fun userData(): UserData {
        val semesters = listOf(
            Semester(PREV2_ID, "2025-2026学年第1学期", "2025-09-08", 18, false),
            Semester(PREV_ID, "2025-2026学年第2学期", "2026-03-02", 18, false),
            Semester(SEM_ID, SEM_NAME, "2026-09-07", 18, true)
        )

        val courses = listOf(
            CourseSection("c1", SEM_ID, "ae22551023", "计算思维", "郭老师", 2.0, "必修", listOf(
                Meeting("1-8周", 5, 5, 6, "逸夫楼 A201", "郭老师")
            )),
            CourseSection("c2", SEM_ID, "ae22LD2001", "劳动教育", "李老师", 2.0, "必修", listOf(
                Meeting("1-8周", 4, 7, 8, "萃文楼 108", "李老师")
            )),
            CourseSection("c3", SEM_ID, "ae22391007", "形势与政策Ⅲ", "刘老师", 1.0, "必修", listOf(
                Meeting("1-8周", 3, 7, 8, "敬信楼 F101", "刘老师")
            )),
            CourseSection("c4", SEM_ID, "ae22911209", "高级英语视听说II", "张老师", 2.0, "必修", listOf(
                Meeting("1-16周", 3, 5, 6, "外语楼 305", "张老师")
            )),
            CourseSection("c5", SEM_ID, "ae22552003", "数据结构", "虞老师", 4.0, "必修", listOf(
                Meeting("1-16周", 1, 1, 2, "逸夫楼 A101", "虞老师"),
                Meeting("1-16周", 3, 3, 4, "逸夫楼 A101", "虞老师")
            )),
            CourseSection("c6", SEM_ID, "ae22931103", "微积分AⅢ", "侯老师", 5.0, "必修", listOf(
                Meeting("1-16周", 2, 1, 2, "敬信楼 F201", "侯老师"),
                Meeting("1-16周", 4, 1, 2, "敬信楼 F201", "侯老师")
            )),
            CourseSection("c7", SEM_ID, "ae22551003", "离散数学Ⅱ", "刘老师", 3.0, "必修", listOf(
                Meeting("1-16周", 1, 3, 4, "萃文楼 201", "刘老师"),
                Meeting("1-16周", 4, 3, 4, "萃文楼 201", "刘老师")
            )),
            CourseSection("c8", SEM_ID, "ae22551004", "计算机组成原理", "曲老师", 4.0, "必修", listOf(
                Meeting("1-16周", 2, 3, 4, "逸夫楼 A202", "曲老师"),
                Meeting("1-16周", 5, 3, 4, "逸夫楼 A202", "曲老师")
            )),
            CourseSection("c9", SEM_ID, "ae22553002", "面向对象程序课程设计", "朱老师", 2.0, "必修", listOf(
                Meeting("9-16周", 3, 9, 10, "计算机楼 401", "朱老师")
            )),
            CourseSection("c10", SEM_ID, "ae22391003", "马克思主义基本原理", "张老师", 3.0, "必修", listOf(
                Meeting("1-16周", 2, 7, 8, "第三教学楼 301", "张老师")
            )),
            CourseSection("c11", SEM_ID, "ae22921003", "体育Ⅲ", "项老师", 1.0, "必修", listOf(
                Meeting("1-16周(单)", 5, 7, 8, "中心校区体育场", "项老师")
            ))
        )

        val exams = listOf(
            Exam("e1", SEM_ID, "离散数学Ⅱ", "2026-12-22 09:00", "2026-12-22 11:00", "萃文楼 201", "12", "闭卷"),
            Exam("e2", SEM_ID, "微积分AⅢ", "2026-12-24 14:00", "2026-12-24 16:00", "敬信楼 F201", "08", "闭卷"),
            Exam("e3", SEM_ID, "数据结构", "2026-12-28 09:00", "2026-12-28 11:00", "逸夫楼 A101", "21", "闭卷"),
            Exam("e4", SEM_ID, "马克思主义基本原理", "2026-12-30 14:00", "2026-12-30 16:00", "第三教学楼 301", "05", "开卷"),
            Exam("e5", SEM_ID, "高级英语视听说II", "2027-01-05 10:00", "", "外语楼 305", "待定", "口试")
        )

        val grades = listOf(
            GradeRecord("g1", "2025-2026-1", "ae1101", "高等数学AⅠ", 5.0, 92.0, "92", 4.0, "必修"),
            GradeRecord("g2", "2025-2026-1", "ae1102", "线性代数A", 3.0, 88.0, "88", 3.6, "必修"),
            GradeRecord("g3", "2025-2026-1", "ae1103", "程序设计基础", 4.0, 95.0, "95", 4.0, "必修"),
            GradeRecord("g4", "2025-2026-1", "ae1104", "大学英语BⅠ", 2.0, 85.0, "85", 3.4, "必修"),
            GradeRecord("g5", "2025-2026-1", "ae1105", "思想道德与法治", 3.0, 90.0, "90", 3.8, "必修"),
            GradeRecord("g6", "2025-2026-1", "ae1106", "体育Ⅰ", 1.0, 89.0, "89", 3.7, "必修"),
            GradeRecord("g7", "2025-2026-1", "ae1107", "大学物理AⅠ", 4.0, 76.0, "76", 2.7, "必修"),
            GradeRecord("g8", "2025-2026-2", "ae1201", "高等数学AⅡ", 5.0, 86.0, "86", 3.5, "必修"),
            GradeRecord("g9", "2025-2026-2", "ae1202", "大学物理AⅡ", 3.5, 81.0, "81", 3.1, "必修"),
            GradeRecord("g10", "2025-2026-2", "ae1203", "面向对象程序设计", 4.0, 58.0, "58", 0.0, "必修", passed = false),
            GradeRecord("g11", "2025-2026-2", "ae1204", "大学英语BⅡ", 2.0, 84.0, "84", 3.3, "必修"),
            GradeRecord("g12", "2025-2026-2", "ae1205", "体育Ⅱ", 1.0, 91.0, "91", 3.9, "必修"),
            GradeRecord("g13", "2025-2026-2", "ae1206", "中国近现代史纲要", 3.0, 87.0, "87", 3.6, "必修"),
            GradeRecord("g14", "2025-2026-2", "ae1207", "计算机科学导论", 2.0, 93.0, "93", 4.0, "限选"),
            GradeRecord("g15", "2025-2026-2", "ae1208", "创新创业基础", 1.5, 82.0, "82", 3.2, "任选")
        )

        val textbooks = listOf(
            Textbook("t1", SEM_ID, "ae22551023", "计算思维", "6ef66349", "计算思维和科学计算讲义", "", "主用教材", "自编讲义", "", "计算思维导论[9787040362183]", "郭老师"),
            Textbook("t2", SEM_ID, "ae22LD2001", "劳动教育", "9787040561272", "劳动通论（第二版）", "9787040561272", "主用教材", "", "", "", "李老师"),
            Textbook("t3", SEM_ID, "ae22391007", "形势与政策Ⅲ", "aee77dc1", "世界经济发展概述", "9787569263992", "辅用教材", "", "", "", "刘老师"),
            Textbook("t4", SEM_ID, "ae22911209", "高级英语视听说II", "fd793002", "高级英语视听综合教程 学生用书（上册）", "9787544635394", "主用教材", "", "", "", "张老师"),
            Textbook("t5", SEM_ID, "ae22552003", "数据结构", "9787040467871", "数据结构（第3版）", "9787040467871", "主用教材", "", "", "", "虞老师"),
            Textbook("t6", SEM_ID, "ae22931103", "微积分AⅢ", "9787040553994", "大学数学——微积分（第四版）（下册）", "9787040553994", "主用教材", "", "", "", "侯老师"),
            Textbook("t7", SEM_ID, "ae22931103", "微积分AⅢ", "9787040554007", "大学数学——微积分习题课教程（第四版）（下册）", "9787040554007", "辅用教材", "", "", "", "侯老师"),
            Textbook("t8", SEM_ID, "ae22551003", "离散数学Ⅱ", "9787040330540", "离散数学结构（第2版）", "9787040330540", "主用教材", "", "", "", "刘老师"),
            Textbook("t9", SEM_ID, "ae22551004", "计算机组成原理", "9787040545180", "计算机组成原理（第3版）", "9787040545180", "主用教材", "", "", "", "曲老师"),
            Textbook("t10", SEM_ID, "ae22553002", "面向对象程序课程设计", "3854adef", "C++程序设计教程（第3版）（通用版）", "9787302521266", "主用教材", "", "", "", "朱老师"),
            Textbook("t11", SEM_ID, "ae22391003", "马克思主义基本原理", "9787040599008", "马克思主义基本原理", "9787040599008", "主用教材", "", "", "", "张老师"),
            Textbook("t12", SEM_ID, "ae22921003", "体育Ⅲ", "9787516532324", "大学体育与健康（第2版）", "9787516532324", "主用教材", "", "", "", "项老师")
        )

        val textbookEval = listOf(
            TextbookEvalTask("w1", SEM_NAME, "计算思维", "计算思维和科学计算讲义", "", "郭老师", "未评价"),
            TextbookEvalTask("w2", SEM_NAME, "劳动教育", "劳动通论（第二版）", "9787040561272", "李老师", "未评价"),
            TextbookEvalTask("w3", SEM_NAME, "高级英语视听说II", "高级英语视听综合教程 学生用书（上册）", "9787544635394", "张老师", "未评价"),
            TextbookEvalTask("w4", SEM_NAME, "数据结构", "数据结构（第3版）", "9787040467871", "虞老师", "未评价"),
            TextbookEvalTask("w5", SEM_NAME, "微积分AⅢ", "大学数学——微积分（第四版）（下册）", "9787040553994", "侯老师", "已评价"),
            TextbookEvalTask("w6", SEM_NAME, "离散数学Ⅱ", "离散数学结构（第2版）", "9787040330540", "刘老师", "未评价"),
            TextbookEvalTask("w7", SEM_NAME, "计算机组成原理", "计算机组成原理（第3版）", "9787040545180", "曲老师", "未评价"),
            TextbookEvalTask("w8", SEM_NAME, "马克思主义基本原理", "马克思主义基本原理", "9787040599008", "张老师", "未评价")
        )

        val teachEval = listOf(
            TeachingEvalTask("te1", SEM_NAME, "数据结构", "虞老师", "2026-2027-1 学生期末评价问卷", "未评价"),
            TeachingEvalTask("te2", SEM_NAME, "微积分AⅢ", "侯老师", "2026-2027-1 学生期末评价问卷", "未评价"),
            TeachingEvalTask("te3", SEM_NAME, "高级英语视听说II", "张老师", "2026-2027-1 学生期末评价问卷", "未评价"),
            TeachingEvalTask("te4", SEM_NAME, "马克思主义基本原理", "张老师", "2026-2027-1 学生期末评价问卷", "已评价")
        )

        val tree = listOf(
            AcademicNode("n0", "2025级软件工程主修培养方案", "", 178.0, 61.5, 28.5, children = listOf(
                AcademicNode("n1", "课外8学分", "必修", 8.0, 0.0, 0.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                AcademicNode("n2", "专业教育课程", "", 38.0, 0.0, 0.0, children = listOf(
                    AcademicNode("n21", "专业教育必修课", "必修", 17.5, 0.0, 0.0, requiredCount = 5, earnedCount = 0, optionalCount = 0),
                    AcademicNode("n22", "专业教育选修课", "选修", 20.5, 0.0, 0.0, children = listOf(
                        AcademicNode("n221", "专业教育任选课", "选修", 8.5, 0.0, 0.0, requiredCount = 10, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n222", "专业教育模块课", "选修", 6.0, 0.0, 0.0, children = listOf(
                            AcademicNode("n2221", "人工智能模块", "选修", 6.0, 0.0, 0.0, requiredCount = 1, earnedCount = 0, optionalCount = 0),
                            AcademicNode("n2222", "移动计算模块", "选修", 6.0, 0.0, 0.0, requiredCount = 1, earnedCount = 0, optionalCount = 2)
                        )),
                        AcademicNode("n223", "专业教育核心课", "选修", 6.0, 0.0, 0.0, requiredCount = 4, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n224", "跨学院拓展课程", "选修", 6.0, 0.0, 0.0, requiredCount = 4, earnedCount = 0, optionalCount = 1)
                    ))
                )),
                AcademicNode("n3", "通识教育课程", "", 67.0, 43.5, 13.0, children = listOf(
                    AcademicNode("n31", "通识教育必修课", "必修", 46.0, 26.5, 11.0, children = listOf(
                        AcademicNode("n311", "基础类课程", "", 19.0, 13.0, 3.0, children = listOf(
                            AcademicNode("n3111", "公共数学课", "必修", 15.5, 9.5, 3.0, requiredCount = 1, earnedCount = 0, optionalCount = 0),
                            AcademicNode("n3112", "公共物理课", "必修", 3.5, 3.5, 0.0, requiredCount = 0, earnedCount = 0, optionalCount = 0)
                        )),
                        AcademicNode("n312", "劳动教育", "必修", 2.0, 0.0, 2.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n313", "思政类课程", "必修", 18.0, 7.5, 5.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n314", "军事体育类课程", "必修", 8.0, 6.0, 1.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n315", "语言类课程", "必修", 8.0, 6.0, 2.0, requiredCount = 0, earnedCount = 0, optionalCount = 0)
                    )),
                    AcademicNode("n32", "通识教育选修课", "选修", 12.0, 11.0, 0.0, children = listOf(
                        AcademicNode("n321", "心理健康教育", "", 2.0, 2.0, 0.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n322", "卓工类限选", "限选", 4.0, 4.0, 0.0, requiredCount = 15, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n323", "艺术鉴赏与审美体验", "", 2.0, 2.0, 0.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n324", "四史（4选1）", "", 2.0, 2.0, 0.0, requiredCount = 1, earnedCount = 1, optionalCount = 1),
                        AcademicNode("n325", "就业创业指导", "", 2.0, 1.0, 0.0, requiredCount = 0, earnedCount = 0, optionalCount = 0)
                    ))
                )),
                AcademicNode("n4", "独立实践环节", "", 14.5, 0.0, 0.0, children = listOf(
                    AcademicNode("n41", "独立实践环节必修课", "必修", 9.5, 0.0, 0.0, requiredCount = 1, earnedCount = 0, optionalCount = 0),
                    AcademicNode("n42", "独立实践环节选修课1", "选修", 2.0, 0.0, 0.0, requiredCount = 1, earnedCount = 0, optionalCount = 0),
                    AcademicNode("n43", "独立实践环节选修课2", "选修", 3.0, 0.0, 0.0, requiredCount = 2, earnedCount = 0, optionalCount = 0)
                )),
                AcademicNode("n5", "学科基础课程", "", 50.5, 18.0, 15.5, children = listOf(
                    AcademicNode("n51", "学科基础必修课", "必修", 42.5, 16.0, 12.5, requiredCount = 1, earnedCount = 0, optionalCount = 0),
                    AcademicNode("n52", "学科基础选修课", "选修", 8.0, 2.0, 3.0, children = listOf(
                        AcademicNode("n521", "学科基础限选课", "选修", 2.0, 2.0, 0.0, requiredCount = 0, earnedCount = 0, optionalCount = 0),
                        AcademicNode("n522", "学科基础选修课", "选修", 6.0, 0.0, 3.0, requiredCount = 1, earnedCount = 0, optionalCount = 0)
                    ))
                ))
            ))
        )

        val academic = AcademicOverview(
            planName = "2025级软件工程主修培养方案",
            required = 178.0, earned = 61.5, selecting = 28.5, percent = 35.0,
            calcTime = "2026-12-09 13:30:11",
            tree = tree
        )

        val academicCourses = listOf(
            AcademicCourse("ac1", "专业教育必修课", "操作系统", 3.5, "未修", "下学期", "必修", "专业核心课，培养方案标注第4学期开设", true),
            AcademicCourse("ac2", "专业教育必修课", "计算机网络", 3.5, "未修", "下学期", "必修", "专业核心课，建议与操作系统同学期修读", true),
            AcademicCourse("ac3", "专业教育必修课", "软件工程导论", 3.0, "未修", "下学期", "必修", "专业必修，先修课程《面向对象程序设计》需补修通过", true),
            AcademicCourse("ac4", "公共数学课", "概率论与数理统计", 3.5, "未修", "下学期", "必修", "公共数学课尚缺 1 门（可选课程数 1）", true),
            AcademicCourse("ac5", "公共物理课", "大学物理实验", 1.0, "未修", "下学期", "必修", "公共物理课已修 3.5，实验环节待确认", false),
            AcademicCourse("ac6", "专业教育必修课", "面向对象程序设计", 4.0, "未通过", "本学期补考", "必修", "2025-2026-2 未通过，需重修/补考后计入已修", true),
            AcademicCourse("ac7", "人工智能模块", "人工智能导论", 2.0, "未修", "下学期", "选修", "人工智能模块可选 1 门，覆盖模块课缺口", true),
            AcademicCourse("ac8", "移动计算模块", "移动应用开发", 2.0, "未修", "下学期", "选修", "移动计算模块可选课程数 2", true),
            AcademicCourse("ac9", "专业教育任选课", "Linux 系统实践", 2.0, "未修", "下学期", "选修", "任选课缺口 8.5，可按兴趣补足", false),
            AcademicCourse("ac10", "独立实践环节必修课", "计算机组成原理课程设计", 1.0, "未修", "下学期", "必修", "独立实践环节必修 9.5 学分未启动", true),
            AcademicCourse("ac11", "课外8学分", "创新创业实践（课外）", 2.0, "未修", "不限学期", "必修", "课外 8 学分为毕业审核必要条件，可通过竞赛/讲座/志愿获得", true),
            AcademicCourse("ac12", "通识教育选修课", "中国古典诗词鉴赏", 1.5, "已完成", "2025-2026-1", "选修", "", false),
            AcademicCourse("ac13", "公共数学课", "高等数学AⅠ", 5.0, "已完成", "2025-2026-1", "必修", "", false),
            AcademicCourse("ac14", "学科基础必修课", "程序设计基础", 4.0, "已完成", "2025-2026-1", "必修", "", false)
        )

        val notices = listOf(
            Notice("demo-n1", "本科生院", "教务", "关于 2026-2027 学年第一学期期末考试安排的通知", "https://jwc.jlu.edu.cn/", "2026-12-15",
                "各学院、各位同学：本学期期末考试将于第 17 周开始，请登录教务系统查看个人考试安排。",
                "<h3>关于 2026-2027 学年第一学期期末考试安排的通知</h3><p>各学院、各位同学：</p><p>本学期期末考试将于第 17 周开始，请登录教务系统查看个人考试安排，携带学生证、身份证按时参加考试。</p><p>吉林大学本科生院</p>",
                listOf("考试安排表.pdf"), isRead = false, isPinned = true),
            Notice("demo-n2", "软件学院", "学院", "关于开展 2026 年度软件学院本科生奖学金评定工作的通知", "https://csw.jlu.edu.cn/", "2026-12-14",
                "本次评定面向 2023—2025 级本科生，请按通知要求提交申报材料。",
                "<h3>关于开展 2026 年度软件学院本科生奖学金评定工作的通知</h3><p>各位同学：</p><p>请于 12 月 25 日前将申报材料交至学院学生工作办公室。</p>", emptyList(), isRead = false),
            Notice("demo-n3", "本科生院", "教务", "关于公布 2026-2027 学年第二学期选课时间的通知", "https://jwc.jlu.edu.cn/", "2026-12-12",
                "正选将于第 17 周开放，退补选安排另行通知。",
                "<h3>关于公布 2026-2027 学年第二学期选课时间的通知</h3><p>正选时间为 12 月 22 日 9:00 至 12 月 26 日 16:00，请同学们提前查看培养方案与可选课程。</p>", emptyList(), isRead = false),
            Notice("demo-n4", "吉林大学", "学校", "关于推荐 2027 届优秀应届本科毕业生免试攻读研究生工作安排的通知", "https://www.jlu.edu.cn/", "2026-12-10",
                "推免工作预报名于下周启动，具体名额与细则见附件。",
                "<h3>关于推荐 2027 届优秀应届本科毕业生免试攻读研究生工作安排的通知</h3><p>推免相关材料请关注后续通知。</p>", listOf("推免工作实施办法.pdf"), isRead = false),
            Notice("demo-n5", "党委学生工作部", "学工", "关于在本（预）科学生中评选 2026 年度“东荣奖学金”的通知", "https://xsc.jlu.edu.cn/", "2026-12-08",
                "请各学院按名额推荐候选人。",
                "<h3>关于评选 2026 年度“东荣奖学金”的通知</h3><p>各学院：现将评选安排通知如下……</p>", emptyList(), isRead = true),
            Notice("demo-n6", "教务处", "教务", "关于 2026-2027 学年第一学期部分课程停开的通知", "https://jwc.jlu.edu.cn/", "2026-12-05",
                "涉及停开课程的同学请及时改选。",
                "<h3>关于部分课程停开的通知</h3><p>因选课人数不足，部分校公选课停开，请涉及同学在退补选期间改选。</p>", emptyList(), isRead = true),
            Notice("demo-n7", "软件学院", "学院", "软件学院 2026 级《基础物理与数字系统》考试的通知", "https://csw.jlu.edu.cn/", "2026-12-08",
                "考试时间 2026-12-22 18:00-20:30，闭卷。",
                "<h3>软件学院 2026 级《基础物理与数字系统》考试的通知</h3><p>考试日期：2026 年 12 月 22 日 18:00—20:30，闭卷笔试。考场安排见学院通知附件。</p>", emptyList(), isRead = false),
            Notice("demo-n8", "吉林大学", "活动", "关于举办 2026 年第 30 期“红色园丁”学生工作主题沙龙的通知", "https://xsc.jlu.edu.cn/", "2026-12-01",
                "活动将于 12 月 19 日下午举行。",
                "<h3>关于举办 2026 年第 30 期“红色园丁”学生工作主题沙龙的通知</h3><p>各学院：活动安排如下……</p>", emptyList(), isRead = true)
        )

        return UserData(
            account = Account("demo", "demo", "示例同学（软件学院）", "2025xxxxxx", "demo-role"),
            isDemo = true,
            semesters = semesters,
            currentSemesterId = SEM_ID,
            courses = courses,
            exams = exams,
            grades = grades,
            textbooks = textbooks,
            textbookEvalTasks = textbookEval,
            teachingEvalTasks = teachEval,
            academic = academic,
            academicCourses = academicCourses,
            classroomResults = demoRooms(),
            notices = notices,
            lastSyncAt = System.currentTimeMillis(),
            noticeFetchedAt = System.currentTimeMillis()
        )
    }

    fun demoRooms(): List<ClassroomRoom> = listOf(
        ClassroomRoom("逸夫楼", "A101", "普通教室", "3-4节", "10:00-11:40", 120, 100, true),
        ClassroomRoom("逸夫楼", "A202", "普通教室", "1-2节", "08:00-09:40", 90, 80, true),
        ClassroomRoom("逸夫楼", "A305", "多媒体教室", "7-8节", "15:30-17:10", 80, 70, true),
        ClassroomRoom("萃文楼", "201", "普通教室", "5-6节", "13:30-15:10", 100, 90, true),
        ClassroomRoom("萃文楼", "305", "普通教室", "9-10节", "18:00-19:40", 60, 60, true),
        ClassroomRoom("敬信楼", "F201", "多媒体教室", "3-4节", "10:00-11:40", 150, 140, true),
        ClassroomRoom("敬信楼", "F301", "阶梯教室", "1-2节", "08:00-09:40", 180, 160, true),
        ClassroomRoom("第三教学楼", "301", "普通教室", "11-12节", "19:50-21:30", 70, 70, true),
        ClassroomRoom("计算机楼", "401", "机房", "5-6节", "13:30-15:10", 60, 0, false)
    )
}