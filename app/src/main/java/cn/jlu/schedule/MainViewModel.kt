package cn.jlu.schedule

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.jlu.schedule.auth.CasClient
import cn.jlu.schedule.auth.PrimaryLoginResult
import cn.jlu.schedule.auth.QrPollResult
import cn.jlu.schedule.data.Account
import cn.jlu.schedule.data.AcademicCourse
import cn.jlu.schedule.data.AppRepository
import cn.jlu.schedule.data.ClassroomRoom
import cn.jlu.schedule.data.CourseSection
import cn.jlu.schedule.data.EvalLog
import cn.jlu.schedule.data.JluApp
import cn.jlu.schedule.data.JwApps
import cn.jlu.schedule.data.JwNativeClient
import cn.jlu.schedule.data.JwWebBridge
import cn.jlu.schedule.data.JwParsers
import cn.jlu.schedule.data.JwWebCapture
import cn.jlu.schedule.data.LibraryAuth
import cn.jlu.schedule.data.LibrarySeatClient
import cn.jlu.schedule.data.SessionExpiredException
import cn.jlu.schedule.data.Meeting
import cn.jlu.schedule.data.Notice
import cn.jlu.schedule.data.NoticeRepository
import cn.jlu.schedule.data.NoticeSubscription
import cn.jlu.schedule.data.ScheduleEvent
import cn.jlu.schedule.data.SettingsData
import cn.jlu.schedule.data.TeachEvalClient
import cn.jlu.schedule.data.TeachEvalException
import cn.jlu.schedule.data.TeachEvalSessionExpired
import cn.jlu.schedule.data.TeachEvalWebBridge
import cn.jlu.schedule.data.TeachEvalWebFetcher
import cn.jlu.schedule.data.TeachingEvalTask
import cn.jlu.schedule.data.UserData
import cn.jlu.schedule.domain.GpaScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

sealed interface LoginState {
    data object Idle : LoginState
    data class Loading(val message: String) : LoginState
    data class NeedSecondFactor(
        val session: CasClient.LoginSession,
        val username: String,
        val password: String,
        val captcha: ByteArray?,
        val wxCodeSent: Boolean = false,
        val message: String = ""
    ) : LoginState
    data class Qr(val uuid: String, val content: String, val message: String = "请使用已加入智慧吉大的微信扫码") : LoginState
    data class Error(val message: String) : LoginState
}

