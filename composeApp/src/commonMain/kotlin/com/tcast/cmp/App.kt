package com.tcast.cmp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.tcast.cmp.protocol.ConnectionState
import com.tcast.cmp.protocol.TcastController
import com.tcast.cmp.protocol.TcastUiState
import com.tcast.cmp.protocol.ThemeMode
import com.tcast.cmp.theme.DesktopRail
import com.tcast.cmp.theme.DeviceCenterPill
import com.tcast.cmp.theme.FloatingBottomDock
import com.tcast.cmp.theme.NavTabItem
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastTheme
import com.tcast.cmp.theme.TcastThemeTokens
import com.tcast.cmp.theme.TwoLayerSoftTonalShell
import com.tcast.cmp.ui.AppsScreen
import com.tcast.cmp.ui.CloudRemoteScreen
import com.tcast.cmp.ui.DevicesScreen
import com.tcast.cmp.ui.RemoteScreen
import com.tcast.cmp.ui.SettingsAboutScreen
import com.tcast.cmp.ui.TerminalScreen
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun App(
    onRegisterBackInterceptor: ((() -> Boolean)?) -> Unit = {},
    onSystemBarThemeChanged: (useDarkBars: Boolean) -> Unit = {}
) {
    val systemDark = isSystemInDarkTheme()
    var showDeviceCenter by remember { mutableStateOf(false) }
    var isRemoteTouchpadActive by remember { mutableStateOf(false) }

    val controller = remember { TcastController() }
    val state by controller.uiState.collectAsState()
    val darkTheme = when (state.settings.themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val toggleTheme = {
        controller.setThemeMode(if (darkTheme) ThemeMode.Light else ThemeMode.Dark)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val saveableStateHolder = rememberSaveableStateHolder()

    DisposableEffect(controller) {
        onDispose {
            onRegisterBackInterceptor(null)
            controller.dispose()
        }
    }

    LaunchedEffect(showDeviceCenter) {
        onRegisterBackInterceptor(
            if (showDeviceCenter) {
                {
                    showDeviceCenter = false
                    true
                }
            } else {
                null
            }
        )
    }

    LaunchedEffect(state.toastEvent) {
        val event = state.toastEvent ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(event.message)
        controller.clearToast(event.id)
    }

    TcastTheme(darkTheme = darkTheme) {
        val ext = TcastThemeTokens.colors
        val navItems = remember {
            listOf(
                NavTabItem("遥控", Icons.Rounded.SettingsRemote) { TcastThemeTokens.colors.primaryBlue },
                NavTabItem("远控", Icons.Rounded.Public) { TcastThemeTokens.colors.semanticViolet },
                NavTabItem("应用", Icons.Rounded.Apps) { TcastThemeTokens.colors.accentPurple },
                NavTabItem("终端", Icons.Rounded.Terminal) { TcastThemeTokens.colors.semanticSky },
                NavTabItem("设置", Icons.Rounded.Settings) { TcastThemeTokens.colors.accentCyan }
            )
        }

        val pagerState = rememberPagerState(initialPage = 0, pageCount = { navItems.size })

        // Keep Android status/navigation bar icon contrast synced with dark theme & dark terminal screen
        val useDarkSystemBars = darkTheme || (!showDeviceCenter && pagerState.currentPage == 3)
        LaunchedEffect(useDarkSystemBars) {
            onSystemBarThemeChanged(useDarkSystemBars)
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp
            val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            val statusLabel = when (val cs = state.connectionState) {
                is ConnectionState.Connected -> cs.device.name
                is ConnectionState.Connecting -> "连接中..."
                is ConnectionState.Error -> "连接异常"
                ConnectionState.Disconnected -> if (state.isScanning) "搜索设备" else "未连接"
            }
            val statusTint = when (state.connectionState) {
                is ConnectionState.Connected -> ext.semanticGreen
                is ConnectionState.Connecting -> ext.semanticAmber
                is ConnectionState.Error -> ext.semanticRed
                ConnectionState.Disconnected -> if (state.isScanning) ext.accentCyan else ext.textSecondary
            }

            val openDeviceCenter = { showDeviceCenter = true }
            val closeDeviceCenter = { showDeviceCenter = false }

            if (useRail) {
                Row(modifier = Modifier.fillMaxSize()) {
                    DesktopRail(
                        items = navItems,
                        selectedIndex = if (showDeviceCenter) -1 else pagerState.currentPage,
                        onSelect = { idx ->
                            showDeviceCenter = false
                            scope.launch { pagerState.scrollToPage(idx) }
                        },
                        isDarkTheme = darkTheme,
                        onToggleTheme = toggleTheme,
                        themeToggleIcon = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        statusBadge = {
                            DeviceCenterPill(
                                label = statusLabel,
                                tint = statusTint,
                                onClick = openDeviceCenter,
                                selected = showDeviceCenter,
                                maxWidth = 188.dp
                            )
                        }
                    )

                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxSize()) {
                        val isWideContent = maxWidth >= 760.dp
                        if (showDeviceCenter) {
                            DeviceCenterPage(
                                state = state,
                                controller = controller,
                                isWide = isWideContent,
                                statusLabel = statusLabel,
                                statusTint = statusTint,
                                onBack = closeDeviceCenter
                            )
                        } else {
                            saveableStateHolder.SaveableStateProvider(key = pagerState.currentPage) {
                                MainTabContent(
                                    page = pagerState.currentPage,
                                    state = state,
                                    controller = controller,
                                    isWide = isWideContent,
                                    darkTheme = darkTheme,
                                    onToggleTheme = toggleTheme,
                                    statusLabel = statusLabel,
                                    statusTint = statusTint,
                                    onOpenDeviceCenter = openDeviceCenter,
                                    onRemoteTouchpadModeChanged = { isRemoteTouchpadActive = it },
                                    bottomPadding = 12.dp,
                                    terminalBottomPadding = 12.dp
                                )
                            }
                        }

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .imePadding()
                                .navigationBarsPadding()
                                .padding(bottom = 16.dp)
                        )
                    }
                }
            } else {
                val mobileContentBottomPadding = if (isImeVisible) 12.dp else navBarBottom + 88.dp
                val mobileTerminalBottomPadding = if (isImeVisible) 12.dp else 88.dp
                Box(modifier = Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !showDeviceCenter && !(pagerState.currentPage == 0 && isRemoteTouchpadActive),
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        MainTabContent(
                            page = page,
                            state = state,
                            controller = controller,
                            isWide = false,
                            darkTheme = darkTheme,
                            onToggleTheme = toggleTheme,
                            statusLabel = statusLabel,
                            statusTint = statusTint,
                            onOpenDeviceCenter = openDeviceCenter,
                            onRemoteTouchpadModeChanged = { isRemoteTouchpadActive = it },
                            bottomPadding = mobileContentBottomPadding,
                            terminalBottomPadding = mobileTerminalBottomPadding
                        )
                    }

                    AnimatedVisibility(
                        visible = !isImeVisible && !showDeviceCenter,
                        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        FloatingBottomDock(
                            items = navItems,
                            selectedIndex = pagerState.targetPage,
                            isDarkSurface = !darkTheme && pagerState.currentPage == 3,
                            onSelect = { idx ->
                                val current = pagerState.targetPage
                                if (idx != current) {
                                    scope.launch {
                                        if (abs(idx - current) == 1) {
                                            pagerState.animateScrollToPage(idx)
                                        } else {
                                            pagerState.scrollToPage(idx)
                                        }
                                    }
                                }
                            }
                        )
                    }

                    AnimatedVisibility(
                        visible = showDeviceCenter,
                        enter = slideInHorizontally(initialOffsetX = { it / 3 }) + fadeIn(),
                        exit = slideOutHorizontally(targetOffsetX = { it / 3 }) + fadeOut()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {}
                        ) {
                            DeviceCenterPage(
                                state = state,
                                controller = controller,
                                isWide = false,
                                statusLabel = statusLabel,
                                statusTint = statusTint,
                                onBack = closeDeviceCenter
                            )
                        }
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(bottom = if (!showDeviceCenter && !isImeVisible) 86.dp else 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MainTabContent(
    page: Int,
    state: TcastUiState,
    controller: TcastController,
    isWide: Boolean,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    statusLabel: String,
    statusTint: androidx.compose.ui.graphics.Color,
    onOpenDeviceCenter: () -> Unit,
    onRemoteTouchpadModeChanged: (Boolean) -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
    terminalBottomPadding: androidx.compose.ui.unit.Dp
) {
    if (page == 3) {
        // Dedicated dark immersive terminal canvas (#0B1020)
        TerminalScreen(
            state = state,
            onSendRaw = { controller.sendRawCommand(it) },
            onClearLogs = { controller.clearLogs() },
            headerAction = {
                DeviceCenterPill(
                    label = statusLabel,
                    tint = statusTint,
                    onClick = onOpenDeviceCenter,
                    isDarkSurface = true,
                    maxWidth = 136.dp
                )
            },
            bottomPadding = terminalBottomPadding
        )
        return
    }

    val ext = TcastThemeTokens.colors
    val (title, subtitle) = when (page) {
        0 -> "电视遥控器" to "局域网方向轮盘 · 触控手势 · 快捷 Intent 与文字输入"
        1 -> "远程控制" to "TCL 云端账号登录 · 广域网截屏预览 · 远程关机与家庭绑定"
        2 -> "应用推送与管理" to "本地 Ktor APK 局域网推送 · 电视端应用控制"
        else -> "设置与关于" to "外观偏好 · 自动发现策略 · GitHub Release 更新检查"
    }

    TwoLayerSoftTonalShell(
        title = title,
        subtitle = subtitle,
        headerActions = {
            DeviceCenterPill(
                label = statusLabel,
                tint = statusTint,
                onClick = onOpenDeviceCenter,
                maxWidth = if (isWide) 180.dp else 132.dp
            )
            if (!isWide) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(ext.cardSurface)
                        .clickable(onClick = onToggleTheme),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "切换主题",
                        tint = ext.primaryBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    ) {
        when (page) {
            0 -> RemoteScreen(
                state = state,
                isWide = isWide,
                onSendKey = { controller.sendRemoteKey(it) },
                onSendShortcut = { controller.sendShortcut(it) },
                onSendText = { controller.sendTextInput(it) },
                onOpenDeviceCenter = onOpenDeviceCenter,
                onTouchpadModeChanged = onRemoteTouchpadModeChanged,
                onDismissLanSnapshot = { controller.clearLanSnapshotPreview() },
                onOpenUrl = { controller.openExternalUrl(it) },
                bottomPadding = bottomPadding
            )
            1 -> CloudRemoteScreen(
                cloudState = state.cloud,
                hapticFeedbackEnabled = state.settings.hapticFeedbackEnabled,
                isWide = isWide,
                onSendSmsCode = { phone -> controller.cloudSendSmsVerifyCode(phone) },
                onCancelSmsCaptcha = { controller.cancelSmsCaptchaWait() },
                onClearLoginError = { controller.clearCloudLoginError() },
                onLoginWithSmsCode = { phone, code -> controller.cloudLoginWithSmsCode(phone, code) },
                onLoginWithPassword = { phone, pwd -> controller.cloudLoginWithPassword(phone, pwd) },
                onImportManualSession = { id, tok, ref -> controller.cloudImportManualSession(id, tok, ref) },
                onRefreshSession = { controller.cloudRefreshSession() },
                onLogout = { controller.cloudLogout() },
                onRefreshFamily = { controller.cloudRefreshFamilyInfo(silent = false) },
                onSelectDevice = { controller.cloudSelectDevice(it) },
                onCaptureSnapshot = { controller.cloudCaptureSnapshot() },
                onRemotePowerOff = { controller.cloudRemotePowerOff() },
                onRemotePlayUrl = { controller.cloudRemotePlayUrl(it) },
                onBindTvDevice = { controller.cloudBindTvDevice(it) },
                onRemoveTvDevice = { controller.cloudRemoveTvDevice(it) },
                onAcceptInvite = { controller.cloudAcceptInvite(it) },
                onCreateInvite = { controller.cloudCreateInvite() },
                onUpdateFamilyName = { controller.cloudUpdateFamilyName(it) },
                onOpenUrl = { controller.openExternalUrl(it) },
                bottomPadding = bottomPadding
            )
            2 -> AppsScreen(
                state = state,
                isWide = isWide,
                onPickApk = { controller.pickAndAddLocalApk() },
                onPushApk = { controller.pushLocalApk(it) },
                onRemoveLocalApk = { controller.removeLocalApk(it) },
                onQueryTvApps = { controller.queryTvApps() },
                onOpenTvApp = { controller.openTvApp(it) },
                onUninstallTvApp = { controller.uninstallTvApp(it) },
                bottomPadding = bottomPadding
            )
            else -> SettingsAboutScreen(
                state = state,
                isWide = isWide,
                onSetThemeMode = { controller.setThemeMode(it) },
                onSetAutoScanOnLaunch = { controller.setAutoScanOnLaunch(it) },
                onSetAutoReconnectRemembered = { controller.setAutoReconnectRemembered(it) },
                onSetHapticFeedbackEnabled = { controller.setHapticFeedbackEnabled(it) },
                onSetCustomDeviceName = { controller.setCustomDeviceName(it) },
                onForgetRemembered = { controller.forgetRememberedDevice() },
                onOpenDeviceCenter = onOpenDeviceCenter,
                onCheckUpdates = { controller.checkForUpdates() },
                onOpenUrl = { controller.openExternalUrl(it) },
                bottomPadding = bottomPadding
            )
        }
    }
}

@Composable
private fun DeviceCenterPage(
    state: TcastUiState,
    controller: TcastController,
    isWide: Boolean,
    statusLabel: String,
    statusTint: androidx.compose.ui.graphics.Color,
    onBack: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    TwoLayerSoftTonalShell(
        title = "设备中心",
        subtitle = "局域网 UDP 6537 自动发现 · TCP 6553 直连与设备记忆",
        navigationIcon = {
            Surface(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                shape = CircleShape,
                color = ext.cardSurface,
                border = BorderStroke(1.dp, ext.cardBorder)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = ext.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        },
        headerActions = {
            StatusPill(label = statusLabel, tint = statusTint, maxWidth = 136.dp)
        }
    ) {
        Box(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
            DevicesScreen(
                state = state,
                isWide = isWide,
                onStartScan = { controller.startDiscovery() },
                onStopScan = { controller.stopDiscovery() },
                onRefreshNetwork = { controller.refreshNetworkInfo() },
                onConnect = { controller.connect(it) },
                onDisconnect = { controller.disconnect() },
                onForgetRemembered = { controller.forgetRememberedDevice() },
                onManualConnect = { ip, name -> controller.addManualDeviceAndConnect(ip, name) },
                onRemoveManualDevice = { controller.removeManualDevice(it) },
                bottomPadding = 16.dp
            )
        }
    }
}
