# 账号中枢 · Account Hub Android

Android 原生个人账号台账与 Pocket Relay 本地 API 网关。包名为 `com.accounthub.app`，最低 Android 8.0（API 26），构建使用 Android SDK 35 和 JDK 17。首页目前是启动和状态渲染占位，产品界面由 Gemini 根据交接文档实现。

## 构建

使用 Android Studio 打开仓库根目录，或设置 `ANDROID_HOME` 后运行以下命令。

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:ktlintCheck
```

Windows 使用 `gradlew.bat`。调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。连接设备或模拟器后可运行 `./gradlew :app:connectedDebugAndroidTest`。仓库使用标准 Gradle Wrapper，首次构建需要下载 Android 和 Maven 依赖，无需 Google Cloud 项目。

## 交接

- [架构、ViewModel 和网关协议](docs/ARCHITECTURE_HANDOFF.md)
- [平台预设、查额条件与数据来源](docs/PROVIDERS_SPEC.md)
- [订阅通道（CLIProxyAPI 反代）](docs/SUBSCRIPTION_CHANNELS.md)

Room 凭证字段按个人测试版方案保存在应用私有目录，应用关闭 Android 自动备份。请使用自有测试账号和独立 API Key。Pocket Relay 默认关闭，监听 `127.0.0.1`，启用后要求本地鉴权令牌，上游使用 HTTPS。桌面应用里的 `127.0.0.1` 指桌面自己，同设备连通或配置显式端口转发后才能访问手机网关。
