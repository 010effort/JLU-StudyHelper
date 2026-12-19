# StudyHelper（JLU StudyHelper Android）

> 项目地址：https://github.com/010effort/JLU-StudyHelper （原名「吉大课表」，自 v1.5.19 起更名为 StudyHelper）

面向吉林大学本科生的本地优先 Android 课程表与学业助手。Kotlin + Jetpack Compose，无自建服务器、无广告、无统计 SDK。
本工程按《吉林大学课程表 App（Android）规划方案》实现，项目目录：`jlu-schedule-app`。

## 已实现功能

| 模块 | 内容 |
|---|---|
| 登录 | CAS 统一身份认证：账号密码 + 图形验证码 + 微信验证码二次认证（表单 action 取自页面、DES 与 des.js 逐字节对拍）；**扫码登录内嵌学校 CAS 页面，展示网站自己生成的二维码（注入样式裁剪 CAS 页面，仅保留 `#qrcode` 二维码并居中放大 210dp，隐藏页头/页签/输入框；失效刷新遮罩保留可用），网站登录成功后自动跳转回教务**并同步 Cookie；Keystore AES-GCM 加密保存账号密码；Cookie 持久化并按过期时间自动过滤 |
| 日历 | 周历按真实时间比例排布课程、当周考试与自定义日程（08:00–21:30 时间轴，高度随时长、重叠时并排分列）；已完成课程显示为浅色背景、进行中课程按已过时间比例渐变填充、未开始课程/考试/日程完全染色，结束后变淡；今日课程、考试倒计时、添加/编辑/删除课程与日程；节次时间按吉林大学教学作息时间表（上午预备铃 7:50，第 1-12 节，晚上 18:20 开始）；**桌面小组件**：今日课表（支持点击 ‹ › 切换上一天/下一天）+ 周课表（7 天 × 12 节网格展示一周课程，点击 ‹ › 切换上一周/下一周，支持回到本周） |
| 学业 | 成绩与绩点：教务单科绩点 / 全部课程 / 自定义方案，加权平均、算术平均、趋势、课程计入开关；学业完成：进度、培养方案树（要求/已修/在修/缺口）、待修课程；下学期修读沙盘：优先按「学生基本信息-现在年级」计算当前年级与下学期（避免降级误差，缺失回退学号第 3/4 位），按培养方案学期过滤、选修显示类别与缺口、勾选推演 |
| 校园 | 空闲教室筛选（按日期/节次/教学楼/座位数）；教材查询（搜索、ISBN 复制、与课表关联）；学生教材评价批量队列（模板 + 确认 + 日志）；教师评教批量队列 |
| 网页 | 独立的校内网页区域：**图书馆预约（原生座位预约）**、智慧学工（`zhxg.jlu.edu.cn/mstudent/home/appcenter`）、体育场馆预约（`ss.jlu.edu.cn/easyserpApp`，`clubId` 默认 26，可修改 `clubId` / `userId`）、校园卡管理（`ykt.jlu.edu.cn`）；仅首次打开对应页面时加载，WebView 缓存复用不重复请求 |
| 通知 | 抓取本科生院、吉大主站、党委学生工作部、软件学院、**学生基本信息中的学院官网**（优先）以及**电子校务平台 OA（oa.jlu.edu.cn）校内通知**（列表 `channelId=179577`，解析 `div.li.rel`、置顶、发布单位、`今天/昨天/日期` 相对时间；详情 `.content_font` 正文与 `.news_aboutFile` 附件名）；分类筛选、未读、置顶、订阅关键词命中、本地搜索、正文隔离渲染（Jsoup 提取文本，不执行脚本）、附件与外链；本地最多保存 500 条通知、其中 50 条保留正文，历史搜索缓存 200 条 |
| 我的 | 姓名、学号、学院、现在年级均从「学生基本信息」读取并保存（不再读取教务右上角，学院信息读取一次后持久化）；账号/退出、教务同步、深浅色与 5 套主题色、左右滑动切换、底部导航动态隐藏、上课/考试提醒（悬浮窗/系统通知）、JSON 备份导出/导入 |

首次启动为空数据，登录教务后同步课表/考试/成绩/学业/教材/通知；未登录也可进入各页面，日历支持手动添加自定义日程。

## 工程结构

```
app/src/main/java/cn/jlu/schedule/
├── MainActivity.kt            # 入口 + 底部导航（日历/学业/校园/通知/我的）
├── MainViewModel.kt           # 登录状态机、教务同步、业务动作
├── auth/CasClient.kt          # CAS 登录（DES strEnc、二次认证、扫码轮询、持久 CookieJar）
├── data/
│   ├── Models.kt              # 可序列化数据模型
│   ├── AppRepository.kt       # JSON 本地存储、CryptoStore(Keystore)、设置
│   ├── ReminderOverlay.kt     # ClassIsland 风格悬浮窗提醒
│   ├── ReminderScheduler.kt   # 上课/考试提醒计算、AlarmManager、通知渠道
│   ├── OemNotificationHelper.kt # 各品牌通知/保活设置入口
│   ├── JwSync.kt              # 教务字段解析与旧版 WebView 捕获器
│   ├── JwNativeClient.kt      # 教务 .do 接口客户端（WebView 页面内请求优先 + 原生兜底）
│   ├── JwWebFetcher.kt        # 隐藏 WebView 页面内 fetch 桥（绕开网关 403）
│   └── NoticeRepository.kt    # 通知源适配器与正文抓取（含 OaNoticeParser：OA 校内通知）
├── domain/
│   ├── ScheduleLogic.kt       # 周次模式解析、周历计算、ICS 生成
│   └── GpaAcademicLogic.kt    # 绩点方案、学业缺口、下学期沙盘推演
├── platform/                  # 预留（提醒）
├── widget/                    # 桌面小组件（今日课表/考试/日程，RemoteViews + ListView 服务）
└── ui/                        # Compose 页面
```

## 构建

环境：JDK 17、Android SDK Platform 36、Build-Tools 36.0.0、Gradle 8.14.3。

```powershell
# 使用 Gradle wrapper（推荐）或本机 gradle
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
```

`local.properties` 中 `sdk.dir` 指向本机 Android SDK。

## 真实教务数据说明（重要）

