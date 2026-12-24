package com.tcast.cmp.platform

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.hardware.ConsumerIrManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tcast.cmp.AppBuildInfo
import com.tcast.cmp.protocol.AppSettings
import com.tcast.cmp.protocol.CloudFamilyInfo
import com.tcast.cmp.protocol.CloudInviteCode
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.HapticKind
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.QuickShortcut
import com.tcast.cmp.protocol.RemoteKey
import com.tcast.cmp.protocol.TcastDevice
import com.tcast.cmp.protocol.TclAccountSession
import com.tcast.cmp.protocol.ThemeMode
import com.tcast.cmp.protocol.UpdateInstallResult
import java.io.File
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object AndroidPlatformHooks {
    @Volatile
    var appContext: Context? = null
    @Volatile
    var apkPickerLauncher: ((callback: (LocalApkItem?) -> Unit) -> Unit)? = null
    @Volatile
    var apkInstallerLauncher: ((apkFilePath: String, onAsyncResult: ((UpdateInstallResult) -> Unit)?) -> UpdateInstallResult)? = null
    @Volatile
    var yidunCaptchaLauncher: ((captchaId: String, callback: (Result<String>) -> Unit) -> (() -> Unit))? = null
    @Volatile
    var hapticViewRef: WeakReference<View>? = null
}

