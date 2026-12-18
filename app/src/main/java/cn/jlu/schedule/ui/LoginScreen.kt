package cn.jlu.schedule.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.jlu.schedule.LoginState
import cn.jlu.schedule.MainViewModel
import cn.jlu.schedule.auth.CasClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

private fun qrBitmap(content: String, size: Int = 520): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
        bmp.setPixel(x, y, if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE)
    }
    bmp
}.getOrNull()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(vm: MainViewModel, onBack: () -> Unit, onLoggedIn: () -> Unit) {
    val state by vm.loginState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var username by remember { mutableStateOf(settings.savedAccount) }
    var password by remember { mutableStateOf(settings.savedPassword) }
    var remember by remember { mutableStateOf(settings.rememberPassword) }
    var imageCode by remember { mutableStateOf("") }
    var wxCode by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    var showQrWeb by remember { mutableStateOf(false) }

    LaunchedEffect(settings.savedAccount, settings.savedPassword) {
        if (username.isBlank()) username = settings.savedAccount
        if (password.isBlank()) password = settings.savedPassword
        if (settings.rememberPassword) remember = true
    }

    LaunchedEffect(state) {
        if (state is LoginState.Idle && submitted) {
            onLoggedIn()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("登录教务系统") },
                navigationIcon = {
                    IconButton(onClick = { vm.cancelQr(); vm.resetLoginState(); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("吉林大学统一身份认证", style = MaterialTheme.typography.headlineSmall)
            Text(
                "账号通常为吉大邮箱前缀，凭据仅加密保存在本机。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (showQrWeb) {
                SectionCard(title = "扫码登录") {
                    Text(
                        "使用已加入「智慧吉大」的微信扫描二维码；登录成功后自动跳转。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    CasQrWebView(vm = vm, usernameHint = username, onSuccess = {
                        showQrWeb = false
                        onLoggedIn()
                    })
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { showQrWeb = false }) { Text("取消扫码") }
                }
            }

            when (val s = state) {
                is LoginState.Loading -> {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
                            Spacer(Modifier.size(14.dp))
                            Text(s.message)
                        }
                    }
                }
                is LoginState.NeedSecondFactor -> {
                    SectionCard(title = "二次认证") {
                        Text("1. 输入图形验证码后点击“获取微信验证码”", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = imageCode,
                                onValueChange = { if (it.length <= 4) imageCode = it },
                                label = { Text("图形验证码") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.size(10.dp))
                            val bmp = s.captcha?.let { bytes -> runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() }
                            Box(
                                Modifier
                                    .size(width = 104.dp, height = 52.dp)
                                    .clickable { vm.refreshCaptcha() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = "图形验证码", modifier = Modifier.fillMaxWidth())
                                else Text("点击刷新", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { vm.requestWxCode(imageCode) }, enabled = imageCode.isNotBlank()) {
                            Text(if (s.wxCodeSent) "重新获取微信验证码" else "获取微信验证码")
                        }
                        if (s.message.isNotBlank()) {
                            Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("2. 在「智慧吉大 → 统一身份认证」查看 6 位微信验证码并输入", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = wxCode,
                            onValueChange = { if (it.length <= 6) wxCode = it.filter { c -> c.isLetterOrDigit() } },
                            label = { Text("微信验证码") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { vm.submitSecondFactor(imageCode, wxCode) },
                            enabled = imageCode.isNotBlank() && wxCode.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("提交认证") }
                        TextButton(onClick = { vm.resetLoginState(); submitted = false }) { Text("返回账号密码登录") }
                    }
                }
                is LoginState.Qr -> Unit
                is LoginState.Error -> {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text("登录未完成", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.height(4.dp))
                            Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { vm.resetLoginState(); submitted = false }) { Text("重试") }
                        }
                    }
                }
                LoginState.Idle -> Unit
            }

            SectionCard(title = "账号密码登录") {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.trim() },
                    label = { Text("账号（吉大邮箱前缀 / 学号）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = remember, onCheckedChange = { remember = it })
                    Spacer(Modifier.size(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("记住账号和密码", style = MaterialTheme.typography.bodyMedium)
                        Text("使用系统 Keystore 加密保存，下次自动填充并支持静默续期", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            submitted = true
                            vm.saveCredentialsPrefs(username, password, remember)
                            vm.login(username, password, remember)
                        },
                        enabled = state !is LoginState.Loading && username.isNotBlank() && password.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) { Text("登录") }
                    OutlinedButton(
                        onClick = { showQrWeb = true; vm.prepareQrWebView() },
                        enabled = state !is LoginState.Loading,
                        modifier = Modifier.weight(1f)
                    ) { Text("扫码登录") }
                }
            }

            SectionCard {
                Text(
                    "扫码登录不保存密码，账号密码加密保存在本机。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CasQrWebView(vm: MainViewModel, usernameHint: String, onSuccess: () -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf("正在加载学校统一身份认证页面…") }
    var done by remember { mutableStateOf(false) }
    val webView = remember {
        var instance: WebView? = null
        WebView(context).apply {
            instance = this
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = CasClient.UA
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            setBackgroundColor(AndroidColor.WHITE)
            webViewClient = object : WebViewClient() {
                private fun check(view: WebView?, url: String?) {
                    if (done) return
                    val host = url?.substringAfter("://")?.substringBefore('/')?.substringBefore(':').orEmpty()
                    if (host == "iedu.jlu.edu.cn") {
                        // 必须等教务页面加载完成、Set-Cookie 全部落地后再迁移 Cookie
                        status = "登录成功，正在同步教务会话…"
                        view?.evaluateJavascript(
                            "(function(){return (document.getElementById('loginForm')||location.hostname.indexOf('cas.jlu')>=0)?'NO':'OK';})()"
                        ) { value ->
                            if (!done && value != null && value.contains("OK")) {
                                done = true
                                vm.onWebLoginSuccess(usernameHint)
                                onSuccess()
                            }
                        }
                        return
                    }
                    view?.evaluateJavascript(
                        "(function(){var t=document.body?document.body.innerText:'';return (document.getElementById('loginForm')&&location.hostname.indexOf('cas.jlu')>=0)?'NO':'NO';})()"
                    ) { _ -> }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    val host = url?.substringAfter("://")?.substringBefore('/')?.substringBefore(':').orEmpty()
                    if (host == "cas.jlu.edu.cn" || host == "cas.jlu.edu.cn:443") {
                        // 先确保切到网站自带的二维码页签（login10.js 会在 #qrcode 中生成官网二维码）
                        view?.evaluateJavascript(
                            "(function(){var q=document.getElementById('qrcode_login');if(q&&!q.classList.contains('active')){q.click();}window.scrollTo(0,0);return 'ok';})()",
                            null
                        )
                        // 裁剪登录页：隐藏页头/页签/输入框等，只把官网二维码 #qrcode 居中展示
                        applyQrCrop(view)
                        view?.postDelayed({ applyQrCrop(view) }, 350)
                        view?.postDelayed({ applyQrCrop(view) }, 1200)
                    }
                    status = if (host == "iedu.jlu.edu.cn") "登录成功，正在同步教务会话…" else "请使用已加入「智慧吉大」的微信扫描二维码"
                    view?.postDelayed({ check(view, url) }, 600)
                    view?.postDelayed({ check(view, url) }, 2500)
                }

                override fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
                    status = "页面加载失败（$errorCode）：$description"
                }
            }
        }.also { wv ->
            vm.prepareQrWebView()
            wv.loadUrl(vm.casLoginPageUrl())
        }
    }
    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(4.dp))
    Box(
        Modifier.fillMaxWidth().height(236.dp).clip(RoundedCornerShape(10.dp)).background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(236.dp))
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { webView.destroy() } }
    }
}

