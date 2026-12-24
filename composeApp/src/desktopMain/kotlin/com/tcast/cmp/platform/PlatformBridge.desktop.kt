package com.tcast.cmp.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.tcast.cmp.protocol.AppSettings
import com.tcast.cmp.protocol.CloudCaptchaCancelledException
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
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

actual object PlatformBridge {
    actual val isDesktop: Boolean = true

    private val configDir: File by lazy {
        File(System.getProperty("user.home"), ".tcastdeck").apply {
            mkdirs()
            runCatching {
                Files.setPosixFilePermissions(toPath(), PosixFilePermissions.fromString("rwx------"))
            }
        }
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

    private val devicePropsLock = Any()
    private val settingsPropsLock = Any()
    private val cloudPropsLock = Any()

    private fun storePropertiesAtomically(targetFile: File, props: Properties, comment: String) {
        val tmpFile = File(configDir, "${targetFile.name}.${UUID.randomUUID()}.tmp")
        try {
            tmpFile.outputStream().use { props.store(it, comment) }
            try {
                Files.move(
                    tmpFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Throwable) {
                Files.move(
                    tmpFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (_: Throwable) {
            runCatching { targetFile.outputStream().use { props.store(it, comment) } }
        } finally {
            runCatching { if (tmpFile.exists()) tmpFile.delete() }
        }
    }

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
        onLog: (String) -> Unit,
        onStopped: (() -> Unit)?
    ): DiscoverySession = JvmTcastCore.startUdpDiscovery(
        networkInfo = networkInfo,
        onDeviceFound = onDeviceFound,
        onDeviceOffline = onDeviceOffline,
        onLog = onLog,
        onStopCallback = onStopped,
        networkInfoProvider = { getLanNetworkInfo() }
    )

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
        SwingUtilities.invokeLater {
            val dialog = FileDialog(null as Frame?, "选择要推送到电视的 APK 文件", FileDialog.LOAD)
            try {
                dialog.setFilenameFilter { _, name -> name.endsWith(".apk", ignoreCase = true) }
                dialog.isVisible = true
                val dir = dialog.directory
                val file = dialog.file
                if (dir != null && file != null) {
                    val chosen = File(dir, file)
                    if (chosen.exists() && chosen.isFile) {
                        thread(name = "TcastApkInspect", isDaemon = true) {
                            val item = runCatching {
                                if (JvmTcastCore.isValidApkFile(chosen)) {
                                    JvmTcastCore.buildLocalApkItem(chosen)
                                } else {
                                    null
                                }
                            }.getOrNull()
                            onSelected(item)
                        }
                        return@invokeLater
                    }
                }
                thread(name = "TcastApkCancel", isDaemon = true) {
                    onSelected(null)
                }
            } finally {
                runCatching { dialog.dispose() }
            }
        }
    }

    actual fun loadRememberedDevice(): TcastDevice? = synchronized(devicePropsLock) {
        runCatching {
            if (!storeFile.exists()) return null
            val props = Properties()
            storeFile.inputStream().use { props.load(it) }
            val ip = props.getProperty("ip").orEmpty().trim()
            if (ip.isEmpty()) return null
            TcastDevice(
                ip = ip,
                name = props.getProperty("name").orEmpty().ifBlank { "TCL TV ($ip)" },
                mac = props.getProperty("mac").orEmpty(),
                altMac = props.getProperty("altMac").orEmpty(),
                functionCode = props.getProperty("functionCode").orEmpty(),
                isManual = props.getProperty("isManual") == "true"
            )
        }.getOrNull()
    }

    actual fun saveRememberedDevice(device: TcastDevice) = synchronized(devicePropsLock) {
        val props = Properties().apply {
            setProperty("ip", device.ip)
            setProperty("name", device.name)
            setProperty("mac", device.mac)
            setProperty("altMac", device.altMac)
            setProperty("functionCode", device.functionCode)
            setProperty("isManual", device.isManual.toString())
        }
        storePropertiesAtomically(storeFile, props, "TcastDeck remembered device")
    }

    actual fun clearRememberedDevice() = synchronized(devicePropsLock) {
        runCatching {
            if (storeFile.exists()) storeFile.delete()
        }
        Unit
    }

    actual fun loadAppSettings(): AppSettings = synchronized(settingsPropsLock) {
        runCatching {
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
                autoCheckUpdatesOnLaunch = props.getProperty("autoCheckUpdatesOnLaunch", "true") != "false",
                ignoredUpdateVersion = props.getProperty("ignoredUpdateVersion", ""),
                customDeviceName = props.getProperty("customDeviceName", "")
            )
        }.getOrElse { AppSettings() }
    }

    actual fun saveAppSettings(settings: AppSettings) = synchronized(settingsPropsLock) {
        val props = Properties().apply {
            setProperty("themeMode", settings.themeMode.name)
            setProperty("autoScanOnLaunch", settings.autoScanOnLaunch.toString())
            setProperty("autoReconnectRemembered", settings.autoReconnectRemembered.toString())
            setProperty("hapticFeedbackEnabled", settings.hapticFeedbackEnabled.toString())
            setProperty("autoCheckUpdatesOnLaunch", settings.autoCheckUpdatesOnLaunch.toString())
            setProperty("ignoredUpdateVersion", settings.ignoredUpdateVersion)
            setProperty("customDeviceName", settings.customDeviceName)
        }
        storePropertiesAtomically(settingsFile, props, "TcastDeck settings")
    }

    actual fun performHaptic(kind: HapticKind) {
        // Desktop platforms do not expose standard tactile vibration motors
    }

    actual val hasIrEmitter: Boolean = false

    actual fun sendIrKey(key: RemoteKey): Boolean = false

    actual fun sendIrShortcut(shortcut: QuickShortcut): Boolean = false

    actual suspend fun sendWakeOnLan(
        macAddress: String,
        targetIp: String?,
        broadcastIp: String?
    ): Result<Unit> = JvmTcastCore.sendWakeOnLan(macAddress, targetIp, broadcastIp)

    actual fun openUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            return false
        }
        val safeUrl = uri.toASCIIString()
        return runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(uri)
                return true
            }
            val os = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
            val cmd = when {
                os.contains("mac") -> listOf("open", "--", safeUrl)
                os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", safeUrl)
                // Standard xdg-open rejects "--"; scheme is strictly verified to http/https above
                else -> listOf("xdg-open", safeUrl)
            }
            val proc = ProcessBuilder(cmd).start()
            if (proc.waitFor(300, TimeUnit.MILLISECONDS)) {
                proc.exitValue() == 0
            } else {
                true
            }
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

    actual val supportsInAppUpdate: Boolean = false

    actual suspend fun downloadAppUpdate(
        downloadUrl: String,
        fileName: String,
        expectedSizeBytes: Long,
        sha256Url: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit
    ): Result<String> = Result.failure(UnsupportedOperationException("桌面端请通过浏览器下载对应安装包"))

    actual fun installAppUpdate(
        apkFilePath: String,
        onAsyncResult: ((UpdateInstallResult) -> Unit)?
    ): UpdateInstallResult = UpdateInstallResult.Failed("桌面端暂不支持应用内安装，请使用浏览器下载安装包")

    private fun loadCloudProps(): Properties {
        val props = Properties()
        if (cloudAccountFile.exists()) {
            runCatching { cloudAccountFile.inputStream().use { props.load(it) } }
        }
        return props
    }

    private fun storeCloudProps(props: Properties) {
        val tmpFile = File(configDir, "cloud_account.${UUID.randomUUID()}.tmp")
        val tmpPath = tmpFile.toPath()
        try {
            val createdPosix = runCatching {
                Files.createFile(
                    tmpPath,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
                )
                true
            }.getOrDefault(false)
            if (!createdPosix && !tmpFile.exists()) {
                tmpFile.createNewFile()
            }
            tmpFile.outputStream().use { props.store(it, "TcastDeck TCL Cloud Account") }
            try {
                Files.move(
                    tmpPath,
                    cloudAccountFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Throwable) {
                Files.move(
                    tmpPath,
                    cloudAccountFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (_: Throwable) {
            runCatching {
                cloudAccountFile.outputStream().use { props.store(it, "TcastDeck TCL Cloud Account") }
                Files.setPosixFilePermissions(
                    cloudAccountFile.toPath(),
                    PosixFilePermissions.fromString("rw-------")
                )
            }
        } finally {
            runCatching {
                if (tmpFile.exists()) tmpFile.delete()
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

    actual suspend fun requestYiDunCaptcha(captchaId: String): Result<String> = withContext(Dispatchers.IO) {
        if (!Regex("^[A-Za-z0-9_-]{8,64}$").matches(captchaId)) {
            return@withContext Result.failure(IllegalArgumentException("非法的易盾 Captcha ID"))
        }
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val resultDeferred = CompletableDeferred<Result<String>>()
        val htmlPage = buildDesktopYiDunHtml(captchaId = captchaId, nonce = nonce)
        val expectedOriginRef = AtomicReference("")

        val server = runCatching {
            embeddedServer(CIO, host = "127.0.0.1", port = 0) {
                routing {
                    get("/captcha") {
                        val reqNonce = call.request.queryParameters["nonce"].orEmpty()
                        if (reqNonce != nonce) {
                            call.respondText("Invalid captcha session", status = HttpStatusCode.Forbidden)
                            return@get
                        }
                        call.response.header(HttpHeaders.CacheControl, "no-store")
                        call.response.header("X-Content-Type-Options", "nosniff")
                        call.response.header("X-Frame-Options", "DENY")
                        call.respondText(htmlPage, ContentType.Text.Html.withParameter("charset", "utf-8"))
                    }
                    post("/callback") {
                        call.response.header(HttpHeaders.CacheControl, "no-store")
                        if (resultDeferred.isCompleted) {
                            call.respondText("Gone", status = HttpStatusCode.Gone)
                            return@post
                        }
                        val origin = call.request.headers[HttpHeaders.Origin].orEmpty()
                        val expectedOrigin = expectedOriginRef.get()
                        if (origin.isNotEmpty() && expectedOrigin.isNotEmpty() && origin != expectedOrigin) {
                            call.respondText("Forbidden origin", status = HttpStatusCode.Forbidden)
                            return@post
                        }
                        val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                        if (contentLength != null && contentLength > 4096L) {
                            call.respondText("Payload too large", status = HttpStatusCode.PayloadTooLarge)
                            return@post
                        }
                        val body = runCatching { call.receiveText() }.getOrDefault("")
                        if (body.length > 4096) {
                            call.respondText("Payload too large", status = HttpStatusCode.PayloadTooLarge)
                            return@post
                        }
                        val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                        val reqNonce = (obj?.get("nonce") as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
                        if (reqNonce != nonce) {
                            call.respondText("Forbidden", status = HttpStatusCode.Forbidden)
                            return@post
                        }
                        val cancelled = (obj?.get("cancelled") as? JsonPrimitive)?.booleanOrNull == true
                        val errorMsg = (obj?.get("error") as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
                        val validate = (obj?.get("validate") as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
                        when {
                            validate.isNotEmpty() -> {
                                runCatching { call.respondText("OK") }
                                resultDeferred.complete(Result.success(validate))
                            }
                            cancelled -> {
                                runCatching { call.respondText("CANCELLED") }
                                resultDeferred.complete(Result.failure(CloudCaptchaCancelledException("已取消人机安全验证")))
                            }
                            else -> {
                                runCatching { call.respondText("ERROR") }
                                resultDeferred.complete(
                                    Result.failure(
                                        IllegalStateException(errorMsg.ifBlank { "易盾人机验证失败，请重试" })
                                    )
                                )
                            }
                        }
                    }
                }
            }.apply { start(wait = false) }
        }.getOrElse { err ->
            return@withContext Result.failure(IllegalStateException("无法启动本地易盾验证服务：${err.message}", err))
        }

        try {
            val boundPort = server.engine.resolvedConnectors().firstOrNull()?.port
                ?: return@withContext Result.failure(IllegalStateException("本地验证服务未分配有效端口"))
            val localOrigin = "http://127.0.0.1:$boundPort"
            expectedOriginRef.set(localOrigin)
            val url = "$localOrigin/captcha?nonce=$nonce"
            val opened = openUrl(url)
            if (!opened) {
                return@withContext Result.failure(IllegalStateException("无法自动拉起系统浏览器进行人机验证，请检查默认浏览器配置"))
            }
            withTimeoutOrNull(180_000L) {
                resultDeferred.await()
            } ?: Result.failure(IllegalStateException("等待浏览器人机验证超时（3 分钟），请重新点击获取验证码"))
        } finally {
            thread(name = "TcastCaptchaServerStop", isDaemon = true) {
                runCatching { server.stop(200, 600) }
            }
        }
    }

    private fun buildDesktopYiDunHtml(captchaId: String, nonce: String): String {
        val minuteStamp = System.currentTimeMillis() / 60_000L
        val safeNonceJs = Json.encodeToString(nonce)
        val safeCaptchaIdJs = Json.encodeToString(captchaId)
        return """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
              <meta charset="UTF-8" />
              <meta name="referrer" content="no-referrer" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>TcastDeck · 网易易盾安全验证</title>
              <script src="https://cstaticdun.126.net/load.min.js?t=$minuteStamp"></script>
              <style>
                * { box-sizing: border-box; margin: 0; padding: 0; }
                body {
                  min-height: 100vh;
                  display: flex;
                  align-items: center;
                  justify-content: center;
                  background: #F5F7FC;
                  color: #0F172A;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", sans-serif;
                  padding: 20px;
                }
                .card {
                  width: 100%;
                  max-width: 400px;
                  background: #FFFFFF;
                  border: 1px solid #E7EEF8;
                  border-radius: 24px;
                  padding: 26px 24px;
                  box-shadow: 0 10px 30px rgba(29, 78, 216, 0.08);
                  text-align: center;
                }
                .badge {
                  display: inline-block;
                  padding: 5px 12px;
                  border-radius: 999px;
                  background: rgba(29, 78, 216, 0.10);
                  color: #1D4ED8;
                  font-size: 12px;
                  font-weight: 600;
                  margin-bottom: 12px;
                }
                h1 { font-size: 18px; margin-bottom: 6px; }
                .sub { font-size: 13px; color: #64748B; margin-bottom: 18px; line-height: 1.5; }
                #captcha { display: flex; justify-content: center; min-height: 200px; align-items: center; }
                .status { margin-top: 14px; font-size: 13px; color: #0E7490; min-height: 20px; }
                .status.err { color: #DC2626; }
                .status.ok { color: #16A34A; font-weight: 600; }
                .btn {
                  margin-top: 16px;
                  padding: 9px 18px;
                  border-radius: 999px;
                  border: 1px solid #CBD5E1;
                  background: #FFFFFF;
                  color: #475569;
                  font-size: 13px;
                  cursor: pointer;
                }
                .btn:hover { background: #F8FAFC; }
              </style>
            </head>
            <body>
              <div class="card">
                <div class="badge">TcastDeck · TCL 账号登录</div>
                <h1>请完成安全滑块验证</h1>
                <p class="sub">验证通过后将自动发送短信验证码，直接关闭此标签页也会自动取消。</p>
                <div id="captcha">正在加载网易易盾验证码...</div>
                <div id="status" class="status"></div>
                <button id="cancelBtn" class="btn" type="button">取消验证</button>
              </div>
              <script>
                (function () {
                  var nonce = $safeNonceJs;
                  var captchaId = $safeCaptchaIdJs;
                  var submitted = false;
                  var statusEl = document.getElementById("status");
                  var cancelBtn = document.getElementById("cancelBtn");

                  function postCallback(payload, onDone) {
                    if (submitted) return;
                    submitted = true;
                    payload.nonce = nonce;
                    fetch("/callback", {
                      method: "POST",
                      headers: { "Content-Type": "application/json" },
                      body: JSON.stringify(payload)
                    }).then(function () {
                      if (onDone) onDone();
                    }).catch(function () {
                      if (onDone) onDone();
                    });
                  }

                  function notifyCancelBeacon() {
                    if (submitted) return;
                    submitted = true;
                    var data = JSON.stringify({ nonce: nonce, cancelled: true });
                    if (navigator.sendBeacon) {
                      navigator.sendBeacon("/callback", new Blob([data], { type: "application/json" }));
                    }
                  }

                  window.addEventListener("pagehide", notifyCancelBeacon);
                  window.addEventListener("beforeunload", notifyCancelBeacon);

                  cancelBtn.addEventListener("click", function () {
                    statusEl.textContent = "已取消验证，可关闭此标签页。";
                    statusEl.className = "status";
                    postCallback({ cancelled: true }, function () {
                      window.close();
                    });
                  });

                  if (typeof window.initNECaptcha !== "function") {
                    statusEl.textContent = "易盾验证脚本加载失败，请检查网络后重试。";
                    statusEl.className = "status err";
                    postCallback({ error: "无法加载网易易盾前端验证脚本 (cstaticdun.126.net)" });
                    return;
                  }

                  window.initNECaptcha({
                    captchaId: captchaId,
                    element: "#captcha",
                    mode: "embed",
                    width: "320px",
                    lang: "zh-CN",
                    onVerify: function (err, data) {
                      if (err) {
                        statusEl.textContent = "未通过验证，请重新滑动。";
                        statusEl.className = "status err";
                        return;
                      }
                      if (data && data.validate) {
                        statusEl.textContent = "验证通过！已自动回传至 TcastDeck，您可以关闭此页面。";
                        statusEl.className = "status ok";
                        cancelBtn.style.display = "none";
                        postCallback({ validate: data.validate });
                      }
                    }
                  }, function onload() {
                    statusEl.textContent = "";
                  }, function onerror(err) {
                    var msg = (err && err.message) ? err.message : "易盾验证码初始化失败";
                    statusEl.textContent = msg;
                    statusEl.className = "status err";
                    postCallback({ error: msg });
                  });
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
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

    actual suspend fun cloudDownloadBytes(url: String, followRedirects: Boolean): Result<ByteArray> =
        TclCloudApiClient.downloadBytes(url, followRedirects)

    actual suspend fun cloudRemotePlayUrl(
        session: TclAccountSession,
        tvDeviceId: String,
        videoUrl: String
    ): Result<Unit> =
        TclCloudApiClient.remotePlayUrl(session, getClientDeviceId(), getDeviceName(), tvDeviceId, videoUrl)
}
