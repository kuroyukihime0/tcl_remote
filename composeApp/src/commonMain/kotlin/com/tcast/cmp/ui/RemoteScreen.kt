package com.tcast.cmp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tcast.cmp.platform.PlatformBridge
import com.tcast.cmp.protocol.ConnectionState
import com.tcast.cmp.protocol.HapticKind
import com.tcast.cmp.protocol.QuickShortcut
import com.tcast.cmp.protocol.RemoteKey
import com.tcast.cmp.protocol.TcastUiState
import com.tcast.cmp.theme.AccentIconBadge
import com.tcast.cmp.theme.DsmgrSegmentedControl
import com.tcast.cmp.theme.SoftCard
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(
    state: TcastUiState,
    isWide: Boolean,
    onSendKey: (RemoteKey) -> Unit,
    onSendShortcut: (QuickShortcut) -> Unit,
    onSendText: (String) -> Boolean,
    onWakeTv: () -> Unit,
    onOpenDeviceCenter: () -> Unit,
    onTouchpadModeChanged: (Boolean) -> Unit = {},
    bottomPadding: Dp
) {
    val ext = TcastThemeTokens.colors
    var modeIndex by rememberSaveable { mutableStateOf(0) } // 0 = 方向轮盘, 1 = 触控手势板
    var inputText by rememberSaveable { mutableStateOf("") }
    var showPowerConfirm by remember { mutableStateOf(false) }
    val isConnected = state.connectionState is ConnectionState.Connected
    val connectingState = state.connectionState as? ConnectionState.Connecting
    val isConnecting = connectingState != null
    val isIrMode = !isConnected && !isConnecting && state.hasIrEmitter
    val remembered = state.rememberedDevice
    val hasTargetIp = remembered != null && remembered.ip.isNotBlank()
    val hasWolTarget = remembered != null && remembered.mac.isNotBlank()
    val canWake = state.hasIrEmitter || hasWolTarget || hasTargetIp
    val hapticEnabled = state.settings.hapticFeedbackEnabled

    val triggerKey: (RemoteKey) -> Unit = { key ->
        if (hapticEnabled) {
            val kind = when (key) {
                RemoteKey.Up, RemoteKey.Down, RemoteKey.Left, RemoteKey.Right -> HapticKind.Light
                RemoteKey.Power -> HapticKind.Strong
                else -> HapticKind.Click
            }
            PlatformBridge.performHaptic(kind)
        }
        onSendKey(key)
    }
    val triggerShortcut: (QuickShortcut) -> Unit = { shortcut ->
        if (hapticEnabled) {
            PlatformBridge.performHaptic(HapticKind.Light)
        }
        onSendShortcut(shortcut)
    }

    LaunchedEffect(modeIndex) {
        onTouchpadModeChanged(modeIndex == 1)
    }

    LaunchedEffect(isConnected) {
        if (!isConnected) {
            showPowerConfirm = false
        }
    }

    val submitText = {
        if (inputText.isNotBlank() && onSendText(inputText)) {
            inputText = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomPadding + 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!isConnected) {
            if (connectingState != null) {
                SoftCard(
                    radius = TcastRadii.md,
                    onClick = onOpenDeviceCenter
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ext.primaryBlue
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "正在连接「${connectingState.name}」...",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${connectingState.ip}:6553 握手进行中，请稍候",
                                fontSize = 11.sp,
                                color = ext.textSecondary
                            )
                        }
                        StatusPill("连接中", ext.semanticAmber)
                    }
                }
            } else if (canWake) {
                SoftCard(radius = TcastRadii.md) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccentIconBadge(
                            icon = Icons.Rounded.PowerSettingsNew,
                            tint = if (isIrMode) ext.semanticAmber else ext.primaryBlue,
                            size = 38.dp,
                            iconSize = 20.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    isIrMode && (hasTargetIp || hasWolTarget) -> "红外就绪 · 支持多模点亮"
                                    isIrMode -> "红外遥控模式已就绪"
                                    hasTargetIp && hasWolTarget -> "电视未连接 · 支持直连与 WOL 点亮"
                                    hasTargetIp -> "电视未连接 · 支持直连 6553 点亮"
                                    else -> "电视未连接 · 支持网络唤醒"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    isIrMode && hasTargetIp && hasWolTarget ->
                                        "优先直连「${remembered?.name}」6553 发电源键，离线时自动回退 38kHz 红外与 WOL 唤醒"
                                    isIrMode && hasTargetIp ->
                                        "优先直连「${remembered?.name}」6553 发电源键，离线时自动回退 38kHz 红外点亮"
                                    isIrMode && hasWolTarget ->
                                        "未连 Wi-Fi 时自动使用 38kHz 红外遥控；点击「点亮电视」将同时发红外与 WOL 唤醒「${remembered?.name}」"
                                    isIrMode ->
                                        "本机内置红外发射器，对准电视即可直接遥控或点亮开机"
                                    hasTargetIp && hasWolTarget ->
                                        "已记忆「${remembered?.name}」(${remembered?.ip})，优先直连 6553 发电源键，离线时回退 WOL 唤醒"
                                    hasTargetIp ->
                                        "已记忆「${remembered?.name}」(${remembered?.ip})，将跳过搜索直接探测 TCP 6553 并发送电源键"
                                    else ->
                                        "已记忆「${remembered?.name}」(${remembered?.mac})，可发送 WOL 魔术包尝试唤醒"
                                },
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = ext.textSecondary
                            )
                        }
                        if (isIrMode) {
                            StatusPill("红外模式", ext.semanticAmber)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (hapticEnabled) PlatformBridge.performHaptic(HapticKind.Strong)
                                onWakeTv()
                            },
                            enabled = !state.isWakingTv,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.buttonPrimary,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isWakingTv) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = LocalContentColor.current
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("正在唤醒...", fontSize = 13.sp, maxLines = 1, softWrap = false)
                            } else {
                                Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("点亮电视", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenDeviceCenter,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, ext.cardBorder),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text("设备中心", fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            } else {
                SoftCard(
                    radius = TcastRadii.md,
                    onClick = onOpenDeviceCenter
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "未连接电视，点击进入设备中心连接（连接一次后即可支持直连点亮与 WOL 唤醒）",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = ext.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill("去连接", ext.primaryBlue)
                    }
                }
            }
        }

        val handlePowerRequest: () -> Unit = {
            if (state.isWakingTv || isConnecting) {
                // Ignore duplicate power taps while wake-up or initial handshake is in progress
            } else if (isConnected) {
                if (hapticEnabled) PlatformBridge.performHaptic(HapticKind.Click)
                showPowerConfirm = true
            } else {
                if (hapticEnabled) PlatformBridge.performHaptic(HapticKind.Strong)
                onWakeTv()
            }
        }

        if (isWide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                RemoteCoreCard(
                    modeIndex = modeIndex,
                    isConnected = isConnected || isIrMode,
                    isIrMode = isIrMode,
                    powerEnabled = !state.isWakingTv && !isConnecting,
                    onModeChange = { modeIndex = it },
                    onSendKey = triggerKey,
                    onRequestPower = handlePowerRequest,
                    modifier = Modifier.weight(1.1f)
                )
                Column(
                    modifier = Modifier.weight(0.9f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TextInputCard(
                        inputText = inputText,
                        onTextChange = { inputText = it },
                        onSubmit = submitText
                    )
                    QuickShortcutsCard(onSendShortcut = triggerShortcut)
                }
            }
        } else {
            RemoteCoreCard(
                modeIndex = modeIndex,
                isConnected = isConnected || isIrMode,
                isIrMode = isIrMode,
                powerEnabled = !state.isWakingTv && !isConnecting,
                onModeChange = { modeIndex = it },
                onSendKey = triggerKey,
                onRequestPower = handlePowerRequest,
                modifier = Modifier.fillMaxWidth()
            )
            TextInputCard(
                inputText = inputText,
                onTextChange = { inputText = it },
                onSubmit = submitText
            )
            QuickShortcutsCard(onSendShortcut = triggerShortcut)
        }
    }

    if (showPowerConfirm) {
        val deviceName = (state.connectionState as? ConnectionState.Connected)?.device?.name ?: "当前电视"
        AlertDialog(
            onDismissRequest = { showPowerConfirm = false },
            title = { Text("确认发送电源键？", fontWeight = FontWeight.Bold) },
            text = { Text("将向「$deviceName」发送电源/待机指令（149>>20）。") },
            confirmButton = {
                Button(
                    onClick = {
                        showPowerConfirm = false
                        triggerKey(RemoteKey.Power)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.buttonDanger,
                        contentColor = Color.White
                    )
                ) {
                    Text("确认发送")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPowerConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun RemoteCoreCard(
    modeIndex: Int,
    isConnected: Boolean,
    isIrMode: Boolean,
    powerEnabled: Boolean,
    onModeChange: (Int) -> Unit,
    onSendKey: (RemoteKey) -> Unit,
    onRequestPower: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = modifier, radius = TcastRadii.lg) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DsmgrSegmentedControl(
                options = listOf("方向轮盘", "触控手势"),
                selectedIndex = modeIndex,
                onSelect = onModeChange,
                modifier = Modifier.weight(1f)
            )
            PillActionIcon(
                icon = Icons.Rounded.PowerSettingsNew,
                label = if (isIrMode) "红外电源" else "电源",
                tint = if (isIrMode) ext.semanticAmber else ext.semanticRed,
                enabled = powerEnabled,
                onClick = onRequestPower
            )
        }

        Spacer(Modifier.height(22.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (modeIndex == 0) {
                DpadWheel(isConnected = isConnected, onSendKey = onSendKey)
            } else {
                GestureTouchPad(onSendKey = onSendKey)
            }
        }

        Spacer(Modifier.height(22.dp))

        // Primary Nav Row: Back / Home / Menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RemotePillButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                label = "返回",
                tint = ext.primaryBlue,
                onClick = { onSendKey(RemoteKey.Back) },
                modifier = Modifier.weight(1f)
            )
            RemotePillButton(
                icon = Icons.Rounded.Home,
                label = "主页",
                tint = ext.accentCyan,
                onClick = { onSendKey(RemoteKey.Home) },
                modifier = Modifier.weight(1f)
            )
            RemotePillButton(
                icon = Icons.Rounded.Menu,
                label = "菜单",
                tint = ext.accentPurple,
                onClick = { onSendKey(RemoteKey.Menu) },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        // Volume Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RemotePillButton(
                icon = Icons.AutoMirrored.Rounded.VolumeDown,
                label = "音量 -",
                tint = ext.semanticSky,
                onClick = { onSendKey(RemoteKey.VolumeDown) },
                modifier = Modifier.weight(1f)
            )
            RemotePillButton(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                label = "音量 +",
                tint = ext.semanticSky,
                onClick = { onSendKey(RemoteKey.VolumeUp) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DpadWheel(
    isConnected: Boolean,
    onSendKey: (RemoteKey) -> Unit
) {
    val ext = TcastThemeTokens.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnSendKey by rememberUpdatedState(onSendKey)
    val currentIsConnected by rememberUpdatedState(isConnected)
    var pressedKey by remember { mutableStateOf<RemoteKey?>(null) }

    val wheelDiameter = 240.dp
    val okVisualDiameter = 86.dp
    val okHitRadiusPx = remember(density) { with(density) { 46.dp.toPx() } }
    val dividerStartInsetPx = remember(density) { with(density) { 4.dp.toPx() } }
    val dividerOuterInsetPx = remember(density) { with(density) { 10.dp.toPx() } }
    val dividerStrokePx = remember(density) { with(density) { 1.dp.toPx() } }
    val rimHighlightStrokePx = remember(density) { with(density) { 2.5.dp.toPx() } }

    val okScale by animateFloatAsState(
        targetValue = if (pressedKey == RemoteKey.Ok) 0.94f else 1f,
        animationSpec = tween(durationMillis = 80)
    )

    fun hitTestKey(offset: Offset, size: IntSize): RemoteKey? {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerRadius = minOf(size.width, size.height) / 2f
        val dx = offset.x - cx
        val dy = offset.y - cy
        val r = hypot(dx, dy)
        if (r > outerRadius) return null
        if (r <= okHitRadiusPx) return RemoteKey.Ok
        return if (abs(dy) >= abs(dx)) {
            if (dy < 0f) RemoteKey.Up else RemoteKey.Down
        } else {
            if (dx < 0f) RemoteKey.Left else RemoteKey.Right
        }
    }

    Box(
        modifier = Modifier
            .size(wheelDiameter)
            .clearAndSetSemantics {
                contentDescription = "方向轮盘与确认键"
                onClick(label = "确认 OK") {
                    currentOnSendKey(RemoteKey.Ok)
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction("方向上") { currentOnSendKey(RemoteKey.Up); true },
                    CustomAccessibilityAction("方向下") { currentOnSendKey(RemoteKey.Down); true },
                    CustomAccessibilityAction("方向左") { currentOnSendKey(RemoteKey.Left); true },
                    CustomAccessibilityAction("方向右") { currentOnSendKey(RemoteKey.Right); true },
                    CustomAccessibilityAction("确认 OK") { currentOnSendKey(RemoteKey.Ok); true }
                )
            }
            .clip(CircleShape)
            .background(ext.subtleSurface)
            .border(1.dp, ext.cardBorder, CircleShape)
            .pointerInput(okHitRadiusPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val initialKey = hitTestKey(down.position, size) ?: return@awaitEachGesture
                    // Consume immediately so HorizontalPager / verticalScroll cannot steal D-Pad touches
                    down.consume()
                    pressedKey = initialKey
                    // Fire 1st key immediately on press for crisp remote responsiveness
                    currentOnSendKey(initialKey)

                    var repeatJob = if (initialKey != RemoteKey.Ok && currentIsConnected) {
                        scope.launch {
                            delay(380L)
                            while (isActive && currentIsConnected) {
                                currentOnSendKey(initialKey)
                                delay(135L)
                            }
                        }
                    } else {
                        null
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val currentKey = hitTestKey(change.position, size)
                            if (currentKey != initialKey) {
                                repeatJob?.cancel()
                                repeatJob = null
                                pressedKey = null
                            }
                        }
                    } finally {
                        repeatJob?.cancel()
                        pressedKey = null
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Full 90-degree quadrant dividers & active sector highlight
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = minOf(size.width, size.height) / 2f
            val innerR = okHitRadiusPx.coerceAtMost(outerR * 0.55f)

            val sectorStartAngle = when (pressedKey) {
                RemoteKey.Right -> -45f
                RemoteKey.Down -> 45f
                RemoteKey.Left -> 135f
                RemoteKey.Up -> 225f
                else -> null
            }
            if (sectorStartAngle != null) {
                val ringWidth = (outerR - innerR).coerceAtLeast(1f)
                val midR = innerR + ringWidth / 2f
                drawArc(
                    color = ext.primaryBlue.copy(alpha = 0.16f),
                    startAngle = sectorStartAngle,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(cx - midR, cy - midR),
                    size = Size(midR * 2f, midR * 2f),
                    style = Stroke(width = ringWidth, cap = StrokeCap.Butt)
                )
                val rimR = outerR - rimHighlightStrokePx / 2f
                drawArc(
                    color = ext.primaryBlue.copy(alpha = 0.55f),
                    startAngle = sectorStartAngle,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(cx - rimR, cy - rimR),
                    size = Size(rimR * 2f, rimR * 2f),
                    style = Stroke(width = rimHighlightStrokePx, cap = StrokeCap.Butt)
                )
            }

            // Diagonal 45-degree quadrant separators
            val diag = 0.70710677f
            val rStart = innerR + dividerStartInsetPx
            val rEnd = (outerR - dividerOuterInsetPx).coerceAtLeast(rStart)
            val dividerColor = ext.cardBorder.copy(alpha = 0.7f)
            val dirs = listOf(1f to 1f, -1f to 1f, -1f to -1f, 1f to -1f)
            for ((sx, sy) in dirs) {
                drawLine(
                    color = dividerColor,
                    start = Offset(cx + sx * diag * rStart, cy + sy * diag * rStart),
                    end = Offset(cx + sx * diag * rEnd, cy + sy * diag * rEnd),
                    strokeWidth = dividerStrokePx,
                    cap = StrokeCap.Round
                )
            }
        }

        // Direction icons centered inside each 90-degree ring sector
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowUp,
            contentDescription = "上",
            tint = if (pressedKey == RemoteKey.Up) ext.primaryBlue else ext.textPrimary,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 21.dp)
                .size(32.dp)
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "下",
            tint = if (pressedKey == RemoteKey.Down) ext.primaryBlue else ext.textPrimary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 21.dp)
                .size(32.dp)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = "左",
            tint = if (pressedKey == RemoteKey.Left) ext.primaryBlue else ext.textPrimary,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 21.dp)
                .size(32.dp)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "右",
            tint = if (pressedKey == RemoteKey.Right) ext.primaryBlue else ext.textPrimary,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 21.dp)
                .size(32.dp)
        )

        // Center OK button with scale feedback and clean ring border
        Surface(
            modifier = Modifier
                .size(okVisualDiameter)
                .graphicsLayer {
                    scaleX = okScale
                    scaleY = okScale
                },
            shape = CircleShape,
            color = if (pressedKey == RemoteKey.Ok) ext.buttonPrimary.copy(alpha = 0.88f) else ext.buttonPrimary,
            border = BorderStroke(3.dp, ext.cardSurface)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("OK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun GestureTouchPad(onSendKey: (RemoteKey) -> Unit) {
    val ext = TcastThemeTokens.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnSendKey by rememberUpdatedState(onSendKey)
    val swipeThresholdPx = remember(density) { with(density) { 32.dp.toPx() } }
    val tapSlopPx = remember(density) { with(density) { 14.dp.toPx() } }
    var lastGestureKey by remember { mutableStateOf<RemoteKey?>(null) }
    var resetJob by remember { mutableStateOf<Job?>(null) }

    fun emitGesture(key: RemoteKey) {
        currentOnSendKey(key)
        lastGestureKey = key
        resetJob?.cancel()
        resetJob = scope.launch {
            delay(240L)
            lastGestureKey = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clearAndSetSemantics {
                contentDescription = "触控手势板，滑动控制方向，单击确认"
                onClick(label = "确认 OK") {
                    emitGesture(RemoteKey.Ok)
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction("方向上") { emitGesture(RemoteKey.Up); true },
                    CustomAccessibilityAction("方向下") { emitGesture(RemoteKey.Down); true },
                    CustomAccessibilityAction("方向左") { emitGesture(RemoteKey.Left); true },
                    CustomAccessibilityAction("方向右") { emitGesture(RemoteKey.Right); true },
                    CustomAccessibilityAction("确认 OK") { emitGesture(RemoteKey.Ok); true }
                )
            }
            .clip(RoundedCornerShape(TcastRadii.lg))
            .background(ext.subtleSurface)
            .border(
                width = if (lastGestureKey != null) 1.5.dp else 1.dp,
                color = if (lastGestureKey != null) ext.primaryBlue.copy(alpha = 0.55f) else ext.cardBorder,
                shape = RoundedCornerShape(TcastRadii.lg)
            )
            .pointerInput(swipeThresholdPx, tapSlopPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPos = down.position
                    var lastPos = startPos
                    var maxDistance = 0f
                    var finishedByUp = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        lastPos = change.position
                        val dist = hypot(lastPos.x - startPos.x, lastPos.y - startPos.y)
                        if (dist > maxDistance) maxDistance = dist
                        if (event.type == PointerEventType.Release && change.changedToUpIgnoreConsumed()) {
                            change.consume()
                            finishedByUp = true
                            break
                        }
                        if (!change.pressed) {
                            // Interrupted or cancelled by system / multi-touch; ignore without firing keys
                            break
                        }
                        change.consume()
                    }
                    if (!finishedByUp) return@awaitEachGesture
                    val dx = lastPos.x - startPos.x
                    val dy = lastPos.y - startPos.y
                    if (maxDistance <= tapSlopPx) {
                        emitGesture(RemoteKey.Ok)
                    } else if (abs(dx) > abs(dy) && abs(dx) >= swipeThresholdPx) {
                        emitGesture(if (dx > 0f) RemoteKey.Right else RemoteKey.Left)
                    } else if (abs(dy) >= swipeThresholdPx) {
                        emitGesture(if (dy > 0f) RemoteKey.Down else RemoteKey.Up)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val feedbackIcon = when (lastGestureKey) {
            RemoteKey.Up -> Icons.Rounded.KeyboardArrowUp
            RemoteKey.Down -> Icons.Rounded.KeyboardArrowDown
            RemoteKey.Left -> Icons.AutoMirrored.Rounded.KeyboardArrowLeft
            RemoteKey.Right -> Icons.AutoMirrored.Rounded.KeyboardArrowRight
            else -> Icons.Rounded.TouchApp
        }
        val feedbackLabel = when (lastGestureKey) {
            RemoteKey.Up -> "上"
            RemoteKey.Down -> "下"
            RemoteKey.Left -> "左"
            RemoteKey.Right -> "右"
            RemoteKey.Ok -> "OK"
            else -> "滑动控制方向 · 单击确认"
        }
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = feedbackIcon,
                contentDescription = null,
                tint = ext.primaryBlue,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = feedbackLabel,
                fontSize = 13.sp,
                fontWeight = if (lastGestureKey != null) FontWeight.SemiBold else FontWeight.Normal,
                color = if (lastGestureKey != null) ext.primaryBlue else ext.textSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TextInputCard(
    inputText: String,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(radius = TcastRadii.lg) {
        Text(
            text = "文字直输电视（155 协议）",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = onTextChange,
                placeholder = {
                    Text(
                        text = "输入发送到电视的内容",
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                shape = RoundedCornerShape(TcastRadii.sm),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ext.primaryBlue,
                    unfocusedBorderColor = ext.cardBorder,
                    focusedTextColor = ext.textPrimary,
                    unfocusedTextColor = ext.textPrimary
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onSubmit,
                enabled = inputText.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = ext.buttonPrimary, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickShortcutsCard(onSendShortcut: (QuickShortcut) -> Unit) {
    val ext = TcastThemeTokens.colors
    val accents = listOf(
        ext.primaryBlue,
        ext.accentCyan,
        ext.accentPurple,
        ext.semanticGreen,
        ext.semanticAmber,
        ext.semanticSky,
        ext.semanticPink,
        ext.semanticViolet,
        ext.semanticSky
    )
    SoftCard(radius = TcastRadii.lg) {
        Text(
            text = "快捷电视指令（272 Intent / 247 / 225 / 280）",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickShortcut.entries.forEachIndexed { idx, shortcut ->
                val tint = accents[idx % accents.size]
                Surface(
                    shape = CircleShape,
                    color = tint.copy(alpha = ext.accentBadgeAlpha),
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSendShortcut(shortcut) }
                ) {
                    Text(
                        text = shortcut.label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PillActionIcon(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    val effectiveTint = if (enabled) tint else ext.textSecondary.copy(alpha = 0.65f)
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(effectiveTint.copy(alpha = ext.accentBadgeAlpha))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = effectiveTint, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = effectiveTint, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun RemotePillButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(TcastRadii.sm))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(TcastRadii.sm),
        color = ext.subtleSurface,
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = ext.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
