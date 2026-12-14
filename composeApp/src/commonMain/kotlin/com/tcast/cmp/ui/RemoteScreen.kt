package com.tcast.cmp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.tcast.cmp.theme.DsmgrSegmentedControl
import com.tcast.cmp.theme.SoftCard
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    onOpenDeviceCenter: () -> Unit,
    onTouchpadModeChanged: (Boolean) -> Unit = {},
    onDismissLanSnapshot: () -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    bottomPadding: Dp
) {
    val ext = TcastThemeTokens.colors
    var modeIndex by rememberSaveable { mutableStateOf(0) } // 0 = 方向轮盘, 1 = 触控手势板
    var inputText by rememberSaveable { mutableStateOf("") }
    val isConnected = state.connectionState is ConnectionState.Connected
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
                        text = "未连接电视，点击进入设备中心连接",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = ext.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill("去连接", ext.primaryBlue)
                }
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
                    onModeChange = { modeIndex = it },
                    onSendKey = triggerKey,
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
                onModeChange = { modeIndex = it },
                onSendKey = triggerKey,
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

    val lanShot = state.lanSnapshotPreview
    if (lanShot != null) {
        val decoded by produceState<ImageBitmap?>(initialValue = null, key1 = lanShot.imageBytes) {
            value = withContext(Dispatchers.Default) {
                PlatformBridge.decodeImageBitmap(lanShot.imageBytes)
            }
        }
        AlertDialog(
            onDismissRequest = onDismissLanSnapshot,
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
                    val bmp = decoded
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "局域网电视截屏",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("正在解码截屏...", fontSize = 12.sp, color = Color(0xFF94A3B8))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissLanSnapshot) {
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
}

@Composable
private fun RemoteCoreCard(
    modeIndex: Int,
    onModeChange: (Int) -> Unit,
    onSendKey: (RemoteKey) -> Unit,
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
                label = "电源",
                tint = ext.semanticRed,
                onClick = { onSendKey(RemoteKey.Power) }
            )
        }

        Spacer(Modifier.height(22.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (modeIndex == 0) {
                DpadWheel(onSendKey = onSendKey)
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
private fun DpadWheel(onSendKey: (RemoteKey) -> Unit) {
    val ext = TcastThemeTokens.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnSendKey by rememberUpdatedState(onSendKey)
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
            .semantics { contentDescription = "方向轮盘与确认键" }
            .clip(CircleShape)
            .background(ext.subtleSurface)
            .border(1.dp, ext.cardBorder, CircleShape)
            .pointerInput(okHitRadiusPx) {
                detectTapGestures(
                    onPress = { offset ->
                        val key = hitTestKey(offset, size) ?: return@detectTapGestures
                        pressedKey = key
                        var repeated = false
                        val repeatJob = if (key != RemoteKey.Ok) {
                            scope.launch {
                                delay(380L)
                                while (isActive) {
                                    repeated = true
                                    currentOnSendKey(key)
                                    delay(135L)
                                }
                            }
                        } else {
                            null
                        }
                        val released = try {
                            tryAwaitRelease()
                        } finally {
                            repeatJob?.cancel()
                            pressedKey = null
                        }
                        if (released && !repeated) {
                            currentOnSendKey(key)
                        }
                    }
                )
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
            color = if (pressedKey == RemoteKey.Ok) ext.primaryBlue.copy(alpha = 0.88f) else ext.primaryBlue,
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
    val currentOnSendKey by rememberUpdatedState(onSendKey)
    var totalDx by remember { mutableStateOf(0f) }
    var totalDy by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(TcastRadii.lg))
            .background(ext.subtleSurface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.lg))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentOnSendKey(RemoteKey.Ok) },
                    onDoubleTap = { currentOnSendKey(RemoteKey.Back) }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        totalDx = 0f
                        totalDy = 0f
                    },
                    onDrag = { _, dragAmount ->
                        totalDx += dragAmount.x
                        totalDy += dragAmount.y
                    },
                    onDragEnd = {
                        val threshold = 48f
                        if (abs(totalDx) > abs(totalDy) && abs(totalDx) > threshold) {
                            currentOnSendKey(if (totalDx > 0) RemoteKey.Right else RemoteKey.Left)
                        } else if (abs(totalDy) > threshold) {
                            currentOnSendKey(if (totalDy > 0) RemoteKey.Down else RemoteKey.Up)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.TouchApp, null, tint = ext.primaryBlue, modifier = Modifier.size(32.dp))
            Text(
                text = "滑动控制方向 · 单击确认 · 双击返回",
                fontSize = 13.sp,
                color = ext.textSecondary,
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
                colors = ButtonDefaults.buttonColors(containerColor = ext.primaryBlue, contentColor = Color.White),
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
    onClick: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = ext.accentBadgeAlpha))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1, softWrap = false)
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
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = ext.textPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
