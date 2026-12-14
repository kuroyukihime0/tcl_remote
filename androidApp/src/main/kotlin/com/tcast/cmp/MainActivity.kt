package com.tcast.cmp

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.tcast.cmp.platform.AndroidPlatformHooks
import com.tcast.cmp.platform.JvmTcastCore
import com.tcast.cmp.protocol.LocalApkItem
import java.io.File

class MainActivity : ComponentActivity() {
    private var pendingApkCallback: ((LocalApkItem?) -> Unit)? = null
    private var backInterceptor: (() -> Boolean)? = null

    private val openApkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val callback = pendingApkCallback
        pendingApkCallback = null
        if (uri == null || callback == null) {
            callback?.invoke(null)
            return@registerForActivityResult
        }
        val cachedFile = copyUriToCache(uri)
        if (cachedFile != null) {
            val (pkgName, appLabel) = extractApkMetadata(cachedFile)
            callback(
                JvmTcastCore.buildLocalApkItem(
                    file = cachedFile,
                    packageNameOverride = pkgName,
                    appNameOverride = appLabel
                )
            )
        } else {
            callback(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        AndroidPlatformHooks.appContext = applicationContext
        AndroidPlatformHooks.apkPickerLauncher = { callback ->
            pendingApkCallback = callback
            openApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val handled = backInterceptor?.invoke() == true
                if (!handled) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        setContent {
            App(
                onRegisterBackInterceptor = { interceptor ->
                    backInterceptor = interceptor
                }
            )
        }
    }

    override fun onDestroy() {
        AndroidPlatformHooks.apkPickerLauncher = null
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
                pm.getApplicationLabel(appInfo)?.toString()?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            pkg to label
        }.getOrElse { null to null }
    }

    private fun copyUriToCache(uri: Uri): File? {
        return runCatching {
            val fileName = resolveFileName(uri).let {
                if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk"
            }
            val dir = File(cacheDir, "apk_push").apply { mkdirs() }
            val outFile = File(dir, fileName)
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            outFile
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
