package com.tcast.cmp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tcast.cmp.AppBuildInfo
import com.tcast.cmp.platform.PlatformBridge
import com.tcast.cmp.protocol.AppUpdateDownloadState
import com.tcast.cmp.protocol.HapticKind
import com.tcast.cmp.protocol.TcastUiState
import com.tcast.cmp.protocol.ThemeMode
import com.tcast.cmp.protocol.UpdateCheckState
import com.tcast.cmp.protocol.VersionComparator
import com.tcast.cmp.theme.AccentIconBadge
import com.tcast.cmp.theme.DsmgrSegmentedControl
import com.tcast.cmp.theme.SoftCard
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastBrandMark
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens

@Composable
fun SettingsAboutScreen(
    state: TcastUiState,
    isWide: Boolean,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAutoScanOnLaunch: (Boolean) -> Unit,
    onSetAutoReconnectRemembered: (Boolean) -> Unit,
    onSetHapticFeedbackEnabled: (Boolean) -> Unit,
    onSetAutoCheckUpdatesOnLaunch: (Boolean) -> Unit,
    onClearIgnoredUpdateVersion: () -> Unit,
    onSetCustomDeviceName: (String) -> Unit,
    onForgetRemembered: () -> Unit,
    onOpenDeviceCenter: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadAndInstallUpdate: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallDownloadedUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
    bottomPadding: Dp
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val settingsListState = rememberLazyListState()
    val aboutListState = rememberLazyListState()

    val savedDeviceName = state.settings.customDeviceName
    var nameInput by rememberSaveable { mutableStateOf(savedDeviceName) }
    var lastSyncedDeviceName by rememberSaveable { mutableStateOf(savedDeviceName) }
    LaunchedEffect(savedDeviceName) {
        if (savedDeviceName != lastSyncedDeviceName) {
            if (nameInput == lastSyncedDeviceName) {
                nameInput = savedDeviceName
            }
            lastSyncedDeviceName = savedDeviceName
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            DsmgrSegmentedControl(
                options = listOf("应用设置", "关于与更新"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.fillMaxWidth()
            )
        }

        LazyColumn(
            state = if (selectedTab == 0) settingsListState else aboutListState,
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (selectedTab == 0) {
                if (isWide) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                AppearanceCard(
                                    currentMode = state.settings.themeMode,
                                    onSelectMode = onSetThemeMode
                                )
                                InteractionFeedbackCard(
                                    hapticFeedbackEnabled = state.settings.hapticFeedbackEnabled,
                                    onSetHapticFeedbackEnabled = onSetHapticFeedbackEnabled
                                )
                                UpdatePolicyCard(
                                    autoCheckUpdatesOnLaunch = state.settings.autoCheckUpdatesOnLaunch,
                                    ignoredUpdateVersion = state.settings.ignoredUpdateVersion,
                                    onSetAutoCheckUpdatesOnLaunch = onSetAutoCheckUpdatesOnLaunch,
                                    onClearIgnoredUpdateVersion = onClearIgnoredUpdateVersion
                                )
                                NetworkOverviewCard(
                                    state = state,
                                    onOpenDeviceCenter = onOpenDeviceCenter
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                ConnectionPolicyCard(
                                    state = state,
                                    nameInput = nameInput,
                                    onNameInputChange = { nameInput = it },
                                    onSetAutoScanOnLaunch = onSetAutoScanOnLaunch,
                                    onSetAutoReconnectRemembered = onSetAutoReconnectRemembered,
                                    onSetCustomDeviceName = onSetCustomDeviceName,
                                    onForgetRemembered = onForgetRemembered
                                )
                            }
                        }
                    }
                } else {
                    item {
                        AppearanceCard(
                            currentMode = state.settings.themeMode,
                            onSelectMode = onSetThemeMode
                        )
                    }
                    item {
                        InteractionFeedbackCard(
                            hapticFeedbackEnabled = state.settings.hapticFeedbackEnabled,
                            onSetHapticFeedbackEnabled = onSetHapticFeedbackEnabled
                        )
                    }
                    item {
                        UpdatePolicyCard(
                            autoCheckUpdatesOnLaunch = state.settings.autoCheckUpdatesOnLaunch,
                            ignoredUpdateVersion = state.settings.ignoredUpdateVersion,
                            onSetAutoCheckUpdatesOnLaunch = onSetAutoCheckUpdatesOnLaunch,
                            onClearIgnoredUpdateVersion = onClearIgnoredUpdateVersion
                        )
                    }
                    item {
                        ConnectionPolicyCard(
                            state = state,
                            nameInput = nameInput,
                            onNameInputChange = { nameInput = it },
                            onSetAutoScanOnLaunch = onSetAutoScanOnLaunch,
                            onSetAutoReconnectRemembered = onSetAutoReconnectRemembered,
                            onSetCustomDeviceName = onSetCustomDeviceName,
                            onForgetRemembered = onForgetRemembered
                        )
                    }
                    item {
                        NetworkOverviewCard(
                            state = state,
                            onOpenDeviceCenter = onOpenDeviceCenter
                        )
                    }
                }
            } else {
                if (isWide) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                BrandHeroCard()
                                RepoAndChangelogCard(onOpenUrl = onOpenUrl)
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                GitHubUpdateCard(
                                    updateState = state.updateState,
                                    updateDownloadState = state.updateDownloadState,
                                    ignoredUpdateVersion = state.settings.ignoredUpdateVersion,
                                    onCheckUpdates = onCheckUpdates,
                                    onDownloadAndInstallUpdate = onDownloadAndInstallUpdate,
                                    onCancelUpdateDownload = onCancelUpdateDownload,
                                    onInstallDownloadedUpdate = onInstallDownloadedUpdate,
                                    onClearIgnoredUpdateVersion = onClearIgnoredUpdateVersion,
                                    onOpenUrl = onOpenUrl
                                )
                            }
                        }
                    }
                } else {
                    item { BrandHeroCard() }
                    item {
                        GitHubUpdateCard(
                            updateState = state.updateState,
                            updateDownloadState = state.updateDownloadState,
                            ignoredUpdateVersion = state.settings.ignoredUpdateVersion,
                            onCheckUpdates = onCheckUpdates,
                            onDownloadAndInstallUpdate = onDownloadAndInstallUpdate,
                            onCancelUpdateDownload = onCancelUpdateDownload,
                            onInstallDownloadedUpdate = onInstallDownloadedUpdate,
                            onClearIgnoredUpdateVersion = onClearIgnoredUpdateVersion,
                            onOpenUrl = onOpenUrl
                        )
                    }
                    item { RepoAndChangelogCard(onOpenUrl = onOpenUrl) }
                }
            }
        }
    }
}

