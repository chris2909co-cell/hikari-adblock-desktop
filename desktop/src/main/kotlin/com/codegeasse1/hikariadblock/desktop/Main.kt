package com.codegeasse1.hikariadblock.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.codegeasse1.hikariadblock.desktop.data.AppController
import com.codegeasse1.hikariadblock.desktop.ui.HikariDesktopApp
import com.codegeasse1.hikariadblock.desktop.ui.theme.DangerRed
import com.codegeasse1.hikariadblock.desktop.ui.theme.NeonGreen
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.SystemTray

fun main() = application {
    val controller = remember { AppController() }
    val state by controller.uiState.collectAsState()
    var isWindowVisible by remember { mutableStateOf(true) }

    // Ensure clean DNS restoration if the process is terminated via SIGTERM/Ctrl+C
    DisposableEffect(Unit) {
        val shutdownHook = Thread {
            controller.shutdownCleanly()
        }
        Runtime.getRuntime().addShutdownHook(shutdownHook)
        onDispose {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook)
            } catch (_: Exception) {}
        }
    }

    val appIcon = remember(state.isProtected) {
        HikariShieldPainter(if (state.isProtected) NeonGreen else DangerRed)
    }

    val traySupported = remember {
        try {
            SystemTray.isSupported()
        } catch (_: Throwable) {
            false
        }
    }

    if (traySupported) {
        Tray(
            icon = appIcon,
            tooltip = if (state.isProtected) {
                "Hikari AdBlock — Protegido (${state.stats.blockedQueries} bloqueados)"
            } else {
                "Hikari AdBlock — Desprotegido"
            },
            onAction = { isWindowVisible = true },
            menu = {
                Item(
                    text = if (isWindowVisible) "Ocultar ventana" else "Abrir Hikari AdBlock",
                    onClick = { isWindowVisible = !isWindowVisible }
                )
                Item(
                    text = if (state.isProtected) "Desactivar protección" else "Activar protección",
                    onClick = { controller.toggleProtection() }
                )
                Separator()
                Item(
                    text = "Actualizar listas de filtros",
                    onClick = { controller.updateAllFilters() }
                )
                Separator()
                Item(
                    text = "Salir de Hikari AdBlock",
                    onClick = {
                        controller.shutdownCleanly()
                        exitApplication()
                    }
                )
            }
        )
    }

    if (isWindowVisible) {
        val initialSize = remember {
            try {
                val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
                val w = (bounds.width - 48).coerceIn(760, 1120)
                val h = (bounds.height - 48).coerceIn(520, 720)
                DpSize(w.dp, h.dp)
            } catch (_: Throwable) {
                DpSize(1024.dp, 680.dp)
            }
        }
        val windowState = rememberWindowState(
            size = initialSize,
            position = WindowPosition.Aligned(androidx.compose.ui.Alignment.Center)
        )

        Window(
            onCloseRequest = {
                if (traySupported && state.settings.minimizeToTray && state.isProtected) {
                    isWindowVisible = false
                } else {
                    controller.shutdownCleanly()
                    exitApplication()
                }
            },
            state = windowState,
            title = "Hikari AdBlock para Windows",
            icon = appIcon
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(760, 500)
            }
            HikariDesktopApp(controller)
        }
    }
}

/**
 * Vector shield icon drawn programmatically so the window & system tray icon work
 * identically across Windows, macOS, and Linux with zero missing-asset risk.
 */
private class HikariShieldPainter(private val accent: Color) : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)

    override fun DrawScope.onDraw() {
        val w = size.width
        val h = size.height
        val bgPath = Path().apply {
            moveTo(w * 0.50f, h * 0.06f)
            lineTo(w * 0.88f, h * 0.22f)
            lineTo(w * 0.84f, h * 0.58f)
            quadraticTo(w * 0.78f, h * 0.84f, w * 0.50f, h * 0.94f)
            quadraticTo(w * 0.22f, h * 0.84f, w * 0.16f, h * 0.58f)
            lineTo(w * 0.12f, h * 0.22f)
            close()
        }
        drawPath(bgPath, color = Color(0xFF0D1117))

        val innerPath = Path().apply {
            moveTo(w * 0.50f, h * 0.14f)
            lineTo(w * 0.80f, h * 0.27f)
            lineTo(w * 0.77f, h * 0.56f)
            quadraticTo(w * 0.72f, h * 0.77f, w * 0.50f, h * 0.86f)
            quadraticTo(w * 0.28f, h * 0.77f, w * 0.23f, h * 0.56f)
            lineTo(w * 0.20f, h * 0.27f)
            close()
        }
        drawPath(innerPath, color = accent)
    }
}
