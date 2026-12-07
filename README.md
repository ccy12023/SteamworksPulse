# SteamPulse (Android)

> A local-first Android companion monitor for Steamworks indie developers — real-time sales & refund alerts, Financial Web API reports, wishlists, CCU, reviews, community discussions, milestones, daily digest, and Home Screen widget without any backend server.

专为 Steam 独立游戏开发者打造的 **纯本地运行 Android 实时监控助手**：无需自建服务器、无订阅收费，在手机上实时跟踪今日销量与退款、官方财务报表、愿望单变化、同时在线人数（CCU）、玩家评测与社区讨论，并在数据变化时使用系统通知即时提醒。

---

## 核心功能

- **多游戏管理（Multi-AppID）**：支持同时添加并切换监控多个游戏（如本体 + Demo / Playtest）。
- **双源销量同步**：
  - **Steamworks 后台登录态监控（近实时）**：内置安全 WebView 登录 `partner.steampowered.com`，同步当日（Pacific Time）总销量、退款数、净销量、毛收入与生涯毛收入（Lifetime Gross），新增销量/退款立即推送通知。
  - **官方 Financial Web API（历史与愿望单）**：支持配置仅含财务只读权限的 Financial Web API Key，拉取历史每日净销量、净收入（含 USD → CNY 汇率与 Steam 分成后预估到手金额）、地区分布及每日愿望单增减、转化、平台来源（Windows / macOS / Linux）。
- **商店公开指标与社区监控**：
  - 实时在线人数（CCU）与峰值突破 / 突增提醒。
  - 玩家评测监控：好评/差评筛选、评测编辑与态度反转检测（`timestamp_updated` + `votedUp` 翻转提醒）、**点击单条评测一键翻译为中文**。
  - **Steam 社区讨论区监控**：抓取 `.forum_topic` 帖子与回复数，发现新帖或玩家新回复时即时推送通知。
  - **商店现价与折扣倒计时横幅**：展示当前区服价格、折扣比例与促销截止倒计时。
- **里程碑与每日定时战报**：
  - 支持自定义销量 / 预估到手金额 / 评测数里程碑目标，在总览页显示进度条并在达成时发送通知。
  - 支持配置每日定时战报时间（默认 `22:00`），通过 `AlarmManager` 定时推送当日战报汇总。
- **桌面小组件与数据导出分享**：
  - 提供桌面小组件（`SteamPulseWidgetProvider`），直观查看今日销量、累计收入、CCU 与 7 日愿望单，点击可直接触发刷新。
  - 支持导出带 **UTF-8 BOM** 的销量 CSV 与愿望单 CSV（Excel 直接打开无乱码），以及生成 **1080×1350** 开发者战报 PNG 长图并通过系统分享菜单发送。
- **后台保活架构（适配国产 ROM）**：结合前台服务（`SteamMonitorService`）、精确闹钟唤醒（`AlarmManager`）、`WorkManager` 周期兜底、开机自启（`BootReceiver`）及唤醒锁保护。

---

## 隐私与安全设计

- **100% 本地运行（Zero Backend）**：所有网络请求直接由设备发起至官方 Steam / Steamworks 接口，不存在任何第三方中转服务器。
- **硬件级本地加密**：Financial Web API Key 与 Steamworks 会话 Cookie 均通过 `AndroidKeyStore` 生成的 **AES-256-GCM** 密钥加密后存入私有 `SharedPreferences`（`MODE_PRIVATE`）。
- **禁止系统备份敏感凭据**：清单已配置 `android:allowBackup="false"`，且在 `backup_rules.xml` / `data_extraction_rules.xml` 中明确排除 `steampulse_state_prefs.xml`。
- **严格域校验**：
  - `SeededCookieJar` 仅向通过 `HTTPS` 访问官方 `steampowered.com` / `steamgames.com` 及其子域名的请求附带会话 Cookie，防止伪造域名后缀窃取凭据。
  - 内置后台 `WebView` 禁用 `file://` 与 `content://` 访问，仅允许在页内加载官方 Valve/Steam HTTPS 域名，外部链接交由系统浏览器打开。
  - `SteamFinancialApi` 使用 `OkHttp.HttpUrl.Builder` 构造参数，并对异常信息自动脱敏隐藏 API Key。

