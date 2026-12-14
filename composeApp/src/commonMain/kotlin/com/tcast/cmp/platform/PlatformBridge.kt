package com.tcast.cmp.platform

import com.tcast.cmp.protocol.AppSettings
import com.tcast.cmp.protocol.CryptoMode
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastDevice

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
    fun start(localIp: String): Int
    fun registerApk(md5: String, filePath: String, fileName: String): String
    fun stop()
}

expect object PlatformBridge {
    val isDesktop: Boolean
    fun getDeviceName(): String
    fun currentTimeMillis(): Long
    fun formatClockTime(millis: Long): String
    fun getLanNetworkInfo(): NetworkInfo
    fun legacyAesEncrypt(input: ByteArray): ByteArray?
    fun legacyAesDecrypt(input: ByteArray): ByteArray?
    fun startUdpDiscovery(
        networkInfo: NetworkInfo,
        onDeviceFound: (TcastDevice) -> Unit,
        onDeviceOffline: (String) -> Unit,
        onLog: (String) -> Unit
    ): DiscoverySession
    suspend fun connectTcp(
        ip: String,
        port: Int,
        onMessage: (String) -> Unit,
        onDisconnected: (String) -> Unit,
        onLog: (String) -> Unit
    ): Result<TcpSession>
    fun createApkHttpServer(): ApkHttpServer
    fun pickLocalApk(onSelected: (LocalApkItem?) -> Unit)
    fun loadRememberedDevice(): TcastDevice?
    fun saveRememberedDevice(device: TcastDevice)
    fun clearRememberedDevice()
    fun loadAppSettings(): AppSettings
    fun saveAppSettings(settings: AppSettings)
    fun openUrl(url: String): Boolean
    suspend fun fetchLatestGitHubRelease(repoSlug: String, currentVersion: String): Result<GitHubReleaseInfo?>
}