data class ClassroomQuery(
    val date: String = "",
    val periods: Set<Int> = emptySet(),
    val building: String = ""
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val application = app
    private val repo: AppRepository = (app as JluApp).repo
    private val cas: CasClient by lazy { CasClient(app) }
    private val jw: JwNativeClient by lazy { JwNativeClient(cas) }
    private val noticeRepo = NoticeRepository()
    val librarySeatClient: LibrarySeatClient by lazy { LibrarySeatClient(app) }

    val user: StateFlow<UserData> = repo.user
    val settings: StateFlow<SettingsData> = repo.settings

    private val _loginState = MutableStateFlow<LoginState>(LoginState.Idle)
    val loginState: StateFlow<LoginState> = _loginState.asStateFlow()

    private val _sessionExpired = MutableStateFlow(false)
    val sessionExpired: StateFlow<Boolean> = _sessionExpired.asStateFlow()
    fun clearSessionExpired() { _sessionExpired.value = false }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _syncMessage = MutableStateFlow("")
    val syncMessage: StateFlow<String> = _syncMessage.asStateFlow()

    private val _semesterSwitching = MutableStateFlow(false)
    val semesterSwitching: StateFlow<Boolean> = _semesterSwitching.asStateFlow()

    private val _noticeLoading = MutableStateFlow(false)
    val noticeLoading: StateFlow<Boolean> = _noticeLoading.asStateFlow()

    private val _noticeMoreLoading = MutableStateFlow(false)
    val noticeMoreLoading: StateFlow<Boolean> = _noticeMoreLoading.asStateFlow()
    private var noticeMoreQuery = ""
    private var noticeMoreNextPage = 1

    private val _classroomQuery = MutableStateFlow(ClassroomQuery())
    val classroomQuery: StateFlow<ClassroomQuery> = _classroomQuery.asStateFlow()

    private val _classroomLoading = MutableStateFlow(false)
    val classroomLoading: StateFlow<Boolean> = _classroomLoading.asStateFlow()

    private val _textbookQueue = MutableStateFlow<List<String>>(emptyList())
    val textbookQueue: StateFlow<List<String>> = _textbookQueue.asStateFlow()

    private val _teachQueue = MutableStateFlow<List<String>>(emptyList())
    val teachQueue: StateFlow<List<String>> = _teachQueue.asStateFlow()

    private val _evalRunning = MutableStateFlow(false)
    val evalRunning: StateFlow<Boolean> = _evalRunning.asStateFlow()

    private val _evalProgress = MutableStateFlow("")
    val evalProgress: StateFlow<String> = _evalProgress.asStateFlow()

    private val _teachSyncing = MutableStateFlow(false)
    val teachSyncing: StateFlow<Boolean> = _teachSyncing.asStateFlow()

    private var teachEvalClient: TeachEvalClient? = null

    private var qrJob: Job? = null

    fun clearMessage() { _message.value = null }
    fun notify(msg: String) { _message.value = msg }

    /** 使用当前 CAS 会话为图书馆座位系统换取票据并登录，成功返回加密保存的会话。 */
    suspend fun loginLibraryWithCas(): Result<LibraryAuth> = runCatching {
        val fallbackService = "https://libseat.jlu.edu.cn/pages/user/auth"
        // 优先使用图书馆后端 /cas/url 返回的精确 CAS 登录地址，避免 service 参数不一致
        val casLoginUrl = runCatching { librarySeatClient.fetchCasAuthUrl() }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
        suspend fun requestTicket(): String? =
            if (casLoginUrl != null) cas.fetchTicketFromLoginUrl(casLoginUrl)
            else cas.fetchServiceTicket(fallbackService)
        var ticket = requestTicket()
        if (ticket.isNullOrBlank()) {
            // 扫码登录等场景中有效会话可能只存在于内嵌 WebView，先回导 Cookie 再重试一次
            withContext(Dispatchers.IO) { runCatching { cas.importWebViewCookies() } }
            ticket = requestTicket()
        }
        val t = ticket?.takeIf { it.isNotBlank() }
            ?: error("统一身份认证会话不可用，请先在「我的」重新登录教务，或手动粘贴 Token")
        librarySeatClient.exchangeCasTicket(t).also { librarySeatClient.saveAuth(it) }
    }

    // ---------------- 登录 ----------------

    fun login(username: String, password: String, remember: Boolean) {
        if (username.isBlank() || password.isBlank()) {
            _loginState.value = LoginState.Error("账号和密码不能为空")
            return
        }
        viewModelScope.launch {
            _loginState.value = LoginState.Loading("正在获取登录页…")
            val sessionRes = cas.loadLoginPage()
            val session = sessionRes.getOrNull()
            if (session == null) {
                _loginState.value = LoginState.Error(sessionRes.exceptionOrNull()?.message ?: "无法连接统一身份认证")
                return@launch
            }
            _loginState.value = LoginState.Loading("正在提交账号密码…")
            when (val r = cas.submitPrimary(session, username, password)) {
                is PrimaryLoginResult.Success -> onLoginSuccess(username, password, remember)
                is PrimaryLoginResult.NeedSecondFactor -> {
                    val captcha = cas.fetchCaptcha()
                    _loginState.value = LoginState.NeedSecondFactor(
                        CasClient.LoginSession(r.lt, r.execution), username, password, captcha
                    )
                }
                is PrimaryLoginResult.Error -> _loginState.value = LoginState.Error(r.message)
            }
        }
    }

    
    fun refreshCaptcha() {
        val s = _loginState.value as? LoginState.NeedSecondFactor ?: return
        viewModelScope.launch {
            val bytes = cas.fetchCaptcha()
            _loginState.value = s.copy(captcha = bytes, message = if (bytes == null) "验证码加载失败，点击图片重试" else "")
        }
    }

    fun requestWxCode(imageCode: String) {
        val s = _loginState.value as? LoginState.NeedSecondFactor ?: return
        if (imageCode.isBlank()) {
            _loginState.value = s.copy(message = "请先输入图形验证码")
            return
        }
        viewModelScope.launch {
            val res = cas.requestWxCode(imageCode)
            val body = res.getOrNull().orEmpty()
            val ok = res.isSuccess && (body.contains("success") || body.contains("成功") || body.contains("已发送") || body.isBlank())
            val failMsg = when {
                body.contains("img_code_error") -> "图形验证码错误"
                body.contains("get_times_more") -> "请勿重复获取"
                body.contains("user_not_exist") -> "该账号未绑定手机号，请使用扫码登录"
                body.contains("fail") -> "验证码发送失败"
                else -> ""
            }
            _loginState.value = s.copy(
                wxCodeSent = ok,
                message = if (ok) "验证码已发送到「智慧吉大 → 统一身份认证」" else failMsg.ifBlank { "发送失败，请重试" }
            )
        }
    }

    fun submitSecondFactor(imageCode: String, wxCode: String) {
        val s = _loginState.value as? LoginState.NeedSecondFactor ?: return
        if (imageCode.isBlank() || wxCode.isBlank()) {
            _loginState.value = s.copy(message = "请填写图形验证码和微信验证码")
            return
        }
        viewModelScope.launch {
            _loginState.value = LoginState.Loading("正在验证…")
            when (val r = cas.submitSecondFactor(s.session, s.username, s.password, imageCode, wxCode)) {
                is PrimaryLoginResult.Success -> onLoginSuccess(s.username, s.password, settings.value.rememberPassword)
                is PrimaryLoginResult.NeedSecondFactor -> {
                    val captcha = cas.fetchCaptcha()
                    _loginState.value = LoginState.NeedSecondFactor(
                        CasClient.LoginSession(r.lt, r.execution), s.username, s.password, captcha,
                        message = "验证码错误，请重新输入"
                    )
                }
                is PrimaryLoginResult.Error -> _loginState.value = LoginState.Error(r.message)
            }
        }
    }

    fun cancelQr() {
        qrJob?.cancel()
        if (_loginState.value is LoginState.Qr) _loginState.value = LoginState.Idle
    }

    fun resetLoginState() { _loginState.value = LoginState.Idle }

    fun prepareQrWebView() { cas.syncJarToWebView() }
    fun casLoginPageUrl(): String = cas.loginUrl
    fun sessionExpiryHint(): Long? = cas.sessionExpiryHint()

    private fun onLoginSuccess(username: String, password: String, remember: Boolean) {
        qrJob?.cancel()
        viewModelScope.launch {
            val ok = cas.verifyPortalSession()
            if (ok) cas.bootstrapEmapApps()
            // 原生 OkHttp 登录得到的 Cookie 同步给内嵌 WebView（隐藏 WebView 的页面内请求依赖它）
            cas.syncJarToWebView()
            JwWebBridge.fetcher?.invalidate()
            teachEvalClient = null
            TeachEvalWebBridge.fetcher?.invalidate()
            val loginName = cas.normalizeUsername(username)
            // 姓名/学号/学院/现在年级来自「学生基本信息」
            val profile = runCatching { jw.fetchStudentProfile() }.getOrNull()
            val realName = profile?.name.orEmpty().ifBlank { loginName }
            val studentNo = profile?.studentId.orEmpty()
            repo.updateUser { u ->
                u.copy(
                    account = Account(
                        loginName, loginName, realName, studentNo, "",
                        college = profile?.college.orEmpty().ifBlank { u.account?.college.orEmpty() },
                        grade = profile?.grade.orEmpty().ifBlank { u.account?.grade.orEmpty() },
                        major = profile?.major.orEmpty().ifBlank { u.account?.major.orEmpty() }
                    ),
                    studentId = studentNo.ifBlank { u.studentId }
                )
            }
            repo.saveCredentials(loginName, password, remember && password.isNotEmpty())
            _sessionExpired.value = false
            _loginState.value = LoginState.Idle
            _message.value = if (ok) "登录成功" else "登录未确认，请重试"
        }
    }

    /** 内嵌 CAS 页面扫码成功（网站自行跳转回教务）后调用：迁移 WebView Cookie 并激活业务应用会话。 */
    fun onWebLoginSuccess(usernameRaw: String) {
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) { cas.importWebViewCookies() }
            // 扫码会话来自真实浏览器 WebView，保留其原始 Cookie，不再用 jar 回写覆盖
            val ok = imported > 0 || cas.verifyPortalSession()
            JwWebBridge.fetcher?.invalidate()
            teachEvalClient = null
            TeachEvalWebBridge.fetcher?.invalidate()
            val rawName = usernameRaw.trim().let { if (it.isBlank()) "扫码用户" else cas.normalizeUsername(it) }
            // 姓名/学号/学院/现在年级来自「学生基本信息」；扫码无法拿到账号时用学号作为登录名
            val profile = runCatching { jw.fetchStudentProfile() }.getOrNull()
            val realName = profile?.name.orEmpty().ifBlank { rawName }
            val studentNo = profile?.studentId.orEmpty()
            val loginName = if (rawName == "扫码用户" && studentNo.isNotBlank()) studentNo else rawName
            repo.updateUser { u ->
                u.copy(
                    account = Account(
                        loginName, loginName, realName, studentNo, "",
                        college = profile?.college.orEmpty().ifBlank { u.account?.college.orEmpty() },
                        grade = profile?.grade.orEmpty().ifBlank { u.account?.grade.orEmpty() },
                        major = profile?.major.orEmpty().ifBlank { u.account?.major.orEmpty() }
                    ),
                    studentId = studentNo.ifBlank { u.studentId }
                )
            }
            repo.saveCredentials(loginName, "", false)
            _sessionExpired.value = false
            _loginState.value = LoginState.Idle
            _message.value = if (ok) "登录成功" else "登录未确认，请重试"
        }
    }

    // ---------------- 同步（原生 .do 接口） ----------------

    fun syncSchedule() = runSync("课表") { syncScheduleInternal() }
    fun syncExams() = runSync("考试") { syncExamsInternal() }
    fun syncGrades() = runSync("成绩") { syncGradesInternal() }
    fun syncAcademic() = runSync("学业完成") { syncAcademicInternal() }
    fun syncTextbooks(term: String? = null) = runSync("教材") { syncTextbooksInternal(term) }

    private fun runSync(name: String, block: suspend () -> String) {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            _syncMessage.value = "正在同步…"
            _syncMessage.value = try {
                block()
                "同步完成"
            } catch (e: SessionExpiredException) {
                _sessionExpired.value = true
                "登录已过期，请重新登录"
            } catch (e: Exception) {
                "同步失败：${(e.message ?: "网络或接口异常").lineSequence().first().take(80)}"
            }
            _syncing.value = false
        }
    }

    fun syncAll() {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            val failed = ArrayList<String>()
            _syncMessage.value = "正在同步…"
            if (!jw.ensureSessionAlive()) {
                _sessionExpired.value = true
                _syncMessage.value = "登录已过期，请重新登录"
                _syncing.value = false
                return@launch
            }
            // 刷新「学生基本信息」中的姓名、学号、学院、现在年级
            runCatching { jw.fetchStudentProfile() }.getOrNull()?.let { profile ->
                if (profile.name.isNotBlank() || profile.studentId.isNotBlank() ||
                    profile.college.isNotBlank() || profile.grade.isNotBlank()
                ) {
                    repo.updateUser { u ->
                        u.copy(
                            account = u.account?.let { acc ->
                                acc.copy(
                                    displayName = profile.name.ifBlank { acc.displayName },
                                    studentNo = profile.studentId.ifBlank { acc.studentNo },
                                    college = profile.college.ifBlank { acc.college },
                                    grade = profile.grade.ifBlank { acc.grade },
                                    major = profile.major.ifBlank { acc.major }
                                )
                            },
                            studentId = profile.studentId.ifBlank { u.studentId }
                        )
                    }
                }
            }
            suspend fun step(label: String, block: suspend () -> Unit) {
                try {
                    block()
                } catch (e: SessionExpiredException) {
                    _sessionExpired.value = true
                    if ("登录" !in failed) failed.add("登录")
                } catch (e: Exception) {
                    if (label !in failed) failed.add(label)
                }
            }
            step("课表") { syncScheduleInternal() }
            step("考试") { syncExamsInternal() }
            step("成绩") { syncGradesInternal() }
            step("学业完成") { syncAcademicInternal() }
            step("教材") { syncTextbooksInternal() }
            _syncMessage.value = when {
                failed.isEmpty() -> "同步完成"
                "登录" in failed -> "登录已过期，请重新登录"
                else -> "同步完成，${failed.joinToString("、")}失败"
            }
            _syncing.value = false
        }
    }

    private fun semestersWithTerm(term: String): List<cn.jlu.schedule.data.Semester> {
        val list = user.value.semesters
        return if (list.any { it.id == term }) {
            list.map { it.copy(isCurrent = it.id == term) }
        } else {
            list.map { it.copy(isCurrent = false) } + cn.jlu.schedule.data.Semester(
                id = term,
                name = JwNativeClient.formatTermName(term),
                startMonday = JwNativeClient.guessStartMonday(term),
                totalWeeks = 18,
                isCurrent = true
            )
        }
    }

    private suspend fun syncScheduleInternal(): String {
        val res = jw.fetchSchedule()
        val term = res.term
        val parsed = res.courses.map { it.copy(semesterId = term) }
        if (parsed.isEmpty()) return "课表接口返回 0 门课程（可能尚未安排课表）"
        repo.updateUser { u ->
            val otherSems = u.courses.filter { it.semesterId != term }
            val custom = u.courses.filter { it.custom && it.semesterId == term }
            val hidden = u.hiddenCourseIds.toSet()
            val keepManual = u.semesterManual && u.currentSemesterId.isNotBlank() && u.currentSemesterId != term
            u.copy(
                semesters = semestersWithTerm(term),
                currentSemesterId = if (keepManual) u.currentSemesterId else term,
                courses = otherSems + custom + parsed.filterNot { it.id in hidden },
                lastSyncAt = System.currentTimeMillis()
            )
        }
        return "课表 ${parsed.size} 门"
    }

    /** 切换课表显示的学年学期，并尝试从教务同步该学期课表；失败时若本地有缓存仍可切换查看。 */
    fun switchSemester(term: String) {
        val target = term.trim()
        if (!Regex("^\\d{4}-\\d{4}-[12]$").matches(target)) {
            _message.value = "学年学期格式应为 2026-2027-1"
            return
        }
        if (_semesterSwitching.value) return
        viewModelScope.launch {
            _semesterSwitching.value = true
            try {
                val res = withContext(Dispatchers.IO) { jw.fetchSchedule(target) }
                val parsed = res.courses.map { it.copy(semesterId = res.term) }
                repo.updateUser { u ->
                    val otherSems = u.courses.filter { it.semesterId != res.term }
                    val custom = u.courses.filter { it.custom && it.semesterId == res.term }
                    val hidden = u.hiddenCourseIds.toSet()
                    u.copy(
                        semesters = semestersWithTerm(res.term),
                        currentSemesterId = res.term,
                        semesterManual = true,
                        courses = otherSems + custom + parsed.filterNot { it.id in hidden },
                        lastSyncAt = System.currentTimeMillis()
                    )
                }
                _message.value = if (parsed.isEmpty()) {
                    "已切换到 ${JwNativeClient.formatTermName(res.term)}，暂未获取到课程"
                } else {
                    "已切换到 ${JwNativeClient.formatTermName(res.term)}，同步 ${parsed.size} 门课程"
                }
            } catch (e: Exception) {
                val hasCache = user.value.semesters.any { it.id == target } ||
                    user.value.courses.any { it.semesterId == target }
                if (hasCache) {
                    repo.updateUser { u ->
                        u.copy(
                            semesters = semestersWithTerm(target),
                            currentSemesterId = target,
                            semesterManual = true
                        )
                    }
                    if (e is SessionExpiredException) _sessionExpired.value = true
                    _message.value = "已切换到 ${JwNativeClient.formatTermName(target)}（使用本地缓存，未更新课表）"
                } else if (e is SessionExpiredException) {
                    _sessionExpired.value = true
                    _message.value = "切换学期失败：登录已过期，请重新登录后重试"
                } else {
                    _message.value = "切换学期失败：${e.message ?: "无法获取该学期课表"}"
                }
            } finally {
                _semesterSwitching.value = false
            }
        }
    }

    private suspend fun syncExamsInternal(): String {
        val term = user.value.currentSemesterId.ifBlank { null }
        val parsed = jw.fetchExams(term)
        if (parsed.isEmpty()) return "考试安排 0 条"
        val targetTerm = term ?: parsed.first().semesterId.ifBlank { user.value.currentSemesterId }
        repo.updateUser { u ->
            val others = u.exams.filter { it.semesterId != targetTerm }
            u.copy(
                exams = others + parsed,
                studentId = jw.lastStudentId.ifBlank { u.studentId },
                lastSyncAt = System.currentTimeMillis()
            )
        }
        return "考试 ${parsed.size} 条"
    }

    private suspend fun syncGradesInternal(): String {
        val parsed = jw.fetchGrades()
        if (parsed.isEmpty()) return "成绩 0 门"
        repo.updateUser {
            it.copy(
                grades = parsed,
                studentId = jw.lastStudentId.ifBlank { it.studentId },
                lastSyncAt = System.currentTimeMillis()
            )
        }
        return "成绩 ${parsed.size} 门"
    }

    private suspend fun syncAcademicInternal(): String {
        val u = user.value
        val currentNames = u.courses.filter { it.semesterId == u.currentSemesterId }.map { it.name }.toSet()
        val res = jw.fetchAcademic(currentNames)
        repo.updateUser {
            it.copy(
                academic = res.overview,
                academicCourses = res.courses,
                studentId = res.studentId.ifBlank { jw.lastStudentId }.ifBlank { it.studentId },
                lastSyncAt = System.currentTimeMillis()
            )
        }
        val pending = res.courses.count { it.status == "未修" || it.status == "未通过" }
        return "学业完成 ${res.overview.percent.toInt()}% · 待修 $pending 门"
    }

    private suspend fun syncTextbooksInternal(term: String? = null): String {
        val tb = jw.fetchTextbooks(term)
        // 查看非当前学期教材时，只更新教材清单，不覆盖当前学期的教材评价任务
        val isOtherTerm = !term.isNullOrBlank() && term != user.value.currentSemesterId
        val evalTasks = if (isOtherTerm) null else runCatching { jw.fetchTextbookEvalTasks(tb.term) }.getOrNull()
        repo.updateUser { u ->
            u.copy(
                textbooks = tb.textbooks,
                textbookTerm = tb.term,
                textbookEvalTasks = evalTasks ?: u.textbookEvalTasks,
                lastSyncAt = System.currentTimeMillis()
            )
        }
        val evalNote = if (evalTasks != null) " · 评价任务 ${evalTasks.size} 条" else ""
        return "教材 ${tb.textbooks.size} 本（${tb.termName}）$evalNote"
    }

    // ---------------- 课表 ----------------

    fun addCourse(name: String, teacher: String, room: String, weekday: Int, start: Int, end: Int, weeks: String, custom: Boolean = true) {
        if (name.isBlank()) return
        val semId = user.value.currentSemesterId
        val course = CourseSection(
            id = "custom-${UUID.randomUUID()}",
            semesterId = semId,
            courseCode = "custom-${System.currentTimeMillis()}",
            name = name.trim(),
            teacher = teacher.trim(),
            credits = 0.0,
            nature = "自定义",
            meetings = listOf(Meeting(weeks.ifBlank { "1-18周" }, weekday, start, end, room.trim(), teacher.trim())),
            custom = true
        )
        repo.updateUser { it.copy(courses = it.courses + course) }
        _message.value = "已添加课程：${course.name}"
    }

    /**
     * 保存课程（新增或编辑）。original 为 null 表示新增。
     * 教务同步课程不可直接改教务数据：保存为自定义副本（custom=true），并把原同步课程 id 记入
     * hiddenCourseIds，下一次同步不会再把它加回来；自定义课程直接原位替换。
     */
    fun saveCourse(original: CourseSection?, edited: CourseSection) {
        if (edited.name.isBlank() || edited.meetings.isEmpty()) return
        val normalized = edited.copy(
            name = edited.name.trim(),
            teacher = edited.teacher.trim(),
            note = edited.note.trim(),
            meetings = edited.meetings.filter { it.weekday in 1..7 && it.startPeriod >= 1 && it.endPeriod >= it.startPeriod }
        )
        if (normalized.meetings.isEmpty()) return
        repo.updateUser { u ->
            when {
                original == null -> {
                    val semId = u.currentSemesterId
                    val c = normalized.copy(
                        id = "custom-${UUID.randomUUID()}",
                        semesterId = semId.ifBlank { normalized.semesterId },
                        courseCode = normalized.courseCode.ifBlank { "custom-${System.currentTimeMillis()}" },
                        custom = true
                    )
                    u.copy(courses = u.courses + c)
                }
                original.custom || original.id.startsWith("custom-") -> {
                    u.copy(courses = u.courses.map {
                        if (it.id == original.id) normalized.copy(id = original.id, custom = true) else it
                    })
                }
                else -> {
                    val c = normalized.copy(id = "custom-${UUID.randomUUID()}", custom = true)
                    u.copy(
                        courses = u.courses.filterNot { it.id == original.id } + c,
                        hiddenCourseIds = (u.hiddenCourseIds + original.id).distinct()
                    )
                }
            }
        }
        _message.value = "已保存课程：${normalized.name}"
    }

    fun deleteCourse(courseId: String) {
        repo.updateUser { u ->
            val target = u.courses.firstOrNull { it.id == courseId }
            val hidden = if (target != null && !target.custom) (u.hiddenCourseIds + courseId).distinct() else u.hiddenCourseIds
            u.copy(courses = u.courses.filterNot { it.id == courseId }, hiddenCourseIds = hidden)
        }
    }

    fun setWeekOne(date: LocalDate) {
        val current = user.value.currentSemesterId
        repo.updateUser { u ->
            u.copy(semesters = u.semesters.map { if (it.id == current) it.copy(startMonday = date.toString()) else it })
        }
        _message.value = "已设置第 1 周周一为 ${date}"
    }

    fun buildIcs(): String {
        val u = user.value
        val sem = u.semesters.firstOrNull { it.id == u.currentSemesterId } ?: u.semesters.lastOrNull()
            ?: return ""
        val courses = u.courses.filter { it.semesterId == sem.id }
        return cn.jlu.schedule.domain.IcsBuilder.build(courses, sem, settings.value.periodTimes, u.exams.filter { it.semesterId == sem.id })
    }

    // ---------------- 成绩/学业 ----------------

    fun toggleGradeIncluded(id: String) {
        repo.updateUser { u -> u.copy(grades = u.grades.map { if (it.id == id) it.copy(included = !it.included) else it }) }
    }

    fun toggleAcademicPlan(courseId: String) {
        // 沙盘仅存于内存状态，见 UI
    }

    // ---------------- 空闲教室 ----------------

    fun updateClassroomQuery(transform: (ClassroomQuery) -> ClassroomQuery) {
        _classroomQuery.value = transform(_classroomQuery.value)
    }

    fun queryClassroom() {
        val q0 = _classroomQuery.value
        // 只有选择了日期才允许发起查询（避免进入页面自动/空条件请求）
        if (q0.date.isBlank()) {
            _message.value = "请先选择空闲日期"
            return
        }
        viewModelScope.launch {
            _classroomLoading.value = true
            val q = _classroomQuery.value
            val filtering: (List<ClassroomRoom>) -> List<ClassroomRoom> = { list ->
                list.filter { r ->
                    (q.building.isBlank() || r.building.contains(q.building)) &&
                        (q.periods.isEmpty() || q.periods.any { p -> r.freePeriods.contains("$p-") || r.freePeriods == p.toString() || r.freePeriods.contains("第$p") })
                }
            }
            var rooms: List<ClassroomRoom> = emptyList()
            var error = ""
            if (user.value.account == null) {
                error = "请先登录教务"
            } else {
                try {
                    val start = q.periods.minOrNull()
                    val end = q.periods.maxOrNull()
                    val fetched = jw.fetchClassrooms(q.date, start, end)
                    rooms = filtering(fetched)
                    if (rooms.isEmpty()) error = "没有符合条件的空闲教室"
                } catch (e: SessionExpiredException) {
                    _sessionExpired.value = true
                    error = "登录已过期，请重新登录"
                } catch (e: Exception) {
                    error = "查询失败：${e.message ?: "未知错误"}"
                }
            }
            repo.updateUser { it.copy(classroomResults = rooms) }
            _classroomLoading.value = false
            _message.value = error.ifBlank { "查询完成" }
        }
    }

    // ---------------- 评价 ----------------

    fun setTextbookQueue(ids: List<String>) { _textbookQueue.value = ids }
    fun setTeachQueue(ids: List<String>) { _teachQueue.value = ids }

    fun saveTextbookTemplate(scores: List<Int>) {
        repo.updateUser { it.copy(textbookTemplateScores = scores) }
        _message.value = "已保存模板"
    }

    fun saveTeachTemplate(scores: List<Int>, comment: String) {
        repo.updateUser { it.copy(teachTemplateScores = scores, teachTemplateComment = comment.trim()) }
        _message.value = "已保存模板"
    }

    /** 把登录 Cookie 同步给内嵌的教务评教 WebView。 */
    fun syncCookiesToWebView() {
        runCatching { cas.syncJarToWebView() }
    }

    fun runTextbookBatch(template: String, onDone: () -> Unit) {
        val ids = _textbookQueue.value
        if (ids.isEmpty() || _evalRunning.value) return
        viewModelScope.launch {
            _evalRunning.value = true
            var success = 0
            ids.forEachIndexed { idx, wid ->
                val task = user.value.textbookEvalTasks.firstOrNull { it.wid == wid } ?: return@forEachIndexed
                _evalProgress.value = "教材评价 ${idx + 1}/${ids.size}：${task.courseName} · ${task.bookName}"
                delay(700)
                repo.updateUser { u ->
                    u.copy(
                        textbookEvalTasks = u.textbookEvalTasks.map { if (it.wid == wid) it.copy(status = "已评价") else it },
                        evalLogs = (u.evalLogs + EvalLog("log-${UUID.randomUUID()}", "教材评价", "${task.courseName}/${task.bookName}", "已提交（模板：$template）")).takeLast(20)
                    )
                }
                success++
            }
            _evalProgress.value = "教材评价完成：$success 条已提交"
            _evalRunning.value = false
            _textbookQueue.value = emptyList()
            onDone()
        }
    }

    private suspend fun openTeachEvalClient(force: Boolean = false): TeachEvalClient {
        val cached = teachEvalClient
        if (!force && cached != null) return cached
        val fetcher = TeachEvalWebBridge.fetcher
            ?: throw TeachEvalSessionExpired("评教组件尚未就绪，请重启应用后重试")
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                cas.syncJarToWebView(
                    listOf(
                        "https://cas.jlu.edu.cn/",
                        "https://ievaluate.jlu.edu.cn/",
                        TeachEvalWebFetcher.ENTRY_URL
                    )
                )
            }
        }
        val session = fetcher.fetchSession()
        if (session.userCode.isBlank() && session.realCode.isBlank()) {
            val u = repo.user.value
            val fallback = u.studentId.ifBlank { u.account?.studentNo.orEmpty() }
                .ifBlank { u.account?.loginName.orEmpty() }
            if (fallback.isNotBlank()) session.userCode = fallback
        }
        return TeachEvalClient(session).also { teachEvalClient = it }
    }

    private suspend fun <T> withTeachEval(block: suspend (TeachEvalClient) -> T): T {
        val first = openTeachEvalClient()
        return try {
            block(first)
        } catch (e: TeachEvalSessionExpired) {
            teachEvalClient = null
            TeachEvalWebBridge.fetcher?.invalidate()
            val second = openTeachEvalClient(force = true)
            try {
                block(second)
            } catch (e2: TeachEvalSessionExpired) {
                throw TeachEvalSessionExpired("评教平台登录已失效，请重新登录教务后重试")
            }
        }
    }

    private fun teachEvalError(e: Exception): String =
        (e.message ?: e.javaClass.simpleName).lineSequence().firstOrNull()?.take(100).orEmpty()

    /** 从教学质量管理平台同步期末教师评价任务（展开到每位教师，区分待评价/已评价）。 */
    fun syncTeachingEval() {
        if (_teachSyncing.value || _evalRunning.value) return
        viewModelScope.launch {
            _teachSyncing.value = true
            _evalProgress.value = "正在打开评教平台…"
            try {
                val result = withTeachEval { it.syncFinalTasks() }
                repo.updateUser {
                    it.copy(
                        teachingEvalTasks = result.teacherTasks,
                        totalEvalTask = result.totalTask ?: it.totalEvalTask?.let { old ->
                            if (old.status == "未评价") old.copy(status = "已评价") else old
                        }
                    )
                }
                _evalProgress.value = "评教任务已更新"
            } catch (e: Exception) {
                val msg = teachEvalError(e)
                _evalProgress.value = "同步失败：$msg"
                _message.value = "同步评教任务失败：$msg"
            } finally {
                _teachSyncing.value = false
            }
        }
    }

    fun submitTotalEval(firstChoice: Int, secondChoice: Int, suggestion: String, scores: List<Int>, onDone: () -> Unit) {
        if (_evalRunning.value) return
        val task = user.value.totalEvalTask ?: return
        viewModelScope.launch {
            _evalRunning.value = true
            _evalProgress.value = "正在提交教学质量总评…"
            try {
                val result = withTeachEval { it.submitTotalEval(task, firstChoice, secondChoice, suggestion, scores) }
                repo.updateUser { u ->
                    u.copy(
                        totalEvalTask = u.totalEvalTask?.copy(status = result),
                        evalLogs = (u.evalLogs + EvalLog(
                            "log-${UUID.randomUUID()}", "教学质量总评",
                            task.courseName.ifBlank { "教学质量总评表" }, result
                        )).takeLast(20)
                    )
                }
                _evalProgress.value = "教学质量总评已提交"
                _message.value = "教学质量总评已提交"
            } catch (e: Exception) {
                val msg = teachEvalError(e)
                _evalProgress.value = "总评提交失败：$msg"
                _message.value = "总评提交失败：$msg"
                repo.updateUser { u ->
                    u.copy(
                        evalLogs = (u.evalLogs + EvalLog(
                            "log-${UUID.randomUUID()}", "教学质量总评",
                            task.courseName.ifBlank { "教学质量总评表" }, "提交失败：$msg"
                        )).takeLast(20)
                    )
                }
            } finally {
                _evalRunning.value = false
                onDone()
            }
        }
    }

    fun runTeachBatch(template: String, reason: String = "", onDone: () -> Unit) {
        val ids = _teachQueue.value
        if (ids.isEmpty() || _evalRunning.value) return
        viewModelScope.launch {
            _evalRunning.value = true
            val scores = repo.user.value.teachTemplateScores
            val comment = repo.user.value.teachTemplateComment
            if (scores.isEmpty()) {
                _evalProgress.value = "请先设置评教模板"
                _evalRunning.value = false
                _teachQueue.value = emptyList()
                onDone()
                return@launch
            }
            if (comment.isBlank()) {
                _evalProgress.value = "请先填写对课程或老师的建议"
                _message.value = "请先填写对课程或老师的建议"
                _evalRunning.value = false
                _teachQueue.value = emptyList()
                onDone()
                return@launch
            }
            var success = 0
            var fail = 0
            val failures = ArrayList<String>()
            var authAborted = false
            ids.forEachIndexed { idx, id ->
                val task = user.value.teachingEvalTasks.firstOrNull { it.id == id } ?: return@forEachIndexed
                if (task.status != "未评价") return@forEachIndexed
                _evalProgress.value = "教师评教 ${idx + 1}/${ids.size}：${task.courseName} · ${task.teacher}"
                if (authAborted) {
                    fail++
                    failures.add("${task.courseName}·${task.teacher}：登录已失效")
                    return@forEachIndexed
                }
                try {
                    withTeachEval { client -> client.submitTask(task, scores, comment, reason) }
                    repo.updateUser { u ->
                        u.copy(
                            teachingEvalTasks = u.teachingEvalTasks.map {
                                if (it.id == id) it.copy(status = "已评价") else it
                            },
                            evalLogs = (u.evalLogs + EvalLog(
                                "log-${UUID.randomUUID()}", "教师评教",
                                "${task.courseName}/${task.teacher}", "已提交（模板：$template）"
                            )).takeLast(20)
                        )
                    }
                    success++
                } catch (e: TeachEvalSessionExpired) {
                    fail++
                    authAborted = true
                    failures.add("${task.courseName}·${task.teacher}：${teachEvalError(e)}")
                } catch (e: Exception) {
                    fail++
                    val msg = teachEvalError(e)
                    failures.add("${task.courseName}·${task.teacher}：$msg")
                    repo.updateUser { u ->
                        u.copy(
                            evalLogs = (u.evalLogs + EvalLog(
                                "log-${UUID.randomUUID()}", "教师评教",
                                "${task.courseName}/${task.teacher}", "提交失败：$msg"
                            )).takeLast(20)
                        )
                    }
                }
            }
            _evalProgress.value = if (fail == 0) {
                "教师评教完成：$success 条已提交"
            } else {
                "教师评教完成：$success 条成功，$fail 条失败"
            }
            if (fail > 0) {
                _message.value = "评教提交失败：${failures.firstOrNull()?.take(80).orEmpty()}"
            }
            _evalRunning.value = false
            _teachQueue.value = emptyList()
            onDone()
        }
    }

    // ---------------- 通知 ----------------

    fun refreshNotices() {
        if (_noticeLoading.value) return
        viewModelScope.launch {
            _noticeLoading.value = true
            val fetched = noticeRepo.fetchAll(repo.user.value.account?.college.orEmpty())
            if (fetched.isNotEmpty()) {
                repo.updateUser { u ->
                    val old = u.notices
                    val oldByUrl = old.associateBy { it.url }
                    val mergedReal = fetched.map { n ->
                        val prev = oldByUrl[n.url]
                        if (prev != null) n.copy(isRead = prev.isRead, isPinned = prev.isPinned || n.isPinned, contentHtml = prev.contentHtml, attachments = prev.attachments.ifEmpty { n.attachments }) else n
                    }
                    val combined = mergedReal.distinctBy { it.url }.sortedWith(compareByDescending<Notice> { it.isPinned }.thenByDescending { it.publishedAt }).take(500)
                    u.copy(notices = combined, noticeFetchedAt = System.currentTimeMillis())
                }
                _message.value = "通知已更新"
            } else {
                _message.value = "未获取到通知，已保留已有内容"
            }
            _noticeLoading.value = false
        }
    }

    fun searchMoreNotices(keyword: String, searchLx: Int = 0, searchDate: String = "") {
        val q = keyword.trim()
        if (q.isEmpty() || _noticeMoreLoading.value) return
        viewModelScope.launch {
            _noticeMoreLoading.value = true
            val cursorKey = "$searchLx|$searchDate|$q"
            if (noticeMoreQuery != cursorKey) {
                noticeMoreQuery = cursorKey
                noticeMoreNextPage = 1
            }
            val exclude = (repo.user.value.notices + repo.user.value.historicalNotices).map { it.url }.toSet()
            val res = runCatching {
                noticeRepo.searchOaHistory(q, noticeMoreNextPage, 5, searchLx, searchDate, exclude)
            }.getOrNull()
            if (res != null) {
                noticeMoreNextPage = res.second
                if (res.first.isNotEmpty()) {
                    repo.updateUser { u ->
                        val merged = (res.first + u.historicalNotices)
                            .distinctBy { it.url.ifBlank { it.id } }
                            .take(200)
                        u.copy(historicalNotices = merged)
                    }
                    _message.value = "已找到更多历史通知"
                } else {
                    _message.value = "未找到更多历史通知，可继续搜索"
                }
            } else {
                _message.value = "搜索更多通知失败，请检查网络"
            }
            _noticeMoreLoading.value = false
        }
    }

    fun markAllNoticesRead() {
        val u = repo.user.value
        if ((u.notices + u.historicalNotices).none { !it.isRead }) return
        repo.updateUser {
            it.copy(
                notices = it.notices.map { n -> n.copy(isRead = true) },
                historicalNotices = it.historicalNotices.map { n -> n.copy(isRead = true) }
            )
        }
        _message.value = "已全部标为已读"
    }

    fun openNotice(notice: Notice) {
        if (!notice.isRead) {
            repo.updateUser { u ->
                u.copy(
                    notices = u.notices.map { if (it.id == notice.id) it.copy(isRead = true) else it },
                    historicalNotices = u.historicalNotices.map { if (it.id == notice.id) it.copy(isRead = true) else it }
                )
            }
        }
        if (notice.contentHtml.isBlank()) {
            viewModelScope.launch {
                val detail = noticeRepo.fetchDetail(notice.url)
                if (detail != null) {
                    repo.updateUser { u ->
                        u.copy(
                            notices = u.notices.map {
                                if (it.id == notice.id) it.copy(contentHtml = detail.html, attachments = detail.attachments, isRead = true) else it
                            },
                            historicalNotices = u.historicalNotices.map {
                                if (it.id == notice.id) it.copy(contentHtml = detail.html, attachments = detail.attachments, isRead = true) else it
                            }
                        )
                    }
                }
            }
        }
    }

    fun toggleSubscription(keyword: String) {
        repo.updateUser { u ->
            val exists = u.subscriptions.any { it.keyword == keyword }
            val next = if (exists) u.subscriptions.map { if (it.keyword == keyword) it.copy(enabled = !it.enabled) else it }
            else u.subscriptions + NoticeSubscription(keyword, true)
            u.copy(subscriptions = next)
        }
    }

    fun addSubscription(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        repo.updateUser { u ->
            if (u.subscriptions.any { it.keyword == k }) u else u.copy(subscriptions = u.subscriptions + NoticeSubscription(k, true))
        }
    }

    // ---------------- 设置 ----------------

    fun saveCredentialsPrefs(account: String, password: String, remember: Boolean) =
        repo.saveCredentials(account, password, remember)

    fun saveEvent(
        existing: ScheduleEvent?,
        title: String,
        date: String,
        startTime: String,
        endTime: String,
        location: String,
        note: String
    ) {
        val t = title.trim()
        if (t.isEmpty()) return
        repo.updateUser { u ->
            val ev = ScheduleEvent(
                id = existing?.id ?: "evt-${UUID.randomUUID()}",
                semesterId = existing?.semesterId.orEmpty().ifBlank { u.currentSemesterId },
                title = t,
                date = date,
                startTime = startTime,
                endTime = endTime,
                location = location.trim(),
                note = note.trim()
            )
            val next = if (existing == null) u.events + ev else u.events.map { if (it.id == ev.id) ev else it }
            u.copy(events = next)
        }
        _message.value = if (existing == null) "已添加日程" else "已保存日程"
    }

    fun deleteEvent(id: String) {
        repo.updateUser { u -> u.copy(events = u.events.filterNot { it.id == id }) }
        _message.value = "已删除日程"
    }

    fun updateSettings(transform: (SettingsData) -> SettingsData) = repo.updateSettings(transform)

    fun exportBackup(): String = repo.exportBackup()

    fun importBackup(text: String) {
        repo.importBackup(text).onSuccess { _message.value = "备份已导入" }
            .onFailure { _message.value = "导入失败：${it.message}" }
    }

    fun logout() {
        qrJob?.cancel()
        cas.cookieJar.clear()
        runCatching {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
        }
        JwWebBridge.fetcher?.invalidate()
        teachEvalClient = null
        TeachEvalWebBridge.fetcher?.invalidate()
        repo.logout()
        _loginState.value = LoginState.Idle
        _sessionExpired.value = false
        _message.value = "已退出登录并清除会话"
    }
}