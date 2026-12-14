package com.tcast.cmp.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.tcast.cmp.protocol.AppSettings
import com.tcast.cmp.protocol.CloudFamilyInfo
import com.tcast.cmp.protocol.CloudInviteCode
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.HapticKind
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastDevice
import com.tcast.cmp.protocol.TclAccountSession
import com.tcast.cmp.protocol.ThemeMode
import org.jetbrains.skia.Image as SkiaImage
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Locale
import java.util.Properties
import java.util.UUID
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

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

    private val cloudAccountFile: File by lazy {
        File(configDir, "cloud_account.properties")
    }

    private val cloudPropsLock = Any()

    actual fun getDeviceName(): String {
        return runCatching {
            InetAddress.getLocalHost().hostName?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "TcastDeck Desktop"
    }

    actual fun getSystemVersionString(): String {
        val os = System.getProperty("os.name").orEmpty().trim()
        val ver = System.getProperty("os.version").orEmpty().trim()
        return "$os $ver".trim().ifBlank { "Desktop" }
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
                    thread(name = "TcastApkInspect", isDaemon = true) {
                        val item = if (JvmTcastCore.isValidApkFile(chosen)) {
                            JvmTcastCore.buildLocalApkItem(chosen)
                        } else {
                            null
                        }
                        onSelected(item)
                    }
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
                hapticFeedbackEnabled = props.getProperty("hapticFeedbackEnabled", "true") != "false",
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
                setProperty("hapticFeedbackEnabled", settings.hapticFeedbackEnabled.toString())
                setProperty("customDeviceName", settings.customDeviceName)
            }
            settingsFile.outputStream().use { props.store(it, "TcastDeck settings") }
        }
    }

    actual fun performHaptic(kind: HapticKind) {
        // Desktop platforms do not expose standard tactile vibration motors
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

    private fun loadCloudProps(): Properties {
        val props = Properties()
        if (cloudAccountFile.exists()) {
            runCatching { cloudAccountFile.inputStream().use { props.load(it) } }
        }
        return props
    }

    private fun storeCloudProps(props: Properties) {
        runCatching {
            val tmpFile = File(configDir, "cloud_account.properties.tmp")
            tmpFile.outputStream().use { props.store(it, "TcastDeck TCL Cloud Account") }
            runCatching {
                Files.setPosixFilePermissions(
                    tmpFile.toPath(),
                    PosixFilePermissions.fromString("rw-------")
                )
            }
            Files.move(
                tmpFile.toPath(),
                cloudAccountFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        }.onFailure {
            runCatching {
                cloudAccountFile.outputStream().use { props.store(it, "TcastDeck TCL Cloud Account") }
                Files.setPosixFilePermissions(
                    cloudAccountFile.toPath(),
                    PosixFilePermissions.fromString("rw-------")
                )
            }
        }
    }

    actual fun getClientDeviceId(): String = synchronized(cloudPropsLock) {
        val props = loadCloudProps()
        val existing = props.getProperty("clientDeviceId").orEmpty().trim()
        if (existing.isNotEmpty()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "")
        props.setProperty("clientDeviceId", generated)
        storeCloudProps(props)
        generated
    }

    actual fun loadCloudSession(): TclAccountSession? = synchronized(cloudPropsLock) {
        val props = loadCloudProps()
        val accountId = props.getProperty("accountId").orEmpty().trim()
        val token = props.getProperty("token").orEmpty().trim()
        if (accountId.isEmpty() || token.isEmpty()) return null
        TclAccountSession(
            accountId = accountId,
            token = token,
            refreshToken = props.getProperty("refreshToken").orEmpty(),
            phone = props.getProperty("phone").orEmpty(),
            nickname = props.getProperty("nickname").orEmpty(),
            avatar = props.getProperty("avatar").orEmpty(),
            loginTimeMs = props.getProperty("loginTimeMs")?.toLongOrNull() ?: 0L
        )
    }

    actual fun saveCloudSession(session: TclAccountSession) = synchronized(cloudPropsLock) {
        val props = loadCloudProps().apply {
            setProperty("accountId", session.accountId)
            setProperty("token", session.token)
            setProperty("refreshToken", session.refreshToken)
            setProperty("phone", session.phone)
            setProperty("nickname", session.nickname)
            setProperty("avatar", session.avatar)
            setProperty("loginTimeMs", session.loginTimeMs.toString())
        }
        storeCloudProps(props)
    }

    actual fun clearCloudSession() = synchronized(cloudPropsLock) {
        val props = loadCloudProps().apply {
            remove("accountId")
            remove("token")
            remove("refreshToken")
            remove("phone")
            remove("nickname")
            remove("avatar")
            remove("loginTimeMs")
        }
        storeCloudProps(props)
    }

    actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? {
        return runCatching {
            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
        }.getOrNull()
    }

    actual suspend fun cloudLoginWithPassword(phone: String, password: String): Result<TclAccountSession> =
        TclCloudApiClient.loginWithPassword(phone, password, getClientDeviceId())

    actual suspend fun cloudRefreshToken(session: TclAccountSession): Result<TclAccountSession> =
        TclCloudApiClient.refreshToken(session, getClientDeviceId())

    actual suspend fun cloudFetchUserInfo(session: TclAccountSession): Result<TclAccountSession> =
        TclCloudApiClient.fetchUserInfo(session, getClientDeviceId())

    actual suspend fun cloudLogout(session: TclAccountSession): Result<Unit> =
        TclCloudApiClient.logout(session, getClientDeviceId())

    actual suspend fun cloudReportEquipment(session: TclAccountSession): Result<Unit> =
        TclCloudApiClient.reportEquipment(session, getClientDeviceId(), getDeviceName(), getSystemVersionString())

    actual suspend fun cloudGetFamilyInfo(session: TclAccountSession, familyId: String?): Result<CloudFamilyInfo> =
        TclCloudApiClient.getFamilyInfo(session, getClientDeviceId(), getDeviceName(), familyId)

    actual suspend fun cloudBindTvDevice(
        session: TclAccountSession,
        familyId: String,
        tvDeviceId: String
    ): Result<CloudFamilyInfo> =
        TclCloudApiClient.bindTvDevice(session, getClientDeviceId(), getDeviceName(), familyId, tvDeviceId)

    actual suspend fun cloudRemoveTvDevice(
        session: TclAccountSession,
        familyId: String,
        tvDeviceId: String
    ): Result<Unit> =
        TclCloudApiClient.removeTvDevice(session, getClientDeviceId(), getDeviceName(), familyId, tvDeviceId)

    actual suspend fun cloudAcceptFamilyInvite(session: TclAccountSession, inviteCode: String): Result<Unit> =
        TclCloudApiClient.acceptFamilyInvite(session, getClientDeviceId(), getDeviceName(), inviteCode)

    actual suspend fun cloudCreateFamilyInvite(session: TclAccountSession, familyId: String): Result<CloudInviteCode> =
        TclCloudApiClient.createFamilyInvite(session, getClientDeviceId(), getDeviceName(), familyId)

    actual suspend fun cloudUpdateFamilyName(
        session: TclAccountSession,
        familyId: String,
        newName: String
    ): Result<CloudFamilyInfo> =
        TclCloudApiClient.updateFamilyName(session, getClientDeviceId(), getDeviceName(), familyId, newName)

    actual suspend fun cloudRemotePowerOff(session: TclAccountSession, tvDeviceId: String): Result<Unit> =
        TclCloudApiClient.remotePowerOff(session, getClientDeviceId(), getDeviceName(), tvDeviceId)

    actual suspend fun cloudTriggerRemoteSnapshot(session: TclAccountSession, tvDeviceId: String): Result<Unit> =
        TclCloudApiClient.triggerRemoteSnapshot(session, getClientDeviceId(), getDeviceName(), tvDeviceId)

    actual suspend fun cloudPollRemoteSnapshotUrl(session: TclAccountSession, tvDeviceId: String): Result<String?> =
        TclCloudApiClient.pollRemoteSnapshotUrl(session, getClientDeviceId(), getDeviceName(), tvDeviceId)

    actual suspend fun cloudDownloadBytes(url: String): Result<ByteArray> =
        TclCloudApiClient.downloadBytes(url)

    actual suspend fun cloudRemotePlayUrl(
        session: TclAccountSession,
        tvDeviceId: String,
        videoUrl: String
    ): Result<Unit> =
        TclCloudApiClient.remotePlayUrl(session, getClientDeviceId(), getDeviceName(), tvDeviceId, videoUrl)
}
