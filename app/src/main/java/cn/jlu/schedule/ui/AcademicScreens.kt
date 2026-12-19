package cn.jlu.schedule.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.domain.AcademicLogic

@Composable
fun AcademicCompletionScreen(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val overview = user.academic
    if (overview == null) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("暂无学业完成数据", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { vm.syncAcademic() }, enabled = !syncing) { Text(if (syncing) "正在同步…" else "同步学业完成") }
        }
        return
    }
    var showRecalc by remember { mutableStateOf(false) }
    var expanded by remember(overview) { mutableStateOf(setOf<String>()) }
    val flat = remember(overview.tree, expanded) { AcademicLogic.visibleFlat(overview.tree, expanded) }
    val totalNodes = remember(overview.tree) { AcademicLogic.flatten(overview.tree).size }
    val pending = remember(user.academicCourses) { AcademicLogic.pending(user.academicCourses) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "学业完成总览") {
                Text(overview.planName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${overview.percent.toInt()}%", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    ProgressLine((overview.percent / 100.0).toFloat(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("已获", overview.earned.toString(), "学分", Modifier.weight(1f))
                    StatTile("在修", overview.selecting.toString(), "学分", Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                    StatTile("缺口", AcademicLogic.conservativeGap(cn.jlu.schedule.data.AcademicNode("tmp", "", required = overview.required, earned = overview.earned, selecting = overview.selecting)).toString(), "按已修", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.syncAcademic() }, enabled = !syncing, modifier = Modifier.weight(1f)) { Text(if (syncing) "正在同步…" else "同步学业完成") }
                    OutlinedButton(onClick = { showRecalc = true }, modifier = Modifier.weight(1f)) { Text("重新计算") }
                }
            }
        }
        item {
            SectionCard(title = "培养方案课组（$totalNodes 项）") {
                Text("点击展开或收起", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(flat, key = { it.node.id }) { item ->
            val n = item.node
            val hasChildren = n.children.isNotEmpty()
            val isExpanded = n.id in expanded
            val toggle = if (hasChildren) {
                Modifier.clickable {
                    expanded = if (isExpanded) expanded - n.id else expanded + n.id
                }
            } else Modifier
            SectionCard(modifier = Modifier.padding(start = (item.depth * 10).coerceAtMost(50).dp).then(toggle)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasChildren) {
                        Text(if (isExpanded) "▾" else "▸", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(n.name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (item.depth <= 1) FontWeight.SemiBold else FontWeight.Normal)
                            if (n.nature.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                Tag(n.nature, if (n.nature == "必修") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                            }
                            if (hasChildren) {
                                Spacer(Modifier.width(6.dp))
                                Text("${n.children.size} 个子项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        ProgressLine(AcademicLogic.progress(n), color = if (AcademicLogic.gap(n) > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "要求 ${n.required} · 已修 ${n.earned} · 在修 ${n.selecting} · 缺口 ${AcademicLogic.gap(n)}" +
                                if (n.requiredCount > 0) " · 门数 ${n.earnedCount}/${n.requiredCount}" else "" +
                                if (n.optionalCount > 0) " · 可选课程 ${n.optionalCount}" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (pending.isNotEmpty()) {
            item {
                SectionCard(title = "待修课程（${pending.size} 门）") {
                    Text("含未修与未通过课程", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(pending, key = { it.id }) { c ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.courseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.width(6.dp))
                                Tag(c.status, if (c.status == "未通过") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                                Spacer(Modifier.width(6.dp))
                                Tag(c.nature)
                            }
                            val pendingMeta = buildString {
                                append(c.nodeName).append(" · ").append(c.credits).append(" 学分")
                                if (c.term.isNotBlank()) append(" · 开课学期：").append(c.term)
                            }
                            Text(pendingMeta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showRecalc) {
        AlertDialog(
            onDismissRequest = { showRecalc = false },
            title = { Text("重新计算学业进度？") },
            text = { Text("将重新向教务请求计算学业完成情况。") },
            confirmButton = {
                Button(onClick = {
                    showRecalc = false
                    vm.notify("已请求重新计算")
                }) { Text("确认") }
            },
            dismissButton = { TextButton(onClick = { showRecalc = false }) { Text("取消") } }
        )
    }
}

@Composable
fun NextTermPlanScreen(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val overview = user.academic
    val context = LocalContext.current
    if (overview == null) {
        val syncing by vm.syncing.collectAsStateWithLifecycle()
        Column(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("暂无培养方案数据", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { vm.syncAcademic() }, enabled = !syncing) { Text(if (syncing) "正在同步…" else "同步学业完成") }
        }
        return
    }
    // 当前年级优先取「学生基本信息-现在年级」（避免学号入学年份与降级后实际年级不一致），缺失时回退学号第3、4位
    val currentTermCode = user.currentSemesterId.ifBlank { user.exams.firstOrNull()?.semesterId.orEmpty() }
    val gradeYear = remember(user.account?.grade, currentTermCode) {
        AcademicLogic.gradeYearFromText(user.account?.grade.orEmpty(), currentTermCode)
    }
    val enrollYear = remember(gradeYear, user.studentId, user.account) {
        gradeYear ?: AcademicLogic.enrollYearFromStudentId(
            user.studentId.ifBlank { user.account?.studentNo.orEmpty() }.ifBlank { user.account?.loginName.orEmpty() }
        )
    }
    val currentIdx = remember(currentTermCode, enrollYear) {
        enrollYear?.let { AcademicLogic.semesterIndex(currentTermCode, it) }
    }
    val nextIdx = currentIdx?.plus(1)
    val rawRecs = remember(user.academicCourses, nextIdx) {
        AcademicLogic.nextTermRecommendations(user.academicCourses, nextIdx)
    }
    // 所属类别已无缺口（还差 0.0 学分）的选修课不再出现在下学期规划中
    val recs = remember(rawRecs, overview.tree) {
        AcademicLogic.dropSatisfiedElectives(rawRecs, overview.tree)
    }
    val filteredOut = remember(user.academicCourses, recs) {
        AcademicLogic.pending(user.academicCourses).size - recs.size
    }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val selectedCourses = recs.filter { it.id in selected }
    val projection = remember(overview, selected) { AcademicLogic.project(overview, selectedCourses) }
    val done = user.academicCourses.filter { it.status == "已完成" }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "下学期修读沙盘") {
                Text("勾选课程仅本地推演，不写回教务", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("已选", "${selectedCourses.size} 门 / ${projection.selectedCredits} 分", "", Modifier.weight(1f))
                    StatTile("预计完成度", "${projection.projectedPercent}%", "", Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                }
                Spacer(Modifier.height(8.dp))
                ProgressLine((projection.projectedPercent / 100.0).toFloat())
                Spacer(Modifier.height(4.dp))
                Text("预计 ${projection.projectedEarned} / ${overview.required} 学分，剩余缺口 ${projection.remainingGap} 学分", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Button(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://icourses.jlu.edu.cn"))) }
                }) { Text("打开选课平台") }
            }
        }
        item {
            SectionCard(title = "修读建议（${recs.size} 门）") {
                val scopeNote = when {
                    nextIdx != null -> "仅显示第 $nextIdx 学期课程" + if (filteredOut > 0) "（已过滤其它学期及已满足类别 $filteredOut 门）" else ""
                    enrollYear == null -> "未获取学号，暂不过滤学期"
                    else -> "未确定当前学期，暂不过滤"
                }
                Text(scopeNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(recs, key = { it.id }) { c ->
            val checked = c.id in selected
            SectionCard(modifier = Modifier.clickable { selected = if (checked) selected - c.id else selected + c.id }) {
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(checked = checked, onCheckedChange = { selected = if (checked) selected - c.id else selected + c.id })
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.courseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(6.dp))
                            Tag(c.nature, if (c.nature == "必修") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                            if (c.status == "未通过") {
                                Spacer(Modifier.width(6.dp))
                                Tag("未通过", MaterialTheme.colorScheme.error)
                            }
                        }
                        val meta = buildString {
                            append(c.credits).append(" 学分")
                            if (c.hours > 0) append(" · ").append(if (c.hours % 1.0 == 0.0) c.hours.toInt().toString() else c.hours.toString()).append(" 学时")
                            if (c.planTermIndex > 0) append(" · 第").append(c.planTermIndex).append("学期")
                            else if (c.term.isNotBlank()) append(" · 开课学期：").append(c.term)
                            else append(" · 学期未标注")
                        }
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (c.nature != "必修") {
                            val node = AcademicLogic.findNode(overview.tree, c.nodeName)
                            val gapText = if (node != null) "还差 ${AcademicLogic.gap(node)} 学分" else "缺口以培养方案课组为准"
                            Text(
                                "所属类别：${c.nodeName} · $gapText",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }
        if (recs.isEmpty()) {
            item { EmptyState(if (nextIdx != null) "培养方案中第 $nextIdx 学期暂无待修课程" else "暂无待修课程") }
        }
        item {
            SectionCard(title = "已完成课程（${done.size} 门）") {
                Text(done.joinToString("、") { it.courseName }.ifBlank { "暂无记录" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}