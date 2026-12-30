package cn.jlu.schedule.data

import kotlinx.serialization.Serializable

@Serializable
data class Account(
    val id: String,
    val loginName: String,
    val displayName: String,
    val studentNo: String = "",
    val roleId: String = "",
    val college: String = "",   // 学院（学生基本信息）
    val grade: String = "",     // 现在年级（学生基本信息，如 2023级）
    val major: String = ""      // 专业（学生基本信息）
)

@Serializable
data class Semester(
    val id: String,
    val name: String,
    val startMonday: String, // ISO yyyy-MM-dd
    val totalWeeks: Int = 18,
    val isCurrent: Boolean = true
)

@Serializable
data class Meeting(
    val weeksRaw: String,
    val weekday: Int,       // 1..7
    val startPeriod: Int,    // 1-based
    val endPeriod: Int,
    val room: String = "",
    val teacher: String = "",
    val note: String = "",       // 调课/补课/换教室说明
    val cancelled: Boolean = false // 停课：仅用于课表灰显
)

@Serializable
data class CourseSection(
    val id: String,
    val semesterId: String,
    val courseCode: String,
    val name: String,
    val teacher: String = "",
    val credits: Double = 0.0,
    val nature: String = "必修",
    val meetings: List<Meeting> = emptyList(),
    val custom: Boolean = false,
    val jxbid: String = "",     // 教学班 ID（调停课匹配用）
    val note: String = ""       // 课程备注
)

@Serializable
data class Exam(
    val id: String,
    val semesterId: String,
    val courseName: String,
    val startTime: String, // ISO local date time yyyy-MM-dd HH:mm
    val endTime: String = "",
    val room: String = "",
    val seatNo: String = "",
    val type: String = "考试",
    val note: String = ""
)

/** 用户自定义日程：按指定日期和起止时间显示在周历上（类似考试块）。 */
@Serializable
data class ScheduleEvent(
    val id: String,
    val semesterId: String = "",
    val title: String,
    val date: String,      // yyyy-MM-dd
    val startTime: String, // HH:mm
    val endTime: String,   // HH:mm
    val location: String = "",
    val note: String = ""
)

@Serializable
data class GradeRecord(
    val id: String,
    val semester: String,
    val courseCode: String,
    val courseName: String,
    val credit: Double,
    val score: Double? = null,
    val scoreText: String = "",
    val gpa: Double? = null,
    val nature: String = "必修",
    val passed: Boolean = true,
    val retake: Boolean = false,
    val included: Boolean = true
)

@Serializable
data class Textbook(
    val id: String,
    val semester: String,
    val courseCode: String,
    val courseName: String,
    val bookCode: String = "",
    val bookName: String,
    val isbn: String = "",
    val nature: String = "主用教材",
    val position: String = "",
    val remark: String = "",
    val reference: String = "",
    val author: String = ""
)

@Serializable
data class TextbookEvalTask(
    val wid: String,
    val semester: String,
    val courseName: String,
    val bookName: String,
    val isbn: String = "",
    val teacher: String = "",
    val status: String = "未评价"
)

@Serializable
data class TeachingEvalTask(
    val id: String,
    val semester: String,
    val courseName: String,
    val teacher: String,
    val questionnaire: String = "期末评价问卷",
    val status: String = "未评价",
    // 教学质量管理平台（ievaluate.jlu.edu.cn）任务标识
    val taskId: String = "",
    val questionnaireId: String = "",
    val courseCode: String = "",
    val detailId: String = "",
    val teacherCode: String = "",
    val evaType: String = "",
    val evaCode: String = "",
    val startTime: String = "",
    val endTime: String = ""
)

@Serializable
data class AcademicNode(
    val id: String,
    val name: String,
    val nature: String = "",
    val required: Double = 0.0,
    val earned: Double = 0.0,
    val selecting: Double = 0.0,
    val requiredCount: Int = 0,
    val earnedCount: Int = 0,
    val optionalCount: Int = 0,
    val children: List<AcademicNode> = emptyList()
)

@Serializable
data class AcademicCourse(
    val id: String,
    val nodeName: String,
    val courseName: String,
    val credits: Double,
    val status: String = "未修", // 未修 / 未通过 / 修读中 / 已完成
    val term: String = "",
    val nature: String = "必修",
    val reason: String = "",
    val recommended: Boolean = false,
    val hours: Double = 0.0,        // 学时（培养方案 XS/ZXS）
    val planTermIndex: Int = 0      // 培养方案建议修读学期序号（1=入学第一学期，0=未标注）
)

@Serializable
data class AcademicOverview(
    val planName: String,
    val required: Double,
    val earned: Double,
    val selecting: Double,
    val percent: Double,
    val calcTime: String,
    val note: String = "课外 8 学分是毕业资格审核的必要条件，务必在毕业前完成",
    val tree: List<AcademicNode> = emptyList()
)

@Serializable
data class Notice(
    val id: String,
    val source: String,
    val category: String,
    val title: String,
    val url: String,
    val publishedAt: String,
    val summary: String = "",
    val contentHtml: String = "",
    val attachments: List<String> = emptyList(),
    val isRead: Boolean = false,
    val isPinned: Boolean = false,
    val fetchedAt: Long = 0L,
    val searchKeyword: String = "" // 通过 OA 站内搜索获取的历史通知所匹配的关键字
)

