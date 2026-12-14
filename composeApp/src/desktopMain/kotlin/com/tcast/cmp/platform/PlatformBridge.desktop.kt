package com.tcast.cmp.platform

import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastDevice
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.InetAddress
import java.util.Properties
import javax.swing.SwingUtilities

actual object PlatformBridge {
    actual val isDesktop: Boolean = true

    private val storeFile: File by lazy {
        val dir = File(System.getProperty("user.home"), ".tcastdeck").apply { mkdirs() }
        File(dir, "remembered_device.properties")
    }

    actual fun getDeviceName(): String {
        return runCatching {
            InetAddress.getLocalHost().hostName?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "TcastDeck Desktop"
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
        SwingUtilities.invokeLater {
            val dialog = FileDialog(null as Frame?, "选择要推送到电视的 APK 文件", FileDialog.LOAD)
            dialog.setFilenameFilter { _, name -> name.endsWith(".apk", ignoreCase = true) }
            dialog.isVisible = true
            val dir = dialog.directory
            val file = dialog.file
            if (dir != null && file != null) {
                val chosen = File(dir, file)
                if (chosen.exists() && chosen.isFile) {
                    onSelected(JvmTcastCore.buildLocalApkItem(chosen))
                    return@invokeLater
                }
            }
            onSelected(null)
        }
    }

    actual fun loadRememberedDevice(): TcastDevice? {
        return runCatching {
            if (!storeFile.exists()) return null
            val props = Properties()
            storeFile.inputStream().use { props.load(it) }
            val ip = props.getProperty("ip").orEmpty().trim()
            if (ip.isEmpty()) return null
            TcastDevice(
                ip = ip,
                name = props.getProperty("name").orEmpty().ifBlank { "TCL TV ($ip)" },
                mac = props.getProperty("mac").orEmpty(),
                functionCode = props.getProperty("functionCode").orEmpty(),
                isManual = props.getProperty("isManual") == "true"
            )
        }.getOrNull()
    }

    actual fun saveRememberedDevice(device: TcastDevice) {
        runCatching {
            val props = Properties().apply {
                setProperty("ip", device.ip)
                setProperty("name", device.name)
                setProperty("mac", device.mac)
                setProperty("functionCode", device.functionCode)
                setProperty("isManual", device.isManual.toString())
            }
            storeFile.outputStream().use { props.store(it, "TcastDeck remembered device") }
        }
    }

    actual fun clearRememberedDevice() {
        runCatching {
            if (storeFile.exists()) storeFile.delete()
        }
    }
}
