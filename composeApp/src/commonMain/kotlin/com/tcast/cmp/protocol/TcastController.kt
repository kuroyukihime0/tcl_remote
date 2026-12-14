package com.tcast.cmp.protocol

import com.tcast.cmp.AppBuildInfo
import com.tcast.cmp.platform.ApkHttpServer
import com.tcast.cmp.platform.DiscoverySession
import com.tcast.cmp.platform.NetworkInfo
import com.tcast.cmp.platform.PlatformBridge
import com.tcast.cmp.platform.TcpSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class TcastUiState(
    val networkInfo: NetworkInfo = NetworkInfo(null, null),
    val isScanning: Boolean = false,
    val devices: List<TcastDevice> = emptyList(),
    val rememberedDevice: TcastDevice? = null,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val tvApps: List<TvAppInfo> = emptyList(),
    val isLoadingTvApps: Boolean = false,
    val localApks: List<LocalApkItem> = emptyList(),
    val apkServerPort: Int = 0,
    val apkServerRunning: Boolean = false,
    val logs: List<TerminalLogEntry> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val updateState: UpdateCheckState = UpdateCheckState.Idle,
    val toastMessage: String? = null
)

private data class QueuedCommand(
    val rawCommand: String,
    val label: String,
    val forcePlaintext: Boolean = false
)

