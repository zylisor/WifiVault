package com.wifivault.app.ui

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.core.NoteSync
import com.wifivault.app.core.Feedback
import com.wifivault.app.core.ManualEntry
import com.wifivault.app.core.Sources
import com.wifivault.app.core.WifiQr
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.scan.QrImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val qrColorNames = listOf("Black", "Blue", "Green", "Red")
private val qrColorValues = listOf("#000000", "#0D47A1", "#1B5E20", "#B71C1C")

/** 7.5 details, 7.6 add network to phone, 7.7 QR generator. */
@Composable
fun DetailScreen(vm: MainViewModel, id: String) {
    val context = LocalContext.current
    val records by vm.records.collectAsState()
    val existing = records.firstOrNull { it.id == id }

    var ssid by remember(id) { mutableStateOf(existing?.ssid ?: "") }
    var pass by remember(id) { mutableStateOf(existing?.pass ?: "") }
    var wps by remember(id) { mutableStateOf(existing?.wps ?: "") }
    var mac by remember(id) { mutableStateOf(existing?.mac ?: "") }
    var notes by remember(id) { mutableStateOf(existing?.notes ?: vm.takePendingNotes()) }
    // What the page looked like when it was opened: tells "the user changed it" from "it was already so".
    val opened = remember(id) { existing }
    val openNotes = remember(id) { notes }
    // The picture this record was read from: the one just picked, or the one saved with it.
    val pickedUri by remember(id) { mutableStateOf(vm.takePendingImage()) }
    val pictureUri by remember(id) {
        mutableStateOf(
            pickedUri ?: existing?.imageUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        )
    }
    val pictureName by remember(id) {
        mutableStateOf(
            if (pickedUri != null) vm.takePendingImageName() else existing?.imageName ?: ""
        )
    }
    var favorite by remember(id) { mutableStateOf(existing?.favorite ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var colorIndex by remember { mutableStateOf(0) }

    val addLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            showToast(context, "Done. Check your Wi-Fi settings to see the network.")
        } else {
            showToast(context, "The network was not added.")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header(if (existing == null) "New Wi-Fi record" else "Wi-Fi details") { vm.goBack() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = ssid, onValueChange = { ssid = it },
                label = { Text("SSID (network name)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = pass, onValueChange = { pass = it },
                label = { Text("Password") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = wps, onValueChange = { wps = it },
                label = { Text("WPS PIN (digits only)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = mac, onValueChange = { mac = it },
                label = { Text("MAC, like AA:BB:CC:DD:EE:FF") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = notes, onValueChange = { notes = it },
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth()
            )
            FilterChip(
                selected = favorite,
                onClick = { favorite = !favorite },
                label = { Text(if (favorite) "★ Favorite" else "☆ Not a favorite") }
            )
            if (existing != null) {
                Text(
                    "Source: ${existing.source} · ${formatTime(existing.timestamp)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (pictureUri != null) {
                SourceImage(uri = pictureUri!!, name = pictureName, isNew = existing == null)
            }

            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    // Fields first, then any valid value typed only in the four-line Notes block;
                    // the Notes are rewritten from the final fields, so the two can never disagree.
                    val submission = ManualEntry.submit(
                        ssid = ssid, pass = pass, wps = wps, mac = mac,
                        notes = notes, openNotes = openNotes,
                        savedSsid = opened?.ssid ?: "", savedPass = opened?.pass ?: "",
                        savedWps = opened?.wps, savedMac = opened?.mac ?: ""
                    )
                    val problem = submission.error
                    if (problem != null) {
                        showToast(context, problem)
                    } else {
                        val base = existing ?: WifiRecord(id = id, source = Sources.MANUAL)
                        val updated = base.copy(
                            ssid = submission.ssid,
                            pass = submission.pass,
                            wps = submission.wps,
                            mac = submission.mac,
                            notes = submission.notes,
                            favorite = favorite,
                            imageUri = pictureUri?.toString() ?: "",
                            imageName = pictureName
                        )
                        val result = vm.saveRecord(updated)
                        val refused = NoteSync.rejectedMessage(submission.rejected)
                        showToast(context, (Feedback.manual(result) + " " + refused).trim())
                        vm.goBack()
                    }
                }
            ) { Text("Save") }

            val canAdd = ssid.isNotBlank() && pass.isNotBlank()
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = canAdd,
                onClick = {
                    if (Build.VERSION.SDK_INT < 30) {
                        showToast(
                            context,
                            "Adding a network from an app needs Android 11 or newer. Use Wi-Fi settings instead."
                        )
                    } else {
                        try {
                            val suggestion = WifiNetworkSuggestion.Builder()
                                .setSsid(ssid.trim())
                                .setWpa2Passphrase(pass.trim())
                                .build()
                            val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                            intent.putParcelableArrayListExtra(
                                Settings.EXTRA_WIFI_NETWORK_LIST,
                                arrayListOf(suggestion)
                            )
                            addLauncher.launch(intent)
                        } catch (e: Exception) {
                            showToast(
                                context,
                                "Could not add this network. A WPA2 password needs 8 to 63 characters."
                            )
                        }
                    }
                }
            ) { Text("Add network to phone") }
            if (!canAdd) {
                Text(
                    "Add network to phone needs both a name and a password.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = ssid.isNotBlank(),
                onClick = { showQr = !showQr }
            ) { Text(if (showQr) "Hide Wi-Fi QR" else "Generate Wi-Fi QR") }

            if (showQr && ssid.isNotBlank()) {
                val bitmap = remember(ssid, pass, colorIndex) {
                    QrImage.generate(
                        WifiQr.build(ssid.trim(), pass.trim()),
                        640,
                        Color.parseColor(qrColorValues[colorIndex])
                    )
                }
                Text("QR color", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in qrColorNames.indices) {
                        FilterChip(
                            selected = colorIndex == i,
                            onClick = { colorIndex = i },
                            label = { Text(qrColorNames[i]) }
                        )
                    }
                }
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Wi-Fi QR code",
                    modifier = Modifier.size(280.dp)
                )
                Text(
                    "Another phone can scan this QR code to connect.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(onClick = {
                    try {
                        QrImage.share(context, bitmap)
                    } catch (e: Exception) {
                        showToast(context, "Could not share the QR image.")
                    }
                }) { Text("Share QR as image") }
            }

            if (existing != null) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { confirmDelete = true }
                ) { Text("Delete this record") }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this record?") },
            text = { Text("This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(id)
                    confirmDelete = false
                    vm.goBack()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * The picture this record was read from, shown just above the Save button. When the user has
 * deleted that picture in the meantime, the record says so instead of showing an empty box.
 */
@Composable
private fun SourceImage(uri: Uri, name: String, isNew: Boolean) {
    val context = LocalContext.current
    // The picture is decoded in the background, so opening a record never stutters on the UI thread.
    var loaded by remember(uri) { mutableStateOf(false) }
    val picture by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { decodePicture(context.applicationContext, uri) }
        loaded = true
    }

    Text(
        if (name.isNotBlank()) "Source image: $name" else "Source image",
        style = MaterialTheme.typography.titleSmall
    )
    val bmp = picture
    if (!loaded) {
        Text(
            "Loading picture...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else if (bmp == null) {
        Text("Image source deleted", style = MaterialTheme.typography.bodyMedium)
        Text(
            "The picture this record was read from is no longer on the phone. " +
                "The saved details above are not affected.",
            style = MaterialTheme.typography.bodySmall
        )
    } else {
        var zoom by remember(uri) { mutableStateOf(1f) }
        var shift by remember(uri) { mutableStateOf(Offset.Zero) }
        var boxSize by remember(uri) { mutableStateOf(IntSize.Zero) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { boxSize = it }
                .pointerInput(uri) {
                    // Two fingers zoom and drag the picture; one finger still scrolls the form.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.filter { it.pressed }
                            if (fingers.size >= 2) {
                                val next = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                                val pan = event.calculatePan()
                                val maxX = boxSize.width * (next - 1f) / 2f
                                val maxY = boxSize.height * (next - 1f) / 2f
                                zoom = next
                                shift = if (next <= 1f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        (shift.x + pan.x).coerceIn(-maxX, maxX),
                                        (shift.y + pan.y).coerceIn(-maxY, maxY)
                                    )
                                }
                                fingers.forEach { it.consume() }
                            }
                        }
                    }
                }
        ) {
            Image(
                bitmap = bmp,
                contentDescription = "The picture this record was read from",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = shift.x
                        translationY = shift.y
                    }
            )
        }
        Text(
            if (zoom > 1f) {
                "Zoomed ${"%.1f".format(zoom)}x. Drag with two fingers to move around."
            } else {
                "Pinch the picture with two fingers to zoom in on the details."
            },
            style = MaterialTheme.typography.bodySmall
        )
        if (zoom > 1f) {
            TextButton(onClick = {
                zoom = 1f
                shift = Offset.Zero
            }) { Text("Reset zoom") }
        }
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                try {
                    val intent = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(intent)
                } catch (e: Exception) {
                    showToast(context, "Could not open this picture. It may no longer be available.")
                }
            }
        ) { Text("Open full picture") }
        Text(
            if (isNew) "Read the details from the picture, then type them below."
            else "Check the details against the picture, then Save any change.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** Loads the picture, scaled down so a large screenshot does not use much memory. */
private fun decodePicture(context: android.content.Context, uri: Uri): ImageBitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        null
    } else {
        var sample = 1
        while (bounds.outWidth / sample > MAX_PICTURE_SIDE || bounds.outHeight / sample > MAX_PICTURE_SIDE) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)?.asImageBitmap()
        }
    }
} catch (e: Exception) {
    null
}

private const val MAX_PICTURE_SIDE = 1600
