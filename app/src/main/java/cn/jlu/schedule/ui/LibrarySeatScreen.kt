package cn.jlu.schedule.ui

import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.auth.extractCasTicket
import cn.jlu.schedule.data.LibraryAuth
import cn.jlu.schedule.data.LibraryAuthExpiredException
import cn.jlu.schedule.data.LibraryReservation
import cn.jlu.schedule.data.LibraryRoom
import cn.jlu.schedule.data.LibrarySeat
import cn.jlu.schedule.data.LibrarySeatClient
import cn.jlu.schedule.data.LibrarySeatReservation
import cn.jlu.schedule.data.librarySeatReservationConflicts
import cn.jlu.schedule.data.parseLibraryDateTime
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun LibrarySeatTab(vm: MainViewModel, cache: WebPageCache) {
    val client = vm.librarySeatClient
    var auth by remember { mutableStateOf(client.loadAuth()) }
    var showWeb by rememberSaveable { mutableStateOf(false) }
    if (showWeb) {
        BrowserWebTab(
            vm = vm,
            cache = cache,
            title = "图书馆预约（网页）",
            url = "https://libseat.jlu.edu.cn/",
            onEditParams = { showWeb = false },
            editLabel = "原生"
        )
        return
    }
    val current = auth
    if (current == null) {
        LibraryLoginView(vm, client, onLoggedIn = { auth = it }, onShowWeb = { showWeb = true })
    } else {
        LibrarySeatHome(
            vm = vm,
            client = client,
            auth = current,
            onLogout = {
                client.clearAuth()
                auth = null
            },
            onExpired = {
                client.clearAuth()
                auth = null
                vm.notify("图书馆登录已过期，请重新登录")
            },
            onShowWeb = { showWeb = true }
        )
    }
}

@Composable
private fun LibraryLoginView(
    vm: MainViewModel,
    client: LibrarySeatClient,
    onLoggedIn: (LibraryAuth) -> Unit,
    onShowWeb: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var showCasWeb by remember { mutableStateOf(false) }
    var casLoginUrl by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard(title = "图书馆座位预约") {
            Text(
                "使用统一身份认证登录（复用教务登录状态）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        loading = true
                        // 把教务登录产生的 CAS Cookie 同步到 WebView，再走 CAS 页面自动换票：
                        // 已有教务会话时会自动跳转并截取 ticket；会话失效时可直接在页面内重新认证。
                        runCatching { vm.prepareQrWebView() }
                        val url = runCatching { client.fetchCasAuthUrl() }
                            .getOrNull()
                            ?.trim()
                            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                            ?: "https://cas.jlu.edu.cn/tpass/login?service=https://libseat.jlu.edu.cn/pages/user/auth"
                        casLoginUrl = url
                        loading = false
                        showCasWeb = true
                    }
                }
            ) { Text(if (loading) "准备登录…" else "统一身份认证登录") }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onShowWeb) { Text("使用网页版") }
        }
    }
    if (showCasWeb && casLoginUrl.isNotBlank()) {
        LibraryCasLoginDialog(
            vm = vm,
            client = client,
            casLoginUrl = casLoginUrl,
            onLoggedIn = {
                showCasWeb = false
                onLoggedIn(it)
            },
            onDismiss = { showCasWeb = false }
        )
    }
}

