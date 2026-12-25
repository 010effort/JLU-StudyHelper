package cn.jlu.schedule

import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.CompositionLocalProvider
import cn.jlu.schedule.ui.LocalPagerSwipeController
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.jlu.schedule.ui.AcademicHubScreen
import cn.jlu.schedule.ui.CalendarScreen
import cn.jlu.schedule.ui.CampusScreen
import cn.jlu.schedule.ui.JluTheme
import cn.jlu.schedule.ui.LoginScreen
import cn.jlu.schedule.ui.NoticeDetailScreen
import cn.jlu.schedule.ui.NoticesScreen
import cn.jlu.schedule.data.JwWebBridge
import cn.jlu.schedule.data.JwWebFetcher
import cn.jlu.schedule.data.TeachEvalWebBridge
import cn.jlu.schedule.data.TeachEvalWebFetcher
import cn.jlu.schedule.ui.SettingsScreen
import cn.jlu.schedule.ui.WebPageCache
import cn.jlu.schedule.ui.WebPagesScreen

class MainActivity : ComponentActivity() {
    private var jwFetcher: JwWebFetcher? = null
    private var evalFetcher: TeachEvalWebFetcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppRoot()
        }
        // 教务 EMAP 网关只放行“页面自身请求”：挂一个 1x1 像素的隐藏 WebView，
        // 在其加载的教务应用入口页内用 fetch 调 .do 接口，Cookie/Origin/Referer 全由浏览器内核生成。
        val fetcher = JwWebFetcher(this)
        jwFetcher = fetcher
        JwWebBridge.attach(fetcher)
        val wv = fetcher.webView
        wv.isFocusable = false
        wv.isClickable = false
        addContentView(wv, ViewGroup.LayoutParams(1, 1))

        // 评教移动端通过教务 CAS 会话自动登录；隐藏 WebView 仅用于完成跳转并读取 sessionStorage 中的 Token。
        val eval = TeachEvalWebFetcher(this)
        evalFetcher = eval
        TeachEvalWebBridge.attach(eval)
        eval.webView.isFocusable = false
        eval.webView.isClickable = false
        addContentView(eval.webView, ViewGroup.LayoutParams(1, 1))
    }

    override fun onDestroy() {
        val f = jwFetcher
        if (f != null) {
            JwWebBridge.detach(f)
            runCatching { f.destroy() }
        }
        jwFetcher = null
        val ef = evalFetcher
        if (ef != null) {
            TeachEvalWebBridge.detach(ef)
            runCatching { ef.destroy() }
        }
        evalFetcher = null
        super.onDestroy()
    }
}

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val webPageCache = remember { WebPageCache(context) }
    DisposableEffect(Unit) {
        onDispose { webPageCache.clear() }
    }
    val darkTheme = when (settings.themeMode) {
        "light" -> false
        "dark" -> true
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    JluTheme(darkTheme = darkTheme, themeColor = settings.themeColor) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var bottomBarVisible by rememberSaveable { mutableStateOf(true) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var detailNoticeId by rememberSaveable { mutableStateOf<String?>(null) }
    val user by vm.user.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val sessionExpired by vm.sessionExpired.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(sessionExpired) {
        if (sessionExpired) {
            tab = 5
            showLogin = true
        }
    }

    // 切换动态隐藏开关时，先恢复显示底部导航栏
    LaunchedEffect(settings.autoHideBottomBar) {
        bottomBarVisible = true
    }

    LaunchedEffect(message) {
        val m = message
        if (m != null) {
            snackbarHostState.showSnackbar(m)
            vm.clearMessage()
        }
    }

    val detailNotice = user.notices.firstOrNull { it.id == detailNoticeId }
    when {
        showLogin -> LoginScreen(
            vm = vm,
            onBack = { showLogin = false; vm.clearSessionExpired() },
            onLoggedIn = { showLogin = false; vm.clearSessionExpired() }
        )
        detailNotice != null -> NoticeDetailScreen(
            vm = vm,
            notice = detailNotice,
            onBack = { detailNoticeId = null }
        )
        else -> {
            val items = listOf(
                Triple("日历", Icons.Default.DateRange, 0),
                Triple("学业", Icons.Default.Star, 1),
                Triple("校园", Icons.Default.Place, 2),
                Triple("网页", Icons.Default.Menu, 3),
                Triple("通知", Icons.Default.Notifications, 4),
                Triple("我的", Icons.Default.Person, 5)
            )
            val pagerState = rememberPagerState(initialPage = tab, pageCount = { items.size })
            val scope = rememberCoroutineScope()
            var pagerSwipeEnabled by remember { mutableStateOf(true) }
            val pagerSwipeController = remember { { enabled: Boolean -> pagerSwipeEnabled = enabled } }
            LaunchedEffect(pagerState) {
                // 仅在滚动完全结束时同步选中项，避免动画/拖动过程中的中间状态把 tab 反向改回上一页
                snapshotFlow { if (pagerState.isScrollInProgress) -1 else pagerState.currentPage }
                    .distinctUntilChanged()
                    .collect { page ->
                        if (page in items.indices && tab != page) tab = page
                    }
            }
            LaunchedEffect(tab) {
                if (tab in items.indices &&
                    (pagerState.currentPage != tab || pagerState.currentPageOffsetFraction != 0f || pagerState.isScrollInProgress)
                ) {
                    pagerState.animateScrollToPage(tab)
                }
            }
            val showBottomBar = !settings.autoHideBottomBar || bottomBarVisible
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (showBottomBar) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                            Row(
                                Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp).clipToBounds(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                items.forEach { (label, icon, index) ->
                                    val selected = tab == index
                                    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                            .clickable {
                                                bottomBarVisible = true
                                                if (tab == index) {
                                                    if (pagerState.currentPage != index || pagerState.currentPageOffsetFraction != 0f) {
                                                        scope.launch { pagerState.animateScrollToPage(index) }
                                                    }
                                                } else {
                                                    tab = index
                                                }
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(icon, contentDescription = label, tint = contentColor)
                                        Text(label, style = MaterialTheme.typography.labelSmall, color = contentColor)
                                    }
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    // 点击/拖动内容区域时动态隐藏底部导航栏（点击底部导航项本身不会触发）
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(settings.autoHideBottomBar) {
                                if (!settings.autoHideBottomBar) return@pointerInput
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                        if (event.type == PointerEventType.Release) {
                                            bottomBarVisible = false
                                        }
                                    }
                                }
                            }
                    ) {
                        // 左右滑动可在日历 / 学业 / 校园 / 通知 / 我的之间快速切换
                        CompositionLocalProvider(LocalPagerSwipeController provides pagerSwipeController) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                // 网页页签内 WebView 自身需要横向滑动，禁用左右滑动切页避免误触
                                userScrollEnabled = pagerSwipeEnabled && tab != 3,
                                key = { it }
                            ) { page ->
                                when (page) {
                                    0 -> CalendarScreen(vm)
                                    1 -> AcademicHubScreen(vm)
                                    2 -> CampusScreen(vm)
                                    3 -> WebPagesScreen(vm, webPageCache)
                                    4 -> NoticesScreen(vm) { n ->
                                        detailNoticeId = n.id
                                        vm.openNotice(n)
                                    }
                                    else -> SettingsScreen(vm, onOpenLogin = { showLogin = true })
                                }
                            }
                        }
                    }
                    if (!showBottomBar) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shadowElevation = 3.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .clickable { bottomBarVisible = true }
                        ) {
                            Text(
                                "显示导航",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    }
}