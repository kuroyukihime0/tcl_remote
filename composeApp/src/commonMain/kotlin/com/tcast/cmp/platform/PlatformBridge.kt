package com.tcast.cmp.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.tcast.cmp.protocol.AppSettings
import com.tcast.cmp.protocol.CloudFamilyInfo
import com.tcast.cmp.protocol.CloudInviteCode
import com.tcast.cmp.protocol.CryptoMode
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.HapticKind
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.QuickShortcut
import com.tcast.cmp.protocol.RemoteKey
import com.tcast.cmp.protocol.TcastDevice
import com.tcast.cmp.protocol.TclAccountSession
import com.tcast.cmp.protocol.UpdateInstallResult

data class NetworkInfo(
    val localIp: String?,
    val broadcastIp: String?
)

interface DiscoverySession {
    fun stop()
}

interface TcpSession {
    fun setCryptoMode(mode: CryptoMode)
    suspend fun sendCommand(rawCommand: String, encrypt: Boolean): Result<Unit>
    fun close()
}

interface ApkHttpServer {
    val isRunning: Boolean
    val port: Int
    suspend fun start(localIp: String): Int
    fun registerApk(md5: String, filePath: String, fileName: String): String
    fun unregisterApk(md5: String)
    fun stop()
}

expect object PlatformBridge {
    val isDesktop: Boolean
    fun getDeviceName(): String
    fun getSystemVersionString(): String
    fun currentTimeMillis(): Long
    fun formatClockTime(millis: Long): String
    fun getLanNetworkInfo(): NetworkInfo
    fun legacyAesEncrypt(input: ByteArray): ByteArray?
    fun legacyAesDecrypt(input: ByteArray): ByteArray?
    fun startUdpDiscovery(
        networkInfo: NetworkInfo,
        onDeviceFound: (TcastDevice) -> Unit,
        onDeviceOffline: (String) -> Unit,
        onLog: (String) -> Unit,
        onStopped: (() -> Unit)? = null
    ): DiscoverySession
    suspend fun connectTcp(
        ip: String,
        port: Int,
        onMessage: (String) -> Unit,
        onDisconnected: (String) -> Unit,
        onLog: (String) -> Unit,
        connectTimeoutMs: Int = 5000
    ): Result<TcpSession>
    fun createApkHttpServer(): ApkHttpServer
    fun pickLocalApk(onSelected: (LocalApkItem?) -> Unit)
    fun loadRememberedDevice(): TcastDevice?
    fun saveRememberedDevice(device: TcastDevice)
    fun clearRememberedDevice()
    fun loadAppSettings(): AppSettings
    fun saveAppSettings(settings: AppSettings)
    fun performHaptic(kind: HapticKind = HapticKind.Click)
    val hasIrEmitter: Boolean
    fun sendIrKey(key: RemoteKey): Boolean
    fun sendIrShortcut(shortcut: QuickShortcut): Boolean
    suspend fun sendWakeOnLan(
        macAddress: String,
        targetIp: String? = null,
        broadcastIp: String? = null
    ): Result<Unit>
    fun openUrl(url: String): Boolean
    suspend fun fetchLatestGitHubRelease(repoSlug: String, currentVersion: String): Result<GitHubReleaseInfo?>
    val supportsInAppUpdate: Boolean
    suspend fun downloadAppUpdate(
        downloadUrl: String,
        fileName: String,
        expectedSizeBytes: Long = 0L,
        sha256Url: String = "",
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit = {}
    ): Result<String>
    fun installAppUpdate(
        apkFilePath: String,
        onAsyncResult: ((UpdateInstallResult) -> Unit)? = null
    ): UpdateInstallResult

    // TCL Cloud Account & WAN Remote Control
    fun getClientDeviceId(): String
    fun loadCloudSession(): TclAccountSession?
    fun saveCloudSession(session: TclAccountSession)
    fun clearCloudSession()
    fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

    suspend fun requestYiDunCaptcha(captchaId: String): Result<String>
    suspend fun cloudSendSmsVerifyCode(phone: String, validate: String): Result<Unit>
    suspend fun cloudLoginWithSmsCode(phone: String, code: String): Result<TclAccountSession>
    suspend fun cloudLoginWithPassword(phone: String, password: String): Result<TclAccountSession>
    suspend fun cloudRefreshToken(session: TclAccountSession): Result<TclAccountSession>
    suspend fun cloudFetchUserInfo(session: TclAccountSession): Result<TclAccountSession>
    suspend fun cloudLogout(session: TclAccountSession): Result<Unit>
    suspend fun cloudReportEquipment(session: TclAccountSession): Result<Unit>

    suspend fun cloudGetFamilyInfo(session: TclAccountSession, familyId: String? = null): Result<CloudFamilyInfo>
    suspend fun cloudBindTvDevice(session: TclAccountSession, familyId: String, tvDeviceId: String): Result<CloudFamilyInfo>
    suspend fun cloudRemoveTvDevice(session: TclAccountSession, familyId: String, tvDeviceId: String): Result<Unit>
    suspend fun cloudAcceptFamilyInvite(session: TclAccountSession, inviteCode: String): Result<Unit>
    suspend fun cloudCreateFamilyInvite(session: TclAccountSession, familyId: String): Result<CloudInviteCode>
    suspend fun cloudUpdateFamilyName(session: TclAccountSession, familyId: String, newName: String): Result<CloudFamilyInfo>
    suspend fun cloudRemotePowerOff(session: TclAccountSession, tvDeviceId: String): Result<Unit>
    suspend fun cloudTriggerRemoteSnapshot(session: TclAccountSession, tvDeviceId: String): Result<Unit>
    suspend fun cloudPollRemoteSnapshotUrl(session: TclAccountSession, tvDeviceId: String): Result<String?>
    suspend fun cloudDownloadBytes(url: String, followRedirects: Boolean = true): Result<ByteArray>
    suspend fun cloudRemotePlayUrl(session: TclAccountSession, tvDeviceId: String, videoUrl: String): Result<Unit>
}