@Composable
private fun AppearanceCard(
    currentMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            icon = Icons.Rounded.Palette,
            tint = ext.primaryBlue,
            title = "外观与主题",
            subtitle = "双层柔色画布 · 支持跟随系统或手动锁定"
        )
        Spacer(Modifier.height(14.dp))
        DsmgrSegmentedControl(
            options = ThemeMode.entries.map { it.label },
            selectedIndex = ThemeMode.entries.indexOf(currentMode).coerceAtLeast(0),
            onSelect = { idx -> onSelectMode(ThemeMode.entries[idx]) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun InteractionFeedbackCard(
    hapticFeedbackEnabled: Boolean,
    onSetHapticFeedbackEnabled: (Boolean) -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            icon = Icons.Rounded.Vibration,
            tint = ext.semanticViolet,
            title = "遥控与触觉反馈",
            subtitle = "方向轮盘、触控手势与遥控按键的操作反馈"
        )
        Spacer(Modifier.height(14.dp))
        SettingSwitchRow(
            title = "遥控按键震动反馈",
            subtitle = if (PlatformBridge.isDesktop) {
                "按下方向轮盘与遥控按键时触发震动反馈（移动端生效）"
            } else {
                "按下方向轮盘、触控手势与遥控器按键时提供触觉震动反馈"
            },
            checked = hapticFeedbackEnabled,
            onCheckedChange = { enabled ->
                onSetHapticFeedbackEnabled(enabled)
                if (enabled) {
                    PlatformBridge.performHaptic(HapticKind.Click)
                }
            }
        )
    }
}

