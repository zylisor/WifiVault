package com.wifivault.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import com.wifivault.app.data.BackupManager
import com.wifivault.app.ui.CopyAllScreen
import com.wifivault.app.ui.DetailScreen
import com.wifivault.app.ui.MenuScreen
import com.wifivault.app.ui.MigrationScreen
import com.wifivault.app.ui.OcrScreen
import com.wifivault.app.ui.PasteScreen
import com.wifivault.app.ui.PhoneSaveScreen
import com.wifivault.app.ui.ProfileScreen
import com.wifivault.app.ui.QrScreen
import com.wifivault.app.ui.SavedScreen
import com.wifivault.app.ui.ScannerScreen
import com.wifivault.app.ui.SettingsScreen
import com.wifivault.app.ui.UpdateScreen
import com.wifivault.app.ui.WifiVaultTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WifiVaultApp(vm = vm, activity = this)
        }
        // Only the very first start handles the shared pictures. After a rotation (or Android
        // re-creating the screen) the same intent is still there, and must not import them again.
        if (savedInstanceState == null) handleShareIntent(intent)
        // Make sure the automatic backup is still scheduled the way Settings says it should be.
        BackupManager.scheduleOrCancel(applicationContext)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /**
     * Handles a picture (or several pictures) shared from another app, such as Google Photos,
     * Gallery or Files. The pictures are read the same way as the OCR / Screenshot Import screen:
     * a Wi-Fi QR code is used if present, otherwise the text in the picture is read.
     */
    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        // Opening the app again from the recent-apps list replays the old share intent: ignore it.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) listOf(uri) else emptyList()
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list ?: emptyList()
            }
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            vm.screen = Screen.Ocr
            vm.startBulk(uris)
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
                    is Screen.PhoneSave -> PhoneSaveScreen(vm)
                    is Screen.Update -> UpdateScreen(vm)
                    is Screen.Profile -> ProfileScreen(vm)
                    is Screen.Settings -> SettingsScreen(vm)
                }
            }
        }

        // Shown once at app start when GitHub has a newer build, until the user taps Later.
        // It is its own small composable, so a download's progress does not redraw the whole app.
        UpdatePopup(vm)
    }
}

@Composable
private fun UpdatePopup(vm: MainViewModel) {
    val update by vm.update.collectAsState()
    val info = update.available
    if (vm.showUpdatePopup && info != null) {
        AlertDialog(
            onDismissRequest = { vm.dismissUpdatePopup() },
            title = { Text("New version available") },
            text = {
                val mine = update.current?.versionName
                Text(
                    "Wi-Fi Vault ${info.versionName} is on GitHub." +
                        (if (mine != null) " You have $mine." else "") +
                        " Update now?"
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.updateFromPopup() }) { Text("Update now") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissUpdatePopup() }) { Text("Later") }
            }
        )
    }
}
