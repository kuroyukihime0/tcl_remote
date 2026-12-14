package com.tcast.cmp

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.netease.nis.captcha.Captcha
import com.netease.nis.captcha.CaptchaConfiguration
import com.netease.nis.captcha.CaptchaListener
import com.tcast.cmp.platform.AndroidPlatformHooks
import com.tcast.cmp.platform.JvmTcastCore
import com.tcast.cmp.protocol.CloudCaptchaCancelledException
import com.tcast.cmp.protocol.LocalApkItem
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private var pendingApkCallback: ((LocalApkItem?) -> Unit)? = null
    private var backInterceptor: (() -> Boolean)? = null
    private var registeredPickerAction: (((LocalApkItem?) -> Unit) -> Unit)? = null
    private var registeredCaptchaLauncher: ((String, (Result<String>) -> Unit) -> (() -> Unit))? = null
    private var activeCaptchaFinish: ((Result<String>) -> Unit)? = null
    private var ignoreConfigChangeClose: Boolean = false

    companion object {
        private const val MAX_APK_SIZE_BYTES = 512L * 1024L * 1024L
    }

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            backInterceptor?.invoke()
        }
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

        // Clean stale (>2h) cached APK push files only on fresh launch so active pushes are never deleted
        if (savedInstanceState == null) {
            thread(name = "TcastCacheCleanup", isDaemon = true) {
                runCatching {
                    val cutoff = System.currentTimeMillis() - 2L * 60L * 60L * 1000L
                    File(cacheDir, "apk_push").listFiles()?.forEach { file ->
                        if (file.lastModified() < cutoff) {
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
                            override fun onCaptchaShow() = Unit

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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (activeCaptchaFinish != null) {
            // YiDun changeDialogLayout() dismisses & recreates dialog, firing a spurious USER_CLOSE
            ignoreConfigChangeClose = true
            runCatching { Captcha.getInstance().changeDialogLayout() }
            window.decorView.postDelayed({ ignoreConfigChangeClose = false }, 1500L)
        }
    }

    override fun onDestroy() {
        ignoreConfigChangeClose = false
        pendingApkCallback?.invoke(null)
        pendingApkCallback = null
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
        if (AndroidPlatformHooks.hapticViewRef?.get() === window.decorView) {
            AndroidPlatformHooks.hapticViewRef = null
        }
        registeredPickerAction = null
        registeredCaptchaLauncher = null
        super.onDestroy()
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
