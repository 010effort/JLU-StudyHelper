package cn.jlu.schedule.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.domain.GpaLogic
import cn.jlu.schedule.domain.GpaScheme
import cn.jlu.schedule.domain.ScheduleLogic

@Composable
fun AcademicHubScreen(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            listOf("成绩与绩点", "学业完成", "下学期规划").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
            }
        }
        when (tab) {
            0 -> GradesScreen(vm)
            1 -> AcademicCompletionScreen(vm)
            else -> NextTermPlanScreen(vm)
        }
    }
}

@Composable
fun GradesScreen(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    var scheme by remember { mutableStateOf(GpaScheme.OFFICIAL) }
    var semesterFilter by remember { mutableStateOf("全部") }
    val records = user.grades
    val semesters = remember(records) { listOf("全部") + records.map { it.semester }.distinct().sortedDescending() }
    val gpa = GpaLogic.gpa(records, scheme)
    val weighted = GpaLogic.weightedAverage(records, scheme)
    val arithmetic = GpaLogic.arithmeticAverage(records, scheme)
    val earned = GpaLogic.earnedCredits(records)
    val trend = remember(records, scheme) { GpaLogic.semesterTrend(records, scheme) }
    val excluded = remember(records, scheme) { GpaLogic.excludedReasons(records, scheme) }
    val shown = records.filter { semesterFilter == "全部" || it.semester == semesterFilter }
        .sortedWith(compareByDescending<cn.jlu.schedule.data.GradeRecord> { it.semester }.thenBy { it.courseName })

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionCard(title = "总览") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("累计绩点", gpa?.toString() ?: "—", scheme.label, Modifier.weight(1f))
                    StatTile("加权平均分", weighted?.toString() ?: "—", "按学分加权", Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("算术平均分", arithmetic?.toString() ?: "—", "按门数平均", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                    StatTile("已获学分", earned.toString(), "通过课程", Modifier.weight(1f), MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(8.dp))
                Text("估算值，以教务系统为准；单科绩点优先采用教务返回值", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard(title = "计算方案") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GpaScheme.entries.forEach { s ->
                        FilterChip(selected = scheme == s, onClick = { scheme = s }, label = { Text(s.label) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(scheme.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (excluded.isNotEmpty() && scheme != GpaScheme.ALL) {
                    Spacer(Modifier.height(6.dp))
                    Text("未计入（${excluded.size} 门）：" + excluded.take(4).joinToString("、") { "${it.first.courseName}（${it.second}）" } + if (excluded.size > 4) " 等" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (trend.isNotEmpty()) {
            item {
                SectionCard(title = "学期趋势（绩点）") {
                    val max = (trend.maxOf { it.second }).coerceAtLeast(1.0)
                    Row(Modifier.fillMaxWidth().height(120.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        trend.forEach { (sem, v) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(v.toString(), style = MaterialTheme.typography.labelSmall)
                                Box(
                                    Modifier
                                        .width(28.dp)
                                        .height((84 * (v / max)).coerceAtLeast(4.0).dp)
                                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(sem.takeLast(6), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                semesters.forEach { s ->
                    FilterChip(selected = semesterFilter == s, onClick = { semesterFilter = s }, label = { Text(if (s == "全部") s else s.takeLast(6)) })
                }
            }
        }
        items(shown, key = { it.id }) { r ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.courseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(6.dp))
                            Tag(r.nature, if (r.nature.contains("限选")) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
                            if (!r.passed) {
                                Spacer(Modifier.width(6.dp))
                                Tag("未通过", MaterialTheme.colorScheme.error)
                            }
                        }
                        Text("${r.semester} · ${r.courseCode} · ${r.credit} 学分", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(r.scoreText.ifBlank { "—" }, style = MaterialTheme.typography.titleMedium, color = if (r.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        Text("绩点 ${r.gpa ?: "—"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = r.included, onCheckedChange = { vm.toggleGradeIncluded(r.id) })
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}