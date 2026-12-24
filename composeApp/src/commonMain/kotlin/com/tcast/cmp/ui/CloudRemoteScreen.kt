package com.tcast.cmp.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tcast.cmp.platform.PlatformBridge
import com.tcast.cmp.protocol.CloudRemoteUiState
import com.tcast.cmp.protocol.CloudSnapshotState
import com.tcast.cmp.protocol.CloudTvDevice
import com.tcast.cmp.protocol.ConnectionState
import com.tcast.cmp.protocol.HapticKind
import com.tcast.cmp.protocol.TclAccountSession
import com.tcast.cmp.protocol.isValidChinaPhone
import com.tcast.cmp.protocol.normalizeChinaPhone
import com.tcast.cmp.theme.AccentIconBadge
import com.tcast.cmp.theme.DsmgrSegmentedControl
import com.tcast.cmp.theme.SoftCard
import com.tcast.cmp.theme.StatusPill
import com.tcast.cmp.theme.TcastRadii
import com.tcast.cmp.theme.TcastThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface CloudImageDecodeState {
    data object Decoding : CloudImageDecodeState
    data class Decoded(val bitmap: ImageBitmap) : CloudImageDecodeState
    data object Failed : CloudImageDecodeState
}

@Composable
fun CloudRemoteScreen(
    cloudState: CloudRemoteUiState,
    connectedLanDevice: ConnectionState.Connected?,
    hapticFeedbackEnabled: Boolean,
    isWide: Boolean,
    onSendSmsCode: (phone: String) -> Unit,
    onCancelSmsCaptcha: () -> Unit = {},
    onClearLoginError: () -> Unit = {},
    onLoginWithSmsCode: (phone: String, code: String) -> Unit,
    onLoginWithPassword: (phone: String, password: String) -> Unit,
    onImportManualSession: (accountId: String, token: String, refreshToken: String) -> Unit,
    onRefreshSession: () -> Unit,
    onLogout: () -> Unit,
    onRefreshFamily: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onCaptureSnapshot: () -> Unit,
    onRemotePowerOff: () -> Unit,
    onRemotePlayUrl: (String) -> Unit,
    onBindCurrentLanDevice: () -> Unit,
    onBindTvDevice: (String) -> Unit,
    onRemoveTvDevice: (String) -> Unit,
    onAcceptInvite: (String) -> Unit,
    onCreateInvite: () -> Unit,
    onUpdateFamilyName: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    bottomPadding: Dp
) {
    if (!cloudState.isLoggedIn) {
        CloudLoginView(
            cloudState = cloudState,
            isWide = isWide,
            onSendSmsCode = onSendSmsCode,
            onCancelSmsCaptcha = onCancelSmsCaptcha,
            onClearLoginError = onClearLoginError,
            onLoginWithSmsCode = onLoginWithSmsCode,
            onLoginWithPassword = onLoginWithPassword,
            onImportManualSession = onImportManualSession,
            bottomPadding = bottomPadding
        )
    } else {
        CloudLoggedInView(
            cloudState = cloudState,
            connectedLanDevice = connectedLanDevice,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
            isWide = isWide,
            onRefreshSession = onRefreshSession,
            onLogout = onLogout,
            onRefreshFamily = onRefreshFamily,
            onSelectDevice = onSelectDevice,
            onCaptureSnapshot = onCaptureSnapshot,
            onRemotePowerOff = onRemotePowerOff,
            onRemotePlayUrl = onRemotePlayUrl,
            onBindCurrentLanDevice = onBindCurrentLanDevice,
            onBindTvDevice = onBindTvDevice,
            onRemoveTvDevice = onRemoveTvDevice,
            onAcceptInvite = onAcceptInvite,
            onCreateInvite = onCreateInvite,
            onUpdateFamilyName = onUpdateFamilyName,
            onOpenUrl = onOpenUrl,
            bottomPadding = bottomPadding
        )
    }
}

