package com.wifivault.app.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.wifivault.app.MainViewModel
import com.wifivault.app.core.Fields
import com.wifivault.app.core.Feedback
import com.wifivault.app.core.Sources
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.scan.ScanItem
import com.wifivault.app.scan.WifiScanHelper

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private fun isLocationOn(context: Context): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return lm.isLocationEnabled
}

fun openAppSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = Uri.fromParts("package", context.packageName, null)
        context.startActivity(intent)
    } catch (e: Exception) {
        showToast(context, "Could not open the app settings.")
    }
}

/** 7.1  Live Wi-Fi scan. */
@Composable
fun ScannerScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val wifiManager = remember {
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }

    var items by remember { mutableStateOf<List<ScanItem>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    var hasPermission by remember { mutableStateOf(hasLocationPermission(context)) }
    var permissionDenied by remember { mutableStateOf(false) }
    val added = remember { mutableStateListOf<String>() }

    fun readResults() {
        try {
            items = wifiManager.scanResults
                .map { WifiScanHelper.toItem(it) }
                .sortedByDescending { it.level }
        } catch (e: SecurityException) {
            message = "Android did not allow reading the scan results. Check the Location permission."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (hasPermission) {
            permissionDenied = false
            message = "Permission allowed. Press Scan."
            readResults()
        } else {
            permissionDenied = true
            message = "Location permission was not allowed. Wi-Fi scanning needs Precise location."
        }
    }

    // Show the last results when the screen opens.
    LaunchedEffect(hasPermission) {
        if (hasPermission) readResults()
    }

    // Listen for finished scans.
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                if (hasLocationPermission(context)) readResults()
                message = if (updated) {
                    "Scan finished. ${items.size} networks found."
                } else {
                    "Showing older results. Android limits how often scans can run."
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("Scanner") { vm.goBack() }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Shows nearby Wi-Fi networks. Location must be switched ON for Android to allow Wi-Fi scanning. " +
                    "Android allows only about 4 scans every 2 minutes.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (!hasPermission) {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    } else if (!isLocationOn(context)) {
                        message = "Location is OFF. Swipe down from the top of the screen and switch Location ON."
                    } else if (!wifiManager.isWifiEnabled) {
                        message = "Wi-Fi is OFF. Switch Wi-Fi on first."
                    } else {
                        @Suppress("DEPRECATION")
                        val started = wifiManager.startScan()
                        if (started) {
                            message = "Scanning... this takes a few seconds."
                        } else {
                            message = "Scan was limited by Android (about 4 scans per 2 minutes). " +
                                "Showing the last results. Try again in a little while."
                            readResults()
                        }
                    }
                }
            ) { Text(if (hasPermission) "Scan" else "Allow location and scan") }

            if (permissionDenied) {
                OutlinedButton(onClick = { openAppSettings(context) }) { Text("Open app settings") }
            }
            if (message.isNotEmpty()) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (items.isEmpty() && hasPermission) {
            Text(
                "No results yet. Press Scan.",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
        ) {
            items(items) { item ->
                Card(modifier = Modifier.fillMaxWidth().vaultCardBorder()) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = if (item.ssid.isBlank()) "(hidden network)" else item.ssid,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            val detail = MaterialTheme.colorScheme.onSurfaceVariant
                            Text("MAC: ${item.bssid}", style = MaterialTheme.typography.bodySmall, color = detail)
                            Text("Signal: ${item.level} dBm", style = MaterialTheme.typography.bodySmall, color = detail)
                            Text(
                                "Channel ${item.channel} · ${item.frequency} MHz",
                                style = MaterialTheme.typography.bodySmall,
                                color = detail
                            )
                            Text("Security: ${item.security}", style = MaterialTheme.typography.bodySmall, color = detail)
                            Text(
                                if (item.wps) "WPS: supported (no PIN is shown)" else "WPS: not listed",
                                style = MaterialTheme.typography.bodySmall,
                                color = detail
                            )
                        }
                        OutlinedButton(
                            enabled = !added.contains(item.bssid),
                            onClick = {
                                // Name and MAC only: the scanner never knows a password or a PIN.
                                val record = WifiRecord(
                                    ssid = item.ssid,
                                    mac = Fields.parseMacValue(item.bssid),
                                    source = Sources.SCANNER
                                )
                                val counts = vm.addIncoming(listOf(record))
                                if (counts.first + counts.second == 0) {
                                    showToast(context, "Nothing was saved: this network has no name and no valid MAC.")
                                } else {
                                    added.add(item.bssid)
                                    showToast(context, Feedback.single(counts.first, counts.second))
                                }
                            }
                        ) { Text(if (added.contains(item.bssid)) "Added" else "Add to Vault") }
                    }
                }
            }
        }
    }
}
