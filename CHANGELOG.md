# Changelog

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范与 [语义化版本 (SemVer)](https://semver.org/lang/zh-CN/)，并使用 **Git Flow** 分支模型进行版本迭代。

## [Unreleased]

## [1.8.5] - 2026-12-24

### Changed
- **CI/CD macOS 构建改为非阻断并切换至 `macos-15`**：将 `Build Desktop (macOS-arm64)` 拆分为独立 Job 并改用 `macos-15` Runner；当 GitHub macOS Runner 出现排队超时/取消时不再阻断 `Android` / `Linux` / `Windows` 自动发布 GitHub Release，macOS 构建成功时自动一并打包上传。
- 本版本完整包含 `v1.8.2`–`v1.8.4` 的自动重连重构、前后台真回包探活、Android VPN 过滤、更新 SHA-256 严格校验及全端 UI 修复（此前因 macOS Runner 拥堵未自动生成 Release）。

## [1.8.4] - 2026-12-24

### Fixed
- **全量独立审查问题修复（15 项 P1 + 核心 P2 稳定性与交互加固）**：
  - **协议探活与心跳并发加固**：以递增 `rxSeq` 替代单槽 `pendingAliveProbe` 彻底消除并发探活互相覆写导致的误断开；修复锁屏/后台超过 16 秒回前台时心跳未等待当次 `150>>` 回包即误杀健康连接的问题；强制断连清理脱离可取消的 `foregroundProbeJob`；补齐自动重连取消时子任务同步取消、云端刷新与登出竞态、更新下载取消与 `expectedSeq` 校验、APK 推送发送失败与进度匹配、跨设备截屏残留、占位 MAC 过滤及 `CloudQrParser` 输入校验；
  - **Android VPN 过滤、网络回调隔离与安全校验收紧**：`getLanNetworkInfo()` 与 `NetworkCallback` 排除 VPN 虚拟网络（修复开启 Clash/Tailscale 等 VPN 时误用隧道 IP 及 `onLost` 失效），网络回调按实例隔离并补齐前后台检查；应用内更新 SHA-256 与 APK 签名校验改为 Fail-Closed 并校验 `Content-Length` 及全链路取消状态；`TclCloudApiClient.downloadBytes` URL 解析纳入异常捕获；Desktop 属性文件改为加锁原子替换并增加 Windows 虚拟网卡 `displayName` 过滤；收紧 `cd.yml` Tag 正则并统一本地与 CI 的 `versionCode` 推导规则（`10804`）；
  - **UI 与跨端体验修复**：修复 `TerminalScreen` 桌面滚轮上翻历史被拉回与移动端「回到底部」胶囊卡死、亮色模式终端发送按钮禁用态隐身、软键盘弹出自动贴底；修复 `DevicesScreen` 握手中「点亮」误触；修复 Android 大屏/折叠屏（`useRail`）终端页状态栏反色与底部导航栏 Insets 遮挡；统一 `AlertDialog` 主题底色（`surfaceContainerHigh`），优化全局更新弹窗滚动与失败兜底、`RemoteScreen` 电源禁用态/弹窗同步、`AppsScreen` 安装进度条与百分比、`CloudRemoteScreen` 窄屏换行与验证码取消。

## [1.8.3] - 2026-12-24

### Fixed
- **修复独立审查发现的全部 15 项重连与生命周期问题（2 P0 + 8 P1 + 5 P2）**：
  - **真回包双阶段探活与静默半开看门狗**：回到前台、局域网恢复及桌面窗口激活时改为等待电视真实 RX 回包（先发 `150>>` 等 1.2s，未回再发 `159>>` 等 2.0s），超时立即判定半开连接并自动重连；心跳循环同步校验 `lastRxAtMs`，解决电视直接断电或后台 NAT 丢包无 RST 导致的长期假在线；
  - **补齐断网 / 同 IP 重连 / 无网转有网三大网络切换盲区**：Android `NetworkCallback` 改用全网遍历（修复 VPN / 无外网 Wi-Fi 下每次回前台误触发）、补充 `onLinkPropertiesChanged` 与 `onLost` 回调，并处理回前台 `currIp == null` 离线断开、桌面端 `windowActivated` 休眠唤醒恢复；
  - **消除并发竞态与孤儿自动连接**：改用带 Token CAS 归属校验的 `activeAutoConnectToken` 并在忘记设备、切后台、关闭自动回连时同步取消在途自动 `connectJob`，彻底避免“忘记设备复活”和后台偷连；修复 `wakeUpTv` 被手动切连取消时误调回连以及 `onDeviceFound`/`onDeviceOffline` 乱序误删；
  - **双网卡 MAC 集合持久化与重新上线秒连**：`TcastDevice` 新增并持久化 `altMac`（同时保留 UDP 广播 MAC 与 `159>> activeMac`），杜绝双网卡 DHCP 换 IP 失配及同 IP 误连他机；扩展重新上线阈值（≥10s 间隔即穿透退避秒连）并在回前台/切网时清理过期设备，同时立即持久化 DHCP 新 IP；
  - **UDP 扫描重建增强与交互细节打磨**：连续 3 次发包失败或绑定接口 IP 变更时自动重建 Socket，发包失败优先使用刚刷新的定向广播地址；修复双倍退避等待、`159>>` 二次握手丢失 `TvHandshakeInfo`、以及 `Connecting` 握手期间遥控页误触电源键将刚开机电视反手关机的风险。

## [1.8.2] - 2026-12-24

### Fixed
- **全面重构局域网自动重连与前后台恢复机制**：
  - **前后台与局域网生命周期联动**：Android 端接入 `onStart`/`onStop` 与 `ConnectivityManager.NetworkCallback`（Desktop 端接入窗口最小化/恢复监听）；切入后台时自动暂停 UDP 扫描与轮询以省电并避免消耗重试次数，回到前台或 Wi-Fi 恢复时自动重置退避、刷新广播地址、对已有 TCP 会话立即发送探活心跳（识别半开/失效连接），未连接时立即发起快速回连；
  - **移除 3 次失败永久锁死限制，改为前台指数退避主动回连**：启动与断线后按 `2s → 3s → 6s → 10s → 15s` 退避静默探测已记忆电视 `IP:6553`（无状态栏闪烁与日志刷屏），且当打开 App 后再点亮电视收到新上线 UDP 广播时立刻重置退避、秒级自动重连；
  - **修复 `matchesRemembered()` 双网卡/格式差异导致的 MAC 匹配失效**：比对前对 MAC 去除分隔符归一化，并保留同 IP 兜底匹配，同时在 DHCP 变更电视 IP 时同步更新记忆地址；
  - **UDP 扫描线程异常自愈与动态广播刷新**：网络波动或切网引发的 `SocketException` 不再导致扫描线程永久退出，自动延迟 2 秒重建 Socket 并定期刷新最新子网广播地址；
  - **统一断线回收入口**：命令发送报错、心跳超时与 `onDisconnected` 统一走 `handleDeadSession()` 清理失效会话并自动触发回连。

## [1.8.1] - 2026-12-18

### Added
- **「点亮电视」三模智能唤醒（TCP 6553 直连电源键优先，自动回退红外 / WOL）**：
  - 针对电视浅待机 / 息屏状态下 UDP `6537` 广播停发但 TCP `6553` 仍存活的场景，「点亮电视」现优先跳过扫描，直接快速探测已记忆电视 `IP:6553`（1.8 秒连接超时 + 2 秒 `159>>` 握手超时）；
  - 直连并握手成功后保留会话，立即发送局域网电源键指令 `149>>20` 点亮电视，并自动跳过红外发射以避免触发两次电源键（亮屏又关屏）；
  - 当 `6553` 不可达（深度休眠或关机）时保持断开状态不弹错误横幅，无缝自动回退至 38kHz 红外 `213` + 局域网 WOL 魔术包并开启后台发现；
  - 在「遥控器」未连接横幅与「设备中心」已记忆设备卡片中，仅记忆电视 IP 时同样开放「点亮电视」入口并展示对应的多模唤醒提示。

## [1.8.0] - 2026-12-14

### Added
- **点亮电视与双模唤醒（官方红外 IR + 局域网 WOL）**：
  - Android 端完整接入官方 `ConsumerIrManager` 38kHz RCA 红外发射协议（含 `TRANSMIT_IR` 权限与 `consumerir required="false"` 声明），支持电源、方向、确认、主页、返回、菜单、音量、信号源、系统设置全部 13 个官方红外按键码；未连接 Wi-Fi 时自动进入「红外遥控模式」，可直接对准电视点亮开机与遥控；
  - 全平台（Android + Desktop）新增局域网 Wake-on-LAN / WoWLAN 标准 102 字节魔术包唤醒（自动记忆 `159>>` 握手响应中的 `activeMac` / `mac`，向子网广播、`255.255.255.255` 端口 `9/7` 及目标单播 IP 发送双轮魔术包），唤醒后自动启动后台扫描以便电视开机即回连；
  - 在「遥控器」未连接横幅与「设备中心」已记忆设备卡片中提供一键「点亮电视」入口，并在已连接态的电源确认弹窗中修正指令编号提示为 `149>>20`。

## [1.7.3] - 2026-12-14

### Changed
- **手动检查更新弹出新版本弹窗**：在「关于与更新」点击「检查更新」检测到更高版本时，直接弹出更新内容弹窗展示更新日志与下载安装操作（即使该版本此前被设为忽略启动提醒，手动检查时仍会弹出，并在弹窗内提供一键恢复启动提醒入口）。

## [1.7.2] - 2026-12-14

### Added
- **局域网已连电视一键绑定 TCL 账号**：
  - 完整解析局域网 `159>>` 握手响应中的电视元数据（`tvDeviceId`、`clientType`、`dnum`、`mac`、`softwareVersion` 等），并在协议日志与设备中心展示云端 `deviceId`；
  - 登录 TCL 账号后，在「远程控制」空白态、「家庭与绑定」卡片及「设备中心」已连接横幅中均提供**一键绑定当前局域网电视**入口（免扫码直连 `/tcast/family/v1/device/bind`），并自动比对家庭列表标注「已绑定远控」状态；
  - 对老旧固件未在握手包下发 `tvDeviceId` 的电视给出清晰提示，无缝回退至远程二维码 / 手动 `deviceId` / 家庭邀请码绑定。

## [1.7.1] - 2026-12-14

### Added
- **启动自动检查更新与非强制更新弹窗**：
  - 应用启动后默认在后台静默检查 GitHub Releases 新版本（无打扰、失败或已是最新不弹 Toast），可在「设置 → 软件更新策略」中随时关闭；
  - 检测到更高版本时弹出全局更新内容弹窗，展示版本号变化、可滚动更新日志与安装包信息，不强制下载或更新（支持点击外部/返回/「稍后再说」跳过），Android 端支持弹窗内直接下载安装或切换后台下载；
  - 支持「忽略此版本更新」并持久化记录：同一版本不再自动弹窗，更高新版本发布时仍会自动提醒，且可在「设置」或「关于与更新」中随时恢复提示。

## [1.7.0] - 2026-12-14

### Added
- **Android 应用内下载与安装更新**：
  - 「关于与更新」页面在 Android 端新增「下载并安装」流程，支持直接从 GitHub Releases 流式下载匹配 APK、实时展示下载进度条/已下载大小/百分比，并支持随时取消或重试；
  - 新增下载完整性与安全性多重校验：强制全程 HTTPS 重定向、自动拉取同版本 `SHA256SUMS.txt` 校验文件哈希、校验 APK 结构与目标包名（`com.tcast.cmp`），并在检测到 Debug/Release 签名不一致时给出清晰指引；
  - 接入 `REQUEST_INSTALL_PACKAGES` 权限与受限于 `cache/app_updates/` 目录的 `FileProvider`，在 Android 8.0+ 未授予「允许安装未知应用」时自动跳转授权设置，授权返回后自动继续调起系统安装器。

## [1.6.2] - 2026-12-14

### Fixed
- **UI 回归、手势交互与无障碍体验全面修复**：
  - 修复协议控制台日志超出一屏后自动滚动失效回归，改用拖拽交互驱动的显式 `autoFollow` 状态，新增顶栏一键复制日志、单行局部选择与单行预设胶囊（避免软键盘挤压）；
  - 修复触控手势板被系统打断取消时误发 `OK`/方向键与连滑高亮竞态；将 `225` 局域网截屏预览弹窗提升至 `App.kt` 全局层，在协议控制台触发截屏即可即时预览；
  - 侧栏 `DesktopRail` 增加高度阈值（`>= 500dp`）与内部纵滑防止横屏手机底部按钮被裁切，修复 `840..975dp` 宽度下重复显示主题按钮回归，跨断点共享 `saveableStateHolder` 保持页面状态；
  - 提升远控/设置页表单草稿至滚动容器外部并分离双子页滚动状态，防止滚动回收覆写未保存输入与切换子页滚动串扰；提亮暗黑模式输入框边框与终端时间戳对比度，完善轮盘/手势板/设备中心的 TalkBack 无障碍闭环。
- **协议与控制器并发状态机加固**：
  - 为 `apkPushTimeoutJobs` 补齐 `Mutex` 并发保护、移出 `StateFlow.update` 副作用、升级为每次进度刷新重置的无进展看门狗，并在断连时失败进行中推送、删除本地 APK 时同步从 Ktor 反注册；
  - 握手失败 `failConnect()` 递增 `connectionGen` 防止排队 `onDisconnected` 覆写 `ConnectionState.Error` 并双弹 Toast；
  - `cloudLogout()` 改为同步递增原子 `cloudSessionEpoch`、即时取消 `cloudSessionScope` 与阻塞 `HttpURLConnection` 实现弱网“秒退”；新增 `familyRefreshSeq` 防止并发刷新错乱；
  - 局域网截屏 URL 强制纯 IPv4 校验且禁用 HTTP 重定向防 SSRF；修复 RSA 公钥在 `sendVerifyCode`/非 2xx 解密失败时未清理缓存及 `remotePlayUrl` 的 JSON 转义。
- **双端宿主、R8 规则与 CD 流水线细节完善**：
  - Android 易盾弹窗在屏幕旋转/切换深浅色触发 `changeDialogLayout()` 时自动忽略 SDK 产生的虚假 `USER_CLOSE` 回调，并限定 `cancelHandle` 与 `onDestroy()` 仅操作自身归属会话，防止跨会话误杀弹窗；
  - Android APK 选择器增加主线程调度、异常兜底、`512MB` 体积上限与失败半成品缓存清理；Desktop Linux 修复 `xdg-open` 传参 `--` 必败问题并检测拉起结果；
  - 收窄 `proguard-rules.pro` 移除无效规则，修复 `CHANGELOG.md` 构建期摘要被缩进子项截断问题，CD 补充 `target_commitish`、十进制 `VERSION_CODE` 与安全 `SHA256SUMS.txt` 生成。

## [1.6.1] - 2026-12-14

### Fixed
- **修复 GitHub Actions CD Android SDK 安装失败**：移除 `Setup Android SDK` 步骤中在 `set -eo pipefail` 下触发 `yes: standard output: Broken pipe` 退出的管道写法，改用纯 Bash Here-String 传入许可确认并补充 `build-tools;37.0.0` 及旧版 `cmdline-tools` 自动升级回退。
- **优化全平台应用图标居中与安全区留白**：将 Android Adaptive Icon 前景与单色图层收缩至严格 `66dp` 安全圆内（最大径向 `30.9dp < 33dp`，水平中心精准对齐 `54.0`），彻底解决 One UI 方形圆角/圆形蒙版裁剪电视卡片左上角及视觉偏移问题，并同步更新 Android 传统 `mipmap`、Desktop `.png`/`.icns`/`.ico` 与应用内 `TcastBrandMark`。

## [1.6.0] - 2026-12-14

### Fixed
- **全项目深度审计修复（协议、云端状态机与并发安全）**：
  - 修复短信验证码登录失败时提前取消 60 秒重发冷却协程、或人机验证关闭/取消导致「获取验证码」按钮永久锁死问题，并支持等待易盾验证期间一键取消；
  - 重构云端任务与令牌刷新锁（`cloudAuthMutex` + `cloudSessionJob` + 15 秒刷新失败冷却），彻底消除登出/切号/并发自动续期竞态、操作状态 `isOperating` 卡死与协程泄漏；
  - 局域网引擎新增 `connectionGen` / `discoveryGen` 代际号、指令队列有界缓冲与断连清空、155 文字脱敏日志、225 截屏源 IP 校验、APK 推送 MD5 优先匹配与 90 秒看门狗超时、以及协议字段 `>>` 与换行符清洗；
  - 修复 `JvmTcastCore` / `TclCloudApiClient` 在协程取消时吞掉 `CancellationException`、`ApkManifestParser` 整数溢出与 OOM 风险、`CloudQrParser` UTF-8 截断、`videoresource` 错误码漏判、RSA 公钥互斥锁、以及预签名远程截屏 URL 误加 `tick` 参数问题。
- **双端宿主、安全加固与 R8 / CD 工程化**：
  - Android 端设置 `allowBackup="false"`、启用 Release R8 代码与资源缩减（附 `proguard-rules.pro` 保护协议模型/易盾 SDK/Ktor/Glide），修复易盾弹窗所有关闭态回调与屏幕旋转重建；
  - 震动反馈改回尊重系统触控震动开关并缓存 `Vibrator` 句柄；外部 URL 打开前严格校验 `http/https` 与主机名；
  - Desktop 端消除易盾本地验证页 JS 注入风险、补充安全响应头/4KB 限制/Origin 校验/关闭标签页 `sendBeacon` 取消，收紧 `~/.tcastdeck` 权限 `0700` 与原子凭证写入；
  - GitHub Actions CD 收敛最小权限、支持 `requireReleaseSigning=true` 发布签名强校验与基于 SemVer 的稳定 `versionCode`；补全 macOS 本地网络描述及 Windows/Linux 安装包元数据。
- **UI 主题暗色对比度、轮盘手势与全页面交互体验**：
  - 新增暗色模式高对比度填充按钮语义色板（满足 WCAG AA ≥ 4.5:1）与亮色输入框清晰轮廓；移动端浅色模式下切换至深色终端页时，悬浮底栏自动切换深色胶囊外观；
  - 重构 240dp 方向轮盘与触控手势板为单手势消费（按下首键零延迟、防 `HorizontalPager`/纵滑抢手势、断连禁连发、滑出扇区中止连发、去双击 300ms 延迟与方向高亮反馈）；
  - 局域网电源键与云端退出登录新增二次确认弹窗；截屏预览改为三态解码（含失败提示与远程截屏点击放大）；协议控制台支持不打断上滑回看、「回到底部」悬浮胶囊、「隐藏心跳」过滤与文本长按复制；
  - 应用管理支持本地 APK 列表移除、电视应用搜索与「隐藏系统应用」筛选；设备中心移动端默认折叠手动 IP 卡片并展示连接异常详情；远控页敏感密码/Token 不落盘至状态恢复 Bundle，新增邀请码一键复制。

## [1.5.0] - 2026-12-14

### Added
- **手机号短信验证码登录（TCL 鸿鹄账号）**：
  - 在「远控」登录卡片新增「短信验证码 / 密码登录」模式切换，支持中国大陆 `+86` 11 位手机号、60 秒发送倒计时、6 位短信验证码输入与回车快捷提交；
  - 完整复现官方 `POST /identify/common/sendVerifyCodeWithNetEase`（`bindType=3, sceneType=2`）与 `POST /identify/quickLogin` 加密接口，登录成功后与密码登录共享持久化凭证和自动续期逻辑；
  - **Android 端**：接入官方同版本网易易盾 SDK（`io.github.yidun:captcha:3.6.9` + AndroidX `glide:4.16.0`），点击「获取验证码」直接弹出原生易盾滑块窗口，验证通过后自动发送短信；
  - **Desktop 端**：复用内置 Ktor CIO 在本地 `127.0.0.1` 临时拉起一次性易盾前端验证页并在系统浏览器打开，用户完成滑块后自动回传 `validate` 票据并发送短信。

## [1.4.0] - 2026-12-14

### Added
- **遥控按键震动反馈与设置开关**：
  - 为方向轮盘（D-Pad 单击及长按连发）、中心确认键、触控手势板、电源/返回/主页/菜单/音量键、快捷电视指令以及云端远控指令接入分级触觉震动反馈（Android 优先调用原生 `View.performHapticFeedback`，并兼容 `VibrationEffect` / `Vibrator` 回退）；
  - 在「设置 → 应用设置」新增 **遥控按键震动反馈** 开关（默认开启，持久化保存，开启时即时触发触觉确认）。

### Changed
- **方向轮盘（D-Pad）全扇区响应区域重构**：
  - 轮盘扩大至 `240dp`，改用极坐标 90° 四扇区 + 中心 `OK` 圆盘命中算法，彻底消除轮盘环形区域点击死区；
  - 新增 45° 象限分隔线、按下扇区高亮弧与 `OK` 键缩放反馈，并支持方向键长按连发（兼容页面纵滑与 Tab 横滑不误触）。
- **底栏 Tab 切换体验优化**：
  - 点击移动端悬浮底栏切换 Tab 时，仅在与当前 Tab 相邻时播放平滑切换动画，跨 Tab 跳转改为即时直达，避免滑过无关中间页。

## [1.3.0] - 2026-12-14

### Fixed
- **局域网协议与 APK 解析**：
  - 修复 `ApkManifestParser` 解析二进制 `AndroidManifest.xml` 时属性基址偏移少 20 字节导致的错位与末位属性丢失问题，并补齐字符串池越界检查；
  - 对齐官方 `TcastResponseCommand`：`223>>GET` 字段数阈值放宽至 `>= 4` 并按包名去重、`223>>PROGRESS` 放宽至 `>= 5`、`223>>OPEN` 缺省第 3 段默认成功、`223>>INSTALL` 未知状态回落为拒绝安装；
  - UDP 扫描优先绑定 `6537` 端口（`SO_REUSEADDR`）接收被动广播、智能排除 VPN/Docker/虚拟网卡、Android 侧自动持有并释放 `WifiManager.MulticastLock`；
  - `KtorApkHttpServer` 改为等待真实端口绑定就绪后再发 `223>>INSTALL`、重写 `readFrom(LongRange)` 支持真断点续传，且 `stop()` 异步执行不再阻塞主线程；
  - 修复 `TcastController` 并发 `logCounter`/`offlineRemoveJobs` 线程安全隐患、`dispose()` 取消协程作用域、并发 `connect()` Socket 泄漏、旧连接断连回调污染新连接与心跳失效自动断连。
- **云端账号与广域网远控**：
  - 消除 `TclCloudApiClient` 多处 `?.jsonObject` 遇 `JsonNull` 崩溃问题，统一使用安全类型转换；
  - 网关层补齐官方通用 `user-id`/`user-token` 头，`/tcast/v1/videoresource` 接入缓存与失败阻断（不再发送空播放器参数）；
  - RSA 公钥缓存增加 30 分钟 TTL 与加解密异常自动失效重试；`errorcode` 允许为空或 `"0"`；修复 `cloudUpdateFamilyName` 覆盖已绑定设备/成员列表问题；
  - `CloudTokenExpiredException` 迁至 `commonMain` 并通过 `Mutex` 实现单飞 Token 自动刷新，引入 `cloudSessionEpoch` 彻底消除退出登录与在途请求竞态；
  - 远程截屏轮询保留真实错误并在鉴权失效时立即中止；设备上报 `sysVer` 传真实系统版本；Desktop 凭证文件加锁原子写入并收紧 `0600` 权限；下载图片限制 10MB 上限并改在后台线程解码。
- **Android 宿主、UI 交互与桌面打包**：
  - Android 选包改为后台线程单次流式拷贝 + MD5 计算 + 合法 APK 校验，UUID 隔离缓存文件名并在启动时清理旧缓存，彻底消除大 APK ANR；修复 `uiMode` 变更重建、`apkPickerLauncher` 静态竞态与 Predictive Back 退化；
  - 桌面端 `nativeDistributions` 启用 `includeAllModules = true`，修复 CD 打包产物缺少 `jdk.crypto.ec` 导致 HTTPS 失效问题；
  - 修复设备中心触摸穿透与底部 Dock 叠加、触控手势板与 `HorizontalPager` 抢手势、终端满 300 条停止自动滚动、设置页缺 `imePadding()`、暗色终端/手动切主题状态栏图标不可见等问题。
- **CD 与更新检查**：
  - 收敛 `.github/workflows/cd.yml` 仅在 `v*` 标签或手动 `workflow_dispatch` 触发，移除过时默认 Tag、经 `env` 传参防注入、显式安装 `build-tools;36.1.0` 并修复末段 CHANGELOG 正则提取；
  - GitHub Release 更新检查补充 CPU 架构匹配（区分 arm64 / x64）与 SemVer 预发布版本优先级比较。

### Added
- 局域网遥控支持 `225` 电视截屏响应弹窗预览与 `247` 一键清理结果提示；
- 电视应用卸载增加二次确认弹窗，手动直连支持 IPv4 校验与删除，遥控器/终端输入框支持键盘 `Send` 回车发送，设置页「近期更新日志」改为构建期自动从 `CHANGELOG.md` 生成。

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

[Unreleased]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.8.5...develop
[1.8.5]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.8.4...v1.8.5
[1.8.4]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.8.3...v1.8.4
[1.8.3]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.8.2...v1.8.3
[1.8.2]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.8.1...v1.8.2
[1.8.1]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.8.0...v1.8.1
[1.8.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.7.3...v1.8.0
[1.7.3]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.7.2...v1.7.3
[1.7.2]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.7.1...v1.7.2
[1.7.1]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.7.0...v1.7.1
[1.7.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.6.2...v1.7.0
[1.6.2]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.6.1...v1.6.2
[1.6.1]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.6.0...v1.6.1
[1.6.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.5.0...v1.6.0
[1.5.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.4.0...v1.5.0
[1.4.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.3.0...v1.4.0
[1.3.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.2.1...v1.3.0
[1.2.1]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.2.0...v1.2.1
[1.2.0]: https://github.com/kuroyukihime0/tcl_remote/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/kuroyukihime0/tcl_remote/compare/8c3112b...v1.1.0
[1.0.0]: https://github.com/kuroyukihime0/tcl_remote/commit/8c3112b
