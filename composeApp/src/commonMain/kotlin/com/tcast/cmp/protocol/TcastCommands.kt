package com.tcast.cmp.protocol

import kotlin.math.pow
import kotlin.math.roundToLong

object TcastCommands {
    // Byte-for-byte match with com.example.shared.tcastprotocol.remote.TcastRemoteCommandMapper
    private const val SOURCE_INTENT =
        """{"intentParamsMap":{"com.tcl.sourcemananger":{"0":{"action":"com.tcl.insrc.SHOW_WINDOW","category":null,"component":{"cls":"com.tcl.insrc.ShowWindowService","pkg":"com.tcl.sourcemananger"},"extraList":null,"flagList":null,"launchType":0}},"com.tcl.settings":{"0":{"action":"com.tcl.settings.SHOW_WINDOW","category":null,"component":{"cls":null,"pkg":"com.tcl.settings"},"extraList":[{"key":"Type","type":0,"value":"Source"},{"key":"ITEM","type":0,"value":"source_manager"},{"key":"MOTION","type":0,"value":"ENTER"}],"flagList":null,"launchType":0},"40000":{"action":"com.tcl.insrc.SHOW_WINDOW","category":null,"component":{"cls":"com.tcl.insrc.ShowWindowService","pkg":"com.tcl.settings"},"extraList":null,"flagList":null,"launchType":0}}}}"""

    private const val NETWORK_INTENT =
        """{"intentParamsMap":{"com.tcl.settings":{"0":{"action":"com.tcl.settings.SHOW_WINDOW","category":null,"component":{"cls":null,"pkg":"com.tcl.settings"},"extraList":[{"key":"Type","type":0,"value":"Settings"},{"key":"ITEM","type":0,"value":"network_wifi"},{"key":"MOTION","type":0,"value":"ENTER"}],"flagList":null,"launchType":0}}}}"""

    private const val SETTING_INTENT =
        """{"intentParamsMap":{"com.tcl.settings":{"0":{"action":"com.tcl.settings.SHOW_WINDOW","category":null,"component":{"cls":null,"pkg":"com.tcl.settings"},"extraList":[{"key":"Type","type":0,"value":"Settings"},{"key":"MOTION","type":0,"value":"ENTER"}],"flagList":null,"launchType":0}}}}"""

    private const val USB_INTENT =
        """{"intentParamsMap":{"com.tcl.ui_mediaCenter":{"0":{"action":"android.app.action.MAIN","category":"android.app.category.LAUNCHER","component":{"cls":"com.tcl.ui_mediaCenter.main.MainActivity","pkg":"com.tcl.ui_mediaCenter"},"extraList":null,"flagList":null,"launchType":1}}}}"""

    private const val RECENT_INTENT =
        """{"intentParamsMap":{"com.tcl.cyberui":{"0":{"action":"com.tcl.cyberui.RECENTS","category":null,"component":{"cls":null,"pkg":"com.tcl.cyberui"},"extraList":null,"flagList":null,"launchType":1}}}}"""

    private fun sanitizeField(value: String): String =
        value.replace(">>", " ").replace("\r", " ").replace("\n", " ")

    fun keyCode(key: RemoteKey): String = "149>>${key.keyCode}"

    fun textInput(text: String): String = "155>>${sanitizeField(text)}"

    /**
     * Matches TcastConnectionHandler: PromptPhoneConnectedCommand("", deviceName) -> "160>>>>$deviceName"
     */
    fun promptPhoneConnected(deviceName: String): String = "160>>>>${sanitizeField(deviceName)}"

    fun queryTvApps(): String = "223>>GET"

    fun openTvApp(packageName: String): String = "223>>OPEN>>${sanitizeField(packageName)}"

    fun uninstallTvApp(packageName: String): String = "223>>UNINSTALL>>${sanitizeField(packageName)}"

    /**
     * Matches ApkPushViewModel.pushApkToTV:
     * 223>>INSTALL>>$pkgName>>$appName>>$url>>2>>0>>$numericSize>>>>$md5
     * where numericSize is derived from FileUtils.getSize stripped of non-[0-9.] chars.
     */
    fun installLocalApk(
        packageName: String,
        appName: String,
        localUrl: String,
        sizeBytes: Long,
        md5: String
    ): String {
        val numericSize = formatApkNumericSize(sizeBytes)
        return "223>>INSTALL>>${sanitizeField(packageName)}>>${sanitizeField(appName)}>>${sanitizeField(localUrl)}>>2>>0>>$numericSize>>>>${sanitizeField(md5)}"
    }

