package com.tcast.cmp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.tcast.cmp.platform.PlatformBridge
import com.tcast.cmp.protocol.AppUpdateDownloadState
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.LanSnapshotPreview
import com.tcast.cmp.theme.AccentIconBadge
import com.tcast.cmp.theme.TcastRadii
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import com.tcast.cmp.protocol.VersionComparator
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
    isAppInForeground: Boolean = true,
    networkReconnectTick: Long = 0L,
    networkLostTick: Long = 0L,
    foregroundResumeTick: Long = 0L,
    onRegisterBackInterceptor: ((() -> Boolean)?) -> Unit = {},
    onSystemBarThemeChanged: (useDarkBars: Boolean) -> Unit = {}
) {
    val systemDark = isSystemInDarkTheme()
    var showDeviceCenter by rememberSaveable { mutableStateOf(false) }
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

    LaunchedEffect(isAppInForeground) {
        if (isAppInForeground) {
            controller.onAppForeground()
        } else {
            controller.onAppBackground()
        }
    }

    LaunchedEffect(networkReconnectTick) {
        if (networkReconnectTick > 0L) {
            controller.onNetworkAvailable()
        }
    }

    LaunchedEffect(networkLostTick) {
        if (networkLostTick > 0L) {
            controller.onNetworkLost()
        }
    }

    LaunchedEffect(foregroundResumeTick) {
        if (foregroundResumeTick > 0L) {
            controller.onForegroundResumeHint()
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

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // Require enough height as well so landscape phones don't get clipped by a tall DesktopRail
            val useRail = maxWidth >= 840.dp && maxHeight >= 500.dp
            val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            // Keep Android status/navigation bar icon contrast synced with dark theme & full-screen dark terminal
            val useDarkSystemBars = darkTheme || (!showDeviceCenter && pagerState.currentPage == 3)
            LaunchedEffect(useDarkSystemBars) {
                onSystemBarThemeChanged(useDarkSystemBars)
            }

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
                                    showHeaderThemeToggle = false,
                                    darkTheme = darkTheme,
                                    onToggleTheme = toggleTheme,
                                    statusLabel = statusLabel,
                                    statusTint = statusTint,
                                    onOpenDeviceCenter = openDeviceCenter,
                                    onRemoteTouchpadModeChanged = { isRemoteTouchpadActive = it },
                                    bottomPadding = if (isImeVisible) 12.dp else navBarBottom + 12.dp,
                                    terminalBottomPadding = if (isImeVisible) 12.dp else navBarBottom + 12.dp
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
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                if (showDeviceCenter) {
                                    @Suppress("DEPRECATION")
                                    invisibleToUser()
                                }
                            }
                    ) { page ->
                        saveableStateHolder.SaveableStateProvider(key = page) {
                            MainTabContent(
                                page = page,
                                state = state,
                                controller = controller,
                                isWide = false,
                                showHeaderThemeToggle = true,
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

            val lanShot = state.lanSnapshotPreview
            if (lanShot != null) {
                LanSnapshotPreviewDialog(
                    lanShot = lanShot,
                    onDismiss = { controller.clearLanSnapshotPreview() },
                    onOpenUrl = { controller.openExternalUrl(it) }
                )
            }

            val promptRelease = state.updatePromptRelease
            if (promptRelease != null && lanShot == null) {
                val isPromptIgnored = state.settings.ignoredUpdateVersion.isNotBlank() &&
                    VersionComparator.compare(promptRelease.versionName, state.settings.ignoredUpdateVersion) == 0
                UpdateAvailableDialog(
                    release = promptRelease,
                    downloadState = state.updateDownloadState,
                    isVersionIgnored = isPromptIgnored,
                    onDownloadAndInstall = { controller.downloadAndInstallUpdate() },
                    onCancelDownload = { controller.cancelUpdateDownload() },
                    onInstallDownloaded = { controller.installDownloadedUpdate() },
                    onOpenUrl = { controller.openExternalUrl(it) },
                    onIgnoreVersion = { controller.ignoreUpdateVersion(promptRelease) },
                    onClearIgnoreVersion = { controller.clearIgnoredUpdateVersion() },
                    onDismiss = { controller.dismissUpdatePrompt() }
                )
            }
        }
    }
}

@Composable
private fun UpdateAvailableDialog(
    release: GitHubReleaseInfo,
    downloadState: AppUpdateDownloadState,
    isVersionIgnored: Boolean,
    onDownloadAndInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onIgnoreVersion: () -> Unit,
    onClearIgnoreVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    val canInAppInstall = PlatformBridge.supportsInAppUpdate &&
        release.assetName.endsWith(".apk", ignoreCase = true)
    val activeDownload = when (downloadState) {
        is AppUpdateDownloadState.Downloading ->
            if (downloadState.tagName == release.tagName) downloadState else AppUpdateDownloadState.Idle
        is AppUpdateDownloadState.Verifying ->
            if (downloadState.tagName == release.tagName) downloadState else AppUpdateDownloadState.Idle
        is AppUpdateDownloadState.ReadyToInstall ->
            if (downloadState.tagName == release.tagName) downloadState else AppUpdateDownloadState.Idle
        is AppUpdateDownloadState.Failed ->
            if (downloadState.tagName == release.tagName) downloadState else AppUpdateDownloadState.Idle
        AppUpdateDownloadState.Idle -> AppUpdateDownloadState.Idle
    }
    val isBusy = activeDownload is AppUpdateDownloadState.Downloading ||
        activeDownload is AppUpdateDownloadState.Verifying

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ext.cardSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AccentIconBadge(
                    icon = Icons.Rounded.NewReleases,
                    tint = ext.semanticAmber,
                    size = 38.dp,
                    iconSize = 20.dp,
                    radius = TcastRadii.sm
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "发现新版本 ${release.tagName}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = ext.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${AppBuildInfo.VERSION_NAME} → ${release.tagName}" +
                            if (release.publishedAt.isNotBlank()) " · ${release.publishedAt}" else "",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ext.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp, max = 180.dp)
                        .clip(RoundedCornerShape(TcastRadii.sm))
                        .background(ext.subtleSurface)
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = release.releaseNotes.ifBlank { "前往 GitHub Releases 查看本版本完整更新内容。" },
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = ext.textPrimary
                    )
                }

                if (release.assetName.isNotBlank()) {
                    val sizeText = if (release.assetSizeBytes > 0L) {
                        " (${formatDialogByteSize(release.assetSizeBytes)})"
                    } else {
                        ""
                    }
                    Text(
                        text = "安装包：${release.assetName}$sizeText",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ext.accentCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when (activeDownload) {
                    is AppUpdateDownloadState.Downloading -> {
                        val pct = activeDownload.progress?.let { (it * 100f).toInt().coerceIn(0, 100) }
                        val progressText = buildString {
                            append(formatDialogByteSize(activeDownload.downloadedBytes))
                            if (activeDownload.totalBytes > 0L) {
                                append(" / ")
                                append(formatDialogByteSize(activeDownload.totalBytes))
                            }
                            if (pct != null) append(" · $pct%")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("正在下载更新...", fontSize = 12.sp, color = ext.textPrimary, fontWeight = FontWeight.Medium)
                                Text(progressText, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = ext.primaryBlue)
                            }
                            if (activeDownload.progress != null) {
                                LinearProgressIndicator(
                                    progress = { activeDownload.progress!! },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = ext.primaryBlue,
                                    trackColor = ext.primaryBlue.copy(alpha = 0.16f)
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = ext.primaryBlue,
                                    trackColor = ext.primaryBlue.copy(alpha = 0.16f)
                                )
                            }
                        }
                    }
                    is AppUpdateDownloadState.Verifying -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("正在校验安装包完整性...", fontSize = 12.sp, color = ext.textPrimary, fontWeight = FontWeight.Medium)
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = ext.accentCyan,
                                trackColor = ext.accentCyan.copy(alpha = 0.16f)
                            )
                        }
                    }
                    is AppUpdateDownloadState.ReadyToInstall -> {
                        val hint = activeDownload.permissionHint
                        Text(
                            text = hint ?: "安装包已校验就绪，点击「立即安装」调起系统安装器。",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = if (hint != null) ext.semanticAmber else ext.semanticGreen
                        )
                    }
                    is AppUpdateDownloadState.Failed -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = activeDownload.message,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = ext.semanticRed
                            )
                            TextButton(
                                onClick = {
                                    onOpenUrl(release.downloadUrl)
                                    onDismiss()
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text("改用浏览器下载", fontSize = 12.sp, color = ext.primaryBlue)
                            }
                        }
                    }
                    AppUpdateDownloadState.Idle -> Unit
                }

                if (!isBusy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        TextButton(
                            onClick = if (isVersionIgnored) onClearIgnoreVersion else onIgnoreVersion,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = ext.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isVersionIgnored) "已忽略自动提示（点击恢复）" else "忽略此版本更新",
                                fontSize = 12.sp,
                                color = ext.textSecondary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                isBusy -> {
                    Button(
                        onClick = onDismiss,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.buttonPrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Text("后台下载", fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
                activeDownload is AppUpdateDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = onInstallDownloaded,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.buttonPrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("立即安装", fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
                else -> {
                    Button(
                        onClick = {
                            if (canInAppInstall) {
                                onDownloadAndInstall()
                            } else {
                                onOpenUrl(release.downloadUrl)
                                onDismiss()
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.buttonPrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = if (canInAppInstall) Icons.Rounded.InstallMobile else Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = when {
                                !canInAppInstall -> "前往下载"
                                activeDownload is AppUpdateDownloadState.Failed -> "重试下载"
                                else -> "下载并安装"
                            },
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (isBusy) {
                TextButton(onClick = onCancelDownload) {
                    Text("取消下载", color = ext.semanticRed)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("稍后再说", color = ext.textSecondary)
                }
            }
        }
    )
}

private fun formatDialogByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024L
    val mb = 1024L * 1024L
    return when {
        bytes >= mb -> {
            val tenths = (bytes * 10L) / mb
            "${tenths / 10}.${tenths % 10} MB"
        }
        bytes >= kb -> "${bytes / kb} KB"
        else -> "$bytes B"
    }
}

private sealed interface GlobalLanImageDecodeState {
    data object Decoding : GlobalLanImageDecodeState
    data class Decoded(val bitmap: ImageBitmap) : GlobalLanImageDecodeState
    data object Failed : GlobalLanImageDecodeState
}

@Composable
private fun LanSnapshotPreviewDialog(
    lanShot: LanSnapshotPreview,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val ext = TcastThemeTokens.colors
    val decodeState by produceState<GlobalLanImageDecodeState>(
        initialValue = GlobalLanImageDecodeState.Decoding,
        key1 = lanShot.imageBytes
    ) {
        val bmp = withContext(Dispatchers.Default) {
            PlatformBridge.decodeImageBitmap(lanShot.imageBytes)
        }
        value = if (bmp != null) GlobalLanImageDecodeState.Decoded(bmp) else GlobalLanImageDecodeState.Failed
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("局域网电视截屏 (${lanShot.capturedAtText})", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(ext.terminalCanvas),
                contentAlignment = Alignment.Center
            ) {
                when (val ds = decodeState) {
                    GlobalLanImageDecodeState.Decoding -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF22D3EE),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                            Text("正在解码截屏...", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        }
                    }
                    is GlobalLanImageDecodeState.Decoded -> {
                        Image(
                            bitmap = ds.bitmap,
                            contentDescription = "局域网电视截屏",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    GlobalLanImageDecodeState.Failed -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFF87171), modifier = Modifier.size(26.dp))
                            Text(
                                text = "图片解码失败，可点击下方「浏览器打开原图」查看",
                                fontSize = 12.sp,
                                color = Color(0xFFFCA5A5),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        dismissButton = {
            TextButton(onClick = { onOpenUrl(lanShot.imageUrl) }) {
                Text("浏览器打开原图")
            }
        }
    )
}

@Composable
private fun MainTabContent(
    page: Int,
    state: TcastUiState,
    controller: TcastController,
    isWide: Boolean,
    showHeaderThemeToggle: Boolean,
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
            if (showHeaderThemeToggle) {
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
                onWakeTv = { controller.wakeUpTv() },
                onOpenDeviceCenter = onOpenDeviceCenter,
                onTouchpadModeChanged = onRemoteTouchpadModeChanged,
                bottomPadding = bottomPadding
            )
            1 -> CloudRemoteScreen(
                cloudState = state.cloud,
                connectedLanDevice = state.connectionState as? ConnectionState.Connected,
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
                onBindCurrentLanDevice = { controller.cloudBindCurrentLanDevice() },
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
                onSetAutoCheckUpdatesOnLaunch = { controller.setAutoCheckUpdatesOnLaunch(it) },
                onClearIgnoredUpdateVersion = { controller.clearIgnoredUpdateVersion() },
                onSetCustomDeviceName = { controller.setCustomDeviceName(it) },
                onForgetRemembered = { controller.forgetRememberedDevice() },
                onOpenDeviceCenter = onOpenDeviceCenter,
                onCheckUpdates = { controller.checkForUpdates() },
                onDownloadAndInstallUpdate = { controller.downloadAndInstallUpdate() },
                onCancelUpdateDownload = { controller.cancelUpdateDownload() },
                onInstallDownloadedUpdate = { controller.installDownloadedUpdate() },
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
                onBindCurrentLanDevice = { controller.cloudBindCurrentLanDevice() },
                onWakeTv = { controller.wakeUpTv(it) },
                bottomPadding = 16.dp
            )
        }
    }
}
