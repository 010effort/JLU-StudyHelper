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
    val syncing by vm.teachSyncing.collectAsStateWithLifecycle()
    val progress by vm.evalProgress.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    val savedScores = user.teachTemplateScores
    val savedComment = user.teachTemplateComment
    val template = if (savedScores.isNotEmpty()) "自定义(${savedScores.joinToString("/")})" else "未设置"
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
                    OutlinedButton(onClick = { showTemplateDialog = true }, enabled = !running) { Text("自定义模板") }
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
                        enabled = selected.isNotEmpty() && !running && savedScores.isNotEmpty(),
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
 * 模板成绩按问卷评分题顺序套用；模板总分达到 95 分及以上时必须填写评教原因，不提供默认原因。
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
    val parsed = scores.map { it.trim().toIntOrNull() }
    val allFilled = scores.isNotEmpty() && parsed.all { it != null }
    val scoreTotal = parsed.filterNotNull().sum()
    val needReason = allFilled && scoreTotal >= 95
    val reasonMissing = needReason && comment.isBlank()
    val canSave = allFilled && !reasonMissing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.height(460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "请按评分题顺序逐项输入成绩，具体满分以问卷各题上限为准：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("评教原因（总分≥95 必填）") },
                    isError = reasonMissing,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (reasonMissing) {
                        "当前模板合计 $scoreTotal 分，达到 95 分及以上，必须填写评教原因。"
                    } else {
                        "总分达到 95 分及以上时必须填写原因，不提供默认原因。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (reasonMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val list = scores.mapNotNull { it.trim().toIntOrNull() }
                    if (list.isNotEmpty()) onSave(list, comment)
                }
            ) { Text("保存模板") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}