    private fun formatApkNumericSize(bytes: Long): String {
        if (bytes <= 0L) return "0"
        val unitIndex = when {
            bytes >= 1024L * 1024L * 1024L -> 3
            bytes >= 1024L * 1024L -> 2
            bytes >= 1024L -> 1
            else -> 0
        }
        val value = bytes.toDouble() / 1024.0.pow(unitIndex)
        val tenths = (value * 10.0).roundToLong()
        return if (tenths % 10L == 0L) {
            (tenths / 10L).toString()
        } else {
            "${tenths / 10L}.${tenths % 10L}"
        }
    }

    fun formatBytesReadable(bytes: Long): String {
        if (bytes <= 0L) return ""
        return when {
            bytes >= 1024L * 1024L * 1024L -> "${((bytes * 10L) / (1024L * 1024L * 1024L)) / 10.0} GB"
            bytes >= 1024L * 1024L -> "${((bytes * 10L) / (1024L * 1024L)) / 10.0} MB"
            bytes >= 1024L -> "${bytes / 1024L} KB"
            else -> "$bytes B"
        }
    }

    fun shortcut(shortcut: QuickShortcut): String = when (shortcut) {
        QuickShortcut.SignalSource -> "272>>$SOURCE_INTENT"
        QuickShortcut.WifiSettings -> "272>>$NETWORK_INTENT"
        QuickShortcut.SystemSettings -> "272>>$SETTING_INTENT"
        QuickShortcut.UsbMedia -> "272>>$USB_INTENT"
        QuickShortcut.RecentTasks -> "272>>$RECENT_INTENT"
        QuickShortcut.OneKeyClean -> "247>>1"
        QuickShortcut.Screenshot -> "225"
        QuickShortcut.BrightnessUp -> "280>>2"
        QuickShortcut.BrightnessDown -> "280>>3"
    }

    sealed interface ParsedResponse {
        data class Handshake(
            val cryptoMode: CryptoMode,
            val raw: String,
            val info: TvHandshakeInfo = TvHandshakeInfo(raw = raw)
        ) : ParsedResponse
        data class AppList(val apps: List<TvAppInfo>) : ParsedResponse
        data class AppProgress(
            val pkgName: String,
            val apkName: String,
            val md5: String,
            val status: ApkPushStatus,
            val progress: Int,
            val detail: String = ""
        ) : ParsedResponse
        data class UninstallResult(val pkgName: String, val success: Boolean) : ParsedResponse
        data class OpenResult(val pkgName: String, val success: Boolean) : ParsedResponse
        data class ShotPicResult(val code: Int, val imageUrl: String) : ParsedResponse
        data class GuardResult(val success: Boolean) : ParsedResponse
        data class Unhandled(val commandNo: Int, val raw: String) : ParsedResponse
    }

    /**
     * Matches com.example.shared.tcastprotocol.model.TcastResponseCommand.fromMessage + parseAppResponse.
     */
    fun parseResponse(raw: String): ParsedResponse {
        val trimmed = raw.trim()
        val parts = trimmed.split(">>")
        val cmdNo = parts.firstOrNull()?.toIntOrNull() ?: -1

        if (TcastFraming.isHandshakeResponse(trimmed)) {
            val args = parts.drop(1)
            val info = TvHandshakeInfo(
                clientType = args.getOrNull(0)?.trim().orEmpty(),
                appVersion = args.getOrNull(1)?.trim().orEmpty(),
                softwareVersion = args.getOrNull(2)?.trim().orEmpty(),
                dnum = args.getOrNull(3)?.trim().orEmpty(),
                mac = args.getOrNull(4)?.trim().orEmpty(),
                activeMac = args.getOrNull(15)?.trim().orEmpty(),
                tvType = args.getOrNull(7)?.trim().orEmpty(),
                snCode = args.getOrNull(11)?.trim().orEmpty(),
                tvDeviceId = args.getOrNull(16)?.trim().orEmpty(),
                raw = trimmed
            )
            return ParsedResponse.Handshake(
                cryptoMode = TcastFraming.parseHandshakeCryptoMode(trimmed),
                raw = trimmed,
                info = info
            )
        }

        if (cmdNo == 223 && parts.size >= 2) {
            val args = parts.drop(1)
            val subCmd = args[0]
            return when (subCmd) {
                "PROGRESS" -> parseProgressResponse(args) ?: ParsedResponse.Unhandled(cmdNo, trimmed)
                "INSTALL" -> parseInstallStatusResponse(args) ?: ParsedResponse.Unhandled(cmdNo, trimmed)
                "UNINSTALL" -> {
                    val pkg = args.getOrNull(1).orEmpty()
                    val success = args.getOrNull(3) == "1"
                    if (pkg.isNotEmpty()) ParsedResponse.UninstallResult(pkg, success)
                    else ParsedResponse.Unhandled(cmdNo, trimmed)
                }
                "OPEN" -> {
                    val pkg = args.getOrNull(1).orEmpty()
                    val statusArg = args.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "success"
                    val success = statusArg.equals("success", ignoreCase = true)
                    if (pkg.isNotEmpty()) ParsedResponse.OpenResult(pkg, success)
                    else ParsedResponse.Unhandled(cmdNo, trimmed)
                }
                "GET" -> ParsedResponse.AppList(parseTvAppEntries(args.drop(1)))
                else -> ParsedResponse.Unhandled(cmdNo, trimmed)
            }
        }

        if (cmdNo == 225 && parts.size >= 2) {
            val code = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: -1
            val url = parts.getOrNull(2)?.trim().orEmpty()
            return ParsedResponse.ShotPicResult(code = code, imageUrl = url)
        }

        if (cmdNo == 247 && parts.size >= 2) {
            val ok = parts.getOrNull(1)?.trim() == "1"
            return ParsedResponse.GuardResult(success = ok)
        }

        return ParsedResponse.Unhandled(cmdNo, trimmed)
    }

