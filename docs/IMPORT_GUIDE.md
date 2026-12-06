# Android 账号中枢 — 全量导入与配置教程

本文档与 App 内置教程完全同步，所有路径、协议、回调 URI 与参数约束均与底层源码逐项核对。

---

## 一、邮箱导入（应用专用密码 / 授权码，推荐）

所有 IMAP 密码在粘贴时均由 App 自动去除空格；填写「邮箱地址」后自动同步为登录用户名，无需重复填写。

### 1. Gmail（免 Google Cloud）
1. 打开 Google 账号「安全性」并开启 **两步验证**。
2. 访问 [Google 应用专用密码](https://myaccount.google.com/apppasswords)，新建应用名称（如 `账号中枢`），生成 16 位密码。
3. 在 App 中选择 **Gmail** → 填入邮箱地址与 16 位应用密码 → 保存。
4. 内置参数：`imap.gmail.com:993`（SSL）、`smtp.gmail.com:465`（SSL），支持 IMAP `QUOTA` 查容量。

### 2. QQ 邮箱 / Foxmail
1. 登录 [QQ 邮箱网页版](https://mail.qq.com/) → **设置 → 账号**。
2. 开启 **POP3/IMAP/SMTP 服务**，按提示短信验证后生成 16 位授权码（勿填 QQ 登录密码）。
3. 内置参数：`imap.qq.com:993`、`smtp.qq.com:465`。

### 3. 网易 163 / 126 / 企业邮
1. 登录网页版邮箱 → **设置 → POP3/SMTP/IMAP** → 开启 IMAP/SMTP 服务并新增客户端授权密码。
2. App 已自动启用 `IMAP ID` 握手声明，防止网易服务端 `Unsafe Login` 拦截。

### 4. iCloud 邮件
1. 访问 [Apple Account](https://account.apple.com/) → **登录与安全 → App 专用密码** → 生成专用密码。
2. 内置参数：`imap.mail.me.com:993`、`smtp.mail.me.com:587`（STARTTLS）。

### 5. 其他 IMAP 邮箱（阿里/腾讯企业邮、189、新浪、Yahoo）
- 在各自网页版设置中开启 IMAP/SMTP 并生成专用授权码即可；若登录用户名与邮箱地址不同，可展开「高级选项」单独填写「自定义登录用户名」。

---

## 二、邮箱导入（OAuth 2.0 PKCE）

适用于 **Outlook / Microsoft 365** 及可选自建 Google Cloud 的 Gmail：

1. 在 Microsoft Entra ID（或 Google Cloud）注册 **移动/桌面公开客户端**。
2. 添加重定向 URI（严格单斜杠）：
   ```text
   com.accounthub.app:/oauth2redirect
   ```
3. Outlook 需授予权限：`offline_access`、`IMAP.AccessAsUser.All`、`SMTP.Send`。
4. 在 App 添加账号时切换为 **OAuth 2.0**，填入 `Client ID` 并保存。
5. 进入「收件箱」选中该邮箱 → 点击 **OAuth 授权** 完成浏览器 PKCE 登录。

---

## 三、网页会员 + 2FA TOTP 台账

适用于 **Google Antigravity、ChatGPT / Codex、Claude / Claude Code、TRAE、Qoder、Kiro、Cursor、Windsurf、Zed、Proton Mail** 等无公开查额 API 的平台：

1. 选择平台预设，填写账号标识并点选订阅等级（如 `AI Pro`、`Plus`、`Max`）。
2. （可选）在平台安全设置开启 Authenticator 2FA 时，点击「无法扫描二维码 / 查看密钥」复制 Base32 密钥，或直接粘贴完整的 `otpauth://totp/...` 链接（App 会自动提取 `secret` 并剔除空格与短横线 `-`，按标准 30 秒 6 位 SHA-1 生成验证码）。
3. 保存后可在卡片点击 **「验证码」** 实时复制 6 位 2FA 码，点击 **「记额度」** 录入当前 5 小时/周周期余量。

---

## 四、官方 API Key 导入

适用于 **DeepSeek、OpenAI、Anthropic、Gemini、NanoGPT、硅基流动、OpenRouter、阿里云百炼、火山方舟、星辰 TokenHub、Kimi、智谱** 等 40+ 平台：

1. 选择平台预设（官方 HTTPS Base URL 已自动预填）。
2. 填入账号名称与 API Key（支持自动识别常见密钥前缀格式）。
3. 保持 **「保存后自动探测余额与协议」** 开启并保存：
   - **DeepSeek**：实时读取 `/user/balance` 多币种余额。
   - **NanoGPT**：实时读取 `/api/subscription/v1/usage` 周/日输入 Token 与每日图像余量。
   - **硅基流动**：按域名自动识别 `CNY`（`.cn`）或 `USD`（`.com` / `.ap.`），读取 `/v1/user/info`。
   - 有余额的账号可点击卡片上的 **「余额折算」** 按 Models.dev 公开费率折算可用 Token。

---

## 五、中转站自动探测与自定义 JSON Pointer 查额

适用于 **One API、New API、Veloera、LiteLLM Proxy、自定义 API**：

1. 填入 HTTPS Base URL（如 `https://你的域名/v1`，不可含查询参数或锚点）与 API Key。
2. 保存后自动探测 `/v1/models`、`OPTIONS Allow` 协议与标准账单接口；探测到 `routeEvidence` 后在卡片点击 **「确认写入上游协议」**。
3. **自定义查额（`BillingProbe.CUSTOM`）**：
   - 展开「高级选项」→ 查额方式选 **「自定义 JSON Pointer」**。
   - **路径**（必填）：主机根相对路径，以 `/` 开头、不以 `/` 结尾，例如 `/billing/wallet`。
   - **剩余量 Pointer**（必填）：RFC 6901 JSON Pointer，例如 `/data/remaining`。
   - **币种 / 限额 Pointer**（至少填一项）：币种为 3 位大写字母（如 `USD` / `CNY`）；若填写 **重置时间 Pointer**，必须同时填写 **限额 Pointer**。

---

## 六、Pocket Relay 本地反代与外部客户端导入

1. 在需代理的 API 账号编辑页展开「高级选项」→ 开启 **「加入本地反代网关」** → 配置入站协议与模型别名（每行 `alias=real-model`）。
2. 切换到 **「反代网关」** 页开启网关（仅监听 `127.0.0.1`，默认端口 `18765`，自动开启前台通知保活）。
3. 点击 **「本地自检」** 确认 `GET /health` 与 `GET /v1/models` 均返回 `HTTP 200`。
4. 点击 **「复制令牌」**，在客户端所在环境设置环境变量：
   ```bash
   export POCKET_RELAY_TOKEN="粘贴刚才复制的本地网关令牌"
   ```
5. 选择目标客户端并点击 **「保存文件」** 或 **「复制内容」**：
   - **WorkBuddy**：保存为 `~/.workbuddy-ai/models.json`（JSON 数组结构）。
   - **CodeBuddy**：保存为 `~/.codebuddy/models.json`（`{"models":[...]}` 对象结构）。
   - **OpenCode v1**：保存为 `opencode.jsonc`（项目根目录或 `~/.config/opencode/opencode.jsonc`）。
   - **Claude Code**：保存为 `pocket-relay.env.sh`，终端执行 `source pocket-relay.env.sh` 后启动 `claude`。