---

## 快速配置指南

1. **添加游戏 AppID**：打开「设置」→「多游戏监控管理」，输入你的 Steam AppID 并点「自动获取游戏名」（未公开商店页的游戏可手动填写名称），点击「添加并切换」。
2. **同步 Steamworks 后台登录态（用于今日实时销量与退款）**：
   - 进入底部「后台」标签页，使用 Steam 手机令牌扫码或账号登录 `partner.steampowered.com`。
   - 打开游戏的销量详情页后，点击右上角绿色按钮「同步登录态」。
3. **配置 Financial Web API Key（可选，用于历史销量、愿望单与地区明细）**：
   - 在 Steamworks 网页后台 → **管理组 (Manage Groups)** 创建一个仅启用 **Financial API** 权限的组并生成 Key。
   - 在 App「设置」→「官方 Financial Web API」中填入 Key 并点击「测试连接并保存」。
4. **开启后台保活与通知权限（重要）**：
   - 在「总览」页开启监控开关并授予通知权限（Android 13+）。
   - 在「设置」页面点击快捷入口，放行 **忽略电池优化 / 后台高耗电** 与 **精确闹钟（Alarm）** 权限；ColorOS / MIUI / HyperOS / HarmonyOS 等系统建议在系统设置中开启「自启动」并在多任务卡片锁定本应用。

---

## 构建与测试

环境要求：**JDK 17**、**Android SDK (compileSdk 36 / minSdk 26)**。

```bash
# 运行全部本地单元测试
./gradlew testDebugUnitTest --no-daemon

# 构建 Debug APK
./gradlew assembleDebug --no-daemon

# 构建启用 R8 混淆与资源压缩的 Release APK
./gradlew assembleRelease --no-daemon
```

---

## 技术栈与目录结构

- **语言与 UI**：Kotlin · Jetpack Compose · Material 3 · Gradle Version Catalog
- **后台与组件**：Foreground Service · AlarmManager · WorkManager · AppWidget (`RemoteViews`)
- **网络与解析**：OkHttp 4 · Jsoup · kotlinx.serialization · WebView
- **安全与导出**：Android Keystore (AES/GCM/NoPadding) · `FileProvider` · Android Canvas PNG 渲染

```text
app/src/main/kotlin/com/steampulse/monitor/
├── data/
│   ├── model/         # 数据模型与监控状态 (Models.kt)
│   ├── network/       # Steam 公开接口、Financial API、Steamworks 页面/社区解析
│   └── storage/       # Android Keystore AES-GCM 加密与状态迁移持久化
├── domain/            # 增量变化检测 (DeltaDetector) 与轮询调度 (PollCoordinator)
├── service/           # 前台监控服务、精确闹钟接收器、WorkManager、通知渠道管理
├── ui/
│   ├── screens/       # 总览、历史报表、社区评测与讨论、后台 WebView、设置
│   └── theme/         # Steam 风格深色主题
├── util/              # CSV 导出 (ExportHelper) 与战报长图绘制 (ReportCardRenderer)
└── widget/            # 桌面小组件 (SteamPulseWidgetProvider)
```

---

## 免责声明

- 本项目为独立开源工具，与 Valve Corporation / Steam 无任何官方隶属或合作关系。
- Steamworks 网页后台的实时当日销量依赖官方页面 HTML/CSV 结构解析，若 Valve 后续改版页面结构，可能需要同步更新 `SteamPortalParser`。
- 社区评测页面中的「一键翻译为中文」功能仅在用户主动点击时调用公开的网页翻译接口，请勿输入或翻译包含敏感隐私的内容。
- 开源协议：[MIT License](LICENSE)