    /**
     * 223>>PROGRESS>>pkgName>>apkName>>typeInt>>val[>>md5]
     * Matches official TcastResponseCommand: requires >= 5 args (md5 is optional).
     * typeInt: 1=Downloading, 2=DownloadFailed, 3=Installing, 4=InstallFailed, 5=InstallSuccess
     */
    private fun parseProgressResponse(args: List<String>): ParsedResponse.AppProgress? {
        if (args.size < 5) return null
        val pkgName = args[1]
        val apkName = args[2]
        val typeInt = args[3].toIntOrNull() ?: return null
        val valueStr = args[4]
        val md5 = args.getOrNull(5).orEmpty()
        return when (typeInt) {
            1 -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Downloading,
                progress = valueStr.toIntOrNull()?.coerceIn(0, 100) ?: 0,
                detail = "电视下载中 ${valueStr}%"
            )
            2 -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Failed,
                progress = 0,
                detail = if (valueStr.isNotBlank()) "电视下载失败 ($valueStr)" else "电视下载失败"
            )
            3 -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Installing,
                progress = valueStr.toIntOrNull()?.coerceIn(0, 100) ?: 0,
                detail = "电视安装中 ${valueStr}%"
            )
            4 -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Failed,
                progress = 0,
                detail = if (valueStr.isNotBlank()) "电视安装失败 ($valueStr)" else "电视安装失败"
            )
            5 -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Installed,
                progress = 100,
                detail = "电视安装完成"
            )
            else -> null
        }
    }

    /**
     * 223>>INSTALL>>pkgName>>apkName>>statusStr[>>md5]
     * statusStr: "installed" | "installing" | "denied" (unknown defaults to denied, matching official)
     */
    private fun parseInstallStatusResponse(args: List<String>): ParsedResponse.AppProgress? {
        if (args.size < 4) return null
        val pkgName = args[1]
        val apkName = args[2]
        val statusStr = args[3].lowercase()
        val md5 = args.getOrNull(4).orEmpty()
        return when (statusStr) {
            "installed" -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Installed,
                progress = 100,
                detail = "电视端已安装"
            )
            "installing" -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Installing,
                progress = 100,
                detail = "电视正在安装"
            )
            else -> ParsedResponse.AppProgress(
                pkgName = pkgName,
                apkName = apkName,
                md5 = md5,
                status = ApkPushStatus.Failed,
                progress = 0,
                detail = if (statusStr == "denied") "电视端拒绝安装" else "电视端安装受阻 ($statusStr)"
            )
        }
    }

    /**
     * Matches TcastResponseCommand.parseAppResponse (lines 1301-1321):
     * Requires >= 4 fields; index 8 defaults to "0" (system app) when omitted; deduplicated by packageName.
     */
    private fun parseTvAppEntries(chunks: List<String>): List<TvAppInfo> {
        val result = mutableListOf<TvAppInfo>()
        for (chunk in chunks) {
            if (chunk.isBlank()) continue
            for (entry in chunk.split(">")) {
                if (entry.isBlank()) continue
                val fields = entry.split("::")
                if (fields.size < 4) continue
                val pkg = fields[0].trim()
                if (pkg.isEmpty()) continue
                val name = fields[1].trim().ifEmpty { pkg }
                val iconUrl = fields[2].trim()
                val sizeBytes = fields[3].trim().toLongOrNull() ?: 0L
                val isSys = (fields.getOrNull(8)?.trim()?.ifEmpty { "0" } ?: "0") == "0"
                result.add(
                    TvAppInfo(
                        name = name,
                        packageName = pkg,
                        iconUrl = iconUrl,
                        sizeBytes = sizeBytes,
                        sizeText = formatBytesReadable(sizeBytes),
                        isSystemApp = isSys
                    )
                )
            }
        }
        return result.distinctBy { it.packageName }
    }
}
