# Loomy GW · 安卓 OpenAI 兼容网关

把 **讯飞 Loomy** 的模型额度变成本机一个标准 **OpenAI 兼容 API**，在手机上常驻后台运行。
任何支持 OpenAI 协议的客户端（Cline、Cherry Studio、Continue、ChatGPT-Next-Web、自写脚本）都能直接接上。

> 纯 Java + 原生 View，不依赖 Gradle、不打包 Python，APK 不到 40 KB。

## 功能

| 模块 | 说明 |
| --- | --- |
| **网关** | `127.0.0.1:1025`（可改；被占用自动顺延到 1026…1045），`/v1/chat/completions`、`/v1/models`、`/v1/images/generations` 等原样透传，SSE 流式逐块转发 |
| **API Key** | 首次启动自动生成 `sk-loomy-…`，可一键重新生成、复制，或手动填写；留空保存时自动补一个 |
| **常驻后台** | 前台服务 + 常驻通知 + `START_STICKY`；开机自启（`BOOT_COMPLETED`），被杀后自动拉起 |
| **账号池** | 多账号轮换：正常时严格轮流，某个账号登录失效 / 额度用尽自动换下一个，冷却时间指数退避（2 分钟 → 最长 1 小时），旧的账号永不丢 |
| **短信登录** | 手机号 → 验证码 → 直接换 session 入池，不需要密码，也不需要手动抓包 |
| **积分 / 签到** | 余额 / 每日 / 可用三项实时显示；每小时自动检查一次跨天签到（上游幂等，重复调用不会重复领） |
| **测试面板** | 下拉选模型（自动从 `/v1/models` 拉取，不用背模型 ID）+ 提问 → 显示提问、耗时、返回正文，失败时贴原始 JSON |

## 截图

见 `docs/`。

## 构建

不需要 Gradle，脚本直接调 JDK + Android build-tools：

```bash
export ANDROID_HOME=$HOME/android-sdk      # 需要 platforms/android-34 与 build-tools/34.0.0
./tools/build.sh                            # → loomy-gw.apk
```

依赖：JDK 17+、Android SDK build-tools（`aapt` / `d8` / `zipalign` / `apksigner`）、`android.jar`。
没有 SDK 的话装 `android-sdk` 包，或把 `ANDROID_JAR` / `BUILD_TOOLS` 指到已有目录。

## 使用

1. 安装 APK（未知来源需要允许一次）。
2. 打开 App → **短信登录**：手机号 → 发送验证码 → 填码 → 自动入池。
   *也可以用「粘贴 session」把别的设备拿到的 session 加进池子。*
3. **保存设置** → **启动网关**。
4. 客户端填：

   ```
   Base URL: http://127.0.0.1:1025/v1
   API Key : App 里显示的那串
   模型    : 点「刷新模型」后下拉里选
   ```

5. 点「测试模型」确认链路通，然后可以回桌面，通知栏会保留常驻通知。

## 实现要点

- **协议**：Loomy 桌面客户端声明 `useSessionAuth: true`，登录 session 直接作为 Bearer token。
  网关只需把 `Authorization` / `token` / `traceparent` / `loomy-version` 带上转发到
  `https://loomyad.xunfei.cn/api/v1`。
- **失败切换**：非流式响应先整段读入内存再判断是不是「登录失效 / 额度用尽」，
  是就标记该账号冷却并换下一个重试，对客户端完全透明；SSE 一旦开始吐字节就不再换号。
- **短信登录**：账号服务要求 AK/SK 签名（`HMAC-SHA1` + 自定义 header），
  `src/com/loomy/gw/Sign.java` 里是完整实现。**AK/SK 来自官方桌面客户端**，
  与其它公开实现一致；如果你有更新的值，直接替换 `Sign.AK` / `Sign.SK`。
- **账号池**：`SharedPreferences` 存 JSON，内存缓存 + 使用计数每 10 次落盘，热路径不解析 JSON。

## 目录

```
AndroidManifest.xml          权限、前台服务、开机自启
src/com/loomy/gw/
  MainActivity.java          界面：状态 / 设置 / 账号池 / 短信登录 / 测试
  GatewayService.java        前台服务 + HTTP 转发 + 账号轮换 + 定时签到
  Accounts.java              账号池：轮换、冷却、持久化
  Sign.java                  账号服务 AK/SK 签名与短信登录
  Api.java                   积分查询 / 每日签到
  Prefs.java                 配置与自动生成的 API Key
  BootReceiver.java          开机自启
tools/build.sh               无 Gradle 构建脚本
```

## 注意

- 本项目**不内置任何登录态**，所有 session 只存在你手机的 App 私有存储里，不会上传。
- 仅供个人把自己的账号接到自用工具上；请遵守讯飞的服务条款，别拿主号折腾。
- 与讯飞 / Loomy 官方无任何关系，未获其授权或认可。

## License

[MIT](LICENSE)