@Serializable
data class ClassroomRoom(
    val building: String,
    val roomName: String,
    val type: String = "普通教室",
    val freePeriods: String = "",
    val freeTime: String = "",
    val seats: Int = 0,
    val examSeats: Int = 0,
    val canBorrow: Boolean = true
)

@Serializable
data class NoticeSubscription(val keyword: String, val enabled: Boolean = true)

@Serializable
data class EvalLog(
    val id: String,
    val type: String,
    val target: String,
    val result: String,
    val time: Long = System.currentTimeMillis()
)

@Serializable
data class PeriodTime(val index: Int, val start: String, val end: String)

@Serializable
data class SettingsData(
    val rememberPassword: Boolean = false,
    val savedAccount: String = "",
    val savedPassword: String = "",
    val periodTimes: List<PeriodTime> = defaultPeriodTimes(),
    val showNonCurrentWeek: Boolean = true,
    val biometryLock: Boolean = false,
    val autoSync: Boolean = false,
    val themeMode: String = "system", // system / light / dark
    // 上课/考试前本地推送提醒（参考 ClassIsland 预备提醒）
    val classReminderEnabled: Boolean = false,
    val classReminderMinutes: Int = 10,
    val examReminderEnabled: Boolean = false,
    val examReminderMinutes: Int = 30,
    val autoHideBottomBar: Boolean = true, // 点击内容区域时动态隐藏底部导航栏
    val themeColor: String = "blue", // 主题色预设：blue / green / purple / orange / pink
    val overlayReminder: Boolean = true, // 优先用悬浮窗提醒（无权限时回退系统通知）
    val silentNotifications: Boolean = false, // 静音所有通知：提醒仍显示但不响铃、不震动
    val sportsClubId: String = "26", // 体育场馆预约 URL 参数 clubId（固定 26）
    val sportsUserId: String = "" // 体育场馆预约 URL 参数 userId（企业微信获取的码）
)

@Serializable
data class UserData(
    val account: Account? = null,
    val semesters: List<Semester> = emptyList(),
    val currentSemesterId: String = "",
    val semesterManual: Boolean = false,
    val courses: List<CourseSection> = emptyList(),
    val hiddenCourseIds: List<String> = emptyList(), // 用户删除/改写过的教务同步课程 id，同步时不再加回
    val exams: List<Exam> = emptyList(),
    val events: List<ScheduleEvent> = emptyList(), // 用户自定义日程
    val grades: List<GradeRecord> = emptyList(),
    val textbooks: List<Textbook> = emptyList(),
    val textbookTerm: String = "",
    val textbookEvalTasks: List<TextbookEvalTask> = emptyList(),
    val teachingEvalTasks: List<TeachingEvalTask> = emptyList(),
    val totalEvalTask: TeachingEvalTask? = null,
    val academic: AcademicOverview? = null,
    val academicCourses: List<AcademicCourse> = emptyList(),
    val classroomResults: List<ClassroomRoom> = emptyList(),
    val notices: List<Notice> = emptyList(),
    val historicalNotices: List<Notice> = emptyList(), // 搜索更多后缓存的历史通知
    val subscriptions: List<NoticeSubscription> = defaultSubscriptions(),
    val evalLogs: List<EvalLog> = emptyList(),
    val lastSyncAt: Long = 0L,
    val noticeFetchedAt: Long = 0L,
    // 自定义评教模板（评分项成绩 + 评语，不再提供最高分/合格快捷模板）
    val textbookTemplateScores: List<Int> = emptyList(),
    val teachTemplateScores: List<Int> = emptyList(),
    val teachTemplateComment: String = "",
    val studentId: String = "" // 学号（考试/成绩/学业完成接口返回，第3、4位为入学年份后两位）
)

/** 教材指标评分固定项目（吉林大学教材评价问卷：4 项 15 分 + 4 项 10 分，共 100 分）。 */
data class TextbookEvalItem(val label: String, val maxScore: Int)

val TEXTBOOK_EVAL_ITEMS: List<TextbookEvalItem> = listOf(
    TextbookEvalItem("教材内容是否与教师授课内容相符", 15),
    TextbookEvalItem("教材内容的设计便于学习", 15),
    TextbookEvalItem("教材例题、思考题，是否有针对性、启发性", 15),
    TextbookEvalItem("教材概念准确、理论阐述科学严谨、公式推导、运算准确", 15),
    TextbookEvalItem("教材是否文字规范，图表符号准确清晰", 10),
    TextbookEvalItem("教材是否装帧美观、印刷质量好", 10),
    TextbookEvalItem("教材价格适中", 10),
    TextbookEvalItem("您对您所用的教材是否满意", 10)
)

/** 吉林大学教学作息时间表（上午预备铃 7:50）。 */
fun defaultPeriodTimes(): List<PeriodTime> = listOf(
    PeriodTime(1, "08:00", "08:45"),
    PeriodTime(2, "08:55", "09:40"),
    PeriodTime(3, "10:00", "10:45"),
    PeriodTime(4, "10:55", "11:40"),
    PeriodTime(5, "13:30", "14:15"),
    PeriodTime(6, "14:25", "15:10"),
    PeriodTime(7, "15:30", "16:15"),
    PeriodTime(8, "16:25", "17:10"),
    PeriodTime(9, "18:20", "19:05"),
    PeriodTime(10, "19:05", "19:50"),
    PeriodTime(11, "20:00", "20:45"),
    PeriodTime(12, "20:45", "21:30")
)

fun defaultSubscriptions(): List<NoticeSubscription> = emptyList()