# 平台预设与查额协议

`app/src/main/assets/providers.json` 收录 77 项，按 popularityRank 升序排列，含 Google Workspace 企业邮箱。每项包含稳定平台 ID、账号类别、授权方式及排序。存在已配置接口的条目还可包含 Mail 或模型路由、余额探针与订阅模板。资料来源为项目文档《02 完整平台清单与风控适配策略.md》，其中订阅模板供录入时参照，实际套餐、周期和价格以账号页面为准。

| 接入 | 查额方式 | 语义与条件 |
| --- | --- | --- |
| DeepSeek | `GET /user/balance` | 按返回的币种呈现货币余额。 [接口文档](https://api-docs.deepseek.com/api/get-user-balance/) |
| LiteLLM | `GET /key/info` | 从 Key 的 `max_budget` 与当前窗 `spend` 推算剩余，返回的 `budget_reset_at` 优先。 [官方文档](https://docs.litellm.ai/docs/proxy/users) |
| One API / New API | `/v1/dashboard/billing/subscription` 与 `/v1/dashboard/billing/usage` | 接口需开放给该 Key。读取同一展示刻度的上限及累计使用量，不能据字段名推定真实币种。 [New API 实现](https://github.com/QuantumNous/new-api/blob/main/controller/billing.go) |
| NanoGPT | `GET /api/subscription/v1/usage` | 有相应字段时读取周、日输入 Token 和每日图片余量。 [NanoGPT 支持页面](https://nano-gpt.com/support) · [公开兼容性记录](https://github.com/Fynth/dsh-nanogpt/blob/main/docs/api-compatibility.md) |
| 硅基流动 | `GET /v1/user/info` | 按已知地域 API 入口读取余额。 [API 规范](https://github.com/siliconflow-inc/siliconflow-api/blob/main/openapi.yaml) |
| 自动检测 | 模型列表与只读协议探测，按上述顺序尝试查额 | Chat、Responses 和 Messages 读取目标端点 `OPTIONS` 的 `Allow`；Gemini 读取模型的生成能力。探测结果供用户确认，生成端点不会收到测试请求。 |
| 自定义查额 | 用户填写同源 `GET` 路径及 JSON Pointer | 可读余额、上限和重置时间。允许单独配置模型别名、接收协议及上游协议。 |
| 网页会员 | 官方页面、手动台账、TOTP | ChatGPT / Codex、Claude 网页会员、Antigravity 及无公开查额接口的平台使用各自独立台账。API 余额与网页会员额度分开。 |
| 邮件 | IMAP/SMTP、IMAP QUOTA、可选 OAuth | Gmail 默认使用应用专用密码；网易启用 IMAP ID，支持 MIME 编码头解码；Outlook 的 OAuth 发行方、权限和应用注册由用户配置。 |

## 自定义查额配置

选择 `BillingProbe.CUSTOM`，并在账号填入 `customBillingProbe`。例如同源接口返回 `{"data":{"remaining":6.25,"limit":25}}` 时，可用以下配置同时展示美元余额和 25% 的剩余额度。

```json
{
  "path": "/billing/wallet",
  "remainingPointer": "/data/remaining",
  "limitPointer": "/data/limit",
  "currency": "USD"
}
```

`path` 从账号 API 地址的主机根目录起算。货币余额需提供币种，百分比额度需提供上限。可选的 `resetAtPointer` 支持 ISO 8601、Unix 秒或毫秒。路径使用 HTTPS 上游并禁用重定向。Room v1 自动升级至 v2，旧账号的自定义查额配置为空。字段路径采用 [RFC 6901](https://www.rfc-editor.org/rfc/rfc6901)。

`routeEvidence` 只记录接口公布的能力。模型枚举、CORS 头、403 和无响应都不能单独确认生成协议。原始协议参阅 [HTTP OPTIONS](https://www.rfc-editor.org/rfc/rfc9110.html#section-9.3.7) 和 [Gemini Models API](https://ai.google.dev/api/models)。

## 估算

- 已有明确的重置锚点和固定周期时，本地可推进下一窗口。官方重置时间及实时报量优先，本地推进标为估算。网关识别包含上限、余量和重置时间的标准 `x-ratelimit-*` 头，单独记录 API 速率窗口。
- 比例型额度按各窗口自身的相邻观测时间校准 Token 系数，支持实时查额与手工记录。从旧版本迁移的窗口在获得新的连续观测后开始校准。混合了多种模型和外部使用量的窗口仍为估算，实际误差取决于本机请求覆盖率。
- `quota_benchmarks.json` 的记录字段为 `presetId`、`quotaId`、`tokensPerPercent`、`sourceUrl`、可选 `modelMultipliers`。发布时为空，待有可复核的模型、周期、用量和实验记录后再加入基准。
- `estimateBalanceTokens(id, provider, model, outputShare)` 按需读取 Models.dev 的公开费率目录，按真实上游模型 ID 查找报价并在进程内缓存一小时。估算同时计入每百万输入和输出 Token 的单价。目录请求不附带平台凭证，同币种且有匹配费率时才计算，其他余额仍显示原币种金额。 [Models.dev API](https://github.com/anomalyco/models.dev#api)
- TOTP 使用 RFC 6238 的动态截断，单元测试包含原标准示例与超过 2038 年的时间戳。 [RFC 6238](https://www.rfc-editor.org/rfc/rfc6238.html)
