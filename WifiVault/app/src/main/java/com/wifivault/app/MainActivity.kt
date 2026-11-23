package com.wifivault.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import com.wifivault.app.ui.CopyAllScreen
import com.wifivault.app.ui.DetailScreen
import com.wifivault.app.ui.MenuScreen
import com.wifivault.app.ui.MigrationScreen
import com.wifivault.app.ui.OcrScreen
import com.wifivault.app.ui.PasteScreen
import com.wifivault.app.ui.QrScreen
import com.wifivault.app.ui.SavedScreen
import com.wifivault.app.ui.ScannerScreen
import com.wifivault.app.ui.SettingsScreen
import com.wifivault.app.ui.WifiVaultTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WifiVaultApp(vm = vm, activity = this)
        }
    }
}

@Composable
fun WifiVaultApp(vm: MainViewModel, activity: ComponentActivity) {
    val theme by vm.theme.collectAsState()
    val bulk by vm.bulk.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val dark = when (theme) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    // Make the status bar and navigation bar icons match the chosen theme.
    LaunchedEffect(dark) {
        val style = if (dark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    // Keep the screen awake while images are being processed.
    val view = LocalView.current
    DisposableEffect(bulk.running) {
        view.keepScreenOn = bulk.running
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(enabled = vm.screen != Screen.Menu) { vm.goBack() }

    WifiVaultTheme(dark = dark) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                when (val s = vm.screen) {
                    is Screen.Menu -> MenuScreen(vm)
                    is Screen.Scanner -> ScannerScreen(vm)
                    is Screen.Qr -> QrScreen(vm)
                    is Screen.Ocr -> OcrScreen(vm)
                    is Screen.Saved -> SavedScreen(vm)
                    is Screen.Detail -> DetailScreen(vm, s.id)
                    is Screen.CopyAll -> CopyAllScreen(vm)
                    is Screen.Paste -> PasteScreen(vm)
                    is Screen.Migration -> MigrationScreen(vm)
                    is Screen.Settings -> SettingsScreen(vm)
                }
            }
        }
    }
}
