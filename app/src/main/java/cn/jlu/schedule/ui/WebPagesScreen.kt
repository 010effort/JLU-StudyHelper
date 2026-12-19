package cn.jlu.schedule.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.MainViewModel

/**
 * 内嵌网页缓存：每个 URL 只创建并加载一次 WebView，切换底部页签或内部子页签时复用，
 * 避免重复请求服务器；只有用户首次打开对应页面时才发起加载。
 */
class WebPageCache(private val context: android.content.Context) {
    private val views = HashMap<String, WebView>()

    fun get(url: String): WebView? = views[url]

    fun obtain(url: String, beforeLoad: (WebView) -> Unit): WebView {
        views[url]?.let { return it }
        val wv = WebView(context)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.databaseEnabled = true
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        wv.settings.javaScriptCanOpenWindowsAutomatically = true
        wv.settings.setSupportMultipleWindows(false)
        wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        beforeLoad(wv)
        wv.loadUrl(url)
        views[url] = wv
        return wv
    }

    fun clear() {
        views.values.forEach { wv ->
            runCatching {
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.destroy()
            }
        }
        views.clear()
    }
}

@Composable
fun WebPagesScreen(vm: MainViewModel, cache: WebPageCache) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val titles = listOf("图书馆预约", "智慧学工", "体育场馆", "校园卡管理")
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            titles.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { if (tab != i) tab = i }, text = { Text(t, maxLines = 1) })
            }
        }
        // 仅创建当前选中页面的 WebView，其余页面不发起请求
        when (tab) {
            0 -> BrowserWebTab(vm, cache, "图书馆预约", "https://libseat.jlu.edu.cn/")
            1 -> BrowserWebTab(vm, cache, "智慧学工", "https://zhxg.jlu.edu.cn/mstudent/home/appcenter")
            2 -> SportsVenueTab(vm, cache)
            else -> BrowserWebTab(vm, cache, "校园卡管理", "https://ykt.jlu.edu.cn/plat/login?synAccessSource=h5&loginFrom=h5&type=login")
        }
    }
}

private fun sportsVenueUrl(clubId: String, userId: String): String =
    "https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?clubId=${Uri.encode(clubId.trim())}&userId=${Uri.encode(userId.trim())}"

/** 支持直接粘贴企业微信复制链接，自动提取链接最后部分的 userId。 */
internal fun normalizeSportsUserId(raw: String): String {
    val s = raw.trim()
    if (s.isBlank()) return ""
    Regex("[?&#]userId=([^&#\\s]+)").find(s)?.let { m ->
        return runCatching { Uri.decode(m.groupValues[1]) }.getOrDefault(m.groupValues[1]).trim()
    }
    if (s.startsWith("http", ignoreCase = true)) {
        val tail = s.substringAfterLast("/").substringAfterLast("=").substringBefore("&").substringBefore("#").trim()
        return runCatching { Uri.decode(tail) }.getOrDefault(tail)
    }
    return s
}

private fun detachForReuse(wv: WebView) {
    (wv.parent as? ViewGroup)?.removeView(wv)
    wv.layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )
}

/** 体育场馆预约：clubId 固定为 26，userId 填写企业微信获取的码，可修改并保存。 */
@Composable
private fun SportsVenueTab(vm: MainViewModel, cache: WebPageCache) {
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
        val c = clubId.trim().ifBlank { "26" }
        val u = normalizeSportsUserId(userId)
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
        BrowserWebTab(vm, cache, "体育场馆预约", loadedUrl, onEditParams = { editing = true })
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("场馆参数") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "获取 userId：企业微信 → 体育场馆预约 → 右上角三个点 → 复制链接，链接最后部分即为 userId。一次填写长期有效，加密保存供后续使用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = clubId,
                        onValueChange = { clubId = it.trim() },
                        label = { Text("clubId（默认 26）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = userId,
                        onValueChange = { userId = it },
                        label = { Text("userId（可粘贴复制链接）") },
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

/** 通用内嵌浏览器页面：复用缓存的 WebView，只在首次打开时加载页面。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BrowserWebTab(
    vm: MainViewModel,
    cache: WebPageCache,
    title: String,
    url: String,
    onEditParams: (() -> Unit)? = null
) {
    val existing = remember(url) { cache.get(url) }
    var progress by remember(url) { mutableStateOf(if (existing != null) 100 else 0) }
    var canGoBack by remember(url) { mutableStateOf(existing?.canGoBack() == true) }

    fun bind(wv: WebView) {
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, loadedUrl: String?, favicon: Bitmap?) {
                canGoBack = view?.canGoBack() == true
            }
            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                canGoBack = view?.canGoBack() == true
                progress = 100
            }
        }
    }

    val webView = remember(url) {
        cache.obtain(url) { wv ->
            runCatching { vm.syncCookiesToWebView() }
            bind(wv)
        }.also { wv ->
            bind(wv)
            if (wv.canGoBack()) canGoBack = true
            detachForReuse(wv)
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
        key(webView) {
            AndroidView(
                factory = {
                    detachForReuse(webView)
                    webView
                },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
}