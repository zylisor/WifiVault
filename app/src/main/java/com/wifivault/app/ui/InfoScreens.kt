package com.wifivault.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.core.Sources
import com.wifivault.app.core.Feedback
import com.wifivault.app.data.BackupEntry
import com.wifivault.app.data.BackupManager
import com.wifivault.app.data.FileIo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/** 7.11  Settings: the same switches and backup tools as before, in the row style. */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val theme by vm.theme.collectAsState()
    val fill by vm.fillMissingWps.collectAsState()
    val merge by vm.mergeByNamePassword.collectAsState()
    val hide by vm.hidePasswords.collectAsState()
    val records by vm.records.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    var chooseTheme by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Automatic backup: folder, frequency, and the list of backups already in that folder.
    var folderVersion by remember { mutableIntStateOf(0) }
    val folderLabel = remember(folderVersion) { BackupManager.folderName(context) ?: "Not chosen yet" }
    var frequency by remember { mutableIntStateOf(BackupManager.getFrequencyHours(context)) }
    var backups by remember { mutableStateOf<List<BackupEntry>>(emptyList()) }
    var backupBusy by remember { mutableStateOf(false) }
    var lastBackupLabel by remember(folderVersion) {
        val t = BackupManager.lastBackupTime(context)
        mutableStateOf(if (t > 0) "Last backup: ${formatTime(t)}" else "No backup has been made yet.")
    }

    fun refreshBackups() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { BackupManager.listBackups(context) }
            backups = list
        }
    }

    androidx.compose.runtime.LaunchedEffect(folderVersion) { refreshBackups() }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            BackupManager.setFolder(context, uri)
            folderVersion++
            showToast(context, "Backup folder set.")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Settings") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingRow(
                title = "Theme",
                subtitle = "App appearance",
                trailingText = when (theme) {
                    "dark" -> "Dark"
                    "light" -> "Light"
                    else -> "System default"
                }
            ) { chooseTheme = true }

            SettingSwitchRow(
                title = "Skip duplicates",
                subtitle = "When importing networks",
                checked = merge,
                onChange = { vm.setMergeByNamePassword(it) }
            )

            SettingSwitchRow(
                title = "Fill missing WPS on same MAC",
                subtitle = "An old record with a MAC and no WPS gets the WPS from the new one",
                checked = fill,
                onChange = { vm.setFillMissingWps(it) }
            )

            SettingSwitchRow(
                title = "Hide passwords",
                subtitle = "Mask them on the home screen",
                checked = hide,
                onChange = { vm.setHidePasswords(it) }
            )

            SettingRow(
                title = "Check for updates",
                subtitle = "Uses internet only for this check"
            ) { vm.openUpdate() }

            Text(
                "Automatic backup",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Choose a folder, and Wi-Fi Vault will save a backup text file there on its own. " +
                            "Only the newest ${BackupManager.KEEP} backups are kept; the oldest one is deleted " +
                            "automatically when a new one is made. Android may delay this a little to save battery, " +
                            "especially in a battery-saving mode.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Folder: $folderLabel")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { folderLauncher.launch(null) }) {
                            Text(if (folderLabel == "Not chosen yet") "Choose folder" else "Change folder")
                        }
                        Button(
                            enabled = folderLabel != "Not chosen yet" && !backupBusy,
                            onClick = {
                                backupBusy = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { BackupManager.runBackupNow(context) }
                                    backupBusy = false
                                    folderVersion++
                                    showToast(
                                        context,
                                        if (ok) "Backup saved." else "Could not save a backup. Check the folder."
                                    )
                                }
                            }
                        ) { Text("Back up now") }
                    }
                    Text("How often", style = MaterialTheme.typography.titleSmall)
                    FrequencyOption("Off", 0, frequency) {
                        frequency = 0
                        BackupManager.setFrequencyHours(context, 0)
                    }
                    FrequencyOption("Every 12 hours", 12, frequency) {
                        frequency = 12
                        BackupManager.setFrequencyHours(context, 12)
                    }
                    FrequencyOption("Every 24 hours", 24, frequency) {
                        frequency = 24
                        BackupManager.setFrequencyHours(context, 24)
                    }
                    Text(lastBackupLabel, style = MaterialTheme.typography.bodySmall)
                }
            }

            Text(
                "Restore from a backup",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            if (folderLabel == "Not chosen yet") {
                Text(
                    "Choose a backup folder above first.",
                    style = MaterialTheme.typography.bodySmall
                )
            } else if (backups.isEmpty()) {
                Text(
                    "No backup files were found in that folder yet.",
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                for (entry in backups) {
                    BackupRow(vm = vm, entry = entry)
                }
            }
            OutlinedButton(onClick = { refreshBackups() }) { Text("Refresh this list") }

            SettingRow(
                title = "Delete all networks",
                subtitle = "This cannot be undone",
                danger = true,
                enabled = records.isNotEmpty()
            ) { confirmDelete = true }

            Text(
                "Wi-Fi Vault 2.2 · internet only for app updates · no ads · no tracking",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (chooseTheme) {
        AlertDialog(
            onDismissRequest = { chooseTheme = false },
            title = { Text("Theme") },
            text = {
                Column {
                    ThemeOption("System default", "system", theme) {
                        vm.setTheme("system")
                        chooseTheme = false
                    }
                    ThemeOption("Light", "light", theme) {
                        vm.setTheme("light")
                        chooseTheme = false
                    }
                    ThemeOption("Dark", "dark", theme) {
                        vm.setTheme("dark")
                        chooseTheme = false
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { chooseTheme = false }) { Text("Close") }
            }
        )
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
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = current == value, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun FrequencyOption(label: String, value: Int, current: Int, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = current == value, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** One backup file, with a button to restore it into the vault. */
@Composable
private fun BackupRow(vm: MainViewModel, entry: BackupEntry) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.name, style = MaterialTheme.typography.bodyMedium)
            Text(formatTime(entry.modified), style = MaterialTheme.typography.bodySmall)
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { FileIo.readText(context, entry.uri) }
                        busy = false
                        if (text == null) {
                            showToast(context, "Could not read this backup file.")
                        } else {
                            val result = vm.importText(text, Sources.NOTE)
                            showToast(context, Feedback.importMessage(result))
                        }
                    }
                }
            ) { Text("Restore this backup") }
        }
    }
}
