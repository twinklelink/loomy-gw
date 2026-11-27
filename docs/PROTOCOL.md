# 用到的上游接口

全部来自官方桌面客户端的公开行为，仅用于互操作。

## 模型网关

```
Base: https://loomyad.xunfei.cn/api/v1
Headers:
  Authorization: Bearer <session>
  token: <session>
  traceparent: 00-<32hex>-<16hex>-01   # 缺了会挂到超时
  loomy-version: 0.9.39
```

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/models` | 模型列表（含倍率、上下文长度） |
| POST | `/chat/completions` | 对话，支持 `stream` |
| POST | `/images/generations` | 图片生成 |
| GET | `/points/records?record_type=all&pageNo=1&pageSize=1` | 额度：`data.balance` / `dailyBalance` / `availableBalance` |
| POST | `/points/first-login` | 每日签到，幂等，返回 `alreadyProcessed` |

## 账号服务（短信登录）

```
Base: https://account.xfinfr.com
Headers: Authorization: account <AK>:<sig>  /  Date  /  Nonce  /  Content-MD5
待签名串 = METHOD\npath\nquery\ncontentMD5\ncontentType\ndate\nnonce\n\n
sig = base64(HMAC-SHA1(SK, 待签名串))
```

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/login/phone/sendMsgCode` | 发短信验证码 → `msgid` |
| POST | `/login/phone/checkCode` | 验证码 → `session`（14 天） |
| POST | `/userinfo/query/baseInfo` | 查用户信息 |

`base` 段（设备指纹）：`appid=GM3LOOMY`、`modelid=Web`、`version=1.0.0`、`devid=web`、
`ua=Loomy|Desktop|Electron|macOS`、每次请求新的 `traceid`。
