package com.tcast.cmp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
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
        LaunchedEffect(window) {
            window.minimumSize = Dimension(680, 560)
        }
        App()
    }
}
