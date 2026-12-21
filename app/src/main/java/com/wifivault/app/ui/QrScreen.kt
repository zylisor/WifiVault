package com.wifivault.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.wifivault.app.MainViewModel
import com.wifivault.app.core.Feedback
import com.wifivault.app.core.Sources
import com.wifivault.app.core.WifiDetails
import com.wifivault.app.core.WifiQr
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.scan.ImageReader
import com.wifivault.app.scan.QrAnalyzer
import com.wifivault.app.scan.WifiConnector
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** One QR code the camera (or a picture) found. */
private data class Found(val raw: String, val fromImage: Boolean)

/** 7.2  QR Scanner: automatic detection, torch, pinch-to-zoom, select-photo result actions, batch mode. */
@Composable
fun QrScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val hasCameraHardware = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCamera = granted
        permissionDenied = !granted
    }

    var torchOn by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf(false) }
    var single by remember { mutableStateOf<Found?>(null) }
    // Wi-Fi details read from a Termux / scan screenshot picked with "Select photo".
    var ocrSingle by remember { mutableStateOf<WifiRecord?>(null) }
    // The same, when one picture holds several networks (a Notes list of Wi-Fi blocks).
    var ocrMany by remember { mutableStateOf<List<WifiRecord>>(emptyList()) }
    val batchList = remember { mutableStateListOf<Found>() }
    var status by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf("") }
    val cameraHolder = remember { mutableStateOf<Camera?>(null) }

    val handleFound: (String, Boolean) -> Unit = { raw, fromImage ->
        if (batch) {
            if (batchList.none { it.raw == raw }) batchList.add(Found(raw, fromImage))
        } else if (single == null) {
            single = Found(raw, fromImage)
        }
    }
    val currentHandler by rememberUpdatedState(handleFound)

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val reader = ImageReader(context)
                try {
                    // One decode and one QR look-up per picture; the text (a Termux / scan
                    // screenshot) is read only when the picture holds no QR code.
                    val photo = reader.readPhoto(uri)
                    val values = photo.qrValues.distinct()
                    if (values.isNotEmpty()) {
                        status = ""
                        // Several codes in one picture are listed like Batch mode (and can be saved
                        // together). A picture chosen on purpose replaces a result already showing.
                        if (values.size > 1) batch = true
                        single = null
                        ocrSingle = null
                        ocrMany = emptyList()
                        for (v in values) currentHandler(v, true)
                    } else {
                        val records = photo.records.filter { !it.isEmpty }
                        if (records.size == 1) {
                            status = ""
                            single = null
                            ocrMany = emptyList()
                            ocrSingle = records[0]
                        } else if (records.size > 1) {
                            status = ""
                            single = null
                            ocrSingle = null
                            ocrMany = records
                        } else {
                            status = "No QR code or Wi-Fi details were found in that picture."
                        }
                    }
                } catch (e: Exception) {
                    status = "Could not read that picture."
                } finally {
                    reader.close()
                }
            }
        }
    }

    // Turn the torch on or off whenever the switch or the camera changes.
    val cameraNow = cameraHolder.value
    LaunchedEffect(torchOn, cameraNow) {
        try {
            cameraNow?.cameraControl?.enableTorch(torchOn)
        } catch (e: Exception) {
            status = "The torch is not available on this camera."
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("QR Scanner") { vm.goBack() }

        // Top of the scan section: pick a WiFi QR code picture and connect to it.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = { galleryLauncher.launch(arrayOf("image/*")) }
            ) { Text("Select photo") }
            Text(
                "Pick a Wi-Fi QR code picture or a Termux screenshot. The app shows the details, then Connect, Copy Password, Share or Copy.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (!hasCameraHardware) {
            Text(
                "This phone has no camera. You can still scan a QR code from a picture.",
                modifier = Modifier.padding(16.dp)
            )
        } else if (!hasCamera) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("The camera permission is needed to scan QR codes live.")
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow camera")
                }
                if (permissionDenied) {
                    OutlinedButton(onClick = { openAppSettings(context) }) { Text("Open app settings") }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                CameraPreview(
                    cameraHolder = cameraHolder,
                    onCode = { raw -> currentHandler(raw, false) },
                    onError = { cameraError = it },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (cameraError.isNotEmpty()) {
            Text(cameraError, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (status.isNotEmpty()) {
            Text(status, modifier = Modifier.padding(horizontal = 16.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasCamera && cameraHolder.value?.cameraInfo?.hasFlashUnit() == true) {
                OutlinedButton(onClick = { torchOn = !torchOn }) {
                    Text(if (torchOn) "Torch: ON" else "Torch: OFF")
                }
            }
            Text("Batch")
            Switch(
                checked = batch,
                onCheckedChange = {
                    batch = it
                    single = null
                }
            )
        }

        if (hasCamera) {
            Text(
                "Point the camera at a QR code. It is detected automatically. Pinch to zoom.",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }

        // Result of a single scan.
        val result = single
        if (!batch && result != null) {
            ResultCard(vm = vm, found = result, onDone = { single = null })
        }

        // Wi-Fi details of a Termux / scan screenshot picked with "Select photo".
        val ocr = ocrSingle
        if (ocr != null) {
            OcrCard(vm = vm, record = ocr, onDone = { ocrSingle = null })
        }

        // One picture with several Wi-Fi blocks: every block is listed and saved together.
        val many = ocrMany
        if (many.isNotEmpty()) {
            OcrListCard(vm = vm, records = many, onDone = { ocrMany = emptyList() })
        }

        // Batch mode list.
        if (batch) {
            BatchPanel(vm = vm, list = batchList)
        }
    }
}

@Composable
private fun ResultCard(vm: MainViewModel, found: Found, onDone: () -> Unit) {
    val context = LocalContext.current
    val wifi = WifiQr.parse(found.raw)
    if (wifi != null) {
        val source = if (found.fromImage) Sources.IMAGE_QR else Sources.QR
        // One record per found code, kept across recompositions so Save is pressed only once.
        val record = remember(found) { wifi.toRecord(source) }
        WifiCard(vm = vm, record = record, qr = wifi, type = wifi.typeLabel(), hidden = wifi.hidden, onDone = onDone)
        return
    }
    Card(modifier = Modifier.fillMaxWidth().padding(16.dp).vaultCardBorder()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("This is not a Wi-Fi QR code", style = MaterialTheme.typography.titleMedium)
            Text(found.raw)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    copyText(context, found.raw)
                    showToast(context, "Copied.")
                }) { Text("Copy") }
                TextButton(onClick = onDone) { Text("Scan again") }
            }
        }
    }
}

