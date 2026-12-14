# Changelog

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范与 [语义化版本 (SemVer)](https://semver.org/lang/zh-CN/)，并使用 **Git Flow** 分支模型进行版本迭代。

## [Unreleased]

### Changed
- 收敛 `.github/workflows/cd.yml` 触发条件为仅在推送 `v*` 标签或手动 `workflow_dispatch` 时运行，避免 Git Flow 推送 `main` / `develop` / `v*` 时重复触发 3 次全平台 CD 构建。

## [1.2.1] - 2026-12-14

### Fixed
- 修复 GitHub Actions CD（`.github/workflows/cd.yml`）在步骤级 `if:` 条件中直接引用 `secrets.ANDROID_KEYSTORE_BASE64` 导致的 `Invalid workflow file` 语法校验失败问题，改为通过 `env` 注入后在 `run` 脚本中判断并解码 Release Keystore。

## [1.2.0] - 2026-12-14

### Added
- 新增 **远程控制（远控）** 主标签页（与局域网「遥控」并列，局域网遥控与 APK 推送仍保持零账号登录依赖）。
- 完整复现 TCL 鸿鹄账号加密登录体系（`https://ch.account.tcl.com`）：
  - 支持拉取服务端 RSA 公钥、随机 32 位 AES-256-CBC 请求体加密与响应体自动解密，以及对加密载荷计算的 `TCL1-HMAC-SHA256` 网关签名；
  - 支持手机号/账号 + 密码登录、手动导入已有凭证、凭证本地持久化（Android `SharedPreferences` / Desktop `~/.tcastdeck/cloud_account.properties`）、Token 过期自动 `refreshToken` 续期与退出登录。
- 完整复现官方广域网家庭远控双层签名协议（`https://tcast-o.api.leiniao.com/tcast/family/v1/*`，外层 `TCL1-HMAC-SHA256` + 内层有序 JSON `MD5` 签名 + `TCL-Authorization`）：
  - **已绑定远程电视管理**：自动同步家庭信息、在线状态（`status == "1"`）、电视列表与成员角色；
  - **远程实时截屏预览**：触发 `actionType="003"` 并按官方时序轮询 `getSnapshot`（1s 后最多 8×2.5s），跨端原生解码显示电视实时画面并支持浏览器查看原图；
  - **远程关机**：支持对在线电视下发 `actionType="002"` 关机指令（含二次确认弹窗与离线防误触拦截）；
  - **远程推送播放**：支持 `actionType="004"` 推送网络视频链接至电视端起播；
  - **家庭与绑定管理**：支持解析电视端远程绑定二维码（`qrtype=1` + `deviceId`）或直接输入 `deviceId` 绑定电视、解绑电视、修改家庭名称、生成家庭邀请码及输入邀请码加入他人家庭。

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

[Unreleased]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.2.1...develop
[1.2.1]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.2.0...v1.2.1
[1.2.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/kuroyukihime0/tcl_remote/compare/8c3112b...v1.1.0
[1.0.0]: https://github.com/kuroyukihime0/tcl_remote/commit/8c3112b
