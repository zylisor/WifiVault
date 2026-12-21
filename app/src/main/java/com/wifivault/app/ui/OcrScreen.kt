package com.wifivault.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wifivault.app.FailedImage
import com.wifivault.app.MainViewModel
import kotlinx.coroutines.launch

/** 7.3 and 7.4  Screenshot import, including whole folders of 200-300+ images. */
@Composable
fun OcrScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bulk by vm.bulk.collectAsState()

    val filesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.startBulk(uris)
    }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                showToast(context, "Looking for images in the folder...")
                val list = vm.listImages(uri)
                if (list.isEmpty()) {
                    showToast(context, "No images were found in that folder.")
                } else {
                    vm.startBulk(list)
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("OCR / Screenshot Import") { vm.goBack() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Pick screenshots of your own Wi-Fi settings, router label, or Notes app. If a picture holds " +
                    "a Wi-Fi QR code it is used; otherwise the plain SSID / PASS / WPS / MAC text in the " +
                    "picture is read. Images are processed one at a time and saved every 25 images. Keep the " +
                    "app open while it runs. You can also share pictures here directly from Google Photos, " +
                    "Gallery or Files using the Share button in those apps.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Tip: for 100 or more images, use \"Pick a folder\". The phone's picture picker limits how many " +
                    "pictures can be chosen at once.",
                style = MaterialTheme.typography.bodySmall
            )

            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !bulk.running,
                onClick = { folderLauncher.launch(null) }
            ) { Text("Pick a folder of screenshots") }
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !bulk.running,
                onClick = { filesLauncher.launch(arrayOf("image/*")) }
            ) { Text("Pick image files") }

            if (bulk.total > 0) {
                LinearProgressIndicator(
                    progress = { if (bulk.total == 0) 0f else bulk.done.toFloat() / bulk.total.toFloat() },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "${bulk.done} / ${bulk.total} images" +
                        if (bulk.running) " (working...)" else if (bulk.finished) " (finished)" else "",
                    style = MaterialTheme.typography.titleMedium
                )
                Text("New: ${bulk.added}")
                Text("Updated: ${bulk.updated}")
                Text("No info found: ${bulk.noInfo}")
                Text("Failed: ${bulk.failed}")

                if (bulk.running) {
                    OutlinedButton(onClick = { vm.stopBulk() }) { Text("Stop") }
                }

                if (bulk.noInfoItems.isNotEmpty()) {
                    ReviewSection(
                        vm = vm,
                        title = "No Wi-Fi info was found in these pictures (${bulk.noInfoItems.size})",
                        hint = "The picture opened fine, but no SSID, password, WPS or MAC text was recognized. " +
                            "Open it to look, then add the details yourself if you can read them.",
                        items = bulk.noInfoItems
                    )
                }
                if (bulk.failedItems.isNotEmpty()) {
                    ReviewSection(
                        vm = vm,
                        title = "These pictures could not be opened or read (${bulk.failedItems.size})",
                        hint = "Something went wrong while reading the picture itself.",
                        items = bulk.failedItems
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewSection(vm: MainViewModel, title: String, hint: String, items: List<FailedImage>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(hint, style = MaterialTheme.typography.bodySmall)
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (item in items) {
                FailedImageRow(vm = vm, item = item)
            }
        }
    }
}

@Composable
private fun FailedImageRow(vm: MainViewModel, item: FailedImage) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth().vaultCardBorder()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.name, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW)
                        intent.setDataAndType(item.uri, "image/*")
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        showToast(context, "Could not open this picture. It may no longer be available.")
                    }
                }) { Text("View picture") }
                Button(onClick = { vm.openManualAddFor(item) }) { Text("Add manually") }
            }
        }
    }
}
