package com.wifivault.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.core.Csv
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.Feedback
import com.wifivault.app.core.Sources
import com.wifivault.app.data.FileIo
import kotlinx.coroutines.launch

/** 7.8  Copy All to Note: the main backup feature. */
@Composable
fun CopyAllScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val records by vm.records.collectAsState()
    val text = remember(records) { NoteParser.formatAll(records) }

    val txtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = FileIo.writeText(context, uri, text)
                showToast(context, if (ok) "Saved the .txt file." else "Could not save the file.")
            }
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = FileIo.writeText(context, uri, Csv.export(records))
                showToast(context, if (ok) "Saved the .csv file." else "Could not save the file.")
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Copy All to Note") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "${records.size} records. Copy them, then paste into your Notes app. " +
                    "This is your backup: if the app data is ever cleared, use Paste / Import to restore.",
                style = MaterialTheme.typography.bodyMedium
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = records.isNotEmpty(),
                onClick = {
                    copyText(context, text)
                    showToast(context, "Copied ${records.size} records. Now paste them into your Notes app.")
                }
            ) { Text("Copy All") }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = records.isNotEmpty(),
                    onClick = { txtLauncher.launch("wifi-vault-${fileStamp()}.txt") }
                ) { Text("Save .txt file") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = records.isNotEmpty(),
                    onClick = { csvLauncher.launch("wifi-vault-${fileStamp()}.csv") }
                ) { Text("Save .csv file") }
            }

            Text("Preview", style = MaterialTheme.typography.titleSmall)
            Text(
                if (text.isEmpty()) "Nothing saved yet." else text,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** 7.9  Paste / Import from Note: the restore path. */
@Composable
fun PasteScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = FileIo.readText(context, uri)
                if (content == null) {
                    showToast(context, "Could not read that file.")
                } else {
                    text = content
                    result = "File loaded. Press Import to add the records."
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Paste / Import from Note") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Paste your saved text here (SSID / PASS / WPS / MAC lines, one blank line between networks), " +
                    "or open a .txt / .csv file. It can handle hundreds of records at once.",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Notes text") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val clip = readClipboard(context)
                    if (clip.isEmpty()) {
                        showToast(context, "The clipboard is empty.")
                    } else {
                        text = clip
                        result = "Pasted. Press Import to add the records."
                    }
                }) { Text("Paste") }
                OutlinedButton(onClick = { openLauncher.launch(arrayOf("*/*")) }) { Text("Open file") }
                OutlinedButton(onClick = { text = ""; result = "" }) { Text("Clear") }
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = text.isNotBlank(),
                onClick = {
                    val r = vm.importText(text, Sources.NOTE)
                    result = Feedback.importMessage(r)
                }
            ) { Text("Import") }
            if (result.isNotEmpty()) {
                Text(result, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
