package com.wifivault.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.wifivault.app.MainViewModel
import com.wifivault.app.Screen
import com.wifivault.app.core.SavedSort
import com.wifivault.app.core.resolveRestoreIndex
import com.wifivault.app.core.WifiRecord
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 7.5  Saved Wi-Fi: searchable list, favorites filter, and a choice between A-Z and time order.
 * The scroll position lives in the view model, so opening a record and pressing Back returns to
 * the same place in the list instead of jumping to the top.
 */
@Composable
fun SavedScreen(vm: MainViewModel) {
    val records by vm.records.collectAsState()
    val query = vm.savedQuery
    val onlyFavorites = vm.savedOnlyFavorites
    val sort = vm.savedSort
    val reversed = vm.savedSortReversed
    val scope = rememberCoroutineScope()

    // Search and Favorites first, the sort last, so a filtered list is sorted too.
    val shown = remember(records, query, onlyFavorites, sort, reversed) {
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
        SavedSort.sort(filtered, sort, reversed)
    }

    // Coming back from a record: scroll to the record that was at the top (found by its id, so the
    // place is right even if the list changed meanwhile). This only does something when a record
    // was opened from this list; a fresh visit from the Menu has nothing to restore.
    LaunchedEffect(Unit) {
        val position = vm.takeSavedPosition() ?: return@LaunchedEffect
        val ids = shown.map { it.id }
        if (ids.isEmpty()) return@LaunchedEffect
        val index = resolveRestoreIndex(ids, position.recordId, position.index)
        val found = position.recordId != null && ids[index] == position.recordId
        vm.savedListState.scrollToItem(index, if (found) position.offset else 0)
    }

    // Remembers where the list is, then opens the record.
    fun openDetail(id: String) {
        val state = vm.savedListState
        val index = state.firstVisibleItemIndex
        vm.rememberSavedPosition(shown.getOrNull(index)?.id, state.firstVisibleItemScrollOffset, index)
        vm.screen = Screen.Detail(id)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Saved Wi-Fi has the same Sort button as Home, at the top right.
        Header(
            title = "Saved Wi-Fi",
            actions = {
                SortMenuButton(sort = sort, reversed = reversed) { mode, rev ->
                    vm.setSavedSort(mode, rev)
                    // A new order makes the old scroll position meaningless: start at the top.
                    scope.launch { vm.savedListState.scrollToItem(0) }
                }
            }
        ) { vm.goBack() }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    vm.updateSavedQuery(it)
                    // A different search is a different list: start at the top.
                    scope.launch { vm.savedListState.scrollToItem(0) }
                },
                label = { Text("Search name, password, WPS or MAC") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = onlyFavorites,
                    onClick = {
                        vm.updateSavedOnlyFavorites(!onlyFavorites)
                        scope.launch { vm.savedListState.scrollToItem(0) }
                    },
                    label = { Text("★ Favorites only") }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text("${shown.size} of ${records.size}", style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = { openDetail(UUID.randomUUID().toString()) },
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
                    onOpen = { openDetail(r.id) },
                    onStar = { vm.toggleFavorite(r.id) }
                )
            }
        }
    }
}

@Composable
private fun RecordRow(record: WifiRecord, onOpen: () -> Unit, onStar: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Clean row: only the network name and when it was saved. No password, WPS or MAC
            // lines here; tap the row to see the full record.
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (record.ssid.isBlank()) "(no name)" else record.ssid,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${record.source} · ${formatTime(record.timestamp)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onStar) { Text(if (record.favorite) "★" else "☆") }
        }
    }
}