- 登录流程依据离线样本中的 `智慧校园.html`、`login10.js`、`login-qrcode.js`、`des.js`、`toRecheckLogin.js`，并对照 JLU_schedule（`TpassFormParser.kt`、`auth/LoginActivity.kt`、`auth/CasWebLoginScript.kt`）实现：service 使用教务门户应用入口 `https://iedu.jlu.edu.cn/jwapp/sys/emaphome/portal/index.do`（登录成功后直接跳转门户），POST 地址取页面 `form#loginForm` 的 action；登录成功后把 OkHttp CookieJar 同步进内嵌 WebView（`CookieManager`），并进入 wdkb/cjcx/studentWdksapApp/xywccx/kxjas/jcgl 等应用入口激活 `_WEU` 等业务 Cookie。
- **教务 `.do` 接口改为在隐藏 WebView 的教务页面内发起（v1.3.2 修复 HTTP 403 的关键）**：JLU_schedule 在 `GpaCalculatorActivity` 中明确注明「原生直连模块接口被网关 403 拦截（仅放行页面自身请求）」。因此新增 `data/JwWebFetcher.kt`：在 MainActivity 挂载 1×1 像素隐藏 WebView，先加载对应应用入口页（`wdkb` / `cjcx` / `studentWdksapApp` / `kxjas` 的 `*default/index.do`），再用页面内 `fetch(url, {method:'POST', credentials:'include', ...})` 调用模块接口——Cookie、Origin、Referer、Sec-Fetch-* 全由浏览器内核按网页自身请求生成，响应经 `@JavascriptInterface` 分块回传（>150KB 自动分片）。若会话过期（页面被重定向到 CAS），用 CAS TGC 对应用入口静默换票并同步给 WebView 后重试；无 WebView 环境时回退原生 OkHttp。接口字段参考 `SuperJLU-atlas/jlu_toolkit/{endpoints,jwxt,exams,rooms}.py` 与 `JLU_schedule/remote/ScheduleRemoteSource.kt`：
  - 当前学期：`POST /jwapp/sys/wdkb/modules/jshkcb/dqxnxq.do` → `datas.dqxnxq.rows[0].DM`
  - 课表：`POST /jwapp/sys/wdkb/modules/xskcb/cxxszhxqkb.do`（`XNXQDM`）→ `datas.cxxszhxqkb.rows`；优先用 `SKZC` 位串 + `SKXQ/KSJC/JSJC/JASMC/SKJS`，缺失时回退解析 `YPSJDD`
  - 成绩：`POST /jwapp/sys/cjcx/modules/cjcx/xscjcx.do`（`querySetting`、`*order=-XNXQDM,-KCH,-KXH`、`pageSize=1000`）→ `datas.xscjcx.rows`（`KCM/XF/ZCJ/XNXQDM/KCH/XFJD/…`）
  - 考试：`POST /jwapp/sys/studentWdksapApp/modules/wdksap/wdksap.do` 或 `WdksapController/cxxsksap.do` → 解析 `KCM/KSSJMS/JASMC/ZWH/KSMC`
  - 空闲教室：`POST /jwapp/sys/kxjas/modules/kxjscx/cxkxjs.do`（`KXRQ/KSJC/JSJC` 分页）→ 解析 `JASMC/JXLDM_DISPLAY/SKZWS/KXJC_DISPLAY/KXSJ`；接口失败或返回空时回退示例数据并提示
