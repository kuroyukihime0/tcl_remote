# TcastDeck

基于 **Compose Multiplatform**（Android + Desktop）构建的 TCL 电视局域网遥控、应用推送与协议调试控制台，**完全无需账号登录**。

## 核心功能

- **局域网自动发现与记忆回连**：启动自动后台 UDP `6537` 广播扫描，自动记忆上次连接的电视（MAC 优先、IP/名称兜底），下次扫描到自动回连。
- **T-Cast 协议完整实现**：TCP `6553` 4 字节大端长度帧、`159>>` 5 秒握手与加密协商（明文 / AES-128-CBC）、`160` 手机连接提示、`150>>` 5 秒心跳保活。
- **电视遥控器（局域网）**：方向轮盘、触控手势板、音量/主页/返回/菜单/电源、`155` 文字直输、以及 `272 Intent` / `247` / `225` / `280` 快捷指令（无需账号登录）。
- **远程控制（广域网云端）**：支持 TCL 鸿鹄账号加密登录与本地凭证持久化（自动刷新续期），提供广域网已绑定电视列表同步、远程实时截屏预览（`actionType=003` + `getSnapshot` 轮询）、远程关机（`actionType=002`）、远程推送播放（`actionType=004`）及家庭设备绑定/邀请码管理。
- **应用推送与管理**：内置 Ktor CIO 本地 HTTP 文件服务器（支持 `PartialContent` 断点续传与 `AutoHeadResponse`），支持本地 APK 真实包名解析与 `223>>INSTALL` 推送安装、下载/安装实时进度回传，以及 `223>>GET` / `OPEN` / `UNINSTALL` 电视应用管理。
- **深色沉浸协议控制台**：实时收发日志监控、快捷预设指令与原始指令直发。
- **设置与关于（含 GitHub Release 检查更新）**：支持外观主题模式、自动扫描/回连策略、本机上报名称配置，以及直接比对 GitHub Releases 最新版本并跳转下载对应平台安装包。

## 本地构建

```bash
# 编译 Desktop 与 Android Debug APK
./gradlew :composeApp:compileKotlinDesktop :androidApp:assembleDebug

# 运行 Desktop 应用
./gradlew :composeApp:run

# 打包当前桌面平台安装包（DMG / MSI / DEB）
./gradlew :composeApp:packageDistributionForCurrentOS
```

## Git Flow 开发规范与 CHANGELOG

本项目采用标准 **Git Flow** 分支管理，每个正式版本均需更新 `gradle.properties` 中的 `app.version` 并在 [CHANGELOG.md](CHANGELOG.md) 中补充对应版本条目：

- `main`：稳定发布分支，每次发布通过 `release/x.y.z` 或 `hotfix/x.y.z` 合并并打 `vx.y.z` 注解标签。
- `develop`：日常集成分支，新功能从 `develop` 切出 `feature/<name>` 开发完成后合回 `develop`。
- `release/x.y.z`：发版准备分支，用于锁定 `app.version` 与 `CHANGELOG.md`，完成后同时合入 `main` 与 `develop` 并推送 `vx.y.z` 标签触发正式 Release。

## GitHub Actions CD

工作流位于 `.github/workflows/cd.yml`：

- 仅在推送 `v*` 版本标签（如 `git tag -a v1.2.0 -m "Release v1.2.0" && git push origin v1.2.0`）或在 Actions 页面手动触发 `workflow_dispatch` 时运行，避免 Git Flow 同步 `main` / `develop` 分支时重复触发多次全平台打包。
- 自动构建 **Android APK**（Release + Debug）与 **macOS DMG / Linux DEB / Windows MSI**，并从 `CHANGELOG.md` 提取对应版本日志自动创建 **GitHub Release** 及 `SHA256SUMS.txt`。
- （可选）如需使用自定义正式签名密钥打包 Android Release APK，可在仓库 `Settings -> Secrets and variables -> Actions` 中配置：
  - `ANDROID_KEYSTORE_BASE64`
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
