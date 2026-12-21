package com.wifivault.app.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.Screen
import com.wifivault.app.core.WifiRecord

/**
 * Home: the vault list itself (network name, password and Copy for every record), the "⋮" menu
 * that opens every other screen of the app, and the Scan QR code button at the bottom.
 * Every entry of the old menu is still in the "⋮" menu and opens the same screen as before.
 */
@Composable
fun MenuScreen(vm: MainViewModel) {
    val records by vm.records.collectAsState()
    val name by vm.profileName.collectAsState()
    val hide by vm.hidePasswords.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Wi-Fi Vault", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${records.size} saved networks",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                TextButton(onClick = { menuOpen = true }) {
                    Text("⋮", style = MaterialTheme.typography.headlineMedium)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(name, style = MaterialTheme.typography.titleMedium)
                                Text("View profile", style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        leadingIcon = { ProfileAvatar(name = name, photoUri = "", size = 40.dp) },
                        onClick = {
                            menuOpen = false
                            vm.screen = Screen.Profile
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Saved Wi-Fi") },
                        onClick = { menuOpen = false; vm.openSaved() }
                    )
                    DropdownMenuItem(
                        text = { Text("Scan nearby networks") },
                        onClick = { menuOpen = false; vm.screen = Screen.Scanner }
                    )
                    DropdownMenuItem(
                        text = { Text("QR scanner") },
                        onClick = { menuOpen = false; vm.screen = Screen.Qr }
                    )
                    DropdownMenuItem(
                        text = { Text("Screenshot import") },
                        onClick = { menuOpen = false; vm.screen = Screen.Ocr }
                    )
                    DropdownMenuItem(
                        text = { Text("One-click save") },
                        onClick = { menuOpen = false; vm.screen = Screen.PhoneSave }
                    )
                    DropdownMenuItem(
                        text = { Text("Copy all to note") },
                        onClick = { menuOpen = false; vm.screen = Screen.CopyAll }
                    )
                    DropdownMenuItem(
                        text = { Text("Import from note") },
                        onClick = { menuOpen = false; vm.screen = Screen.Paste }
                    )
                    DropdownMenuItem(
                        text = { Text("Move to a new phone") },
                        onClick = { menuOpen = false; vm.screen = Screen.Migration }
                    )
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        onClick = { menuOpen = false; vm.screen = Screen.Settings }
                    )
                }
            }
        }

        if (records.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Nothing saved yet", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Open the ⋮ menu to scan nearby Wi-Fi, scan a QR code or import a screenshot, " +
                        "or tap Scan QR code below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(16.dp)
            ) {
                items(records, key = { it.id }) { r ->
                    HomeRecordCard(
                        record = r,
                        hidePassword = hide,
                        onOpen = { vm.openDetailFromHome(r.id) }
                    )
                }
            }
        }

        Button(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            onClick = { vm.screen = Screen.Qr }
        ) { Text("Scan QR code") }
    }
}

/** One network on the home screen: name, password (masked when the setting is on) and Copy. */
@Composable
private fun HomeRecordCard(record: WifiRecord, hidePassword: Boolean, onOpen: () -> Unit) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (record.ssid.isBlank()) "(no name)" else record.ssid,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        record.pass.isBlank() -> "(no password)"
                        hidePassword -> "••••••••"
                        else -> record.pass
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { copyPassword(context, record) }) { Text("Copy") }
        }
    }
}

/** The Copy button on the home screen: copies only the password of the network. */
private fun copyPassword(context: Context, record: WifiRecord) {
    if (record.pass.isBlank()) {
        showToast(context, "No password is saved for this network.")
        return
    }
    copyText(context, record.pass)
    showToast(context, "Password copied.")
}
