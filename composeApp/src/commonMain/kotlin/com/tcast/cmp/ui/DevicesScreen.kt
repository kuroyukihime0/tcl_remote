package com.tcast.cmp.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tcast.cmp.protocol.ConnectionState
import com.tcast.cmp.protocol.TcastDevice
import com.tcast.cmp.protocol.TcastUiState
import com.tcast.cmp.theme.AccentIconBadge
import com.tcast.cmp.theme.SoftCard
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens

@Composable
fun DevicesScreen(
    state: TcastUiState,
    isWide: Boolean,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onConnect: (TcastDevice) -> Unit,
    onDisconnect: () -> Unit,
    onForgetRemembered: () -> Unit,
    onManualConnect: (ip: String, name: String) -> Unit,
    onRemoveManualDevice: (ip: String) -> Unit = {},
    onBindCurrentLanDevice: () -> Unit = {},
    onWakeTv: (TcastDevice) -> Unit = {},
    bottomPadding: Dp
) {
    val ext = TcastThemeTokens.colors
    var manualIp by rememberSaveable { mutableStateOf("") }
    var manualName by rememberSaveable { mutableStateOf("") }
    var manualExpanded by rememberSaveable { mutableStateOf(false) }
    val columns = if (isWide) 2 else 1

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = bottomPadding + 20.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // LAN Discovery & Status Card
        item(span = { GridItemSpan(1) }) {
            SoftCard(radius = TcastRadii.lg) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        AccentIconBadge(
                            icon = Icons.Rounded.Wifi,
                            tint = ext.primaryBlue
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "局域网自动发现",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "UDP:6537 广播 · 无需账号登录",
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = ext.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    StatusPill(
                        label = if (state.isScanning) "扫描中" else "就绪",
                        tint = if (state.isScanning) ext.accentCyan else ext.semanticGreen
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Router,
                        contentDescription = null,
                        tint = ext.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "本机 ${state.networkInfo.localIp ?: "未检测到"} · 广播 ${state.networkInfo.broadcastIp ?: "255.255.255.255"}",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = ext.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = if (state.isScanning) onStopScan else onStartScan,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isScanning) ext.buttonAmber else ext.buttonPrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isScanning) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("停止扫描", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        } else {
                            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("扫描电视设备", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = onRefreshNetwork,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "刷新网络",
                            tint = ext.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Manual IP Direct Connect Card (collapsible on narrow screens so TV list stays visible above the fold)
        item(span = { GridItemSpan(1) }) {
            val showManualBody = isWide || manualExpanded
            val submitManual = {
                if (manualIp.isNotBlank()) {
                    onManualConnect(manualIp, manualName)
                }
            }
            SoftCard(radius = TcastRadii.lg) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (!isWide) Modifier.clickable { manualExpanded = !manualExpanded } else Modifier)
                ) {
                    AccentIconBadge(
                        icon = Icons.Rounded.AddLink,
                        tint = ext.accentPurple
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "手动 IP 直连",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "TCP:6553 直连 + 159 协议握手",
                            fontSize = 12.sp,
                            color = ext.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!isWide) {
                        StatusPill(
                            label = if (manualExpanded) "收起" else "展开",
                            tint = ext.accentPurple,
                            leadingDot = false
                        )
                    }
                }

                AnimatedVisibility(visible = showManualBody) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(12.dp))

                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ManualIpField(manualIp, { manualIp = it }, Modifier.weight(1.3f))
                                ManualNameField(manualName, { manualName = it }, submitManual, Modifier.weight(0.9f))
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ManualIpField(manualIp, { manualIp = it }, Modifier.fillMaxWidth())
                                ManualNameField(manualName, { manualName = it }, submitManual, Modifier.fillMaxWidth())
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = submitManual,
                            enabled = manualIp.isNotBlank(),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.buttonPurple,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("直连电视", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Connection Error Banner
        if (state.connectionState is ConnectionState.Error) {
            val errMsg = state.connectionState.message
            item(span = { GridItemSpan(columns) }) {
                SoftCard(radius = TcastRadii.lg) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentIconBadge(
                            icon = Icons.Rounded.ErrorOutline,
                            tint = ext.semanticRed
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "局域网连接异常",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.semanticRed
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = errMsg,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = ext.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Remembered Auto-Reconnect Device Card (when not currently connected to it)
        val remembered = state.rememberedDevice
        val connectedIp = (state.connectionState as? ConnectionState.Connected)?.device?.ip
        val isConnectingRemembered = (state.connectionState as? ConnectionState.Connecting)?.ip == remembered?.ip
        val canWakeRemembered = remembered != null && (remembered.ip.isNotBlank() || remembered.mac.isNotBlank() || state.hasIrEmitter)
        if (remembered != null && remembered.ip != connectedIp) {
            item(span = { GridItemSpan(columns) }) {
                SoftCard(radius = TcastRadii.lg) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentIconBadge(
                            icon = Icons.Rounded.BookmarkAdded,
                            tint = ext.accentCyan
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已记忆设备：${remembered.name}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${remembered.ip}${if (remembered.mac.isNotBlank()) " · ${remembered.mac}" else ""} · ${if (state.settings.autoReconnectRemembered) "扫描到后自动回连" else "自动回连已关闭"}",
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = ext.textSecondary
                            )
                        }
                        if (isWide) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canWakeRemembered) {
                                    OutlinedButton(
                                        onClick = { onWakeTv(remembered) },
                                        enabled = !state.isWakingTv && state.connectionState !is ConnectionState.Connecting,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, ext.semanticAmber.copy(alpha = 0.55f)),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = ext.semanticAmber,
                                            disabledContentColor = ext.textSecondary
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (state.isWakingTv) "唤醒中..." else "点亮电视",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onConnect(remembered) },
                                    enabled = !isConnectingRemembered,
                                    shape = CircleShape,
                                    border = BorderStroke(
                                        1.dp,
                                        if (!isConnectingRemembered) ext.primaryBlue.copy(alpha = 0.45f) else ext.cardBorder
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = ext.primaryBlue,
                                        disabledContentColor = ext.textSecondary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (isConnectingRemembered) "连接中..." else "立即连接",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                OutlinedButton(
                                    onClick = onForgetRemembered,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.cardBorder),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, null, tint = ext.textSecondary, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("忘记", color = ext.textSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    if (!isWide) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (canWakeRemembered) {
                                OutlinedButton(
                                    onClick = { onWakeTv(remembered) },
                                    enabled = !state.isWakingTv && state.connectionState !is ConnectionState.Connecting,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.semanticAmber.copy(alpha = 0.55f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = ext.semanticAmber,
                                        disabledContentColor = ext.textSecondary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (state.isWakingTv) "唤醒中" else "点亮",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { onConnect(remembered) },
                                enabled = !isConnectingRemembered,
                                shape = CircleShape,
                                border = BorderStroke(
                                    1.dp,
                                    if (!isConnectingRemembered) ext.primaryBlue.copy(alpha = 0.45f) else ext.cardBorder
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = ext.primaryBlue,
                                    disabledContentColor = ext.textSecondary
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (isConnectingRemembered) "连接中..." else "立即连接",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            OutlinedButton(
                                onClick = onForgetRemembered,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, ext.cardBorder),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Close, null, tint = ext.textSecondary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("忘记", color = ext.textSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // Active Connection Banner
        if (state.connectionState is ConnectionState.Connected) {
            val connected = state.connectionState
            val tvDeviceId = connected.handshake.tvDeviceId.trim()
            val isBoundToCloud = tvDeviceId.isNotEmpty() && state.cloud.isLoggedIn &&
                state.cloud.familyInfo?.devices.orEmpty().any { it.deviceId.equals(tvDeviceId, ignoreCase = true) }
            val canBindToCloud = tvDeviceId.isNotEmpty() && state.cloud.isLoggedIn && !isBoundToCloud
            item(span = { GridItemSpan(columns) }) {
                SoftCard(radius = TcastRadii.lg) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentIconBadge(
                            icon = Icons.Rounded.Tv,
                            tint = ext.semanticGreen
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = connected.device.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${connected.device.ip}:6553 · ${connected.cryptoMode.label} · 150 心跳保活",
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = ext.textSecondary
                            )
                            if (tvDeviceId.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append("云端 ID: $tvDeviceId")
                                        if (connected.handshake.clientType.isNotBlank()) {
                                            append(" · ${connected.handshake.clientType}")
                                        }
                                    },
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = ext.accentCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (isWide) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isBoundToCloud) {
                                    StatusPill("已绑定远控", ext.semanticGreen)
                                } else if (canBindToCloud) {
                                    OutlinedButton(
                                        onClick = onBindCurrentLanDevice,
                                        enabled = !state.cloud.isOperating,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, ext.primaryBlue.copy(alpha = 0.55f))
                                    ) {
                                        Icon(Icons.Rounded.AddLink, null, tint = ext.primaryBlue, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("绑定账号", color = ext.primaryBlue, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                    }
                                }
                                OutlinedButton(
                                    onClick = onDisconnect,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.45f))
                                ) {
                                    Icon(Icons.Rounded.LinkOff, null, tint = ext.semanticRed, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("断开连接", color = ext.semanticRed, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                }
                            }
                        } else {
                            StatusPill(
                                label = if (isBoundToCloud) "已绑定远控" else "已连接",
                                tint = ext.semanticGreen
                            )
                        }
                    }

                    if (!isWide) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (canBindToCloud) {
                                OutlinedButton(
                                    onClick = onBindCurrentLanDevice,
                                    enabled = !state.cloud.isOperating,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.primaryBlue.copy(alpha = 0.55f)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.AddLink, null, tint = ext.primaryBlue, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("绑定账号", color = ext.primaryBlue, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                }
                            }
                            OutlinedButton(
                                onClick = onDisconnect,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.45f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.LinkOff, null, tint = ext.semanticRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("断开连接", color = ext.semanticRed, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // Section Header
        item(span = { GridItemSpan(columns) }) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "发现的局域网设备 (${state.devices.size})",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.textSecondary
                )
                if (state.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = ext.primaryBlue
                    )
                }
            }
        }

        if (state.devices.isEmpty()) {
            item(span = { GridItemSpan(columns) }) {
                SoftCard(radius = TcastRadii.lg) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccentIconBadge(
                            icon = Icons.Rounded.Tv,
                            tint = ext.semanticSky,
                            size = 52.dp,
                            iconSize = 26.dp,
                            radius = TcastRadii.md
                        )
                        Text(
                            text = "尚未发现局域网内的 TCL 电视",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "请确保本机与电视处于同一 Wi-Fi，后台会自动扫描发现，也可在上方输入电视 IP 直连",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = ext.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(state.devices, key = { it.ip }) { device ->
                val isConnected = (state.connectionState as? ConnectionState.Connected)?.device?.ip == device.ip
                val isConnecting = (state.connectionState as? ConnectionState.Connecting)?.ip == device.ip
                SoftCard(
                    radius = TcastRadii.md,
                    onClick = if (!isConnected && !isConnecting) ({ onConnect(device) }) else null
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            AccentIconBadge(
                                icon = Icons.Rounded.Tv,
                                tint = if (isConnected) ext.semanticGreen else ext.primaryBlue
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(device.ip)
                                        if (device.mac.isNotBlank()) append(" · ${device.mac}")
                                        if (device.isManual) append(" · 手动")
                                    },
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = ext.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        when {
                            isConnected -> StatusPill("已连接", ext.semanticGreen)
                            isConnecting -> StatusPill("连接中", ext.semanticAmber)
                            else -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (device.isManual) {
                                    IconButton(
                                        onClick = { onRemoveManualDevice(device.ip) },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除手动设备",
                                            tint = ext.textSecondary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onConnect(device) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.primaryBlue.copy(alpha = 0.4f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text("连接", color = ext.primaryBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
private fun ManualIpField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = "电视 IP，如 192.168.1.105",
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        shape = RoundedCornerShape(TcastRadii.sm),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ext.primaryBlue,
            unfocusedBorderColor = ext.cardBorder,
            focusedTextColor = ext.textPrimary,
            unfocusedTextColor = ext.textPrimary
        ),
        modifier = modifier
    )
}

@Composable
private fun ManualNameField(
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = "设备备注名（可选）",
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        shape = RoundedCornerShape(TcastRadii.sm),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ext.primaryBlue,
            unfocusedBorderColor = ext.cardBorder,
            focusedTextColor = ext.textPrimary,
            unfocusedTextColor = ext.textPrimary
        ),
        modifier = modifier
    )
}
