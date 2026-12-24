package com.tcast.cmp.ui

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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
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
    onRemoveLocalApk: (String) -> Unit = {},
    onQueryTvApps: () -> Unit,
    onOpenTvApp: (TvAppInfo) -> Unit,
    onUninstallTvApp: (TvAppInfo) -> Unit,
    bottomPadding: Dp
) {
    val ext = TcastThemeTokens.colors
    var tabIndex by rememberSaveable { mutableStateOf(0) } // 0 = 本地 APK 推送, 1 = 电视已装应用
    var tvAppQuery by rememberSaveable { mutableStateOf("") }
    var hideSystemApps by rememberSaveable { mutableStateOf(false) }
    var pendingUninstallApp by remember { mutableStateOf<TvAppInfo?>(null) }
    val isConnected = state.connectionState is ConnectionState.Connected
    val columns = if (isWide) 2 else 1
    val apkGridState = rememberLazyGridState()
    val tvAppsGridState = rememberLazyGridState()

    val filteredTvApps = remember(state.tvApps, tvAppQuery, hideSystemApps) {
        val q = tvAppQuery.trim().lowercase()
        state.tvApps
            .distinctBy { it.packageName }
            .filter { app ->
                (!hideSystemApps || !app.isSystemApp) &&
                    (q.isEmpty() || app.name.lowercase().contains(q) || app.packageName.lowercase().contains(q))
            }
    }

    LazyVerticalGrid(
        state = if (tabIndex == 0) apkGridState else tvAppsGridState,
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
                            containerColor = ext.buttonPrimary,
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
                    val isBusyPushing = apk.status == ApkPushStatus.Serving ||
                        apk.status == ApkPushStatus.Downloading ||
                        apk.status == ApkPushStatus.Installing
                    SoftCard(radius = TcastRadii.md) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            if (!isBusyPushing) {
                                IconButton(
                                    onClick = { onRemoveLocalApk(apk.id) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "从列表移除",
                                        tint = ext.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = apk.fileName,
                                fontSize = 11.sp,
                                color = ext.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            val statusText = if (apk.status == ApkPushStatus.Downloading && apk.progress in 1..99) {
                                "${apk.status.label} ${apk.progress}%"
                            } else {
                                apk.status.label
                            }
                            StatusPill(statusText, statusTint)
                        }

                        if (isBusyPushing) {
                            Spacer(Modifier.height(10.dp))
                            val useIndeterminate = apk.status == ApkPushStatus.Serving ||
                                (apk.status == ApkPushStatus.Downloading && apk.progress <= 0) ||
                                (apk.status == ApkPushStatus.Installing && (apk.progress <= 0 || apk.progress >= 100))
                            if (useIndeterminate) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = statusTint
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { (apk.progress / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = statusTint
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = { onPushApk(apk) },
                            enabled = isConnected && !isBusyPushing,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.buttonCyan,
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
                                enabled = isConnected && !state.isLoadingTvApps,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ext.buttonPrimary,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when {
                                        state.isLoadingTvApps -> "查询中..."
                                        !isConnected -> "请先连接电视"
                                        else -> "刷新列表"
                                    }
                                )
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
                                enabled = isConnected && !state.isLoadingTvApps,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ext.buttonPrimary,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        state.isLoadingTvApps -> "正在查询..."
                                        !isConnected -> "请先连接电视"
                                        else -> "刷新电视应用列表"
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (state.tvApps.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        val filterChip: @Composable () -> Unit = {
                            Surface(
                                shape = CircleShape,
                                color = if (hideSystemApps) ext.primaryBlue.copy(alpha = ext.accentBadgeAlpha) else ext.subtleSurface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (hideSystemApps) ext.primaryBlue else ext.cardBorder
                                ),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .toggleable(
                                        value = hideSystemApps,
                                        role = Role.Checkbox,
                                        onValueChange = { hideSystemApps = it }
                                    )
                            ) {
                                Text(
                                    text = "仅看用户应用",
                                    fontSize = 12.sp,
                                    fontWeight = if (hideSystemApps) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (hideSystemApps) ext.primaryBlue else ext.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = tvAppQuery,
                                    onValueChange = { tvAppQuery = it },
                                    placeholder = {
                                        Text(
                                            text = "搜索应用名或包名",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Search, null, tint = ext.textSecondary, modifier = Modifier.size(18.dp))
                                    },
                                    trailingIcon = {
                                        if (tvAppQuery.isNotEmpty()) {
                                            IconButton(onClick = { tvAppQuery = "" }) {
                                                Icon(Icons.Rounded.Close, "清空搜索", tint = ext.textSecondary, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(TcastRadii.sm),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ext.primaryBlue,
                                        unfocusedBorderColor = ext.cardBorder,
                                        focusedTextColor = ext.textPrimary,
                                        unfocusedTextColor = ext.textPrimary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                filterChip()
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = tvAppQuery,
                                    onValueChange = { tvAppQuery = it },
                                    placeholder = {
                                        Text(
                                            text = "搜索应用名或包名",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Search, null, tint = ext.textSecondary, modifier = Modifier.size(18.dp))
                                    },
                                    trailingIcon = {
                                        if (tvAppQuery.isNotEmpty()) {
                                            IconButton(onClick = { tvAppQuery = "" }) {
                                                Icon(Icons.Rounded.Close, "清空搜索", tint = ext.textSecondary, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(TcastRadii.sm),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ext.primaryBlue,
                                        unfocusedBorderColor = ext.cardBorder,
                                        focusedTextColor = ext.textPrimary,
                                        unfocusedTextColor = ext.textPrimary
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "匹配 ${filteredTvApps.size} / ${state.tvApps.size} 个应用",
                                        fontSize = 11.sp,
                                        color = ext.textSecondary
                                    )
                                    filterChip()
                                }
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
            } else if (filteredTvApps.isEmpty()) {
                item(span = { GridItemSpan(columns) }) {
                    SoftCard(radius = TcastRadii.lg) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "未找到匹配的电视应用",
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "请调整搜索关键词或取消「仅用户应用」筛选",
                                fontSize = 12.sp,
                                color = ext.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(filteredTvApps, key = { it.packageName }) { app ->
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
                                    enabled = isConnected,
                                    shape = CircleShape,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isConnected) ext.primaryBlue.copy(alpha = 0.45f) else ext.cardBorder
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = ext.primaryBlue,
                                        disabledContentColor = ext.textSecondary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("打开", fontSize = 12.sp, maxLines = 1)
                                }
                                if (!app.isSystemApp) {
                                    OutlinedButton(
                                        onClick = { pendingUninstallApp = app },
                                        enabled = isConnected,
                                        shape = CircleShape,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isConnected) ext.semanticRed.copy(alpha = 0.45f) else ext.cardBorder
                                        ),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = ext.semanticRed,
                                            disabledContentColor = ext.textSecondary
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("卸载", fontSize = 12.sp, maxLines = 1)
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.buttonDanger,
                        contentColor = Color.White
                    )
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