@Composable
private fun CloudLoginView(
    cloudState: CloudRemoteUiState,
    isWide: Boolean,
    onSendSmsCode: (String) -> Unit,
    onCancelSmsCaptcha: () -> Unit,
    onClearLoginError: () -> Unit,
    onLoginWithSmsCode: (String, String) -> Unit,
    onLoginWithPassword: (String, String) -> Unit,
    onImportManualSession: (String, String, String) -> Unit,
    bottomPadding: Dp
) {
    var loginMode by rememberSaveable { mutableStateOf(0) } // 0 = 短信验证码, 1 = 密码登录
    var smsPhone by rememberSaveable { mutableStateOf("") }
    var passwordAccount by rememberSaveable { mutableStateOf("") }
    var smsCode by rememberSaveable { mutableStateOf("") }
    // Keep sensitive secrets in memory only (never write raw passwords/JWTs to saved-instance bundle)
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showManualImport by rememberSaveable { mutableStateOf(false) }
    var manualAccountId by rememberSaveable { mutableStateOf("") }
    var manualToken by remember { mutableStateOf("") }
    var manualRefreshToken by remember { mutableStateOf("") }

    val switchLoginMode: (Int) -> Unit = { next ->
        if (next != loginMode) {
            if (next == 1 && passwordAccount.isBlank() && smsPhone.isNotBlank()) {
                passwordAccount = smsPhone
            } else if (next == 0 && smsPhone.isBlank() && passwordAccount.isNotBlank()) {
                val normalized = normalizeChinaPhone(passwordAccount)
                if (isValidChinaPhone(normalized)) smsPhone = normalized
            }
            loginMode = next
            onClearLoginError()
        }
    }

    val clearErrIfNeeded = {
        if (cloudState.loginError != null) onClearLoginError()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isWide) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(modifier = Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        LoginFormCard(
                            loginMode = loginMode,
                            onLoginModeChange = switchLoginMode,
                            smsPhone = smsPhone,
                            onSmsPhoneChange = { smsPhone = normalizeChinaPhone(it).take(11); clearErrIfNeeded() },
                            passwordAccount = passwordAccount,
                            onPasswordAccountChange = { passwordAccount = it; clearErrIfNeeded() },
                            smsCode = smsCode,
                            onSmsCodeChange = { smsCode = it.filter { ch -> ch.isDigit() }.take(6); clearErrIfNeeded() },
                            password = password,
                            onPasswordChange = { password = it; clearErrIfNeeded() },
                            showPassword = showPassword,
                            onToggleShowPassword = { showPassword = !showPassword },
                            isLoading = cloudState.isLoggingIn,
                            isSendingSmsCode = cloudState.isSendingSmsCode,
                            smsCooldownSeconds = cloudState.smsCooldownSeconds,
                            smsStatusHint = cloudState.smsStatusHint,
                            errorMessage = cloudState.loginError,
                            onSendSmsCode = { onSendSmsCode(smsPhone) },
                            onCancelSmsCaptcha = onCancelSmsCaptcha,
                            onSubmitSms = { onLoginWithSmsCode(smsPhone, smsCode) },
                            onSubmitPassword = { onLoginWithPassword(passwordAccount, password) }
                        )
                        ManualTokenImportCard(
                            expanded = showManualImport,
                            onToggleExpand = { showManualImport = !showManualImport },
                            accountId = manualAccountId,
                            onAccountIdChange = { manualAccountId = it; clearErrIfNeeded() },
                            token = manualToken,
                            onTokenChange = { manualToken = it; clearErrIfNeeded() },
                            refreshToken = manualRefreshToken,
                            onRefreshTokenChange = { manualRefreshToken = it; clearErrIfNeeded() },
                            isLoading = cloudState.isLoggingIn,
                            onImport = { onImportManualSession(manualAccountId, manualToken, manualRefreshToken) }
                        )
                    }
                    Column(modifier = Modifier.weight(0.9f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        CloudCapabilityInfoCard()
                    }
                }
            }
        } else {
            item {
                LoginFormCard(
                    loginMode = loginMode,
                    onLoginModeChange = switchLoginMode,
                    smsPhone = smsPhone,
                    onSmsPhoneChange = { smsPhone = normalizeChinaPhone(it).take(11); clearErrIfNeeded() },
                    passwordAccount = passwordAccount,
                    onPasswordAccountChange = { passwordAccount = it; clearErrIfNeeded() },
                    smsCode = smsCode,
                    onSmsCodeChange = { smsCode = it.filter { ch -> ch.isDigit() }.take(6); clearErrIfNeeded() },
                    password = password,
                    onPasswordChange = { password = it; clearErrIfNeeded() },
                    showPassword = showPassword,
                    onToggleShowPassword = { showPassword = !showPassword },
                    isLoading = cloudState.isLoggingIn,
                    isSendingSmsCode = cloudState.isSendingSmsCode,
                    smsCooldownSeconds = cloudState.smsCooldownSeconds,
                    smsStatusHint = cloudState.smsStatusHint,
                    errorMessage = cloudState.loginError,
                    onSendSmsCode = { onSendSmsCode(smsPhone) },
                    onCancelSmsCaptcha = onCancelSmsCaptcha,
                    onSubmitSms = { onLoginWithSmsCode(smsPhone, smsCode) },
                    onSubmitPassword = { onLoginWithPassword(passwordAccount, password) }
                )
            }
            item {
                ManualTokenImportCard(
                    expanded = showManualImport,
                    onToggleExpand = { showManualImport = !showManualImport },
                    accountId = manualAccountId,
                    onAccountIdChange = { manualAccountId = it; clearErrIfNeeded() },
                    token = manualToken,
                    onTokenChange = { manualToken = it; clearErrIfNeeded() },
                    refreshToken = manualRefreshToken,
                    onRefreshTokenChange = { manualRefreshToken = it; clearErrIfNeeded() },
                    isLoading = cloudState.isLoggingIn,
                    onImport = { onImportManualSession(manualAccountId, manualToken, manualRefreshToken) }
                )
            }
            item {
                CloudCapabilityInfoCard()
            }
        }
    }
}

