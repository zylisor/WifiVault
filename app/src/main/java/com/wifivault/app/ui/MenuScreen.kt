package com.wifivault.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.Screen
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.SavedSort
import com.wifivault.app.core.WifiRecord

/**
 * Home (the main screen): the vault list itself (network name, password and Copy for every
 * record). The three-line menu button at the top LEFT opens the same menu as before (View profile,
 * Saved Wi-Fi, Scan nearby networks, QR scanner, Screenshot import, One-click save, Copy all to
 * note, Import from note, Move to a new phone, Settings). Below the title there is a search box,
 * a Sort button and a Select all button; the small Scan QR code button sits at the bottom right.
 */
@Composable
fun MenuScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val records by vm.records.collectAsState()
    val name by vm.profileName.collectAsState()
    val hide by vm.hidePasswords.collectAsState()
    val query = vm.homeQuery
    val sort = vm.savedSort
    val reversed = vm.savedSortReversed
    val selecting = vm.homeSelecting
    val selected = vm.homeSelected
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Search first, then the chosen order: the order applies to the list that is shown.
    val shown = remember(records, query, sort, reversed) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) records else records.filter { it.ssid.lowercase().contains(q) }
        SavedSort.sort(filtered, sort, reversed)
    }

    // Back leaves the selection instead of closing the app.
    BackHandler(enabled = selecting) { vm.exitHomeSelection() }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp)
        ) {
            Box(modifier = Modifier.align(Alignment.CenterStart)) {
                TextButton(
                    onClick = { menuOpen = true },
                    contentPadding = PaddingValues(10.dp)
                ) { HamburgerIcon() }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.width(244.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    menuOpen = false
                                    vm.screen = Screen.Profile
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ProfileAvatar(name = name, photoUri = "", size = 34.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1
                                    )
                                    Text("View profile", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        MenuBox("Saved Wi-Fi") { menuOpen = false; vm.openSaved() }
                        MenuBox("Scan nearby networks") { menuOpen = false; vm.screen = Screen.Scanner }
                        MenuBox("QR scanner") { menuOpen = false; vm.screen = Screen.Qr }
                        MenuBox("Screenshot import") { menuOpen = false; vm.screen = Screen.Ocr }
                        MenuBox("One-click save") { menuOpen = false; vm.screen = Screen.PhoneSave }
                        MenuBox("Copy all to note") { menuOpen = false; vm.screen = Screen.CopyAll }
                        MenuBox("Import from note") { menuOpen = false; vm.screen = Screen.Paste }
                        MenuBox("Move to a new phone") { menuOpen = false; vm.screen = Screen.Migration }
                        MenuBox("Settings") { menuOpen = false; vm.screen = Screen.Settings }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultLogo(size = 30.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Wi-Fi Vault",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        if (records.size == 1) "1 saved network" else "${records.size} saved networks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (records.isNotEmpty()) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.updateHomeQuery(it) },
                placeholder = { Text("Search networks", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            )
            if (selecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${selected.size} selected",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val ids = shown.map { it.id }
                        vm.setHomeSelected(if (selected.size == ids.size && ids.isNotEmpty()) emptyList() else ids)
                    }) {
                        Text(if (selected.size == shown.size && shown.isNotEmpty()) "Clear all" else "Select all")
                    }
                    TextButton(onClick = { vm.exitHomeSelection() }) { Text("Done") }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SortMenuButton(
                        sort = sort,
                        reversed = reversed,
                        modifier = Modifier.weight(1f)
                    ) { mode, rev -> vm.setSavedSort(mode, rev) }
                    OutlinedButton(
                        enabled = shown.isNotEmpty(),
                        onClick = { vm.startHomeSelection(shown.map { it.id }) }
                    ) { Text("Select all") }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (shown.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (records.isEmpty()) {
                        VaultLogo(size = 64.dp)
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                    Text(
                        if (records.isEmpty()) "Nothing saved yet" else "No networks match your search",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        if (records.isEmpty()) {
                            "Open the ☰ menu to scan nearby Wi-Fi, scan a QR code or import a " +
                                "screenshot, or tap Scan QR code."
                        } else {
                            "Try another name."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            } else {
                LazyColumn(
                    state = vm.homeListState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = if (selecting) 16.dp else 88.dp
                    )
                ) {
                    items(shown, key = { it.id }) { r ->
                        HomeRecordCard(
                            record = r,
                            hidePassword = hide,
                            selecting = selecting,
                            selected = r.id in selected,
                            onOpen = { vm.openDetailFromHome(r.id) },
                            onToggle = { vm.toggleHomeSelected(r.id) }
                        )
                    }
                }
            }

            // The small Scan QR code button, at the right bottom.
            if (!selecting && records.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    text = { Text("Scan QR code", style = MaterialTheme.typography.labelLarge) },
                    icon = {},
                    onClick = { vm.screen = Screen.Qr },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                        .height(48.dp),
                    shape = RoundedCornerShape(50),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 5.dp)
                )
            }
        }

        if (selecting) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 3.dp
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = selected.isNotEmpty(),
                        onClick = {
                            val picked = records.filter { it.id in selected }
                            if (picked.isEmpty()) {
                                showToast(context, "Nothing is selected.")
                            } else {
                                copyText(context, NoteParser.formatAll(picked))
                                showToast(context, "Copied ${picked.size} network(s).")
                            }
                        }
                    ) { Text("Copy") }
                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = selected.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        onClick = { confirmDelete = true }
                    ) { Text("Delete") }
                }
            }
        }
    }

    if (confirmDelete) {
        val count = selected.size
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete $count selected network(s)?") },
            text = { Text("This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteRecords(selected)
                    vm.exitHomeSelection()
                    confirmDelete = false
                    showToast(context, "Deleted $count network(s).")
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

/** One entry of the side panel: its own small rounded box, so every entry is separate. */
@Composable
private fun MenuBox(text: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

/** The three-line (hamburger) menu icon: three short rounded lines, drawn without any icon library. */
@Composable
private fun HamburgerIcon() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(modifier = Modifier.size(24.dp)) {
        val stroke = 2.4.dp.toPx()
        val w = size.width
        val h = size.height
        val gap = h / 5f
        for (i in -1..1) {
            val y = h / 2f + i * gap
            drawLine(color, Offset(w * 0.12f, y), Offset(w * 0.88f, y), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** One network on the home screen: name, password (masked when the setting is on) and Copy. */
@Composable
private fun HomeRecordCard(
    record: WifiRecord,
    hidePassword: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { if (selecting) onToggle() else onOpen() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (selecting) 6.dp else 16.dp,
                    end = 6.dp,
                    top = 10.dp,
                    bottom = 10.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selecting) {
                Checkbox(checked = selected, onCheckedChange = { onToggle() })
            }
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
            if (!selecting) {
                TextButton(onClick = { copyPassword(context, record) }) { Text("Copy") }
            }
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