@Composable
private fun UpdatePolicyCard(
    autoCheckUpdatesOnLaunch: Boolean,
    ignoredUpdateVersion: String,
    onSetAutoCheckUpdatesOnLaunch: (Boolean) -> Unit,
    onClearIgnoredUpdateVersion: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            icon = Icons.Rounded.SystemUpdateAlt,
            tint = ext.semanticGreen,
            title = "软件更新策略",
            subtitle = "GitHub Releases 启动检查与新版本提醒"
        )
        Spacer(Modifier.height(14.dp))
        SettingSwitchRow(
            title = "启动时自动检查更新",
            subtitle = "打开应用后静默检查 GitHub 新版本，有更新时弹出内容提示（不强制更新）",
            checked = autoCheckUpdatesOnLaunch,
            onCheckedChange = onSetAutoCheckUpdatesOnLaunch
        )

        val cleanIgnored = ignoredUpdateVersion.trim()
        if (cleanIgnored.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(ext.subtleSurface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "已忽略版本弹窗：v$cleanIgnored",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ext.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "后续更高版本发布时仍会自动提醒，也可随时恢复当前版本提示",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = ext.textSecondary
                    )
                }
                OutlinedButton(
                    onClick = onClearIgnoredUpdateVersion,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ext.cardBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("恢复提示", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun ConnectionPolicyCard(
    state: TcastUiState,
    nameInput: String,
    onNameInputChange: (String) -> Unit,
    onSetAutoScanOnLaunch: (Boolean) -> Unit,
    onSetAutoReconnectRemembered: (Boolean) -> Unit,
    onSetCustomDeviceName: (String) -> Unit,
    onForgetRemembered: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    val defaultName = remember { PlatformBridge.getDeviceName() }

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            icon = Icons.Rounded.Radar,
            tint = ext.accentCyan,
            title = "自动发现与连接策略",
            subtitle = "局域网 UDP 6537 扫描与记忆电视自动回连"
        )
        Spacer(Modifier.height(14.dp))

        SettingSwitchRow(
            title = "启动时自动后台扫描",
            subtitle = "打开应用后自动在局域网发送设备发现广播",
            checked = state.settings.autoScanOnLaunch,
            onCheckedChange = onSetAutoScanOnLaunch
        )

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 10.dp),
            color = ext.cardBorder
        )

        SettingSwitchRow(
            title = "自动回连记忆设备",
            subtitle = "扫描到上次成功连接的电视后自动建立控制通道",
            checked = state.settings.autoReconnectRemembered,
            onCheckedChange = onSetAutoReconnectRemembered
        )

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 12.dp),
            color = ext.cardBorder
        )

        Text(
            text = "本机上报名称（160 连接提示）",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "留空则默认使用设备型号：$defaultName",
            fontSize = 12.sp,
            color = ext.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = nameInput,
                onValueChange = onNameInputChange,
                placeholder = {
                    Text(
                        text = defaultName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSetCustomDeviceName(nameInput) }),
                shape = RoundedCornerShape(TcastRadii.sm),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onSetCustomDeviceName(nameInput) },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.buttonPrimary,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text("保存", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }

        val remembered = state.rememberedDevice
        if (remembered != null) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(ext.subtleSurface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "已记忆电视：${remembered.name}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ext.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(remembered.ip)
                            if (remembered.mac.isNotBlank()) append(" · ${remembered.mac}")
                        },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ext.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onForgetRemembered,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.4f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.semanticRed)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("清除", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun NetworkOverviewCard(
    state: TcastUiState,
    onOpenDeviceCenter: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    val effectiveName = state.settings.customDeviceName.trim().ifBlank { PlatformBridge.getDeviceName() }
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.Router,
                tint = ext.accentPurple,
                title = "局域网与本地服务",
                subtitle = "当前宿主网络接口与 APK 文件服务",
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onOpenDeviceCenter,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                border = BorderStroke(1.dp, ext.cardBorder)
            ) {
                Text("设备中心", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
        Spacer(Modifier.height(12.dp))
        InfoKeyValueRow("本机局域网 IP", state.networkInfo.localIp ?: "未检测到")
        InfoKeyValueRow("广播目标地址", "${state.networkInfo.broadcastIp ?: "255.255.255.255"}:6537")
        InfoKeyValueRow(
            "Ktor APK 服务",
            if (state.apkServerRunning) "运行中 · 端口 ${state.apkServerPort}" else "按需启动（推送时开启）"
        )
        InfoKeyValueRow("当前上报名称", effectiveName, isLast = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrandHeroCard() {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TcastBrandMark(modifier = Modifier.size(56.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "TcastDeck",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = ext.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StatusPill(
                        label = "v${AppBuildInfo.VERSION_NAME}",
                        tint = ext.primaryBlue,
                        leadingDot = false
                    )
                }
                Text(
                    text = "TCL 电视局域网与广域网遥控 · 本地 APK 推送 · 协议调试控制台",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = ext.textSecondary
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FeatureTag("局域网免登录", ext.semanticGreen)
            FeatureTag("Compose Multiplatform", ext.primaryBlue)
            FeatureTag("UDP 6537 + TCP 6553", ext.accentCyan)
            FeatureTag(if (PlatformBridge.isDesktop) "Desktop 桌面端" else "Android 移动端", ext.accentPurple)
        }
    }
}

@Composable
private fun GitHubUpdateCard(
    updateState: UpdateCheckState,
    updateDownloadState: AppUpdateDownloadState,
    ignoredUpdateVersion: String,
    onCheckUpdates: () -> Unit,
    onDownloadAndInstallUpdate: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallDownloadedUpdate: () -> Unit,
    onClearIgnoredUpdateVersion: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val ext = TcastThemeTokens.colors
    val isChecking = updateState is UpdateCheckState.Checking
    val isDownloadingOrVerifying = updateDownloadState is AppUpdateDownloadState.Downloading ||
        updateDownloadState is AppUpdateDownloadState.Verifying

    val (badgeLabel, badgeTint) = when {
        updateDownloadState is AppUpdateDownloadState.Downloading -> "下载中" to ext.primaryBlue
        updateDownloadState is AppUpdateDownloadState.Verifying -> "校验中" to ext.accentCyan
        updateDownloadState is AppUpdateDownloadState.ReadyToInstall &&
            updateState is UpdateCheckState.UpdateAvailable &&
            updateDownloadState.tagName == updateState.latest.tagName -> "待安装" to ext.semanticGreen
        updateState is UpdateCheckState.Idle -> "未检查" to ext.textSecondary
        updateState is UpdateCheckState.Checking -> "检查中..." to ext.accentCyan
        updateState is UpdateCheckState.UpToDate -> "已是最新" to ext.semanticGreen
        updateState is UpdateCheckState.UpdateAvailable -> "有新版本" to ext.semanticAmber
        updateState is UpdateCheckState.NoReleaseYet -> "暂无发行版" to ext.textSecondary
        else -> "检查失败" to ext.semanticRed
    }

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.SystemUpdateAlt,
                tint = ext.semanticGreen,
                title = "检查更新",
                subtitle = "GitHub Releases · ${AppBuildInfo.GITHUB_REPO}",
                modifier = Modifier.weight(1f)
            )
            StatusPill(label = badgeLabel, tint = badgeTint)
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "当前安装版本",
                    fontSize = 12.sp,
                    color = ext.textSecondary
                )
                Text(
                    text = "v${AppBuildInfo.VERSION_NAME}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = ext.textPrimary
                )
            }
            Button(
                onClick = onCheckUpdates,
                enabled = !isChecking && !isDownloadingOrVerifying,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.buttonPrimary,
                    contentColor = Color.White
                )
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("检查中", fontSize = 13.sp, maxLines = 1, softWrap = false)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("检查更新", fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when (updateState) {
            UpdateCheckState.Idle -> {
                UpdateStatusBox(
                    icon = Icons.Rounded.Info,
                    tint = ext.primaryBlue,
                    title = "从 GitHub Releases 获取更新",
                    body = if (PlatformBridge.supportsInAppUpdate) {
                        "点击「检查更新」比对最新发行版，发现新版本后支持应用内直接下载 APK、自动校验 SHA-256 并调起系统安装。"
                    } else {
                        "点击「检查更新」比对最新发行版，并自动匹配当前平台安装包（Android APK / macOS DMG / Windows MSI / Linux DEB）。"
                    }
                )
            }
            UpdateCheckState.Checking -> {
                UpdateStatusBox(
                    icon = Icons.Rounded.Refresh,
                    tint = ext.accentCyan,
                    title = "正在连接 GitHub Releases API...",
                    body = "正在查询 ${AppBuildInfo.GITHUB_REPO} 的最新发布版本。"
                )
            }
            is UpdateCheckState.NoReleaseYet -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(TcastRadii.sm))
                        .background(ext.subtleSurface)
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = ext.primaryBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "仓库暂未发布 Release",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.textPrimary
                        )
                    }
                    Text(
                        text = "当前运行版本为 v${updateState.currentVersion}。推送 v* 版本标签后，GitHub Actions CD 将自动发布全平台安装包。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = ext.textSecondary
                    )
                    OutlinedButton(
                        onClick = { onOpenUrl(AppBuildInfo.GITHUB_RELEASES_URL) },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("打开 Releases 页面", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
            is UpdateCheckState.Error -> {
                UpdateStatusBox(
                    icon = Icons.Rounded.ErrorOutline,
                    tint = ext.semanticRed,
                    title = "检查更新失败",
                    body = updateState.message
                )
            }
            is UpdateCheckState.UpToDate -> {
                val rel = updateState.latest
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(TcastRadii.sm))
                        .background(ext.subtleSurface)
                        .border(1.dp, ext.semanticGreen.copy(alpha = 0.35f), RoundedCornerShape(TcastRadii.sm))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = ext.semanticGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "已是最新版本 (${rel.tagName})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (rel.publishedAt.isNotBlank()) {
                            Text(
                                text = rel.publishedAt,
                                fontSize = 11.sp,
                                color = ext.textSecondary
                            )
                        }
                    }
                    if (rel.releaseNotes.isNotBlank()) {
                        Text(
                            text = rel.releaseNotes,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = ext.textSecondary,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl(rel.htmlUrl) },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("查看发行说明", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
            is UpdateCheckState.UpdateAvailable -> {
                val rel = updateState.latest
                val isVersionIgnored = ignoredUpdateVersion.isNotBlank() &&
                    VersionComparator.compare(rel.versionName, ignoredUpdateVersion) == 0
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(TcastRadii.sm))
                        .background(ext.subtleSurface)
                        .border(1.dp, ext.semanticAmber.copy(alpha = 0.45f), RoundedCornerShape(TcastRadii.sm))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NewReleases,
                            contentDescription = null,
                            tint = ext.semanticAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "发现新版本：${rel.title}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = ext.textPrimary
                            )
                            Text(
                                text = "v${updateState.currentVersion} → ${rel.tagName}" +
                                    if (rel.publishedAt.isNotBlank()) " · ${rel.publishedAt}" else "",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = ext.textSecondary
                            )
                        }
                        if (isVersionIgnored) {
                            Surface(
                                onClick = onClearIgnoredUpdateVersion,
                                shape = CircleShape,
                                color = ext.cardSurface,
                                border = BorderStroke(1.dp, ext.cardBorder)
                            ) {
                                Text(
                                    text = "已忽略弹窗 · 恢复",
                                    fontSize = 10.sp,
                                    color = ext.textSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (rel.releaseNotes.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(TcastRadii.xs))
                                .background(ext.cardSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.xs))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = rel.releaseNotes,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = ext.textPrimary,
                                maxLines = 12,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (rel.assetName.isNotBlank()) {
                        val sizeSuffix = if (rel.assetSizeBytes > 0L) " (${formatByteSize(rel.assetSizeBytes)})" else ""
                        Text(
                            text = "匹配安装包：${rel.assetName}$sizeSuffix",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ext.accentCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val canInAppInstall = PlatformBridge.supportsInAppUpdate &&
                        rel.assetName.endsWith(".apk", ignoreCase = true)
                    val activeDownload = when (updateDownloadState) {
                        is AppUpdateDownloadState.Downloading ->
                            if (updateDownloadState.tagName == rel.tagName) updateDownloadState else AppUpdateDownloadState.Idle
                        is AppUpdateDownloadState.Verifying ->
                            if (updateDownloadState.tagName == rel.tagName) updateDownloadState else AppUpdateDownloadState.Idle
                        is AppUpdateDownloadState.ReadyToInstall ->
                            if (updateDownloadState.tagName == rel.tagName) updateDownloadState else AppUpdateDownloadState.Idle
                        is AppUpdateDownloadState.Failed ->
                            if (updateDownloadState.tagName == rel.tagName) updateDownloadState else AppUpdateDownloadState.Idle
                        AppUpdateDownloadState.Idle -> AppUpdateDownloadState.Idle
                    }

                    when (activeDownload) {
                        is AppUpdateDownloadState.Downloading -> {
                            val pct = activeDownload.progress?.let { (it * 100f).toInt().coerceIn(0, 100) }
                            val progressLabel = buildString {
                                append(formatByteSize(activeDownload.downloadedBytes))
                                if (activeDownload.totalBytes > 0L) {
                                    append(" / ")
                                    append(formatByteSize(activeDownload.totalBytes))
                                }
                                if (pct != null) {
                                    append(" · ")
                                    append("$pct%")
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(TcastRadii.xs))
                                    .background(ext.cardSurface)
                                    .border(1.dp, ext.primaryBlue.copy(alpha = 0.25f), RoundedCornerShape(TcastRadii.xs))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "正在下载安装包...",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.textPrimary
                                    )
                                    Text(
                                        text = progressLabel,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = ext.primaryBlue
                                    )
                                }
                                if (activeDownload.progress != null) {
                                    LinearProgressIndicator(
                                        progress = { activeDownload.progress!! },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape),
                                        color = ext.primaryBlue,
                                        trackColor = ext.primaryBlue.copy(alpha = 0.16f)
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape),
                                        color = ext.primaryBlue,
                                        trackColor = ext.primaryBlue.copy(alpha = 0.16f)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCancelUpdateDownload,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.45f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.semanticRed),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("取消下载", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = { onOpenUrl(rel.htmlUrl) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.cardBorder),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("详情", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        is AppUpdateDownloadState.Verifying -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(TcastRadii.xs))
                                    .background(ext.cardSurface)
                                    .border(1.dp, ext.accentCyan.copy(alpha = 0.35f), RoundedCornerShape(TcastRadii.xs))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "正在校验安装包完整性（APK 结构与 SHA-256）...",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = ext.textPrimary
                                )
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = ext.accentCyan,
                                    trackColor = ext.accentCyan.copy(alpha = 0.16f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCancelUpdateDownload,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.45f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.semanticRed),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("取消", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = { onOpenUrl(rel.htmlUrl) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.cardBorder),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("详情", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        is AppUpdateDownloadState.ReadyToInstall -> {
                            val hint = activeDownload.permissionHint
                            val bannerTint = if (hint != null) ext.semanticAmber else ext.semanticGreen
                            val bannerText = hint ?: buildString {
                                append("安装包已下载并校验通过")
                                if (activeDownload.fileSizeBytes > 0L) {
                                    append("（${formatByteSize(activeDownload.fileSizeBytes)}）")
                                }
                                append("，可随时调起系统安装器。")
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(TcastRadii.xs))
                                    .background(bannerTint.copy(alpha = ext.accentBadgeAlpha))
                                    .border(1.dp, bannerTint.copy(alpha = 0.35f), RoundedCornerShape(TcastRadii.xs))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (hint != null) Icons.Rounded.Info else Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = bannerTint,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = bannerText,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = ext.textPrimary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onInstallDownloadedUpdate,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ext.buttonPrimary,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (hint != null) "继续安装" else "立即安装",
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onOpenUrl(rel.htmlUrl) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.cardBorder),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("详情", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        is AppUpdateDownloadState.Failed -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(TcastRadii.xs))
                                    .background(ext.semanticRed.copy(alpha = ext.accentBadgeAlpha))
                                    .border(1.dp, ext.semanticRed.copy(alpha = 0.35f), RoundedCornerShape(TcastRadii.xs))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = ext.semanticRed,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(16.dp)
                                )
                                Text(
                                    text = activeDownload.message,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = ext.textPrimary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onDownloadAndInstallUpdate,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ext.buttonPrimary,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("重试下载", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = { onOpenUrl(rel.downloadUrl) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.cardBorder),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("浏览器", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        AppUpdateDownloadState.Idle -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (canInAppInstall) {
                                            onDownloadAndInstallUpdate()
                                        } else {
                                            onOpenUrl(rel.downloadUrl)
                                        }
                                    },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ext.buttonPrimary,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (canInAppInstall) Icons.Rounded.InstallMobile else Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = when {
                                            canInAppInstall -> "下载并安装"
                                            rel.assetName.isNotBlank() -> "下载安装包"
                                            else -> "前往下载"
                                        },
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onOpenUrl(rel.htmlUrl) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.cardBorder),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("详情", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoAndChangelogCard(
    onOpenUrl: (String) -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            icon = Icons.Rounded.History,
            tint = ext.accentPurple,
            title = "项目仓库与版本记录",
            subtitle = "采用 Git Flow 分支模型与规范化 CHANGELOG 管理"
        )
        Spacer(Modifier.height(12.dp))

        LinkActionRow(
            icon = Icons.Rounded.Code,
            tint = ext.primaryBlue,
            title = "GitHub 源代码仓库",
            subtitle = AppBuildInfo.GITHUB_REPO_URL,
            onClick = { onOpenUrl(AppBuildInfo.GITHUB_REPO_URL) }
        )
        Spacer(Modifier.height(8.dp))
        LinkActionRow(
            icon = Icons.Rounded.NewReleases,
            tint = ext.accentCyan,
            title = "GitHub Releases 发行版",
            subtitle = AppBuildInfo.GITHUB_RELEASES_URL,
            onClick = { onOpenUrl(AppBuildInfo.GITHUB_RELEASES_URL) }
        )

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 14.dp),
            color = ext.cardBorder
        )

        Text(
            text = "近期更新日志",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppBuildInfo.RECENT_CHANGELOG.forEach { (version, notes) ->
                ChangelogMiniBlock(version = version, notes = notes)
            }
        }
    }
}

@Composable
private fun SectionHeader(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AccentIconBadge(icon = icon, tint = tint)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = ext.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = ext.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val ext = TcastThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TcastRadii.xs))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = ext.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = ext.textSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = ext.buttonPrimary
            )
        )
    }
}

