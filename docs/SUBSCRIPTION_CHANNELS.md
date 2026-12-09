# 订阅通道（CLIProxyAPI 反代）

「订阅通道」指**用户买的是订阅、官方只给自家客户端用、不发公开 API Key** 的平台。App 复用官方客户端自己的私有 OAuth 换取 token，并在请求时带上官方客户端的标识头，让上游把请求认成官方客户端发出。

> 目前覆盖 7 个通道：Codex、GitHub Copilot、Kimi Code、Grok、WorkBuddy、TRAE、Qoder。
> Claude 与 Google 家按项目约定**不在**通道内（仍走原有 API Key / 手动台账路径）。

## 代码位置

| 文件 | 职责 |
| --- | --- |
| `domain/channel/Channel.kt` | 每个通道的 `presetId`、原生协议、私有 OAuth 参数、上游端点、官方客户端指纹、额度窗口 |
| `domain/channel/ChannelAuth.kt` | 四种登录流程的实现与 token 续期 |
| `domain/channel/ChannelUpstream.kt` | 按通道重写请求体、拼身份头、解码特殊 SSE 格式、探活 |
| `domain/channel/ChannelSignIn.kt` | 登录进行态（`Idle` / `AwaitingCode` / `AwaitingDevice` / `AwaitingPoll` / `AwaitingToken` / `Done` / `Failed`） |
| `domain/channel/DeviceIdentity.kt` | PKCE 的 verifier / challenge / state，以及稳定设备指纹派生 |
| `domain/channel/QoderCosy.kt` | Qoder 私有 COSY 签名与请求头 |
| `ui/screens/ChannelSignInSection.kt` | 7 个通道共用的登录界面 |

新增一个通道时只需在 `Channel` 枚举里加一项，界面与网关自动接上。

## 四种登录流程

| 流程 | 适用通道 | 用户要做的事 |
| --- | --- | --- |
| `PkceLoopback` | Codex | 点开授权页登录，浏览器跳转到打不开的 `localhost` 页，把地址栏整条地址粘回来 |
| `DeviceCode` | Kimi Code、Copilot、Grok | 点开授权页输入显示的 user_code，App 自己轮询 |
| `PkcePoll` | Qoder | 点开授权页登录，回来自动拿到登录态（也留了手动粘 token） |
| `ManualToken` | WorkBuddy、TRAE | 从官方客户端取出 token 粘贴进来 |

`ManualToken` 通道的 token 无法自动续期，过期只能重新粘。

Copilot 拿到的 GitHub token 本身长期有效，但上游只认再用它换出来的短期 Copilot 会话 token，因此 `ChannelAuth.exchangeCopilotSession` 会做第二次换取，并把 GitHub token 存为 `channelRefreshToken` 用于续期。

## 请求形态

`ChannelUpstream.request()` 会：

1. 按通道选路径（`upstream.usesResponsesApi` 为真走 `responsePath`，否则按区域选 `chatPath`）。
2. 按通道重写请求体（TRAE 要 `model_name` 且 content 必须是 `[{"type":"text","text":...}]`；WorkBuddy 要 `stop` 数组、不能带 `stream_options`、不能有空文本段；Qoder 要 `qoder_encode` 后再签名）。
3. 拼官方客户端身份头：UA、专属头、设备派生头、`Origin` / `Referer`，以及非 Bearer 的认证方案（TRAE 用 `Cloud-IDE-JWT`，且同一 token 还要复写到 `x-ide-token`）。
4. 响应若是特殊 SSE 信封（TRAE 的 `metadata`/`output`/`done`，Qoder 的 `{"headers":{},"body":"<内层 JSON>","statusCodeValue":200}`），交给 `ChannelStreamDecoder` 拆成标准帧。

## 凭据存储

通道 token 存在 `Credentials` 的四个独立字段，**不与 `apiKey` 混放**：

- `channelAccessToken` — 官方客户端 OAuth 换来的 access token
- `channelRefreshToken` — 用于自动续期；Copilot 下是 GitHub token
- `channelExpiresAt` — 毫秒时间戳，`null` 表示不过期或未知
- `channelRegion` — `null`/`cn` 默认区，`intl` 国际区

`Credentials` 以 JSON 序列化存在 `accounts.credentialsJson`，由 `KeystoreCredentialCipher` 加密，因此新增字段**不需要 Room 迁移**。

## 已验证 / 待验证

登录端点的连通性已联网实测（2026-12）：

| 通道 | 结果 |
| --- | --- |
| Kimi Code | 设备码 `POST auth.kimi.com/api/oauth/device_authorization` → 200 |
| Copilot | 设备码 `POST github.com/login/device/code` → 200 |
| Grok | 设备码 `POST auth.x.ai/oauth2/device/code` → 200 |
| Qoder | 轮询 `GET openapi.qoder.sh/api/v1/deviceToken/poll` → 404（未授权态，符合预期） |
| Codex | `GET auth.openai.com/oauth/authorize` → 200 |

**仍需真账号验收**：token 换回后能否真正调通上游（登录成功会自动发一次最小请求，失败原因直接显示在通道卡片上）。WorkBuddy 与 TRAE 只有粘贴路径，无端点可预验证。

## 两个易踩的坑

1. **xAI 不接受回环 redirect_uri**。传 `http://localhost:56121/callback` 会被拒（`redirect_uri does not match any registered URI`），官方 CLI 走的是 OIDC 设备码，必须按设备码实现。
2. **Qoder 不是设备码**。它的 `deviceToken/poll` 直接 POST `client_id` 会返回 401 `User not authenticated`；正确姿势是浏览器授权页拿 `nonce`/`challenge`，再用 `GET ...?nonce=&verifier=&challenge_method=S256` 轮询，未授权返回 404。
