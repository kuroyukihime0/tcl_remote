package com.tcast.cmp.protocol

import com.tcast.cmp.AppBuildInfo
import com.tcast.cmp.platform.ApkHttpServer
import com.tcast.cmp.platform.DiscoverySession
import com.tcast.cmp.platform.NetworkInfo
import com.tcast.cmp.platform.PlatformBridge
import com.tcast.cmp.platform.TcpSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class ToastEvent(
    val id: Long,
    val message: String
)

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
    val updateDownloadState: AppUpdateDownloadState = AppUpdateDownloadState.Idle,
    val updatePromptRelease: GitHubReleaseInfo? = null,
    val hasIrEmitter: Boolean = false,
    val isWakingTv: Boolean = false,
    val cloud: CloudRemoteUiState = CloudRemoteUiState(),
    val lanSnapshotPreview: LanSnapshotPreview? = null,
    val toastEvent: ToastEvent? = null
)

private data class QueuedCommand(
    val generation: Long,
    val rawCommand: String,
    val label: String,
    val forcePlaintext: Boolean = false
)

private data class PendingLog(
    val direction: LogDirection,
    val summary: String,
    val raw: String
)

class TcastController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(TcastUiState())
    val uiState: StateFlow<TcastUiState> = _uiState.asStateFlow()

    @Volatile
    private var discoverySession: DiscoverySession? = null
    @Volatile
    private var tcpSession: TcpSession? = null
    @Volatile
    private var connectJob: Job? = null
    @Volatile
    private var heartbeatJob: Job? = null
    private var tvAppsTimeoutJob: Job? = null
    private var snapshotJob: Job? = null
    private var familyRefreshJob: Job? = null
    private var smsSendJob: Job? = null
    private var smsCooldownJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var wakeTvJob: Job? = null
    private var autoReconnectJob: Job? = null
    private var foregroundProbeJob: Job? = null
    private val irMutex = Mutex()
    private val apkPushJobsMutex = Mutex()
    private val apkPushTimeoutJobs = mutableMapOf<String, Job>()

    private var logCounter = 0L
    private val toastSeq = MutableStateFlow(0L)
    private val connectionGen = MutableStateFlow(0L)
    private val discoveryGen = MutableStateFlow(0L)
    private val smsSendSeq = MutableStateFlow(0L)
    private val familyRefreshSeq = MutableStateFlow(0L)
    private val updateDownloadSeq = MutableStateFlow(0L)
    @Volatile
    private var negotiatedCryptoMode: CryptoMode = CryptoMode.Plain
    @Volatile
    private var pendingHandshake: CompletableDeferred<TcastCommands.ParsedResponse.Handshake>? = null
    private val rxSeq = MutableStateFlow(0L)
    @Volatile
    private var lastRxAtMs: Long = 0L
    @Volatile
    private var tvRepliedToHeartbeat: Boolean = false
    private val apkHttpServer: ApkHttpServer = PlatformBridge.createApkHttpServer()

    // Thread-safe locks & bounded channels
    private val connectMutex = Mutex()
    private val offlineJobsMutex = Mutex()
    private val offlineRemoveJobs = mutableMapOf<String, Job>()
    private val lastDeviceSeenAtMs = mutableMapOf<String, Long>()
    private val commandChannel = Channel<QueuedCommand>(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val logChannel = Channel<PendingLog>(capacity = 512, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // Cloud auth & session-scoped coroutine lifecycle
    private val cloudAuthMutex = Mutex()
    @Volatile
    private var cloudSessionScope: CoroutineScope =
        CoroutineScope(SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Default)
    private val cloudSessionEpochFlow = MutableStateFlow(0L)
    private val cloudSessionEpoch: Long
        get() = cloudSessionEpochFlow.value
    private fun nextCloudSessionEpoch(): Long = cloudSessionEpochFlow.updateAndGet { it + 1L }
    @Volatile
    private var lastFailedRefreshToken: String? = null
    @Volatile
    private var lastFailedRefreshAtMs: Long = 0L

    // Auto-reconnect & foreground lifecycle state
    @Volatile
    private var userDisconnectedThisSession: Boolean = false
    private val autoConnectTokenSeq = MutableStateFlow(0L)
    private val activeAutoConnectToken = MutableStateFlow(0L)
    @Volatile
    private var activeAutoConnectJobRef: Job? = null
    @Volatile
    private var autoReconnectFailures: Int = 0
    @Volatile
    private var lastAutoReconnectAttemptMs: Long = 0L
    @Volatile
    private var lastAutoFailLogMs: Long = 0L
    @Volatile
    private var lastResumeHintAtMs: Long = 0L
    @Volatile
    private var isAppInForeground: Boolean = true
    @Volatile
    private var backgroundedAtMs: Long = 0L
    @Volatile
    private var wasScanningBeforeBackground: Boolean = false
    @Volatile
    private var lastKnownLocalIp: String? = null

    init {
        startLogDrainLoop()
        startCommandDrainLoop()
        refreshNetworkInfo()
        val loadedSettings = PlatformBridge.loadAppSettings()
        val remembered = PlatformBridge.loadRememberedDevice()
        val savedCloudSession = PlatformBridge.loadCloudSession()
        val irSupported = PlatformBridge.hasIrEmitter
        _uiState.update {
            it.copy(
                settings = loadedSettings,
                rememberedDevice = remembered,
                hasIrEmitter = irSupported,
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
            startDiscovery(autoStarted = true)
        } else {
            appendLog(LogDirection.SYS, "启动自动后台扫描已关闭", "可在设备中心手动扫描或于设置中开启")
        }
        if (loadedSettings.autoReconnectRemembered && remembered != null && isValidIpv4(remembered.ip)) {
            scheduleAutoReconnectLoop(initialDelayMs = 250L, resetBackoff = true)
        }
        if (loadedSettings.autoCheckUpdatesOnLaunch) {
            scope.launch {
                delay(1_200L)
                if (_uiState.value.settings.autoCheckUpdatesOnLaunch) {
                    checkForUpdates(silent = true)
                }
            }
        }
    }

    private fun startLogDrainLoop() {
        scope.launch {
            for (pending in logChannel) {
                val entry = TerminalLogEntry(
                    id = ++logCounter,
                    timeText = PlatformBridge.formatClockTime(PlatformBridge.currentTimeMillis()),
                    direction = pending.direction,
                    summary = pending.summary,
                    raw = pending.raw
                )
                _uiState.update { state ->
                    state.copy(logs = (state.logs + entry).takeLast(300))
                }
            }
        }
    }

    private fun startCommandDrainLoop() {
        scope.launch {
            for (cmd in commandChannel) {
                val session = tcpSession
                if (session == null ||
                    cmd.generation != connectionGen.value ||
                    _uiState.value.connectionState !is ConnectionState.Connected
                ) {
                    continue
                }
                val payloadBytes = cmd.rawCommand.encodeToByteArray().size
                val useEncrypt = !cmd.forcePlaintext && negotiatedCryptoMode == CryptoMode.LegacyAes
                val effectiveMaxPlain = if (useEncrypt) {
                    TcastFraming.MAX_PAYLOAD_SIZE - 16
                } else {
                    TcastFraming.MAX_PAYLOAD_SIZE
                }
                if (payloadBytes > effectiveMaxPlain) {
                    appendLog(LogDirection.ERR, "${cmd.label} 超出协议帧上限", "$payloadBytes > $effectiveMaxPlain bytes")
                    emitToast("指令内容过长，超出协议帧上限")
                    continue
                }
                val logRaw = if (cmd.rawCommand.startsWith("155>>")) {
                    "155>>[已脱敏，长度 ${cmd.rawCommand.length - 5} 字符]"
                } else {
                    cmd.rawCommand
                }
                appendLog(LogDirection.TX, cmd.label, logRaw)
                val result = session.sendCommand(cmd.rawCommand, encrypt = useEncrypt)
                result.onFailure { err ->
                    val msg = err.message ?: "发送失败"
                    appendLog(LogDirection.ERR, "${cmd.label} 异常", msg)
                    emitToast("发送失败：$msg")
                    // If the socket broke mid-command, transition cleanly to Disconnected and schedule auto-reconnect
                    if (session === tcpSession && cmd.generation == connectionGen.value) {
                        scope.launch {
                            handleDeadSession(session, cmd.generation, reason = msg, silentToast = true)
                        }
                    }
                }
                delay(COMMAND_THROTTLE_MS)
            }
        }
    }

    private fun drainPendingCommands() {
        while (commandChannel.tryReceive().isSuccess) {
            // discard queued commands belonging to prior connection
        }
    }

    private fun emitToast(message: String) {
        val nextId = toastSeq.updateAndGet { it + 1L }
        _uiState.update { it.copy(toastEvent = ToastEvent(nextId, message)) }
    }

    fun refreshNetworkInfo() {
        val info = PlatformBridge.getLanNetworkInfo()
        if (!info.localIp.isNullOrBlank()) {
            lastKnownLocalIp = info.localIp
        }
        _uiState.update { it.copy(networkInfo = info) }
    }

    fun clearToast(eventId: Long? = null) {
        _uiState.update { state ->
            if (eventId == null || state.toastEvent?.id == eventId) {
                state.copy(toastEvent = null)
            } else {
                state
            }
        }
    }

    fun clearLanSnapshotPreview() {
        _uiState.update { it.copy(lanSnapshotPreview = null) }
    }

    fun startDiscovery(autoStarted: Boolean = false) {
        stopDiscovery(silent = true)
        val myGen = discoveryGen.updateAndGet { it + 1L }
        refreshNetworkInfo()
        val info = _uiState.value.networkInfo
        _uiState.update { it.copy(isScanning = true) }
        appendLog(
            LogDirection.SYS,
            if (autoStarted) "启动自动后台扫描" else "开始局域网 UDP 广播扫描",
            "localIp=${info.localIp ?: "auto"} broadcast=${info.broadcastIp ?: "255.255.255.255"}:${TcastFraming.UDP_DISCOVERY_PORT}"
        )
        val newSession = PlatformBridge.startUdpDiscovery(
            networkInfo = info,
            onDeviceFound = { device ->
                if (discoveryGen.value != myGen) return@startUdpDiscovery
                val seenAtMs = device.lastSeenMs.takeIf { it > 0L } ?: PlatformBridge.currentTimeMillis()
                scope.launch {
                    offlineJobsMutex.withLock {
                        val prevSeen = lastDeviceSeenAtMs[device.ip] ?: 0L
                        if (seenAtMs >= prevSeen) {
                            lastDeviceSeenAtMs[device.ip] = seenAtMs
                        }
                        offlineRemoveJobs.remove(device.ip)?.cancel()
                    }
                }
                var isNew = false
                var isNewOrReappeared = false
                _uiState.update { state ->
                    val existing = state.devices.associateBy { it.ip }.toMutableMap()
                    val prev = existing[device.ip]
                    isNew = prev == null
                    isNewOrReappeared = prev == null || (seenAtMs - prev.lastSeenMs >= DEVICE_REAPPEAR_THRESHOLD_MS)
                    val merged = device.copy(
                        lastSeenMs = seenAtMs,
                        isManual = prev?.isManual == true,
                        altMac = prev?.altMac.orEmpty()
                    )
                    existing[device.ip] = merged
                    state.copy(devices = existing.values.sortedWith(compareBy<TcastDevice> { it.name }.thenBy { it.ip }))
                }
                if (isNew) {
                    appendLog(
                        LogDirection.RX,
                        "发现设备 ${device.name}",
                        "ip=${device.ip} mac=${device.mac.ifBlank { "-" }} func=${device.functionCode.ifBlank { "-" }}"
                    )
                }
                // If DHCP changed the remembered TV's IP while MAC matches, update and persist immediately
                val remembered = _uiState.value.rememberedDevice
                if (remembered != null &&
                    device.ip.isNotBlank() &&
                    device.ip != remembered.ip &&
                    matchesRememberedByMacOnly(device, remembered)
                ) {
                    val updatedRemembered = remembered.copy(
                        ip = device.ip,
                        name = device.name.ifBlank { remembered.name }
                    )
                    PlatformBridge.saveRememberedDevice(updatedRemembered)
                    _uiState.update { it.copy(rememberedDevice = updatedRemembered) }
                    appendLog(
                        LogDirection.SYS,
                        "检测到记忆设备 IP 变更，已自动更新",
                        "${remembered.ip} -> ${device.ip}"
                    )
                }
                maybeAutoConnect(device, bypassCooldown = isNewOrReappeared)
            },
            onDeviceOffline = { offlineIp ->
                if (offlineIp.isBlank() || discoveryGen.value != myGen) return@startUdpDiscovery
                val offlineAtMs = PlatformBridge.currentTimeMillis()
                scope.launch {
                    offlineJobsMutex.withLock {
                        if (discoveryGen.value != myGen) return@withLock
                        offlineRemoveJobs.remove(offlineIp)?.cancel()
                        lateinit var removeJob: Job
                        removeJob = scope.launch {
                            try {
                                delay(5_000L)
                                if (discoveryGen.value != myGen) return@launch
                                val shouldRemove = offlineJobsMutex.withLock {
                                    val latestSeen = lastDeviceSeenAtMs[offlineIp] ?: 0L
                                    latestSeen <= offlineAtMs
                                }
                                if (!shouldRemove) return@launch
                                _uiState.update { state ->
                                    val remaining = state.devices.filterNot { it.ip == offlineIp && !it.isManual }
                                    state.copy(devices = remaining)
                                }
                                appendLog(LogDirection.SYS, "设备已离线移除", "ip=$offlineIp")
                            } finally {
                                offlineJobsMutex.withLock {
                                    if (offlineRemoveJobs[offlineIp] === removeJob) {
                                        offlineRemoveJobs.remove(offlineIp)
                                    }
                                }
                            }
                        }
                        offlineRemoveJobs[offlineIp] = removeJob
                    }
                }
            },
            onLog = { msg ->
                appendLog(LogDirection.SYS, msg)
            },
            onStopped = {
                if (discoveryGen.value == myGen && _uiState.value.isScanning) {
                    _uiState.update { it.copy(isScanning = false) }
                }
            }
        )
        if (discoveryGen.value != myGen) {
            newSession.stop()
        } else {
            discoverySession = newSession
        }
    }

    fun stopDiscovery(silent: Boolean = false) {
        discoveryGen.updateAndGet { it + 1L }
        discoverySession?.stop()
        discoverySession = null
        scope.launch {
            offlineJobsMutex.withLock {
                offlineRemoveJobs.values.forEach { it.cancel() }
                offlineRemoveJobs.clear()
                lastDeviceSeenAtMs.clear()
            }
        }
        if (_uiState.value.isScanning) {
            _uiState.update { it.copy(isScanning = false) }
            if (!silent) {
                appendLog(LogDirection.SYS, "已停止局域网扫描")
            }
        }
    }

    private fun pruneStaleDiscoveredDevices() {
        val cutoff = PlatformBridge.currentTimeMillis() - STALE_DEVICE_TTL_MS
        _uiState.update { state ->
            val kept = state.devices.filter { it.isManual || it.lastSeenMs >= cutoff }
            if (kept.size == state.devices.size) state else state.copy(devices = kept)
        }
    }

    private fun cancelActiveAutoConnect() {
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        val inFlight = activeAutoConnectJobRef
        activeAutoConnectJobRef = null
        activeAutoConnectToken.value = 0L
        inFlight?.cancel()
    }

    fun forgetRememberedDevice() {
        PlatformBridge.clearRememberedDevice()
        cancelActiveAutoConnect()
        autoReconnectFailures = 0
        lastAutoReconnectAttemptMs = 0L
        _uiState.update { it.copy(rememberedDevice = null) }
        emitToast("已清除记忆设备，下次不会自动回连")
        appendLog(LogDirection.SYS, "已清除记忆设备")
    }

    private fun mergeDeviceMacs(device: TcastDevice, handshake: TvHandshakeInfo): TcastDevice {
        val primaryMac = handshake.activeMac.ifBlank { handshake.mac }.ifBlank { device.mac }
        val primaryNorm = TcastDevice.normalizeMac(primaryMac)
        val altCandidates = listOf(device.mac, device.altMac, handshake.mac, handshake.activeMac)
        val altMac = altCandidates.firstOrNull { cand ->
            val norm = TcastDevice.normalizeMac(cand)
            norm.isNotEmpty() && norm != primaryNorm
        }.orEmpty()
        return device.copy(mac = primaryMac, altMac = altMac)
    }

    private fun matchesRememberedByMacOnly(discovered: TcastDevice, remembered: TcastDevice): Boolean {
        val dMacs = discovered.allNormalizedMacs()
        val rMacs = remembered.allNormalizedMacs()
        return dMacs.isNotEmpty() && rMacs.isNotEmpty() && dMacs.any { it in rMacs }
    }

    private fun matchesRemembered(discovered: TcastDevice, remembered: TcastDevice): Boolean {
        val dMacs = discovered.allNormalizedMacs()
        val rMacs = remembered.allNormalizedMacs()
        if (dMacs.isNotEmpty() && rMacs.isNotEmpty()) {
            return dMacs.any { it in rMacs }
        }
        if (discovered.ip.isNotBlank() && discovered.ip == remembered.ip) {
            return true
        }
        return discovered.name.isNotBlank() && discovered.name == remembered.name
    }

    private fun autoReconnectDelayMs(failures: Int): Long = when {
        failures <= 0 -> 2_000L
        failures == 1 -> 3_000L
        failures == 2 -> 6_000L
        failures == 3 -> 10_000L
        else -> 15_000L
    }

    private fun maybeAutoConnect(discovered: TcastDevice, bypassCooldown: Boolean = false) {
        if (!isAppInForeground) return
        if (!_uiState.value.settings.autoReconnectRemembered) return
        val remembered = _uiState.value.rememberedDevice ?: return
        if (!matchesRemembered(discovered, remembered)) return
        if (userDisconnectedThisSession) return
        if (_uiState.value.isWakingTv) return

        val currentState = _uiState.value.connectionState
        if (currentState is ConnectionState.Connected || currentState is ConnectionState.Connecting) return

        val now = PlatformBridge.currentTimeMillis()
        if (bypassCooldown) {
            autoReconnectFailures = 0
        } else {
            val minCooldown = autoReconnectDelayMs(autoReconnectFailures)
            if (lastAutoReconnectAttemptMs > 0L && now - lastAutoReconnectAttemptMs < minCooldown) {
                return
            }
        }
        val myToken = autoConnectTokenSeq.updateAndGet { it + 1L }
        if (!activeAutoConnectToken.compareAndSet(0L, myToken)) return

        lastAutoReconnectAttemptMs = now
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        appendLog(
            LogDirection.SYS,
            "匹配到记忆设备，正在自动回连：${discovered.name}",
            "ip=${discovered.ip} mac=${discovered.mac.ifBlank { "-" }}"
        )
        val mergedTarget = discovered.copy(
            altMac = discovered.altMac.ifBlank { remembered.altMac }
        )
        val job = startConnectInternal(
            device = mergedTarget,
            isAuto = true,
            silentConnecting = !bypassCooldown && autoReconnectFailures > 0
        )
        activeAutoConnectJobRef = job
        job.invokeOnCompletion { cause ->
            if (activeAutoConnectJobRef === job) {
                activeAutoConnectJobRef = null
            }
            activeAutoConnectToken.compareAndSet(myToken, 0L)
            if (cause !is CancellationException &&
                isAppInForeground &&
                !userDisconnectedThisSession &&
                _uiState.value.connectionState !is ConnectionState.Connected &&
                _uiState.value.settings.autoReconnectRemembered &&
                _uiState.value.rememberedDevice != null
            ) {
                scheduleAutoReconnectLoop(initialDelayMs = autoReconnectDelayMs(autoReconnectFailures))
            }
        }
    }

    private fun scheduleAutoReconnectLoop(initialDelayMs: Long = 0L, resetBackoff: Boolean = false) {
        if (resetBackoff) {
            autoReconnectFailures = 0
            lastAutoReconnectAttemptMs = 0L
        }
        if (!isAppInForeground || userDisconnectedThisSession) return
        val state = _uiState.value
        if (!state.settings.autoReconnectRemembered) return
        val remembered = state.rememberedDevice ?: return
        if (!isValidIpv4(remembered.ip)) return
        if (state.connectionState is ConnectionState.Connected) return

        autoReconnectJob?.cancel()
        autoReconnectJob = scope.launch {
            if (initialDelayMs > 0L) {
                delay(initialDelayMs)
            }
            while (isActive && isAppInForeground && !userDisconnectedThisSession) {
                val snapshot = _uiState.value
                if (!snapshot.settings.autoReconnectRemembered) break
                val target = snapshot.rememberedDevice ?: break
                if (!isValidIpv4(target.ip)) break
                if (snapshot.connectionState is ConnectionState.Connected) break

                if (snapshot.isWakingTv || snapshot.connectionState is ConnectionState.Connecting) {
                    delay(autoReconnectDelayMs(autoReconnectFailures))
                    continue
                }

                val now = PlatformBridge.currentTimeMillis()
                val minInterval = autoReconnectDelayMs(autoReconnectFailures)
                val elapsed = (now - lastAutoReconnectAttemptMs).coerceAtLeast(0L)
                if (lastAutoReconnectAttemptMs > 0L && elapsed < minInterval) {
                    delay((minInterval - elapsed).coerceAtLeast(250L))
                    continue
                }

                val myToken = autoConnectTokenSeq.updateAndGet { it + 1L }
                if (!activeAutoConnectToken.compareAndSet(0L, myToken)) {
                    delay(1_000L)
                    continue
                }

                val discoveredMatch = snapshot.devices.firstOrNull { matchesRemembered(it, target) }
                val preferred = if (discoveredMatch != null) {
                    discoveredMatch.copy(altMac = discoveredMatch.altMac.ifBlank { target.altMac })
                } else {
                    target
                }
                lastAutoReconnectAttemptMs = PlatformBridge.currentTimeMillis()
                val job = startConnectInternal(
                    device = preferred,
                    isAuto = true,
                    silentConnecting = autoReconnectFailures > 0
                )
                activeAutoConnectJobRef = job
                try {
                    job.join()
                } finally {
                    if (!isActive) {
                        job.cancel()
                    }
                    if (activeAutoConnectJobRef === job) {
                        activeAutoConnectJobRef = null
                    }
                    activeAutoConnectToken.compareAndSet(myToken, 0L)
                }
                if (_uiState.value.connectionState is ConnectionState.Connected) break
                delay(autoReconnectDelayMs(autoReconnectFailures))
            }
        }
    }

    private fun onUnexpectedDisconnect() {
        if (!isAppInForeground || userDisconnectedThisSession) return
        val state = _uiState.value
        if (state.settings.autoScanOnLaunch && !state.isScanning) {
            startDiscovery(autoStarted = true)
        }
        if (state.settings.autoReconnectRemembered && state.rememberedDevice != null) {
            scheduleAutoReconnectLoop(initialDelayMs = 1_500L, resetBackoff = true)
        }
    }

    private suspend fun probeActiveSession(
        session: TcpSession,
        generation: Long,
        logPrefix: String
    ) {
        if (tcpSession !== session || generation != connectionGen.value) return
        val useEncrypt = negotiatedCryptoMode == CryptoMode.LegacyAes

        // Stage 1: send lightweight 150>> IsOnline heartbeat and wait for any RX
        val seqBeforeStage1 = rxSeq.value
        val stage1Send = session.sendCommand(TcastFraming.HEARTBEAT_COMMAND, encrypt = useEncrypt)
        if (stage1Send.isFailure) {
            val errMsg = stage1Send.exceptionOrNull()?.message ?: "连接已失效"
            appendLog(LogDirection.ERR, "$logPrefix 探活发送失败，立即触发重连", errMsg)
            handleDeadSession(session, generation, reason = errMsg, silentToast = true)
            return
        }
        val stage1Ack = withTimeoutOrNull(PROBE_HEARTBEAT_WAIT_MS) {
            rxSeq.first { it > seqBeforeStage1 }
        }
        if (stage1Ack != null) {
            appendLog(LogDirection.SYS, "$logPrefix 探活正常 (150>>)")
            return
        }
        if (tcpSession !== session || generation != connectionGen.value) return

        // Stage 2: fallback to 159>> (universally answered by all TCL TV firmware without TV toast)
        val seqBeforeStage2 = rxSeq.value
        val stage2Send = session.sendCommand(TcastFraming.HANDSHAKE_COMMAND, encrypt = false)
        if (stage2Send.isFailure) {
            val errMsg = stage2Send.exceptionOrNull()?.message ?: "连接已失效"
            appendLog(LogDirection.ERR, "$logPrefix 探活发送失败，立即触发重连", errMsg)
            handleDeadSession(session, generation, reason = errMsg, silentToast = true)
            return
        }
        val stage2Ack = withTimeoutOrNull(PROBE_HANDSHAKE_WAIT_MS) {
            rxSeq.first { it > seqBeforeStage2 }
        }
        if (stage2Ack != null) {
            appendLog(LogDirection.SYS, "$logPrefix 探活正常 (159>>)")
            return
        }
        if (tcpSession !== session || generation != connectionGen.value) return

        appendLog(LogDirection.ERR, "$logPrefix 探活超时无响应，判定半开/失效连接", "即将断开并自动重连")
        handleDeadSession(session, generation, reason = "连接探活无响应", silentToast = true)
    }

    private fun handleLanChangedDisconnect(
        activeGen: Long,
        prevIp: String?,
        currIp: String?,
        reasonTitle: String
    ) {
        val shouldAutoReconnect = !userDisconnectedThisSession &&
            _uiState.value.settings.autoReconnectRemembered &&
            _uiState.value.rememberedDevice != null &&
            !currIp.isNullOrBlank()
        appendLog(
            LogDirection.SYS,
            if (shouldAutoReconnect) "$reasonTitle，正在重新连接电视" else "$reasonTitle，已断开旧连接",
            "localIp: ${prevIp ?: "-"} -> ${currIp ?: "离线"}"
        )
        foregroundProbeJob?.cancel()
        foregroundProbeJob = null
        // Use an independent coroutine so subsequent probes or background transitions cannot cancel mandatory disconnect cleanup
        scope.launch {
            var didDisconnect = false
            connectMutex.withLock {
                if (activeGen == connectionGen.value && tcpSession != null) {
                    disconnectInternal(silent = true, byUser = false)
                    didDisconnect = true
                }
            }
            if (didDisconnect && !shouldAutoReconnect) {
                emitToast(if (currIp.isNullOrBlank()) "局域网已断开，电视连接已关闭" else "局域网已变更，电视连接已断开")
            }
            if (shouldAutoReconnect && isAppInForeground) {
                scheduleAutoReconnectLoop(initialDelayMs = 150L, resetBackoff = true)
            }
        }
    }

    fun onAppBackground() {
        if (!isAppInForeground) return
        isAppInForeground = false
        backgroundedAtMs = PlatformBridge.currentTimeMillis()
        wasScanningBeforeBackground = _uiState.value.isScanning
        foregroundProbeJob?.cancel()
        foregroundProbeJob = null
        cancelActiveAutoConnect()
        if (wasScanningBeforeBackground) {
            stopDiscovery(silent = true)
        }
        appendLog(LogDirection.SYS, "应用切入后台，已暂停扫描与自动重连轮询")
    }

    fun onAppForeground() {
        if (isAppInForeground) return
        isAppInForeground = true
        val awayMs = if (backgroundedAtMs > 0L) {
            (PlatformBridge.currentTimeMillis() - backgroundedAtMs).coerceAtLeast(0L)
        } else {
            0L
        }
        pruneStaleDiscoveredDevices()
        val prevIp = lastKnownLocalIp
        refreshNetworkInfo()
        val currIp = _uiState.value.networkInfo.localIp
        autoReconnectFailures = 0
        lastAutoReconnectAttemptMs = 0L

        val state = _uiState.value
        if ((wasScanningBeforeBackground || state.settings.autoScanOnLaunch) && !state.isScanning) {
            startDiscovery(autoStarted = true)
        }

        val connected = _uiState.value.connectionState as? ConnectionState.Connected
        if (connected != null) {
            val activeSession = tcpSession
            val activeGen = connectionGen.value
            val ipChanged = prevIp != null && currIp != null && prevIp != currIp
            when {
                currIp.isNullOrBlank() -> {
                    lastKnownLocalIp = null
                    handleLanChangedDisconnect(activeGen, prevIp, null, "回到前台检测到局域网已断开")
                }
                ipChanged || activeSession == null -> {
                    handleLanChangedDisconnect(activeGen, prevIp, currIp, "回到前台检测到局域网变更")
                }
                awayMs >= 2_000L -> {
                    foregroundProbeJob?.cancel()
                    foregroundProbeJob = scope.launch {
                        probeActiveSession(activeSession, activeGen, logPrefix = "回到前台")
                    }
                }
            }
        } else if (!userDisconnectedThisSession &&
            state.settings.autoReconnectRemembered &&
            state.rememberedDevice != null &&
            !currIp.isNullOrBlank()
        ) {
            appendLog(LogDirection.SYS, "回到前台，立即尝试自动回连记忆设备", state.rememberedDevice.ip)
            scheduleAutoReconnectLoop(initialDelayMs = 150L, resetBackoff = true)
        }
    }

    fun onForegroundResumeHint() {
        if (!isAppInForeground) {
            onAppForeground()
            return
        }
        val now = PlatformBridge.currentTimeMillis()
        if (now - lastResumeHintAtMs < RESUME_HINT_COOLDOWN_MS) return
        lastResumeHintAtMs = now

        val prevIp = lastKnownLocalIp
        refreshNetworkInfo()
        val currIp = _uiState.value.networkInfo.localIp
        val connected = _uiState.value.connectionState as? ConnectionState.Connected
        if (connected != null) {
            val activeSession = tcpSession
            val activeGen = connectionGen.value
            val ipChanged = prevIp != null && currIp != null && prevIp != currIp
            when {
                currIp.isNullOrBlank() -> {
                    lastKnownLocalIp = null
                    handleLanChangedDisconnect(activeGen, prevIp, null, "检测到局域网已断开")
                }
                ipChanged || activeSession == null -> {
                    handleLanChangedDisconnect(activeGen, prevIp, currIp, "检测到局域网变更")
                }
                now - lastRxAtMs >= 5_000L -> {
                    foregroundProbeJob?.cancel()
                    foregroundProbeJob = scope.launch {
                        probeActiveSession(activeSession, activeGen, logPrefix = "窗口激活")
                    }
                }
            }
        } else if (!userDisconnectedThisSession &&
            _uiState.value.settings.autoReconnectRemembered &&
            _uiState.value.rememberedDevice != null &&
            !currIp.isNullOrBlank()
        ) {
            scheduleAutoReconnectLoop(initialDelayMs = 150L, resetBackoff = true)
        }
    }

    fun onNetworkLost() {
        lastKnownLocalIp = null
        refreshNetworkInfo()
        val currIp = _uiState.value.networkInfo.localIp
        if (!currIp.isNullOrBlank()) return
        val connected = _uiState.value.connectionState as? ConnectionState.Connected ?: return
        val activeSession = tcpSession
        val activeGen = connectionGen.value
        appendLog(LogDirection.ERR, "系统局域网已断开", "目标设备=${connected.device.name} (${connected.device.ip})")
        foregroundProbeJob?.cancel()
        foregroundProbeJob = null
        scope.launch {
            handleDeadSession(activeSession, activeGen, reason = "局域网已断开", silentToast = !isAppInForeground)
        }
    }

    fun onNetworkAvailable() {
        if (!isAppInForeground) return
        pruneStaleDiscoveredDevices()
        val prevIp = lastKnownLocalIp
        refreshNetworkInfo()
        val currIp = _uiState.value.networkInfo.localIp
        val ipChanged = prevIp != null && currIp != null && prevIp != currIp
        val becameOnline = prevIp == null && !currIp.isNullOrBlank()
        val state = _uiState.value

        if (ipChanged || becameOnline || (state.settings.autoScanOnLaunch && !state.isScanning)) {
            if (state.isScanning || state.settings.autoScanOnLaunch) {
                startDiscovery(autoStarted = true)
            }
        }

        val connected = _uiState.value.connectionState as? ConnectionState.Connected
        if (connected != null) {
            val activeSession = tcpSession
            val activeGen = connectionGen.value
            if (ipChanged || activeSession == null) {
                handleLanChangedDisconnect(activeGen, prevIp, currIp, "检测到 Wi-Fi/局域网切换")
            } else {
                // Even if DHCP re-assigned the same IP after a Wi-Fi drop, verify the socket with a real RX probe
                foregroundProbeJob?.cancel()
                foregroundProbeJob = scope.launch {
                    probeActiveSession(activeSession, activeGen, logPrefix = "局域网恢复")
                }
            }
        } else if (!userDisconnectedThisSession &&
            state.settings.autoReconnectRemembered &&
            state.rememberedDevice != null &&
            !currIp.isNullOrBlank()
        ) {
            appendLog(LogDirection.SYS, "检测到局域网已恢复，尝试自动回连记忆设备", state.rememberedDevice.ip)
            scheduleAutoReconnectLoop(initialDelayMs = 250L, resetBackoff = true)
        }
    }

    fun addManualDeviceAndConnect(ip: String, name: String) {
        val cleanIp = ip.trim()
        if (!isValidIpv4(cleanIp)) {
            emitToast("请输入有效的 IPv4 地址（例如 192.168.1.88）")
            return
        }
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

    fun removeManualDevice(ip: String) {
        val connectedIp = (_uiState.value.connectionState as? ConnectionState.Connected)?.device?.ip
        if (connectedIp == ip) {
            disconnect()
        }
        _uiState.update { state ->
            state.copy(devices = state.devices.filterNot { it.ip == ip && it.isManual })
        }
        emitToast("已移除手动设备 $ip")
    }

    private fun isValidIpv4(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.all { it.isDigit() } && (part.toIntOrNull() in 0..255)
        }
    }

    fun connect(device: TcastDevice, isAuto: Boolean = false) {
        if (!isAuto) {
            userDisconnectedThisSession = false
            autoReconnectFailures = 0
            lastAutoReconnectAttemptMs = 0L
            wakeTvJob?.cancel()
            cancelActiveAutoConnect()
            startConnectInternal(device = device, isAuto = false, silentConnecting = false)
            return
        }
        val myToken = autoConnectTokenSeq.updateAndGet { it + 1L }
        if (!activeAutoConnectToken.compareAndSet(0L, myToken)) return
        val job = startConnectInternal(device = device, isAuto = true, silentConnecting = autoReconnectFailures > 0)
        activeAutoConnectJobRef = job
        job.invokeOnCompletion {
            if (activeAutoConnectJobRef === job) {
                activeAutoConnectJobRef = null
            }
            activeAutoConnectToken.compareAndSet(myToken, 0L)
        }
    }

    private fun startConnectInternal(
        device: TcastDevice,
        isAuto: Boolean,
        silentConnecting: Boolean
    ): Job {
        val myGen = connectionGen.updateAndGet { it + 1L }
        connectJob?.cancel()
        val job = scope.launch {
            connectMutex.withLock {
                connectAndHandshakeLocked(
                    device = device,
                    myGen = myGen,
                    isAuto = isAuto,
                    isWakeProbe = false,
                    connectTimeoutMs = if (isAuto) AUTO_TCP_CONNECT_TIMEOUT_MS else TCP_CONNECT_TIMEOUT_MS,
                    handshakeTimeoutMs = if (isAuto) AUTO_HANDSHAKE_TIMEOUT_MS else HANDSHAKE_TIMEOUT_MS,
                    silentConnecting = silentConnecting
                )
            }
        }
        connectJob = job
        return job
    }

    private suspend fun CoroutineScope.connectAndHandshakeLocked(
        device: TcastDevice,
        myGen: Long,
        isAuto: Boolean,
        isWakeProbe: Boolean,
        connectTimeoutMs: Int,
        handshakeTimeoutMs: Long,
        silentConnecting: Boolean = false
    ): Boolean {
        if (myGen != connectionGen.value) return false
        if (isAuto && (!isAppInForeground ||
                userDisconnectedThisSession ||
                !_uiState.value.settings.autoReconnectRemembered ||
                _uiState.value.rememberedDevice == null)
        ) {
            return false
        }
        var establishedSession: TcpSession? = null
        try {
            disconnectInternal(silent = true, byUser = false)
            negotiatedCryptoMode = CryptoMode.Plain
            if (!silentConnecting) {
                _uiState.update {
                    it.copy(connectionState = ConnectionState.Connecting(device.ip, device.name))
                }
                appendLog(
                    LogDirection.SYS,
                    when {
                        isWakeProbe -> "尝试直连 TCP 6553 唤醒电视"
                        isAuto -> "自动回连 TCP 长连接"
                        else -> "正在建立 TCP 长连接"
                    },
                    "${device.ip}:${TcastFraming.TCP_CONTROL_PORT}"
                )
            }

            val handshakeWaiter = CompletableDeferred<TcastCommands.ParsedResponse.Handshake>()
            pendingHandshake = handshakeWaiter

            val result = PlatformBridge.connectTcp(
                ip = device.ip,
                port = TcastFraming.TCP_CONTROL_PORT,
                connectTimeoutMs = connectTimeoutMs,
                onMessage = { raw ->
                    if (myGen == connectionGen.value) {
                        handleIncomingMessage(device, myGen, raw)
                    }
                },
                onDisconnected = { reason ->
                    // Complete handshake exceptionally instead of cancel so autoReconnectFailures updates
                    if (!handshakeWaiter.isCompleted) {
                        handshakeWaiter.completeExceptionally(IllegalStateException(reason))
                    }
                    scope.launch {
                        handleDeadSession(
                            session = tcpSession,
                            generation = myGen,
                            reason = reason,
                            silentToast = !isAppInForeground
                        )
                    }
                },
                onLog = { msg ->
                    if (!silentConnecting) {
                        appendLog(LogDirection.SYS, msg)
                    }
                }
            )

            if (!isActive || myGen != connectionGen.value) {
                result.getOrNull()?.close()
                return false
            }

            val session = result.getOrElse { err ->
                pendingHandshake = null
                val msg = err.message ?: "无法连接到 ${device.ip}:${TcastFraming.TCP_CONTROL_PORT}"
                if (isAuto && !isWakeProbe) autoReconnectFailures++
                _uiState.update {
                    it.copy(
                        connectionState = if (isAuto || isWakeProbe) {
                            ConnectionState.Disconnected
                        } else {
                            ConnectionState.Error(msg, device.ip)
                        }
                    )
                }
                if (!isAuto && !isWakeProbe) emitToast("连接失败：$msg")
                val now = PlatformBridge.currentTimeMillis()
                val shouldLog = !silentConnecting || (now - lastAutoFailLogMs >= AUTO_FAIL_LOG_THROTTLE_MS)
                if (shouldLog) {
                    if (silentConnecting) lastAutoFailLogMs = now
                    appendLog(
                        if (isWakeProbe || silentConnecting) LogDirection.SYS else LogDirection.ERR,
                        when {
                            isWakeProbe -> "直连 6553 不可达，准备回退红外/WOL"
                            isAuto -> "自动回连暂未连通（将按退避间隔继续尝试）"
                            else -> "TCP 连接失败"
                        },
                        msg
                    )
                }
                return false
            }

            if (silentConnecting) {
                _uiState.update {
                    it.copy(connectionState = ConnectionState.Connecting(device.ip, device.name))
                }
            }
            establishedSession = session
            tcpSession = session
            appendLog(LogDirection.TX, "发送 159 协议握手包", TcastFraming.HANDSHAKE_COMMAND)
            val sendResult = session.sendCommand(TcastFraming.HANDSHAKE_COMMAND, encrypt = false)
            if (sendResult.isFailure) {
                val err = sendResult.exceptionOrNull()?.message ?: "握手发送失败"
                failConnect(session, device, err, isAuto = isAuto, isWakeProbe = isWakeProbe, logTitle = "159 握手发送失败")
                establishedSession = null
                return false
            }

            val handshake = try {
                withTimeoutOrNull(handshakeTimeoutMs) {
                    handshakeWaiter.await()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failConnect(
                    session = session,
                    device = device,
                    err = e.message ?: "握手期间电视断开连接",
                    isAuto = isAuto,
                    isWakeProbe = isWakeProbe,
                    logTitle = "159 握手中断"
                )
                establishedSession = null
                return false
            }
            pendingHandshake = null

            if (handshake == null) {
                val timeoutSec = (handshakeTimeoutMs / 1000L).coerceAtLeast(1L)
                failConnect(
                    session = session,
                    device = device,
                    err = "等待电视 159 握手响应超时 (${timeoutSec}s)",
                    isAuto = isAuto,
                    isWakeProbe = isWakeProbe,
                    logTitle = "159 握手超时"
                )
                establishedSession = null
                return false
            }

            negotiatedCryptoMode = handshake.cryptoMode
            session.setCryptoMode(handshake.cryptoMode)
            autoReconnectFailures = 0
            lastRxAtMs = PlatformBridge.currentTimeMillis()
            tvRepliedToHeartbeat = false
            val effectiveDevice = mergeDeviceMacs(device, handshake.info)
            PlatformBridge.saveRememberedDevice(effectiveDevice)
            _uiState.update {
                it.copy(
                    rememberedDevice = effectiveDevice,
                    connectionState = ConnectionState.Connected(
                        device = effectiveDevice,
                        cryptoMode = negotiatedCryptoMode,
                        handshakeInfo = handshake.raw,
                        handshake = handshake.info
                    )
                )
            }
            if (!isWakeProbe) {
                emitToast(
                    if (isAuto) "已自动回连 ${effectiveDevice.name}"
                    else "已连接 ${effectiveDevice.name}（${negotiatedCryptoMode.label}）"
                )
            }
            appendLog(
                LogDirection.SYS,
                "159 握手成功，已记忆设备",
                buildString {
                    append("${effectiveDevice.name} (${effectiveDevice.ip}) · 加密模式=${negotiatedCryptoMode.label}")
                    if (handshake.info.tvDeviceId.isNotBlank()) {
                        append(" · tvDeviceId=${handshake.info.tvDeviceId}")
                    }
                    if (handshake.info.clientType.isNotBlank()) {
                        append(" · 机型=${handshake.info.clientType}")
                    }
                }
            )

            val phoneName = effectiveDeviceName()
            sendRawCommand(
                rawCommand = TcastCommands.promptPhoneConnected(phoneName),
                label = "通知电视手机已连接 ($phoneName)"
            )

            startHeartbeatLoop(session, myGen)
            return true
        } catch (ce: CancellationException) {
            establishedSession?.let {
                if (tcpSession === it) tcpSession = null
                it.close()
            }
            pendingHandshake?.cancel()
            pendingHandshake = null
            throw ce
        }
    }

    private fun failConnect(
        session: TcpSession,
        device: TcastDevice,
        err: String,
        isAuto: Boolean,
        isWakeProbe: Boolean = false,
        logTitle: String
    ) {
        // Invalidate current generation so any queued onDisconnected callback cannot overwrite Error state
        connectionGen.updateAndGet { it + 1L }
        pendingHandshake = null
        if (tcpSession === session) tcpSession = null
        session.close()
        val silent = isAuto || isWakeProbe
        if (isAuto && !isWakeProbe) autoReconnectFailures++
        _uiState.update {
            it.copy(
                connectionState = if (silent) ConnectionState.Disconnected else ConnectionState.Error(err, device.ip)
            )
        }
        if (!silent) emitToast("$logTitle：$err")
        appendLog(if (isWakeProbe) LogDirection.SYS else LogDirection.ERR, logTitle, err)
    }

    fun disconnect() {
        userDisconnectedThisSession = true
        wakeTvJob?.cancel()
        cancelActiveAutoConnect()
        foregroundProbeJob?.cancel()
        foregroundProbeJob = null
        val myGen = connectionGen.updateAndGet { it + 1L }
        connectJob?.cancel()
        connectJob = scope.launch {
            connectMutex.withLock {
                if (myGen != connectionGen.value) return@withLock
                disconnectInternal(silent = false, byUser = true)
            }
        }
    }

    private suspend fun handleDeadSession(
        session: TcpSession?,
        generation: Long,
        reason: String,
        silentToast: Boolean
    ) {
        var didDisconnect = false
        connectMutex.withLock {
            if (generation != connectionGen.value) return@withLock
            val current = tcpSession ?: return@withLock
            if (session != null && current !== session) return@withLock
            pendingHandshake?.cancel()
            pendingHandshake = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            tvAppsTimeoutJob?.cancel()
            tvAppsTimeoutJob = null
            tcpSession = null
            current.close()
            drainPendingCommands()
            failActiveApkPushes()
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.Disconnected,
                    tvApps = emptyList(),
                    isLoadingTvApps = false
                )
            }
            didDisconnect = true
        }
        if (didDisconnect) {
            if (!silentToast) {
                emitToast("设备连接已断开：$reason")
            }
            appendLog(LogDirection.ERR, "TCP 连接已断开", reason)
            onUnexpectedDisconnect()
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
        tvAppsTimeoutJob?.cancel()
        tvAppsTimeoutJob = null
        val old = tcpSession
        tcpSession = null
        old?.close()
        drainPendingCommands()
        failActiveApkPushes()
        negotiatedCryptoMode = CryptoMode.Plain
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.Disconnected,
                tvApps = emptyList(),
                isLoadingTvApps = false
            )
        }
        if (!silent) {
            emitToast("已断开设备连接")
            appendLog(LogDirection.SYS, "主动断开 TCP 连接（本次会话暂停自动回连）")
        }
    }

    private fun startHeartbeatLoop(session: TcpSession, generation: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            var consecutiveFailures = 0
            while (isActive && tcpSession === session && generation == connectionGen.value) {
                delay(HEARTBEAT_INTERVAL_MS)
                if (tcpSession !== session || generation != connectionGen.value) break
                val seqBeforeSend = rxSeq.value
                val useEncrypt = negotiatedCryptoMode == CryptoMode.LegacyAes
                val res = session.sendCommand(TcastFraming.HEARTBEAT_COMMAND, encrypt = useEncrypt)
                if (res.isSuccess) {
                    consecutiveFailures = 0
                    appendLog(LogDirection.TX, "心跳保活", TcastFraming.HEARTBEAT_COMMAND)
                    val silenceMs = PlatformBridge.currentTimeMillis() - lastRxAtMs
                    if (tvRepliedToHeartbeat && silenceMs >= HEARTBEAT_RX_TIMEOUT_MS) {
                        // Give the just-sent 150>> a real round-trip window (handles resume after >=16s OS sleep)
                        val hbAck = withTimeoutOrNull(PROBE_HEARTBEAT_WAIT_MS) {
                            rxSeq.first { it > seqBeforeSend }
                        }
                        if (hbAck == null && tcpSession === session && generation == connectionGen.value) {
                            val seqBeforeFallback = rxSeq.value
                            val fallbackRes = session.sendCommand(TcastFraming.HANDSHAKE_COMMAND, encrypt = false)
                            val fallbackAck = if (fallbackRes.isSuccess) {
                                withTimeoutOrNull(PROBE_HANDSHAKE_WAIT_MS) {
                                    rxSeq.first { it > seqBeforeFallback }
                                }
                            } else {
                                null
                            }
                            if (fallbackAck == null && tcpSession === session && generation == connectionGen.value) {
                                handleDeadSession(
                                    session = session,
                                    generation = generation,
                                    reason = "电视心跳无响应",
                                    silentToast = !isAppInForeground
                                )
                                break
                            }
                        }
                    } else if (!tvRepliedToHeartbeat && silenceMs >= LEGACY_SILENCE_PROBE_MS) {
                        val seqBeforeProbe = rxSeq.value
                        val probeRes = session.sendCommand(TcastFraming.HANDSHAKE_COMMAND, encrypt = false)
                        val ack = if (probeRes.isSuccess) {
                            withTimeoutOrNull(PROBE_HANDSHAKE_WAIT_MS) {
                                rxSeq.first { it > seqBeforeProbe }
                            }
                        } else {
                            null
                        }
                        if (ack == null && tcpSession === session && generation == connectionGen.value) {
                            handleDeadSession(
                                session = session,
                                generation = generation,
                                reason = "电视长时间无响应",
                                silentToast = !isAppInForeground
                            )
                            break
                        }
                    }
                } else {
                    consecutiveFailures++
                    appendLog(LogDirection.ERR, "心跳保活失败 ($consecutiveFailures)", res.exceptionOrNull()?.message.orEmpty())
                    if (consecutiveFailures >= 2 && tcpSession === session && generation == connectionGen.value) {
                        handleDeadSession(
                            session = session,
                            generation = generation,
                            reason = "电视心跳超时",
                            silentToast = !isAppInForeground
                        )
                        break
                    }
                }
            }
        }
    }

    private fun handleIncomingMessage(device: TcastDevice, generation: Long, raw: String) {
        if (generation != connectionGen.value) return
        lastRxAtMs = PlatformBridge.currentTimeMillis()
        if (raw.trimStart().startsWith("150>>")) {
            tvRepliedToHeartbeat = true
        }
        rxSeq.update { it + 1L }
        appendLog(LogDirection.RX, "收到电视响应", raw)
        when (val parsed = TcastCommands.parseResponse(raw)) {
            is TcastCommands.ParsedResponse.Handshake -> {
                val activeSession = tcpSession ?: return
                negotiatedCryptoMode = parsed.cryptoMode
                activeSession.setCryptoMode(parsed.cryptoMode)
                val waiter = pendingHandshake
                if (waiter != null && !waiter.isCompleted) {
                    waiter.complete(parsed)
                } else {
                    val prevConnected = _uiState.value.connectionState as? ConnectionState.Connected
                    if (prevConnected != null) {
                        val updatedDevice = mergeDeviceMacs(prevConnected.device, parsed.info)
                        val updatedRemembered = _uiState.value.rememberedDevice?.let { rem ->
                            if (matchesRemembered(updatedDevice, rem)) {
                                mergeDeviceMacs(rem.copy(ip = updatedDevice.ip, name = updatedDevice.name), parsed.info)
                            } else {
                                rem
                            }
                        }
                        if (updatedRemembered != null && updatedRemembered != _uiState.value.rememberedDevice) {
                            PlatformBridge.saveRememberedDevice(updatedRemembered)
                        }
                        _uiState.update {
                            it.copy(
                                rememberedDevice = updatedRemembered ?: it.rememberedDevice,
                                connectionState = ConnectionState.Connected(
                                    device = updatedDevice,
                                    cryptoMode = parsed.cryptoMode,
                                    handshakeInfo = parsed.raw,
                                    handshake = parsed.info
                                )
                            )
                        }
                    }
                }
            }
            is TcastCommands.ParsedResponse.AppList -> {
                tvAppsTimeoutJob?.cancel()
                _uiState.update {
                    it.copy(tvApps = parsed.apps.distinctBy { app -> app.packageName }, isLoadingTvApps = false)
                }
                appendLog(LogDirection.SYS, "更新电视已装应用列表", "共 ${parsed.apps.size} 个应用")
            }
            is TcastCommands.ParsedResponse.AppProgress -> {
                val hasMd5 = parsed.md5.isNotBlank()
                var matchedIds = emptyList<String>()
                _uiState.update { state ->
                    val ids = mutableListOf<String>()
                    val hasActivePkgMatch = !hasMd5 && parsed.pkgName.isNotBlank() && state.localApks.any {
                        it.packageName.equals(parsed.pkgName, ignoreCase = true) &&
                            (it.status == ApkPushStatus.Serving ||
                                it.status == ApkPushStatus.Downloading ||
                                it.status == ApkPushStatus.Installing)
                    }
                    val updated = state.localApks.map { item ->
                        val matched = if (hasMd5) {
                            item.md5.equals(parsed.md5, ignoreCase = true)
                        } else if (parsed.pkgName.isNotBlank() && item.packageName.equals(parsed.pkgName, ignoreCase = true)) {
                            !hasActivePkgMatch ||
                                item.status == ApkPushStatus.Serving ||
                                item.status == ApkPushStatus.Downloading ||
                                item.status == ApkPushStatus.Installing
                        } else {
                            false
                        }
                        if (matched) {
                            ids.add(item.id)
                            item.copy(status = parsed.status, progress = parsed.progress)
                        } else {
                            item
                        }
                    }
                    matchedIds = ids
                    state.copy(localApks = updated)
                }
                if (matchedIds.isNotEmpty()) {
                    when (parsed.status) {
                        ApkPushStatus.Installed, ApkPushStatus.Failed -> {
                            matchedIds.forEach { cancelApkWatchdog(it) }
                        }
                        ApkPushStatus.Downloading, ApkPushStatus.Installing -> {
                            // Reset inactivity watchdog whenever TV reports fresh progress
                            matchedIds.forEach { scheduleApkWatchdog(it) }
                        }
                        else -> Unit
                    }
                }
                when (parsed.status) {
                    ApkPushStatus.Installed -> emitToast("${parsed.apkName.ifBlank { parsed.pkgName }} 安装完成")
                    ApkPushStatus.Failed -> emitToast("${parsed.apkName.ifBlank { parsed.pkgName }} ${parsed.detail.ifBlank { "安装失败" }}")
                    else -> Unit
                }
                if (parsed.detail.isNotBlank()) {
                    appendLog(LogDirection.SYS, "APK 推送状态", "${parsed.apkName.ifBlank { parsed.pkgName }}: ${parsed.detail}")
                }
            }
            is TcastCommands.ParsedResponse.UninstallResult -> {
                if (parsed.success) {
                    _uiState.update { state ->
                        state.copy(tvApps = state.tvApps.filterNot { it.packageName == parsed.pkgName })
                    }
                    emitToast("已卸载 ${parsed.pkgName}")
                    appendLog(LogDirection.SYS, "电视应用卸载成功", parsed.pkgName)
                } else {
                    emitToast("卸载失败：${parsed.pkgName}")
                    appendLog(LogDirection.ERR, "电视应用卸载失败", parsed.pkgName)
                }
            }
            is TcastCommands.ParsedResponse.OpenResult -> {
                val msg = if (parsed.success) "已在电视打开 ${parsed.pkgName}" else "无法在电视打开 ${parsed.pkgName}"
                emitToast(msg)
                appendLog(if (parsed.success) LogDirection.SYS else LogDirection.ERR, msg)
            }
            is TcastCommands.ParsedResponse.ShotPicResult -> {
                if (parsed.code == 0 && isAllowedLanSnapshotUrl(parsed.imageUrl, device.ip)) {
                    scope.launch {
                        // Disable HTTP redirects for LAN snapshots to prevent SSRF off the local network
                        val img = PlatformBridge.cloudDownloadBytes(parsed.imageUrl, followRedirects = false)
                        if (generation != connectionGen.value) return@launch
                        img.onSuccess { bytes ->
                            val timeText = PlatformBridge.formatClockTime(PlatformBridge.currentTimeMillis())
                            _uiState.update {
                                it.copy(
                                    lanSnapshotPreview = LanSnapshotPreview(
                                        imageUrl = parsed.imageUrl,
                                        imageBytes = bytes,
                                        capturedAtText = timeText
                                    )
                                )
                            }
                            emitToast("已获取局域网电视截屏")
                        }.onFailure { err ->
                            emitToast("局域网截屏下载失败：${err.message ?: "网络异常"}")
                        }
                    }
                } else if (parsed.code == 0) {
                    emitToast("截屏地址无效或非当前局域网电视来源")
                    appendLog(LogDirection.ERR, "拒绝非局域网截屏地址", stripUrlQuery(parsed.imageUrl))
                } else {
                    val reason = when (parsed.code) {
                        1 -> "当前画面受版权保护无法截屏"
                        2 -> "电视截屏存储空间不足"
                        else -> "电视截屏失败 (code=${parsed.code})"
                    }
                    emitToast(reason)
                    appendLog(LogDirection.ERR, "局域网截屏失败", reason)
                }
            }
            is TcastCommands.ParsedResponse.GuardResult -> {
                val msg = if (parsed.success) "电视一键清理完成" else "电视一键清理未执行或失败"
                emitToast(msg)
                appendLog(if (parsed.success) LogDirection.SYS else LogDirection.ERR, msg)
            }
            is TcastCommands.ParsedResponse.Unhandled -> Unit
        }
    }

    private fun isAllowedLanSnapshotUrl(url: String, tvIp: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        val afterScheme = clean.substringAfter("://").substringBefore("/").substringBefore("?").substringBefore("#")
        if (afterScheme.contains("@")) return false
        val host = afterScheme.substringBefore(":").lowercase()
        if (!isValidIpv4(host)) return false
        if (host == tvIp.lowercase()) return true
        return host.startsWith("192.168.") || host.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
    }

    fun sendRemoteKey(key: RemoteKey) {
        val conn = _uiState.value.connectionState
        if (conn is ConnectionState.Connecting) {
            emitToast("正在连接电视，请稍候")
            return
        }
        if (conn !is ConnectionState.Connected && PlatformBridge.hasIrEmitter) {
            scope.launch {
                val ok = irMutex.withLock { PlatformBridge.sendIrKey(key) }
                if (ok) {
                    appendLog(LogDirection.TX, "红外发送按键 ${key.label}", "RCA 38kHz")
                } else {
                    emitToast("红外发射失败，请检查系统红外权限或硬件状态")
                }
            }
            return
        }
        sendRawCommand(TcastCommands.keyCode(key), label = "遥控按键 ${key.label} (${key.keyCode})")
    }

    fun sendShortcut(shortcut: QuickShortcut) {
        val conn = _uiState.value.connectionState
        if (conn is ConnectionState.Connecting) {
            emitToast("正在连接电视，请稍候")
            return
        }
        if (conn !is ConnectionState.Connected && PlatformBridge.hasIrEmitter) {
            if (shortcut == QuickShortcut.SignalSource || shortcut == QuickShortcut.SystemSettings) {
                scope.launch {
                    val ok = irMutex.withLock { PlatformBridge.sendIrShortcut(shortcut) }
                    if (ok) {
                        appendLog(LogDirection.TX, "红外发送快捷功能 ${shortcut.label}", "RCA 38kHz")
                    } else {
                        emitToast("红外发射失败，请检查系统红外状态")
                    }
                }
            } else {
                emitToast("「${shortcut.label}」需连接局域网 Wi-Fi 电视后使用")
            }
            return
        }
        sendRawCommand(TcastCommands.shortcut(shortcut), label = "快捷功能 ${shortcut.label}")
    }

    fun wakeUpTv(target: TcastDevice? = null) {
        val connected = _uiState.value.connectionState as? ConnectionState.Connected
        if (connected != null && (target == null || target.ip == connected.device.ip)) {
            sendRawCommand(TcastCommands.keyCode(RemoteKey.Power), label = "电源点亮指令 (149>>20)")
            emitToast("已向「${connected.device.name}」发送电源键 (149>>20)")
            return
        }

        val device = target
            ?: _uiState.value.rememberedDevice
            ?: connected?.device
        val targetIp = device?.ip?.trim().orEmpty()
        val hasTargetIp = isValidIpv4(targetIp)
        val hasIr = PlatformBridge.hasIrEmitter
        val mac = device?.mac?.trim().orEmpty()
        val hasWolMac = mac.isNotEmpty()
        if (!hasTargetIp && !hasIr && !hasWolMac) {
            emitToast("本机无红外发射器且暂无已记忆电视 IP/MAC，请先连接或手动添加电视")
            return
        }

        var claimed = false
        _uiState.update { state ->
            if (state.isWakingTv) {
                state
            } else {
                claimed = true
                state.copy(isWakingTv = true)
            }
        }
        if (!claimed) return

        userDisconnectedThisSession = false
        autoReconnectFailures = 0
        cancelActiveAutoConnect()
        wakeTvJob?.cancel()
        lateinit var currentWakeJob: Job
        currentWakeJob = scope.launch {
            var wasCancelled = false
            try {
                // 1) Fast-probe direct TCP 6553 when we know the TV's IP (handles shallow standby where UDP discovery sleeps)
                if (hasTargetIp && device != null) {
                    val myGen = connectionGen.updateAndGet { it + 1L }
                    connectJob?.cancel()
                    val connectedNow = connectMutex.withLock {
                        connectAndHandshakeLocked(
                            device = device,
                            myGen = myGen,
                            isAuto = false,
                            isWakeProbe = true,
                            connectTimeoutMs = WAKE_TCP_CONNECT_TIMEOUT_MS,
                            handshakeTimeoutMs = WAKE_HANDSHAKE_TIMEOUT_MS
                        )
                    }
                    if (connectedNow) {
                        sendRawCommand(TcastCommands.keyCode(RemoteKey.Power), label = "直连唤醒电源键 (149>>20)")
                        val connectedName = (_uiState.value.connectionState as? ConnectionState.Connected)
                            ?.device?.name?.takeIf { it.isNotBlank() }
                            ?: device.name.ifBlank { targetIp }
                        emitToast("已直连「$connectedName」并发送电源点亮指令 (149>>20)")
                        // Skip IR fallback to prevent double-toggling Power (ON -> OFF)
                        return@launch
                    }
                }

                // 2) TCP 6553 unreachable (deep standby / powered off) -> fall back to 38kHz IR + WOL Magic Packet
                var irSent = false
                var wolSent = false
                var wolError: String? = null

                if (hasIr) {
                    irSent = irMutex.withLock { PlatformBridge.sendIrKey(RemoteKey.Power) }
                    if (irSent) {
                        appendLog(LogDirection.TX, "红外发射点亮/电源指令", "RCA 38kHz keyCode=213")
                    } else {
                        appendLog(LogDirection.ERR, "红外电源发射失败")
                    }
                }

                if (hasWolMac) {
                    val net = PlatformBridge.getLanNetworkInfo()
                    _uiState.update { it.copy(networkInfo = net) }
                    val wolRes = PlatformBridge.sendWakeOnLan(
                        macAddress = mac,
                        targetIp = device?.ip,
                        broadcastIp = net.broadcastIp
                    )
                    wolRes.onSuccess {
                        wolSent = true
                        appendLog(
                            LogDirection.TX,
                            "已发送 WOL 网络唤醒魔术包",
                            "mac=$mac ip=${device?.ip ?: "-"} bcast=${net.broadcastIp ?: "255.255.255.255"}"
                        )
                    }.onFailure { err ->
                        wolError = err.message ?: "发送 WOL 唤醒包失败"
                        appendLog(LogDirection.ERR, "WOL 网络唤醒失败", wolError.orEmpty())
                    }
                }

                val targetLabel = device?.name?.takeIf { it.isNotBlank() }
                    ?: targetIp.ifBlank { mac.ifBlank { "电视" } }
                val message = when {
                    irSent && wolSent -> if (hasTargetIp) {
                        "电视 6553 离线，已回退红外电源信号并向「$targetLabel」发送 WOL 唤醒包"
                    } else {
                        "已同时发射红外电源信号并向「$targetLabel」发送 WOL 唤醒包"
                    }
                    irSent -> if (hasTargetIp) {
                        "电视 6553 离线，已回退发射红外电源信号（请将手机红外口对准电视）"
                    } else {
                        "已发射红外电源信号（请将手机红外口对准电视）"
                    }
                    wolSent -> if (hasTargetIp) {
                        "电视 6553 离线，已向「$targetLabel」发送 WOL 网络唤醒包（需电视开启网络待机）"
                    } else {
                        "已向「$targetLabel」发送 WOL 网络唤醒包（需电视开启快速开机/网络待机）"
                    }
                    hasTargetIp && !hasIr && !hasWolMac ->
                        "直连 $targetIp:6553 无响应（电视可能已深度关机），且本机无红外/MAC，请用遥控器开机"
                    hasTargetIp ->
                        "直连 $targetIp:6553 无响应，且回退唤醒失败：${wolError ?: "红外发射不可用"}"
                    else -> "唤醒电视失败：${wolError ?: "红外发射不可用"}"
                }
                emitToast(message)

                if ((irSent || wolSent) &&
                    _uiState.value.connectionState !is ConnectionState.Connected &&
                    !_uiState.value.isScanning
                ) {
                    startDiscovery(autoStarted = true)
                }
            } catch (ce: CancellationException) {
                wasCancelled = true
                throw ce
            } finally {
                if (wakeTvJob === currentWakeJob) {
                    _uiState.update { it.copy(isWakingTv = false) }
                }
                val currentConn = _uiState.value.connectionState
                if (!wasCancelled &&
                    currentConn !is ConnectionState.Connected &&
                    currentConn !is ConnectionState.Connecting &&
                    isAppInForeground &&
                    !userDisconnectedThisSession &&
                    _uiState.value.settings.autoReconnectRemembered &&
                    _uiState.value.rememberedDevice != null
                ) {
                    scheduleAutoReconnectLoop(initialDelayMs = 2_000L, resetBackoff = true)
                }
            }
        }
        wakeTvJob = currentWakeJob
    }

    fun sendTextInput(text: String): Boolean {
        if (text.isBlank()) return false
        return sendRawCommand(TcastCommands.textInput(text), label = "发送文本输入")
    }

    fun queryTvApps() {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            emitToast("当前未连接电视设备")
            return
        }
        _uiState.update { it.copy(isLoadingTvApps = true) }
        sendRawCommand(TcastCommands.queryTvApps(), label = "查询电视已安装应用")
        tvAppsTimeoutJob?.cancel()
        tvAppsTimeoutJob = scope.launch {
            delay(4_000L)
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
                    state.copy(localApks = listOf(item) + filtered)
                }
                emitToast("已添加本地 APK：${item.appName} (${item.packageName})")
                appendLog(
                    LogDirection.SYS,
                    "已选择本地 APK",
                    "${item.appName} | pkg=${item.packageName} | ${item.sizeBytes} bytes | md5=${item.md5}"
                )
            } else {
                emitToast("未选择有效 APK 文件（需包含 AndroidManifest.xml）")
            }
        }
    }

    private fun scheduleApkWatchdog(itemId: String) {
        scope.launch {
            apkPushJobsMutex.withLock {
                apkPushTimeoutJobs.remove(itemId)?.cancel()
                lateinit var watchdog: Job
                watchdog = scope.launch {
                    try {
                        delay(APK_PUSH_INACTIVITY_TIMEOUT_MS)
                        var timedOutName: String? = null
                        _uiState.update { state ->
                            val current = state.localApks.firstOrNull { it.id == itemId }
                            if (current != null &&
                                (current.status == ApkPushStatus.Serving ||
                                    current.status == ApkPushStatus.Downloading ||
                                    current.status == ApkPushStatus.Installing)
                            ) {
                                timedOutName = current.appName.ifBlank { current.fileName }
                                state.copy(
                                    localApks = state.localApks.map {
                                        if (it.id == itemId) it.copy(status = ApkPushStatus.Failed) else it
                                    }
                                )
                            } else {
                                timedOutName = null
                                state
                            }
                        }
                        timedOutName?.let { name ->
                            emitToast("$name 推送超时，电视未继续回传进度")
                            appendLog(LogDirection.ERR, "APK 推送无响应超时", name)
                        }
                    } finally {
                        apkPushJobsMutex.withLock {
                            if (apkPushTimeoutJobs[itemId] === watchdog) {
                                apkPushTimeoutJobs.remove(itemId)
                            }
                        }
                    }
                }
                apkPushTimeoutJobs[itemId] = watchdog
            }
        }
    }

    private fun cancelApkWatchdog(itemId: String) {
        scope.launch {
            apkPushJobsMutex.withLock {
                apkPushTimeoutJobs.remove(itemId)?.cancel()
            }
        }
    }

    private fun failActiveApkPushes() {
        scope.launch {
            apkPushJobsMutex.withLock {
                apkPushTimeoutJobs.values.forEach { it.cancel() }
                apkPushTimeoutJobs.clear()
            }
        }
        _uiState.update { state ->
            val hasBusy = state.localApks.any {
                it.status == ApkPushStatus.Serving ||
                    it.status == ApkPushStatus.Downloading ||
                    it.status == ApkPushStatus.Installing
            }
            if (!hasBusy) {
                state
            } else {
                state.copy(
                    localApks = state.localApks.map { item ->
                        if (item.status == ApkPushStatus.Serving ||
                            item.status == ApkPushStatus.Downloading ||
                            item.status == ApkPushStatus.Installing
                        ) {
                            item.copy(status = ApkPushStatus.Failed)
                        } else {
                            item
                        }
                    }
                )
            }
        }
    }

    fun removeLocalApk(itemId: String) {
        cancelApkWatchdog(itemId)
        var removedMd5: String? = null
        _uiState.update { state ->
            val target = state.localApks.firstOrNull { it.id == itemId }
            removedMd5 = target?.md5
            state.copy(localApks = state.localApks.filterNot { it.id == itemId })
        }
        removedMd5?.takeIf { it.isNotBlank() }?.let { md5 ->
            apkHttpServer.unregisterApk(md5)
        }
    }

    fun pushLocalApk(item: LocalApkItem) {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            emitToast("请先在设备中心连接一台 TCL 电视")
            return
        }
        scope.launch {
            refreshNetworkInfo()
            val localIp = _uiState.value.networkInfo.localIp
            if (localIp.isNullOrBlank()) {
                emitToast("未检测到有效局域网 IP，无法启动本地文件服务")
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
                val sent = sendRawCommand(cmd, label = "推送本地 APK ${item.appName}")
                if (sent) {
                    scheduleApkWatchdog(item.id)
                } else {
                    _uiState.update { state ->
                        state.copy(
                            localApks = state.localApks.map {
                                if (it.id == item.id) it.copy(status = ApkPushStatus.Failed) else it
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "本地 APK HTTP 服务启动失败"
                _uiState.update { state ->
                    state.copy(
                        localApks = state.localApks.map {
                            if (it.id == item.id) it.copy(status = ApkPushStatus.Failed) else it
                        }
                    )
                }
                emitToast(msg)
                appendLog(LogDirection.ERR, "APK 推送失败", msg)
            }
        }
    }

    fun sendRawCommand(rawCommand: String, label: String = "发送原始指令"): Boolean {
        val session = tcpSession
        val gen = connectionGen.value
        if (session == null || _uiState.value.connectionState !is ConnectionState.Connected) {
            emitToast("当前未连接电视设备")
            appendLog(LogDirection.ERR, "$label 失败", "未建立 TCP 连接")
            return false
        }
        val forcePlain = rawCommand.startsWith("159>>")
        commandChannel.trySend(
            QueuedCommand(
                generation = gen,
                rawCommand = rawCommand,
                label = label,
                forcePlaintext = forcePlain
            )
        )
        return true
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
        if (enabled) {
            userDisconnectedThisSession = false
            scheduleAutoReconnectLoop(initialDelayMs = 150L, resetBackoff = true)
        } else {
            cancelActiveAutoConnect()
        }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        updateSettings { it.copy(hapticFeedbackEnabled = enabled) }
        appendLog(LogDirection.SYS, if (enabled) "已开启遥控按键震动反馈" else "已关闭遥控按键震动反馈")
    }

    fun setAutoCheckUpdatesOnLaunch(enabled: Boolean) {
        updateSettings { it.copy(autoCheckUpdatesOnLaunch = enabled) }
        appendLog(LogDirection.SYS, if (enabled) "已开启启动自动检查更新" else "已关闭启动自动检查更新")
    }

    fun dismissUpdatePrompt() {
        if (_uiState.value.updatePromptRelease != null) {
            _uiState.update { it.copy(updatePromptRelease = null) }
        }
    }

    fun ignoreUpdateVersion(release: GitHubReleaseInfo) {
        val normalized = release.versionName.trim().removePrefix("v").removePrefix("V")
        if (normalized.isNotEmpty()) {
            updateSettings { it.copy(ignoredUpdateVersion = normalized) }
        }
        _uiState.update { it.copy(updatePromptRelease = null) }
        emitToast("已忽略 ${release.tagName} 版本更新提示")
        appendLog(LogDirection.SYS, "已忽略版本更新提示", release.tagName)
    }

    fun clearIgnoredUpdateVersion() {
        if (_uiState.value.settings.ignoredUpdateVersion.isBlank()) return
        updateSettings { it.copy(ignoredUpdateVersion = "") }
        emitToast("已恢复新版本更新弹窗提示")
        appendLog(LogDirection.SYS, "已清除忽略的更新版本记录")
    }

    private fun isUpdateVersionIgnored(versionName: String, ignoredVersion: String): Boolean {
        val cleanIgnored = ignoredVersion.trim()
        if (cleanIgnored.isEmpty()) return false
        return VersionComparator.compare(versionName, cleanIgnored) == 0
    }

    fun setCustomDeviceName(name: String) {
        val clean = name.trim()
        updateSettings { it.copy(customDeviceName = clean) }
        val effective = effectiveDeviceName()
        emitToast("本机上报名称已更新为：$effective")
        appendLog(LogDirection.SYS, "更新本机上报名称", effective)
        if (_uiState.value.connectionState is ConnectionState.Connected) {
            sendRawCommand(
                rawCommand = TcastCommands.promptPhoneConnected(effective),
                label = "同步更新电视端连接名称 ($effective)"
            )
        }
    }

    private fun effectiveDeviceName(): String =
        _uiState.value.settings.customDeviceName.trim().ifBlank { PlatformBridge.getDeviceName() }

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val latest = _uiState.updateAndGet { it.copy(settings = transform(it.settings)) }
        PlatformBridge.saveAppSettings(latest.settings)
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (updateCheckJob?.isActive == true) {
            if (silent) return
            updateCheckJob?.cancel()
        }
        if (!silent) {
            _uiState.update { it.copy(updateState = UpdateCheckState.Checking) }
        }
        appendLog(
            LogDirection.SYS,
            if (silent) "启动自动检查 GitHub Release 更新" else "检查 GitHub Release 更新",
            "repo=${AppBuildInfo.GITHUB_REPO} current=v${AppBuildInfo.VERSION_NAME}"
        )
        updateCheckJob = scope.launch {
            val result = PlatformBridge.fetchLatestGitHubRelease(
                repoSlug = AppBuildInfo.GITHUB_REPO,
                currentVersion = AppBuildInfo.VERSION_NAME
            )
            result.onSuccess { release ->
                if (release == null) {
                    if (!silent) {
                        _uiState.update { it.copy(updateState = UpdateCheckState.NoReleaseYet(AppBuildInfo.VERSION_NAME)) }
                        emitToast("仓库暂未发布 GitHub Release")
                    }
                    appendLog(LogDirection.SYS, "检查更新结果：暂无发行版")
                    return@onSuccess
                }
                val cmp = VersionComparator.compare(release.versionName, AppBuildInfo.VERSION_NAME)
                if (cmp > 0) {
                    val ignored = isUpdateVersionIgnored(
                        versionName = release.versionName,
                        ignoredVersion = _uiState.value.settings.ignoredUpdateVersion
                    )
                    val shouldPromptDialog = !silent || !ignored
                    _uiState.update { state ->
                        val nextDownload = when (val dl = state.updateDownloadState) {
                            is AppUpdateDownloadState.ReadyToInstall ->
                                if (dl.tagName == release.tagName) dl else AppUpdateDownloadState.Idle
                            is AppUpdateDownloadState.Failed ->
                                if (dl.tagName == release.tagName) dl else AppUpdateDownloadState.Idle
                            else -> dl
                        }
                        state.copy(
                            updateState = UpdateCheckState.UpdateAvailable(
                                currentVersion = AppBuildInfo.VERSION_NAME,
                                latest = release
                            ),
                            updateDownloadState = nextDownload,
                            updatePromptRelease = if (shouldPromptDialog) release else state.updatePromptRelease
                        )
                    }
                    appendLog(
                        LogDirection.SYS,
                        if (silent && ignored) "发现新版本 ${release.tagName}（已忽略弹窗）" else "发现新版本 ${release.tagName}",
                        "asset=${release.assetName.ifBlank { "Release 页面" }}"
                    )
                } else {
                    _uiState.update { state ->
                        val nextDownload = when (state.updateDownloadState) {
                            is AppUpdateDownloadState.Downloading,
                            is AppUpdateDownloadState.Verifying -> state.updateDownloadState
                            else -> AppUpdateDownloadState.Idle
                        }
                        state.copy(
                            updateState = UpdateCheckState.UpToDate(
                                currentVersion = AppBuildInfo.VERSION_NAME,
                                latest = release
                            ),
                            updateDownloadState = nextDownload,
                            updatePromptRelease = null
                        )
                    }
                    if (!silent) {
                        emitToast("当前已是最新版本 (v${AppBuildInfo.VERSION_NAME})")
                    }
                    appendLog(LogDirection.SYS, "当前已是最新版本", "latest=${release.tagName}")
                }
            }.onFailure { err ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "网络异常，无法访问 GitHub Releases"
                if (!silent) {
                    _uiState.update { it.copy(updateState = UpdateCheckState.Error(msg)) }
                    emitToast("检查更新失败：$msg")
                }
                appendLog(LogDirection.ERR, if (silent) "自动检查更新失败" else "检查更新失败", msg)
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val available = _uiState.value.updateState as? UpdateCheckState.UpdateAvailable ?: return
        val release = available.latest
        if (!PlatformBridge.supportsInAppUpdate || !release.assetName.endsWith(".apk", ignoreCase = true)) {
            openExternalUrl(release.downloadUrl)
            return
        }
        when (val currentDl = _uiState.value.updateDownloadState) {
            is AppUpdateDownloadState.Downloading,
            is AppUpdateDownloadState.Verifying -> return
            is AppUpdateDownloadState.ReadyToInstall -> {
                if (currentDl.tagName == release.tagName) {
                    installDownloadedUpdate()
                    return
                }
            }
            else -> Unit
        }

        val seq = updateDownloadSeq.updateAndGet { it + 1L }
        updateDownloadJob?.cancel()
        _uiState.update {
            it.copy(
                updateDownloadState = AppUpdateDownloadState.Downloading(
                    tagName = release.tagName,
                    downloadedBytes = 0L,
                    totalBytes = release.assetSizeBytes
                )
            )
        }
        appendLog(
            LogDirection.SYS,
            "开始下载应用更新 ${release.tagName}",
            release.assetName
        )

        updateDownloadJob = scope.launch {
            var latestDownloadedBytes = release.assetSizeBytes
            val result = try {
                PlatformBridge.downloadAppUpdate(
                    downloadUrl = release.downloadUrl,
                    fileName = release.assetName,
                    expectedSizeBytes = release.assetSizeBytes,
                    sha256Url = release.sha256Url,
                    onProgress = { downloaded, total ->
                        latestDownloadedBytes = downloaded
                        if (updateDownloadSeq.value == seq) {
                            _uiState.update { state ->
                                state.copy(
                                    updateDownloadState = AppUpdateDownloadState.Downloading(
                                        tagName = release.tagName,
                                        downloadedBytes = downloaded,
                                        totalBytes = total
                                    )
                                )
                            }
                        }
                    },
                    onVerifying = {
                        if (updateDownloadSeq.value == seq) {
                            _uiState.update { state ->
                                state.copy(
                                    updateDownloadState = AppUpdateDownloadState.Verifying(release.tagName)
                                )
                            }
                        }
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            }

            if (updateDownloadSeq.value != seq) return@launch

            result.onSuccess { filePath ->
                var transitioned = false
                _uiState.update { state ->
                    val currentDl = state.updateDownloadState
                    if (updateDownloadSeq.value == seq &&
                        (currentDl is AppUpdateDownloadState.Downloading || currentDl is AppUpdateDownloadState.Verifying)
                    ) {
                        transitioned = true
                        state.copy(
                            updateDownloadState = AppUpdateDownloadState.ReadyToInstall(
                                tagName = release.tagName,
                                filePath = filePath,
                                fileSizeBytes = latestDownloadedBytes
                            )
                        )
                    } else {
                        state
                    }
                }
                if (!transitioned || updateDownloadSeq.value != seq) return@onSuccess
                appendLog(LogDirection.SYS, "更新安装包下载并校验完成", release.assetName)
                triggerApkInstall(release.tagName, filePath, latestDownloadedBytes, expectedSeq = seq)
            }.onFailure { err ->
                if (updateDownloadSeq.value != seq) return@onFailure
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "下载更新失败，请检查网络连接"
                _uiState.update {
                    it.copy(
                        updateDownloadState = AppUpdateDownloadState.Failed(
                            tagName = release.tagName,
                            message = msg
                        )
                    )
                }
                emitToast("更新下载失败：$msg")
                appendLog(LogDirection.ERR, "更新下载失败", msg)
            }
        }
    }

    fun cancelUpdateDownload() {
        val current = _uiState.value.updateDownloadState
        if (current !is AppUpdateDownloadState.Downloading && current !is AppUpdateDownloadState.Verifying) return
        updateDownloadSeq.update { it + 1L }
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _uiState.update { it.copy(updateDownloadState = AppUpdateDownloadState.Idle) }
        emitToast("已取消更新下载")
        appendLog(LogDirection.SYS, "已取消应用更新下载")
    }

    fun installDownloadedUpdate() {
        val ready = _uiState.value.updateDownloadState as? AppUpdateDownloadState.ReadyToInstall ?: return
        triggerApkInstall(ready.tagName, ready.filePath, ready.fileSizeBytes, expectedSeq = updateDownloadSeq.value)
    }

    private fun triggerApkInstall(tagName: String, filePath: String, fileSizeBytes: Long, expectedSeq: Long) {
        if (updateDownloadSeq.value != expectedSeq) return
        val result = PlatformBridge.installAppUpdate(filePath) { asyncResult ->
            if (updateDownloadSeq.value == expectedSeq) {
                handleUpdateInstallResult(tagName, filePath, fileSizeBytes, asyncResult)
            }
        }
        if (updateDownloadSeq.value == expectedSeq) {
            handleUpdateInstallResult(tagName, filePath, fileSizeBytes, result)
        }
    }

    private fun handleUpdateInstallResult(
        tagName: String,
        filePath: String,
        fileSizeBytes: Long,
        result: UpdateInstallResult
    ) {
        when (result) {
            UpdateInstallResult.Launched -> {
                _uiState.update {
                    it.copy(
                        updateDownloadState = AppUpdateDownloadState.ReadyToInstall(
                            tagName = tagName,
                            filePath = filePath,
                            fileSizeBytes = fileSizeBytes,
                            permissionHint = null
                        )
                    )
                }
                emitToast("已调起系统安装器，请按提示完成更新")
                appendLog(LogDirection.SYS, "已调起系统安装包安装器", tagName)
            }
            UpdateInstallResult.PermissionRequired -> {
                _uiState.update {
                    it.copy(
                        updateDownloadState = AppUpdateDownloadState.ReadyToInstall(
                            tagName = tagName,
                            filePath = filePath,
                            fileSizeBytes = fileSizeBytes,
                            permissionHint = "请在系统设置中开启「允许安装未知应用」，授权返回后将自动继续安装"
                        )
                    )
                }
                emitToast("请开启「允许安装未知应用」权限以继续安装")
                appendLog(LogDirection.SYS, "等待授予「安装未知应用」权限", tagName)
            }
            is UpdateInstallResult.Failed -> {
                if (result.message.contains("未授予")) {
                    _uiState.update {
                        it.copy(
                            updateDownloadState = AppUpdateDownloadState.ReadyToInstall(
                                tagName = tagName,
                                filePath = filePath,
                                fileSizeBytes = fileSizeBytes,
                                permissionHint = result.message
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            updateDownloadState = AppUpdateDownloadState.Failed(
                                tagName = tagName,
                                message = result.message
                            )
                        )
                    }
                }
                emitToast(result.message)
                appendLog(LogDirection.ERR, "应用更新安装失败", result.message)
            }
        }
    }

    fun openExternalUrl(url: String) {
        val ok = PlatformBridge.openUrl(url)
        if (!ok) {
            emitToast("无法打开浏览器链接：$url")
        }
    }

    // -------------------------------------------------------------------------
    // TCL Cloud Account & WAN Remote Control Actions
    // -------------------------------------------------------------------------

    private fun launchCloudJob(block: suspend CoroutineScope.() -> Unit): Job =
        cloudSessionScope.launch { block() }

    private fun tryClaimCloudOperation(): Boolean {
        var claimed = false
        _uiState.update { state ->
            if (state.cloud.isOperating) {
                claimed = false
                state
            } else {
                claimed = true
                state.copy(cloud = state.cloud.copy(isOperating = true, lastError = null))
            }
        }
        return claimed
    }

    private fun tryClaimCloudLogin(): Boolean {
        var claimed = false
        _uiState.update { state ->
            if (state.cloud.isLoggingIn) {
                claimed = false
                state
            } else {
                claimed = true
                state.copy(cloud = state.cloud.copy(isLoggingIn = true, loginError = null))
            }
        }
        return claimed
    }

    fun clearCloudLoginError() {
        if (_uiState.value.cloud.loginError != null) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = null)) }
        }
    }

    fun cancelSmsCaptchaWait() {
        if (!_uiState.value.cloud.isSendingSmsCode) return
        smsSendSeq.update { it + 1L }
        smsSendJob?.cancel()
        smsSendJob = null
        _uiState.update {
            it.copy(
                cloud = it.cloud.copy(
                    isSendingSmsCode = false,
                    smsStatusHint = null
                )
            )
        }
        emitToast("已取消易盾人机安全验证")
        appendLog(LogDirection.SYS, "用户主动取消易盾验证等待")
    }

    fun cloudSendSmsVerifyCode(phone: String) {
        val cleanPhone = normalizeChinaPhone(phone)
        if (!isValidChinaPhone(cleanPhone)) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = "请输入有效的 11 位中国大陆手机号")) }
            return
        }
        val waitingHint = if (PlatformBridge.isDesktop) {
            "已在系统浏览器打开网易易盾人机验证，请完成滑块后自动发送短信..."
        } else {
            "正在启动网易易盾安全滑块验证..."
        }
        var claimed = false
        _uiState.update { state ->
            val c = state.cloud
            if (c.isSendingSmsCode || c.smsCooldownSeconds > 0 || c.isLoggingIn) {
                claimed = false
                state
            } else {
                claimed = true
                state.copy(
                    cloud = c.copy(
                        isSendingSmsCode = true,
                        loginError = null,
                        smsStatusHint = waitingHint
                    )
                )
            }
        }
        if (!claimed) return

        val epoch = cloudSessionEpoch
        val mySeq = smsSendSeq.updateAndGet { it + 1L }
        appendLog(LogDirection.SYS, "请求发送 TCL 短信验证码", "phone=${maskPhone(cleanPhone)}")
        smsSendJob?.cancel()
        smsSendJob = scope.launch {
            try {
                val captchaRes = PlatformBridge.requestYiDunCaptcha(TCL_YIDUN_CAPTCHA_ID_CN)
                if (epoch != cloudSessionEpoch || smsSendSeq.value != mySeq) return@launch
                val validateToken = captchaRes.getOrElse { err ->
                    if (err is CloudCaptchaCancelledException) {
                        _uiState.update {
                            it.copy(cloud = it.cloud.copy(smsStatusHint = null))
                        }
                        emitToast("已取消人机安全验证")
                        appendLog(LogDirection.SYS, "用户取消了易盾人机验证")
                    } else {
                        val msg = err.message ?: "易盾安全验证失败"
                        _uiState.update {
                            it.copy(cloud = it.cloud.copy(smsStatusHint = null, loginError = msg))
                        }
                        emitToast(msg)
                        appendLog(LogDirection.ERR, "易盾人机验证失败", msg)
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(cloud = it.cloud.copy(smsStatusHint = "人机验证通过，正在发送短信验证码..."))
                }
                val sendRes = PlatformBridge.cloudSendSmsVerifyCode(cleanPhone, validateToken)
                if (epoch != cloudSessionEpoch || smsSendSeq.value != mySeq) return@launch
                sendRes.onSuccess {
                    _uiState.update {
                        it.copy(
                            cloud = it.cloud.copy(
                                loginError = null,
                                smsStatusHint = "短信验证码已发送至 ${maskPhone(cleanPhone)}，请注意查收"
                            )
                        )
                    }
                    emitToast("短信验证码已发送")
                    appendLog(LogDirection.RX, "TCL 短信验证码发送成功", "phone=${maskPhone(cleanPhone)}")
                    startSmsCooldown(epoch)
                }.onFailure { err ->
                    val msg = err.message ?: "发送短信验证码失败"
                    _uiState.update {
                        it.copy(cloud = it.cloud.copy(smsStatusHint = null, loginError = msg))
                    }
                    emitToast("发送失败：$msg")
                    appendLog(LogDirection.ERR, "TCL 短信验证码发送失败", msg)
                }
            } finally {
                if (smsSendSeq.value == mySeq) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isSendingSmsCode = false)) }
                }
            }
        }
    }

    private fun startSmsCooldown(expectedEpoch: Long) {
        smsCooldownJob?.cancel()
        smsCooldownJob = scope.launch {
            try {
                for (sec in 60 downTo 1) {
                    if (expectedEpoch != cloudSessionEpoch || _uiState.value.cloud.isLoggedIn) break
                    _uiState.update { it.copy(cloud = it.cloud.copy(smsCooldownSeconds = sec)) }
                    delay(1_000L)
                }
            } finally {
                if (expectedEpoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(smsCooldownSeconds = 0)) }
                }
            }
        }
    }

    private suspend fun commitCloudLoginSuccess(
        expectedStartEpoch: Long,
        session: TclAccountSession,
        successToast: String,
        logSummary: String,
        logRaw: String,
        reportEquipment: Boolean
    ): Boolean {
        val committed = cloudAuthMutex.withLock {
            if (expectedStartEpoch != cloudSessionEpoch) return@withLock false
            nextCloudSessionEpoch()
            cloudSessionScope.cancel()
            cloudSessionScope = CoroutineScope(SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Default)
            snapshotJob?.cancel()
            snapshotJob = null
            familyRefreshJob?.cancel()
            familyRefreshJob = null
            smsSendSeq.update { it + 1L }
            smsSendJob?.cancel()
            smsSendJob = null
            smsCooldownJob?.cancel()
            smsCooldownJob = null
            lastFailedRefreshToken = null
            lastFailedRefreshAtMs = 0L
            PlatformBridge.saveCloudSession(session)
            _uiState.update { it.copy(cloud = CloudRemoteUiState(session = session)) }
            true
        }
        if (!committed) return false
        emitToast(successToast)
        appendLog(LogDirection.RX, logSummary, logRaw)
        if (reportEquipment) {
            launchCloudJob {
                PlatformBridge.cloudReportEquipment(session)
            }
        }
        cloudRefreshFamilyInfo(silent = false, useCurrentFamilyId = false)
        return true
    }

    fun cloudLoginWithSmsCode(phone: String, code: String) {
        val cleanPhone = normalizeChinaPhone(phone)
        val cleanCode = code.filter { it.isDigit() }
        if (!isValidChinaPhone(cleanPhone)) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = "请输入有效的 11 位中国大陆手机号")) }
            return
        }
        if (cleanCode.length !in 4..8) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = "请输入短信验证码（通常为 6 位数字）")) }
            return
        }
        if (!tryClaimCloudLogin()) return
        // Cancel any lingering captcha wait, but keep SMS cooldown running if login fails
        if (_uiState.value.cloud.isSendingSmsCode) {
            smsSendSeq.update { it + 1L }
            smsSendJob?.cancel()
            smsSendJob = null
            _uiState.update { it.copy(cloud = it.cloud.copy(isSendingSmsCode = false, smsStatusHint = null)) }
        }
        val startEpoch = cloudSessionEpoch
        appendLog(LogDirection.TX, "TCL 鸿鹄短信验证码登录", "phone=${maskPhone(cleanPhone)}")
        scope.launch {
            try {
                val res = PlatformBridge.cloudLoginWithSmsCode(cleanPhone, cleanCode)
                if (startEpoch != cloudSessionEpoch) return@launch
                res.onSuccess { session ->
                    commitCloudLoginSuccess(
                        expectedStartEpoch = startEpoch,
                        session = session,
                        successToast = "登录成功：${session.displayName}",
                        logSummary = "TCL 短信验证码登录成功并已保存凭证",
                        logRaw = "accountId=${session.accountId} nickname=${session.nickname.ifBlank { "-" }}",
                        reportEquipment = true
                    )
                }.onFailure { err ->
                    val msg = err.message ?: "验证码登录失败，请检查短信验证码"
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = false, loginError = msg)) }
                    emitToast("登录失败：$msg")
                    appendLog(LogDirection.ERR, "TCL 短信验证码登录失败", msg)
                }
            } finally {
                if (startEpoch == cloudSessionEpoch && !_uiState.value.cloud.isLoggedIn) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = false)) }
                }
            }
        }
    }

    fun cloudLoginWithPassword(phone: String, password: String) {
        val trimmed = phone.trim()
        val normalized = normalizeChinaPhone(trimmed)
        val account = if (isValidChinaPhone(normalized)) normalized else trimmed
        if (account.isEmpty() || password.isEmpty()) {
            _uiState.update { it.copy(cloud = it.cloud.copy(loginError = "请输入手机号和密码")) }
            return
        }
        if (!tryClaimCloudLogin()) return
        if (_uiState.value.cloud.isSendingSmsCode) {
            smsSendSeq.update { it + 1L }
            smsSendJob?.cancel()
            smsSendJob = null
            _uiState.update { it.copy(cloud = it.cloud.copy(isSendingSmsCode = false, smsStatusHint = null)) }
        }
        val startEpoch = cloudSessionEpoch
        appendLog(LogDirection.TX, "TCL 鸿鹄账号密码登录", "phone=${maskPhone(account)}")
        scope.launch {
            try {
                val res = PlatformBridge.cloudLoginWithPassword(account, password)
                if (startEpoch != cloudSessionEpoch) return@launch
                res.onSuccess { session ->
                    commitCloudLoginSuccess(
                        expectedStartEpoch = startEpoch,
                        session = session,
                        successToast = "登录成功：${session.displayName}",
                        logSummary = "TCL 账号登录成功并已保存凭证",
                        logRaw = "accountId=${session.accountId} nickname=${session.nickname.ifBlank { "-" }}",
                        reportEquipment = true
                    )
                }.onFailure { err ->
                    val msg = err.message ?: "登录失败，请检查手机号与密码"
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = false, loginError = msg)) }
                    emitToast("登录失败：$msg")
                    appendLog(LogDirection.ERR, "TCL 账号登录失败", msg)
                }
            } finally {
                if (startEpoch == cloudSessionEpoch && !_uiState.value.cloud.isLoggedIn) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = false)) }
                }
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
        if (!tryClaimCloudLogin()) return
        val startEpoch = cloudSessionEpoch
        scope.launch {
            try {
                val draft = TclAccountSession(
                    accountId = cleanId,
                    token = cleanToken,
                    refreshToken = cleanRefresh,
                    loginTimeMs = PlatformBridge.currentTimeMillis()
                )
                val verifyRes = PlatformBridge.cloudFetchUserInfo(draft)
                if (startEpoch != cloudSessionEpoch) return@launch
                if (verifyRes.isFailure && verifyRes.exceptionOrNull() is CloudTokenExpiredException) {
                    val msg = verifyRes.exceptionOrNull()?.message ?: "导入的 Token 已失效或认证失败"
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = false, loginError = msg)) }
                    emitToast("凭证校验失败：$msg")
                    appendLog(LogDirection.ERR, "手动导入凭证校验失败", msg)
                    return@launch
                }
                val verified = verifyRes.getOrElse { draft }
                commitCloudLoginSuccess(
                    expectedStartEpoch = startEpoch,
                    session = verified,
                    successToast = "已保存手动导入的 TCL 凭证",
                    logSummary = "手动导入 TCL 账号凭证",
                    logRaw = "accountId=${verified.accountId}",
                    reportEquipment = false
                )
            } finally {
                if (startEpoch == cloudSessionEpoch && !_uiState.value.cloud.isLoggedIn) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoggingIn = false)) }
                }
            }
        }
    }

    fun cloudRefreshSession() {
        if (_uiState.value.cloud.session == null) return
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        launchCloudJob {
            try {
                val refreshed = cloudAuthMutex.withLock {
                    if (epoch != cloudSessionEpoch) return@withLock Result.failure(CancellationException("会话已变更"))
                    val current = _uiState.value.cloud.session
                        ?: return@withLock Result.failure(CloudTokenExpiredException("请先登录 TCL 账号"))
                    val baseResult = if (current.refreshToken.isNotBlank()) {
                        PlatformBridge.cloudRefreshToken(current).map { updated ->
                            PlatformBridge.cloudFetchUserInfo(updated).getOrElse { updated }
                        }
                    } else {
                        PlatformBridge.cloudFetchUserInfo(current)
                    }
                    if (epoch != cloudSessionEpoch) return@withLock Result.failure(CancellationException("会话已变更"))
                    baseResult.onSuccess { withProfile ->
                        lastFailedRefreshToken = null
                        lastFailedRefreshAtMs = 0L
                        if (epoch == cloudSessionEpoch) {
                            PlatformBridge.saveCloudSession(withProfile)
                            _uiState.update { state ->
                                if (epoch == cloudSessionEpoch && state.cloud.session?.accountId == current.accountId) {
                                    state.copy(cloud = state.cloud.copy(session = withProfile))
                                } else {
                                    state
                                }
                            }
                        }
                    }
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                refreshed.onSuccess { withProfile ->
                    emitToast("TCL 账号凭证已刷新")
                    appendLog(LogDirection.SYS, "已刷新 TCL 账号凭证", "accountId=${withProfile.accountId}")
                    cloudRefreshFamilyInfo(silent = true)
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "刷新凭证失败"
                    _uiState.update { it.copy(cloud = it.cloud.copy(lastError = msg)) }
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "刷新 TCL 凭证失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudLogout() {
        val prevSession = _uiState.value.cloud.session
        // Immediately bump epoch & cancel active cloud coroutines (including blocked HTTP via disconnect hook)
        // so logout is instantaneous and never blocked behind an in-flight token refresh on cloudAuthMutex.
        val logoutEpoch = nextCloudSessionEpoch()
        smsSendSeq.update { it + 1L }
        familyRefreshSeq.update { it + 1L }
        smsSendJob?.cancel()
        smsSendJob = null
        smsCooldownJob?.cancel()
        smsCooldownJob = null
        snapshotJob?.cancel()
        snapshotJob = null
        familyRefreshJob?.cancel()
        familyRefreshJob = null
        cloudSessionScope.cancel()
        cloudSessionScope = CoroutineScope(SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Default)
        lastFailedRefreshToken = null
        lastFailedRefreshAtMs = 0L
        PlatformBridge.clearCloudSession()
        _uiState.update { it.copy(cloud = CloudRemoteUiState()) }
        emitToast("已退出 TCL 账号并清除本地凭证")
        appendLog(LogDirection.SYS, "已退出 TCL 账号并清除凭证")
        scope.launch {
            // Re-verify disk and memory cleanup once any cancelled refresh releases cloudAuthMutex
            cloudAuthMutex.withLock {
                if (cloudSessionEpoch == logoutEpoch) {
                    PlatformBridge.clearCloudSession()
                    _uiState.update { state ->
                        if (cloudSessionEpoch == logoutEpoch) {
                            state.copy(cloud = CloudRemoteUiState())
                        } else {
                            state
                        }
                    }
                }
            }
            if (prevSession != null) {
                PlatformBridge.cloudLogout(prevSession)
            }
        }
    }

    fun cloudRefreshFamilyInfo(silent: Boolean = false, useCurrentFamilyId: Boolean = true) {
        if (_uiState.value.cloud.session == null) return
        val epoch = cloudSessionEpoch
        val mySeq = familyRefreshSeq.updateAndGet { it + 1L }
        _uiState.update { it.copy(cloud = it.cloud.copy(isLoadingFamily = true, lastError = null)) }
        familyRefreshJob?.cancel()
        familyRefreshJob = launchCloudJob {
            try {
                val currentFamilyId = if (useCurrentFamilyId) {
                    _uiState.value.cloud.familyInfo?.familyId?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val result = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudGetFamilyInfo(sess, currentFamilyId)
                }
                if (epoch != cloudSessionEpoch || familyRefreshSeq.value != mySeq) return@launchCloudJob
                result.onSuccess { family ->
                    var selectionChanged = false
                    _uiState.update { state ->
                        val prevSel = state.cloud.selectedDeviceId
                        val nextSel = when {
                            prevSel != null && family.devices.any { it.deviceId == prevSel } -> prevSel
                            else -> family.devices.firstOrNull { it.isOnline }?.deviceId
                                ?: family.devices.firstOrNull()?.deviceId
                        }
                        selectionChanged = prevSel != null && nextSel != prevSel
                        state.copy(
                            cloud = state.cloud.copy(
                                familyInfo = family,
                                selectedDeviceId = nextSel,
                                snapshotState = if (selectionChanged) CloudSnapshotState.Idle else state.cloud.snapshotState,
                                lastError = null
                            )
                        )
                    }
                    if (selectionChanged) {
                        snapshotJob?.cancel()
                        snapshotJob = null
                    }
                    if (!silent) emitToast("已同步远程家庭：${family.devices.size} 台电视")
                    appendLog(
                        LogDirection.RX,
                        "同步远程家庭设备列表",
                        "family=${family.name.ifBlank { family.familyId }} devices=${family.devices.size} members=${family.members.size}"
                    )
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "获取远程设备列表失败"
                    _uiState.update { it.copy(cloud = it.cloud.copy(lastError = msg)) }
                    if (!silent) emitToast(msg)
                    appendLog(LogDirection.ERR, "获取远程家庭设备失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch && familyRefreshSeq.value == mySeq) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isLoadingFamily = false)) }
                }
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
            emitToast("请先选择一台已绑定的远程电视")
            return
        }
        if (!device.isOnline) {
            emitToast("该电视当前离线，无法获取远程截屏")
            return
        }
        val epoch = cloudSessionEpoch
        snapshotJob?.cancel()
        snapshotJob = launchCloudJob {
            _uiState.update {
                it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Capturing(0, SNAPSHOT_MAX_ATTEMPTS)))
            }
            appendLog(LogDirection.TX, "远程截屏指令 (actionType=003)", "deviceId=${device.deviceId}")
            val trigger = executeWithCloudAutoRefresh(epoch) { sess ->
                PlatformBridge.cloudTriggerRemoteSnapshot(sess, device.deviceId)
            }
            if (!isActive || epoch != cloudSessionEpoch) return@launchCloudJob
            if (trigger.isFailure) {
                val msg = trigger.exceptionOrNull()?.message ?: "触发远程截屏失败"
                _uiState.update { it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(msg))) }
                emitToast(msg)
                appendLog(LogDirection.ERR, "触发远程截屏失败", msg)
                return@launchCloudJob
            }

            delay(1_000L)
            var lastPollError: String? = null
            for (attempt in 1..SNAPSHOT_MAX_ATTEMPTS) {
                if (!isActive || epoch != cloudSessionEpoch) return@launchCloudJob
                _uiState.update {
                    it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Capturing(attempt, SNAPSHOT_MAX_ATTEMPTS)))
                }
                val pollRes = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudPollRemoteSnapshotUrl(sess, device.deviceId)
                }
                if (!isActive || epoch != cloudSessionEpoch) return@launchCloudJob
                if (pollRes.isFailure) {
                    val err = pollRes.exceptionOrNull()
                    lastPollError = err?.message
                    if (err is CloudTokenExpiredException) {
                        val msg = err.message ?: "登录凭证已过期，请重新登录"
                        _uiState.update { it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(msg))) }
                        emitToast(msg)
                        appendLog(LogDirection.ERR, "远程截屏鉴权失败", msg)
                        return@launchCloudJob
                    }
                }
                val url = pollRes.getOrNull()
                if (!url.isNullOrBlank()) {
                    // Presigned URLs already carry query signatures and break if mutated; only cache-bust bare URLs
                    val downloadUrl = if (url.contains('?')) url else appendTickParam(url, PlatformBridge.currentTimeMillis())
                    val imgRes = PlatformBridge.cloudDownloadBytes(downloadUrl).let { first ->
                        if (first.isFailure && downloadUrl != url) {
                            PlatformBridge.cloudDownloadBytes(url)
                        } else {
                            first
                        }
                    }
                    if (!isActive || epoch != cloudSessionEpoch || _uiState.value.cloud.selectedDevice?.deviceId != device.deviceId) {
                        return@launchCloudJob
                    }
                    imgRes.onSuccess { bytes ->
                        val timeText = PlatformBridge.formatClockTime(PlatformBridge.currentTimeMillis())
                        _uiState.update { state ->
                            if (state.cloud.selectedDevice?.deviceId != device.deviceId) {
                                state
                            } else {
                                state.copy(
                                    cloud = state.cloud.copy(
                                        snapshotState = CloudSnapshotState.Loaded(
                                            imageUrl = url,
                                            imageBytes = bytes,
                                            capturedAtText = timeText
                                        )
                                    )
                                )
                            }
                        }
                        emitToast("已获取电视远程截屏")
                        appendLog(LogDirection.RX, "远程截屏获取成功", "${bytes.size} bytes")
                        return@launchCloudJob
                    }.onFailure { dlErr ->
                        val msg = dlErr.message ?: "下载截屏图片失败"
                        _uiState.update { it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(msg))) }
                        emitToast(msg)
                        appendLog(LogDirection.ERR, "远程截屏图片下载失败", msg)
                        return@launchCloudJob
                    }
                }
                if (attempt < SNAPSHOT_MAX_ATTEMPTS) {
                    delay(SNAPSHOT_RETRY_INTERVAL_MS)
                }
            }
            if (!isActive || epoch != cloudSessionEpoch) return@launchCloudJob
            val timeoutMsg = lastPollError?.let { "远程截屏失败：$it" }
                ?: "等待电视上传远程截屏超时（已轮询 $SNAPSHOT_MAX_ATTEMPTS 次），请稍后重试"
            _uiState.update { it.copy(cloud = it.cloud.copy(snapshotState = CloudSnapshotState.Error(timeoutMsg))) }
            emitToast(timeoutMsg)
            appendLog(LogDirection.ERR, "远程截屏轮询超时", timeoutMsg)
        }
    }

    fun cloudRemotePowerOff() {
        val device = _uiState.value.cloud.selectedDevice
        if (device == null) {
            emitToast("请先选择一台远程电视")
            return
        }
        if (!device.isOnline) {
            emitToast("设备当前离线，官方协议暂不支持远程开机")
            return
        }
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        appendLog(LogDirection.TX, "发送远程关机指令 (actionType=002)", "deviceId=${device.deviceId}")
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudRemotePowerOff(sess, device.deviceId)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess {
                    emitToast("已向 ${device.displayName} 下发远程关机指令")
                    appendLog(LogDirection.RX, "远程关机指令下发成功", device.displayName)
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "远程关机失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "远程关机失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudRemotePlayUrl(videoUrl: String) {
        val device = _uiState.value.cloud.selectedDevice
        if (device == null) {
            emitToast("请先选择一台远程电视")
            return
        }
        if (!device.isOnline) {
            emitToast("设备当前离线，无法推送远程播放链接")
            return
        }
        val cleanUrl = videoUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            emitToast("请输入 http:// 或 https:// 开头的视频链接")
            return
        }
        if (cleanUrl.any { it == '"' || it == '\r' || it == '\n' || it == '\\' }) {
            emitToast("视频链接包含非法控制字符或引号")
            return
        }
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        appendLog(LogDirection.TX, "发送远程播控推送 (actionType=004)", "deviceId=${device.deviceId} url=${stripUrlQuery(cleanUrl)}")
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudRemotePlayUrl(sess, device.deviceId, cleanUrl)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess {
                    emitToast("已向 ${device.displayName} 推送远程播放链接")
                    appendLog(LogDirection.RX, "远程播放链接推送成功", device.displayName)
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "远程推送播放失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "远程推送播放失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudBindCurrentLanDevice() {
        val state = _uiState.value
        if (!state.cloud.isLoggedIn) {
            emitToast("请先在「远程控制」登录 TCL 账号")
            return
        }
        val connected = state.connectionState as? ConnectionState.Connected
        if (connected == null) {
            emitToast("当前未连接局域网电视设备")
            return
        }
        val tvDeviceId = connected.handshake.tvDeviceId.trim()
        if (tvDeviceId.isEmpty()) {
            emitToast("当前电视握手响应未返回云端 deviceId，请使用电视端二维码绑定")
            return
        }
        val alreadyBound = state.cloud.familyInfo?.devices.orEmpty()
            .any { it.deviceId.equals(tvDeviceId, ignoreCase = true) }
        if (alreadyBound) {
            cloudSelectDevice(tvDeviceId)
            emitToast("「${connected.device.name}」已绑定在当前 TCL 账号家庭中")
            return
        }
        cloudBindTvDevice(tvDeviceId)
    }

    fun cloudBindTvDevice(qrOrDeviceId: String) {
        val parsed = CloudQrParser.extractTvDeviceId(qrOrDeviceId)
        if (parsed.isFailure) {
            emitToast(parsed.exceptionOrNull()?.message ?: "无效的绑定参数")
            return
        }
        val tvDeviceId = parsed.getOrThrow()
        if (!tryClaimCloudOperation()) return
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        val epoch = cloudSessionEpoch
        appendLog(LogDirection.TX, "绑定远程电视", "familyId=$familyId deviceId=$tvDeviceId")
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudBindTvDevice(sess, familyId, tvDeviceId)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess { updatedFamily ->
                    if (updatedFamily.devices.isNotEmpty()) {
                        var selectionChanged = false
                        _uiState.update { state ->
                            selectionChanged = state.cloud.selectedDeviceId != null && state.cloud.selectedDeviceId != tvDeviceId
                            state.copy(
                                cloud = state.cloud.copy(
                                    familyInfo = updatedFamily,
                                    selectedDeviceId = tvDeviceId,
                                    snapshotState = if (selectionChanged) CloudSnapshotState.Idle else state.cloud.snapshotState
                                )
                            )
                        }
                        if (selectionChanged) {
                            snapshotJob?.cancel()
                            snapshotJob = null
                        }
                    } else {
                        cloudRefreshFamilyInfo(silent = true, useCurrentFamilyId = false)
                    }
                    emitToast("已绑定远程电视 ($tvDeviceId)")
                    appendLog(LogDirection.RX, "远程电视绑定成功", "devices=${updatedFamily.devices.size}")
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "绑定电视失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "绑定远程电视失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudRemoveTvDevice(tvDeviceId: String) {
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        if (familyId.isBlank()) return
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudRemoveTvDevice(sess, familyId, tvDeviceId)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess {
                    if (_uiState.value.cloud.selectedDeviceId == tvDeviceId) {
                        snapshotJob?.cancel()
                        snapshotJob = null
                        _uiState.update {
                            it.copy(
                                cloud = it.cloud.copy(
                                    selectedDeviceId = null,
                                    snapshotState = CloudSnapshotState.Idle
                                )
                            )
                        }
                    }
                    emitToast("已解绑远程电视")
                    appendLog(LogDirection.SYS, "已解绑远程电视", tvDeviceId)
                    cloudRefreshFamilyInfo(silent = true)
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "解绑失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "解绑远程电视失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudAcceptInvite(inviteCode: String) {
        val clean = inviteCode.trim()
        if (clean.isEmpty()) {
            emitToast("请输入家庭邀请码")
            return
        }
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudAcceptFamilyInvite(sess, clean)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess {
                    _uiState.update { it.copy(cloud = it.cloud.copy(inviteCode = null)) }
                    emitToast("已成功加入家庭，正在同步设备")
                    appendLog(LogDirection.SYS, "通过邀请码加入家庭成功")
                    cloudRefreshFamilyInfo(silent = true, useCurrentFamilyId = false)
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "加入家庭失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "通过邀请码加入家庭失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudCreateInvite() {
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        if (familyId.isBlank()) {
            emitToast("当前尚未加入任何家庭，请先绑定一台电视")
            return
        }
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudCreateFamilyInvite(sess, familyId)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess { code ->
                    _uiState.update { it.copy(cloud = it.cloud.copy(inviteCode = code)) }
                    emitToast("已生成家庭邀请码：${code.code}")
                    appendLog(LogDirection.RX, "生成家庭邀请码", maskInviteCode(code.code))
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "生成邀请码失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "生成邀请码失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    fun cloudUpdateFamilyName(newName: String) {
        val familyId = _uiState.value.cloud.familyInfo?.familyId.orEmpty()
        val clean = newName.trim()
        if (familyId.isBlank() || clean.isEmpty()) return
        if (!tryClaimCloudOperation()) return
        val epoch = cloudSessionEpoch
        launchCloudJob {
            try {
                val res = executeWithCloudAutoRefresh(epoch) { sess ->
                    PlatformBridge.cloudUpdateFamilyName(sess, familyId, clean)
                }
                if (epoch != cloudSessionEpoch) return@launchCloudJob
                res.onSuccess { updated ->
                    // Preserve existing devices/members when /updateInfo only returns updated metadata
                    _uiState.update { state ->
                        val current = state.cloud.familyInfo
                        val merged = if (current != null) {
                            current.copy(
                                name = updated.name.ifBlank { clean },
                                devices = updated.devices.ifEmpty { current.devices },
                                members = updated.members.ifEmpty { current.members }
                            )
                        } else {
                            updated.copy(name = updated.name.ifBlank { clean })
                        }
                        state.copy(cloud = state.cloud.copy(familyInfo = merged))
                    }
                    emitToast("家庭名称已更新为：$clean")
                    appendLog(LogDirection.SYS, "更新家庭名称", clean)
                }.onFailure { err ->
                    if (err is CancellationException) return@onFailure
                    val msg = err.message ?: "更新家庭名称失败"
                    emitToast(msg)
                    appendLog(LogDirection.ERR, "更新家庭名称失败", msg)
                }
            } finally {
                if (epoch == cloudSessionEpoch) {
                    _uiState.update { it.copy(cloud = it.cloud.copy(isOperating = false)) }
                }
            }
        }
    }

    private suspend fun <T> executeWithCloudAutoRefresh(
        expectedEpoch: Long,
        block: suspend (TclAccountSession) -> Result<T>
    ): Result<T> {
        if (expectedEpoch != cloudSessionEpoch) {
            return Result.failure(CancellationException("会话已变更"))
        }
        val current = _uiState.value.cloud.session
            ?: return Result.failure(CloudTokenExpiredException("请先登录 TCL 账号"))
        val first = block(current)
        if (first.isSuccess) return first

        if (first.exceptionOrNull() !is CloudTokenExpiredException || current.refreshToken.isBlank()) {
            return first
        }

        // Single-flight token refresh protected by cloudAuthMutex with failure cooldown
        val refreshedSession = cloudAuthMutex.withLock {
            if (expectedEpoch != cloudSessionEpoch) return Result.failure(CancellationException("会话已变更"))
            val latest = _uiState.value.cloud.session
                ?: return Result.failure(CloudTokenExpiredException("请先登录 TCL 账号"))
            if (latest.token != current.token) {
                latest
            } else {
                val now = PlatformBridge.currentTimeMillis()
                if (lastFailedRefreshToken == latest.refreshToken &&
                    (now - lastFailedRefreshAtMs) < TOKEN_REFRESH_FAILURE_COOLDOWN_MS
                ) {
                    null
                } else {
                    appendLog(LogDirection.SYS, "检测到 Token 失效，自动刷新凭证后重试")
                    val refreshed = PlatformBridge.cloudRefreshToken(latest)
                    if (expectedEpoch != cloudSessionEpoch) return Result.failure(CancellationException("会话已变更"))
                    if (refreshed.isSuccess) {
                        val newSession = refreshed.getOrThrow()
                        lastFailedRefreshToken = null
                        lastFailedRefreshAtMs = 0L
                        if (expectedEpoch == cloudSessionEpoch) {
                            PlatformBridge.saveCloudSession(newSession)
                            _uiState.update { state ->
                                if (expectedEpoch == cloudSessionEpoch && state.cloud.session?.accountId == latest.accountId) {
                                    state.copy(cloud = state.cloud.copy(session = newSession))
                                } else {
                                    state
                                }
                            }
                        }
                        newSession
                    } else {
                        lastFailedRefreshToken = latest.refreshToken
                        lastFailedRefreshAtMs = now
                        val errMsg = refreshed.exceptionOrNull()?.message ?: "RefreshToken 已失效"
                        appendLog(LogDirection.ERR, "自动刷新 Token 失败", errMsg)
                        null
                    }
                }
            }
        } ?: return first

        if (expectedEpoch != cloudSessionEpoch) return Result.failure(CancellationException("会话已变更"))
        return block(refreshedSession)
    }

    private fun maskPhone(phone: String): String {
        return if (phone.length >= 7) "${phone.take(3)}****${phone.takeLast(4)}" else phone
    }

    private fun maskInviteCode(code: String): String {
        val clean = code.trim()
        return if (clean.length <= 4) "****" else "${clean.take(2)}****${clean.takeLast(2)}"
    }

    private fun stripUrlQuery(url: String): String {
        val noQuery = url.substringBefore("?").substringBefore("#")
        val schemeSep = noQuery.indexOf("://")
        if (schemeSep < 0) return noQuery
        val authorityStart = schemeSep + 3
        val pathStart = noQuery.indexOf('/', authorityStart).let { if (it < 0) noQuery.length else it }
        val authority = noQuery.substring(authorityStart, pathStart)
        val atIdx = authority.lastIndexOf('@')
        return if (atIdx >= 0) {
            noQuery.substring(0, authorityStart) + authority.substring(atIdx + 1) + noQuery.substring(pathStart)
        } else {
            noQuery
        }
    }

    private fun appendTickParam(url: String, tick: Long): String {
        val fragIdx = url.indexOf('#')
        val base = if (fragIdx >= 0) url.substring(0, fragIdx) else url
        val frag = if (fragIdx >= 0) url.substring(fragIdx) else ""
        val sep = if (base.contains("?")) "&" else "?"
        return "$base${sep}tick=$tick$frag"
    }

    fun dispose() {
        nextCloudSessionEpoch()
        cloudSessionScope.cancel()
        connectJob?.cancel()
        snapshotJob?.cancel()
        familyRefreshJob?.cancel()
        smsSendJob?.cancel()
        smsCooldownJob?.cancel()
        tvAppsTimeoutJob?.cancel()
        updateCheckJob?.cancel()
        updateDownloadJob?.cancel()
        wakeTvJob?.cancel()
        autoReconnectJob?.cancel()
        foregroundProbeJob?.cancel()
        stopDiscovery(silent = true)
        disconnectInternal(silent = true, byUser = false)
        commandChannel.close()
        logChannel.close()
        apkHttpServer.stop()
        scope.cancel()
    }

    private fun appendLog(direction: LogDirection, summary: String, raw: String = "") {
        logChannel.trySend(PendingLog(direction, summary, raw))
    }

    companion object {
        private const val TCP_CONNECT_TIMEOUT_MS = 5_000
        private const val HANDSHAKE_TIMEOUT_MS = 5_000L
        private const val AUTO_TCP_CONNECT_TIMEOUT_MS = 2_200
        private const val AUTO_HANDSHAKE_TIMEOUT_MS = 3_000L
        private const val WAKE_TCP_CONNECT_TIMEOUT_MS = 1_800
        private const val WAKE_HANDSHAKE_TIMEOUT_MS = 2_000L
        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        private const val HEARTBEAT_RX_TIMEOUT_MS = 16_000L
        private const val LEGACY_SILENCE_PROBE_MS = 30_000L
        private const val PROBE_HEARTBEAT_WAIT_MS = 1_200L
        private const val PROBE_HANDSHAKE_WAIT_MS = 2_000L
        private const val DEVICE_REAPPEAR_THRESHOLD_MS = 10_000L
        private const val STALE_DEVICE_TTL_MS = 30_000L
        private const val RESUME_HINT_COOLDOWN_MS = 3_000L
        private const val COMMAND_THROTTLE_MS = 40L
        private const val AUTO_FAIL_LOG_THROTTLE_MS = 60_000L
        private const val SNAPSHOT_MAX_ATTEMPTS = 8
        private const val SNAPSHOT_RETRY_INTERVAL_MS = 2_500L
        private const val TOKEN_REFRESH_FAILURE_COOLDOWN_MS = 15_000L
        private const val APK_PUSH_INACTIVITY_TIMEOUT_MS = 90_000L
    }
}