@Composable
private fun InfoKeyValueRow(
    label: String,
    value: String,
    isLast: Boolean = false
) {
    val ext = TcastThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = ext.textSecondary,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            color = ext.textPrimary,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
    if (!isLast) {
        HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.6f))
    }
}

@Composable
private fun FeatureTag(label: String, tint: Color) {
    val ext = TcastThemeTokens.colors
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = ext.accentBadgeAlpha))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun UpdateStatusBox(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String
) {
    val ext = TcastThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TcastRadii.sm))
            .background(ext.subtleSurface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ext.textPrimary
            )
        }
        Text(
            text = body,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = ext.textSecondary
        )
    }
}

@Composable
private fun LinkActionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TcastRadii.sm))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(TcastRadii.sm),
        color = ext.subtleSurface,
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AccentIconBadge(icon = icon, tint = tint, size = 34.dp, iconSize = 17.dp, radius = TcastRadii.xs)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = ext.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "打开链接",
                tint = ext.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun ChangelogMiniBlock(
    version: String,
    notes: List<String>
) {
    val ext = TcastThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TcastRadii.sm))
            .background(ext.subtleSurface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = version,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = ext.primaryBlue
        )
        notes.forEach { line ->
            Text(
                text = "• $line",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = ext.textSecondary
            )
        }
    }
}

private fun formatByteSize(bytes: Long): String {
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
