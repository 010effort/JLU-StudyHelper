package cn.jlu.schedule.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.data.Notice
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun subscribedHit(notice: Notice, keywords: List<String>): Boolean {
    val text = notice.title + " " + notice.summary
    return keywords.any { it.isNotBlank() && text.contains(it, true) }
}

@Composable
fun NoticesScreen(vm: MainViewModel, onOpen: (Notice) -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val loading by vm.noticeLoading.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("全部") }
    var unreadOnly by remember { mutableStateOf(false) }
    var subscribedOnly by remember { mutableStateOf(false) }
    var showAddKeyword by remember { mutableStateOf(false) }
    var newKeyword by remember { mutableStateOf("") }

    val enabledKeywords = remember(user.subscriptions) { user.subscriptions.filter { it.enabled }.map { it.keyword } }
    val categories = remember(user.notices) { listOf("全部") + user.notices.map { it.category }.distinct() }
    val filtered = user.notices.filter { n ->
        (category == "全部" || n.category == category) &&
            (!unreadOnly || !n.isRead) &&
            (!subscribedOnly || subscribedHit(n, enabledKeywords)) &&
            (query.isBlank() || n.title.contains(query, true) || n.summary.contains(query, true) || n.source.contains(query, true))
    }.sortedWith(compareByDescending<Notice> { it.isPinned }.thenByDescending { it.publishedAt })

    val hasUnread = remember(user.notices) { user.notices.any { !it.isRead } }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(10.dp)) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("通知", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (user.noticeFetchedAt > 0) "上次更新：" + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(user.noticeFetchedAt)) + " · 共 ${user.notices.size} 条" else "尚未抓取",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (loading) CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 3.dp)
                TextButton(
                    onClick = {
                        vm.markAllNoticesRead()
                        unreadOnly = false
                    },
                    enabled = hasUnread && !loading
                ) { Text("全部已读") }
                IconButton(onClick = { vm.refreshNotices() }, enabled = !loading) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新通知")
                }
            }
        }
        item {
            OutlinedTextField(
                query, { query = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                label = { Text("搜索标题 / 摘要 / 来源（本地全文）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) }) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = unreadOnly, onClick = { unreadOnly = !unreadOnly }, label = { Text("仅未读") })
                    FilterChip(selected = subscribedOnly, onClick = { subscribedOnly = !subscribedOnly }, label = { Text("订阅命中") })
                }
                Text("订阅关键词（点击开关）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    user.subscriptions.forEach { s ->
                        FilterChip(selected = s.enabled, onClick = { vm.toggleSubscription(s.keyword) }, label = { Text(s.keyword) })
                    }
                    TextButton(onClick = { showAddKeyword = true }) { Text("＋ 关键词") }
                }
            }
        }
        item {
            Text("${filtered.size} 条通知", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(filtered, key = { it.id }) { n ->
            val hit = subscribedHit(n, enabledKeywords)
            SectionCard(modifier = Modifier.clickable { onOpen(n) }) {
                Row(verticalAlignment = Alignment.Top) {
                    if (!n.isRead) {
                        Dot(MaterialTheme.colorScheme.primary, 8)
                        Spacer(Modifier.width(6.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            n.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (n.isRead) FontWeight.Normal else FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        if (n.summary.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(n.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Tag(n.category)
                            if (n.isPinned) Tag("置顶", MaterialTheme.colorScheme.secondary)
                            if (hit) Tag("订阅命中", MaterialTheme.colorScheme.tertiary)
                            Text("${n.source} · ${n.publishedAt}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (filtered.isEmpty()) item { EmptyState("没有符合条件的通知，下拉或点击右上角刷新抓取最新通知") }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddKeyword) {
        AlertDialog(
            onDismissRequest = { showAddKeyword = false },
            title = { Text("添加订阅关键词") },
            text = {
                OutlinedTextField(newKeyword, { newKeyword = it }, label = { Text("如：推免、奖学金、补考") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    vm.addSubscription(newKeyword)
                    newKeyword = ""
                    showAddKeyword = false
                }, enabled = newKeyword.isNotBlank()) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAddKeyword = false }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeDetailScreen(vm: MainViewModel, notice: Notice, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val current = user.notices.firstOrNull { it.id == notice.id } ?: notice
    val context = LocalContext.current
    val paragraphs = remember(current.contentHtml) {
        if (current.contentHtml.isBlank()) emptyList()
        else runCatching {
            val doc = Jsoup.parse(current.contentHtml)
            val items = doc.select("h1,h2,h3,h4,p,li,td").map { it.text().trim() }.filter { it.isNotBlank() }
            if (items.isEmpty()) listOf(doc.text().trim()) else items
        }.getOrDefault(emptyList())
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("通知详情", maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") } }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(current.title, style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(current.category)
                Text("${current.source} · ${current.publishedAt}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard(title = "正文（隔离渲染，不执行脚本）") {
                if (current.contentHtml.isBlank()) {
                    Text("正文尚未缓存，正在尝试加载原文；也可以点击下方「打开原网页」。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (paragraphs.isEmpty()) {
                    Text("（正文为空）", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        paragraphs.forEach { p -> Text(p, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            if (current.attachments.isNotEmpty()) {
                SectionCard(title = "附件（${current.attachments.size}）") {
                    current.attachments.forEach { att ->
                        val parts = att.split("|", limit = 2)
                        val name = parts.first().substringAfterLast('/')
                        val url = if (parts.size > 1) parts[1] else att
                        Text(
                            "📎 $name" + if (!url.startsWith("http")) "（附件需在 OA 原网页下载）" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (url.startsWith("http")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable(enabled = url.startsWith("http")) {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            }.padding(vertical = 5.dp)
                        )
                    }
                }
            }
            Button(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(current.url))) }
            }) { Text("打开原网页") }
        }
    }
}