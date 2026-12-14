# Changelog

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范与 [语义化版本 (SemVer)](https://semver.org/lang/zh-CN/)，并使用 **Git Flow** 分支模型进行版本迭代。

## [Unreleased]

## [1.1.0] - 2026-12-14

### Added
- 新增 **设置与关于** 主标签页（移动端底部悬浮胶囊第 4 项、桌面端左侧导航栏第 4 项），内置「应用设置」与「关于与更新」分段视图。
- 应用设置支持持久化配置（Android `SharedPreferences` / Desktop `~/.tcastdeck/settings.properties`）：
  - 外观主题模式（跟随系统 / 亮色模式 / 暗黑模式），并与顶部快捷主题切换按钮保持同步；
  - 启动时自动后台扫描开关；
  - 自动回连记忆设备开关及快捷清除记忆设备入口；
  - 自定义本机上报名称（用于连接电视后的 `160` 提示消息）；
  - 局域网接口信息与 Ktor APK 本地文件服务状态总览。
- 关于页内置 **GitHub Release 检查更新**：
  - 请求 `https://api.github.com/repos/kuroyukihime0/tcl_remote/releases/latest`（无正式版时自动回退查询 `/releases?per_page=1`）；
  - 通过语义化版本号比对当前应用版本（构建期单一事实来源 `AppBuildInfo.VERSION_NAME`）；
  - 展示最新发行版更新说明、发布日期，并自动匹配当前平台安装包（Android `-release.apk` / macOS `.dmg` / Windows `.msi` / Linux `.deb`）一键跳转下载。
- 正式启用 **Git Flow** 开发流（`main` / `develop` / `feature/*` / `release/*` / `hotfix/*`）并建立版本级 `CHANGELOG.md`。

### Changed
- 统一由 `gradle.properties` 中的 `app.version` 驱动 Android `versionName`、Desktop `packageVersion` 及代码内 `AppBuildInfo.VERSION_NAME`。
- 升级 GitHub Actions CD 流水线（`.github/workflows/cd.yml`）：支持 `develop` 分支自动构建验证，并在发布 GitHub Release 时自动提取 `CHANGELOG.md` 对应版本变更内容作为 Release Notes。

## [1.0.0] - 2026-12-14

### Added
- 初始版本发布：基于 Compose Multiplatform（Android + Desktop）实现零账号登录依赖的 TCL 电视局域网控制工具 **TcastDeck**。
- 完整实现 T-Cast 协议栈：UDP `6537` 广播发现、设备记忆与自动回连、TCP `6553` 4 字节大端帧、`159>>` 5 秒握手与明文 / AES-128-CBC 加密协商、`160` 手机连接通知、`150>>` 5 秒心跳保活与 FIFO 发送队列。
- 电视遥控器页面：方向轮盘、触控手势板、快捷功能指令（`272 Intent` / `247` / `225` / `280`）与 `155` 文字直输。
- 应用推送与管理页面：内置 Ktor CIO 本地 APK 文件服务器（支持 `PartialContent` 断点续传与 `AutoHeadResponse`）、APK 真实包名解析、`223>>INSTALL` 推送与实时安装进度回传，以及电视已装应用查询、打开与卸载。
- 深色沉浸协议控制台：实时收发日志监控、预设协议指令与原始指令直发，并适配移动端输入法抬起布局。
- 全平台双层柔色应用图标（Android Adaptive Icon / macOS `.icns` / Windows `.ico` / Linux `.png`）及 GitHub Actions 全平台构建发布流水线。

[Unreleased]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.1.0...develop
[1.1.0]: https://github.com/kuroyukihime0/tcl_remote/compare/8c3112b...v1.1.0
[1.0.0]: https://github.com/kuroyukihime0/tcl_remote/commit/8c3112b
