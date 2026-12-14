package com.tcast.cmp.platform

import com.tcast.cmp.protocol.AppSettings
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastDevice
import com.tcast.cmp.protocol.ThemeMode
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.util.Locale
import java.util.Properties
import javax.swing.SwingUtilities

actual object PlatformBridge {
    actual val isDesktop: Boolean = true

    private val configDir: File by lazy {
        File(System.getProperty("user.home"), ".tcastdeck").apply { mkdirs() }
    }

    private val storeFile: File by lazy {
        File(configDir, "remembered_device.properties")
    }

    private val settingsFile: File by lazy {
        File(configDir, "settings.properties")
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

    actual fun loadAppSettings(): AppSettings {
        return runCatching {
            if (!settingsFile.exists()) return AppSettings()
            val props = Properties()
            settingsFile.inputStream().use { props.load(it) }
            val themeName = props.getProperty("themeMode", ThemeMode.System.name)
            val themeMode = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.System
            AppSettings(
                themeMode = themeMode,
                autoScanOnLaunch = props.getProperty("autoScanOnLaunch", "true") != "false",
                autoReconnectRemembered = props.getProperty("autoReconnectRemembered", "true") != "false",
                customDeviceName = props.getProperty("customDeviceName", "")
            )
        }.getOrElse { AppSettings() }
    }

    actual fun saveAppSettings(settings: AppSettings) {
        runCatching {
            val props = Properties().apply {
                setProperty("themeMode", settings.themeMode.name)
                setProperty("autoScanOnLaunch", settings.autoScanOnLaunch.toString())
                setProperty("autoReconnectRemembered", settings.autoReconnectRemembered.toString())
                setProperty("customDeviceName", settings.customDeviceName)
            }
            settingsFile.outputStream().use { props.store(it, "TcastDeck settings") }
        }
    }

    actual fun openUrl(url: String): Boolean {
        return runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
                return true
            }
            val os = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
            val cmd = when {
                os.contains("mac") -> listOf("open", url)
                os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
                else -> listOf("xdg-open", url)
            }
            ProcessBuilder(cmd).start()
            true
        }.getOrDefault(false)
    }

    actual suspend fun fetchLatestGitHubRelease(
        repoSlug: String,
        currentVersion: String
    ): Result<GitHubReleaseInfo?> = JvmTcastCore.fetchLatestGitHubRelease(
        repoSlug = repoSlug,
        currentVersion = currentVersion,
        isAndroid = false
    )
}
