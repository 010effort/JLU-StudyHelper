# StudyHelper（JLU StudyHelper Android）

面向吉林大学本科生的本地优先 Android 课程表与学业助手。Kotlin + Jetpack Compose，无自建服务器、无广告、无统计 SDK。

## 已实现功能

| 模块 | 内容 |
|---|---|
| 登录 | 账号密码 + 图形验证码 + 微信验证码二次认证；或者扫码登录内嵌学校 CAS 页面，网站登录成功后自动跳转回教务并同步 Cookie；加密保存账号密码；Cookie 持久化并按过期时间自动过滤 |
| 日历 | 周历按真实时间比例排布课程与当周考试；已完成课程显示为浅色背景、未开始课程与考试完全染色，；节次时间按吉林大学教学作息时间表|
| 学业 | 成绩与绩点：加权平均、算术平均、趋势、课程计入开关；学业完成：进度、培养方案、待修课程；下学期可选修读课程 |
| 校园 | 空闲教室筛选；教材查询；学生教材评价；教师评教 |
| 通知 | 抓取本科生院、吉大主站、党委学生工作部、软件学院，OA校内通知；分类筛选、未读、置顶、订阅关键词命中、本地搜索、正文隔离渲染 |
| 我的 | 账号/退出、教务同步、第 1 周周一设置、显示开关、JSON 备份导出/导入 |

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