actual object PlatformBridge {
    private const val PREFS_NAME = "tcast_deck_prefs"
    private const val SETTINGS_PREFS_NAME = "tcast_deck_settings"
    private const val CLOUD_PREFS_NAME = "tcast_deck_cloud_account"
    private const val KEY_IP = "remembered_ip"
    private const val KEY_NAME = "remembered_name"
    private const val KEY_MAC = "remembered_mac"
    private const val KEY_ALT_MAC = "remembered_alt_mac"
    private const val KEY_FUNC = "remembered_func"
    private const val KEY_MANUAL = "remembered_manual"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_AUTO_SCAN = "auto_scan_on_launch"
    private const val KEY_AUTO_RECONNECT = "auto_reconnect_remembered"
    private const val KEY_HAPTIC_FEEDBACK = "haptic_feedback_enabled"
    private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates_on_launch"
    private const val KEY_IGNORED_UPDATE_VERSION = "ignored_update_version"
    private const val KEY_CUSTOM_DEVICE_NAME = "custom_device_name"
    private const val KEY_CLIENT_DEVICE_ID = "client_device_id"
    private const val KEY_CLOUD_ACCOUNT_ID = "cloud_account_id"
    private const val KEY_CLOUD_TOKEN = "cloud_token"
    private const val KEY_CLOUD_REFRESH_TOKEN = "cloud_refresh_token"
    private const val KEY_CLOUD_PHONE = "cloud_phone"
    private const val KEY_CLOUD_NICKNAME = "cloud_nickname"
    private const val KEY_CLOUD_AVATAR = "cloud_avatar"
    private const val KEY_CLOUD_LOGIN_TIME = "cloud_login_time"

    actual val isDesktop: Boolean = false

    actual fun getDeviceName(): String {
        val model = Build.MODEL.orEmpty().trim()
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        return when {
            model.isEmpty() -> "Android Phone"
            manufacturer.isNotEmpty() && !model.startsWith(manufacturer, ignoreCase = true) -> "$manufacturer $model"
            else -> model
        }
    }

    actual fun getSystemVersionString(): String {
        val rel = Build.VERSION.RELEASE.orEmpty().trim()
        return if (rel.isNotEmpty()) "Android $rel" else "Android"
    }

    actual fun currentTimeMillis(): Long = System.currentTimeMillis()

    actual fun formatClockTime(millis: Long): String = JvmTcastCore.formatClockTime(millis)

    actual fun getLanNetworkInfo(): NetworkInfo {
        val ctx = AndroidPlatformHooks.appContext
        if (ctx != null) {
            val wifiInfo = runCatching {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return@runCatching null
                val networks = listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()
                for (net in networks.distinct()) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    ) continue
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    ) continue
                    val lp = cm.getLinkProperties(net) ?: continue
                    for (linkAddr in lp.linkAddresses) {
                        val addr = linkAddr.address
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            val bcast = computeBroadcast(addr.address, linkAddr.prefixLength)
                            return@runCatching NetworkInfo(localIp = ip, broadcastIp = bcast)
                        }
                    }
                }
                null
            }.getOrNull()
            if (wifiInfo != null) return wifiInfo
        }
        return JvmTcastCore.getLanNetworkInfo()
    }

    private fun computeBroadcast(ipBytes: ByteArray, prefixLen: Int): String {
        if (prefixLen >= 31) return "255.255.255.255"
        val mask = if (prefixLen <= 0) 0 else (-1 shl (32 - prefixLen.coerceAtMost(32)))
        val ipInt = ((ipBytes[0].toInt() and 0xFF) shl 24) or
            ((ipBytes[1].toInt() and 0xFF) shl 16) or
            ((ipBytes[2].toInt() and 0xFF) shl 8) or
            (ipBytes[3].toInt() and 0xFF)
        val bcastInt = ipInt or mask.inv()
        val out = byteArrayOf(
            ((bcastInt ushr 24) and 0xFF).toByte(),
            ((bcastInt ushr 16) and 0xFF).toByte(),
            ((bcastInt ushr 8) and 0xFF).toByte(),
            (bcastInt and 0xFF).toByte()
        )
        return runCatching { InetAddress.getByAddress(out).hostAddress }.getOrNull() ?: "255.255.255.255"
    }

    actual fun legacyAesEncrypt(input: ByteArray): ByteArray? = JvmTcastCore.legacyAesEncrypt(input)

    actual fun legacyAesDecrypt(input: ByteArray): ByteArray? = JvmTcastCore.legacyAesDecrypt(input)

    actual fun startUdpDiscovery(
        networkInfo: NetworkInfo,
        onDeviceFound: (TcastDevice) -> Unit,
        onDeviceOffline: (String) -> Unit,
        onLog: (String) -> Unit,
        onStopped: (() -> Unit)?
    ): DiscoverySession {
        val multicastLock = runCatching {
            val wm = AndroidPlatformHooks.appContext?.applicationContext
                ?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.createMulticastLock("TcastDeckDiscovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val releaseLock: () -> Unit = {
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            }
        }

        return try {
            JvmTcastCore.startUdpDiscovery(
                networkInfo = networkInfo,
                onDeviceFound = onDeviceFound,
                onDeviceOffline = onDeviceOffline,
                onLog = onLog,
                onStopCallback = {
                    releaseLock()
                    onStopped?.invoke()
                },
                networkInfoProvider = { getLanNetworkInfo() }
            )
        } catch (t: Throwable) {
            releaseLock()
            throw t
        }
    }

    actual suspend fun connectTcp(
        ip: String,
        port: Int,
        onMessage: (String) -> Unit,
        onDisconnected: (String) -> Unit,
        onLog: (String) -> Unit,
        connectTimeoutMs: Int
    ): Result<TcpSession> = JvmTcastCore.connectTcp(ip, port, onMessage, onDisconnected, onLog, connectTimeoutMs)

    actual fun createApkHttpServer(): ApkHttpServer = KtorApkHttpServer()

    actual fun pickLocalApk(onSelected: (LocalApkItem?) -> Unit) {
        val launcher = AndroidPlatformHooks.apkPickerLauncher
        if (launcher != null) {
            launcher(onSelected)
        } else {
            onSelected(null)
        }
    }

    actual fun loadRememberedDevice(): TcastDevice? {
        val ctx = AndroidPlatformHooks.appContext ?: return null
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ip = prefs.getString(KEY_IP, null)?.trim().orEmpty()
        if (ip.isEmpty()) return null
        return TcastDevice(
            ip = ip,
            name = prefs.getString(KEY_NAME, null)?.ifBlank { "TCL TV ($ip)" } ?: "TCL TV ($ip)",
            mac = prefs.getString(KEY_MAC, null).orEmpty(),
            altMac = prefs.getString(KEY_ALT_MAC, null).orEmpty(),
            functionCode = prefs.getString(KEY_FUNC, null).orEmpty(),
            isManual = prefs.getBoolean(KEY_MANUAL, false)
        )
    }

    actual fun saveRememberedDevice(device: TcastDevice) {
        val ctx = AndroidPlatformHooks.appContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_IP, device.ip)
            .putString(KEY_NAME, device.name)
            .putString(KEY_MAC, device.mac)
            .putString(KEY_ALT_MAC, device.altMac)
            .putString(KEY_FUNC, device.functionCode)
            .putBoolean(KEY_MANUAL, device.isManual)
            .apply()
    }

    actual fun clearRememberedDevice() {
        val ctx = AndroidPlatformHooks.appContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    actual fun loadAppSettings(): AppSettings {
        val ctx = AndroidPlatformHooks.appContext ?: return AppSettings()
        val prefs = ctx.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
        val themeName = prefs.getString(KEY_THEME_MODE, ThemeMode.System.name).orEmpty()
        val themeMode = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.System
        return AppSettings(
            themeMode = themeMode,
            autoScanOnLaunch = prefs.getBoolean(KEY_AUTO_SCAN, true),
            autoReconnectRemembered = prefs.getBoolean(KEY_AUTO_RECONNECT, true),
            hapticFeedbackEnabled = prefs.getBoolean(KEY_HAPTIC_FEEDBACK, true),
            autoCheckUpdatesOnLaunch = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true),
            ignoredUpdateVersion = prefs.getString(KEY_IGNORED_UPDATE_VERSION, "").orEmpty(),
            customDeviceName = prefs.getString(KEY_CUSTOM_DEVICE_NAME, "").orEmpty()
        )
    }

    actual fun saveAppSettings(settings: AppSettings) {
        val ctx = AndroidPlatformHooks.appContext ?: return
        ctx.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, settings.themeMode.name)
            .putBoolean(KEY_AUTO_SCAN, settings.autoScanOnLaunch)
            .putBoolean(KEY_AUTO_RECONNECT, settings.autoReconnectRemembered)
            .putBoolean(KEY_HAPTIC_FEEDBACK, settings.hapticFeedbackEnabled)
            .putBoolean(KEY_AUTO_CHECK_UPDATES, settings.autoCheckUpdatesOnLaunch)
            .putString(KEY_IGNORED_UPDATE_VERSION, settings.ignoredUpdateVersion)
            .putString(KEY_CUSTOM_DEVICE_NAME, settings.customDeviceName)
            .apply()
    }

    @Volatile
    private var cachedVibrator: Vibrator? = null
    @Volatile
    private var vibratorResolved: Boolean = false
    @Volatile
    private var deviceHasVibrator: Boolean = false

    actual fun performHaptic(kind: HapticKind) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            val view = AndroidPlatformHooks.hapticViewRef?.get()
            if (view != null && view.isAttachedToWindow) {
                val constant = when (kind) {
                    HapticKind.Light -> HapticFeedbackConstants.CLOCK_TICK
                    HapticKind.Click -> HapticFeedbackConstants.VIRTUAL_KEY
                    HapticKind.Strong -> HapticFeedbackConstants.LONG_PRESS
                }
                // Respect system-wide touch haptic setting when View is attached
                view.performHapticFeedback(constant)
                return
            }
        }
        val ctx = AndroidPlatformHooks.appContext ?: return
        val systemHapticEnabled = runCatching {
            Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
        }.getOrDefault(true)
        if (!systemHapticEnabled) return

        runCatching {
            if (!vibratorResolved) {
                val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                cachedVibrator = vib
                deviceHasVibrator = vib?.hasVibrator() == true
                vibratorResolved = true
            }
            val vibrator = cachedVibrator ?: return
            if (!deviceHasVibrator) return
            val ms = when (kind) {
                HapticKind.Light -> 12L
                HapticKind.Click -> 18L
                HapticKind.Strong -> 32L
            }
            val effect = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    val effectId = when (kind) {
                        HapticKind.Light -> VibrationEffect.EFFECT_TICK
                        HapticKind.Click -> VibrationEffect.EFFECT_CLICK
                        HapticKind.Strong -> VibrationEffect.EFFECT_HEAVY_CLICK
                    }
                    val predefinedSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        vibrator.areAllEffectsSupported(effectId) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES
                    } else {
                        true
                    }
                    if (predefinedSupported) {
                        VibrationEffect.createPredefined(effectId)
                    } else {
                        VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
                    }
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                    VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
                else -> null
            }
            if (effect != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            } else if (effect != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(ms)
            }
        }
    }

    @Volatile
    private var cachedIrManager: ConsumerIrManager? = null
    @Volatile
    private var irResolved: Boolean = false
    @Volatile
    private var deviceHasIrEmitter: Boolean = false

    private fun resolveIrManager(): ConsumerIrManager? {
        if (!irResolved) {
            val ctx = AndroidPlatformHooks.appContext ?: return null
            val mgr = runCatching {
                ctx.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
            }.getOrNull()
            cachedIrManager = mgr
            deviceHasIrEmitter = runCatching { mgr?.hasIrEmitter() == true }.getOrDefault(false)
            irResolved = true
        }
        return cachedIrManager
    }

    actual val hasIrEmitter: Boolean
        get() {
            resolveIrManager()
            return deviceHasIrEmitter
        }

    actual fun sendIrKey(key: RemoteKey): Boolean {
        val code = when (key) {
            RemoteKey.Power -> 213
            RemoteKey.Home -> 247
            RemoteKey.Back -> 249
            RemoteKey.VolumeUp -> 208
            RemoteKey.VolumeDown -> 209
            RemoteKey.Left -> 169
            RemoteKey.Right -> 168
            RemoteKey.Down -> 167
            RemoteKey.Up -> 166
            RemoteKey.Ok -> 11
            RemoteKey.Menu -> 98
        }
        return transmitTclRcaIr(code)
    }

    actual fun sendIrShortcut(shortcut: QuickShortcut): Boolean {
        val code = when (shortcut) {
            QuickShortcut.SignalSource -> 92
            QuickShortcut.SystemSettings -> 48
            else -> return false
        }
        return transmitTclRcaIr(code)
    }

    /**
     * Exact match with official PlatformIRManager + RcaPattern:
     * 38kHz carrier, TCL userCode = 0, RCA pulse encoding.
     */
    private fun transmitTclRcaIr(keyCode: Int): Boolean {
        val mgr = resolveIrManager() ?: return false
        if (!deviceHasIrEmitter) return false
        val pattern = buildTclRcaPattern(userCode = 0, keyCode = keyCode)
        return runCatching {
            mgr.transmit(38_000, pattern)
            true
        }.getOrDefault(false)
    }

    private fun buildTclRcaPattern(userCode: Int, keyCode: Int): IntArray {
        val userBin = toFixedFourthBinary(userCode)
        val userInvBin = toFixedFourthBinary(userCode.inv())
        val keyBin = toFixedEightBinary(keyCode)
        val keyInvBin = toFixedEightBinary(keyCode.inv())

        val pulses = ArrayList<Int>(52)
        pulses.add(4000)
        pulses.add(4000)
        fun appendBits(bits: String) {
            for (ch in bits) {
                pulses.add(500)
                pulses.add(if (ch == '0') 1000 else 2000)
            }
        }
        appendBits(userInvBin)
        appendBits(keyInvBin)
        appendBits(userBin)
        appendBits(keyBin)
        pulses.add(8000)
        pulses.add(500)
        return pulses.toIntArray()
    }

    private fun toFixedFourthBinary(num: Int): String {
        val bin = Integer.toBinaryString(num)
        return if (bin.length >= 4) bin.substring(0, 4) else bin.padStart(4, '0')
    }

    private fun toFixedEightBinary(num: Int): String {
        val bin = Integer.toBinaryString(num)
        return if (bin.length >= 8) bin.substring(bin.length - 8) else bin.padStart(8, '0')
    }

    actual suspend fun sendWakeOnLan(
        macAddress: String,
        targetIp: String?,
        broadcastIp: String?
    ): Result<Unit> = JvmTcastCore.sendWakeOnLan(macAddress, targetIp, broadcastIp)

    actual fun openUrl(url: String): Boolean {
        val ctx = AndroidPlatformHooks.appContext ?: return false
        val parsedUri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = parsedUri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || parsedUri.host.isNullOrBlank()) {
            return false
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(parsedUri.toASCIIString())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    actual suspend fun fetchLatestGitHubRelease(
        repoSlug: String,
        currentVersion: String
    ): Result<GitHubReleaseInfo?> = JvmTcastCore.fetchLatestGitHubRelease(
        repoSlug = repoSlug,
        currentVersion = currentVersion,
        isAndroid = true
    )

    actual val supportsInAppUpdate: Boolean = true

    actual suspend fun downloadAppUpdate(
        downloadUrl: String,
        fileName: String,
        expectedSizeBytes: Long,
        sha256Url: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit
    ): Result<String> {
        val ctx = AndroidPlatformHooks.appContext
            ?: return Result.failure(IllegalStateException("应用上下文未就绪，无法下载更新"))
        return JvmTcastCore.downloadApkUpdate(
            targetDir = File(ctx.cacheDir, "app_updates"),
            downloadUrl = downloadUrl,
            fileName = fileName,
            expectedSizeBytes = expectedSizeBytes,
            sha256Url = sha256Url,
            currentVersion = AppBuildInfo.VERSION_NAME,
            onProgress = onProgress,
            onVerifying = onVerifying
        )
    }

    actual fun installAppUpdate(
        apkFilePath: String,
        onAsyncResult: ((UpdateInstallResult) -> Unit)?
    ): UpdateInstallResult {
        val installer = AndroidPlatformHooks.apkInstallerLauncher
            ?: return UpdateInstallResult.Failed("当前界面未就绪，无法调起系统安装器")
        return installer(apkFilePath, onAsyncResult)
    }

    actual fun getClientDeviceId(): String {
        val ctx = AndroidPlatformHooks.appContext
        if (ctx != null) {
            val androidId = runCatching {
                Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull().orEmpty().trim()
            if (androidId.isNotEmpty() && androidId != "9774d56d682e549c") {
                return androidId
            }
            val prefs = ctx.getSharedPreferences(CLOUD_PREFS_NAME, Context.MODE_PRIVATE)
            val saved = prefs.getString(KEY_CLIENT_DEVICE_ID, null).orEmpty().trim()
            if (saved.isNotEmpty()) return saved
            val generated = UUID.randomUUID().toString().replace("-", "")
            prefs.edit().putString(KEY_CLIENT_DEVICE_ID, generated).apply()
            return generated
        }
        return UUID.randomUUID().toString().replace("-", "")
    }

    actual fun loadCloudSession(): TclAccountSession? {
        val ctx = AndroidPlatformHooks.appContext ?: return null
        val prefs = ctx.getSharedPreferences(CLOUD_PREFS_NAME, Context.MODE_PRIVATE)
        val accountId = prefs.getString(KEY_CLOUD_ACCOUNT_ID, null).orEmpty().trim()
        val token = prefs.getString(KEY_CLOUD_TOKEN, null).orEmpty().trim()
        if (accountId.isEmpty() || token.isEmpty()) return null
        return TclAccountSession(
            accountId = accountId,
            token = token,
            refreshToken = prefs.getString(KEY_CLOUD_REFRESH_TOKEN, "").orEmpty(),
            phone = prefs.getString(KEY_CLOUD_PHONE, "").orEmpty(),
            nickname = prefs.getString(KEY_CLOUD_NICKNAME, "").orEmpty(),
            avatar = prefs.getString(KEY_CLOUD_AVATAR, "").orEmpty(),
            loginTimeMs = prefs.getLong(KEY_CLOUD_LOGIN_TIME, 0L)
        )
    }

    actual fun saveCloudSession(session: TclAccountSession) {
        val ctx = AndroidPlatformHooks.appContext ?: return
        ctx.getSharedPreferences(CLOUD_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CLOUD_ACCOUNT_ID, session.accountId)
            .putString(KEY_CLOUD_TOKEN, session.token)
            .putString(KEY_CLOUD_REFRESH_TOKEN, session.refreshToken)
            .putString(KEY_CLOUD_PHONE, session.phone)
            .putString(KEY_CLOUD_NICKNAME, session.nickname)
            .putString(KEY_CLOUD_AVATAR, session.avatar)
            .putLong(KEY_CLOUD_LOGIN_TIME, session.loginTimeMs)
            .apply()
    }

    actual fun clearCloudSession() {
        val ctx = AndroidPlatformHooks.appContext ?: return
        ctx.getSharedPreferences(CLOUD_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_CLOUD_ACCOUNT_ID)
            .remove(KEY_CLOUD_TOKEN)
            .remove(KEY_CLOUD_REFRESH_TOKEN)
            .remove(KEY_CLOUD_PHONE)
            .remove(KEY_CLOUD_NICKNAME)
            .remove(KEY_CLOUD_AVATAR)
            .remove(KEY_CLOUD_LOGIN_TIME)
            .apply()
    }

    actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? {
        return runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    private fun deviceModelName(): String = Build.MODEL.orEmpty().ifBlank { "Android" }

    actual suspend fun requestYiDunCaptcha(captchaId: String): Result<String> {
        val launcher = AndroidPlatformHooks.yidunCaptchaLauncher
            ?: return Result.failure(IllegalStateException("当前界面未就绪，无法弹出易盾验证"))
        return withTimeoutOrNull(180_000L) {
            suspendCancellableCoroutine { cont ->
                val completed = AtomicBoolean(false)
                val cancelHandle = launcher(captchaId) { result ->
                    if (completed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(result)
                    }
                }
                cont.invokeOnCancellation {
                    if (completed.compareAndSet(false, true)) {
                        cancelHandle()
                    }
                }
            }
        } ?: Result.failure(IllegalStateException("易盾人机验证超时，请重新点击获取验证码"))
    }

    actual suspend fun cloudSendSmsVerifyCode(phone: String, validate: String): Result<Unit> =
        TclCloudApiClient.sendSmsVerifyCode(phone, validate, getClientDeviceId())

    actual suspend fun cloudLoginWithSmsCode(phone: String, code: String): Result<TclAccountSession> =
        TclCloudApiClient.loginWithSmsCode(phone, code, getClientDeviceId())

    actual suspend fun cloudLoginWithPassword(phone: String, password: String): Result<TclAccountSession> =
        TclCloudApiClient.loginWithPassword(phone, password, getClientDeviceId())

    actual suspend fun cloudRefreshToken(session: TclAccountSession): Result<TclAccountSession> =
        TclCloudApiClient.refreshToken(session, getClientDeviceId())

    actual suspend fun cloudFetchUserInfo(session: TclAccountSession): Result<TclAccountSession> =
        TclCloudApiClient.fetchUserInfo(session, getClientDeviceId())

    actual suspend fun cloudLogout(session: TclAccountSession): Result<Unit> =
        TclCloudApiClient.logout(session, getClientDeviceId())

    actual suspend fun cloudReportEquipment(session: TclAccountSession): Result<Unit> =
        TclCloudApiClient.reportEquipment(session, getClientDeviceId(), deviceModelName(), getSystemVersionString())

    actual suspend fun cloudGetFamilyInfo(session: TclAccountSession, familyId: String?): Result<CloudFamilyInfo> =
        TclCloudApiClient.getFamilyInfo(session, getClientDeviceId(), deviceModelName(), familyId)

    actual suspend fun cloudBindTvDevice(
        session: TclAccountSession,
        familyId: String,
        tvDeviceId: String
    ): Result<CloudFamilyInfo> =
        TclCloudApiClient.bindTvDevice(session, getClientDeviceId(), deviceModelName(), familyId, tvDeviceId)

    actual suspend fun cloudRemoveTvDevice(
        session: TclAccountSession,
        familyId: String,
        tvDeviceId: String
    ): Result<Unit> =
        TclCloudApiClient.removeTvDevice(session, getClientDeviceId(), deviceModelName(), familyId, tvDeviceId)

    actual suspend fun cloudAcceptFamilyInvite(session: TclAccountSession, inviteCode: String): Result<Unit> =
        TclCloudApiClient.acceptFamilyInvite(session, getClientDeviceId(), deviceModelName(), inviteCode)

    actual suspend fun cloudCreateFamilyInvite(session: TclAccountSession, familyId: String): Result<CloudInviteCode> =
        TclCloudApiClient.createFamilyInvite(session, getClientDeviceId(), deviceModelName(), familyId)

    actual suspend fun cloudUpdateFamilyName(
        session: TclAccountSession,
        familyId: String,
        newName: String
    ): Result<CloudFamilyInfo> =
        TclCloudApiClient.updateFamilyName(session, getClientDeviceId(), deviceModelName(), familyId, newName)

    actual suspend fun cloudRemotePowerOff(session: TclAccountSession, tvDeviceId: String): Result<Unit> =
        TclCloudApiClient.remotePowerOff(session, getClientDeviceId(), deviceModelName(), tvDeviceId)

    actual suspend fun cloudTriggerRemoteSnapshot(session: TclAccountSession, tvDeviceId: String): Result<Unit> =
        TclCloudApiClient.triggerRemoteSnapshot(session, getClientDeviceId(), deviceModelName(), tvDeviceId)

    actual suspend fun cloudPollRemoteSnapshotUrl(session: TclAccountSession, tvDeviceId: String): Result<String?> =
        TclCloudApiClient.pollRemoteSnapshotUrl(session, getClientDeviceId(), deviceModelName(), tvDeviceId)

    actual suspend fun cloudDownloadBytes(url: String, followRedirects: Boolean): Result<ByteArray> =
        TclCloudApiClient.downloadBytes(url, followRedirects)

    actual suspend fun cloudRemotePlayUrl(
        session: TclAccountSession,
        tvDeviceId: String,
        videoUrl: String
    ): Result<Unit> =
        TclCloudApiClient.remotePlayUrl(session, getClientDeviceId(), deviceModelName(), tvDeviceId, videoUrl)
}