/** A Wi-Fi record read from a Termux / scan screenshot (the picture had no QR code). */
@Composable
private fun OcrCard(vm: MainViewModel, record: WifiRecord, onDone: () -> Unit) {
    // The screenshot reader never tells the security type. A password means WPA; with no password
    // the type stays Unknown and Connect is refused with a message, never added as an open network.
    val qr = WifiQr(record.ssid, record.pass, "WPA", false)
    WifiCard(
        vm = vm,
        record = record,
        qr = qr,
        type = if (record.pass.isBlank()) "Unknown" else "WPA",
        hidden = false,
        onDone = onDone
    )
}

/**
 * The details when one picture holds several networks (for example a Notes list with one block
 * for each Wi-Fi). Every network is listed with the same lines as the single card and all of them
 * are saved together with Save All.
 */
@Composable
private fun OcrListCard(vm: MainViewModel, records: List<WifiRecord>, onDone: () -> Unit) {
    val context = LocalContext.current
    val pressed = remember(records) { BooleanArray(1) }
    var savedMessage by remember(records) { mutableStateOf<String?>(null) }
    Card(modifier = Modifier.fillMaxWidth().padding(16.dp).vaultCardBorder()) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Wi-Fi networks found: ${records.size}", style = MaterialTheme.typography.titleMedium)
            for ((index, record) in records.withIndex()) {
                val type = if (record.pass.isBlank()) "Unknown" else "WPA"
                Text("${index + 1}.", style = MaterialTheme.typography.titleSmall)
                for (line in WifiDetails.lines(record.ssid, type, record.pass, record.wps, record.mac)) {
                    Text(line)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    enabled = savedMessage == null,
                    onClick = {
                        if (!pressed[0]) {
                            pressed[0] = true
                            val counts = vm.addIncoming(records)
                            val message = Feedback.counts(counts.first, counts.second)
                            savedMessage = message
                            showToast(context, message)
                        }
                    }
                ) { Text(if (savedMessage == null) "Save All" else "Saved") }
                TextButton(onClick = onDone) { Text("Scan again") }
            }
            savedMessage?.let { Text(it) }
        }
    }
}

/**
 * The details card: network name, type, password (and PIN / MAC when known), then Connect, Copy
 * Password, Share, Copy, Save and Scan again. Connect opens Android's own "Connect to network?"
 * dialog, so the phone joins the network after one tap on Connect.
 */
