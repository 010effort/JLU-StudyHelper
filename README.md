# StudyHelper（JLU StudyHelper Android）

面向吉林大学本科生的本地优先 Android 课程表与学业助手。Kotlin + Jetpack Compose，无自建服务器、无广告、无统计 SDK。

## 已实现功能

| 模块 | 内容 |
|---|---|
| 登录 | 账号密码 + 图形验证码 + 微信验证码；扫码登录（学校 CAS 二维码）；加密保存账号密码；Cookie 持久化与过期过滤 |
| 日历 | 周历按真实时间比例展示课程、考试与自定义日程；已完成/进行中/未开始状态着色；桌面小组件（今日课表、周课表）；节次时间按吉林大学教学作息时间表 |
| 学业 | 成绩与绩点本地分析；学业完成与培养方案；待修课程；下学期规划 |
| 校园 | 空闲教室查询；教材查询；学生教材评价；教师评教 |
| 网页 | 图书馆座位预约；智慧学工；体育场馆预约；校园卡管理 |
| 通知 | 教务通知、OA 校内通知、当前学院官网通知；分类筛选、未读、置顶、关键词订阅、本地与历史搜索 |
| 我的 | 学生基本信息；教务同步；深色/浅色与主题色；上课/考试提醒（悬浮窗/系统通知）；JSON 备份导出/导入 |

## 构建

环境：JDK 17、Android SDK Platform 36、Build-Tools 36.0.0、Gradle 8.14.3。

```powershell
# 使用 Gradle wrapper（推荐）或本机 gradle
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
```

`local.properties` 中 `sdk.dir` 指向本机 Android SDK。

## 安全与隐私

- 账号密码仅保存在本机 Keystore 加密后的 `SharedPreferences`；`allowBackup=false` 且 `data_extraction_rules.xml` 排除全部本地数据。

## 参考项目与许可

- JLU_schedule（GPL-3.0）：接口经验（YPSJDD、隐藏 WebView 捕获成绩）与功能对标，未直接复制代码。
- jlu-jxpg-250609（MIT）：评教页面 React/AntD 自动化经验。