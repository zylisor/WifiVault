package com.wifivault.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel

/** 7.10  An honest screen: Android does not let apps read saved Wi-Fi passwords. */
@Composable
fun MigrationScreen(vm: MainViewModel) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        Header("Wi-Fi Migration") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Android 10 and newer do not let any app read the Wi-Fi passwords saved in the phone " +
                    "unless the phone is rooted. This app does not pretend to. These are the real options:",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("1. Google backup / phone-to-phone transfer", style = MaterialTheme.typography.titleSmall)
            Text(
                "When you set up the new phone, choose to copy apps and data from the old phone or from " +
                    "your Google backup. Saved Wi-Fi networks are included.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("2. Share a QR code from the old phone", style = MaterialTheme.typography.titleSmall)
            Text(
                "On the old phone open Wi-Fi settings, tap a saved network and choose Share (QR code). " +
                    "Scan that QR code with this app's QR Scanner and the record is saved.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("3. Copy All, then Paste Import", style = MaterialTheme.typography.titleSmall)
            Text(
                "Use Copy All to Note, paste into your Notes app, and on the new phone paste it back " +
                    "with Paste / Import from Note.",
                style = MaterialTheme.typography.bodyMedium
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    } catch (e: Exception) {
                        showToast(context, "Could not open Wi-Fi settings.")
                    }
                }
            ) { Text("Open Wi-Fi settings") }
        }
    }
}

/** 7.11  Settings. */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val theme by vm.theme.collectAsState()
    val fill by vm.fillMissingWps.collectAsState()
    val records by vm.records.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Settings") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            ThemeOption("System default", "system", theme) { vm.setTheme("system") }
            ThemeOption("Light", "light", theme) { vm.setTheme("light") }
            ThemeOption("Dark", "dark", theme) { vm.setTheme("dark") }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Fill missing WPS on same MAC", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When an old record has a MAC but no WPS, and a new record has the same MAC and a WPS, " +
                            "update the old record instead of adding a new one.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = fill, onCheckedChange = { vm.setFillMissingWps(it) })
            }

            Text("Delete all records", style = MaterialTheme.typography.titleMedium)
            Text(
                "This removes every saved Wi-Fi record from the app. Use Copy All to Note first.",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(
                enabled = records.isNotEmpty(),
                onClick = { confirmDelete = true }
            ) { Text("Delete all (${records.size})") }

            Text(
                "Wi-Fi Vault 1.0 · no internet permission · no ads · no tracking",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all records?") },
            text = {
                Text(
                    "This cannot be undone. Did you use Copy All to Note first? " +
                        "Without a copy, these ${records.size} records will be lost."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteAll()
                    confirmDelete = false
                    showToast(context, "All records deleted.")
                }) { Text("Delete all") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ThemeOption(label: String, value: String, current: String, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = current == value, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
