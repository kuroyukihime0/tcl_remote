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
    val cloud: CloudRemoteUiState = CloudRemoteUiState(),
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
    private var snapshotJob: Job? = null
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
        val savedCloudSession = PlatformBridge.loadCloudSession()
        _uiState.update {
            it.copy(
                settings = loadedSettings,
                rememberedDevice = remembered,
                cloud = it.cloud.copy(session = savedCloudSession)
            )
        }
        if (savedCloudSession != null) {
            appendLog(
                LogDirection.SYS,
                "已载入保存的 TCL 账号凭证：${savedCloudSession.displayName}",
                "accountId=${savedCloudSession.accountId}（正在后台同步远程家庭设备）"
            )
            cloudRefreshFamilyInfo(silent = true)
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

    // -------------------------------------------------------------------------
    // TCL Cloud Account & WAN Remote Control Actions
    // -------------------------------------------------------------------------

    fun cloudLoginWithPassword(phone: String, password: String) {
        if (_uiState.value.cloud.isLoggingIn) return
        val cleanPhone = phone.trim()
        if (cleanPhone.isEmpty() || password.isEmpty()) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = "请输入手机号和密码")) }
            return
        }
        _uiState.update {
            it.copy(cloud = it.cloud.copy(isLoggingIn = true, loginError = null))
        }
        appendLog(LogDirection.TX, "TCL 鸿鹄账号密码登录", "phone=${maskPhone(cleanPhone)}")
        scope.launch {
            val res = PlatformBridge.cloudLoginWithPassword(cleanPhone, password)
            res.onSuccess { session ->
                PlatformBridge.saveCloudSession(session)
                _uiState.update {
                    it.copy(
                        cloud = CloudRemoteUiState(session = session),
                        toastMessage = "登录成功：${session.displayName}"
                    )
                }
                appendLog(
                    LogDirection.RX,
                    "TCL 账号登录成功并已保存凭证",
                    "accountId=${session.accountId} nickname=${session.nickname.ifBlank { "-" }}"
                )
                // Fire-and-forget official equipment report after login
                scope.launch {
                    PlatformBridge.cloudReportEquipment(session)
                }
                cloudRefreshFamilyInfo(silent = false)
            }.onFailure { err ->
                val msg = err.message ?: "登录失败，请检查手机号与密码"
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isLoggingIn = false, loginError = msg),
                        toastMessage = "登录失败：$msg"
                    )
                }
                appendLog(LogDirection.ERR, "TCL 账号登录失败", msg)
            }
        }
    }

    fun cloudImportManualSession(accountId: String, token: String, refreshToken: String) {
        val cleanId = accountId.trim()
        val cleanToken = token.trim().removePrefix("Bearer ").trim()
        val cleanRefresh = refreshToken.trim()
        if (cleanId.isEmpty() || cleanToken.isEmpty()) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = "请填写 AccountID 和 AccessToken")) }
            return
        }
        _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = true, loginError = null)) }
        scope.launch {
            val draft = TclAccountSession(
                accountId = cleanId,
                token = cleanToken,
                refreshToken = cleanRefresh,
                loginTimeMs = PlatformBridge.currentTimeMillis()
            )
            val verified = PlatformBridge.cloudFetchUserInfo(draft).getOrElse { draft }
            PlatformBridge.saveCloudSession(verified)
            _uiState.update {
                it.copy(
                    cloud = CloudRemoteUiState(session = verified),
                    toastMessage = "已保存手动导入的 TCL 凭证"
                )
            }
            appendLog(LogDirection.SYS, "手动导入 TCL 账号凭证", "accountId=${verified.accountId}")
            cloudRefreshFamilyInfo(silent = false)
        }
    }

    fun cloudRefreshSession() {
        val session = _uiState.value.cloud.session ?: return
        if (_uiState.value.cloud.isOperating) return
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true, lastError = null)) }
        scope.launch {
            val refreshed = if (session.refreshToken.isNotBlank()) {
                PlatformBridge.cloudRefreshToken(session)
            } else {
                PlatformBridge.cloudFetchUserInfo(session)
            }
            refreshed.onSuccess { updated ->
                val withProfile = PlatformBridge.cloudFetchUserInfo(updated).getOrElse { updated }
                PlatformBridge.saveCloudSession(withProfile)
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(session = withProfile, isOperating = false),
                        toastMessage = "TCL 账号凭证已刷新"
                    )
                }
                appendLog(LogDirection.SYS, "已刷新 TCL 账号凭证", "accountId=${withProfile.accountId}")
                cloudRefreshFamilyInfo(silent = true)
            }.onFailure { err ->
                val msg = err.message ?: "刷新凭证失败"
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isOperating = false, lastError = msg),
                        toastMessage = msg
                    )
                }
                appendLog(LogDirection.ERR, "刷新 TCL 凭证失败", msg)
            }
        }
    }

    fun cloudLogout() {
        val session = _uiState.value.cloud.session
        snapshotJob?.cancel()
        snapshotJob = null
        PlatformBridge.clearCloudSession()
        _uiState.update {
            it.copy(
                cloud = CloudRemoteUiState(),
                toastMessage = "已退出 TCL 账号并清除本地凭证"
            )
        }
        appendLog(LogDirection.SYS, "已退出 TCL 账号并清除凭证")
        if (session != null) {
            scope.launch {
                PlatformBridge.cloudLogout(session)
            }
        }
    }

    fun cloudRefreshFamilyInfo(silent: Boolean = false) {
        if (_uiState.value.cloud.session == null) return
        _uiState.update { it.copy(cloud = it.cloud.copy(isLoadingFamily = true, lastError = null)) }
        scope.launch {
            val currentFamilyId = _uiState.value.cloud.familyInfo?.familyId?.takeIf { it.isNotBlank() }
            val result = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudGetFamilyInfo(sess, currentFamilyId)
            }
            result.onSuccess { family ->
                _uiState.update { state ->
                    val prevSel = state.cloud.selectedDeviceId
                    val nextSel = when {
                        prevSel != null && family.devices.any { it.deviceId == prevSel } -> prevSel
                        else -> family.devices.firstOrNull { it.isOnline }?.deviceId
                            ?: family.devices.firstOrNull()?.deviceId
                    }
                    state.copy(
                        cloud = state.cloud.copy(
                            familyInfo = family,
                            selectedDeviceId = nextSel,
                            isLoadingFamily = false,
                            lastError = null
                        ),
                        toastMessage = if (silent) state.toastMessage else "已同步远程家庭：${family.devices.size} 台电视"
                    )
                }
                appendLog(
                    LogDirection.RX,
                    "同步远程家庭设备列表",
                    "family=${family.name.ifBlank { family.familyId }} devices=${family.devices.size} members=${family.members.size}"
                )
            }.onFailure { err ->
                val msg = err.message ?: "获取远程设备列表失败"
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isLoadingFamily = false, lastError = msg),
                        toastMessage = if (silent) it.toastMessage else msg
                    )
                }
                appendLog(LogDirection.ERR, "获取远程家庭设备失败", msg)
            }
        }
    }

    fun cloudSelectDevice(deviceId: String) {
        snapshotJob?.cancel()
        snapshotJob = null
        _uiState.update {
            it.copy(
                cloud = it.cloud.copy(
                    selectedDeviceId = deviceId,
                    snapshotState = CloudSnapshotState.Idle
                )
            )
        }
    }

    fun cloudCaptureSnapshot() {
        val device = _uiState.value.cloud.selectedDevice
        if (device == null) {
            _uiState.update { it.copy(toastMessage = "请先选择一台已绑定的远程电视") }
            return
        }
        if (!device.isOnline) {
            _uiState.update { it.copy(toastMessage = "该电视当前离线，无法获取远程截屏") }
            return
        }
        snapshotJob?.cancel()
        snapshotJob = scope.launch {
            _uiState.update {
                it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Capturing(0, SNAPSHOT_MAX_ATTEMPTS)))
            }
            appendLog(LogDirection.TX, "远程截屏指令 (actionType=003)", "deviceId=${device.deviceId}")
            val trigger = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudTriggerRemoteSnapshot(sess, device.deviceId)
            }
            if (trigger.isFailure) {
                val msg = trigger.exceptionOrNull()?.message ?: "触发远程截屏失败"
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(msg)),
                        toastMessage = msg
                    )
                }
                appendLog(LogDirection.ERR, "触发远程截屏失败", msg)
                return@launch
            }

            // Mirrors official RemoteBindViewModel: 1s initial delay, then up to 8 polls every 2.5s
            delay(1_000L)
            for (attempt in 1..SNAPSHOT_MAX_ATTEMPTS) {
                if (!isActive) return@launch
                _uiState.update {
                    it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Capturing(attempt, SNAPSHOT_MAX_ATTEMPTS)))
                }
                val pollRes = executeWithCloudAutoRefresh { sess ->
                    PlatformBridge.cloudPollRemoteSnapshotUrl(sess, device.deviceId)
                }
                val url = pollRes.getOrNull()
                if (!url.isNullOrBlank()) {
                    val tick = PlatformBridge.currentTimeMillis()
                    val bustedUrl = if (url.contains("?")) "$url&tick=$tick" else "$url?tick=$tick"
                    val imgRes = PlatformBridge.cloudDownloadBytes(bustedUrl)
                    imgRes.onSuccess { bytes ->
                        val timeText = PlatformBridge.formatClockTime(PlatformBridge.currentTimeMillis())
                        _uiState.update {
                            it.copy(
                                cloud = it.cloud.copy(
                                    snapshotState = CloudSnapshotState.Loaded(
                                        imageUrl = url,
                                        imageBytes = bytes,
                                        capturedAtText = timeText
                                    )
                                ),
                                toastMessage = "已获取电视远程截屏"
                            )
                        }
                        appendLog(LogDirection.RX, "远程截屏获取成功", "${bytes.size} bytes")
                        return@launch
                    }.onFailure { dlErr ->
                        val msg = dlErr.message ?: "下载截屏图片失败"
                        _uiState.update {
                            it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(msg)))
                        }
                        appendLog(LogDirection.ERR, "远程截屏图片下载失败", msg)
                        return@launch
                    }
                }
                if (attempt < SNAPSHOT_MAX_ATTEMPTS) {
                    delay(SNAPSHOT_RETRY_INTERVAL_MS)
                }
            }
            val timeoutMsg = "等待电视上传远程截屏超时（已轮询 $SNAPSHOT_MAX_ATTEMPTS 次），请稍后重试"
            _uiState.update {
                it.copy(
                    cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(timeoutMsg)),
                    toastMessage = timeoutMsg
                )
            }
            appendLog(LogDirection.ERR, "远程截屏轮询超时", "deviceId=${device.deviceId}")
        }
    }

    fun cloudRemotePowerOff() {
        val device = _uiState.value.cloud.selectedDevice
        if (device == null) {
            _uiState.update { it.copy(toastMessage = "请先选择一台远程电视") }
            return
        }
        if (!device.isOnline) {
            _uiState.update { it.copy(toastMessage = "设备当前离线，官方协议暂不支持远程开机") }
            return
        }
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        appendLog(LogDirection.TX, "发送远程关机指令 (actionType=002)", "deviceId=${device.deviceId}")
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudRemotePowerOff(sess, device.deviceId)
            }
            res.onSuccess {
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isOperating = false),
                        toastMessage = "已向 ${device.displayName} 下发远程关机指令"
                    )
                }
                appendLog(LogDirection.RX, "远程关机指令下发成功", device.displayName)
            }.onFailure { err ->
                val msg = err.message ?: "远程关机失败"
                _uiState.update {
                    it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg)
                }
                appendLog(LogDirection.ERR, "远程关机失败", msg)
            }
        }
    }

    fun cloudRemotePlayUrl(videoUrl: String) {
        val device = _uiState.value.cloud.selectedDevice
        if (device == null) {
            _uiState.update { it.copy(toastMessage = "请先选择一台远程电视") }
            return
        }
        val cleanUrl = videoUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            _uiState.update { it.copy(toastMessage = "请输入 http:// 或 https:// 开头的视频链接") }
            return
        }
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        appendLog(LogDirection.TX, "发送远程播控推送 (actionType=004)", "deviceId=${device.deviceId} url=$cleanUrl")
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudRemotePlayUrl(sess, device.deviceId, cleanUrl)
            }
            res.onSuccess {
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isOperating = false),
                        toastMessage = "已向 ${device.displayName} 推送远程播放链接"
                    )
                }
                appendLog(LogDirection.RX, "远程播放链接推送成功", device.displayName)
            }.onFailure { err ->
                val msg = err.message ?: "远程推送播放失败"
                _uiState.update {
                    it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg)
                }
                appendLog(LogDirection.ERR, "远程推送播放失败", msg)
            }
        }
    }

    fun cloudBindTvDevice(qrOrDeviceId: String) {
        val parsed = CloudQrParser.extractTvDeviceId(qrOrDeviceId)
        if (parsed.isFailure) {
            _uiState.update { it.copy(toastMessage = parsed.exceptionOrNull()?.message ?: "无效的绑定参数") }
            return
        }
        val tvDeviceId = parsed.getOrThrow()
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        appendLog(LogDirection.TX, "绑定远程电视", "familyId=$familyId deviceId=$tvDeviceId")
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudBindTvDevice(sess, familyId, tvDeviceId)
            }
            res.onSuccess { updatedFamily ->
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(
                            familyInfo = updatedFamily,
                            selectedDeviceId = tvDeviceId,
                            isOperating = false
                        ),
                        toastMessage = "已绑定远程电视 ($tvDeviceId)"
                    )
                }
                appendLog(LogDirection.RX, "远程电视绑定成功", "devices=${updatedFamily.devices.size}")
            }.onFailure { err ->
                val msg = err.message ?: "绑定电视失败"
                _uiState.update {
                    it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg)
                }
                appendLog(LogDirection.ERR, "绑定远程电视失败", msg)
            }
        }
    }

    fun cloudRemoveTvDevice(tvDeviceId: String) {
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        if (familyId.isBlank()) return
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudRemoveTvDevice(sess, familyId, tvDeviceId)
            }
            res.onSuccess {
                _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = "已解绑远程电视") }
                appendLog(LogDirection.SYS, "已解绑远程电视", tvDeviceId)
                cloudRefreshFamilyInfo(silent = true)
            }.onFailure { err ->
                val msg = err.message ?: "解绑失败"
                _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg) }
                appendLog(LogDirection.ERR, "解绑远程电视失败", msg)
            }
        }
    }

    fun cloudAcceptInvite(inviteCode: String) {
        val clean = inviteCode.trim()
        if (clean.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "请输入家庭邀请码") }
            return
        }
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudAcceptFamilyInvite(sess, clean)
            }
            res.onSuccess {
                _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = "已成功加入家庭，正在同步设备") }
                appendLog(LogDirection.SYS, "通过邀请码加入家庭成功")
                cloudRefreshFamilyInfo(silent = true)
            }.onFailure { err ->
                val msg = err.message ?: "加入家庭失败"
                _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg) }
                appendLog(LogDirection.ERR, "通过邀请码加入家庭失败", msg)
            }
        }
    }

    fun cloudCreateInvite() {
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        if (familyId.isBlank()) {
            _uiState.update { it.copy(toastMessage = "当前尚未加入任何家庭，请先绑定一台电视") }
            return
        }
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudCreateFamilyInvite(sess, familyId)
            }
            res.onSuccess { code ->
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isOperating = false, inviteCode = code),
                        toastMessage = "已生成家庭邀请码：${code.code}"
                    )
                }
                appendLog(LogDirection.RX, "生成家庭邀请码", code.code)
            }.onFailure { err ->
                val msg = err.message ?: "生成邀请码失败"
                _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg) }
                appendLog(LogDirection.ERR, "生成邀请码失败", msg)
            }
        }
    }

    fun cloudUpdateFamilyName(newName: String) {
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        val clean = newName.trim()
        if (familyId.isBlank() || clean.isEmpty()) return
        _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = true)) }
        scope.launch {
            val res = executeWithCloudAutoRefresh { sess ->
                PlatformBridge.cloudUpdateFamilyName(sess, familyId, clean)
            }
            res.onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        cloud = it.cloud.copy(isOperating = false, familyInfo = updated),
                        toastMessage = "家庭名称已更新为：$clean"
                    )
                }
                appendLog(LogDirection.SYS, "更新家庭名称", clean)
            }.onFailure { err ->
                val msg = err.message ?: "更新家庭名称失败"
                _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false), toastMessage = msg) }
                appendLog(LogDirection.ERR, "更新家庭名称失败", msg)
            }
        }
    }

    private suspend fun <T> executeWithCloudAutoRefresh(
        block: suspend (TclAccountSession) -> Result<T>
    ): Result<T> {
        val current = _uiState.value.cloud.session
            ?: return Result.failure(IllegalStateException("请先登录 TCL 账号"))
        val first = block(current)
        if (first.isSuccess) return first

        val err = first.exceptionOrNull()
        val msg = err?.message.orEmpty()
        val maybeExpired = msg.contains("401") ||
            msg.contains("token", ignoreCase = true) ||
            msg.contains("重新登录") ||
            msg.contains("过期")

        if (maybeExpired && current.refreshToken.isNotBlank()) {
            appendLog(LogDirection.SYS, "检测到 Token 失效，自动刷新凭证后重试")
            val refreshed = PlatformBridge.cloudRefreshToken(current)
            if (refreshed.isSuccess) {
                val newSession = refreshed.getOrThrow()
                PlatformBridge.saveCloudSession(newSession)
                _uiState.update { it.copy(cloud = it.cloud.copy(session = newSession)) }
                return block(newSession)
            }
        }
        return first
    }

    private fun maskPhone(phone: String): String {
        return if (phone.length >= 7) "${phone.take(3)}****${phone.takeLast(4)}" else phone
    }

    fun dispose() {
        snapshotJob?.cancel()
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
        private const val SNAPSHOT_MAX_ATTEMPTS = 8
        private const val SNAPSHOT_RETRY_INTERVAL_MS = 2_500L
    }
}
