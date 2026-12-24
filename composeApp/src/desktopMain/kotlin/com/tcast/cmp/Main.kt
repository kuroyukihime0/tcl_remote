package com.tcast.cmp

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.imageio.ImageIO

fun main() = application {
    val windowState = rememberWindowState(width = 1180.dp, height = 780.dp)
    val appIcon = remember {
        runCatching {
            val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("app_icon.png")
                ?: object {}.javaClass.getResourceAsStream("/app_icon.png")
            stream?.use { ImageIO.read(it)?.toComposeImageBitmap() }?.let { BitmapPainter(it) }
        }.getOrNull()
    }

    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        icon = appIcon,
        title = "TcastDeck · TCL 局域网与云端遥控控制台"
    ) {
        var isWindowForeground by remember { mutableStateOf(true) }
        var foregroundResumeTick by remember { mutableLongStateOf(0L) }

        LaunchedEffect(window) {
            window.minimumSize = Dimension(680, 560)
        }

        DisposableEffect(window) {
            var hasSeenInitialActivate = window.isActive
            val listener = object : WindowAdapter() {
                override fun windowIconified(e: WindowEvent?) {
                    isWindowForeground = false
                }

                override fun windowDeiconified(e: WindowEvent?) {
                    isWindowForeground = true
                }

                override fun windowActivated(e: WindowEvent?) {
                    if (!hasSeenInitialActivate) {
                        hasSeenInitialActivate = true
                        return
                    }
                    if (!isWindowForeground) {
                        isWindowForeground = true
                    } else {
                        foregroundResumeTick++
                    }
                }
            }
            window.addWindowListener(listener)
            onDispose { window.removeWindowListener(listener) }
        }

        App(
            isAppInForeground = isWindowForeground,
            foregroundResumeTick = foregroundResumeTick
        )
    }
}
