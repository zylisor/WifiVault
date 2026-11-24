package com.wifivault.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.Screen
import com.wifivault.app.core.WifiRecord
import java.util.UUID

/**
 * 7.5  Saved Wi-Fi: searchable list, favorites filter, and a choice between A-Z and time order.
 * The scroll position lives in the view model, so opening a record and pressing Back returns to
 * the same place in the list instead of jumping to the top.
 */
@Composable
fun SavedScreen(vm: MainViewModel) {
    val records by vm.records.collectAsState()
    var query by remember { mutableStateOf("") }
    var onlyFavorites by remember { mutableStateOf(false) }
    val sort = vm.savedSort

    val shown = remember(records, query, onlyFavorites, sort) {
        val q = query.trim().lowercase()
        val qMac = q.replace(":", "").replace("-", "")
        val filtered = records
            .filter { !onlyFavorites || it.favorite }
            .filter {
                q.isEmpty() ||
                    it.ssid.lowercase().contains(q) ||
                    it.pass.lowercase().contains(q) ||
                    it.wps.contains(q) ||
                    it.mac.lowercase().contains(q) ||
                    (qMac.isNotEmpty() && it.mac.replace(":", "").lowercase().contains(qMac))
            }
        if (sort == "az") {
            filtered.sortedWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) { if (it.ssid.isBlank()) "\uFFFF" else it.ssid }
            )
        } else {
            filtered.sortedByDescending { it.timestamp }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Saved Wi-Fi") { vm.goBack() }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search name, password, WPS or MAC") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = onlyFavorites,
                    onClick = { onlyFavorites = !onlyFavorites },
                    label = { Text("★ Favorites only") }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text("${shown.size} of ${records.size}", style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sort:", style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.width(8.dp))
                FilterChip(
                    selected = sort == "az",
                    onClick = { vm.chooseSavedSort("az") },
                    label = { Text("A–Z") }
                )
                Spacer(modifier = Modifier.width(8.dp))
                FilterChip(
                    selected = sort != "az",
                    onClick = { vm.chooseSavedSort("time") },
                    label = { Text("Time") }
                )
            }
            Button(
                onClick = { vm.screen = Screen.Detail(UUID.randomUUID().toString()) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("+ Add manually") }
        }

        if (shown.isEmpty()) {
            Text(
                text = if (records.isEmpty()) {
                    "Nothing saved yet. Use the Scanner, the QR Scanner, OCR import or Paste / Import to add Wi-Fi."
                } else {
                    "No records match your search."
                },
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        LazyColumn(
            state = vm.savedListState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
        ) {
            items(shown, key = { it.id }) { r ->
                RecordRow(
                    record = r,
                    onOpen = { vm.screen = Screen.Detail(r.id) },
                    onStar = { vm.toggleFavorite(r.id) }
                )
            }
        }
    }
}

@Composable
private fun RecordRow(record: WifiRecord, onOpen: () -> Unit, onStar: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (record.ssid.isBlank()) "(no name)" else record.ssid,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (record.pass.isNotBlank()) Text("PASS: ${record.pass}")
                if (record.wps.isNotBlank()) Text("WPS: ${record.wps}")
                if (record.mac.isNotBlank()) Text("MAC: ${record.mac}")
                Text(
                    "${record.source} · ${formatTime(record.timestamp)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            TextButton(onClick = onStar) { Text(if (record.favorite) "★" else "☆") }
        }
    }
}