@Composable
private fun LoginFormCard(
    loginMode: Int,
    onLoginModeChange: (Int) -> Unit,
    smsPhone: String,
    onSmsPhoneChange: (String) -> Unit,
    passwordAccount: String,
    onPasswordAccountChange: (String) -> Unit,
    smsCode: String,
    onSmsCodeChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    showPassword: Boolean,
    onToggleShowPassword: () -> Unit,
    isLoading: Boolean,
    isSendingSmsCode: Boolean,
    smsCooldownSeconds: Int,
    smsStatusHint: String?,
    errorMessage: String?,
    onSendSmsCode: () -> Unit,
    onCancelSmsCaptcha: () -> Unit,
    onSubmitSms: () -> Unit,
    onSubmitPassword: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    val isSmsMode = loginMode == 0
    val validSmsPhone = isValidChinaPhone(normalizeChinaPhone(smsPhone))
    val canSendSms = !isSendingSmsCode && !isLoading && smsCooldownSeconds == 0 && validSmsPhone
    val canSubmit = if (isSmsMode) {
        !isLoading && validSmsPhone && smsCode.length >= 4
    } else {
        !isLoading && passwordAccount.isNotBlank() && password.isNotBlank()
    }

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        CloudSectionHeader(
            icon = Icons.Rounded.Public,
            tint = ext.semanticViolet,
            title = "登录 TCL 账号",
            subtitle = "凭证将持久化保存在本地，用于广域网远程控制"
        )
        Spacer(Modifier.height(14.dp))

        DsmgrSegmentedControl(
            options = listOf("短信验证码", "密码登录"),
            selectedIndex = loginMode,
            onSelect = { nextMode ->
                if (nextMode != 0 && isSendingSmsCode) {
                    onCancelSmsCaptcha()
                }
                onLoginModeChange(nextMode)
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = if (isSmsMode) smsPhone else passwordAccount,
            onValueChange = { value ->
                if (isSmsMode) {
                    onSmsPhoneChange(value)
                } else {
                    onPasswordAccountChange(value)
                }
            },
            label = { Text(if (isSmsMode) "中国大陆手机号 (+86)" else "手机号 / TCL 账号") },
            placeholder = { Text(if (isSmsMode) "请输入 11 位手机号" else "例如 13800138000 或邮箱账号") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (isSmsMode) KeyboardType.Phone else KeyboardType.Text,
                imeAction = ImeAction.Next
            ),
            shape = RoundedCornerShape(TcastRadii.sm),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))

        if (isSmsMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = smsCode,
                    onValueChange = onSmsCodeChange,
                    label = { Text("短信验证码") },
                    placeholder = { Text("6 位数字") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (canSubmit) onSubmitSms() }
                    ),
                    shape = RoundedCornerShape(TcastRadii.sm),
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onSendSmsCode,
                    enabled = canSendSms,
                    shape = CircleShape,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (canSendSms) ext.primaryBlue else ext.cardBorder
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    if (isSendingSmsCode) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("验证中", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    } else if (smsCooldownSeconds > 0) {
                        Text(
                            text = "${smsCooldownSeconds}s 后重发",
                            fontSize = 12.sp,
                            color = ext.textSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Text(
                            text = "获取验证码",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (canSendSms) ext.primaryBlue else ext.textSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (!smsStatusHint.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(TcastRadii.xs))
                        .background(ext.accentCyan.copy(alpha = 0.10f))
                        .border(1.dp, ext.accentCyan.copy(alpha = 0.30f), RoundedCornerShape(TcastRadii.xs))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Info, null, tint = ext.accentCyan, modifier = Modifier.size(16.dp))
                    Text(
                        text = smsStatusHint,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = ext.accentCyan,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSendingSmsCode) {
                        TextButton(
                            onClick = onCancelSmsCaptcha,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("取消", fontSize = 12.sp, color = ext.semanticRed, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = { Text("登录密码") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (canSubmit) onSubmitPassword() }
                ),
                trailingIcon = {
                    IconButton(onClick = onToggleShowPassword) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                            tint = ext.textSecondary
                        )
                    }
                },
                shape = RoundedCornerShape(TcastRadii.sm),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.xs))
                    .background(ext.semanticRed.copy(alpha = 0.10f))
                    .border(1.dp, ext.semanticRed.copy(alpha = 0.35f), RoundedCornerShape(TcastRadii.xs))
                    .padding(10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = ext.semanticRed, modifier = Modifier.size(17.dp))
                Text(
                    text = errorMessage,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = ext.semanticRed
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Button(
            onClick = { if (isSmsMode) onSubmitSms() else onSubmitPassword() },
            enabled = canSubmit,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = ext.buttonPrimary,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current
                )
                Spacer(Modifier.width(8.dp))
                Text("正在加密登录...", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Icon(Icons.AutoMirrored.Rounded.Login, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isSmsMode) "验证码登录并保存凭证" else "登录并保存凭证",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = if (isSmsMode) {
                "发送短信前需通过网易易盾人机验证（${if (PlatformBridge.isDesktop) "将在浏览器打开本地验证页" else "原生弹窗"}），采用官方鸿鹄 RSA + AES-256-CBC 通道直连 ch.account.tcl.com。"
            } else {
                "采用官方鸿鹄账号 RSA + AES-256-CBC 加密通道直连 ch.account.tcl.com，局域网遥控与 APK 推送无需登录。"
            },
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = ext.textSecondary
        )
    }
}

