# Android 账号中枢开发交接

## 工程

单 Gradle 应用模块，包名 `com.accounthub.app`。Room 导出的 schema 纳入版本管理。依赖版本在 Version Catalog 中维护。GitHub Actions 执行构建、JVM 测试、Android Lint 与 ktlint。

| 层 | 入口 | 职责 |
| --- | --- | --- |
| 数据 | `AccountRepository` | 账号、凭证、额度、请求元数据的唯一持久化入口 |
| 额度 | `QuotaService` | 官方查额、已知周期的本地推进、按真实模型统计使用量 |
| 邮件与授权 | `AuthAdapter`、`MailAdapter` | Custom Tabs + OAuth PKCE、按账户单飞刷新、TLS IMAP/SMTP |
| 网关 | `RelayServer`、`AccountScheduler`、`ProtocolTranslator` | 本地鉴权、池与并发调度、协议直通和转换 |
| 界面 | `AccountHubViewModel.state`、`MainActivity` | 状态契约与启动占位 |

## Gemini 界面接入

首页用既有 `AccountHubViewModel` 替换占位视图。读取 `state` 与 `logs`，平台、等级与额度字段均采用模型中的类型，避免从界面文案反推状态。Compose 接入后使用生命周期感知的 Flow 收集。调用 `newAccount(preset, title)` 创建表单初始值，通过 `save(account, credentials)` 保存，编辑元数据时可省略凭证参数。应用 UI 的状态对象不包含凭证。

| 界面 | 接口和行为 |
| --- | --- |
| 账号池 | `accounts` 为筛选后列表。调用 `setCategory`、`setProvider`、`setSearch` 和 `setGrouping`。多账号平台快捷筛选取 `availableProviders`。 |
| 测活 | 调用 `probe(id)` 查额。自动类型默认附带模型与协议探测，其他类型可传 `discoverModels = true`。读 `probingAccountId`、`quotaResults` 和 `message`。用 `quotaResults[id].routeEvidence` 展示探测结果，用户确认后再保存 `upstreamRoutes`。 |
| 自定义查额与余额 | 保存 `BillingProbe.CUSTOM` 及 `customBillingProbe` 后调用同一探针。余额估算通过 `estimateBalanceTokens(id, provider, model, outputShare)` 按需读取公开费率。 |
| 邮件 | 调用 `inbox(id, cursor)` 增量加载邮件标题。UIDVALIDITY 变化时自动重取有界最近列表。由收件箱在进入前台或手工刷新时调用。独立的 `MailAdapter` 提供容量与发送接口。 |
| OAuth | 用 Activity Result API 启动 `authorizationIntent(id, config)` 返回的 Intent。成功时向 `finishAuthorization(id, intent)` 交还结果，取消时调用 `cancelAuthorization(id)`。自带客户端配置的 OAuth 发行方需允许 `com.accounthub.app:/oauth2redirect`。 |
| 反代 | 调用 `setRelay(active, port)`，读取 `runningRelayPort`。用户发起复制令牌时才调用 `relayToken()`。 |
| 设置 | 调用 `setFontScale`、`setTheme`。字号枚举为 SMALL、DEFAULT、LARGE，主题为 SYSTEM、LIGHT、DARK。 |

M3/M3e 采用设计资料《01 Google设计技能与m3e视觉规范.md》。账号池、收件箱、网关与设置的页面、视觉和动效由 UI 负责方实现。

## Pocket Relay

- 监听 `127.0.0.1`，默认端口 18765。生成接口以 `Authorization: Bearer`、`x-api-key` 或 `x-goog-api-key` 携带本地网关令牌。上游 API Key 固定随所选账号发给配置中的 HTTPS 上游，重定向关闭。
- `x-relay-pool` 默认 `default`。`session_id` 按池、协议和模型做有界粘性调度，优先保留原生路由。账号耗尽并发时立即切换至有空位账号。
- `enabledRoutes` 是账号接受的入站协议。可单独填 `upstreamRoutes` 声明账号的原生上游协议，留空时使用入站集合。配置了模型别名的账号只接收该映射中的模型。日志以映射后的真实模型 ID 和上游使用量记账。
- 首帧写出前允许按配置切换账号。拒绝、限流及短暂故障进入有界冷却，流式首帧写出后，同一连接发送后续数据或结束。携带 `previous_response_id` 或 `conversation` 的 Responses 请求要求已绑定同一 `session_id`，遇到账号不可用时返回错误。
- 支持 `GET /health`、`GET /v1/models`、`POST /v1/chat/completions`、`POST /v1/responses`、`POST /v1/messages` 及 `POST /v1beta/models/{model}:generateContent` / `:streamGenerateContent`。网关在应用进程存活期间运行。

| 协议对 | 正常响应 | 流式 |
| --- | --- | --- |
| Chat / Responses / Messages / Gemini 各自直通 | 支持 | 支持事件直通 |
| Chat ↔ Messages | 基本文本、函数工具、非签名思考内容 | 支持文本、思考内容与函数参数分片聚合 |
| Chat ↔ Responses | 文本、developer 角色和基础函数工具 | 文本、拒答内容、完整函数调用和结算用量双向转换 |
| Chat ↔ Gemini | 基本文本及普通系统指令 | 支持文本及非签名思考文本 |
| Messages ↔ Gemini | 使用两端原生路由 | 使用两端原生路由 |

签名思考历史、服务器端会话状态、平台专有工具及无法无损表示的多模态内容，应选择对应原生端点。原生 SSE 透传协议定义的事件。首帧、工具分片及两套输出事件通过本地测试夹具验证。Responses 有状态续写使用原生路由。跨协议的 Responses 流会在函数参数完整后才发出工具调用，Chat 侧按请求选择是否接收独立用量事件。原始事件约定参见 [OpenAI 流式响应](https://developers.openai.com/api/docs/guides/streaming-responses)、[Claude 思考签名](https://platform.claude.com/cookbook/extended-thinking-extended-thinking-with-tool-use)。

## 导出

`ConfigExporter` 输出 WorkBuddy 数组模板、CodeBuddy 对象模板、OpenCode v1 JSONC 和 Claude Code shell 环境变量。导出的配置引用 `POCKET_RELAY_TOKEN`，实际令牌由用户在客户端填入。WorkBuddy 的消费端版本仍需实机核对，官方当前桌面路径为 `~/.workbuddy-ai/models.json`。参考 [WorkBuddy 文档](https://www.workbuddy.ai/docs/zh/workbuddy/From-Beginner-to-Expert-Guide/Function-Description/Model-Configuration)、[CodeBuddy 模型配置](https://www.codebuddy.cn/docs/ide/Features/models)、[OpenCode 迁移说明](https://opencode.ai/docs/migrate-v1/)。
