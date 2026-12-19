package cn.jlu.schedule.ui

import android.app.DatePickerDialog
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.MainViewModel
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDate

@Composable
fun CampusScreen(vm: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val titles = listOf("空闲教室", "教材", "教材评价", "教师评教", "图书馆", "智慧学工", "体育场馆", "校园卡管理")
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            titles.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) })
            }
        }
        when (tab) {
            0 -> ClassroomTab(vm)
            1 -> TextbookTab(vm)
            2 -> TextbookEvalTab(vm)
            3 -> TeachingEvalTab(vm)
            4 -> BrowserWebTab(vm, "图书馆预约", "https://libseat.jlu.edu.cn/")
            5 -> BrowserWebTab(vm, "智慧学工", "https://zhxg.jlu.edu.cn/mstudent/home/appcenter")
            6 -> SportsVenueTab(vm)
            else -> BrowserWebTab(vm, "校园卡管理", "https://ykt.jlu.edu.cn/plat/login?synAccessSource=h5&loginFrom=h5&type=login")
        }
    }
}

private fun sportsVenueUrl(clubId: String, userId: String): String =
    "https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?clubId=${Uri.encode(clubId.trim())}&userId=${Uri.encode(userId.trim())}"

/** 体育场馆预约：clubId 固定为 26，userId 填写企业微信获取的码，可修改并保存。 */
@Composable
private fun SportsVenueTab(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val initialClub = settings.sportsClubId.trim().ifBlank { "26" }
    val initialUser = settings.sportsUserId.trim()
    var clubId by rememberSaveable { mutableStateOf(initialClub) }
    var userId by rememberSaveable { mutableStateOf(initialUser) }
    var loadedUrl by rememberSaveable {
        mutableStateOf(if (initialClub.isNotBlank() && initialUser.isNotBlank()) sportsVenueUrl(initialClub, initialUser) else "")
    }
    var editing by rememberSaveable { mutableStateOf(loadedUrl.isBlank()) }

    fun applyParams() {
        val c = clubId.trim()
        val u = userId.trim()
        if (c.isBlank() || u.isBlank()) return
        vm.updateSettings { it.copy(sportsClubId = c, sportsUserId = u) }
        clubId = c
        userId = u
        loadedUrl = sportsVenueUrl(c, u)
        editing = false
    }

    if (loadedUrl.isBlank()) {
        Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
            if (!editing) {
                OutlinedButton(onClick = { editing = true }) { Text("填写场馆参数") }
            }
        }
    } else {
        BrowserWebTab(vm, "体育场馆预约", loadedUrl, onEditParams = { editing = true })
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("场馆参数") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = clubId,
                        onValueChange = { clubId = it.trim() },
                        label = { Text("clubId（默认 26）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = userId,
                        onValueChange = { userId = it.trim() },
                        label = { Text("userId（企业微信获取）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(enabled = clubId.isNotBlank() && userId.isNotBlank(), onClick = { applyParams() }) { Text("打开") }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text("取消") }
            }
        )
    }
}

/** 通用内嵌浏览器页面：直接展示学校网站（图书馆预约 / 智慧学工 / 体育场馆），支持刷新、返回首页与网页内后退。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BrowserWebTab(vm: MainViewModel, title: String, url: String, onEditParams: (() -> Unit)? = null) {
    val context = LocalContext.current
    var progress by remember { mutableStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    val webView = remember(url) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(false)
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                    canGoBack = view?.canGoBack() == true
                    progress = 100
                }
            }
            runCatching { vm.syncCookiesToWebView() }
            loadUrl(url)
        }
    }
    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }
    BackHandler(enabled = canGoBack) {
        if (webView.canGoBack()) webView.goBack() else canGoBack = false
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (progress in 1..99) {
                Text("$progress%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onEditParams != null) {
                OutlinedButton(onClick = onEditParams) { Text("参数") }
            }
            OutlinedButton(onClick = { webView.reload() }) { Text("刷新") }
            OutlinedButton(onClick = { webView.loadUrl(url) }) { Text("首页") }
        }
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun ClassroomTab(vm: MainViewModel) {
    val q by vm.classroomQuery.collectAsStateWithLifecycle()
    val loading by vm.classroomLoading.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val buildings = listOf("全部", "逸夫楼", "萃文楼", "敬信楼", "第三教学楼", "计算机楼")
    val context = LocalContext.current
    // 初始不填日期、不自动查询；只有用户选择日期并点击“查询空闲教室”才发起请求
    var date by remember { mutableStateOf(q.date) }
    fun openDatePicker() {
        val init = runCatching { LocalDate.parse(date) }.getOrNull() ?: LocalDate.now()
        DatePickerDialog(
            context,
            { _, year, month, day ->
                date = LocalDate.of(year, month + 1, day).toString()
            },
            init.year, init.monthValue - 1, init.dayOfMonth
        ).show()
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "空闲教室查询") {
                Text("选择日期与节次后查询", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { openDatePicker() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (date.isBlank()) "选择空闲日期（必选）" else "空闲日期：$date（点击修改）")
                }
                Spacer(Modifier.height(6.dp))
                Text("教学楼", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    buildings.forEach { b ->
                        val selected = (q.building.ifBlank { "全部" }) == b
                        FilterChip(selected = selected, onClick = {
                            vm.updateClassroomQuery { it.copy(building = if (b == "全部") "" else b) }
                        }, label = { Text(b) })
                    }
                }
                Text("空闲节次（可多选）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..12).forEach { p ->
                        FilterChip(selected = p in q.periods, onClick = {
                            vm.updateClassroomQuery { cur -> cur.copy(periods = if (p in cur.periods) cur.periods - p else cur.periods + p) }
                        }, label = { Text("$p 节") })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (date.isNotBlank()) {
                            vm.updateClassroomQuery { it.copy(date = date) }
                            vm.queryClassroom()
                        }
                    },
                    enabled = !loading && date.isNotBlank()
                ) { Text(if (loading) "查询中…" else "查询空闲教室") }
            }
        }
        if (loading) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.width(28.dp).height(28.dp), strokeWidth = 3.dp)
                }
            }
        }
        item {
            Text("查询结果（${user.classroomResults.size} 间）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
        }
        items(user.classroomResults, key = { it.building + it.roomName }) { room ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${room.building} ${room.roomName}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    Text("空闲节次：${room.freePeriods}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Tag(room.type, if (room.type == "普通教室") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${room.seats} 座", style = MaterialTheme.typography.bodyMedium)
                        Text(if (room.canBorrow) "可借用" else "不可借用", style = MaterialTheme.typography.labelSmall, color = if (room.canBorrow) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (user.classroomResults.isEmpty() && !loading) {
            item { EmptyState(if (date.isBlank()) "请先选择日期，再点击“查询空闲教室”" else "暂无结果，点击“查询空闲教室”开始") }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TextbookTab(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var keyword by remember { mutableStateOf("") }
    val list = user.textbooks.filter {
        keyword.isBlank() || it.bookName.contains(keyword, true) || it.courseName.contains(keyword, true) || it.isbn.contains(keyword)
    }
    val courseNames = remember(user.courses) { user.courses.map { it.name }.toSet() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "教材查询") {
                Text("共 ${user.textbooks.size} 本", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.syncTextbooks() }, enabled = !syncing, modifier = Modifier.weight(1f)) {
                        Text(if (syncing) "同步中…" else "同步教材")
                    }
                    OutlinedButton(
                        enabled = user.textbooks.isNotEmpty(),
                        onClick = {
                            val text = user.textbooks.joinToString("\n") { tb ->
                                if (tb.isbn.isNotBlank()) "${tb.bookName}\t${tb.isbn}" else tb.bookName
                            }
                            clipboard.setText(AnnotatedString(text))
                            vm.notify("已复制 ${user.textbooks.size} 本教材的书名与 ISBN")
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("复制书名与 ISBN") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(keyword, { keyword = it }, label = { Text("搜索课程 / 教材 / ISBN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        items(list, key = { it.id }) { tb ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tb.courseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(6.dp))
                            Tag(tb.nature, if (tb.nature.contains("主用")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                            if (tb.courseName in courseNames) {
                                Spacer(Modifier.width(6.dp))
                                Tag("我的课表", MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        Text(tb.bookName, style = MaterialTheme.typography.bodyMedium)
                        if (tb.position.isNotBlank() || tb.remark.isNotBlank()) {
                            Text("定位：${tb.position.ifBlank { "—" }} ${tb.remark}".trim(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (tb.reference.isNotBlank()) {
                            Text("参考教材：${tb.reference}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (tb.isbn.isNotBlank()) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(tb.isbn))
                            vm.notify("已复制 ISBN：${tb.isbn}")
                        }) { Text("复制 ISBN") }
                    }
                }
            }
        }
        if (list.isEmpty()) item { EmptyState("没有匹配的教材") }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TextbookEvalTab(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val running by vm.evalRunning.collectAsStateWithLifecycle()
    val progress by vm.evalProgress.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    val pending = user.textbookEvalTasks.filter { it.status == "未评价" }
    val evaluated = user.textbookEvalTasks.size - pending.size
    // 教材评价项目固定为 8 项；旧的自由项数模板视为未设置
    val savedScores = user.textbookTemplateScores.takeIf { it.size == cn.jlu.schedule.data.TEXTBOOK_EVAL_ITEMS.size } ?: emptyList()
    val template = if (savedScores.isNotEmpty()) "各项得分 ${savedScores.joinToString("/")}" else "未设置"

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "学生教材评价") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("待评价", pending.size.toString(), "门课程教材", Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                    StatTile("已评价", evaluated.toString(), "已完成", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.height(8.dp))
                Text("逐项打分，提交前确认。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.syncTextbooks() }, enabled = !syncing) {
                        Text(if (syncing) "同步中…" else "同步评价任务")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("评分模板（8 项，共 100 分）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showTemplateDialog = true }) { Text("设置得分") }
                    Text(
                        if (savedScores.isEmpty()) "尚未设置" else template,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { selected = if (selected.size == pending.size) emptySet() else pending.map { it.wid }.toSet() }) {
                        Text(if (selected.size == pending.size && pending.isNotEmpty()) "取消全选" else "全选待评")
                    }
                    Button(enabled = selected.isNotEmpty() && !running && savedScores.isNotEmpty(), onClick = { confirm = true }) {
                        Text("评价（${selected.size}）")
                    }
                }
                if (progress.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(progress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item { Text("待评价列表（${pending.size}）", style = MaterialTheme.typography.titleMedium) }
        items(pending, key = { it.wid }) { t ->
            val checked = t.wid in selected
            SectionCard(modifier = Modifier.clickable { selected = if (checked) selected - t.wid else selected + t.wid }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { selected = if (checked) selected - t.wid else selected + t.wid })
                    Column(Modifier.weight(1f)) {
                        Text(t.courseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("${t.bookName}${if (t.isbn.isNotBlank()) " · ISBN ${t.isbn}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Tag(t.status, MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item { Text("已评价记录", style = MaterialTheme.typography.titleMedium) }
        items(user.textbookEvalTasks.filter { it.status != "未评价" }, key = { "done-" + it.wid }) { t ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.courseName} · ${t.bookName}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Tag("已评价", MaterialTheme.colorScheme.tertiary)
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("确认提交教材评价？") },
            text = { Text("将为 ${selected.size} 门教材提交评价，提交后不可修改。") },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    vm.setTextbookQueue(selected.toList())
                    vm.runTextbookBatch(template) { selected = emptySet() }
                }) { Text("确认提交") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("再检查一下") } }
        )
    }

    if (showTemplateDialog) {
        FixedTextbookTemplateDialog(
            initialScores = savedScores,
            onDismiss = { showTemplateDialog = false },
            onSave = { scores ->
                vm.saveTextbookTemplate(scores)
                showTemplateDialog = false
            }
        )
    }
}

/** 教材指标评分固定 8 项：逐项输入得分（0..该项分值），不允许增删项目。 */
@Composable
private fun FixedTextbookTemplateDialog(
    initialScores: List<Int>,
    onDismiss: () -> Unit,
    onSave: (List<Int>) -> Unit
) {
    val items = cn.jlu.schedule.data.TEXTBOOK_EVAL_ITEMS
    val scores = remember {
        androidx.compose.runtime.mutableStateListOf<String>().apply {
            items.forEachIndexed { i, _ -> add(initialScores.getOrNull(i)?.toString() ?: "") }
        }
    }
    val allValid = scores.size == items.size && scores.withIndex().all { (i, v) ->
        val n = v.trim().toIntOrNull()
        n != null && n in 0..items[i].maxScore
    }
    val total = scores.mapNotNull { it.trim().toIntOrNull() }.sum()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("教材指标评分（固定 8 项）") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("评价项目与分值固定，请逐项输入得分：", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                items.forEachIndexed { i, item ->
                    Column {
                        Text("${i + 1}. ${item.label}（分值 ${item.maxScore}）", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        OutlinedTextField(
                            value = scores[i],
                            onValueChange = { text ->
                                val digits = text.filter { c -> c.isDigit() }.take(2)
                                val n = digits.toIntOrNull()
                                scores[i] = if (n != null && n > item.maxScore) item.maxScore.toString() else digits
                            },
                            label = { Text("得分（0-${item.maxScore}）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Text("当前合计：$total / 100 分", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            Button(
                enabled = allValid,
                onClick = { onSave(scores.map { it.trim().toInt() }) }
            ) { Text("保存模板") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun TeachingEvalTab(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val running by vm.evalRunning.collectAsStateWithLifecycle()
    val progress by vm.evalProgress.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    var showWeb by remember { mutableStateOf(false) }
    val savedScores = user.teachTemplateScores
    val savedComment = user.teachTemplateComment
    val template = if (savedScores.isNotEmpty()) "自定义(${savedScores.joinToString("/")})" else "未设置"
    val pending = user.teachingEvalTasks.filter { it.status == "未评价" }
    val done = user.teachingEvalTasks.filter { it.status != "未评价" }

    if (showWeb) {
        TeachEvalWebPanel(
            vm = vm,
            scores = savedScores,
            comment = savedComment,
            onClose = { showWeb = false }
        )
        return
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "教师课堂教学质量评价") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("待评价", pending.size.toString(), "位教师", Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                    StatTile("已评价", done.size.toString(), "已完成", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.height(8.dp))
                Text("打开教务评教页面，进入教师问卷后按模板填写并提交；提交后不可修改。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.syncCookiesToWebView(); showWeb = true }) { Text("打开教务评教") }
                Spacer(Modifier.height(8.dp))
                Text("评分模板", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showTemplateDialog = true }) { Text("自定义模板") }
                    Text(
                        if (savedScores.isEmpty()) "未设置" else template,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { selected = if (selected.size == pending.size) emptySet() else pending.map { it.id }.toSet() }) {
                        Text(if (selected.size == pending.size && pending.isNotEmpty()) "取消全选" else "全选待评")
                    }
                    Button(enabled = selected.isNotEmpty() && !running && savedScores.isNotEmpty(), onClick = { confirm = true }) {
                        Text("评价（${selected.size}）")
                    }
                }
                if (progress.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(progress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item { Text("待评任务（${pending.size}）", style = MaterialTheme.typography.titleMedium) }
        items(pending, key = { it.id }) { t ->
            val checked = t.id in selected
            SectionCard(modifier = Modifier.clickable { selected = if (checked) selected - t.id else selected + t.id }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { selected = if (checked) selected - t.id else selected + t.id })
                    Column(Modifier.weight(1f)) {
                        Text("${t.courseName} · ${t.teacher}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("${t.semester} · ${t.questionnaire}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Tag("未评价", MaterialTheme.colorScheme.secondary)
                }
            }
        }
        if (pending.isEmpty()) item { EmptyState("当前没有待评教学任务") }
        item { Text("已完成", style = MaterialTheme.typography.titleMedium) }
        items(done, key = { "done-" + it.id }) { t ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.courseName} · ${t.teacher}", style = MaterialTheme.typography.bodyMedium)
                        Text(t.semester, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Tag("已评价", MaterialTheme.colorScheme.tertiary)
                }
            }
        }
        if (user.evalLogs.isNotEmpty()) {
            item { Text("评价日志", style = MaterialTheme.typography.titleMedium) }
            items(user.evalLogs.reversed().take(5), key = { log -> log.id }) { log ->
                SectionCard {
                    Text("${log.type} · ${log.target}", style = MaterialTheme.typography.bodyMedium)
                    Text(log.result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("确认提交教师评教？") },
            text = { Text("将为 ${selected.size} 位教师提交评教，提交后不可修改。") },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    vm.setTeachQueue(selected.toList())
                    vm.runTeachBatch(template) { selected = emptySet() }
                }) { Text("确认提交") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("再检查一下") } }
        )
    }

    if (showTemplateDialog) {
        CustomScoreTemplateDialog(
            title = "自定义评教成绩",
            initialScores = savedScores,
            initialComment = savedComment,
            onDismiss = { showTemplateDialog = false },
            onSave = { scores, comment ->
                vm.saveTeachTemplate(scores, comment)
                showTemplateDialog = false
            }
        )
    }
}

/**
 * 自定义评教模板：不提供“全项最高/合格”快捷选项，必须逐项输入每个评价成绩。
 * 默认 5 项，可增减；满分上限以实际评价页面每项 aria-valuemax 为准（填写时自动截断）。
 */
@Composable
private fun CustomScoreTemplateDialog(
    title: String,
    initialScores: List<Int>,
    initialComment: String?,
    onDismiss: () -> Unit,
    onSave: (List<Int>, String) -> Unit
) {
    val count = if (initialScores.isNotEmpty()) initialScores.size else 5
    val scores = remember {
        androidx.compose.runtime.mutableStateListOf<String>().apply {
            for (i in 0 until count) add(initialScores.getOrNull(i)?.toString() ?: "")
        }
    }
    var comment by remember { mutableStateOf(initialComment.orEmpty()) }
    val allFilled = scores.isNotEmpty() && scores.all { it.trim().toIntOrNull() != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.height(420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("请逐项输入各项评价成绩：", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                scores.forEachIndexed { i, v ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = v,
                            onValueChange = { text -> scores[i] = text.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("评价项 ${i + 1} 成绩") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (scores.size > 1) {
                            TextButton(onClick = { scores.removeAt(i) }) { Text("删除") }
                        }
                    }
                }
                OutlinedButton(onClick = { scores.add("") }, modifier = Modifier.fillMaxWidth()) { Text("＋ 新增评价项") }
                if (initialComment != null) {
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("评语（可选）") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = allFilled,
                onClick = {
                    val list = scores.mapNotNull { it.trim().toIntOrNull() }
                    if (list.isNotEmpty()) onSave(list, comment)
                }
            ) { Text("保存模板") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 内嵌教务「教学评价」页面（appShow 入口，携带 CAS 会话），并用自定义模板自动填写/提交当前问卷。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TeachEvalWebPanel(
    vm: MainViewModel,
    scores: List<Int>,
    comment: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf("正在加载教务教学评价页面…") }
    val webView = remember {
        val wv = WebView(context)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        wv.webViewClient = WebViewClient()
        vm.syncCookiesToWebView()
        wv.loadUrl("https://iedu.jlu.edu.cn/jwapp/sys/emaphome/appShow.do?id=cd6212685e454a899d6c0b8dec288897")
        wv
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { runCatching { webView.destroy() } }
    }
    fun evalJs(script: String, onResult: (String) -> Unit) {
        webView.evaluateJavascript(script) { raw ->
            val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw.orEmpty()
            onResult(decoded)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = onClose) { Text("关闭评教") }
            OutlinedButton(onClick = { webView.reload(); status = "正在重新加载…" }) { Text("刷新") }
            OutlinedButton(onClick = {
                val probe = """
                    (function(){
                      var inputs=Array.from(document.querySelectorAll('input.ant-input-number-input,[class*="ant-input-number-input"]'));
                      var items=inputs.map(function(inp,i){
                        var max=parseInt(inp.getAttribute('aria-valuemax')||inp.getAttribute('max')||'100',10)||100;
                        return {i:i+1,max:max};
                      });
                      var tas=document.querySelectorAll('textarea').length;
                      return JSON.stringify({ok:true,count:items.length,textareas:tas,items:items,url:location.href,title:document.title});
                    })()
                """.trimIndent()
                evalJs(probe) { res ->
                    status = runCatching {
                        val o = JSONObject(res)
                        val n = o.optInt("count", 0)
                        val arr = o.optJSONArray("items")
                        val maxInfo = ArrayList<String>()
                        if (arr != null) for (i in 0 until arr.length()) {
                            val it = arr.getJSONObject(i)
                            maxInfo.add("第${it.optInt("i")}项满分${it.optInt("max")}")
                        }
                        if (n == 0) "当前页面未检测到评价成绩输入框：请先进入「我的任务」中某个教师的评价问卷"
                        else "检测到 $n 项评价指标（${maxInfo.joinToString("，")}），文本框 ${o.optInt("textareas")} 个"
                    }.getOrElse { "解析检测结果失败：${it.message}" }
                }
            }) { Text("检测评价项") }
            Button(onClick = {
                if (scores.isEmpty()) {
                    status = "尚未设置模板，请先在上方「自定义模板」中填写成绩"
                } else {
                    val scoresJs = scores.joinToString(",", "[", "]")
                    val commentJs = JSONObject.quote(comment)
                    val fill = """
                        (function(){
                          function fire(el,t){try{el.dispatchEvent(new Event(t,{bubbles:true}));}catch(e){}}
                          function setInput(inp,v){
                            inp.focus();
                            var setter=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;
                            setter.call(inp,String(v));
                            fire(inp,'input');fire(inp,'change');fire(inp,'blur');
                          }
                          function setTextarea(ta,text){
                            var setter=Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype,'value').set;
                            setter.call(ta,text);
                            fire(ta,'input');fire(ta,'change');
                          }
                          var scores=$scoresJs;
                          var comment=$commentJs;
                          var inputs=Array.from(document.querySelectorAll('input.ant-input-number-input,[class*="ant-input-number-input"]'));
                          if(!inputs.length){return JSON.stringify({ok:false,error:'未找到评价成绩输入框，请先进入具体教师的评价问卷页面'});}
                          if(!scores.length){return JSON.stringify({ok:false,error:'尚未设置自定义评价成绩'});}
                          for(var i=0;i<inputs.length;i++){
                            var max=parseInt(inputs[i].getAttribute('aria-valuemax')||inputs[i].getAttribute('max')||'100',10)||100;
                            var raw=scores[Math.min(i,scores.length-1)];
                            setInput(inputs[i],Math.max(0,Math.min(max,raw)));
                          }
                          var tas=Array.from(document.querySelectorAll('textarea'));
                          tas.forEach(function(ta){ if(comment && !ta.value) setTextarea(ta,comment); });
                          try{
                            var cards=Array.from(document.querySelectorAll('[class*="card_item"]'));
                            var clicked=0;
                            cards.forEach(function(c){
                              var s=(c.getAttribute('style')||'').replace(/\s/g,'');
                              if(clicked<3 && (s.indexOf('rgb(221,245,235)')>=0 || s.indexOf('221,245,235')>=0)){ c.click(); clicked++; }
                            });
                          }catch(e){}
                          setTimeout(function(){
                            var btn=document.querySelector('button[class*="submit"],button.ant-btn-primary');
                            if(btn) btn.click();
                            setTimeout(function(){
                              var ta=document.querySelector('.ant-modal-content textarea');
                              if(ta) setTextarea(ta, comment || '很好');
                              setTimeout(function(){
                                var ok=document.querySelector('.ant-modal-content .ant-btn-primary');
                                if(ok) ok.click();
                              },450);
                            },1000);
                          },700);
                          return JSON.stringify({ok:true,count:inputs.length,textareas:tas.length});
                        })()
                    """.trimIndent()
                    status = "正在按自定义模板填写并提交…"
                    evalJs(fill) { res ->
                        status = runCatching {
                            val o = JSONObject(res)
                            if (!o.optBoolean("ok", false)) "填写失败：${o.optString("error")}"
                            else "已填写 ${o.optInt("count")} 项成绩并触发提交，请在页面确认结果（提交后不可修改）"
                        }.getOrElse { "填写脚本执行异常：${it.message}" }
                    }
                }
            }) { Text("按模板填写并提交") }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().weight(1f))
    }
}