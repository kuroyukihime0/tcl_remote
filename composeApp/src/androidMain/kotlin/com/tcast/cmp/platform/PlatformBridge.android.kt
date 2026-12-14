package com.tcast.cmp.platform

import android.content.Context
import android.os.Build
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastDevice

object AndroidPlatformHooks {
    var appContext: Context? = null
    var apkPickerLauncher: ((callback: (LocalApkItem?) -> Unit) -> Unit)? = null
}

actual object PlatformBridge {
    private const val PREFS_NAME = "tcast_deck_prefs"
    private const val KEY_IP = "remembered_ip"
    private const val KEY_NAME = "remembered_name"
    private const val KEY_MAC = "remembered_mac"
    private const val KEY_FUNC = "remembered_func"
    private const val KEY_MANUAL = "remembered_manual"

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

    actual fun currentTimeMillis(): Long = System.currentTimeMillis()

    actual fun formatClockTime(millis: Long): String = JvmTcastCore.formatClockTime(millis)

    actual fun getLanNetworkInfo(): NetworkInfo = JvmTcastCore.getLanNetworkInfo()

    actual fun legacyAesEncrypt(input: ByteArray): ByteArray? = JvmTcastCore.legacyAesEncrypt(input)

    actual fun legacyAesDecrypt(input: ByteArray): ByteArray? = JvmTcastCore.legacyAesDecrypt(input)

    actual fun startUdpDiscovery(
        networkInfo: NetworkInfo,
        onDeviceFound: (TcastDevice) -> Unit,
        onDeviceOffline: (String) -> Unit,
        onLog: (String) -> Unit
    ): DiscoverySession = JvmTcastCore.startUdpDiscovery(networkInfo, onDeviceFound, onDeviceOffline, onLog)

    actual suspend fun connectTcp(
        ip: String,
        port: Int,
        onMessage: (String) -> Unit,
        onDisconnected: (String) -> Unit,
        onLog: (String) -> Unit
    ): Result<TcpSession> = JvmTcastCore.connectTcp(ip, port, onMessage, onDisconnected, onLog)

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
}
