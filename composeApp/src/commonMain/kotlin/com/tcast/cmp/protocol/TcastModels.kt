package com.tcast.cmp.protocol

enum class CryptoMode(val label: String) {
    Plain("明文模式"),
    LegacyAes("AES-128-CBC")
}

data class TcastDevice(
    val ip: String,
    val name: String,
    val mac: String = "",
    val functionCode: String = "",
    val lastSeenMs: Long = 0L,
    val isManual: Boolean = false
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val ip: String, val name: String) : ConnectionState
    data class Connected(
        val device: TcastDevice,
        val cryptoMode: CryptoMode,
        val handshakeInfo: String = ""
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

enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("亮色模式"),
    Dark("暗黑模式")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val autoScanOnLaunch: Boolean = true,
    val autoReconnectRemembered: Boolean = true,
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
    val assetName: String = ""
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String, val latest: GitHubReleaseInfo) : UpdateCheckState
    data class UpdateAvailable(val currentVersion: String, val latest: GitHubReleaseInfo) : UpdateCheckState
    data class NoReleaseYet(val currentVersion: String) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

object VersionComparator {
    /**
     * Compares semantic versions like "v1.2.0" and "1.1.0-3".
     * Returns > 0 if latest > current, 0 if equal, < 0 if latest < current.
     */
    fun compare(latest: String, current: String): Int {
        val lParts = parseNumericParts(latest)
        val cParts = parseNumericParts(current)
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l != c) return l.compareTo(c)
        }
        return 0
    }

    private fun parseNumericParts(version: String): List<Int> {
        val clean = version.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        return clean.split(".").map { it.toIntOrNull() ?: 0 }
    }
}
