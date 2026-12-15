package com.mgtravels.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mgtravels.desktop.ui.DesktopAppRoot
import com.mgtravels.desktop.ui.DesktopRoutes
import com.mgtravels.desktop.ui.theme.MgTravelsDesktopTheme
import com.mgtravels.desktop.ui.viewmodel.DesktopViewModel
import org.jetbrains.skia.Image as SkiaImage

private object DesktopAppResourceMarker

fun main() = application {
    val vm = remember { DesktopViewModel() }
    val prefs by vm.prefsState.collectAsState()
    var currentRoute by remember { mutableStateOf(DesktopRoutes.DASHBOARD) }

    val windowIcon = remember {
        runCatching {
            val stream = DesktopAppResourceMarker::class.java.getResourceAsStream("/images/mg_travels_logo.png")
                ?: return@runCatching null
            val bytes = stream.use { it.readBytes() }
            BitmapPainter(SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap())
        }.getOrNull()
    }

    val windowState = rememberWindowState(width = 1280.dp, height = 820.dp)

    Window(
        onCloseRequest = {
            vm.dispose()
            exitApplication()
        },
        title = "MG TRAVELS — Car Booking Management",
        icon = windowIcon,
        state = windowState,
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown) {
                when {
                    event.key == Key.Escape && currentRoute == DesktopRoutes.ADD_BOOKING -> {
                        currentRoute = DesktopRoutes.BOOKINGS
                        true
                    }
                    event.isCtrlPressed && event.key == Key.N && prefs.isLoggedIn -> {
                        currentRoute = DesktopRoutes.ADD_BOOKING
                        true
                    }
                    event.key == Key.F5 && prefs.isLoggedIn -> {
                        vm.syncNow()
                        true
                    }
                    else -> false
                }
            } else false
        }
    ) {
        MgTravelsDesktopTheme(themeMode = prefs.themeMode) {
            DesktopAppRoot(
                vm = vm,
                currentRoute = currentRoute,
                onNavigateRoute = { currentRoute = it }
            )
        }
    }
}
