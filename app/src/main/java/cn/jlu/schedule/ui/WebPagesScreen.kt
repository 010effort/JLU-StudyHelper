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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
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
            0 -> LibrarySeatTab(vm, cache)
            1 -> BrowserWebTab(
                vm, cache, "智慧学工", "https://zhxg.jlu.edu.cn/mstudent/home/appcenter",
                adaptDark = true, autoReloginOnExpired = true
            )
            2 -> SportsVenueTab(vm, cache)
            else -> BrowserWebTab(
                vm, cache, "校园卡管理",
                "https://ykt.jlu.edu.cn/plat/login?synAccessSource=h5&loginFrom=h5&type=login",
                adaptDark = true
            )
        }
    }
}

private fun sportsVenueUrl(clubId: String, userId: String): String =
    "https://ss.jlu.edu.cn/easyserpApp/index.html#/branch?clubId=${Uri.encode(clubId.trim())}&userId=${Uri.encode(userId.trim())}"

private fun decodeSportsComponent(s: String): String =
    runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

/** 支持直接粘贴企业微信复制链接，自动提取链接最后部分的 userId（兼容 userId/loginCode、大小写、编码与 /branch/{id} 形式）。 */
internal fun normalizeSportsUserId(raw: String): String {
    val s = raw.trim().trim('"', '\'', '‘', '’', '“', '”')
    if (s.isBlank()) return ""
    val decoded = decodeSportsComponent(s)
    val userPattern = Regex("(?:^|[?&#])user(?:Id|id)=([^&#\\s]+)", RegexOption.IGNORE_CASE)
    val codePattern = Regex("(?:^|[?&#])loginCode=([^&#\\s]+)", RegexOption.IGNORE_CASE)
    val m = userPattern.find(s) ?: userPattern.find(decoded)
        ?: codePattern.find(s) ?: codePattern.find(decoded)
    if (m != null) {
        val v = decodeSportsComponent(m.groupValues[1]).trim()
        if (v.isNotBlank()) return v
    }
    if (s.startsWith("http", ignoreCase = true) || decoded.startsWith("http", ignoreCase = true)) {
        val src = if (decoded.startsWith("http", ignoreCase = true)) decoded else s
        val frag = src.substringAfter("#", "")
        val candidate = (if (frag.contains("/")) frag else src.substringBefore("#"))
            .substringBefore("?")
            .trimEnd('/')
            .substringAfterLast("/")
            .trim()
        return decodeSportsComponent(candidate)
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

/** 体育场馆参数获取教程。 */
@Composable
private fun SportsParamTutorial() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("参数获取教程", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("1. 打开企业微信，进入「体育场馆预约」功能界面。", style = MaterialTheme.typography.bodySmall)
        Text("2. 点击界面右上角菜单（三个点），选择「复制链接」。", style = MaterialTheme.typography.bodySmall)
        Text("3. 回到本应用点击「从剪贴板粘贴」，会自动识别链接末尾的 userId。", style = MaterialTheme.typography.bodySmall)
        Text("4. clubId 固定为 26，无需修改，点击「打开」即可进入预约页面。", style = MaterialTheme.typography.bodySmall)
    }
}

/** 体育场馆预约：clubId 固定为 26，userId 填写企业微信获取的码，可修改并保存。 */
@Composable
private fun SportsVenueTab(vm: MainViewModel, cache: WebPageCache) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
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
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("体育场馆预约", style = MaterialTheme.typography.titleMedium)
                    SportsParamTutorial()
                    Button(onClick = { editing = true }) { Text("填写场馆参数") }
                }
            }
        }
    } else {
        BrowserWebTab(vm, cache, "体育场馆预约", loadedUrl, onEditParams = { editing = true }, adaptDark = true)
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("场馆参数") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SportsParamTutorial()
                    Text(
                        "一次填写长期有效，userId 会加密保存在本地供后续使用。",
                        style = MaterialTheme.typography.labelSmall,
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
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            val text = runCatching { clipboard.getText()?.text }.getOrNull().orEmpty()
                            if (text.isNotBlank()) userId = text
                        }) { Text("从剪贴板粘贴") }
                        val preview = normalizeSportsUserId(userId)
                        if (preview.isNotBlank() && preview != userId.trim()) {
                            Text(
                                "识别到 userId：$preview",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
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

/**
 * 智慧学工首次进入时页面不会自动发起重新登录跳转，会停留在“登录状态已失效”提示页。
 * 页面加载完成后检测该提示并自动点击一次“重新登录”，若跳转到 CAS 登录页则交还用户处理。
 */
private fun injectAutoReloginScript(wv: WebView) {
    val js = """
        (function(){
          var last = 0;
          try { last = +(sessionStorage.getItem('jlu_auto_relogin_at') || 0); } catch(e){}
          if (Date.now() - last < 12000) return;
          var done = false;
          function findReloginButton(){
            var nodes = document.querySelectorAll('button,a,[role="button"],input[type="button"],input[type="submit"]');
            for (var i = 0; i < nodes.length; i++) {
              var el = nodes[i];
              var t = (el.innerText || el.value || '').trim();
              if (t && t.length <= 30 && (t.indexOf('重新登录') >= 0 || t.indexOf('重新登陆') >= 0)) {
                var r = el.getBoundingClientRect();
                if (r.width > 0 && r.height > 0) return el;
              }
            }
            return null;
          }
          function findClickableText(){
            var nodes = document.querySelectorAll('div,span,p');
            var best = null;
            for (var i = 0; i < nodes.length; i++) {
              var el = nodes[i];
              var t = (el.innerText || '').trim();
              if ((t === '重新登录' || t === '重新登陆') && el.children.length === 0) {
                var r = el.getBoundingClientRect();
                if (r.width > 0 && r.height > 0) { best = el; break; }
              }
            }
            return best;
          }
          function tryClick(){
            if (done) return true;
            var body = document.body ? (document.body.innerText || '') : '';
            if (body.indexOf('登录状态已失效') < 0 && body.indexOf('请点击下方按钮重新登') < 0) return false;
            var btn = findReloginButton() || findClickableText();
            if (!btn) return false;
            done = true;
            try { sessionStorage.setItem('jlu_auto_relogin_at', String(Date.now())); } catch(e){}
            try { btn.click(); } catch(e){}
            return true;
          }
          if (tryClick()) return;
          var tries = 0;
          var timer = setInterval(function(){
            tries++;
            if (tryClick() || tries >= 20) clearInterval(timer);
          }, 500);
        })();
    """.trimIndent()
    runCatching { wv.evaluateJavascript(js, null) }
}

/**
 * 为未原生适配深色模式的教务/学工/校园卡网页注入深色滤镜；若页面自身已是深色背景则跳过，
 * 浅色模式下移除注入样式并恢复原始显示。使用 CSS 滤镜而非 WebView 系统暗化，保证应用内
 * 手动切换深浅色时也能立即生效。
 */
internal fun applyWebDarkMode(wv: WebView, dark: Boolean) {
    val bg = if (dark) 0xFF121318.toInt() else 0xFFFFFFFF.toInt()
    wv.setBackgroundColor(bg)
    val js = """
        (function(){
          var id='jlu-force-dark';
          var old=document.getElementById(id);
          if(old) old.remove();
          document.documentElement.style.filter='';
          if(!${if (dark) "true" else "false"}) return;
          function light(el){
            try {
              var c=getComputedStyle(el).backgroundColor;
              var m=/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?/.exec(c);
              if(!m) return null;
              var a=(m[4]===undefined?1:parseFloat(m[4]));
              if(a<0.1) return null;
              var lum=(0.299*(+m[1])+0.587*(+m[2])+0.114*(+m[3]))/255;
              return lum>0.5;
            } catch(e){ return null; }
          }
          var isLight=light(document.body);
          if(isLight===null) isLight=light(document.documentElement);
          if(isLight===null) isLight=true;
          if(!isLight) return;
          var s=document.createElement('style');
          s.id=id;
          s.textContent='html{filter:invert(1) hue-rotate(180deg) !important;background:#fff !important;}img,video,picture,canvas,iframe,[style*="background-image"]{filter:invert(1) hue-rotate(180deg) !important;}';
          document.documentElement.appendChild(s);
        })();
    """.trimIndent()
    runCatching { wv.evaluateJavascript(js, null) }
}

/** 通用内嵌浏览器页面：复用缓存的 WebView，只在首次打开时加载页面。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun BrowserWebTab(
    vm: MainViewModel,
    cache: WebPageCache,
    title: String,
    url: String,
    onEditParams: (() -> Unit)? = null,
    editLabel: String = "参数",
    adaptDark: Boolean = false,
    homeUrl: String = url,
    userAgentSuffix: String = "",
    autoReloginOnExpired: Boolean = false,
    extraPageScript: ((WebView, String?) -> Unit)? = null
) {
    val appDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val useDark = adaptDark && appDark
    val currentDark by rememberUpdatedState(useDark)
    val currentAutoRelogin by rememberUpdatedState(autoReloginOnExpired)
    val currentPageScript by rememberUpdatedState(extraPageScript)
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
                view?.let { applyWebDarkMode(it, currentDark) }
            }
            override fun onPageCommitVisible(view: WebView?, url: String?) {
                view?.let { applyWebDarkMode(it, currentDark) }
            }
            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                canGoBack = view?.canGoBack() == true
                progress = 100
                view?.let { applyWebDarkMode(it, currentDark) }
                view?.let { if (currentAutoRelogin) injectAutoReloginScript(it) }
                view?.let { currentPageScript?.invoke(it, loadedUrl) }
            }
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                canGoBack = view?.canGoBack() == true
            }
        }
    }

    val webView = remember(url) {
        cache.obtain(url) { wv ->
            if (userAgentSuffix.isNotBlank()) {
                val base = runCatching { WebSettings.getDefaultUserAgent(wv.context) }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36"
                if (!base.contains("wxwork", ignoreCase = true)) {
                    wv.settings.userAgentString = base + userAgentSuffix
                }
            }
            runCatching { vm.syncCookiesToWebView() }
            bind(wv)
            if (adaptDark) applyWebDarkMode(wv, useDark)
        }.also { wv ->
            bind(wv)
            if (wv.canGoBack()) canGoBack = true
            detachForReuse(wv)
        }
    }
    LaunchedEffect(useDark, webView) {
        if (adaptDark) applyWebDarkMode(webView, useDark)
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
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1)
            if (progress in 1..99) {
                Text("$progress%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val compact = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            if (onEditParams != null) {
                OutlinedButton(onClick = onEditParams, contentPadding = compact) { Text(editLabel) }
            }
            OutlinedButton(
                onClick = {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else if (webView.url != homeUrl) {
                        webView.loadUrl(homeUrl)
                    }
                    canGoBack = webView.canGoBack()
                },
                enabled = canGoBack,
                contentPadding = compact
            ) { Text("返回") }
            OutlinedButton(onClick = { webView.reload() }, contentPadding = compact) { Text("刷新") }
            OutlinedButton(onClick = { webView.loadUrl(homeUrl); canGoBack = false }, contentPadding = compact) { Text("首页") }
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