package com.tcast.cmp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.netease.nis.captcha.Captcha
import com.netease.nis.captcha.CaptchaConfiguration
import com.netease.nis.captcha.CaptchaListener
import com.tcast.cmp.platform.AndroidPlatformHooks
import com.tcast.cmp.platform.JvmTcastCore
import com.tcast.cmp.protocol.CloudCaptchaCancelledException
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.UpdateInstallResult
import java.io.File
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private var pendingApkCallback: ((LocalApkItem?) -> Unit)? = null
    private var pendingInstallApkPath: String? = null
    private var pendingInstallAsyncCallback: ((UpdateInstallResult) -> Unit)? = null
    private var backInterceptor: (() -> Boolean)? = null
    private var registeredPickerAction: (((LocalApkItem?) -> Unit) -> Unit)? = null
    private var registeredInstallerAction: ((String, ((UpdateInstallResult) -> Unit)?) -> UpdateInstallResult)? = null
    private var registeredCaptchaLauncher: ((String, (Result<String>) -> Unit) -> (() -> Unit))? = null
    private var activeCaptchaFinish: ((Result<String>) -> Unit)? = null
    private var ignoreConfigChangeClose: Boolean = false
    private val clearIgnoreConfigChangeRunnable = Runnable { ignoreConfigChangeClose = false }
    private var isAppInForeground by mutableStateOf(true)
    private var networkReconnectTick by mutableLongStateOf(0L)
    private var networkLostTick by mutableLongStateOf(0L)
    @Volatile
    private var registeredNetworkCallback: ConnectivityManager.NetworkCallback? = null

    companion object {
        private const val MAX_APK_SIZE_BYTES = 512L * 1024L * 1024L
        private const val UPDATES_CACHE_DIR_NAME = "app_updates"
    }

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            backInterceptor?.invoke()
        }
    }

    private val unknownSourcesPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val apkPath = pendingInstallApkPath
        val asyncCb = pendingInstallAsyncCallback
        pendingInstallApkPath = null
        pendingInstallAsyncCallback = null
        if (apkPath.isNullOrBlank()) return@registerForActivityResult
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            asyncCb?.invoke(UpdateInstallResult.Failed("未授予「安装未知应用」权限，已取消安装"))
            return@registerForActivityResult
        }
        val file = File(apkPath)
        val validationError = validateUpdateApk(file)
        if (validationError != null) {
            asyncCb?.invoke(UpdateInstallResult.Failed(validationError))
            return@registerForActivityResult
        }
        val result = launchSystemApkInstaller(file)
        asyncCb?.invoke(result)
    }

    private val openApkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val callback = pendingApkCallback
        pendingApkCallback = null
        if (uri == null || callback == null) {
            callback?.invoke(null)
            return@registerForActivityResult
        }
        // Perform streaming file copy, single-pass MD5 calculation, and APK validation off the main thread
        thread(name = "TcastApkCopy", isDaemon = true) {
            val copyResult = copyUriToCacheWithMd5(uri)
            if (copyResult == null) {
                runOnUiThread { callback(null) }
                return@thread
            }
            val (cachedFile, md5, displayName) = copyResult
            if (!JvmTcastCore.isValidApkFile(cachedFile)) {
                runCatching { cachedFile.delete() }
                runOnUiThread { callback(null) }
                return@thread
            }
            val (pkgName, appLabel) = extractApkMetadata(cachedFile)
            val item = JvmTcastCore.buildLocalApkItem(
                file = cachedFile,
                packageNameOverride = pkgName,
                appNameOverride = appLabel ?: displayName.replace(Regex("\\.apk$", RegexOption.IGNORE_CASE), ""),
                md5Override = md5
            ).copy(fileName = displayName)
            runOnUiThread { callback(item) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Clean stale cached APK push (>2h) and app update (>24h) files only on fresh launch
        if (savedInstanceState == null) {
            thread(name = "TcastCacheCleanup", isDaemon = true) {
                runCatching {
                    val pushCutoff = System.currentTimeMillis() - 2L * 60L * 60L * 1000L
                    File(cacheDir, "apk_push").listFiles()?.forEach { file ->
                        if (file.lastModified() < pushCutoff) {
                            file.delete()
                        }
                    }
                    val updateCutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
                    File(cacheDir, UPDATES_CACHE_DIR_NAME).listFiles()?.forEach { file ->
                        if (file.lastModified() < updateCutoff) {
                            file.delete()
                        }
                    }
                }
            }
        }

        AndroidPlatformHooks.appContext = applicationContext
        AndroidPlatformHooks.hapticViewRef = WeakReference(window.decorView)
        val pickerAction: ((LocalApkItem?) -> Unit) -> Unit = { callback ->
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    callback(null)
                    return@runOnUiThread
                }
                val previous = pendingApkCallback
                pendingApkCallback = callback
                previous?.invoke(null)
                runCatching {
                    openApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                }.onFailure {
                    if (pendingApkCallback === callback) {
                        pendingApkCallback = null
                    }
                    callback(null)
                }
            }
        }
        registeredPickerAction = pickerAction
        AndroidPlatformHooks.apkPickerLauncher = pickerAction

        val installerAction: (String, ((UpdateInstallResult) -> Unit)?) -> UpdateInstallResult = { apkPath, onAsyncResult ->
            installUpdateApk(apkPath, onAsyncResult)
        }
        registeredInstallerAction = installerAction
        AndroidPlatformHooks.apkInstallerLauncher = installerAction

        val captchaAction: (String, (Result<String>) -> Unit) -> (() -> Unit) = { captchaId, callback ->
            val completed = AtomicBoolean(false)
            val finishRef: (Result<String>) -> Unit = { res ->
                if (completed.compareAndSet(false, true)) {
                    callback(res)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    finishRef(Result.failure(IllegalStateException("页面已关闭，无法启动人机验证")))
                    return@runOnUiThread
                }
                // Cancel any prior in-flight captcha session before starting a new one
                activeCaptchaFinish?.invoke(Result.failure(CloudCaptchaCancelledException("已取消上一次人机验证")))
                activeCaptchaFinish = finishRef
                runCatching { Captcha.getInstance().dismissAllDialog() }

                runCatching {
                    val config = CaptchaConfiguration.Builder()
                        .captchaId(captchaId)
                        .protocol("https")
                        .listener(object : CaptchaListener {
                            override fun onCaptchaShow() {
                                ignoreConfigChangeClose = false
                                window.decorView.removeCallbacks(clearIgnoreConfigChangeRunnable)
                            }

                            override fun onValidate(
                                result: String?,
                                validate: String?,
                                msg: String?,
                                captchaType: String?,
                                errorValidate: String?
                            ) {
                                val token = validate?.trim().orEmpty()
                                if (token.isNotEmpty()) {
                                    if (activeCaptchaFinish === finishRef) activeCaptchaFinish = null
                                    finishRef(Result.success(token))
                                }
                            }

                            override fun onError(code: Int, msg: String?) {
                                val detail = msg?.trim().orEmpty().ifBlank { "错误码 $code" }
                                if (activeCaptchaFinish === finishRef) activeCaptchaFinish = null
                                finishRef(Result.failure(IllegalStateException("易盾人机验证失败：$detail")))
                            }

                            override fun onClose(closeType: Captcha.CloseType?) {
                                if (closeType == Captcha.CloseType.TIP_CLOSE) return
                                if (ignoreConfigChangeClose && closeType == Captcha.CloseType.USER_CLOSE) {
                                    ignoreConfigChangeClose = false
                                    return
                                }
                                if (!completed.get()) {
                                    if (activeCaptchaFinish === finishRef) activeCaptchaFinish = null
                                    val failure = when (closeType) {
                                        Captcha.CloseType.USER_CLOSE,
                                        Captcha.CloseType.TIP_CLOSE_USER,
                                        Captcha.CloseType.VALIDATE_QUICK_CLOSE ->
                                            CloudCaptchaCancelledException("已取消人机安全验证")
                                        else ->
                                            IllegalStateException("易盾验证窗口已关闭，未获取到验证票据")
                                    }
                                    finishRef(Result.failure(failure))
                                }
                            }
                        })
                        .build(this@MainActivity)
                    val captcha = Captcha.getInstance()
                    captcha.init(config)
                    captcha.validate()
                }.onFailure { err ->
                    if (activeCaptchaFinish === finishRef) activeCaptchaFinish = null
                    finishRef(
                        Result.failure(
                            IllegalStateException("启动易盾人机验证失败：${err.message ?: err::class.simpleName}", err)
                        )
                    )
                }
            }
            val cancelHandle: () -> Unit = {
                runOnUiThread {
                    val isCurrent = activeCaptchaFinish === finishRef
                    if (isCurrent) {
                        activeCaptchaFinish = null
                        ignoreConfigChangeClose = false
                    }
                    finishRef(Result.failure(CloudCaptchaCancelledException("已取消人机安全验证")))
                    if (isCurrent) {
                        runCatching { Captcha.getInstance().dismissAllDialog() }
                    }
                }
            }
            cancelHandle
        }
        registeredCaptchaLauncher = captchaAction
        AndroidPlatformHooks.yidunCaptchaLauncher = captchaAction

        onBackPressedDispatcher.addCallback(this, backCallback)

        setContent {
            App(
                isAppInForeground = isAppInForeground,
                networkReconnectTick = networkReconnectTick,
                networkLostTick = networkLostTick,
                onRegisterBackInterceptor = { interceptor ->
                    backInterceptor = interceptor
                    backCallback.isEnabled = interceptor != null
                },
                onSystemBarThemeChanged = { useDarkBars ->
                    val style = if (useDarkBars) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        isAppInForeground = true
        registerLanNetworkCallback()
    }

    override fun onStop() {
        unregisterLanNetworkCallback()
        isAppInForeground = false
        super.onStop()
    }

    private fun extractSiteLocalIpv4(lp: LinkProperties?): String {
        if (lp == null) return ""
        return lp.linkAddresses
            .mapNotNull { it.address as? Inet4Address }
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
            .orEmpty()
    }

    private fun registerLanNetworkCallback() {
        if (registeredNetworkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val localActiveNetworks = ConcurrentHashMap<Long, String>()
        runCatching {
            val allNets = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct()
            for (net in allNets) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                ) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) {
                    val ip = extractSiteLocalIpv4(cm.getLinkProperties(net))
                    localActiveNetworks[net.networkHandle] = ip
                }
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (registeredNetworkCallback !== this) return
                val handle = network.networkHandle
                val existed = localActiveNetworks.putIfAbsent(handle, "") != null
                if (existed) return
                runOnUiThread {
                    if (registeredNetworkCallback === this && isAppInForeground && !isFinishing && !isDestroyed) {
                        networkReconnectTick++
                    }
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (registeredNetworkCallback !== this) return
                val handle = network.networkHandle
                val newIp = extractSiteLocalIpv4(linkProperties)
                if (newIp.isEmpty()) return
                val prevIp = localActiveNetworks.put(handle, newIp).orEmpty()
                if (prevIp == newIp) return
                runOnUiThread {
                    if (registeredNetworkCallback === this && isAppInForeground && !isFinishing && !isDestroyed) {
                        networkReconnectTick++
                    }
                }
            }

            override fun onLost(network: Network) {
                if (registeredNetworkCallback !== this) return
                localActiveNetworks.remove(network.networkHandle)
                if (localActiveNetworks.isEmpty()) {
                    runOnUiThread {
                        if (registeredNetworkCallback === this && isAppInForeground && !isFinishing && !isDestroyed) {
                            networkLostTick++
                        }
                    }
                }
            }
        }
        runCatching {
            registeredNetworkCallback = cb
            cm.registerNetworkCallback(request, cb)
        }.onFailure {
            if (registeredNetworkCallback === cb) {
                registeredNetworkCallback = null
            }
        }
    }

    private fun unregisterLanNetworkCallback() {
        val cb = registeredNetworkCallback ?: return
        registeredNetworkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (activeCaptchaFinish != null) {
            // YiDun changeDialogLayout() dismisses & recreates dialog, firing a spurious USER_CLOSE
            ignoreConfigChangeClose = true
            window.decorView.removeCallbacks(clearIgnoreConfigChangeRunnable)
            runCatching { Captcha.getInstance().changeDialogLayout() }
            window.decorView.postDelayed(clearIgnoreConfigChangeRunnable, 1500L)
        }
    }

    override fun onDestroy() {
        unregisterLanNetworkCallback()
        window.decorView.removeCallbacks(clearIgnoreConfigChangeRunnable)
        ignoreConfigChangeClose = false
        pendingApkCallback?.invoke(null)
        pendingApkCallback = null
        pendingInstallApkPath = null
        pendingInstallAsyncCallback = null
        activeCaptchaFinish?.invoke(Result.failure(CloudCaptchaCancelledException("页面已关闭")))
        activeCaptchaFinish = null
        val ownsCaptchaHook = AndroidPlatformHooks.yidunCaptchaLauncher === registeredCaptchaLauncher
        if (ownsCaptchaHook) {
            runCatching {
                Captcha.getInstance().dismissAllDialog()
                Captcha.getInstance().destroy()
            }
            AndroidPlatformHooks.yidunCaptchaLauncher = null
        }
        if (AndroidPlatformHooks.apkPickerLauncher === registeredPickerAction) {
            AndroidPlatformHooks.apkPickerLauncher = null
        }
        if (AndroidPlatformHooks.apkInstallerLauncher === registeredInstallerAction) {
            AndroidPlatformHooks.apkInstallerLauncher = null
        }
        if (AndroidPlatformHooks.hapticViewRef?.get() === window.decorView) {
            AndroidPlatformHooks.hapticViewRef = null
        }
        registeredPickerAction = null
        registeredInstallerAction = null
        registeredCaptchaLauncher = null
        super.onDestroy()
    }

    private fun installUpdateApk(
        apkFilePath: String,
        onAsyncResult: ((UpdateInstallResult) -> Unit)?
    ): UpdateInstallResult {
        if (isFinishing || isDestroyed) {
            return UpdateInstallResult.Failed("当前界面已关闭，无法调起安装器")
        }
        val file = File(apkFilePath)
        val validationError = validateUpdateApk(file)
        if (validationError != null) {
            return UpdateInstallResult.Failed(validationError)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    onAsyncResult?.invoke(UpdateInstallResult.Failed("当前界面已关闭，无法请求安装权限"))
                    return@runOnUiThread
                }
                pendingInstallApkPath = file.absolutePath
                pendingInstallAsyncCallback = onAsyncResult
                runCatching {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                    unknownSourcesPermissionLauncher.launch(intent)
                }.onFailure { err ->
                    pendingInstallApkPath = null
                    pendingInstallAsyncCallback = null
                    onAsyncResult?.invoke(
                        UpdateInstallResult.Failed("无法打开系统安装权限设置：${err.message ?: err::class.simpleName}")
                    )
                }
            }
            return UpdateInstallResult.PermissionRequired
        }
        return launchSystemApkInstaller(file)
    }

    private fun validateUpdateApk(file: File): String? {
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            return "更新安装包不存在或已被清理，请重新下载"
        }
        val updatesDirCanonical = runCatching { File(cacheDir, UPDATES_CACHE_DIR_NAME).canonicalFile }.getOrNull()
            ?: return "更新目录不可用"
        val fileCanonical = runCatching { file.canonicalFile }.getOrNull()
            ?: return "更新安装包路径无效"
        if (!fileCanonical.path.startsWith(updatesDirCanonical.path + File.separator)) {
            return "拒绝安装非应用更新目录内的安装包"
        }
        if (!JvmTcastCore.isValidApkFile(fileCanonical)) {
            return "安装包文件损坏或不是有效的 APK"
        }
        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageArchiveInfo(
                    fileCanonical.absolutePath,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageArchiveInfo(fileCanonical.absolutePath, 0)
            }
        }.getOrNull() ?: return "无法解析 APK 包信息，文件可能不完整"

        if (archiveInfo.packageName != packageName) {
            return "安装包包名不匹配（预期 $packageName，实际 ${archiveInfo.packageName}）"
        }

        val installedCerts = readInstalledSigningDigests()
        val archiveCerts = readArchiveSigningDigests(fileCanonical.absolutePath)
        if (archiveCerts.isEmpty()) {
            return "无法读取更新安装包签名信息，文件可能损坏或未签名，已拒绝安装"
        }
        if (installedCerts.isNotEmpty() && installedCerts.none { it in archiveCerts }) {
            return "安装包签名与当前已安装版本不一致（例如本地 Debug 测试版无法直接覆盖安装正式 Release 版），请先卸载当前测试版后再安装正式版"
        }
        return null
    }

    private fun launchSystemApkInstaller(file: File): UpdateInstallResult {
        return runCatching {
            val contentUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                startActivity(intent)
            } else {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        runCatching { startActivity(intent) }
                    }
                }
            }
            UpdateInstallResult.Launched
        }.getOrElse { err ->
            UpdateInstallResult.Failed("调起系统安装器失败：${err.message ?: err::class.simpleName}")
        }
    }

    private fun readInstalledSigningDigests(): Set<String> = runCatching {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
        extractSigningDigests(pkgInfo)
    }.getOrDefault(emptySet())

    private fun readArchiveSigningDigests(apkPath: String): Set<String> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val modern = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageArchiveInfo(
                    apkPath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            val digests = extractSigningDigests(modern)
            if (digests.isNotEmpty()) return@runCatching digests
        }
        @Suppress("DEPRECATION")
        val legacy = packageManager.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
        extractSigningDigests(legacy)
    }.getOrDefault(emptySet())

    private fun extractSigningDigests(pkgInfo: android.content.pm.PackageInfo?): Set<String> {
        if (pkgInfo == null) return emptySet()
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            val modernSigs = when {
                signingInfo == null -> null
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
            if (!modernSigs.isNullOrEmpty()) modernSigs else {
                @Suppress("DEPRECATION")
                pkgInfo.signatures
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return signatures.mapTo(linkedSetOf()) { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }

    private fun extractApkMetadata(apkFile: File): Pair<String?, String?> {
        return runCatching {
            val pm = packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            val pkg = info?.packageName
            val appInfo = info?.applicationInfo
            val label = if (appInfo != null) {
                appInfo.sourceDir = apkFile.absolutePath
                appInfo.publicSourceDir = apkFile.absolutePath
                pm.getApplicationLabel(appInfo).toString().takeIf { it.isNotBlank() }
            } else {
                null
            }
            pkg to label
        }.getOrElse { null to null }
    }

    private fun copyUriToCacheWithMd5(uri: Uri): Triple<File, String, String>? {
        var uniqueFile: File? = null
        return runCatching {
            val rawName = resolveFileName(uri)
            val sanitizedName = File(rawName).name
                .replace(Regex("[/\\\\:*?\"<>|]"), "_")
                .ifBlank { "app_${System.currentTimeMillis()}" }
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
            val dir = File(cacheDir, "apk_push").apply { mkdirs() }
            val target = File(dir, "${UUID.randomUUID()}_$sanitizedName")
            uniqueFile = target
            val digest = MessageDigest.getInstance("MD5")
            var totalBytes = 0L
            contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_APK_SIZE_BYTES) {
                            error("APK 文件超过 512MB 限制")
                        }
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                    }
                }
            } ?: run {
                runCatching { target.delete() }
                return null
            }
            val md5Hex = digest.digest().joinToString("") { "%02x".format(it) }
            Triple(target, md5Hex, sanitizedName)
        }.onFailure {
            runCatching { uniqueFile?.delete() }
        }.getOrNull()
    }

    private fun resolveFileName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return "app_${System.currentTimeMillis()}.apk"
    }
}