- **Cookie 有效期处理**：CookieJar 落盘并按 `expiresAt` 过滤；对 `iedu.jlu.edu.cn` 的核心会话 Cookie（`JSESSIONID`、`GS_SESSIONID`、`_WEU`、`route`）写入时清理同名旧 path 值，读取时按路径深度降序去重（参照 JLU_schedule `CampusCookieJar`）；每次同步前用隐藏 WebView 探测会话，业务会话过期时用 CAS 的 TGC 对对应应用入口静默换票并同步给 WebView 后重试一次；若 CAS 也已过期则自动弹出登录页，输入图形验证码 + 微信验证码后恢复。设置页显示「当前会话 Cookie 最早到期时间」。
- **HTTP 403 修复记录**：v1.2.0 曾尝试按参考项目补齐 EMAP 入口流程、手动拼 Cookie 头与 Referer；但网关仍拒绝原生 OkHttp 直连，v1.3.2 改为「隐藏 WebView 加载应用入口 + 页面内请求」通道。v1.3.3 进一步对齐 JLU_schedule：页面内请求优先调用 EMAP 页面自带的 `jQuery.ajax`（失败再退回 `fetch`）；全局 UA 改为 JLU_schedule 的 Android 移动端 UA；扫码登录后不再用 OkHttp CookieJar 回写覆盖 WebView 原始 Cookie；入口页从「缺少 EMAP 脚本 / 标题为空 / 含 403 拦截字样」判定为异常时，自动在隐藏 WebView 内经 CAS 票据重走一次 SSO（`cas.jlu.edu.cn/tpass/login?service=教务门户`）并重载入口后重试；仍失败时错误信息会附带页面标题/正文片段与响应片段便于定位。原原生通道仅作无 WebView 环境兜底（并去掉 Origin 头、Referer 改为不带 `EMAP_LANG` 的应用入口地址）。
- **v1.3.4 进一步对齐参考项目（修复「进入应用入口失败」并消除隐藏 WebView 整页加载依赖）**：① 入口激活改为原生 HTTP（`HttpURLConnection`）+ CookieManager 浏览器 Cookie 直接 GET 应用入口并手动跟随重定向、回写 `Set-Cookie`（等价 JLU_schedule `buildHookedExamDocument`/`buildHookedImportDocument` 的做法），明确校验 200/iedu 并记录状态码与正文片段；② 模块接口不再加载沉重的 EMAP 整页，而是 `loadDataWithBaseURL("https://iedu.jlu.edu.cn/", ...)` 建同源轻量页后在其中用原生 `XMLHttpRequest` POST（Cookie/Origin/Referer 由内核生成），避免整页脚本/资源加载超时或报错；③ 原生 OkHttp 回退改回 SuperJLU 的做法：不再手拼 `Cookie` 头（此前把 CAS 域的 CASTGC/tpassessionid/route 等混入 iedu 请求，且可能与 iedu 同名 `route`/`JSESSIONID` 冲突），改由持久 CookieJar 按域/路径自动匹配、去重；补齐 `Origin` 与 `Referer=应用入口?EMAP_LANG=zh`；④ 403 时重新激活入口 + CAS 显式换票同步 Cookie 重试一轮，错误信息同时给出入口状态/正文、Web 通道与原生通道原因。
- **v1.3.5 扫码页只显示破图（alt "Scan me!"）修复**：CAS 登录页的 `qrcode.js` 是先在 `#qrcode` 内同步绘制 `<canvas>`，再通过 `canvas.toDataURL("image/png")` 生成 `<img>` 并自行切换显隐；旧裁剪样式用 `!important` 强制隐藏 canvas、强制显示 img，一旦 WebView 的 dataURI 探测失败，img 没有 src，就只剩破图。现改为不干预 img/canvas 的 `display`，只统一缩放到 210px，二维码由 canvas 保底显示，dataURI 成功时自然切换为 img；失效刷新遮罩保留。
- **v1.6.21 座位编号补全**：保留全部座位（含不可用座位）的绘制，编号字号随当前单元格尺寸自动调整并在任意缩放下显示，避免缩放较小时被跳过。
- **v1.6.20 座位图改用自绘画布**：使用 Canvas 直接按屏幕坐标绘制座位、文字与选中边框，彻底避免布局约束/变换层导致的显示不全；自动适配完整画布并居中，单指拖动、双指缩放与点击座位均由同一手势处理器完成，拖动时消费事件避免被页面或分页抢占；点击空闲座位仍会居中放大高亮，需再点击画布座位确认预约。
- **v1.6.19 座位图拖拽修复**：修复手势识别持有旧边界导致拖动被固定回 (0,0)（左上角）的问题，手势实时使用最新画布/视口尺寸；触摸座位图时临时禁用页面纵向滚动，避免上下拖动座位图时被外层页面滚动抢占。
- **v1.6.18 座位图完整渲染与定位**：修复座位图容器被父布局约束导致仅渲染一小部分的问题（使用完整画布尺寸）；自动适配缩放不再卡在 25% 下限；点击空闲座位列表不再直接预约，而是自动滚动到座位图、将对应座位居中放大并高亮，仍需点击图上座位进入预约确认。
- **v1.6.17 座位图适配与小画布**：座位图仅按实际存在的座位行列压缩重排（去掉走廊/墙体造成的巨大空白），加载后自动缩放并居中至完整可见，放大后支持拖动查看；缩放范围扩展到 25%–300%；座位图下方独立列出所有空闲座位，点击即可直接预约。
- **v1.6.16 精简登录与学院通知逻辑**：去掉图书馆手动输入 Token 登录方式及相关提示（仅保留统一身份认证与网页版）；去掉通知页「选择学院」功能，只自动获取当前登录人所在学院的官网通知，未获取到当前用户学院信息（未登录）时不请求任何学院通知。
- **v1.6.15 图书馆统一认证登录改为 WebView 换票**：点击「统一身份认证登录」时将教务 CAS Cookie 同步到内嵌 WebView，打开图书馆后端返回的 CAS 登录地址；已有教务会话自动跳转，拦截 `/pages/user/auth?ticket=...` 回跳地址直接原生换取图书馆会话（不加载图书馆首页，从而不触发首次登录使用指南弹窗）；CAS 会话失效时可在弹窗内直接完成统一认证。
- **v1.6.14 桌面小组件深浅色模式**：今日课表与周课表小组件支持浅色/深色两套配色（背景、描边、标题、时间、日期、空状态），优先跟随应用内 `system/light/dark` 主题设置，系统模式时跟随系统深色模式；应用内切换主题会立即刷新小组件。
- **v1.6.13 学院通知静默跳过无官网项**：移除“暂未收录官网/暂无官网”提示，无官网学院直接跳过。
- **v1.6.12 学院网站通知单独获取**：通知页新增「学院网站通知」入口，可从已知学院列表（支持搜索）选择指定学院单独抓取官网通知；无官网映射的学院自动跳过并提示；抓取后可按该学院筛选查看或重新获取；优化学院官网解析，支持月-日短日期推断年份、相对链接与自动发现「学院通知/通知公告」列表页。
- **v1.6.11 图书馆统一身份认证登录修复**：改为先读取图书馆后端 `/v1/third-party-auth/cas/url` 返回的精确 CAS 登录地址，再用不自动跟随的 CAS 客户端逐跳读取 302 `Location` 提取 `ticket`（不再加载回调页，支持相对重定向与脚本跳转解析），随后提交 `/third-party-auth/cas/auth` 换取会话；若首次换票失败会回导 WebView Cookie 后重试，兼容扫码登录场景；修复相对地址解析基准与 Cookie 导入单条异常导致整体失败的问题。
- **v1.6.10 导航栏重复切换修复**：Pager 仅在滚动完全结束后同步选中项，且忽略滚动中的临时状态，修复点击「我的」等右侧导航项时被反向同步到相邻「通知」页、产生两次切换的问题；导航栏行增加裁剪，点击区域限定在各自导航项内。
- **v1.6.9 底部导航栏体验修复**：修复点击导航项时页面可能卡在两个页面中间的问题（改为等待 Pager 滑动完全稳定后再同步选中项，重复点击当前项或动画中途改点其他项时正确回到目标页）；底部导航选中背景由椭圆指示器改为铺满整个导航项高度的矩形色块（`primaryContainer`）。
- **v1.6.8 体育场馆预约网页深色模式适配**：体育场馆预约 WebView 接入应用深浅色跟随（深色下注入深色滤镜并在浅色时恢复，页面自带深色背景时自动跳过）。
- **v1.6.7 体育场馆预约检测与链接解析增强**：核对线下页面确认 `clubId=26` 对应宋治平体育馆、入口 `easyserpApp/index.html#/branch?clubId=...&userId=...` 与 `easyserpClient` 登录链路正常；增强企业微信复制链接解析（兼容大小写 `userId`、`loginCode`、URL 编码、`/branch/{id}` 形式及外层引号），设置弹窗新增「从剪贴板粘贴」和识别结果预览；`userId` 继续以 Keystore 加密保存。
- **v1.6.6 智慧学工与校园卡网页深色模式适配**：应用处于深色模式时，为智慧学工、校园卡管理 WebView 注入深色滤镜（`invert + hue-rotate`，图片/视频/画布等自动还原色彩）；若页面自身已是深色背景则跳过；浅色模式移除注入并恢复原始显示；WebView 背景色同步深浅色，切换主题后立即生效。
- **v1.6.5 座位图缩放与滑动隔离**：座位图支持双指缩放（60%–300%）与拖动查看，提供 ＋ / － / 重置 按钮；座位图区域内触摸/滑动期间会锁定底部横向页面切换，避免误触切页。
- **v1.6.4 图书馆半空闲座位已有预约查看**：点击半空闲座位会查询并展示该座位所选日期的已有预约（预约人、时段、状态），若当前选择时段与已有预约冲突会提示并禁止直接提交；无冲突时可继续预约；对齐网页端 `GET /v1/seats/{id}/reservations?date=...` 与过滤已结束预约的逻辑。
- **v1.6.3 图书馆座位预约原生功能**：新增 `LibrarySeatClient`（libseat.jlu.edu.cn `/v1` 原生 API）：支持复用现有 CAS 会话静默换取服务票据登录，也支持粘贴浏览器 `Authorization` Token（AES-GCM 加密保存）；场馆/楼层筛选与阅览室列表；开放时间与时长规则校验；日期/起止时间选择；按 `x/y/type/status` 渲染座位图（可预约/使用中/半空闲/不可用）；提交座位预约、查看我的预约、签到与取消；旧网页版保留为兜底入口。
- **v1.6.2 桌面小组件增强**：① 新增「周课表」桌面小组件：7 天 × 12 节网格展示当前周课程（按课程颜色填充、起始节显示课程简称、今天高亮），点击左右箭头切换上一周/下一周，非本周显示「本周」按钮一键返回；② 现有「今日课表」小组件新增左右箭头，点击切换上一天/下一天，标题显示对应日期；两个小组件按实例保存各自显示的日期/周偏移，数据同步、日期/时间变化及定期自动刷新。
- **v1.6.1 备份导出/导入修复**：备份导出改为系统文件保存（SAF `ACTION_CREATE_DOCUMENT`）直接写入 JSON 文件，解决通过分享 Intent 传递大段 JSON 导致无法保存的问题；导入改为系统文件选择器读取备份 JSON 文件，保存/读取结果在界面提示。
- **v1.6.0 稳定版**：① 网页缓存复用优化：WebView 重新挂载前安全解除旧父容器并重置布局参数，退出时先移除父容器再销毁，修复切换页签后复用 WebView 可能出现的尺寸/挂载异常；② 补充体育场馆 `clubId` 默认值与 `userId` 链接解析单元测试（共 27 项）；③ 正式升级版本号为 1.6.0（versionCode 61）。
- **v1.5.34 关于页声明与免责声明**：在「我的 → 关于」新增「数据声明」（所有数据均加密存储于本地，无在线服务器，不上传任何用户数据）和「免责声明」（非学校官方工具，信息来源于学校相关网站仅供参考，最终以学校教务系统及相关部门发布为准，使用后果由用户自行承担）。
- **v1.5.33 体育场馆 userId 教程与加密保存**：获取方式：企业微信 → 体育场馆预约 → 右上角三个点 → 复制链接，链接最后部分即为 `userId`；支持在输入框直接粘贴复制链接自动提取 `userId`；`userId` 使用 Keystore AES-GCM 加密单独保存（旧版明文自动迁移并从设置 JSON 移除），一次填写长期有效。
- **v1.5.32 独立网页区域 + 网页缓存**：① 底部导航新增「网页」独立区域，收纳图书馆预约、智慧学工、体育场馆、校园卡管理四个页面，校园页签恢复为「空闲教室 / 教材 / 教材评价 / 教师评教」；② 网页按需加载，仅首次打开某个页面时创建 WebView 并请求一次，切换子页签或底部页签时复用已加载的 WebView，不再重复请求服务器；③ 新增 `WebPageCache`，WebView 生命周期跟随应用根界面，退出应用时统一销毁。
- **v1.5.31 校园卡管理**：校园页签新增「校园卡管理」，内嵌展示 `https://ykt.jlu.edu.cn/plat/login?synAccessSource=h5&loginFrom=h5&type=login`（移动端 H5 登录页）。
- **v1.5.30 体育场馆参数默认值**：`clubId` 默认值设为 `26`（旧设置为空时自动补齐），用户只需填写通过企业微信获取的 `userId` 码即可打开体育场馆预约页面。
- **v1.5.29 体育场馆预约**：校园页签新增「体育场馆」，内嵌 `https://ss.jlu.edu.cn/easyserpApp/index.html#/branch`；`clubId` 与 `userId` 两个 URL 参数可在页面中修改并持久化保存（首次进入弹出参数填写框，页面顶部「参数」按钮可再次修改并重新加载）。
- **v1.5.28 校园新增内嵌网页入口**：校园页签扩展为可横向滚动的「空闲教室 / 教材 / 教材评价 / 教师评教 / 图书馆 / 智慧学工」；新增「图书馆」直接展示吉大图书馆座位预约网页 `https://libseat.jlu.edu.cn/`，新增「智慧学工」直接展示智慧学工移动端应用中心 `https://zhxg.jlu.edu.cn/mstudent/home/appcenter`，均使用内嵌 WebView（启用 JavaScript、DOM 存储与 Cookie、CAS Cookie 同步、支持刷新/返回首页/系统返回键网页内后退）。
- **v1.5.27 独立包名与应用更名（未上传）**：① `applicationId` 由 `cn.jlu.schedule` 改为独立的 `cn.jlu.studyhelper`（`namespace` 仍为 `cn.jlu.schedule`），解决与 JFyuhong/JLU_schedule 包名相同、签名不同导致无法共存/安装冲突的问题；新包为独立应用，旧版数据可通过「导出备份 / 导入备份」迁移；② 应用名称改为「jlu学习助手」（桌面图标名称、关于页、备份标题同步更新）。
- **v1.5.26 学生基本信息 + 学院官网来源 + 桌面小组件**：① 「我的」姓名、学号、学院、现在年级改为从教务「学生基本信息」页面 `jwapp/sys/xsjbxxgl/modules/xsjbxx/cxxsjbxxlb.do` 读取（回退学业完成 `xywccx/cxxsjbxx.do` 与培养方案），登录/扫码/同步时更新并保存，设置页账号卡片显示学号、学院、年级；② 下学期规划优先用学生基本信息中的「现在年级」解析当前年级并计算当前/下一学期（支持 `2023级`、`2024`、`大三` 等格式），缺失时才回退学号第 3/4 位；成绩展示与获取逻辑保持不变；③ 按学院名称映射吉林大学各学院官网，同步通知时自动把对应学院官网加入通知来源（URL 去重，学院信息读取后持久化保存）；④ 本地存储上限调整为通知 500 条、保留正文 50 条、历史通知 200 条；⑤ 新增桌面小组件 `ScheduleWidgetProvider`：在桌面添加「StudyHelper 今日课表」即可按时间顺序展示今日课程、考试与自定义日程（含时间、名称、地点/座位/备注与颜色标识，无内容时显示空状态），点击打开应用，随数据变化、日期/时间变化及定期自动刷新。
- **v1.5.25 Bug 修复**：① 修复开启悬浮窗提醒并已授权悬浮窗、但未授予通知权限时，测试提醒仍强制申请通知权限导致无法测试的问题（有悬浮窗权限即可直接发送）；② 修复自定义日程/考试超出 08:00–21:30 时间轴时色块溢出周历容器的问题，超出部分按时间轴裁剪显示；③ 新增 OA 站内搜索相对链接解析单元测试。
- **v1.5.24 OA 原生搜索与搜索范围选择**：点击「搜索更多通知」弹出范围选择，搜索字段可选标题 / 内容 / 组织（OA `searchlx=0/2/1`），时间范围可选全部 / 近一月 / 近半年 / 近一年（OA `searchDate=''/1/6/12`）；改走 OA 原生站内搜索接口 `searchnr + searchlx + searchDate + startPage`，结果按页继续搜索；内容/组织搜索结果通过 `searchKeyword` 标记仍可匹配显示。
- **v1.5.23 评价日志 20 条 + 历史通知搜索**：① 评价日志持久化与新增都只保留最近 20 条；② 通知搜索支持「搜索更多通知」：本地数据搜索无更多结果时，点击搜索结果末尾的「搜索更多通知」会分页抓取 OA 校内通知历史列表并筛选匹配关键词（每页一批、可连续点击继续向更早历史搜索），搜到的历史通知单独缓存（最多 100 条、不存正文，点击可再抓取详情），与本地通知一起参与搜索、未读与全部已读；③ 更新存储压缩单元测试。
- **v1.5.22 存储占用与稳定性优化**：① 移除 `material-icons-extended` 依赖并替换为核心图标，显著减小 APK 体积；② 本地持久化压缩：`user_state.json` 仅保留最近 200 条通知、最多 20 条通知正文（单条上限 200KB）、清除临时空闲教室结果、评价日志保留最近 100 条、隐藏课程记录去重并限制 500 条，导出备份同样压缩；旧数据首次加载自动清理；③ `encodeDefaults=false` 减小 JSON 体积；④ 修复并发写入 `user_state.json` 竞态：改为单线程串行落盘 + 临时文件原子替换（`Files.move`），加载时清理残留临时文件；⑤ 临时隐藏 WebView 关闭磁盘缓存（`LOAD_NO_CACHE`），启动时清理 7 天前缓存与残留文件；⑥ CookieJar 保存时剔除过期 Cookie 并加同步锁，修复并发读写丢 Cookie 问题；⑦ 新增存储压缩单元测试。
- **v1.5.21 日程日期时间选择器**：日程编辑中的日期与开始/结束时间改用手动输入的文本框为系统原生 `DatePickerDialog` / `TimePickerDialog`，点击即可选择日期与时间；修改开始时间若晚于原结束时间会自动把结束时间顺延 45 分钟。
- **v1.5.20 删除演示数据 + 自定义日程**：① 删除 `DemoData.kt`，首次启动为空数据（旧版本遗留的演示账号/演示通知自动清理）；空闲教室不再回退示例数据，接口失败直接显示错误提示；精简设置页冗余文案（去掉演示提醒/设备/示例等文本）。② 新增自定义日程 `ScheduleEvent`（日程名称、日期 yyyy-MM-dd、起止时间 HH:mm、地点、备注）：日历顶部「日程」按钮可添加，周历中按指定日期与起止时间渲染为独立色块（与考试一样完全染色、结束后变淡、重叠自动分列），点击色块可查看/编辑/删除；日程保存在本地并随备份导入导出。
- **v1.5.19 更名为 StudyHelper**：应用显示名称由「吉大课表」改为 `StudyHelper`（桌面图标名称、关于页标题、备份分享名称同步更新），README 标注项目地址 https://github.com/010effort/JLU-StudyHelper 。
- **v1.5.18 课表地点展示三行**：周历课程/考试块副标题（地点、备注/座位等）最大行数由 2 行放宽为 3 行，较长地点可完整显示更多内容。
- **v1.5.17 主题色切换**：新增 `SettingsData.themeColor` 与 5 套 Material3 深浅色配色预设——海蓝（默认）、松绿、紫罗兰、琥珀橙、樱粉；「我的 → 外观与通知 → 主题色」以带色点的胶囊标签横向选择，即时切换全应用配色，深色/浅色模式分别使用对应配色的深/浅色方案，选择结果持久化保存。
- **v1.5.16 条目结束动画收回**：颜色进度条走满 20 秒后，悬浮窗以 220ms 向上滑出并淡出的动画收回，再从 WindowManager 移除；上划关闭仍为跟手上滑后移除。
- **v1.5.15 悬浮窗细节修复**：去掉右上角「×」按钮（保留上划关闭与自动收回）；颜色进度条走满 20 秒后由动画结束回调自动收回悬浮窗（移除悬浮窗后不再残留）；修正标题与正文的字体渲染（使用系统 sans-serif-medium、关闭多余字体留白与连字符断词、调整行距与内边距、右侧倒计时支持两行）。
- **v1.5.14 悬浮窗上划关闭 + 深浅色适配 + 20 秒颜色条**：悬浮窗支持向上滑动关闭（跟随手指上移并淡出，未达阈值自动回弹；未上滑时点击「×」仍可关闭）；悬浮窗配色跟随应用深色/浅色设置（跟随系统时读取系统夜间模式），深色为深蓝标题条 + 深色信息条 + 浅色文字，浅色保持蓝白双层；标题条与信息条交界处新增 4dp 颜色进度条，20 秒内从左到右填充青→蓝→紫渐变色，与自动消失倒计时同步。
- **v1.5.13 悬浮窗位置与 ClassIsland 风格**：悬浮卡片上移至状态栏正下方（状态栏高度 + 4dp），去掉底部额外空白；悬浮窗改为参考 ClassIsland 提醒的双层横幅：顶部蓝青渐变标题条（居中白字标题 + 右上角关闭）、底部白色信息条（左侧时间/地点，右侧倒计时加粗），加入滑入淡入动画，仍支持 20 秒自动消失与点「×」关闭。
- **v1.5.12 作者信息 + 去掉始终隐藏导航 + 悬浮窗提醒**：① 「关于」新增作者 `010effort`，点击打开 https://github.com/010effort；② 移除「始终隐藏底部导航栏」设置项及逻辑，仅保留「动态隐藏底部导航栏」；③ 新增悬浮窗提醒（`ReminderOverlay` + `SYSTEM_ALERT_WINDOW`）：提醒在屏幕顶部弹出悬浮卡片（点击「知道了」关闭，20 秒自动消失），优先替代系统通知，不再发送通知栏提醒；未授予悬浮窗权限时自动回退为系统通知；「通知与保活」新增「悬浮窗提醒」开关与「授予悬浮窗权限」按钮。
- **v1.5.11 精简保活设置文案**：移除「通知与保活」卡片下方关于流体云/原子岛/焦点通知等各品牌实时提醒的设置指引文本。
- **v1.5.10 一键全部已读**：通知页标题栏新增「全部已读」按钮，点击后把全部通知标记为已读（清除未读圆点与加粗标题）；没有未读时按钮禁用，标为已读后自动退出「仅未读」筛选。
- **v1.5.9 底部导航动态隐藏 + 取消默认订阅关键词**：① 新增 `SettingsData.autoHideBottomBar`（默认开启）：点击或滑动内容区域后底部导航栏自动隐藏，右下角悬浮「显示导航」可恢复（点击导航项本身不会隐藏），「我的 → 外观与通知」新增「动态隐藏底部导航栏」开关；原「隐藏底部导航栏」改为「始终隐藏底部导航栏」。② `defaultSubscriptions()` 改为空列表，不再预置「推免/奖学金/选课/考试/停课」默认订阅关键词；旧版本已保存的内置默认关键词升级时一次性清理，之后用户手动添加的关键词会保留。
- **v1.5.8 横向滑动切换标签页**：主页面（日历 / 学业 / 校园 / 通知 / 我的）改为 `HorizontalPager`，左右滑动即可快速切换，底部导航栏选中状态与滑动页面双向同步；底部导航栏隐藏设置保持可用（「我的 → 外观与通知 → 隐藏底部导航栏」，隐藏后右下角悬浮「显示导航」恢复）。
- **v1.5.7 空闲教室排版**：查询结果卡片去掉「空闲节次」后面的时间文字（仅保留节次），教室类型/多媒体教室标签移至下一行单独展示。
- **v1.5.6 静音所有通知**：`SettingsData.silentNotifications` 开关；开启后使用独立的静音通知渠道 `jlu_schedule_reminders_silent_v1`（IMPORTANCE_HIGH 但无声音、无震动，仍保留锁屏显示/横幅/持续提醒），提醒与测试提醒均按当前静音设置发送，并立即清除已弹出的通知；「我的 → 通知与保活」新增「静音所有通知」开关（关闭后恢复原响铃/震动渠道）。
- **v1.5.5 周历图例移除 + 流体云/实时通知兼容尝试**：① 移除周历下方的「已完成/进行中/未开始/考试/停课」图例行；② 提醒通知改为持续通知（`setOngoing(true)`、10 分钟后自动超时）+ 着色（`setColorized`）+ 自定义蓝色 +「知道了」关闭按钮，Android 16+ 设置 `FLAG_PROMOTED_ONGOING` 尝试进入系统 Live Updates / ColorOS 流体云 / OriginOS 原子岛 / HyperOS 焦点通知等实时提醒区域；「通知与保活」新增按品牌的实时提醒设置指引（OPPO/一加/realme 流体云、vivo/iQOO 原子岛、小米焦点通知、华为/荣耀横幅与后台弹窗、三星悬浮通知）。
- **v1.5.4 底部导航可隐藏 + 测试提醒固定 1 秒 + 厂商通知保活兼容**：① `SettingsData.hideBottomBar` 控制底部导航栏显示，开启后隐藏，右下角保留「显示导航」悬浮胶囊可随时恢复；「外观与通知」新增「隐藏底部导航栏」开关；② 测试提醒去掉延迟输入框，固定 1 秒后触发；③ 通知渠道升级为 `jlu_schedule_reminders_v2`（IMPORTANCE_HIGH、闹钟音频属性响铃+震动+呼吸灯、锁屏公开显示、角标），通知使用 CATEGORY_ALARM / PRIORITY_MAX / VISIBILITY_PUBLIC 与 ticker，更醒目；④ 新增 `OemNotificationHelper` 与「我的 → 通知与保活」卡片：显示设备品牌及通知/精确闹钟/电池优化状态（返回页面自动刷新），提供「通知设置」「精确闹钟」「忽略电池优化」「自启动管理」入口，自启动页按小米/Redmi/POCO、华为/荣耀、OPPO/一加/realme、vivo/iQOO、三星、魅族匹配对应系统组件并回退应用详情；Manifest 增加 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，开机接收器补充 QUICKBOOT_POWERON、TIME_SET、TIMEZONE_CHANGED 以在开机/改时间后恢复提醒。
- **v1.5.3 提醒自定义分钟 + 示例测试提醒**：① 上课/考试提醒提前时间除快捷选项外新增「自定义分钟」输入框（上课 1-120 分钟、考试 1-600 分钟），输入有效数字即保存并重排；② 新增「测试提醒」区域：输入延迟秒数（0-3600，默认 5 秒，0 为立即）点击「发送示例提醒」，通过 `ReminderScheduler.scheduleTest` 用闹钟发出「测试提醒 · 这是一条示例提醒，通知功能正常」系统通知；若尚未授予通知权限会先申请，授权成功后自动发送测试提醒。
- **v1.5.2 去掉保研加权 + 上课/考试前提醒**：① 删除 `GpaScheme.BAOYAN`（保研加权），成绩与绩点计算方案只保留「教务单科绩点 / 全部课程 / 自定义」；② 参考 ClassIsland 预备提醒新增本地推送（`data/ReminderScheduler.kt` + `ReminderLogic`）：`SettingsData` 增加 `classReminderEnabled/classReminderMinutes`（5/10/15/20/30 分钟）与 `examReminderEnabled/examReminderMinutes`（15/30/60/120 分钟）；按当前学期课表（排除停课、按节次作息时间）和考试安排计算最近一次提醒，通过 `AlarmManager.setExactAndAllowWhileIdle`（无精确闹钟权限时回退 `setAndAllowWhileIdle`）触发 `ReminderReceiver` 发送高优先级系统通知（含课程/时间/地点/座位与剩余分钟数），随后自动安排下一次；应用启动、同步数据、修改课表/考试/设置、闹钟触发后都会重新安排，开机/应用更新由 `BootReceiver` 恢复；「我的 → 上课与考试提醒」提供开关与提前时间选择，开启时申请通知权限（Android 13+）。
- **v1.5.1 登录姓名/评价文案/首页精简/主题切换**：① 登录后通过 `xywccx/modules/xywccx/cxxsjbxx.do`（回退 `pyfacxepg/grpyfacx.do`）读取教务个人信息 `XM` 作为账号显示名（即教务右上角姓名），学号同步保存；扫码登录拿不到账号时用学号作为登录名；「同步全部」时也会刷新姓名；② 教材评价与教师评教按钮「批量评价（N）/批量评教（N）」改为「评价（N）」，确认弹窗与说明去掉“批量”字样；③ 首页日历右上角移除分享/导出 ICS 按钮；④ 新增主题设置 `SettingsData.themeMode`（system/light/dark），「我的 → 外观与通知」提供「跟随系统 / 浅色 / 深色」三个按钮点击切换，AppRoot 根据设置实时切换 `JluTheme` 的浅色/深色配色。
- **v1.5.0 配色与布局焕新、精简文本与同步反馈**：① 重做浅色/深色 Material3 配色（蓝绿主色 + 暖橙点缀、完整 surfaceContainer 层级、浅色白底卡片 / 深色墨蓝底、课程色板优化、状态栏与底部导航栏配色统一），全局卡片改为 18dp 圆角 + 细描边无阴影、统计块/标签/空状态间距收紧，设置页按钮改为等宽三列栅格布局；② 删除页面中的调试/演示/抓包说明与冗长技术文案（登录、通知、教务同步、学业完成、空闲教室、教材评价、教师评教、关于），关于页只保留版本号与简短声明；③ 同步反馈统一：`runSync`/`syncAll` 不再用 Snackbar 弹同步条数，成功仅记录「同步完成」（部分失败显示简短失败模块名），反馈文字只在「我的 → 教务同步」按钮下方显示一行（同时显示上次同步时间/正在同步），其它页面（学业完成、下学期规划、教材、教材评价）不再显示同步结果文本。
- **v1.4.11 教材界面调整**：教材查询移除「作者/教师」显示，教材评价待评/已评列表移除「授课教师」显示；教材查询新增「复制全部书名与 ISBN」按钮，一键复制全部教材的书名与 ISBN（每行「书名\tISBN」，无 ISBN 仅书名）。
- **v1.4.10 下学期规划过滤已满足类别**：新增 `AcademicLogic.dropSatisfiedElectives`，下学期规划中选修课（非必修）所属课组按培养方案计算「要求 − 已修 − 在修 = 0.0」的课程不再显示（必修课与找不到课组节点的课程保留），并在范围说明中提示过滤数量。
- **v1.4.9 修正个人培养方案请求上下文 + 学业完成/个人方案两项数据合并**：① 排查离线页面保存 URL 为 `https://iedu.jlu.edu.cn/jwapp/sys/xsfacx/*default/index.do?EMAP_LANG=zh#/ckgrpyfa`，`jwpubapp/modules/pyfa/kzcx.do`、`kzkccx.do` 是 xsfacx 应用内的公共模块，之前以 jwpubapp 自身入口加载 Referer/会话导致请求失败；现统一用 xsfacx 应用上下文调用（仅传 `PYFADM`），与浏览器抓包一致；② 同时获取并合并两项查询数据：学业完成课程（`xywccx/cxscfakzkc.do`，成绩/修读状态）+ 个人培养方案课程（`jwpubapp/pyfa/kzkccx.do`，`XDXQ` 学期 `2-2`/`1-2` 与 `XS` 学时等），`AcademicSync.mergeCourseRows` 按课程号+课组号（退化课程名）取字段并集，培养方案字段补全/覆盖学期学时，学业完成字段保留成绩状态；③ 课组树 `jwpubapp/pyfa/kzcx.do` 同样用 xsfacx 上下文获取 `ZSXDXF` 要求学分并与学业完成课组 `YQXF/WCXF` 合并。
- **v1.4.8 按个人培养方案页面真实接口获取学期/学时**：依据离线页面 `我的培养方案*.html` 及其 `jsmindFrame.js`/`jsmindSidebar.js`：① 课组树改为 POST `jwpubapp/modules/pyfa/kzcx.do`（仅传 `PYFADM`），读取 `ZSXDXF`（要求学分，缺失时回退 `YQXF/ZSYQXF`），并与 `xywccx/cxscfakz.do` 课组合并要求学分；② 课程明细改为 POST `jwpubapp/modules/pyfa/kzkccx.do`（仅传 `PYFADM`，分页兜底），读取 `XDXQ`（建议修读学期，如 `2-2`/`1-2` 或学期序号，多学期取第一个）、`XS`（总学时）；只有该接口没拿到含学期/学时的数据时才尝试其它候选；③ `parseTerm` 支持 `2-2,3-1` 多学期写法；要求学分解析改为取候选中的首个正值。
- **v1.4.7 培养方案学期「学年-学期」格式解析**：`AcademicSync.parseTerm` 新增 `X-Y` 格式（第一段学年序号、第二段学年内学期），如 `2-2` → 第4学期、`1-2` → 第2学期、`2-1` → 第3学期；兼容全角连字符、`第2-2学期` 等写法，解析后课程显示「第 N 学期」并参与下学期规划的学期过滤。
- **v1.4.6 修复课组要求学分变 0 + 接入个人培养方案独立页面数据**：① 课组改为「xsfacx/pyfacxepg/kzcx.do 课组树 + xywccx/cxscfakz.do 学业完成课组（YQXF/WCXF/SFTG）」按课组号（对不上时按课组名）合并（`AcademicSync.mergeGroupRows`），树的节点结构保留、要求学分/已修学分/通过标记从学业完成数据补回，修复上一版改用 kzcx 后要求全为 0.0 的问题；② 课程明细优先从个人培养方案独立页面（xsfacx `#/ckgrpyfa`，候选接口 `ckgrpyfa/kzkccx.do`、`ckgrpyfa/cxpyfakz.do`、`pyfacxepg/kzkccx.do`、`grpyfakccx.do`、`pyfakccx.do`、`cxfakc.do`，带 PYFADM 过滤与分页）获取，再以 `xywccx/cxscfakzkc.do`、`jwpubapp/pyfa/kzkccx.do` 兜底，按含学期/学时字段的行数择优；③ 学期解析增加字段名兜底（含 XQ/学期 字段）与学时解析兜底（含学时/XS 字段），课程学期与学时在个人培养方案接口返回后即可显示并用于下学期过滤。
- **v1.4.5 培养方案学期/学时字段补全**：对齐 SuperJLU `plan.py`/`endpoints.py`：① 学期解析 `AcademicSync.parseTerm` 支持 `JYXDXQ/JYXQ/ZZXQ/XDXQ/XNXQDM/XNXQ/KKXQ/KCXQ/XQMC` 及其 `_DISPLAY` 字段，值支持 `1`、`第1学期`、`第一学期`、`2024-2025-1`、`2024-2025学年第一学期`，并用学号第3、4位换算为入学以来学期序号；② 学时解析扩展 `XS/ZXS/KCXS/KCZXS/ZHXS/JXXS/SYXS/SLXS` 等及 `64/32` 形式取首个数值；③ 课组优先请求 `xsfacx/pyfacxepg/kzcx.do`（querySetting PYFADM）回退 `xywccx/cxscfakz.do`；④ 培养方案课程在多个来源/参数变体（`xywccx/cxscfakzkc.do` 多组参数、`xsfacx/pyfacxepg/kzkccx.do`、`jwpubapp/pyfa/kzkccx.do`，均带 PYFADM 过滤）中按「含学期/学时字段的行数」择优。
- **v1.4.4 教材固定评分项 + 下学期规划过滤**：① 教材评价指标固定为学校问卷 8 项（4 项 15 分 + 4 项 10 分，共 100 分，`TEXTBOOK_EVAL_ITEMS`），模板对话框逐项显示指标内容与分值，只能输入各项得分（自动截断到该项满分、显示合计），不允许增删项目；旧自由项数模板自动视为未设置；② 学业完成解析培养方案课程的建议修读学期（`JYXDXQ` 等 → `planTermIndex`）与学时（`XS/ZXS` → `hours`），并保存接口返回的学号（考试/成绩/学业完成行内 `XH`，学号第 3、4 位为入学年份后两位）；③ 下学期规划按「当前学期序号 + 1」过滤：仅保留培养方案标注为下学期开课与未标注学期的课程（其它学期课程滤除并提示数量），课程条目显示学分/学时/第 N 学期，选修课额外显示所属类别及该类别还差学分（培养方案课组缺口）；无法取得学号或当前学期时不过滤并提示先同步考试/学业完成。
- **v1.4.3 教师评教 + 评教模板改造**：① 教师评教新增内嵌教务「教学评价」WebView（`emaphome/appShow.do?id=cd6212685e454a899d6c0b8dec288897`，同步 CookieManager 登录态，桌面 UA）：可手动进入某位教师的评价问卷，点「检测评价项」读取页面指标数量与每项满分，再点「按模板填写并提交」按自定义成绩逐项填分数、填评语、点提交并自动确认弹窗（参考 `Islatri/jlu-jxpg-250609` 的选择器与 React 输入事件处理，提交后不可修改）；② 教材评价与教师评教均移除「全项最高评价 / 全项合格」快捷模板，只保留「自定义模板」，点击后弹出对话框逐项输入每个评价成绩（不能留空，可增减评价项；教师评教另可填评语），模板持久化到本地。
- **v1.4.2 教材同步**：新增 jcgl（教材管理）应用同步（`JwNativeClient.fetchTextbooks/fetchTextbookEvalTasks` + `data/TextbookSync.kt`）：① `modules/jcfycx/cxdqjcxnxq.do` 取当前教材学年学期；② `modules/jcfycx/xsjcfycx.do`（`querySetting` 按 `XNXQDM` 过滤、分页，多种参数兜底）拉取教材清单，兼容 `KCM/KCH/SM/JCBH/ISBN/XJYJCTXZ_DISPLAY/ZZ` 等字段并解析课程名、教材名、ISBN、选用教材性质、作者/教师、出版机构；③ `modules/jcpj/cxjcpjmrxnxqcs.do` 取评价学期配置，`modules/xsjcpj/scxsjcpjbg.do` 拉取学生教材评价任务（`JCPJWID/KCM/SM/ISBN/SKJS/ZT`，`ZT=1` 记为已评价）。教材查询页与教材评价页均新增「从教务同步」按钮，「我的-教务同步」新增「教材」并纳入「同步全部」。
- **v1.4.1 空闲教室查询优化**：进入页面不再默认填今天、不自动查询；日期改为 Android 原生 `DatePickerDialog` 选择（初始为空），未选日期时「查询空闲教室」按钮禁用；只有选了日期并点击查询才调用 `queryClassroom()`/教务 `kxjas` 接口；移除「最少座位」输入与座位数过滤条件。
- **v1.4.0 学业完成交互优化**：① 培养方案课组树改为可折叠层级，默认收起，点击条目展开/收起子课组（标题显示子项数、`▸/▾` 指示）；② 下学期规划的修读建议与待修课程不再显示课组代码（如 `2681f9154dd…`），改为仅在有开课学期时显示「开课学期：2025-2026学年第1学期」；学业完成接口解析补齐 `KKXN+KKXQ` 组合学期的格式化。
- **v1.3.9 考试淡色 + 学业完成同步**：① 考试结束后与已完成课程一样显示为淡色背景+描边（未结束考试仍实色）；② 新增学业完成同步（`JwNativeClient.fetchAcademic` + `data/AcademicSync.kt`，对齐 SuperJLU `meta.fetch_completion`/`plan.py`）：依次请求 `xywccx/modules/xywccx/cxxsscfa.do`（总览）、`xsfacx/modules/pyfacxepg/grpyfacx.do`（培养方案信息兜底）、`xywccx/modules/xywccx/cxscfakz.do`（课组）、`xywccx/modules/xywccx/cxscfakzkc.do`（课组课程，分页+`querySetting` 兜底，另以 `jwpubapp/modules/pyfa/kzkccx.do` 兜底）；按课组 `KZH/FKZH` 建树并汇总必修/限选/任选、已完成/未通过/修读中/未修，结合本学期课表把未列入方案的课补为修读中；学业完成页「从教务同步」按钮、「我的-教务同步」新增「学业完成」按钮，并纳入「同步全部」。
- **v1.3.8 周历时间轴/红线修复 + 课表手动编辑**：① 时间轴固定顶 08:00、底 21:30（第 12 节结束），中间只保留本周课程与考试的起止时刻作为分段；② 去掉无意义的红色当前时间竖线（此前无考试时也会在当天列出现空红线）；③ 点击课程弹出「编辑课程」：可修改课程名、默认教师、课程备注，并逐时间段编辑周次、星期、起止节（1-12）、地点、该时段教师、时段备注，可「＋ 新增时间段」或删除某个时间段；编辑教务同步课程会保存为自定义副本并隐藏原同步条目（`hiddenCourseIds`），之后再次同步课表不会覆盖/重复；删除同步课程同样不再被下次同步加回；ICS 导出写入课程与时段备注。
- **v1.3.7 周历时间轴改为按课程/考试起止时间划分**：不再固定 08:00–22:00 每小时画线；取本周所有课程与考试的起止时刻去重排序作为时间轴分段点，左栏只显示这些时刻，横线只画在这些边界处，高度仍按真实时长等比例（40dp/小时）缩放，整体按当周首末事件自动裁短；当前时间线仅落在时间轴范围内时显示；本周无事件时显示空状态文案。
- **v1.3.6 考试同步修复 + 课表调停课合并**：① 考试两个接口的参数之前写反了（对齐 SuperJLU `jwxt.fetch_exams`）：`WdksapController/cxxsksap.do` 需 `requestParamStr={"XNXQDM":…,"*order":"-KSRQ,-KSSJMS"}`，`modules/wdksap/wdksap.do` 需平铺 `XNXQDM`、`*order`；② 新增 `data/ScheduleAdjust.kt`，同步课表时额外请求 `wdkb/modules/xskcb/xsdkkc.do` 合并调课/停课/补课/换教室：从原安排扣除被调周次，按调整后时间/教室/教师补新条目；停课保留灰色删除线条目；日历块与今日列表显示「停课」灰显与调整说明，详情弹窗展示「调整」来源，ICS 导出跳过停课条目并写入调整说明。
- 学业完成树、教材评价表单、教师评教页面尚未接入真实接口：当前使用本地任务/数据演示完整交互，后续按相同方式抓包接入。通知抓取为真实网络请求（Jsoup 解析官网列表）。

## 安全与隐私

- 账号密码仅保存在本机 Keystore 加密后的 `SharedPreferences`；`allowBackup=false` 且 `data_extraction_rules.xml` 排除全部本地数据。
- 无第三方统计/广告 SDK；除 `*.jlu.edu.cn` 与用户主动打开的外部链接外不发起请求。
- 评教批量仅套用用户选定模板并在提交前二次确认，不随机打分；评教提交后不可修改。

## 参考项目与许可

- JLU_schedule（GPL-3.0）：接口经验（YPSJDD、隐藏 WebView 捕获成绩）与功能对标，未直接复制代码。
- SuperJLU-atlas（MIT）：功能设计参考（登录/绩点方案/学业/空教室/通知/小组件）。
- jlu-jxpg-250609（MIT）：评教页面 React/AntD 自动化经验。