class TcastController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(TcastUiState())
    val uiState: StateFlow<TcastUiState> = _uiState.asStateFlow()

    private var discoverySession: DiscoverySession? = null
    private var tcpSession: TcpSession? = null
    private var heartbeatJob: Job? = null
    private var logCounter = 0L
    private var negotiatedCryptoMode: CryptoMode = CryptoMode.Plain
    private var pendingHandshake: CompletableDeferred<TcastCommands.ParsedResponse.Handshake>? = null
    private val apkHttpServer: ApkHttpServer = PlatformBridge.createApkHttpServer()

    // FIFO outgoing command queue (mirrors TcastStoreImpl.drainQueue)
    private val commandChannel = Channel<QueuedCommand>(Channel.UNLIMITED)
    private val offlineRemoveJobs = mutableMapOf<String, Job>()

    // Auto-reconnect guard state
    private var userDisconnectedThisSession: Boolean = false
    private var isAutoConnectInFlight: Boolean = false
    private var autoReconnectFailures: Int = 0
    private var lastAutoReconnectAttemptMs: Long = 0L

    init {
        startCommandDrainLoop()
        refreshNetworkInfo()
        val loadedSettings = PlatformBridge.loadAppSettings()
        val remembered = PlatformBridge.loadRememberedDevice()
        _uiState.update {
            it.copy(
                settings = loadedSettings,
                rememberedDevice = remembered
            )
        }
        if (remembered != null) {
            appendLog(
                LogDirection.SYS,
                "已载入记忆设备：${remembered.name}",
                "ip=${remembered.ip} mac=${remembered.mac.ifBlank { "-" }}（${if (loadedSettings.autoReconnectRemembered) "扫描到后将自动回连" else "已关闭自动回连"}）"
            )
        } else {
            appendLog(LogDirection.SYS, "T-Cast 局域网引擎已就绪（零账号登录依赖）", "UDP:6537 发现 / TCP:6553 控制 / Ktor APK 服务")
        }
        if (loadedSettings.autoScanOnLaunch) {
            // Automatically start background LAN discovery on app launch
            startDiscovery(autoStarted = true)
        } else {
            appendLog(LogDirection.SYS, "启动自动后台扫描已关闭", "可在设备中心手动扫描或于设置中开启")
        }
    }

    private fun startCommandDrainLoop() {
        scope.launch {
            for (cmd in commandChannel) {
                val session = tcpSession
                if (session == null || _uiState.value.connectionState !is ConnectionState.Connected) {
                    continue
                }
                val useEncrypt = !cmd.forcePlaintext && negotiatedCryptoMode == CryptoMode.LegacyAes
                appendLog(LogDirection.TX, cmd.label, cmd.rawCommand)
                val result = session.sendCommand(cmd.rawCommand, encrypt = useEncrypt)
                result.onFailure { err ->
                    val msg = err.message ?: "发送失败"
                    appendLog(LogDirection.ERR, "${cmd.label} 异常", msg)
                    _uiState.update { it.copy(toastMessage = "发送失败：$msg") }
                }
            }
        }
    }

    fun refreshNetworkInfo() {
        val info = PlatformBridge.getLanNetworkInfo()
        _uiState.update { it.copy(networkInfo = info) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun startDiscovery(autoStarted: Boolean = false) {
        stopDiscovery(silent = true)
        refreshNetworkInfo()
        val info = _uiState.value.networkInfo
        _uiState.update { it.copy(isScanning = true) }
        appendLog(
            LogDirection.SYS,
            if (autoStarted) "启动自动后台扫描" else "开始局域网 UDP 广播扫描",
            "localIp=${info.localIp ?: "auto"} broadcast=${info.broadcastIp ?: "255.255.255.255"}:${TcastFraming.UDP_DISCOVERY_PORT}"
        )
        discoverySession = PlatformBridge.startUdpDiscovery(
            networkInfo = info,
            onDeviceFound = { device ->
                offlineRemoveJobs.remove(device.ip)?.cancel()
                var isNew = false
                _uiState.update { state ->
                    val existing = state.devices.associateBy { it.ip }.toMutableMap()
                    isNew = !existing.containsKey(device.ip)
                    existing[device.ip] = device
                    state.copy(devices = existing.values.sortedWith(compareBy<TcastDevice> { it.name }.thenBy { it.ip }))
                }
                if (isNew) {
                    appendLog(
                        LogDirection.RX,
                        "发现设备 ${device.name}",
                        "ip=${device.ip} mac=${device.mac.ifBlank { "-" }} func=${device.functionCode.ifBlank { "-" }}"
                    )
                }
                maybeAutoConnect(device)
            },
            onDeviceOffline = { offlineIp ->
                if (offlineIp.isBlank()) return@startUdpDiscovery
                offlineRemoveJobs.remove(offlineIp)?.cancel()
                offlineRemoveJobs[offlineIp] = scope.launch {
                    // Mirrors TcastStoreImpl 5s offline removal grace period
                    delay(5_000L)
                    offlineRemoveJobs.remove(offlineIp)
                    _uiState.update { state ->
                        val remaining = state.devices.filterNot { it.ip == offlineIp && !it.isManual }
                        state.copy(devices = remaining)
                    }
                    appendLog(LogDirection.SYS, "设备已离线移除", "ip=$offlineIp")
                }
            },
            onLog = { msg ->
                appendLog(LogDirection.SYS, msg)
            }
        )
    }

    fun stopDiscovery(silent: Boolean = false) {
        discoverySession?.stop()
        discoverySession = null
        offlineRemoveJobs.values.forEach { it.cancel() }
        offlineRemoveJobs.clear()
        if (_uiState.value.isScanning) {
            _uiState.update { it.copy(isScanning = false) }
            if (!silent) {
                appendLog(LogDirection.SYS, "已停止局域网扫描")
            }
        }
    }

    fun forgetRememberedDevice() {
        PlatformBridge.clearRememberedDevice()
        autoReconnectFailures = 0
        lastAutoReconnectAttemptMs = 0L
        _uiState.update {
            it.copy(
                rememberedDevice = null,
                toastMessage = "已清除记忆设备，下次不会自动回连"
            )
        }
        appendLog(LogDirection.SYS, "已清除记忆设备")
    }

    private fun matchesRemembered(discovered: TcastDevice, remembered: TcastDevice): Boolean {
        if (discovered.mac.isNotBlank() && remembered.mac.isNotBlank()) {
            return discovered.mac.equals(remembered.mac, ignoreCase = true)
        }
        if (discovered.ip == remembered.ip) return true
        return discovered.name.isNotBlank() && discovered.name == remembered.name
    }

    private fun maybeAutoConnect(discovered: TcastDevice) {
        if (!_uiState.value.settings.autoReconnectRemembered) return
        val remembered = _uiState.value.rememberedDevice ?: return
        if (!matchesRemembered(discovered, remembered)) return
        if (userDisconnectedThisSession) return
        if (isAutoConnectInFlight) return

        val currentState = _uiState.value.connectionState
        if (currentState is ConnectionState.Connected || currentState is ConnectionState.Connecting) return

        val now = PlatformBridge.currentTimeMillis()
        if (autoReconnectFailures >= MAX_AUTO_RECONNECT_ATTEMPTS) return
        if (now - lastAutoReconnectAttemptMs < AUTO_RECONNECT_COOLDOWN_MS) return

        isAutoConnectInFlight = true
        lastAutoReconnectAttemptMs = now
        appendLog(
            LogDirection.SYS,
            "匹配到记忆设备，正在自动回连：${discovered.name}",
            "ip=${discovered.ip} mac=${discovered.mac}"
        )
        connect(discovered, isAuto = true)
    }

    fun addManualDeviceAndConnect(ip: String, name: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return
        val device = TcastDevice(
            ip = cleanIp,
            name = name.trim().ifEmpty { "TCL TV ($cleanIp)" },
            isManual = true,
            lastSeenMs = PlatformBridge.currentTimeMillis()
        )
        _uiState.update { state ->
            val list = state.devices.filterNot { it.ip == cleanIp } + device
            state.copy(devices = list)
        }
        connect(device, isAuto = false)
    }

    fun connect(device: TcastDevice, isAuto: Boolean = false) {
        if (!isAuto) {
            userDisconnectedThisSession = false
            autoReconnectFailures = 0
        }
        scope.launch {
            try {
                disconnectInternal(silent = true, byUser = false)
                negotiatedCryptoMode = CryptoMode.Plain
                _uiState.update {
                    it.copy(connectionState = ConnectionState.Connecting(device.ip, device.name))
                }
                appendLog(
                    LogDirection.SYS,
                    if (isAuto) "自动回连 TCP 长连接" else "正在建立 TCP 长连接",
                    "${device.ip}:${TcastFraming.TCP_CONTROL_PORT}"
                )

                val handshakeWaiter = CompletableDeferred<TcastCommands.ParsedResponse.Handshake>()
                pendingHandshake = handshakeWaiter

                val result = PlatformBridge.connectTcp(
                    ip = device.ip,
                    port = TcastFraming.TCP_CONTROL_PORT,
                    onMessage = { raw -> handleIncomingMessage(device, raw) },
                    onDisconnected = { reason ->
                        pendingHandshake?.cancel()
                        pendingHandshake = null
                        heartbeatJob?.cancel()
                        heartbeatJob = null
                        tcpSession = null
                        _uiState.update {
                            it.copy(
                                connectionState = ConnectionState.Disconnected,
                                toastMessage = "设备连接已断开：$reason"
                            )
                        }
                        appendLog(LogDirection.ERR, "TCP 连接已断开", reason)
                    },
                    onLog = { msg -> appendLog(LogDirection.SYS, msg) }
                )

                result.onSuccess { session ->
                    tcpSession = session
                    appendLog(LogDirection.TX, "发送 159 协议握手包", TcastFraming.HANDSHAKE_COMMAND)
                    val sendResult = session.sendCommand(TcastFraming.HANDSHAKE_COMMAND, encrypt = false)
                    if (sendResult.isFailure) {
                        val err = sendResult.exceptionOrNull()?.message ?: "握手发送失败"
                        failConnect(session, device, err, isAuto, "159 握手发送失败")
                        return@onSuccess
                    }

                    // Mirrors libtcast.so TcpSocket::send159: block up to 5s waiting for 159>> response
                    val handshake = withTimeoutOrNull(HANDSHAKE_TIMEOUT_MS) {
                        handshakeWaiter.await()
                    }
                    pendingHandshake = null

                    if (handshake == null) {
                        failConnect(
                            session = session,
                            device = device,
                            err = "等待电视 159 握手响应超时 (5s)",
                            isAuto = isAuto,
                            logTitle = "159 握手超时"
                        )
                        return@onSuccess
                    }

                    negotiatedCryptoMode = handshake.cryptoMode
                    session.setCryptoMode(handshake.cryptoMode)
                    autoReconnectFailures = 0
                    PlatformBridge.saveRememberedDevice(device)
                    _uiState.update {
                        it.copy(
                            rememberedDevice = device,
                            connectionState = ConnectionState.Connected(
                                device = device,
                                cryptoMode = negotiatedCryptoMode,
                                handshakeInfo = handshake.raw
                            ),
                            toastMessage = if (isAuto) "已自动回连 ${device.name}" else "已连接 ${device.name}（${negotiatedCryptoMode.label}）"
                        )
                    }
                    appendLog(
                        LogDirection.SYS,
                        "159 握手成功，已记忆设备",
                        "${device.name} (${device.ip}) · 加密模式=${negotiatedCryptoMode.label}"
                    )

                    // Mirrors TcastConnectionHandler: send 160>>>><deviceName> after connect
                    val phoneName = _uiState.value.settings.customDeviceName.trim()
                        .ifBlank { PlatformBridge.getDeviceName() }
                    sendRawCommand(
                        rawCommand = TcastCommands.promptPhoneConnected(phoneName),
                        label = "通知电视手机已连接 ($phoneName)"
                    )

                    startHeartbeatLoop()
                }.onFailure { err ->
                    pendingHandshake = null
                    val msg = err.message ?: "无法连接到 ${device.ip}:${TcastFraming.TCP_CONTROL_PORT}"
                    if (isAuto) autoReconnectFailures++
                    _uiState.update {
                        it.copy(
                            connectionState = if (isAuto) ConnectionState.Disconnected else ConnectionState.Error(msg, device.ip),
                            toastMessage = if (isAuto) null else "连接失败：$msg"
                        )
                    }
                    appendLog(LogDirection.ERR, if (isAuto) "自动回连失败" else "TCP 连接失败", msg)
                }
            } finally {
                if (isAuto) {
                    isAutoConnectInFlight = false
                }
            }
        }
    }

    private fun failConnect(
        session: TcpSession,
        device: TcastDevice,
        err: String,
        isAuto: Boolean,
        logTitle: String
    ) {
        pendingHandshake = null
        session.close()
        tcpSession = null
        if (isAuto) autoReconnectFailures++
        _uiState.update {
            it.copy(
                connectionState = if (isAuto) ConnectionState.Disconnected else ConnectionState.Error(err, device.ip),
                toastMessage = if (isAuto) null else "$logTitle：$err"
            )
        }
        appendLog(LogDirection.ERR, logTitle, err)
    }

    fun disconnect() {
        scope.launch {
            disconnectInternal(silent = false, byUser = true)
        }
    }

    private fun disconnectInternal(silent: Boolean, byUser: Boolean) {
        if (byUser) {
            userDisconnectedThisSession = true
        }
        pendingHandshake?.cancel()
        pendingHandshake = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        tcpSession?.close()
        tcpSession = null
        negotiatedCryptoMode = CryptoMode.Plain
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.Disconnected,
                toastMessage = if (silent) it.toastMessage else "已断开设备连接"
            )
        }
        if (!silent) {
            appendLog(LogDirection.SYS, "主动断开 TCP 连接（本次会话暂停自动回连）")
        }
    }

    /**
     * Mirrors libtcast.so TcpSocket::clientTcpThread (0x388e0..0x389f4):
     * Sends 150>> heartbeat every 5 seconds via postSendPacket (encrypted when negotiated mode is LegacyAes).
     */
    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && tcpSession != null) {
                delay(HEARTBEAT_INTERVAL_MS)
                val session = tcpSession ?: break
                val useEncrypt = negotiatedCryptoMode == CryptoMode.LegacyAes
                val res = session.sendCommand(TcastFraming.HEARTBEAT_COMMAND, encrypt = useEncrypt)
                if (res.isSuccess) {
                    appendLog(LogDirection.TX, "心跳保活", TcastFraming.HEARTBEAT_COMMAND)
                }
            }
        }
    }

    private fun handleIncomingMessage(device: TcastDevice, raw: String) {
        appendLog(LogDirection.RX, "收到电视响应", raw)
        when (val parsed = TcastCommands.parseResponse(raw)) {
            is TcastCommands.ParsedResponse.Handshake -> {
                negotiatedCryptoMode = parsed.cryptoMode
                tcpSession?.setCryptoMode(parsed.cryptoMode)
                val waiter = pendingHandshake
                if (waiter != null && !waiter.isCompleted) {
                    waiter.complete(parsed)
                } else {
                    _uiState.update {
                        it.copy(
                            connectionState = ConnectionState.Connected(
                                device = device,
                                cryptoMode = parsed.cryptoMode,
                                handshakeInfo = parsed.raw
                            )
                        )
                    }
                    appendLog(LogDirection.SYS, "159 握手更新", "协商加密模式: ${parsed.cryptoMode.label}")
                }
            }
            is TcastCommands.ParsedResponse.AppList -> {
                _uiState.update {
                    it.copy(tvApps = parsed.apps, isLoadingTvApps = false)
                }
                appendLog(LogDirection.SYS, "更新电视已装应用列表", "共 ${parsed.apps.size} 个应用")
            }
            is TcastCommands.ParsedResponse.AppProgress -> {
                _uiState.update { state ->
                    val updated = state.localApks.map { item ->
                        val matchByMd5 = parsed.md5.isNotBlank() && item.md5.equals(parsed.md5, ignoreCase = true)
                        val matchByPkg = parsed.pkgName.isNotBlank() && item.packageName.equals(parsed.pkgName, ignoreCase = true)
                        if (matchByMd5 || matchByPkg) {
                            item.copy(status = parsed.status, progress = parsed.progress)
                        } else {
                            item
                        }
                    }
                    val toast = when (parsed.status) {
                        ApkPushStatus.Installed -> "${parsed.apkName.ifBlank { parsed.pkgName }} 安装完成"
                        ApkPushStatus.Failed -> "${parsed.apkName.ifBlank { parsed.pkgName }} ${parsed.detail.ifBlank { "安装失败" }}"
                        else -> state.toastMessage
                    }
                    state.copy(localApks = updated, toastMessage = toast)
                }
                if (parsed.detail.isNotBlank()) {
                    appendLog(LogDirection.SYS, "APK 推送状态", "${parsed.apkName.ifBlank { parsed.pkgName }}: ${parsed.detail}")
                }
            }
            is TcastCommands.ParsedResponse.UninstallResult -> {
                if (parsed.success) {
                    _uiState.update { state ->
                        state.copy(
                            tvApps = state.tvApps.filterNot { it.packageName == parsed.pkgName },
                            toastMessage = "已卸载 ${parsed.pkgName}"
                        )
                    }
                    appendLog(LogDirection.SYS, "电视应用卸载成功", parsed.pkgName)
                } else {
                    _uiState.update { it.copy(toastMessage = "卸载失败：${parsed.pkgName}") }
                    appendLog(LogDirection.ERR, "电视应用卸载失败", parsed.pkgName)
                }
            }
            is TcastCommands.ParsedResponse.OpenResult -> {
                val msg = if (parsed.success) "已在电视打开 ${parsed.pkgName}" else "无法在电视打开 ${parsed.pkgName}"
                _uiState.update { it.copy(toastMessage = msg) }
                appendLog(if (parsed.success) LogDirection.SYS else LogDirection.ERR, msg)
            }
            is TcastCommands.ParsedResponse.Unhandled -> Unit
        }
    }

    fun sendRemoteKey(key: RemoteKey) {
        sendRawCommand(TcastCommands.keyCode(key), label = "遥控按键 ${key.label} (${key.keyCode})")
    }

    fun sendShortcut(shortcut: QuickShortcut) {
        sendRawCommand(TcastCommands.shortcut(shortcut), label = "快捷功能 ${shortcut.label}")
    }

    fun sendTextInput(text: String) {
        if (text.isBlank()) return
        sendRawCommand(TcastCommands.textInput(text), label = "发送文本输入")
    }

    fun queryTvApps() {
        _uiState.update { it.copy(isLoadingTvApps = true) }
        sendRawCommand(TcastCommands.queryTvApps(), label = "查询电视已安装应用")
        scope.launch {
            delay(4000L)
            _uiState.update { it.copy(isLoadingTvApps = false) }
        }
    }

    fun openTvApp(app: TvAppInfo) {
        sendRawCommand(TcastCommands.openTvApp(app.packageName), label = "打开电视应用 ${app.name}")
    }

    fun uninstallTvApp(app: TvAppInfo) {
        sendRawCommand(TcastCommands.uninstallTvApp(app.packageName), label = "卸载电视应用 ${app.name}")
    }

    fun pickAndAddLocalApk() {
        PlatformBridge.pickLocalApk { item ->
            if (item != null) {
                _uiState.update { state ->
                    val filtered = state.localApks.filterNot { it.md5 == item.md5 }
                    state.copy(
                        localApks = listOf(item) + filtered,
                        toastMessage = "已添加本地 APK：${item.appName} (${item.packageName})"
                    )
                }
                appendLog(
                    LogDirection.SYS,
                    "已选择本地 APK",
                    "${item.appName} | pkg=${item.packageName} | ${item.sizeBytes} bytes | md5=${item.md5}"
                )
            }
        }
    }

    fun pushLocalApk(item: LocalApkItem) {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update { it.copy(toastMessage = "请先在设备中心连接一台 TCL 电视") }
            return
        }
        scope.launch {
            refreshNetworkInfo()
            val localIp = _uiState.value.networkInfo.localIp
            if (localIp.isNullOrBlank()) {
                _uiState.update { it.copy(toastMessage = "未检测到有效局域网 IP，无法启动本地文件服务") }
                return@launch
            }
            try {
                val port = apkHttpServer.start(localIp)
                val url = apkHttpServer.registerApk(item.md5, item.filePath, item.fileName)
                _uiState.update { state ->
                    state.copy(
                        apkServerPort = port,
                        apkServerRunning = true,
                        localApks = state.localApks.map {
                            if (it.id == item.id) it.copy(
                                status = ApkPushStatus.Downloading,
                                progress = 0,
                                localUrl = url
                            ) else it
                        }
                    )
                }
                appendLog(LogDirection.SYS, "Ktor 本地 APK 服务已暴露文件", url)
                val cmd = TcastCommands.installLocalApk(
                    packageName = item.packageName,
                    appName = item.appName,
                    localUrl = url,
                    sizeBytes = item.sizeBytes,
                    md5 = item.md5
                )
                sendRawCommand(cmd, label = "推送本地 APK ${item.appName}")
            } catch (e: Exception) {
                val msg = e.message ?: "本地 APK HTTP 服务启动失败"
                _uiState.update { state ->
                    state.copy(
                        toastMessage = msg,
                        localApks = state.localApks.map {
                            if (it.id == item.id) it.copy(status = ApkPushStatus.Failed) else it
                        }
                    )
                }
                appendLog(LogDirection.ERR, "APK 推送失败", msg)
            }
        }
    }

    fun sendRawCommand(rawCommand: String, label: String = "发送原始指令") {
        val session = tcpSession
        if (session == null || _uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update { it.copy(toastMessage = "当前未连接电视设备") }
            appendLog(LogDirection.ERR, "$label 失败", "未建立 TCP 连接")
            return
        }
        val forcePlain = rawCommand.startsWith("159>>")
        commandChannel.trySend(QueuedCommand(rawCommand = rawCommand, label = label, forcePlaintext = forcePlain))
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    fun setThemeMode(mode: ThemeMode) {
        updateSettings { it.copy(themeMode = mode) }
    }

    fun setAutoScanOnLaunch(enabled: Boolean) {
        updateSettings { it.copy(autoScanOnLaunch = enabled) }
        appendLog(LogDirection.SYS, if (enabled) "已开启启动自动扫描" else "已关闭启动自动扫描")
    }

    fun setAutoReconnectRemembered(enabled: Boolean) {
        updateSettings { it.copy(autoReconnectRemembered = enabled) }
        appendLog(LogDirection.SYS, if (enabled) "已开启记忆设备自动回连" else "已关闭记忆设备自动回连")
    }

    fun setCustomDeviceName(name: String) {
        val clean = name.trim()
        updateSettings { it.copy(customDeviceName = clean) }
        val effective = clean.ifBlank { PlatformBridge.getDeviceName() }
        _uiState.update { it.copy(toastMessage = "本机上报名称已更新为：$effective") }
        appendLog(LogDirection.SYS, "更新本机上报名称", effective)
    }

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_uiState.value.settings)
        PlatformBridge.saveAppSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun checkForUpdates() {
        if (_uiState.value.updateState is UpdateCheckState.Checking) return
        _uiState.update { it.copy(updateState = UpdateCheckState.Checking) }
        appendLog(
            LogDirection.SYS,
            "检查 GitHub Release 更新",
            "repo=${AppBuildInfo.GITHUB_REPO} current=v${AppBuildInfo.VERSION_NAME}"
        )
        scope.launch {
            val result = PlatformBridge.fetchLatestGitHubRelease(
                repoSlug = AppBuildInfo.GITHUB_REPO,
                currentVersion = AppBuildInfo.VERSION_NAME
            )
            result.onSuccess { release ->
                if (release == null) {
                    _uiState.update {
                        it.copy(
                            updateState = UpdateCheckState.NoReleaseYet(AppBuildInfo.VERSION_NAME),
                            toastMessage = "仓库暂未发布 GitHub Release"
                        )
                    }
                    appendLog(LogDirection.SYS, "检查更新结果：暂无发行版")
                    return@onSuccess
                }
                val cmp = VersionComparator.compare(release.versionName, AppBuildInfo.VERSION_NAME)
                if (cmp > 0) {
                    _uiState.update {
                        it.copy(
                            updateState = UpdateCheckState.UpdateAvailable(
                                currentVersion = AppBuildInfo.VERSION_NAME,
                                latest = release
                            ),
                            toastMessage = "发现新版本 ${release.tagName}"
                        )
                    }
                    appendLog(
                        LogDirection.SYS,
                        "发现新版本 ${release.tagName}",
                        "asset=${release.assetName.ifBlank { "Release 页面" }}"
                    )
                } else {
                    _uiState.update {
                        it.copy(
                            updateState = UpdateCheckState.UpToDate(
                                currentVersion = AppBuildInfo.VERSION_NAME,
                                latest = release
                            ),
                            toastMessage = "当前已是最新版本 (v${AppBuildInfo.VERSION_NAME})"
                        )
                    }
                    appendLog(LogDirection.SYS, "当前已是最新版本", "latest=${release.tagName}")
                }
            }.onFailure { err ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "网络异常，无法访问 GitHub Releases"
                _uiState.update {
                    it.copy(
                        updateState = UpdateCheckState.Error(msg),
                        toastMessage = "检查更新失败：$msg"
                    )
                }
                appendLog(LogDirection.ERR, "检查更新失败", msg)
            }
        }
    }

    fun openExternalUrl(url: String) {
        val ok = PlatformBridge.openUrl(url)
        if (!ok) {
            _uiState.update { it.copy(toastMessage = "无法打开浏览器链接：$url") }
        }
    }

    fun dispose() {
        stopDiscovery(silent = true)
        disconnectInternal(silent = true, byUser = false)
        commandChannel.close()
        apkHttpServer.stop()
    }

    private fun appendLog(direction: LogDirection, summary: String, raw: String = "") {
        val entry = TerminalLogEntry(
            id = ++logCounter,
            timeText = PlatformBridge.formatClockTime(PlatformBridge.currentTimeMillis()),
            direction = direction,
            summary = summary,
            raw = raw
        )
        _uiState.update { state ->
            state.copy(logs = (state.logs + entry).takeLast(300))
        }
    }

    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 5_000L
        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        private const val MAX_AUTO_RECONNECT_ATTEMPTS = 3
        private const val AUTO_RECONNECT_COOLDOWN_MS = 5_000L
    }
}
