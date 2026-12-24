package com.tcast.cmp.protocol

enum class CryptoMode(val label: String) {
    Plain("明文模式"),
    LegacyAes("AES-128-CBC")
}

data class TcastDevice(
    val ip: String,
    val name: String,
    val mac: String = "",
    val altMac: String = "",
    val functionCode: String = "",
    val lastSeenMs: Long = 0L,
    val isManual: Boolean = false
) {
    fun allNormalizedMacs(): Set<String> = buildSet {
        normalizeMac(mac).takeIf { it.isNotEmpty() }?.let(::add)
        normalizeMac(altMac).takeIf { it.isNotEmpty() }?.let(::add)
    }

    companion object {
        private val INVALID_MACS = setOf("000000000000", "020000000000", "ffffffffffff")

        fun normalizeMac(raw: String): String {
            val clean = raw.trim().replace(":", "").replace("-", "").lowercase()
            if (clean.length != 12 || !clean.all { it in '0'..'9' || it in 'a'..'f' }) return ""
            return if (clean in INVALID_MACS) "" else clean
        }
    }
}

data class TvHandshakeInfo(
    val clientType: String = "",
    val appVersion: String = "",
    val softwareVersion: String = "",
    val dnum: String = "",
    val mac: String = "",
    val activeMac: String = "",
    val tvType: String = "",
    val snCode: String = "",
    val tvDeviceId: String = "",
    val raw: String = ""
) {
    val hasCloudDeviceId: Boolean
        get() = tvDeviceId.isNotBlank()
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val ip: String, val name: String) : ConnectionState
    data class Connected(
        val device: TcastDevice,
        val cryptoMode: CryptoMode,
        val handshakeInfo: String = "",
        val handshake: TvHandshakeInfo = TvHandshakeInfo()
    ) : ConnectionState
    data class Error(val message: String, val ip: String? = null) : ConnectionState
}

enum class RemoteKey(val keyCode: Int, val label: String) {
    Power(20, "电源"),
    Home(19, "主页"),
    Menu(18, "菜单"),
    Back(16, "返回"),
    Ok(15, "确认"),
    Up(11, "上"),
    Down(12, "下"),
    Left(13, "左"),
    Right(14, "右"),
    VolumeUp(21, "音量+"),
    VolumeDown(22, "音量-")
}

enum class QuickShortcut(val label: String) {
    SignalSource("信号源"),
    WifiSettings("网络设置"),
    SystemSettings("系统设置"),
    UsbMedia("U盘媒体"),
    RecentTasks("最近任务"),
    OneKeyClean("一键清理"),
    Screenshot("电视截屏"),
    BrightnessUp("亮度+"),
    BrightnessDown("亮度-")
}

data class TvAppInfo(
    val name: String,
    val packageName: String,
    val iconUrl: String = "",
    val sizeBytes: Long = 0L,
    val sizeText: String = "",
    val isSystemApp: Boolean = false
)

enum class ApkPushStatus(val label: String) {
    Idle("待推送"),
    Serving("推送中"),
    Downloading("电视下载中"),
    Installing("电视安装中"),
    Installed("已安装"),
    Failed("失败")
}

data class LocalApkItem(
    val id: String,
    val fileName: String,
    val appName: String = fileName.removeSuffix(".apk"),
    val packageName: String,
    val filePath: String,
    val sizeBytes: Long,
    val md5: String,
    val status: ApkPushStatus = ApkPushStatus.Idle,
    val progress: Int = 0,
    val localUrl: String = ""
)

enum class LogDirection {
    TX,
    RX,
    SYS,
    ERR
}

data class TerminalLogEntry(
    val id: Long,
    val timeText: String,
    val direction: LogDirection,
    val summary: String,
    val raw: String = ""
)

enum class HapticKind {
    Light,
    Click,
    Strong
}

enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("亮色模式"),
    Dark("暗黑模式")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val autoScanOnLaunch: Boolean = true,
    val autoReconnectRemembered: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,
    val autoCheckUpdatesOnLaunch: Boolean = true,
    val ignoredUpdateVersion: String = "",
    val customDeviceName: String = ""
)

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val downloadUrl: String,
    val assetName: String = "",
    val assetSizeBytes: Long = 0L,
    val sha256Url: String = ""
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String, val latest: GitHubReleaseInfo) : UpdateCheckState
    data class UpdateAvailable(val currentVersion: String, val latest: GitHubReleaseInfo) : UpdateCheckState
    data class NoReleaseYet(val currentVersion: String) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

sealed interface AppUpdateDownloadState {
    data object Idle : AppUpdateDownloadState
    data class Downloading(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateDownloadState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class Verifying(val tagName: String) : AppUpdateDownloadState
    data class ReadyToInstall(
        val tagName: String,
        val filePath: String,
        val fileSizeBytes: Long,
        val permissionHint: String? = null
    ) : AppUpdateDownloadState
    data class Failed(
        val tagName: String,
        val message: String
    ) : AppUpdateDownloadState
}

sealed interface UpdateInstallResult {
    data object Launched : UpdateInstallResult
    data object PermissionRequired : UpdateInstallResult
    data class Failed(val message: String) : UpdateInstallResult
}

data class LanSnapshotPreview(
    val imageUrl: String,
    val imageBytes: ByteArray,
    val capturedAtText: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LanSnapshotPreview) return false
        return imageUrl == other.imageUrl &&
            capturedAtText == other.capturedAtText &&
            imageBytes.contentEquals(other.imageBytes)
    }

    override fun hashCode(): Int {
        var result = imageUrl.hashCode()
        result = 31 * result + imageBytes.contentHashCode()
        result = 31 * result + capturedAtText.hashCode()
        return result
    }
}

object VersionComparator {
    /**
     * Compares semantic versions like "v1.2.1" and "1.2.1-rc1".
     * Stable release (no prerelease suffix) ranks higher than same-core prerelease.
     * Returns > 0 if latest > current, 0 if equal, < 0 if latest < current.
     */
    fun compare(latest: String, current: String): Int {
        val (lParts, lPre) = parseVersion(latest)
        val (cParts, cPre) = parseVersion(current)
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l != c) return l.compareTo(c)
        }
        if (lPre.isEmpty() && cPre.isEmpty()) return 0
        if (lPre.isEmpty()) return 1
        if (cPre.isEmpty()) return -1
        return comparePrerelease(lPre, cPre)
    }

    private fun parseVersion(version: String): Pair<List<Int>, String> {
        val clean = version.trim().removePrefix("v").removePrefix("V").substringBefore("+")
        val dashIdx = clean.indexOf('-')
        val core = if (dashIdx >= 0) clean.substring(0, dashIdx) else clean
        val pre = if (dashIdx >= 0) clean.substring(dashIdx + 1) else ""
        val parts = core.split(".").map { it.toIntOrNull() ?: 0 }
        return parts to pre
    }

    private fun comparePrerelease(a: String, b: String): Int {
        val aIds = a.split(".")
        val bIds = b.split(".")
        val maxLen = maxOf(aIds.size, bIds.size)
        for (i in 0 until maxLen) {
            val x = aIds.getOrNull(i) ?: return -1
            val y = bIds.getOrNull(i) ?: return 1
            val xi = x.toIntOrNull()
            val yi = y.toIntOrNull()
            val cmp = when {
                xi != null && yi != null -> xi.compareTo(yi)
                xi != null -> -1
                yi != null -> 1
                else -> x.compareTo(y, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }
}