/** 在应用内打开 CAS 页面，复用 WebView 中已有教务登录态；截取回跳的 ticket 后原生换取图书馆会话，不加载图书馆首页弹窗。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LibraryCasLoginDialog(
    vm: MainViewModel,
    client: LibrarySeatClient,
    casLoginUrl: String,
    onLoggedIn: (LibraryAuth) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exchanging by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val webViewState = remember { mutableStateOf<WebView?>(null) }
    val handled = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

    fun exchangeTicket(ticket: String) {
        if (!handled.compareAndSet(false, true)) return
        scope.launch {
            exchanging = true
            error = ""
            runCatching {
                client.exchangeCasTicket(ticket).also { client.saveAuth(it) }
            }.onSuccess { auth ->
                exchanging = false
                onLoggedIn(auth)
            }.onFailure { e ->
                exchanging = false
                error = e.message ?: "统一身份认证登录失败"
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!exchanging) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = { if (!exchanging) onDismiss() }, enabled = !exchanging) { Text("关闭") }
                    Column(Modifier.weight(1f)) {
                        Text("统一身份认证", style = MaterialTheme.typography.titleMedium)
                        if (error.isNotBlank()) {
                            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                        }
                    }
                    if (exchanging) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else if (error.isNotBlank()) {
                        TextButton(onClick = {
                            error = ""
                            handled.set(false)
                            webViewState.value?.loadUrl(casLoginUrl)
                        }) { Text("重试") }
                    }
                }
                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                private fun tryCapture(url: String?): Boolean {
                                    val u = url.orEmpty()
                                    if (!u.contains("libseat.jlu.edu.cn") && !u.contains("/pages/user/auth")) return false
                                    val ticket = extractCasTicket(u) ?: return false
                                    stopLoading()
                                    exchangeTicket(ticket)
                                    return true
                                }
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    return tryCapture(request?.url?.toString())
                                }
                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    tryCapture(url)
                                }
                            }
                            webViewState.value = this
                            loadUrl(casLoginUrl)
                        }
                    }
                )
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewState.value?.let { wv ->
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.stopLoading()
                    wv.destroy()
                }
            }
            webViewState.value = null
        }
    }
}

private fun parentPath(venueId: Int?, floorId: Int?): String? {
    if (venueId == null || venueId <= 0) return null
    return if (floorId != null && floorId > 0) "$venueId,$floorId," else "$venueId,"
}

@Composable
private fun LibrarySeatHome(
    vm: MainViewModel,
    client: LibrarySeatClient,
    auth: LibraryAuth,
    onLogout: () -> Unit,
    onExpired: () -> Unit,
    onShowWeb: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var venues by remember { mutableStateOf<List<cn.jlu.schedule.data.LibraryVenue>>(emptyList()) }
    var floors by remember { mutableStateOf<List<cn.jlu.schedule.data.LibraryFloor>>(emptyList()) }
    var rooms by remember { mutableStateOf<List<LibraryRoom>>(emptyList()) }
    var selectedVenue by rememberSaveable { mutableStateOf(0) }
    var selectedFloor by rememberSaveable { mutableStateOf(0) }
    var selectedRoom by remember { mutableStateOf<LibraryRoom?>(null) }
    var active by remember { mutableStateOf<List<LibraryReservation>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }

    fun handleError(e: Throwable) {
        if (e is LibraryAuthExpiredException) {
            onExpired()
        } else {
            error = e.message ?: "请求失败"
        }
    }

    LaunchedEffect(auth, refreshTick) {
        runCatching { client.fetchActiveReservations(auth) }
            .onSuccess { active = it.filter { r -> r.type == "SEAT" } }
            .onFailure { handleError(it) }
    }
    LaunchedEffect(auth) {
        loading = true
        error = ""
        runCatching { client.fetchVenues(auth) }
            .onSuccess { venues = it }
            .onFailure { handleError(it) }
        loading = false
    }
    LaunchedEffect(auth, selectedVenue) {
        if (selectedVenue <= 0) {
            floors = emptyList()
            selectedFloor = 0
        } else {
            runCatching { client.fetchFloors(auth, selectedVenue) }
                .onSuccess { floors = it }
                .onFailure { handleError(it) }
        }
    }
    LaunchedEffect(auth, selectedVenue, selectedFloor) {
        loading = true
        error = ""
        runCatching { client.fetchRooms(auth, parentPath(selectedVenue.takeIf { it > 0 }, selectedFloor.takeIf { it > 0 })) }
            .onSuccess { rooms = it }
            .onFailure { handleError(it) }
        loading = false
    }

    val room = selectedRoom
    if (room != null) {
        LibraryRoomDetail(
            vm = vm,
            client = client,
            auth = auth,
            room = room,
            onBack = { selectedRoom = null },
            onExpired = onExpired,
            onReserved = { refreshTick++ }
        )
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text("图书馆座位预约", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                if (auth.displayName.isNotBlank()) {
                    Text(auth.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = onShowWeb) { Text("网页版") }
            TextButton(onClick = onLogout) { Text("退出") }
        }

        if (active.isNotEmpty()) {
            SectionCard(title = "我的预约") {
                active.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.resourceName} · ${r.status}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(listOf(r.resourcePath, r.time).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (r.status == "RESERVED") {
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { client.checkInSeatReservation(auth, r.id) }
                                        .onSuccess { vm.notify("签到成功"); refreshTick++ }
                                        .onFailure { handleError(it) }
                                }
                            }) { Text("签到") }
                        }
                        TextButton(onClick = {
                            scope.launch {
                                runCatching { client.cancelSeatReservation(auth, r.id) }
                                    .onSuccess { vm.notify("已取消预约"); refreshTick++ }
                                    .onFailure { handleError(it) }
                            }
                        }) { Text("取消") }
                    }
                }
            }
        }

        SectionCard(title = "选择阅览室") {
            Text("场馆", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = selectedVenue == 0, onClick = { selectedVenue = 0; selectedFloor = 0 }, label = { Text("全部场馆") })
                venues.forEach { v ->
                    FilterChip(selected = selectedVenue == v.id, onClick = { selectedVenue = v.id; selectedFloor = 0 }, label = { Text(v.name) })
                }
            }
            if (selectedVenue > 0 && floors.isNotEmpty()) {
                Text("楼层", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = selectedFloor == 0, onClick = { selectedFloor = 0 }, label = { Text("全部楼层") })
                    floors.forEach { f ->
                        FilterChip(selected = selectedFloor == f.id, onClick = { selectedFloor = f.id }, label = { Text(f.name) })
                    }
                }
            }
        }

        if (loading) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            }
        }
        if (error.isNotBlank()) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (!loading && rooms.isEmpty() && error.isBlank()) {
            EmptyState("暂无可预约阅览室")
        }
        rooms.forEach { r ->
            SectionCard(modifier = Modifier.clickable { selectedRoom = r }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(r.parentNamePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${r.openTime}-${r.closeTime}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun minutesOf(hm: String): Int {
    val parts = hm.trim().split(":")
    val h = parts.getOrNull(0)?.toIntOrNull() ?: return 8 * 60
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return (h.coerceIn(0, 23)) * 60 + m.coerceIn(0, 59)
}

private fun hmOf(minutes: Int): String {
    val v = minutes.coerceIn(0, 23 * 60 + 59)
    return "%02d:%02d".format(v / 60, v % 60)
}

private fun defaultDate(rule: cn.jlu.schedule.data.LibraryRoomRule): String {
    val now = LocalDateTime.now()
    return if (now.hour >= 21 && rule.advanceReservationDays >= 1) {
        LocalDate.now().plusDays(1).toString()
    } else LocalDate.now().toString()
}

@Composable
private fun LibraryRoomDetail(
    vm: MainViewModel,
    client: LibrarySeatClient,
    auth: LibraryAuth,
    room: LibraryRoom,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    onReserved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var date by rememberSaveable(room.id) { mutableStateOf(defaultDate(room.rule)) }
    var startTime by rememberSaveable(room.id) {
        mutableStateOf(
            if (date == LocalDate.now().toString()) {
                val now = LocalTime.now()
                val rounded = ((now.hour * 60 + now.minute + 4) / 5) * 5
                hmOf(rounded.coerceIn(minutesOf(room.openTime), maxOf(minutesOf(room.openTime), minutesOf(room.closeTime) - 30)))
            } else room.openTime
        )
    }
    var endTime by rememberSaveable(room.id) { mutableStateOf(room.closeTime) }
    var seats by remember { mutableStateOf<List<LibrarySeat>>(emptyList()) }
    var seatsLoaded by remember { mutableStateOf(false) }
    var selectedSeat by remember { mutableStateOf<LibrarySeat?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirmReserve by remember { mutableStateOf(false) }
    var halfSeat by remember { mutableStateOf<LibrarySeat?>(null) }
    var seatReservations by remember { mutableStateOf<List<LibrarySeatReservation>>(emptyList()) }
    var reservationsLoading by remember { mutableStateOf(false) }
    var reservationsError by remember { mutableStateOf("") }
    var mapZoom by remember { mutableFloatStateOf(1f) }
    var mapOffset by remember { mutableStateOf(Offset.Zero) }
    var mapViewportSize by remember { mutableStateOf(IntSize.Zero) }
    var mapFitPending by remember { mutableStateOf(true) }
    var mapTopInRoot by remember { mutableIntStateOf(0) }
    var mapTouching by remember { mutableStateOf(false) }
    val pageScroll = rememberScrollState()
    val setPagerSwipe = LocalPagerSwipeController.current
    DisposableEffect(Unit) {
        onDispose { setPagerSwipe?.invoke(true) }
    }
    LaunchedEffect(seats) {
        mapZoom = 1f
        mapOffset = Offset.Zero
        mapFitPending = true
    }

    fun handleError(e: Throwable) {
        if (e is LibraryAuthExpiredException) onExpired() else error = e.message ?: "请求失败"
    }

    fun validateTime(): String? {
        val st = minutesOf(startTime)
        val en = minutesOf(endTime)
        if (en <= st) return "结束时间必须晚于开始时间"
        val open = minutesOf(room.openTime)
        val close = minutesOf(room.closeTime)
        if (st < open || en > close) return "预约时间需在开放时间 ${room.openTime}-${room.closeTime} 内"
        val dur = en - st
        if (room.rule.minDurationMinutes > 0 && dur < room.rule.minDurationMinutes) return "预约时长不能少于 ${room.rule.minDurationMinutes} 分钟"
        if (room.rule.maxDurationMinutes > 0 && dur > room.rule.maxDurationMinutes) return "预约时长不能超过 ${room.rule.maxDurationMinutes} 分钟"
        if (room.rule.slotEnabled) return "该阅览室启用了分时段规则，暂不支持直接预约"
        return null
    }

    fun openDatePicker() {
        val init = runCatching { LocalDate.parse(date) }.getOrNull() ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d ->
            date = LocalDate.of(y, m + 1, d).toString()
            seatsLoaded = false
            selectedSeat = null
            halfSeat = null
        }, init.year, init.monthValue - 1, init.dayOfMonth).show()
    }

    fun openTimePicker(current: String, onChange: (String) -> Unit) {
        val m = minutesOf(current)
        TimePickerDialog(context, { _, h, min ->
            onChange(hmOf(h * 60 + min))
            seatsLoaded = false
            selectedSeat = null
            halfSeat = null
        }, m / 60, m % 60, true).show()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(pageScroll, enabled = !mapTouching).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ 返回列表") }
            Column(Modifier.weight(1f)) {
                Text(room.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(room.parentNamePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard(title = "预约时间") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { openDatePicker() }, modifier = Modifier.weight(1f)) { Text(date) }
                OutlinedButton(onClick = { openTimePicker(startTime) { startTime = it } }, modifier = Modifier.weight(1f)) { Text(startTime) }
                OutlinedButton(onClick = { openTimePicker(endTime) { endTime = it } }, modifier = Modifier.weight(1f)) { Text(endTime) }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "开放时间 ${room.openTime}-${room.closeTime}" +
                    (if (room.rule.minDurationMinutes > 0) " · 最短 ${room.rule.minDurationMinutes} 分钟" else "") +
                    (if (room.rule.maxDurationMinutes > 0) " · 最长 ${room.rule.maxDurationMinutes} 分钟" else "") +
                    (if (room.rule.advanceReservationDays > 0) " · 可提前 ${room.rule.advanceReservationDays} 天" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Button(
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val invalid = validateTime()
                    if (invalid != null) {
                        error = invalid
                    } else {
                        error = ""
                        scope.launch {
                            loading = true
                            runCatching { client.fetchSeats(auth, room.id, date, startTime, endTime) }
                                .onSuccess {
                                    seats = it
                                    seatsLoaded = true
                                    selectedSeat = null
                                }
                                .onFailure { handleError(it) }
                            loading = false
                        }
                    }
                }
            ) { Text(if (loading) "查询中…" else "查询座位") }
        }

        if (error.isNotBlank()) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        if (seatsLoaded) {
            val seatList = remember(seats) { seats.filter { it.type == "SEAT" } }
            // 仅保留实际存在的座位行列，消除走廊/墙体留下的巨大空白，避免画布过大找不到座位
            val xs = remember(seatList) { seatList.map { it.x }.distinct().sorted() }
            val ys = remember(seatList) { seatList.map { it.y }.distinct().sorted() }
            val xIndex = remember(xs) { xs.withIndex().associate { it.value to it.index } }
            val yIndex = remember(ys) { ys.withIndex().associate { it.value to it.index } }
            val seatMap = remember(seatList) {
                seatList.mapNotNull { s ->
                    val xi = xIndex[s.x] ?: return@mapNotNull null
                    val yi = yIndex[s.y] ?: return@mapNotNull null
                    (xi to yi) to s
                }.toMap()
            }
            val maxX = (xs.size - 1).coerceAtLeast(0)
            val maxY = (ys.size - 1).coerceAtLeast(0)
            val freeSeats = remember(seatList) {
                seatList.filter { it.enabled && (it.status == "FREE" || it.status.isBlank()) }
                    .sortedWith(
                        compareBy<LibrarySeat> { Regex("\\d+").find(it.name)?.value?.toIntOrNull() ?: Int.MAX_VALUE }
                            .thenBy { it.name }
                    )
            }
            val density = LocalDensity.current
            val cellPx = with(density) { 36.dp.toPx() }
            val gridHeight = (ys.size * 36).dp
            val viewportHeight = when {
                gridHeight > 420.dp -> 420.dp
                gridHeight < 240.dp -> 240.dp
                else -> gridHeight
            }
            val contentWidthPx = xs.size * cellPx
            val contentHeightPx = ys.size * cellPx
            val clampOffset: (Offset, Float) -> Offset = { off, z ->
                val vw = mapViewportSize.width.toFloat()
                val vh = mapViewportSize.height.toFloat()
                val sw = contentWidthPx * z
                val sh = contentHeightPx * z
                val ox = if (sw <= vw) (vw - sw) / 2f else off.x.coerceIn(vw - sw, 0f)
                val oy = if (sh <= vh) (vh - sh) / 2f else off.y.coerceIn(vh - sh, 0f)
                Offset(ox, oy)
            }
            val fitView: () -> Unit = {
                if (mapViewportSize.width > 0 && mapViewportSize.height > 0 &&
                    contentWidthPx > 0f && contentHeightPx > 0f
                ) {
                    val fit = minOf(
                        mapViewportSize.width / contentWidthPx,
                        mapViewportSize.height / contentHeightPx
                    ).coerceIn(0.08f, 1.0f)
                    mapZoom = fit
                    mapOffset = Offset(
                        (mapViewportSize.width - contentWidthPx * fit) / 2f,
                        (mapViewportSize.height - contentHeightPx * fit) / 2f
                    )
                }
            }
            LaunchedEffect(seats, mapViewportSize, mapFitPending) {
                if (mapFitPending && mapViewportSize.width > 0 && mapViewportSize.height > 0) {
                    fitView()
                    mapFitPending = false
                }
            }
            val latestClampOffset by rememberUpdatedState(clampOffset)
            val changeZoom: (Float) -> Unit = { factor ->
                val old = mapZoom
                val next = (old * factor).coerceIn(0.08f, 3f)
                val cx = mapViewportSize.width / 2f
                val cy = mapViewportSize.height / 2f
                val adjusted = Offset(
                    cx - (cx - mapOffset.x) * (next / old),
                    cy - (cy - mapOffset.y) * (next / old)
                )
                mapZoom = next
                mapOffset = clampOffset(adjusted, next)
            }
            val handleSeatClick: (LibrarySeat) -> Unit = { seat ->
                selectedSeat = seat
                if (seat.status == "HALF_OCCUPIED") {
                    halfSeat = seat
                    seatReservations = emptyList()
                    reservationsError = ""
                    reservationsLoading = true
                    scope.launch {
                        runCatching { client.fetchSeatReservations(auth, seat.id, date) }
                            .onSuccess { list ->
                                val now = LocalDateTime.now()
                                seatReservations = list.filter { r ->
                                    val end = parseLibraryDateTime(r.endTime)
                                    end == null || end.isAfter(now)
                                }
                            }
                            .onFailure { e ->
                                if (e is LibraryAuthExpiredException) onExpired()
                                else reservationsError = e.message ?: "已有预约查询失败"
                            }
                        reservationsLoading = false
                    }
                } else {
                    confirmReserve = true
                }
            }
            val latestSeatClick by rememberUpdatedState(handleSeatClick)
            val selectedBorderColor = MaterialTheme.colorScheme.primary
            val textMeasurer = rememberTextMeasurer()
            val labelFontSp = (((36f * mapZoom) * 0.38f).coerceIn(5.5f, 15f) * 2f).roundToInt() / 2f
            val labelLayouts = remember(seatList, labelFontSp) {
                val style = TextStyle(color = Color.White, fontSize = labelFontSp.sp, fontWeight = FontWeight.Medium)
                seatList.associate { seat ->
                    seat.id to textMeasurer.measure(AnnotatedString(seat.name.take(4)), style, maxLines = 1)
                }
            }
            SectionCard(title = "选择座位（${seatList.count { it.enabled && it.status != "OCCUPIED" }} 个可选）") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(Color(0xFF3C8F6E), "可预约")
                    LegendDot(Color(0xFFD84315), "使用中")
                    LegendDot(Color(0xFFC27A32), "半空闲")
                    LegendDot(Color(0xFF9E9E9E), "不可用")
                }
                Spacer(Modifier.height(8.dp))
                if (seatList.isEmpty()) {
                    Text("未获取到座位数据", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "缩放 / 拖动",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        Text("${(mapZoom * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { changeZoom(0.8f) }) { Text("－") }
                        TextButton(onClick = { changeZoom(1.25f) }) { Text("＋") }
                        TextButton(onClick = { fitView() }) { Text("重置") }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(viewportHeight)
                            .clipToBounds()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .onGloballyPositioned { mapTopInRoot = it.positionInRoot().y.toInt() }
                            .onSizeChanged { mapViewportSize = it }
                            .pointerInput(seats) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    mapTouching = true
                                    setPagerSwipe?.invoke(false)
                                    var moved = false
                                    var lastUpPos = down.position
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.filter { it.pressed }
                                            if (pressed.isEmpty()) {
                                                lastUpPos = event.changes.firstOrNull { it.id == down.id }?.position ?: lastUpPos
                                                break
                                            }
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            if (!moved) {
                                                val primary = pressed.firstOrNull { it.id == down.id } ?: pressed.first()
                                                val total = primary.position - down.position
                                                if (total.getDistance() > viewConfiguration.touchSlop ||
                                                    pressed.size > 1 ||
                                                    (zoomChange - 1f) > 0.02f || (1f - zoomChange) > 0.02f
                                                ) {
                                                    moved = true
                                                }
                                            }
                                            if (moved) {
                                                val old = mapZoom
                                                val next = (old * zoomChange).coerceIn(0.08f, 3f)
                                                val centroid = pressed.fold(Offset.Zero) { acc, c -> acc + c.position } / pressed.size.toFloat()
                                                val adjusted = Offset(
                                                    centroid.x - (centroid.x - mapOffset.x) * (next / old),
                                                    centroid.y - (centroid.y - mapOffset.y) * (next / old)
                                                ) + panChange
                                                mapZoom = next
                                                mapOffset = latestClampOffset(adjusted, next)
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } finally {
                                        mapTouching = false
                                        setPagerSwipe?.invoke(true)
                                    }
                                    if (!moved && mapZoom > 0f) {
                                        val cellScreen = cellPx * mapZoom
                                        val xi = floor((lastUpPos.x - mapOffset.x) / cellScreen).toInt()
                                        val yi = floor((lastUpPos.y - mapOffset.y) / cellScreen).toInt()
                                        if (xi in 0..maxX && yi in 0..maxY) {
                                            seatMap[xi to yi]
                                                ?.takeIf { it.enabled && it.status != "OCCUPIED" }
                                                ?.let { latestSeatClick(it) }
                                        }
                                    }
                                }
                            }
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            val zoom = mapZoom
                            val cellScreen = cellPx * zoom
                            if (cellScreen <= 0f || size.width <= 0f) return@Canvas
                            val pad = cellScreen * 0.055f
                            val boxSize = cellScreen - pad * 2f
                            if (boxSize <= 0f) return@Canvas
                            val cornerPx = (5.dp.toPx()).coerceAtMost(boxSize * 0.25f)
                            val corner = CornerRadius(cornerPx)
                            val minXi = floor((0f - mapOffset.x) / cellScreen).toInt().coerceAtLeast(0)
                            val maxXi = floor((size.width - mapOffset.x) / cellScreen).toInt().coerceAtMost(maxX)
                            val minYi = floor((0f - mapOffset.y) / cellScreen).toInt().coerceAtLeast(0)
                            val maxYi = floor((size.height - mapOffset.y) / cellScreen).toInt().coerceAtMost(maxY)
                            if (minXi > maxXi || minYi > maxYi) return@Canvas
                            for (yi in minYi..maxYi) {
                                for (xi in minXi..maxXi) {
                                    val seat = seatMap[xi to yi] ?: continue
                                    val left = mapOffset.x + xi * cellScreen + pad
                                    val top = mapOffset.y + yi * cellScreen + pad
                                    val color = when {
                                        !seat.enabled -> Color(0xFF9E9E9E)
                                        seat.status == "OCCUPIED" -> Color(0xFFD84315)
                                        seat.status == "HALF_OCCUPIED" -> Color(0xFFC27A32)
                                        else -> Color(0xFF3C8F6E)
                                    }
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(left, top),
                                        size = Size(boxSize, boxSize),
                                        cornerRadius = corner
                                    )
                                    if (selectedSeat?.id == seat.id) {
                                        drawRoundRect(
                                            color = selectedBorderColor,
                                            topLeft = Offset(left, top),
                                            size = Size(boxSize, boxSize),
                                            cornerRadius = corner,
                                            style = Stroke(width = 2.dp.toPx())
                                        )
                                    }
                                    val layout = labelLayouts[seat.id]
                                    if (layout != null) {
                                        drawText(
                                            textLayoutResult = layout,
                                            topLeft = Offset(
                                                left + (boxSize - layout.size.width) / 2f,
                                                top + (boxSize - layout.size.height) / 2f
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (freeSeats.isNotEmpty()) {
                SectionCard(title = "空闲座位（${freeSeats.size}）") {
                    freeSeats.chunked(4).forEach { rowSeats ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowSeats.forEach { seat ->
                                OutlinedButton(
                                    onClick = {
                                        selectedSeat = seat
                                        val xi = xIndex[seat.x]
                                        val yi = yIndex[seat.y]
                                        if (xi != null && yi != null &&
                                            mapViewportSize.width > 0 && mapViewportSize.height > 0
                                        ) {
                                            val cellPx = with(density) { 36.dp.toPx() }
                                            val z = mapZoom.coerceAtLeast(1f)
                                            val cx = (xi + 0.5f) * cellPx
                                            val cy = (yi + 0.5f) * cellPx
                                            mapZoom = z
                                            mapOffset = clampOffset(
                                                Offset(
                                                    mapViewportSize.width / 2f - cx * z,
                                                    mapViewportSize.height / 2f - cy * z
                                                ),
                                                z
                                            )
                                            val desiredTop = with(density) { 150.dp.toPx() }
                                            val targetScroll = (pageScroll.value + mapTopInRoot - desiredTop)
                                                .toInt().coerceIn(0, pageScroll.maxValue)
                                            scope.launch { pageScroll.animateScrollTo(targetScroll) }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                ) {
                                    Text(seat.name.ifBlank { "#${seat.id}" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            repeat(4 - rowSeats.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    val chosen = selectedSeat
    val half = halfSeat
    if (half != null) {
        val conflict = !reservationsLoading && seatReservations.isNotEmpty() &&
            librarySeatReservationConflicts(seatReservations, date, startTime, endTime)
        AlertDialog(
            onDismissRequest = { halfSeat = null },
            title = { Text("座位 ${half.name} 已有预约") },
            text = {
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$date $startTime-$endTime", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (reservationsLoading) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        }
                    } else if (reservationsError.isNotBlank()) {
                        Text(reservationsError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = {
                            reservationsError = ""
                            reservationsLoading = true
                            scope.launch {
                                runCatching { client.fetchSeatReservations(auth, half.id, date) }
                                    .onSuccess { list ->
                                        val now = LocalDateTime.now()
                                        seatReservations = list.filter { r ->
                                            val end = parseLibraryDateTime(r.endTime)
                                            end == null || end.isAfter(now)
                                        }
                                    }
                                    .onFailure { e ->
                                        if (e is LibraryAuthExpiredException) onExpired()
                                        else reservationsError = e.message ?: "已有预约查询失败"
                                    }
                                reservationsLoading = false
                            }
                        }) { Text("重试") }
                    } else if (seatReservations.isEmpty()) {
                        Text("该日期暂无已有预约", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        seatReservations.forEach { r ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(r.user.ifBlank { "已预约" }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(reservationTimeText(r), style = MaterialTheme.typography.bodySmall)
                                Text(reservationStatusLabel(r.status), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (conflict) {
                            Text("当前时段与已有预约冲突，请关闭后调整时间并重新查询座位", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !reservationsLoading && !conflict && reservationsError.isBlank(),
                    onClick = {
                        halfSeat = null
                        confirmReserve = true
                    }
                ) { Text("预约该座位") }
            },
            dismissButton = { TextButton(onClick = { halfSeat = null }) { Text("关闭") } }
        )
    }
    if (confirmReserve && chosen != null) {
        AlertDialog(
            onDismissRequest = { confirmReserve = false },
            title = { Text("确认预约") },
            text = {
                Text("${room.parentNamePath} ${room.name}\n座位：${chosen.name}\n时间：$date $startTime-$endTime")
            },
            confirmButton = {
                Button(enabled = !loading, onClick = {
                    confirmReserve = false
                    scope.launch {
                        loading = true
                        error = ""
                        runCatching { client.reserveSeat(auth, chosen.id, date, startTime, endTime) }
                            .onSuccess { res ->
                                val msg = listOf("message", "msg").firstNotNullOfOrNull { k ->
                                    if (res.has(k) && !res.isNull(k)) res.optString(k).takeIf { it.isNotBlank() } else null
                                } ?: "预约成功"
                                vm.notify(msg)
                                selectedSeat = null
                                onReserved()
                            }
                            .onFailure { handleError(it) }
                        loading = false
                    }
                }) { Text("确认预约") }
            },
            dismissButton = { TextButton(onClick = { confirmReserve = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun shortClock(text: String): String {
    val m = Regex("(\\d{1,2}):(\\d{2})").find(text) ?: return ""
    return "%02d:%s".format(m.groupValues[1].toIntOrNull() ?: 0, m.groupValues[2])
}

private fun reservationTimeText(r: LibrarySeatReservation): String {
    if (r.time.isNotBlank()) return r.time
    val s = shortClock(r.startTime)
    val e = shortClock(r.endTime)
    return when {
        s.isNotBlank() && e.isNotBlank() -> "$s-$e"
        s.isNotBlank() -> s
        else -> r.endTime
    }
}

private fun reservationStatusLabel(status: String): String = when (status.uppercase()) {
    "IN_USE" -> "使用中"
    "RESERVED" -> "已预约"
    "FINISHED" -> "已结束"
    "CANCELED", "CANCELLED" -> "已取消"
    "PENDING", "APPLIED" -> "待审批"
    else -> status
}