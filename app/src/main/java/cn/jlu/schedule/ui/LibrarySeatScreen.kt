package cn.jlu.schedule.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.jlu.schedule.MainViewModel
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
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard(title = "图书馆座位预约") {
            Text(
                "使用统一身份认证登录，或粘贴浏览器请求头中的 Authorization Token。",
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
                        error = ""
                        vm.loginLibraryWithCas()
                            .onSuccess { onLoggedIn(it) }
                            .onFailure { error = it.message ?: "登录失败" }
                        loading = false
                    }
                }
            ) { Text(if (loading) "登录中…" else "统一身份认证登录") }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                label = { Text("Authorization Token") },
                modifier = Modifier.fillMaxWidth().height(108.dp)
            )
            Text(
                "获取方式：网页登录 libseat.jlu.edu.cn 后，在开发者工具 Network 中复制请求头 Authorization 的完整值。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Button(
                enabled = !loading && tokenInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        loading = true
                        error = ""
                        runCatching {
                            val parsed = client.parseManualToken(tokenInput) ?: error("Token 格式不正确")
                            val name = client.verifyAuth(parsed)
                            val saved = parsed.copy(displayName = name)
                            client.saveAuth(saved)
                            saved
                        }.onSuccess { onLoggedIn(it) }
                            .onFailure { error = it.message ?: "Token 无效" }
                        loading = false
                    }
                }
            ) { Text(if (loading) "验证中…" else "使用 Token 登录") }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onShowWeb) { Text("使用网页版") }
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
    val setPagerSwipe = LocalPagerSwipeController.current
    DisposableEffect(Unit) {
        onDispose { setPagerSwipe?.invoke(true) }
    }
    LaunchedEffect(seats) {
        mapZoom = 1f
        mapOffset = Offset.Zero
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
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
            val seatList = seats.filter { it.type == "SEAT" }
            val maxX = seatList.maxOfOrNull { it.x } ?: -1
            val maxY = seatList.maxOfOrNull { it.y } ?: -1
            val seatMap = remember(seats) { seatList.associateBy { it.x to it.y } }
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
                    val gridWidth = ((maxX + 1) * 36).dp
                    val gridHeight = ((maxY + 1) * 36).dp
                    val viewportHeight = when {
                        gridHeight > 420.dp -> 420.dp
                        gridHeight < 240.dp -> 240.dp
                        else -> gridHeight
                    }
                    val density = LocalDensity.current
                    val contentWidthPx = with(density) { gridWidth.toPx() }
                    val contentHeightPx = with(density) { gridHeight.toPx() }
                    val clampOffset: (Offset, Float) -> Offset = { off, z ->
                        val minX = (mapViewportSize.width - contentWidthPx * z).coerceAtMost(0f)
                        val minY = (mapViewportSize.height - contentHeightPx * z).coerceAtMost(0f)
                        Offset(off.x.coerceIn(minX, 0f), off.y.coerceIn(minY, 0f))
                    }
                    val changeZoom: (Float) -> Unit = { factor ->
                        val old = mapZoom
                        val next = (old * factor).coerceIn(0.6f, 3f)
                        val cx = mapViewportSize.width / 2f
                        val cy = mapViewportSize.height / 2f
                        val adjusted = Offset(
                            cx - (cx - mapOffset.x) * (next / old),
                            cy - (cy - mapOffset.y) * (next / old)
                        )
                        mapZoom = next
                        mapOffset = clampOffset(adjusted, next)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "双指缩放 · 拖动查看",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text("${(mapZoom * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { changeZoom(0.8f) }) { Text("－") }
                        TextButton(onClick = { changeZoom(1.25f) }) { Text("＋") }
                        TextButton(onClick = { mapZoom = 1f; mapOffset = Offset.Zero }) { Text("重置") }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(viewportHeight)
                            .clipToBounds()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .onSizeChanged { mapViewportSize = it }
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    var locked = false
                                    while (true) {
                                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        val pressed = event.changes.any { it.pressed }
                                        if (pressed && !locked) {
                                            locked = true
                                            setPagerSwipe?.invoke(false)
                                        } else if (!pressed && locked) {
                                            locked = false
                                            setPagerSwipe?.invoke(true)
                                        }
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                                    val old = mapZoom
                                    val next = (old * gestureZoom).coerceIn(0.6f, 3f)
                                    val adjusted = Offset(
                                        centroid.x - (centroid.x - mapOffset.x) * (next / old),
                                        centroid.y - (centroid.y - mapOffset.y) * (next / old)
                                    ) + pan
                                    mapZoom = next
                                    mapOffset = clampOffset(adjusted, next)
                                }
                            }
                    ) {
                        Box(
                            Modifier
                                .width(gridWidth)
                                .height(gridHeight)
                                .graphicsLayer {
                                    scaleX = mapZoom
                                    scaleY = mapZoom
                                    translationX = mapOffset.x
                                    translationY = mapOffset.y
                                    transformOrigin = TransformOrigin(0f, 0f)
                                }
                        ) {
                            Column {
                                for (y in 0..maxY) {
                                    Row {
                                        for (x in 0..maxX) {
                                            val seat = seatMap[x to y]
                                            if (seat != null) {
                                                val canSelect = seat.enabled && seat.status != "OCCUPIED"
                                                val color = when {
                                                    !seat.enabled -> Color(0xFF9E9E9E)
                                                    seat.status == "OCCUPIED" -> Color(0xFFD84315)
                                                    seat.status == "HALF_OCCUPIED" -> Color(0xFFC27A32)
                                                    else -> Color(0xFF3C8F6E)
                                                }
                                                val selected = selectedSeat?.id == seat.id
                                                Box(
                                                    Modifier
                                                        .size(36.dp)
                                                        .padding(2.dp)
                                                        .clip(RoundedCornerShape(5.dp))
                                                        .background(color)
                                                        .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(5.dp)) else Modifier)
                                                        .clickable(enabled = canSelect) {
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
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(seat.name.take(4), color = Color.White, fontSize = 9.sp, maxLines = 1)
                                                }
                                            } else {
                                                Spacer(Modifier.size(36.dp))
                                            }
                                        }
                                    }
                                }
                            }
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