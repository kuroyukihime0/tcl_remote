package com.tcast.cmp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tcast.cmp.protocol.ApkPushStatus
import com.tcast.cmp.protocol.ConnectionState
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastCommands
import com.tcast.cmp.protocol.TcastUiState
import com.tcast.cmp.protocol.TvAppInfo
import com.tcast.cmp.theme.AccentIconBadge
import com.tcast.cmp.theme.DsmgrSegmentedControl
import com.tcast.cmp.theme.SoftCard
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens

@Composable
fun AppsScreen(
    state: TcastUiState,
    isWide: Boolean,
    onPickApk: () -> Unit,
    onPushApk: (LocalApkItem) -> Unit,
    onQueryTvApps: () -> Unit,
    onOpenTvApp: (TvAppInfo) -> Unit,
    onUninstallTvApp: (TvAppInfo) -> Unit,
    bottomPadding: Dp
) {
    val ext = TcastThemeTokens.colors
    var tabIndex by rememberSaveable { mutableStateOf(0) } // 0 = 本地 APK 推送, 1 = 电视已装应用
    var pendingUninstallApp by remember { mutableStateOf<TvAppInfo?>(null) }
    val isConnected = state.connectionState is ConnectionState.Connected
    val columns = if (isWide) 2 else 1

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = bottomPadding + 20.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(span = { GridItemSpan(columns) }) {
            DsmgrSegmentedControl(
                options = listOf("本地 APK 推送", "电视应用管理"),
                selectedIndex = tabIndex,
                onSelect = { tabIndex = it },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (tabIndex == 0) {
            item(span = { GridItemSpan(columns) }) {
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
                            AccentIconBadge(icon = Icons.Rounded.Http, tint = ext.accentCyan)
                            Text(
                                text = "本地 Ktor APK 分发服务",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        StatusPill(
                            label = if (state.apkServerRunning) "运行中" else "按需启动",
                            tint = if (state.apkServerRunning) ext.semanticGreen else ext.semanticSky
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = if (state.apkServerRunning) {
                            "局域网分发地址：http://${state.networkInfo.localIp ?: "127.0.0.1"}:${state.apkServerPort}/apk/{md5}"
                        } else {
                            "推送时自动启动本地 HTTP 服务，并通过 223>>INSTALL 指令通知电视局域网拉取安装"
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = ext.textSecondary
                    )

                    Spacer(Modifier.height(14.dp))

                    Button(
                        onClick = onPickApk,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.primaryBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("选择本地 APK 安装包", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (state.localApks.isEmpty()) {
                item(span = { GridItemSpan(columns) }) {
                    SoftCard(radius = TcastRadii.lg) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AccentIconBadge(
                                icon = Icons.Rounded.Android,
                                tint = ext.semanticGreen,
                                size = 50.dp,
                                iconSize = 26.dp
                            )
                            Text(
                                text = "暂未添加本地 APK",
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "选择任意 Android TV 或第三方 APK 后，即可通过局域网 HTTP 直接推送到已连接的 TCL 电视",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = ext.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(state.localApks, key = { it.id }) { apk ->
                    val statusTint = when (apk.status) {
                        ApkPushStatus.Idle -> ext.textSecondary
                        ApkPushStatus.Serving, ApkPushStatus.Downloading -> ext.accentCyan
                        ApkPushStatus.Installing -> ext.semanticAmber
                        ApkPushStatus.Installed -> ext.semanticGreen
                        ApkPushStatus.Failed -> ext.semanticRed
                    }
                    SoftCard(radius = TcastRadii.md) {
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
                                AccentIconBadge(icon = Icons.Rounded.Android, tint = ext.semanticGreen)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = apk.appName.ifBlank { apk.fileName },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${apk.packageName} · ${TcastCommands.formatBytesReadable(apk.sizeBytes)}",
                                        fontSize = 12.sp,
                                        color = ext.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            StatusPill(apk.status.label, statusTint)
                        }

                        if (apk.status == ApkPushStatus.Downloading || apk.status == ApkPushStatus.Installing) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { (apk.progress / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = statusTint
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        val isBusyPushing = apk.status == ApkPushStatus.Downloading || apk.status == ApkPushStatus.Installing
                        Button(
                            onClick = { onPushApk(apk) },
                            enabled = isConnected && !isBusyPushing,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.accentCyan,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    isBusyPushing -> apk.status.label
                                    !isConnected -> "请先连接电视"
                                    else -> "推送安装到电视"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            item(span = { GridItemSpan(columns) }) {
                SoftCard(radius = TcastRadii.lg) {
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "电视已安装应用（223>>GET）",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.textPrimary
                                )
                                Text(
                                    text = "支持通过局域网指令远程打开或卸载电视端应用",
                                    fontSize = 12.sp,
                                    color = ext.textSecondary
                                )
                            }
                            Button(
                                onClick = onQueryTvApps,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ext.primaryBlue,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (state.isLoadingTvApps) "查询中..." else "刷新列表")
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column {
                                Text(
                                    text = "电视已安装应用（223>>GET）",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.textPrimary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "通过局域网指令获取电视应用清单，支持远程打开或卸载",
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = ext.textSecondary
                                )
                            }
                            Button(
                                onClick = onQueryTvApps,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ext.primaryBlue,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (state.isLoadingTvApps) "正在查询..." else "刷新电视应用列表", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (state.tvApps.isEmpty()) {
                item(span = { GridItemSpan(columns) }) {
                    SoftCard(radius = TcastRadii.lg) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "暂无电视应用数据",
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "连接电视后点击上方“刷新电视应用列表”发送 223>>GET 获取应用清单",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = ext.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(state.tvApps, key = { it.packageName }) { app ->
                    SoftCard(radius = TcastRadii.md) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = app.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(app.packageName)
                                        if (app.sizeText.isNotBlank()) append(" · ${app.sizeText}")
                                        if (app.isSystemApp) append(" · 系统应用")
                                    },
                                    fontSize = 12.sp,
                                    color = ext.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                            ) {
                                OutlinedButton(
                                    onClick = { onOpenTvApp(app) },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, ext.primaryBlue.copy(alpha = 0.4f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = ext.primaryBlue, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("打开", fontSize = 12.sp, color = ext.primaryBlue, maxLines = 1)
                                }
                                if (!app.isSystemApp) {
                                    OutlinedButton(
                                        onClick = { pendingUninstallApp = app },
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.4f)),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, null, tint = ext.semanticRed, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("卸载", fontSize = 12.sp, color = ext.semanticRed, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val toUninstall = pendingUninstallApp
    if (toUninstall != null) {
        AlertDialog(
            onDismissRequest = { pendingUninstallApp = null },
            title = { Text("确认卸载电视应用？", fontWeight = FontWeight.Bold) },
            text = { Text("将向电视发送卸载指令：${toUninstall.name} (${toUninstall.packageName})") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingUninstallApp = null
                        onUninstallTvApp(toUninstall)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.semanticRed)
                ) {
                    Text("确认卸载")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstallApp = null }) {
                    Text("取消")
                }
            }
        )
    }
}
