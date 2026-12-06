# 平台预设与查额协议

`app/src/main/assets/providers.json` 收录 74 项，顺序为首版编辑排序。每项包含稳定平台 ID、账号类别、授权方式及排序。存在已配置接口的条目还可包含 Mail 或模型路由、余额探针与订阅模板。资料来源为项目文档《02 完整平台清单与风控适配策略.md》，其中订阅模板供录入时参照，实际套餐、周期和价格以账号页面为准。

| 接入 | 查额方式 | 语义与条件 |
| --- | --- | --- |
| DeepSeek | `GET /user/balance` | 按返回的币种呈现货币余额。 [接口文档](https://api-docs.deepseek.com/api/get-user-balance/) |
| LiteLLM | `GET /key/info` | 从 Key 的 `max_budget` 与当前窗 `spend` 推算剩余，返回的 `budget_reset_at` 优先。 [官方文档](https://docs.litellm.ai/docs/proxy/users) |
| One API / New API | `/v1/dashboard/billing/subscription` 与 `/v1/dashboard/billing/usage` | 接口需开放给该 Key。读取同一展示刻度的上限及累计使用量，不能据字段名推定真实币种。 [New API 实现](https://github.com/QuantumNous/new-api/blob/main/controller/billing.go) |
| NanoGPT | `GET /api/subscription/v1/usage` | 有相应字段时读取周、日输入 Token 和每日图片余量。 [NanoGPT 支持页面](https://nano-gpt.com/support) · [公开兼容性记录](https://github.com/Fynth/dsh-nanogpt/blob/main/docs/api-compatibility.md) |
| 硅基流动 | `GET /v1/user/info` | 按已知地域 API 入口读取余额。 [API 规范](https://github.com/siliconflow-inc/siliconflow-api/blob/main/openapi.yaml) |
| 自定义 API | 可先用 `/v1/models` 发现模型，再按上述顺序尝试查额 | 枚举成功只表示该端点可用。生成协议及自定义模型别名由用户配置；缺失查额响应时返回本地模式。 |
| 网页会员 | 官方页面、手动台账、TOTP | ChatGPT / Codex、Claude 网页会员、Antigravity 及无公开查额接口的平台使用各自独立台账。API 余额与网页会员额度分开。 |
| 邮件 | IMAP/SMTP、IMAP QUOTA、可选 OAuth | Gmail 默认使用应用专用密码；网易启用 IMAP ID，支持 MIME 编码头解码；Outlook 的 OAuth 发行方、权限和应用注册由用户配置。 |

## 估算

- 已有明确的重置锚点和固定周期时，本地可推进下一窗口。官方重置时间及实时报量优先，本地推进标为估算。网关识别包含上限、余量和重置时间的标准 `x-ratelimit-*` 头，单独记录 API 速率窗口。
- 比例型额度在连续观测下降且对应窗口具有本机用量记录时更新 Token 系数。混合了多种模型和外部使用量的窗口仍为估算，实际误差取决于本机请求覆盖率。
- `quota_benchmarks.json` 的记录字段为 `presetId`、`quotaId`、`tokensPerPercent`、`sourceUrl`、可选 `modelMultipliers`。发布时为空，待有可复核的模型、周期、用量和实验记录后再加入基准。
- `TokenRunwayEstimator` 支持从 [Models.dev](https://models.dev/) 的费率目录解析每百万 Token 输入与输出单价。同币种的余额可结合预计输出占比换算，缺少匹配费率时保留币种和金额。
- TOTP 使用 RFC 6238 的动态截断，单元测试包含原标准示例与超过 2038 年的时间戳。 [RFC 6238](https://www.rfc-editor.org/rfc/rfc6238.html)
