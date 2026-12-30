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
import androidx.compose.material3.TabRow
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
    val titles = listOf("空闲教室", "教材", "教材评价", "教师评教")
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            titles.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> ClassroomTab(vm)
            1 -> TextbookTab(vm)
            2 -> TextbookEvalTab(vm)
            else -> TeachingEvalTab(vm)
        }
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
    val initialTerm = remember {
        val raw = user.textbookTerm.ifBlank { user.currentSemesterId }
        if (Regex("^\\d{4}-\\d{4}-[12]$").matches(raw)) raw else {
            val now = java.time.LocalDate.now()
            val startYear = if (now.monthValue >= 8) now.year else now.year - 1
            val part = if (now.monthValue in 2..7) 2 else 1
            "$startYear-${startYear + 1}-$part"
        }
    }
    var selectedTerm by remember { mutableStateOf(initialTerm) }
    var showTermDialog by remember { mutableStateOf(false) }
    val list = user.textbooks.filter {
        keyword.isBlank() || it.bookName.contains(keyword, true) || it.courseName.contains(keyword, true) || it.isbn.contains(keyword)
    }
    val courseNames = remember(user.courses) { user.courses.map { it.name }.toSet() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "教材查询") {
                Row(
                    Modifier.fillMaxWidth().clickable { showTermDialog = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "学年学期：${cn.jlu.schedule.data.JwNativeClient.formatTermName(selectedTerm)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    Text("切换", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "共 ${user.textbooks.size} 本" + if (user.textbookTerm.isNotBlank()) "（${cn.jlu.schedule.data.JwNativeClient.formatTermName(user.textbookTerm)}）" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.syncTextbooks(selectedTerm) }, enabled = !syncing, modifier = Modifier.weight(1f)) {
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
    if (showTermDialog) {
        TermPickerDialog(
            title = "选择教材学年学期",
            currentTerm = selectedTerm,
            busy = syncing,
            confirmText = "切换并同步",
            onDismiss = { showTermDialog = false },
            onConfirm = { term ->
                showTermDialog = false
                selectedTerm = term
                vm.syncTextbooks(term)
            }
        )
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
    val syncing by vm.teachSyncing.collectAsStateWithLifecycle()
    val progress by vm.evalProgress.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    var showTotalDialog by remember { mutableStateOf(false) }
    var showHighReasonDialog by remember { mutableStateOf(false) }
    var highReason by remember { mutableStateOf("") }
    val totalTask = user.totalEvalTask
    val savedScores = user.teachTemplateScores.takeIf { it.size == TEACH_EVAL_SCORE_ITEMS.size } ?: emptyList()
    val savedComment = user.teachTemplateComment
    val templateReady = savedScores.isNotEmpty() && savedComment.isNotBlank()
    val template = if (savedScores.isNotEmpty()) "固定模板(${savedScores.joinToString("/")})合计${savedScores.sum()}分" else "未设置"
    val pending = user.teachingEvalTasks.filter { it.status == "未评价" }
    val done = user.teachingEvalTasks.filter { it.status != "未评价" }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "教师课堂教学质量评价") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("待评价", pending.size.toString(), "位教师", Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                    StatTile("已评价", done.size.toString(), "已完成", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "从吉林大学教学质量管理平台同步期末教师评价问卷，按自定义成绩逐位提交。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.syncTeachingEval() },
                    enabled = !syncing && !running
                ) { Text(if (syncing) "同步中…" else "同步评教任务") }
                Spacer(Modifier.height(8.dp))
                Text("评分模板", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showTemplateDialog = true }, enabled = !running) { Text("设置模板") }
                    Text(
                        if (savedScores.isEmpty()) "未设置" else template,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        selected = if (selected.size == pending.size) emptySet() else pending.map { it.id }.toSet()
                    }, enabled = pending.isNotEmpty() && !running) {
                        Text(if (selected.size == pending.size && pending.isNotEmpty()) "取消全选" else "全选待评")
                    }
                    Button(
                        enabled = selected.isNotEmpty() && !running && templateReady,
                        onClick = { confirm = true }
                    ) {
                        Text("评价（${selected.size}）")
                    }
                }
                if (progress.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(progress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (totalTask != null) {
            item {
                SectionCard(title = "教学质量总评") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                totalTask.courseName.ifBlank { "教学质量总评表" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            if (totalTask.startTime.isNotBlank() || totalTask.endTime.isNotBlank()) {
                                Text(
                                    listOf(totalTask.startTime, totalTask.endTime).filter { it.isNotBlank() }.joinToString(" - "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Tag(
                            if (totalTask.status == "未评价") "未评价" else totalTask.status,
                            if (totalTask.status == "未评价") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (totalTask.status == "未评价") {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { showTotalDialog = true },
                            enabled = !running && !syncing
                        ) { Text("填写总评") }
                    }
                }
            }
        }
        item { Text("待评任务（${pending.size}）", style = MaterialTheme.typography.titleMedium) }
        items(pending, key = { it.id }) { t ->
            val checked = t.id in selected
            SectionCard(modifier = Modifier.clickable { selected = if (checked) selected - t.id else selected + t.id }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = checked,
                        enabled = !running,
                        onCheckedChange = { selected = if (checked) selected - t.id else selected + t.id }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${t.courseName.ifBlank { t.questionnaire }} · ${t.teacher.ifBlank { "未知教师" }}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "${t.semester} · ${t.questionnaire}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (t.startTime.isNotBlank() || t.endTime.isNotBlank()) {
                            Text(
                                listOf(t.startTime, t.endTime).filter { it.isNotBlank() }.joinToString(" - "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Tag("未评价", MaterialTheme.colorScheme.secondary)
                }
            }
        }
        if (pending.isEmpty()) item { EmptyState("暂无待评价教师，点击「同步评教任务」从评教平台获取") }
        if (done.isNotEmpty()) {
            item { Text("已完成", style = MaterialTheme.typography.titleMedium) }
            items(done, key = { "done-" + it.id }) { t ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${t.courseName} · ${t.teacher}", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${t.semester} · ${t.questionnaire}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Tag(t.status, MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
        if (user.evalLogs.isNotEmpty()) {
            item { Text("评价日志", style = MaterialTheme.typography.titleMedium) }
            items(user.evalLogs.reversed().take(20), key = { log -> log.id }) { log ->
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
                    if (savedScores.sum() >= 95) {
                        highReason = ""
                        showHighReasonDialog = true
                    } else {
                        vm.setTeachQueue(selected.toList())
                        vm.runTeachBatch(template, "") { selected = emptySet() }
                    }
                }) { Text("确认提交") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("再检查一下") } }
        )
    }

    if (showHighReasonDialog) {
        AlertDialog(
            onDismissRequest = { showHighReasonDialog = false },
            title = { Text("填写评教原因") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "当前评分模板合计 ${savedScores.sum()} 分，达到 95 分及以上，需要填写评教原因。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = highReason,
                        onValueChange = { highReason = it.take(300) },
                        label = { Text("评教原因（必填）") },
                        isError = highReason.isBlank(),
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = highReason.isNotBlank() && !running,
                    onClick = {
                        val reason = highReason.trim()
                        showHighReasonDialog = false
                        vm.setTeachQueue(selected.toList())
                        vm.runTeachBatch(template, reason) { selected = emptySet() }
                    }
                ) { Text("确认提交") }
            },
            dismissButton = { TextButton(onClick = { showHighReasonDialog = false }) { Text("取消") } }
        )
    }

    if (showTemplateDialog) {
        TeachEvalTemplateDialog(
            initialScores = savedScores,
            initialComment = savedComment,
            onDismiss = { showTemplateDialog = false },
            onSave = { scores, comment ->
                vm.saveTeachTemplate(scores, comment)
                showTemplateDialog = false
            }
        )
    }

    if (showTotalDialog && totalTask != null && totalTask.status == "未评价") {
        TotalEvalDialog(
            courseName = totalTask.courseName.ifBlank { "教学质量总评表" },
            enabled = !running,
            onDismiss = { showTotalDialog = false },
            onSubmit = { first, second, suggestion, scores ->
                vm.submitTotalEval(first, second, suggestion, scores) {
                    showTotalDialog = false
                }
            }
        )
    }
}

/** 教学质量总评：固定为 2 个满意度单选、1 个建议文本（0/3000）、4 个 0~10 认同度打分。 */
@Composable
private fun TotalEvalDialog(
    courseName: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (Int, Int, String, List<Int>) -> Unit
) {
    val satisfaction = listOf("非常满意", "满意", "一般", "不满意", "非常不满意")
    var firstChoice by remember { mutableStateOf(0) }
    var secondChoice by remember { mutableStateOf(0) }
    var suggestion by remember { mutableStateOf("") }
    val scoreInputs = remember { androidx.compose.runtime.mutableStateListOf("", "", "", "") }
    val scoreQuestions = listOf(
        "通过本学期的学习，我可以理解并掌握本学期所学课程的主要内容，学有所获。（1为非常不认同，10为非常认同）",
        "通过本学期的学习，我取得了学习成果，有自身能力和素质提高的成就感和满足感。（1为非常不认同，10为非常认同）",
        "通过本学期的学习，我对所学专业的兴趣不断增加，认同感较高。（1为非常不认同，10为非常认同）",
        "通过本学期的学习，培养了我良好的探究精神，提高了创新能力。（1为非常不认同，10为非常认同）"
    )
    val parsedScores = scoreInputs.map { it.trim().toIntOrNull() }
    val scoresValid = parsedScores.size == 4 && parsedScores.all { it != null && it in 0..10 }
    val canSubmit = firstChoice in 1..5 && secondChoice in 1..5 && scoresValid
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("教学质量总评") },
        text = {
            Column(
                Modifier.height(480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(courseName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("1. 您对学院教学管理工作的满意度", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    satisfaction.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = firstChoice == idx + 1,
                            onClick = { firstChoice = idx + 1 },
                            label = { Text(label) }
                        )
                    }
                }
                Text("2. 您对学校教学管理工作的满意度", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    satisfaction.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = secondChoice == idx + 1,
                            onClick = { secondChoice = idx + 1 },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = suggestion,
                    onValueChange = { suggestion = it.take(3000) },
                    label = { Text("3. 您对学院和学校教学工作有何意见和建议？") },
                    supportingText = { Text("输入字数 ${suggestion.length}/3000") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                scoreQuestions.forEachIndexed { i, question ->
                    Column {
                        Text("${i + 4}. $question", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        OutlinedTextField(
                            value = scoreInputs[i],
                            onValueChange = { text ->
                                val digits = text.filter { c -> c.isDigit() }.take(2)
                                val n = digits.toIntOrNull()
                                scoreInputs[i] = if (n != null && n > 10) "10" else digits
                            },
                            label = { Text("得分（0-10）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Text(
                    "请完成全部评分项；第 3 项选填，最多 3000 字。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = canSubmit && enabled,
                onClick = {
                    val scores = scoreInputs.map { it.trim().toInt() }
                    onSubmit(firstChoice, secondChoice, suggestion, scores)
                }
            ) { Text("提交总评") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private data class TeachEvalScoreItem(val label: String, val maxScore: Int)

/** 与评教问卷固定的 7 个评分项一致：满分依次为 20、15、15、20、10、10、10。 */
private val TEACH_EVAL_SCORE_ITEMS = listOf(
    TeachEvalScoreItem(
        "我认为本门课程的教学目标明确，安排清晰合理，教学内容紧跟学科前沿和社会发展，能够激发我的学习兴趣，课程学习资源（教材、课件、推荐阅读材料、网络辅助资源等）对我学习很有帮助。",
        20
    ),
    TeachEvalScoreItem(
        "我认为教师言行举止得当，公平公正，关爱学生，能将知识传授与价值观引领相结合，在教学过程中向我传播了优秀文化和正能量。",
        15
    ),
    TeachEvalScoreItem(
        "我认为教师讲授条理清晰，例证恰当，重难点突出，能够将理论与实际相结合，让我听得懂、听得明白。",
        15
    ),
    TeachEvalScoreItem(
        "我认为教师通过案例、情景模拟、问题研讨等方法启发了我的学习思路，激发了我的学习热情，我被鼓励积极参与到课堂活动中，与老师同学互动交流，并能及时得到教师的辅导答疑。",
        20
    ),
    TeachEvalScoreItem(
        "通过本课程的学习，加强了我对所修专业或学科的认知，或帮助我提升了综合素质。",
        10
    ),
    TeachEvalScoreItem(
        "通过本课程的学习，我掌握了该门课程的基础理论知识。",
        10
    ),
    TeachEvalScoreItem(
        "通过本课程的学习，我提升了自主学习能力和综合应用知识分析问题、解决问题的能力。",
        10
    )
)

private const val TEACH_EVAL_SUGGESTION_MAX = 3000

private val TEACH_EVAL_SUGGESTION_TAGS = listOf(
    "教书育人", "理论联系实际", "有挑战性", "融入前沿知识", "教学方法多样", "师生互动良好", "受益匪浅",
    "缺乏案例", "难度太大", "内容陈旧过时", "教学方法单一", "互动少", "没学会", "知识掌握不牢固"
)

/**
 * 评教模板：按图片固定为 7 个评分项 + 第 8 项文字建议（0/3000），不允许增删项目。
 * 逐项输入成绩，总分达到 95 分及以上时第 8 项（评教原因）必须填写，不提供默认原因。
 */
@Composable
private fun TeachEvalTemplateDialog(
    initialScores: List<Int>,
    initialComment: String?,
    onDismiss: () -> Unit,
    onSave: (List<Int>, String) -> Unit
) {
    val items = TEACH_EVAL_SCORE_ITEMS
    val scores = remember {
        androidx.compose.runtime.mutableStateListOf<String>().apply {
            items.forEachIndexed { i, _ ->
                val v = initialScores.getOrNull(i)?.let { n -> n.coerceIn(0, items[i].maxScore) }
                add(v?.toString() ?: "")
            }
        }
    }
    var comment by remember { mutableStateOf(initialComment.orEmpty().take(TEACH_EVAL_SUGGESTION_MAX)) }
    val parsed = scores.map { it.trim().toIntOrNull() }
    val allValid = scores.size == items.size && parsed.withIndex().all { (i, n) ->
        n != null && n in 0..items[i].maxScore
    }
    val scoreTotal = parsed.filterNotNull().sum()
    val commentMissing = comment.isBlank()
    val canSave = allValid && !commentMissing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("评教模板（固定 8 项）") },
        text = {
            Column(
                Modifier.height(460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "评分项和分值固定，请逐项输入得分（总分 100 分）：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                items.forEachIndexed { i, item ->
                    Column {
                        Text("${i + 1}. ${item.label}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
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
                Text("当前合计：$scoreTotal / 100 分", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Text("8. 我对本门课程或老师的建议（必填，可点击标签添加）", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TEACH_EVAL_SUGGESTION_TAGS.forEach { tag ->
                        val token = "$tag；"
                        FilterChip(
                            selected = comment.contains(token),
                            onClick = {
                                if (comment.contains(token)) {
                                    comment = comment.replace(token, "")
                                } else if (comment.length + token.length <= TEACH_EVAL_SUGGESTION_MAX) {
                                    val sep = if (comment.isNotBlank() && !comment.endsWith("；") && !comment.endsWith("\n")) "；" else ""
                                    comment = (comment + sep + token).take(TEACH_EVAL_SUGGESTION_MAX)
                                }
                            },
                            label = { Text(tag) }
                        )
                    }
                }
                OutlinedTextField(
                    value = comment,
                    onValueChange = { text -> comment = text.take(TEACH_EVAL_SUGGESTION_MAX) },
                    label = { Text("8. 我对本门课程或老师的建议") },
                    supportingText = { Text("输入字数 ${comment.length}/$TEACH_EVAL_SUGGESTION_MAX（必填）") },
                    isError = commentMissing,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (commentMissing) "第 8 项建议为必填项。" else "总分≥95 时，提交前会弹窗要求单独填写评教原因。",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (commentMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val list = scores.map { it.trim().toInt() }
                    onSave(list, comment.trim())
                }
            ) { Text("保存模板") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}