@Composable
private fun ManualTokenImportCard(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    accountId: String,
    onAccountIdChange: (String) -> Unit,
    token: String,
    onTokenChange: (String) -> Unit,
    refreshToken: String,
    onRefreshTokenChange: (String) -> Unit,
    isLoading: Boolean,
    onImport: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CloudSectionHeader(
                icon = Icons.Rounded.Key,
                tint = ext.accentCyan,
                title = "手动导入已有凭证（高级）",
                subtitle = "若密码登录触发风控，可直接填入 AccountID 与 Token",
                modifier = Modifier.weight(1f)
            )
            StatusPill(
                label = if (expanded) "收起" else "展开",
                tint = ext.accentCyan,
                leadingDot = false
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = accountId,
                    onValueChange = onAccountIdChange,
                    label = { Text("AccountID (userId)") },
                    singleLine = true,
                    shape = RoundedCornerShape(TcastRadii.sm),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = onTokenChange,
                    label = { Text("AccessToken (JWT)") },
                    maxLines = 3,
                    shape = RoundedCornerShape(TcastRadii.sm),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = refreshToken,
                    onValueChange = onRefreshTokenChange,
                    label = { Text("RefreshToken（可选，用于自动续期）") },
                    singleLine = true,
                    shape = RoundedCornerShape(TcastRadii.sm),
                    modifier = Modifier.fillMaxWidth()
                )
                val canImport = !isLoading && accountId.isNotBlank() && token.isNotBlank()
                OutlinedButton(
                    onClick = onImport,
                    enabled = canImport,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, if (canImport) ext.accentCyan else ext.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = ext.accentCyan,
                        disabledContentColor = ext.textSecondary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("导入并保存凭证", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun CloudCapabilityInfoCard() {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        CloudSectionHeader(
            icon = Icons.Rounded.Info,
            tint = ext.primaryBlue,
            title = "官方广域网远程控制说明",
            subtitle = "基于 tcast-o.api.leiniao.com 双层签名协议"
        )
        Spacer(Modifier.height(12.dp))
        val items = listOf(
            "远程实时截屏预览：下发 actionType=003 指令并轮询获取电视当前画面",
            "远程一键关机：对在线电视下发 actionType=002 关机指令（官方协议不支持远程开机）",
            "远程推送播放：通过 actionType=004 向电视推送网络视频链接起播",
            "家庭与设备管理：通过电视远程二维码 (qrtype=1) 绑定电视、生成或接受家庭邀请码",
            "注：方向键、音量、文字输入与本地 APK 推送仅在局域网 TCP 6553 下可用，请使用「遥控」「应用」标签页"
        )
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items.forEach { text ->
                Text(
                    text = "• $text",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = ext.textSecondary
                )
            }
        }
    }
}

@Composable
private fun CloudLoggedInView(
    cloudState: CloudRemoteUiState,
    connectedLanDevice: ConnectionState.Connected?,
    hapticFeedbackEnabled: Boolean,
    isWide: Boolean,
    onRefreshSession: () -> Unit,
    onLogout: () -> Unit,
    onRefreshFamily: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onCaptureSnapshot: () -> Unit,
    onRemotePowerOff: () -> Unit,
    onRemotePlayUrl: (String) -> Unit,
    onBindCurrentLanDevice: () -> Unit,
    onBindTvDevice: (String) -> Unit,
    onRemoveTvDevice: (String) -> Unit,
    onAcceptInvite: (String) -> Unit,
    onCreateInvite: () -> Unit,
    onUpdateFamilyName: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    bottomPadding: Dp
) {
    var selectedSubTab by rememberSaveable { mutableStateOf(0) }
    var showPowerOffConfirm by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var pendingRemoveDevice by remember { mutableStateOf<CloudTvDevice?>(null) }

    // Hoist form drafts & per-tab scroll states outside LazyColumn so scrolling/tab switches preserve edits
    var videoUrl by rememberSaveable { mutableStateOf("") }
    var qrOrDeviceId by rememberSaveable { mutableStateOf("") }
    var inviteCodeInput by rememberSaveable { mutableStateOf("") }
    val remoteFamilyName = cloudState.familyInfo?.name.orEmpty()
    var familyNameInput by rememberSaveable { mutableStateOf(remoteFamilyName) }
    var lastSyncedFamilyName by rememberSaveable { mutableStateOf(remoteFamilyName) }
    LaunchedEffect(remoteFamilyName) {
        if (remoteFamilyName != lastSyncedFamilyName) {
            if (familyNameInput == lastSyncedFamilyName) {
                familyNameInput = remoteFamilyName
            }
            lastSyncedFamilyName = remoteFamilyName
        }
    }

    val controlListState = rememberLazyListState()
    val familyListState = rememberLazyListState()

    val session = cloudState.session ?: return
    val triggerHaptic: (HapticKind) -> Unit = { kind ->
        if (hapticFeedbackEnabled) {
            PlatformBridge.performHaptic(kind)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            DsmgrSegmentedControl(
                options = listOf("远程控制", "家庭与绑定"),
                selectedIndex = selectedSubTab,
                onSelect = { selectedSubTab = it },
                modifier = Modifier.fillMaxWidth()
            )
        }

        LazyColumn(
            state = if (selectedSubTab == 0) controlListState else familyListState,
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                AccountBannerCard(
                    session = session,
                    isBusy = cloudState.isOperating,
                    onRefreshSession = onRefreshSession,
                    onLogout = { showLogoutConfirm = true }
                )
            }

            if (selectedSubTab == 0) {
                if (isWide) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                BoundDeviceSelectorCard(
                                    cloudState = cloudState,
                                    connectedLanDevice = connectedLanDevice,
                                    onRefreshFamily = onRefreshFamily,
                                    onSelectDevice = onSelectDevice,
                                    onBindCurrentLanDevice = onBindCurrentLanDevice,
                                    onGoToBindTab = { selectedSubTab = 1 }
                                )
                                CloudActionsCard(
                                    device = cloudState.selectedDevice,
                                    isOperating = cloudState.isOperating,
                                    videoUrl = videoUrl,
                                    onVideoUrlChange = { videoUrl = it },
                                    onRequestPowerOff = {
                                        triggerHaptic(HapticKind.Click)
                                        showPowerOffConfirm = true
                                    },
                                    onRemotePlayUrl = {
                                        triggerHaptic(HapticKind.Click)
                                        onRemotePlayUrl(it)
                                    }
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                SnapshotPreviewCard(
                                    device = cloudState.selectedDevice,
                                    snapshotState = cloudState.snapshotState,
                                    onCaptureSnapshot = {
                                        triggerHaptic(HapticKind.Click)
                                        onCaptureSnapshot()
                                    },
                                    onOpenUrl = onOpenUrl
                                )
                            }
                        }
                    }
                } else {
                    item {
                        BoundDeviceSelectorCard(
                            cloudState = cloudState,
                            connectedLanDevice = connectedLanDevice,
                            onRefreshFamily = onRefreshFamily,
                            onSelectDevice = onSelectDevice,
                            onBindCurrentLanDevice = onBindCurrentLanDevice,
                            onGoToBindTab = { selectedSubTab = 1 }
                        )
                    }
                    item {
                        SnapshotPreviewCard(
                            device = cloudState.selectedDevice,
                            snapshotState = cloudState.snapshotState,
                            onCaptureSnapshot = {
                                triggerHaptic(HapticKind.Click)
                                onCaptureSnapshot()
                            },
                            onOpenUrl = onOpenUrl
                        )
                    }
                    item {
                        CloudActionsCard(
                            device = cloudState.selectedDevice,
                            isOperating = cloudState.isOperating,
                            videoUrl = videoUrl,
                            onVideoUrlChange = { videoUrl = it },
                            onRequestPowerOff = {
                                triggerHaptic(HapticKind.Click)
                                showPowerOffConfirm = true
                            },
                            onRemotePlayUrl = {
                                triggerHaptic(HapticKind.Click)
                                onRemotePlayUrl(it)
                            }
                        )
                    }
                }
            } else {
                item {
                    BindAndInviteCard(
                        isOperating = cloudState.isOperating,
                        connectedLanDevice = connectedLanDevice,
                        boundDevices = cloudState.familyInfo?.devices.orEmpty(),
                        qrOrDeviceId = qrOrDeviceId,
                        onQrOrDeviceIdChange = { qrOrDeviceId = it },
                        inviteCodeInput = inviteCodeInput,
                        onInviteCodeInputChange = { inviteCodeInput = it },
                        onBindCurrentLanDevice = onBindCurrentLanDevice,
                        onBindTvDevice = onBindTvDevice,
                        onAcceptInvite = onAcceptInvite
                    )
                }
                item {
                    FamilyManagementCard(
                        cloudState = cloudState,
                        familyNameInput = familyNameInput,
                        onFamilyNameInputChange = { familyNameInput = it },
                        onRefreshFamily = onRefreshFamily,
                        onUpdateFamilyName = onUpdateFamilyName,
                        onCreateInvite = onCreateInvite,
                        onRequestRemoveDevice = { pendingRemoveDevice = it }
                    )
                }
            }
        }
    }

    if (showPowerOffConfirm) {
        val target = cloudState.selectedDevice
        AlertDialog(
            onDismissRequest = { showPowerOffConfirm = false },
            title = { Text("确认远程关机？", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "将向「${target?.displayName ?: "电视"}」下发广域网远程关机指令 (actionType=002)。\n注意：官方协议关机后不支持远程开机。"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPowerOffConfirm = false
                        triggerHaptic(HapticKind.Strong)
                        onRemotePowerOff()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TcastThemeTokens.colors.buttonDanger,
                        contentColor = Color.White
                    )
                ) {
                    Text("确认关机")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPowerOffConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("确认退出 TCL 账号？", fontWeight = FontWeight.Bold) },
            text = { Text("将退出当前账号（${session.displayName}）并清除本地保存的登录凭证。") },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutConfirm = false
                        onLogout()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TcastThemeTokens.colors.buttonDanger,
                        contentColor = Color.White
                    )
                ) {
                    Text("确认退出")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }

    val toRemove = pendingRemoveDevice
    if (toRemove != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoveDevice = null },
            title = { Text("确认解绑远程电视？", fontWeight = FontWeight.Bold) },
            text = { Text("将从家庭中移除「${toRemove.displayName}」(${toRemove.deviceId})，移除后需重新扫码绑定。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRemoveDevice = null
                        onRemoveTvDevice(toRemove.deviceId)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TcastThemeTokens.colors.buttonDanger,
                        contentColor = Color.White
                    )
                ) {
                    Text("确认解绑")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveDevice = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun AccountBannerCard(
    session: TclAccountSession,
    isBusy: Boolean,
    onRefreshSession: () -> Unit,
    onLogout: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AccentIconBadge(
                icon = Icons.Rounded.AccountCircle,
                tint = ext.semanticViolet,
                size = 40.dp,
                iconSize = 22.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.displayName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = ext.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "ID: ${session.accountId}" + if (session.phone.isNotBlank()) " · ${maskPhoneForUi(session.phone)}" else "",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = ext.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRefreshSession,
                enabled = !isBusy,
                modifier = Modifier.size(38.dp)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = ext.primaryBlue
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新登录凭证",
                        tint = ext.primaryBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            OutlinedButton(
                onClick = onLogout,
                shape = CircleShape,
                border = BorderStroke(1.dp, ext.semanticRed.copy(alpha = 0.4f)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.semanticRed)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("退出", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoundDeviceSelectorCard(
    cloudState: CloudRemoteUiState,
    connectedLanDevice: ConnectionState.Connected?,
    onRefreshFamily: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onBindCurrentLanDevice: () -> Unit,
    onGoToBindTab: () -> Unit
) {
    val ext = TcastThemeTokens.colors
    val devices = cloudState.familyInfo?.devices.orEmpty()
    val selectedId = cloudState.selectedDevice?.deviceId

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CloudSectionHeader(
                icon = Icons.Rounded.Tv,
                tint = ext.primaryBlue,
                title = "我的远程电视 (${devices.size})",
                subtitle = cloudState.familyInfo?.name?.takeIf { it.isNotBlank() }?.let { "家庭：$it" }
                    ?: "从云端拉取已绑定的 TCL 电视",
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onRefreshFamily,
                enabled = !cloudState.isLoadingFamily,
                shape = CircleShape,
                border = BorderStroke(1.dp, ext.cardBorder),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                if (cloudState.isLoadingFamily) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("刷新", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }

        if (!cloudState.lastError.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = cloudState.lastError,
                fontSize = 12.sp,
                color = ext.semanticRed
            )
        }

        Spacer(Modifier.height(12.dp))

        if (devices.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(ext.subtleSurface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (cloudState.isLoadingFamily) "正在同步家庭设备列表..." else "当前账号暂未绑定远程电视",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.textPrimary
                )
                Text(
                    text = if (connectedLanDevice?.handshake?.hasCloudDeviceId == true) {
                        "检测到局域网已连接「${connectedLanDevice.device.name}」，可直接一键绑定到当前 TCL 账号，无需扫码。"
                    } else {
                        "可切换到「家庭与绑定」输入电视远程二维码或家庭邀请码完成绑定。"
                    },
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = ext.textSecondary
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (connectedLanDevice?.handshake?.hasCloudDeviceId == true) {
                        Button(
                            onClick = onBindCurrentLanDevice,
                            enabled = !cloudState.isOperating,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.buttonPrimary,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.AddLink, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("一键绑定当前电视", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    OutlinedButton(
                        onClick = onGoToBindTab,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ext.primaryBlue),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (connectedLanDevice?.handshake?.hasCloudDeviceId == true) "其他绑定方式" else "前往绑定电视",
                            fontSize = 12.sp,
                            color = ext.primaryBlue,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                devices.forEach { dev ->
                    val isSelected = dev.deviceId == selectedId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(TcastRadii.sm))
                            .clickable { onSelectDevice(dev.deviceId) },
                        shape = RoundedCornerShape(TcastRadii.sm),
                        color = if (isSelected) ext.primaryBlue.copy(alpha = ext.accentBadgeAlpha) else ext.subtleSurface,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) ext.primaryBlue else ext.cardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (dev.isOnline) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = if (dev.isOnline) ext.semanticGreen else ext.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dev.displayName,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append("ID:${dev.deviceId}")
                                        if (dev.ip.isNotBlank()) append(" · ${dev.ip}")
                                    },
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = ext.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPill(
                                label = if (dev.isOnline) "在线" else "离线",
                                tint = if (dev.isOnline) ext.semanticGreen else ext.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnapshotPreviewCard(
    device: CloudTvDevice?,
    snapshotState: CloudSnapshotState,
    onCaptureSnapshot: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val ext = TcastThemeTokens.colors
    val isCapturing = snapshotState is CloudSnapshotState.Capturing
    var showZoomDialog by remember { mutableStateOf(false) }

    LaunchedEffect(device?.deviceId, snapshotState) {
        if (snapshotState !is CloudSnapshotState.Loaded) {
            showZoomDialog = false
        }
    }

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CloudSectionHeader(
                icon = Icons.Rounded.ScreenshotMonitor,
                tint = ext.accentCyan,
                title = "电视实时截屏预览",
                subtitle = "actionType=003 + getSnapshot 自动轮询",
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onCaptureSnapshot,
                enabled = device != null && device.isOnline && !isCapturing,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.buttonPrimary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                if (isCapturing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("截屏中", fontSize = 12.sp, maxLines = 1, softWrap = false)
                } else {
                    Text("立即截屏", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(TcastRadii.sm))
                .background(ext.terminalCanvas)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm)),
            contentAlignment = Alignment.Center
        ) {
            when (snapshotState) {
                CloudSnapshotState.Idle -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenshotMonitor,
                            contentDescription = null,
                            tint = Color(0xFF64748B),
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = if (device == null) "请先选择一台远程电视"
                            else if (!device.isOnline) "电视当前离线，上线后可获取实时画面"
                            else "点击「立即截屏」远程预览电视画面",
                            fontSize = 12.sp,
                            color = Color(0xFF94A3B8),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is CloudSnapshotState.Capturing -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        CircularProgressIndicator(color = Color(0xFF22D3EE), strokeWidth = 2.5.dp)
                        Text(
                            text = if (snapshotState.attempt == 0) "已下发截屏指令，等待电视响应..."
                            else "正在拉取电视截屏（第 ${snapshotState.attempt}/${snapshotState.maxAttempts} 次轮询）...",
                            fontSize = 12.sp,
                            color = Color(0xFFCBD5E1),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is CloudSnapshotState.Error -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFF87171), modifier = Modifier.size(28.dp))
                        Text(
                            text = snapshotState.message,
                            fontSize = 12.sp,
                            color = Color(0xFFFCA5A5),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is CloudSnapshotState.Loaded -> {
                    val decodeState by produceState<CloudImageDecodeState>(
                        initialValue = CloudImageDecodeState.Decoding,
                        key1 = snapshotState.imageBytes
                    ) {
                        val bmp = withContext(Dispatchers.Default) {
                            PlatformBridge.decodeImageBitmap(snapshotState.imageBytes)
                        }
                        value = if (bmp != null) CloudImageDecodeState.Decoded(bmp) else CloudImageDecodeState.Failed
                    }
                    when (val ds = decodeState) {
                        CloudImageDecodeState.Decoding -> {
                            CircularProgressIndicator(color = Color(0xFF22D3EE), strokeWidth = 2.dp)
                        }
                        is CloudImageDecodeState.Decoded -> {
                            Image(
                                bitmap = ds.bitmap,
                                contentDescription = "电视远程截屏（点击查看大图）",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable { showZoomDialog = true }
                            )
                            if (showZoomDialog) {
                                AlertDialog(
                                    onDismissRequest = { showZoomDialog = false },
                                    title = { Text("远程截屏大图 (${snapshotState.capturedAtText})", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                                    text = {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(TcastRadii.sm))
                                                .background(ext.terminalCanvas),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Image(
                                                bitmap = ds.bitmap,
                                                contentDescription = "电视远程截屏大图",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(onClick = { showZoomDialog = false }) { Text("关闭") }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { onOpenUrl(snapshotState.imageUrl) }) { Text("浏览器打开原图") }
                                    }
                                )
                            }
                        }
                        CloudImageDecodeState.Failed -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFF87171), modifier = Modifier.size(26.dp))
                                Text(
                                    text = "截屏图片解码失败，请点击下方「原图」在浏览器中查看",
                                    fontSize = 12.sp,
                                    color = Color(0xFFFCA5A5),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        if (snapshotState is CloudSnapshotState.Loaded) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "截取时间：${snapshotState.capturedAtText}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = ext.textSecondary
                )
                OutlinedButton(
                    onClick = { onOpenUrl(snapshotState.imageUrl) },
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ext.cardBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("原图", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun CloudActionsCard(
    device: CloudTvDevice?,
    isOperating: Boolean,
    videoUrl: String,
    onVideoUrlChange: (String) -> Unit,
    onRequestPowerOff: () -> Unit,
    onRemotePlayUrl: (String) -> Unit
) {
    val ext = TcastThemeTokens.colors
    val canPlay = device != null && device.isOnline && videoUrl.isNotBlank() && !isOperating

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        CloudSectionHeader(
            icon = Icons.Rounded.CastConnected,
            tint = ext.accentPurple,
            title = "广域网远程指令",
            subtitle = "电源控制 (002) 与网络视频远程推流播放 (004)"
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(TcastRadii.sm))
                .background(ext.subtleSurface)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "远程关机",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.textPrimary
                )
                Text(
                    text = if (device == null) "请先选择电视"
                    else if (device.isOnline) "立即关闭 ${device.displayName}（关机后不可远程开机）"
                    else "设备离线，官方协议不支持远程开机",
                    fontSize = 11.sp,
                    color = ext.textSecondary
                )
            }
            Button(
                onClick = onRequestPowerOff,
                enabled = device != null && device.isOnline && !isOperating,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.buttonDanger,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("关机", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = "远程推送链接播放（actionType=004）",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = videoUrl,
                onValueChange = onVideoUrlChange,
                placeholder = { Text("输入 http(s):// 视频或点播链接", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = { if (canPlay) onRemotePlayUrl(videoUrl) }
                ),
                shape = RoundedCornerShape(TcastRadii.sm),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onRemotePlayUrl(videoUrl) },
                enabled = canPlay,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.buttonPrimary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("推送", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun BindAndInviteCard(
    isOperating: Boolean,
    connectedLanDevice: ConnectionState.Connected?,
    boundDevices: List<CloudTvDevice>,
    qrOrDeviceId: String,
    onQrOrDeviceIdChange: (String) -> Unit,
    inviteCodeInput: String,
    onInviteCodeInputChange: (String) -> Unit,
    onBindCurrentLanDevice: () -> Unit,
    onBindTvDevice: (String) -> Unit,
    onAcceptInvite: (String) -> Unit
) {
    val ext = TcastThemeTokens.colors
    val canBind = qrOrDeviceId.isNotBlank() && !isOperating
    val canJoin = inviteCodeInput.isNotBlank() && !isOperating

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        CloudSectionHeader(
            icon = Icons.Rounded.QrCode2,
            tint = ext.primaryBlue,
            title = "绑定电视与加入家庭",
            subtitle = "支持一键绑定局域网已连电视、远程二维码或家庭邀请码"
        )
        Spacer(Modifier.height(14.dp))

        if (connectedLanDevice != null) {
            val lanTvId = connectedLanDevice.handshake.tvDeviceId.trim()
            val alreadyBound = lanTvId.isNotEmpty() &&
                boundDevices.any { it.deviceId.equals(lanTvId, ignoreCase = true) }
            val boxTint = when {
                alreadyBound -> ext.semanticGreen
                lanTvId.isNotEmpty() -> ext.primaryBlue
                else -> ext.textSecondary
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(boxTint.copy(alpha = ext.accentBadgeAlpha))
                    .border(1.dp, boxTint.copy(alpha = 0.35f), RoundedCornerShape(TcastRadii.sm))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = boxTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "局域网已连电视：${connectedLanDevice.device.name}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (lanTvId.isNotEmpty()) {
                                "${connectedLanDevice.device.ip} · ID: $lanTvId"
                            } else {
                                "${connectedLanDevice.device.ip} · 握手响应未返回云端 deviceId"
                            },
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ext.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (alreadyBound) {
                        StatusPill(label = "已绑定", tint = ext.semanticGreen)
                    }
                }
                if (lanTvId.isNotEmpty() && !alreadyBound) {
                    Button(
                        onClick = onBindCurrentLanDevice,
                        enabled = !isOperating,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.buttonPrimary,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.AddLink, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("一键绑定到当前 TCL 账号", fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                } else if (lanTvId.isEmpty()) {
                    Text(
                        text = "该电视固件未在 159 握手中下发 deviceId，请使用下方电视端远程二维码或手动输入绑定。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = ext.textSecondary
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = ext.cardBorder)
        }

        Text(
            text = "绑定新电视（远程二维码 URL 或 deviceId）",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "在电视端打开远程绑定二维码（含 qrtype=1 与 deviceId），扫码得到链接后粘贴至此，或直接填入 deviceId。",
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = ext.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = qrOrDeviceId,
                onValueChange = onQrOrDeviceIdChange,
                placeholder = { Text("粘贴二维码 URL 或 deviceId", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canBind) onBindTvDevice(qrOrDeviceId) }),
                shape = RoundedCornerShape(TcastRadii.sm),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onBindTvDevice(qrOrDeviceId) },
                enabled = canBind,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.buttonPrimary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.AddLink, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("绑定", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = ext.cardBorder)

        Text(
            text = "通过邀请码加入他人家庭",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textPrimary
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inviteCodeInput,
                onValueChange = onInviteCodeInputChange,
                placeholder = { Text("输入家庭邀请码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canJoin) onAcceptInvite(inviteCodeInput) }),
                shape = RoundedCornerShape(TcastRadii.sm),
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { onAcceptInvite(inviteCodeInput) },
                enabled = canJoin,
                shape = CircleShape,
                border = BorderStroke(1.dp, if (canJoin) ext.accentCyan else ext.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = ext.accentCyan,
                    disabledContentColor = ext.textSecondary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text("加入", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun FamilyManagementCard(
    cloudState: CloudRemoteUiState,
    familyNameInput: String,
    onFamilyNameInputChange: (String) -> Unit,
    onRefreshFamily: () -> Unit,
    onUpdateFamilyName: (String) -> Unit,
    onCreateInvite: () -> Unit,
    onRequestRemoveDevice: (CloudTvDevice) -> Unit
) {
    val ext = TcastThemeTokens.colors
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val family = cloudState.familyInfo
    var copiedInviteCode by remember { mutableStateOf<String?>(null) }

    SoftCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CloudSectionHeader(
                icon = Icons.Rounded.Group,
                tint = ext.accentPurple,
                title = "家庭信息与设备管理",
                subtitle = family?.familyId?.takeIf { it.isNotBlank() }?.let { "家庭 ID: $it" } ?: "暂无家庭信息",
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRefreshFamily, enabled = !cloudState.isLoadingFamily) {
                if (cloudState.isLoadingFamily) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = ext.primaryBlue
                    )
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新家庭", tint = ext.primaryBlue)
                }
            }
        }

        if (!cloudState.lastError.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = cloudState.lastError,
                fontSize = 12.sp,
                color = ext.semanticRed
            )
        }

        if (family == null || family.familyId.isBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "当前账号下尚无家庭记录，绑定第一台远程电视后将自动创建家庭。",
                fontSize = 12.sp,
                color = ext.textSecondary
            )
            return@SoftCard
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = familyNameInput,
                onValueChange = onFamilyNameInputChange,
                label = { Text("家庭名称") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (familyNameInput.isNotBlank() && !cloudState.isOperating) {
                            onUpdateFamilyName(familyNameInput)
                        }
                    }
                ),
                shape = RoundedCornerShape(TcastRadii.sm),
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { onUpdateFamilyName(familyNameInput) },
                enabled = familyNameInput.isNotBlank() && !cloudState.isOperating,
                shape = CircleShape,
                border = BorderStroke(1.dp, ext.cardBorder),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Text("改名", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "分享给家人共同远控",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ext.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val canCreateInvite = !cloudState.isOperating
            OutlinedButton(
                onClick = onCreateInvite,
                enabled = canCreateInvite,
                shape = CircleShape,
                border = BorderStroke(1.dp, if (canCreateInvite) ext.primaryBlue else ext.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = ext.primaryBlue,
                    disabledContentColor = ext.textSecondary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("生成邀请码", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }

        val invite = cloudState.inviteCode
        if (invite != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(ext.primaryBlue.copy(alpha = ext.accentBadgeAlpha))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append("当前家庭邀请码")
                            if (invite.expiredIn.isNotBlank()) append(" · ${formatInviteExpiry(invite.expiredIn)}")
                        },
                        fontSize = 11.sp,
                        color = ext.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = invite.code,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = ext.primaryBlue
                    )
                }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(invite.code))
                        copiedInviteCode = invite.code
                    },
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ext.primaryBlue.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, tint = ext.primaryBlue, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (copiedInviteCode == invite.code) "已复制" else "复制",
                        fontSize = 12.sp,
                        color = ext.primaryBlue,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (family.devices.isNotEmpty()) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = ext.cardBorder)
            Text(
                text = "已绑定电视 (${family.devices.size})",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ext.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                family.devices.forEach { dev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(TcastRadii.sm))
                            .background(ext.subtleSurface)
                            .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dev.displayName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = dev.deviceId,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = ext.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onRequestRemoveDevice(dev) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "解绑电视",
                                tint = ext.semanticRed,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }

        if (family.members.isNotEmpty()) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = ext.cardBorder)
            Text(
                text = "家庭成员 (${family.members.size})",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ext.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                family.members.forEach { member ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(TcastRadii.xs))
                            .background(ext.subtleSurface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = member.name.ifBlank { "成员 ${member.accountId.ifBlank { member.huanId }}" },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = ext.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "ID: ${member.accountId.ifBlank { member.huanId }}",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = ext.textSecondary
                            )
                        }
                        StatusPill(
                            label = member.roleLabel,
                            tint = if (member.role.equals("owner", ignoreCase = true)) ext.primaryBlue else ext.accentCyan,
                            leadingDot = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudSectionHeader(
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

private fun maskPhoneForUi(phone: String): String {
    val clean = phone.trim()
    return if (clean.length >= 7 && !clean.contains("*")) {
        "${clean.take(3)}****${clean.takeLast(4)}"
    } else {
        clean
    }
}

private fun formatInviteExpiry(raw: String): String {
    val num = raw.trim().toLongOrNull() ?: return "有效 $raw"
    return when {
        num <= 0L -> "限时有效"
        num < 60L -> "${num} 秒内有效"
        num < 3600L -> "${num / 60} 分钟内有效"
        num <= 86400L * 30L -> {
            val hours = num / 3600L
            if (hours >= 24L && hours % 24L == 0L) "${hours / 24L} 天内有效" else "${hours} 小时内有效"
        }
        else -> "有效期截止"
    }
}
