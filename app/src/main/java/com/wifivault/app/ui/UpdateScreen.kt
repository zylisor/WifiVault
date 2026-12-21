package com.wifivault.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.data.UpdateManager

/**
 * Check for Update. Asks GitHub for the latest build of Wi-Fi Vault. When a newer build is there,
 * Update now downloads its APK and opens Android's installer; the user taps Install there.
 */
@Composable
fun UpdateScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val state by vm.update.collectAsState()
    val current = state.current ?: remember { UpdateManager.currentVersion(context) }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Check for Update") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Wi-Fi Vault ${current.versionName} (build ${current.versionCode})",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "The app asks GitHub for the latest version of Wi-Fi Vault. The internet is used only " +
                    "for this check and to download a new version. Everything else in the app works offline.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.checking && !state.downloading,
                onClick = { vm.checkForUpdate() }
            ) {
                Text(if (state.checking) "Checking..." else "Check for update")
            }
            if (state.message.isNotEmpty()) {
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
            }
            val info = state.available
            if (info != null) {
                Card(modifier = Modifier.fillMaxWidth().vaultCardBorder()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "New version ${info.versionName} (build ${info.versionCode})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Tap Update now. The app downloads the new APK from GitHub and opens " +
                                "Android's installer. Tap Install there to finish the update.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (state.downloading) {
                            Text(
                                if (state.progress >= 0) "Downloading... ${state.progress}%"
                                else "Downloading...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.downloading && !state.checking,
                            onClick = { vm.updateNow() }
                        ) {
                            Text(if (state.downloading) "Downloading..." else "Update now")
                        }
                    }
                }
            }
            Text(
                "If Android says the app was not installed, the APK on GitHub is signed with a " +
                    "different key than the app on this phone. In that case remove the old app, " +
                    "then install the APK from GitHub again. Your records are kept in backups and " +
                    "in Copy All to Note.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
