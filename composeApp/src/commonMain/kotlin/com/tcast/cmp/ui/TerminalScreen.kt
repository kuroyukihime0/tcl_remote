package com.tcast.cmp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tcast.cmp.protocol.LogDirection
import com.tcast.cmp.protocol.TcastFraming
import com.tcast.cmp.protocol.TcastUiState
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Dedicated dark immersive protocol terminal (#0B1020 monospace console).
 */
@Composable
fun TerminalScreen(
    state: TcastUiState,
    onSendRaw: (String) -> Boolean,
    onClearLogs: () -> Unit,
    headerAction: @Composable () -> Unit,
    bottomPadding: Dp
) {
    val ext = TcastThemeTokens.colors
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var cmdInput by rememberSaveable { mutableStateOf("") }
    var hideHeartbeat by rememberSaveable { mutableStateOf(false) }
    var autoFollow by remember { mutableStateOf(true) }
    var copiedNotice by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    val visibleLogs = remember(state.logs, hideHeartbeat) {
        if (!hideHeartbeat) {
            state.logs
        } else {
            state.logs.filterNot { entry ->
                entry.raw.startsWith("150>>") ||
                    entry.summary.contains("心跳") ||
                    entry.summary == "150"
            }
        }
    }

    var programmaticScrolling by remember { mutableStateOf(false) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward to listState.isScrollInProgress }
            .collect { (canScrollForward, scrolling) ->
                if (!programmaticScrolling) {
                    if (scrolling && canScrollForward) {
                        autoFollow = false
                    } else if (!canScrollForward && !scrolling) {
                        autoFollow = true
                    }
                }
            }
    }

    LaunchedEffect(visibleLogs.lastOrNull()?.id, autoFollow, isImeVisible) {
        if (autoFollow && visibleLogs.isNotEmpty()) {
            programmaticScrolling = true
            try {
                listState.scrollToItem(visibleLogs.lastIndex)
            } finally {
                programmaticScrolling = false
            }
        }
    }

    val submitRaw = {
        val clean = cmdInput.trim()
        if (clean.isNotEmpty() && onSendRaw(clean)) {
            cmdInput = ""
        }
    }

    val presets = listOf(
        "159 握手" to TcastFraming.HANDSHAKE_COMMAND,
        "150 心跳" to TcastFraming.HEARTBEAT_COMMAND,
        "223 应用列表" to "223>>GET",
        "149 Home" to "149>>19",
        "225 截屏" to "225"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ext.terminalCanvas)
            .statusBarsPadding()
            .imePadding()
            .then(if (!isImeVisible) Modifier.navigationBarsPadding() else Modifier)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = if (isImeVisible) 12.dp else bottomPadding + 10.dp
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Terminal, null, tint = Color(0xFF38BDF8), modifier = Modifier.size(22.dp))
                    Text(
                        text = "协议控制台",
                        color = Color(0xFFF1F5F9),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                headerAction()
                Surface(
                    shape = CircleShape,
                    color = ext.terminalSurface,
                    border = BorderStroke(
                        1.dp,
                        if (copiedNotice) Color(0xFF34D399) else ext.terminalBorder
                    ),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (visibleLogs.isNotEmpty()) {
                                val text = visibleLogs.joinToString("\n") { entry ->
                                    buildString {
                                        append("${entry.timeText} [${entry.direction.name}] ${entry.summary}")
                                        if (entry.raw.isNotBlank()) append("\n  ${entry.raw}")
                                    }
                                }
                                clipboard.setText(AnnotatedString(text))
                                copiedNotice = true
                                scope.launch {
                                    delay(1_500L)
                                    copiedNotice = false
                                }
                            }
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制日志",
                            tint = if (copiedNotice) Color(0xFF34D399) else Color(0xFF94A3B8),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = ext.terminalSurface,
                    border = BorderStroke(1.dp, ext.terminalBorder),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClearLogs)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空日志", tint = Color(0xFF94A3B8), modifier = Modifier.size(17.dp))
                    }
                }
            }
            if (!isImeVisible) {
                Text(
                    text = "4-byte BE Length Frame · AES-128-CBC / Plaintext",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Single-row Preset Command Pills + Heartbeat Filter (keeps log viewport roomy even with IME open)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(presets) { (label, raw) ->
                Surface(
                    shape = CircleShape,
                    color = ext.terminalSurface,
                    border = BorderStroke(1.dp, ext.terminalBorder),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSendRaw(raw) }
                ) {
                    Text(
                        text = label,
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            item {
                Surface(
                    shape = CircleShape,
                    color = if (hideHeartbeat) Color(0xFF1E3A5F) else ext.terminalSurface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (hideHeartbeat) Color(0xFF38BDF8) else ext.terminalBorder
                    ),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { hideHeartbeat = !hideHeartbeat }
                ) {
                    Text(
                        text = if (hideHeartbeat) "已隐藏心跳" else "隐藏心跳",
                        color = if (hideHeartbeat) Color(0xFF7DD3FC) else Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Monospace Log Stream with per-entry selection & scroll-to-bottom pill
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(TcastRadii.md))
                    .background(ext.terminalSurface)
                    .border(1.dp, ext.terminalBorder, RoundedCornerShape(TcastRadii.md)),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleLogs, key = { it.id }) { entry ->
                    val tagColor = when (entry.direction) {
                        LogDirection.TX -> Color(0xFF60A5FA)
                        LogDirection.RX -> Color(0xFF34D399)
                        LogDirection.SYS -> Color(0xFFA78BFA)
                        LogDirection.ERR -> Color(0xFFF87171)
                    }
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = entry.timeText,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    softWrap = false
                                )
                                Text(
                                    text = "[${entry.direction.name}]",
                                    color = tagColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    softWrap = false
                                )
                                Text(
                                    text = entry.summary,
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (entry.raw.isNotBlank()) {
                                Text(
                                    text = "  ${entry.raw}",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }

            if (!autoFollow && visibleLogs.isNotEmpty()) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF1E293B),
                    border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.5f)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .clickable {
                            autoFollow = true
                            scope.launch {
                                listState.scrollToItem(visibleLogs.lastIndex)
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "回到底部",
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // Raw Command Input Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = cmdInput,
                onValueChange = { cmdInput = it },
                placeholder = {
                    Text(
                        text = "原始指令，如 149>>15 或 223>>GET",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF94A3B8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitRaw() }),
                shape = RoundedCornerShape(TcastRadii.sm),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF38BDF8),
                    unfocusedBorderColor = ext.terminalBorder,
                    focusedContainerColor = ext.terminalSurface,
                    unfocusedContainerColor = ext.terminalSurface,
                    focusedTextColor = Color(0xFFF8FAFC),
                    unfocusedTextColor = Color(0xFFF8FAFC),
                    cursorColor = Color(0xFF38BDF8)
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = submitRaw,
                enabled = cmdInput.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1D4ED8),
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFF1E293B),
                    disabledContentColor = Color(0xFF64748B)
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送", modifier = Modifier.size(18.dp))
            }
        }
    }
}
