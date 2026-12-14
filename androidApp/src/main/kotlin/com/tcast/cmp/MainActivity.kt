package com.tcast.cmp

import android.content.pm.PackageManager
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
    private var registeredCaptchaLauncher: ((String, (Result<String>) -> Unit) -> Unit)? = null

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
                appNameOverride = appLabel ?: displayName.removeSuffix(".apk"),
                md5Override = md5
            ).copy(fileName = displayName)
            runOnUiThread { callback(item) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Clean stale cached APK push files on fresh app launch
        thread(name = "TcastCacheCleanup", isDaemon = true) {
            runCatching {
                File(cacheDir, "apk_push").listFiles()?.forEach { it.delete() }
            }
        }

        AndroidPlatformHooks.appContext = applicationContext
        AndroidPlatformHooks.hapticViewRef = WeakReference(window.decorView)
        val pickerAction: ((LocalApkItem?) -> Unit) -> Unit = { callback ->
            pendingApkCallback = callback
            openApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        }
        registeredPickerAction = pickerAction
        AndroidPlatformHooks.apkPickerLauncher = pickerAction

        val captchaAction: (String, (Result<String>) -> Unit) -> Unit = { captchaId, callback ->
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    callback(Result.failure(IllegalStateException("页面已关闭，无法启动人机验证")))
                    return@runOnUiThread
                }
                val completed = AtomicBoolean(false)
                fun finish(result: Result<String>) {
                    if (completed.compareAndSet(false, true)) {
                        callback(result)
                    }
                }
                runCatching {
                    val config = CaptchaConfiguration.Builder()
                        .captchaId(captchaId)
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
                                    finish(Result.success(token))
                                }
                            }

                            override fun onError(code: Int, msg: String?) {
                                val detail = msg?.trim().orEmpty().ifBlank { "错误码 $code" }
                                finish(Result.failure(IllegalStateException("易盾人机验证失败：$detail")))
                            }

                            override fun onClose(closeType: Captcha.CloseType?) {
                                if (closeType == Captcha.CloseType.USER_CLOSE ||
                                    closeType == Captcha.CloseType.TIP_CLOSE_USER ||
                                    closeType == Captcha.CloseType.VALIDATE_QUICK_CLOSE
                                ) {
                                    finish(Result.failure(CloudCaptchaCancelledException("已取消人机安全验证")))
                                }
                            }
                        })
                        .build(this@MainActivity)
                    val captcha = Captcha.getInstance()
                    captcha.init(config)
                    captcha.validate()
                }.onFailure { err ->
                    finish(
                        Result.failure(
                            IllegalStateException("启动易盾人机验证失败：${err.message ?: err::class.simpleName}", err)
                        )
                    )
                }
            }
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

    override fun onDestroy() {
        if (AndroidPlatformHooks.apkPickerLauncher === registeredPickerAction) {
            AndroidPlatformHooks.apkPickerLauncher = null
        }
        if (AndroidPlatformHooks.yidunCaptchaLauncher === registeredCaptchaLauncher) {
            AndroidPlatformHooks.yidunCaptchaLauncher = null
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
        return runCatching {
            val rawName = resolveFileName(uri)
            val sanitizedName = File(rawName).name
                .replace(Regex("[/\\\\:*?\"<>|]"), "_")
                .ifBlank { "app_${System.currentTimeMillis()}" }
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
            val dir = File(cacheDir, "apk_push").apply { mkdirs() }
            val uniqueFile = File(dir, "${UUID.randomUUID()}_$sanitizedName")
            val digest = MessageDigest.getInstance("MD5")
            contentResolver.openInputStream(uri)?.use { input ->
                uniqueFile.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                    }
                }
            } ?: return null
            val md5Hex = digest.digest().joinToString("") { "%02x".format(it) }
            Triple(uniqueFile, md5Hex, sanitizedName)
        }.getOrNull()
    }

    private fun resolveFileName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return "app_${System.currentTimeMillis()}.apk"
    }
}
