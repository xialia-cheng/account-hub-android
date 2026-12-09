# AGENT.md — Android 账号中枢（Account Hub）协作与交接指南

本文档面向后续接手本仓库的 AI Agent 与开发者，提供工程约定、模块地图、核心契约、安全红线及验证命令。

## 1. 工程概览与环境要求

- **模块结构**：单应用模块 `:app`，包名 `com.accounthub.app`，版本 `0.1.0`
- **SDK / 工具链**：`minSdk = 26`，`compileSdk = 35`，`targetSdk = 35`，JVM Target 17（JDK 17+，Gradle 8.13）
- **UI 技术栈**：Jetpack Compose（`compose-bom:2025.08.00`）+ Material 3 Expressive（`androidx.compose.material3:material3:1.4.0-alpha18`，启用 `MaterialExpressiveTheme`、`MotionScheme.expressive()`、`LinearWavyProgressIndicator`、`LoadingIndicator`）
- **数据与网络**：Room v2（`AutoMigration(from = 1, to = 2)`，schema 位于 `app/schemas/`）、DataStore Preferences、OkHttp、Ktor CIO（本地回环反代网关）、JavaMail（TLS IMAP/SMTP）、AppAuth（OAuth 2.0 PKCE）

### 常用验证命令（每次提交前必须全绿）

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:ktlintCheck
```

连接 Android 模拟器或真机时额外执行：

```bash
./gradlew :app:connectedDebugAndroidTest
```

调试 APK 输出路径：`app/build/outputs/apk/debug/app-debug.apk`

---

## 2. 源码目录地图（`app/src/main/java/com/accounthub/app/`）

| 路径 | 职责 |
| :--- | :--- |
| `AccountHubApplication.kt` | 单例依赖装配（Room + `KeystoreCredentialCipher`、DataStore、75 项平台预设、查额服务、Ktor 反代、OAuth、Mail） |
| `data/local/AppDatabase.kt` | Room v2 数据库定义（`accounts`、`request_logs`），含 v1→v2 自动迁移 |
| `data/local/CredentialCipher.kt` | Android Keystore AES-256-GCM 透明加解密（`enc:v1:` 前缀，向后兼容旧明文读取）及局部凭证合并 `mergeCredentials` |
| `data/repository/AccountRepository.kt` | 唯一持久化入口；负责加密保存、局部凭证合并、CAS 刷新凭证、额度更新与请求元数据日志 |
| `data/preset/PresetLoader.kt` | 解析 `assets/providers.json`（75 项平台预设）与 `assets/quota_benchmarks.json` |
| `domain/model/Account.kt` / `CustomBillingProbe.kt` | 核心领域模型（账号、凭证、额度窗口、路由协议、自定义 JSON Pointer 查额校验） |
| `domain/adapter/` | `QuotaProbeAdapter`（多平台查额 + 只读协议/模型探测）、`MailAdapter`（IMAP/SMTP/QUOTA）、`AuthAdapter`（AppAuth PKCE）、`TotpGenerator`（RFC 6238） |
| `domain/estimator/` | `QuotaService`、`ResetDetector`（三重重置检测）、`TokenRunwayEstimator`、`ModelsDevCatalog` |
| `domain/export/ConfigExporter.kt` | 导出 WorkBuddy / CodeBuddy / OpenCode / Claude Code 配置（仅引用 `POCKET_RELAY_TOKEN` 环境变量） |
| `domain/channel/` | 订阅通道（CLIProxyAPI 反代）7 个：`Channel.kt`（每通道私有 OAuth 参数 / 上游端点 / 官方客户端指纹）、`ChannelAuth.kt`（PKCE 回环、设备码、PKCE 轮询、token 续期）、`ChannelUpstream.kt`（按通道重写请求体与身份头、SSE 解码）、`ChannelSignIn.kt`（登录进行态）、`DeviceIdentity.kt`（PKCE 与稳定设备指纹派生）、`QoderCosy.kt`（Qoder 私有 COSY 签名） |
| `gateway/` | `RelayServer`（127.0.0.1 本地反代）、`RelayForegroundService`（前台通知保活）、`AccountScheduler`（并发槽位 + Fast-Path 粘性调度）、`ProtocolTranslator` / `StreamTranslation` / `ResponsesStreamTranslation` / `GeminiTranslation` |
| `ui/MainActivity.kt` / `ui/AccountHubApp.kt` | Compose 入口、edge-to-edge、四页切换、OAuth Activity Result、SAF 导出文件、Snackbar 反馈 |
| `ui/AccountHubViewModel.kt` | 统一 UI 状态 `AccountHubUiState`（含 `accounts` / `allAccounts` / `credentialPresence` / `probeErrors` / `clockNowMs`）与全部业务操作 |
| `ui/theme/AccountHubTheme.kt` | M3e 主题、Android 12+ 动态配色、三档字号/密度（`SMALL` / `DEFAULT` / `LARGE`）、`tabularNumbers` (`tnum`) |
| `ui/components/` | `NavigationChrome.kt`（左上角下拉导航 + 搜索 + M3e 加载条）、`ProviderVisuals.kt`（官方矢量图标与品牌徽章）、`Formatting.kt` |
| `ui/screens/` | `AccountsScreen.kt`、`AccountEditorSheet.kt`、`ChannelSignInSection.kt`（通道共用登录区）、`ManualQuotaAndTotpDialogs.kt`、`InboxScreen.kt`、`RelayScreen.kt`、`SettingsScreen.kt` |

---

## 3. 架构约定与安全红线（严禁破坏）

1. **凭证隔离与加密**：
   - `AccountHubUiState` 严禁包含任何明文凭证；仅通过 `credentialPresence: Map<String, Boolean>` 告知界面是否已配置凭证。
   - `RoomAccountRepository` 使用 `KeystoreCredentialCipher` 对 `credentialsJson` 进行 AES-256-GCM 加密；编辑账号时若只填部分凭证字段，`mergeCredentials` 会保留未修改的既有字段。
   - 导出模板永远只引用 `POCKET_RELAY_TOKEN` 环境变量，不写入明文令牌。
2. **低风控与协议边界**：
   - Gmail 默认采用「应用专用密码 + IMAP/SMTP（免 Google Cloud）」，OAuth 2.0 作为可选切换项（回调 `com.accounthub.app:/oauth2redirect`）。
   - 无公开 API 的网页端会员走手动台账 + TOTP，**禁止**跨端 Cookie 导出注入或后台静默抓包。
   - 反代 `requestType` 默认 `"standard"`（防止 4× 计费）；流式首帧写出后锁定连接不可切号；按真实上游模型 ID 记账。
   - **订阅通道**（`domain/channel/`，7 个：Codex / Copilot / Kimi Code / Grok / WorkBuddy / TRAE / Qoder）走官方客户端那套私有 OAuth 与身份头。通道 token 存在 `Credentials.channelAccessToken` 等独立字段，**不得**与 `apiKey` 互相覆盖；通道账号的 `Credentials` 里不填 API Key。
3. **Pocket Relay 本地安全**：
   - 默认关闭，启动后仅绑定 `127.0.0.1`（默认端口 `18765`），同时拉起 `RelayForegroundService`（`dataSync` 类型）防止后台冻结。
   - 上游请求强制 HTTPS 且禁用重定向；可通过反代页「本地自检」实测 `GET /health` 与携带本地令牌的 `GET /v1/models`。
4. **代码风格与测试**：
   - 遵循 `.editorconfig` 的 ktlint 规则（4 空格缩进，Composable 命名规则已放行）。
   - 修改 `AppDatabase` 表结构时必须递增版本号、提供 `AutoMigration`/Migration 并保留 `app/schemas/` 导出文件，确保 `BillingMigrationTest` 通过。

---

## 4. 待实机 / 真账号联调验收项

当前 JVM 单元测试、Android Lint、ktlint 及 Debug APK 构建均已自动化通过。以下场景需在 Android 真机/模拟器中配合真实账号完成最终验收：

- [ ] **持久化与加密升级**：真机运行 `connectedDebugAndroidTest`（含 `BillingMigrationTest` v1→v2 迁移与 `AndroidRuntimeTest`）；重启应用验证主题、字号、分组、局部编辑凭证与 Keystore 密文读取。
- [ ] **真实查额与自定义查额**：使用真实 API Key 验证 DeepSeek / NanoGPT / SiliconFlow / One API / LiteLLM / Custom JSON Pointer 返回的余额、币种、额度窗口与 `routeEvidence` 确认写入。
- [ ] **邮件收发与 OAuth**：使用两个测试邮箱验证游标隔离、增量刷新、全量重同步、IMAP `QUOTA` 容量、SMTP 发信与 OAuth 回调刷新。
- [ ] **外部客户端联调**：开启 Pocket Relay（含前台保活），使用「本地自检」通过后，通过「保存文件」导出配置至 WorkBuddy / CodeBuddy / OpenCode / Claude Code 验证普通响应与流式输出。
- [ ] **订阅通道登录与反代**：逐个登录 7 个通道，确认登录后自动连通性检查通过；再经 Pocket Relay 用 `CHAT` / `RESPONSES` 协议各打一次流式与非流式请求。已验证的是登录端点连通性（Kimi / Copilot / Grok 设备码 200，Qoder 轮询 404=未授权，Codex 授权页 200），token 换回后的上游调用仍需真账号验收。
