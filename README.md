# TcastDeck

基于 **Compose Multiplatform**（Android + Desktop）构建的 TCL 电视局域网遥控、应用推送与协议调试控制台，**完全无需账号登录**。

## 核心功能

- **局域网自动发现与记忆回连**：启动自动后台 UDP `6537` 广播扫描，自动记忆上次连接的电视（MAC 优先、IP/名称兜底），下次扫描到自动回连。
- **T-Cast 协议完整实现**：TCP `6553` 4 字节大端长度帧、`159>>` 5 秒握手与加密协商（明文 / AES-128-CBC）、`160` 手机连接提示、`150>>` 5 秒心跳保活。
- **电视遥控器**：方向轮盘、触控手势板、音量/主页/返回/菜单/电源、`155` 文字直输、以及 `272 Intent` / `247` / `225` / `280` 快捷指令。
- **应用推送与管理**：内置 Ktor CIO 本地 HTTP 文件服务器（支持 `PartialContent` 断点续传与 `AutoHeadResponse`），支持本地 APK 真实包名解析与 `223>>INSTALL` 推送安装、下载/安装实时进度回传，以及 `223>>GET` / `OPEN` / `UNINSTALL` 电视应用管理。
- **深色沉浸协议控制台**：实时收发日志监控、快捷预设指令与原始指令直发。

## 本地构建

```bash
# 编译 Desktop 与 Android Debug APK
./gradlew :composeApp:compileKotlinDesktop :androidApp:assembleDebug

# 运行 Desktop 应用
./gradlew :composeApp:run

# 打包当前桌面平台安装包（DMG / MSI / DEB）
./gradlew :composeApp:packageDistributionForCurrentOS
```

## GitHub Actions CD

工作流位于 `.github/workflows/cd.yml`：

- 推送到 `main` 分支：自动构建 **Android APK**（Release + Debug）与 **macOS DMG / Linux DEB / Windows MSI**，并上传为 Workflow Artifacts。
- 推送 `v*` 标签（如 `git tag v1.0.0 && git push origin v1.0.0`）或在 Actions 页面手动触发并勾选发布：自动创建 **GitHub Release** 并附带全平台安装包及 `SHA256SUMS.txt`。
- （可选）如需使用自定义正式签名密钥打包 Android Release APK，可在仓库 `Settings -> Secrets and variables -> Actions` 中配置：
  - `ANDROID_KEYSTORE_BASE64`
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