/**
 * 把 CAS 登录页裁剪为「只剩二维码」：隐藏除 #qrcode 外的所有元素，
 * 将网站自己生成的二维码（#qrcode 内的 img/canvas）固定居中放大显示；失效时的“刷新”遮罩保留可用。
 */
private fun applyQrCrop(view: WebView?) {
    val js = """
        (function(){
          var q=document.getElementById('qrcode');
          var css='html,body{margin:0!important;padding:0!important;background:#fff!important;overflow:hidden!important;width:100%!important;height:100%!important;}'+
            'body *{visibility:hidden!important;}'+
            '#qrcode,#qrcode *{visibility:visible!important;}'+
            '#qrcode{position:fixed!important;left:50%!important;top:50%!important;right:auto!important;bottom:auto!important;transform:translate(-50%,-50%)!important;'+
            'width:210px!important;height:210px!important;margin:0!important;padding:0!important;background:#fff!important;border:none!important;box-shadow:none!important;overflow:hidden!important;z-index:2147483647!important;}'+
            '#qrcode img,#qrcode canvas{width:210px!important;height:210px!important;margin:0!important;padding:0!important;border:none!important;background:#fff!important;}'+
            '#qrcode .code-gray{position:absolute!important;left:0!important;top:0!important;width:100%!important;height:100%!important;background:rgba(255,255,255,.94)!important;z-index:2!important;display:flex!important;flex-direction:column!important;align-items:center!important;justify-content:center!important;}'+
            '#qrcode .code-gray *{font-size:15px!important;}';
          var st=document.getElementById('__jlu_qr_crop');
          if(!st){st=document.createElement('style');st.id='__jlu_qr_crop';(document.head||document.documentElement).appendChild(st);}
          st.innerHTML=css;
          if(q){
            window.scrollTo(0,0);
            // 不强制改写 img/canvas 的 display：qrcode.js 先同步画 canvas，再用 dataURI 生成 img 并自行切换显隐。
            // 之前用 !important 隐藏 canvas、强制显示 img，一旦 WebView 的 dataURI 探测失败就会只看到破图（alt "Scan me!"）。
            var img=q.querySelector('img'), canvas=q.querySelector('canvas');
            if(img){img.style.setProperty('width','210px','important');img.style.setProperty('height','210px','important');}
            if(canvas){canvas.style.setProperty('width','210px','important');canvas.style.setProperty('height','210px','important');}
          }
          return q?'OK':'NO';
        })()
    """.trimIndent()
    view?.evaluateJavascript(js, null)
}