@Composable
private fun WifiCard(
    vm: MainViewModel,
    record: WifiRecord,
    qr: WifiQr,
    type: String,
    hidden: Boolean,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    // Set the moment Save is pressed, so a second tap can never add the record again. The card
    // stays on screen with the real result, so the camera cannot re-open it for the same code.
    val pressed = remember(record) { BooleanArray(1) }
    var savedMessage by remember(record) { mutableStateOf<String?>(null) }
    val lines = WifiDetails.lines(record.ssid, type, record.pass, record.wps, record.mac)
    val details = lines.joinToString("\n")

    // Android shows its own "Connect to network?" dialog; the result comes back here.
    val connectLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            showToast(context, "Done. Your phone connects to this network now.")
        } else {
            showToast(context, "The network was not added.")
        }
    }

    Card(modifier = Modifier.fillMaxWidth().padding(16.dp).vaultCardBorder()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Wi-Fi network found", style = MaterialTheme.typography.titleMedium)
            for (line in lines) Text(line)
            if (hidden) Text("Hidden network")

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val (intent, problem) = WifiConnector.addNetworksIntent(qr)
                        if (intent == null) {
                            showToast(
                                context,
                                if (problem.isNotEmpty()) problem else "Could not connect to this Wi-Fi."
                            )
                        } else {
                            try {
                                connectLauncher.launch(intent)
                            } catch (e: Exception) {
                                showToast(context, "Could not open the Android connect dialog.")
                            }
                        }
                    }
                ) { Text("Connect") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (record.pass.isBlank()) {
                            showToast(context, "This network has no password.")
                        } else {
                            copyText(context, record.pass)
                            showToast(context, "Password copied.")
                        }
                    }
                ) { Text("Copy Password") }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { shareText(context, "Share Wi-Fi", details) }
                ) { Text("Share") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        copyText(context, details)
                        showToast(context, "Copied.")
                    }
                ) { Text("Copy") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = savedMessage == null,
                    onClick = {
                        if (!pressed[0]) {
                            pressed[0] = true
                            val counts = vm.addIncoming(listOf(record))
                            val message = Feedback.single(counts.first, counts.second)
                            savedMessage = message
                            showToast(context, message)
                        }
                    }
                ) { Text(if (savedMessage == null) "Save" else "Saved") }
                TextButton(onClick = onDone) { Text("Scan again") }
            }
            savedMessage?.let { Text(it) }
        }
    }
}

@Composable
private fun BatchPanel(vm: MainViewModel, list: MutableList<Found>) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val wifiCount = list.count { WifiQr.parse(it.raw) != null }
        Text(
            "Batch mode: ${list.size} codes found, $wifiCount are Wi-Fi.",
            style = MaterialTheme.typography.titleSmall
        )
        Column(
            modifier = Modifier
                .heightIn(max = 150.dp)
                .verticalScroll(rememberScrollState())
        ) {
            for (f in list) {
                val w = WifiQr.parse(f.raw)
                if (w != null) {
                    Text("Wi-Fi: ${w.ssid}" + if (w.pass.isBlank()) " (open)" else " / ${w.pass}")
                } else {
                    // A code that is not a Wi-Fi QR is never saved, but its text can be copied.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Other: ${f.raw.take(60)}", modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            copyText(context, f.raw)
                            showToast(context, "Copied.")
                        }) { Text("Copy") }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = wifiCount > 0,
                onClick = {
                    val records = ArrayList<com.wifivault.app.core.WifiRecord>()
                    for (f in list) {
                        val w = WifiQr.parse(f.raw) ?: continue
                        records.add(w.toRecord(if (f.fromImage) Sources.IMAGE_QR else Sources.QR))
                    }
                    if (records.isNotEmpty()) {
                        val counts = vm.addIncoming(records)
                        showToast(context, Feedback.counts(counts.first, counts.second))
                        list.clear()
                    }
                }
            ) { Text("Save All") }
            OutlinedButton(
                enabled = list.isNotEmpty(),
                onClick = { list.clear() }
            ) { Text("Clear") }
        }
    }
}

/** The live camera picture. It looks at every frame and reports QR codes by itself. */
@Composable
private fun CameraPreview(
    cameraHolder: MutableState<Camera?>,
    onCode: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier
) {
    val context = LocalContext.current
    val owner = remember { context.findActivity() }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }
    val currentOnCode by rememberUpdatedState(onCode)

    DisposableEffect(Unit) {
        onDispose {
            try {
                providerHolder[0]?.unbindAll()
            } catch (e: Exception) {
                // nothing to do
            }
            cameraHolder.value = null
            executor.shutdown()
            scanner.close()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            previewView.scaleType = PreviewView.ScaleType.FILL_CENTER

            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                try {
                    val provider = providerFuture.get()
                    providerHolder[0] = provider

                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor, QrAnalyzer(scanner) { code -> currentOnCode(code) })

                    provider.unbindAll()
                    cameraHolder.value = provider.bindToLifecycle(
                        owner!!,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                } catch (e: Exception) {
                    onError("The camera could not start. You can still use the Gallery button.")
                }
            }, ContextCompat.getMainExecutor(ctx))

            // Pinch to zoom.
            val detector = ScaleGestureDetector(
                ctx,
                object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean {
                        val cam = cameraHolder.value ?: return true
                        val zoom = cam.cameraInfo.zoomState.value ?: return true
                        val wanted = zoom.zoomRatio * detector.scaleFactor
                        val clamped = wanted.coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio)
                        cam.cameraControl.setZoomRatio(clamped)
                        return true
                    }
                }
            )
            previewView.setOnTouchListener { _, event ->
                detector.onTouchEvent(event)
                true
            }
            previewView
        }
    )
}
