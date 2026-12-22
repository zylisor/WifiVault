package com.wifivault.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.core.content.ContextCompat
import com.wifivault.app.MainViewModel
import com.wifivault.app.core.PhoneSave
import com.wifivault.app.core.WifiConnectPlan
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.scan.PhoneLinkState
import com.wifivault.app.scan.WifiConnector
import kotlinx.coroutines.delay

private fun hasFineLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

/**
 * One-click save. The button sends every vault record that Android can add to the phone's own
 * "add network" dialog, five networks per dialog (the user confirms each dialog), so all of them
 * are saved in the phone's Wi-Fi settings > Saved networks. After that the screen lists the records
 * as Saved Wi-Fi (on the phone), Unsaved Wi-Fi and Unrecognized Wi-Fi. Saved networks can be
 * connected, reconnected and disconnected from here; Forget opens Wi-Fi settings, because Android
 * does not let apps forget a saved network.
 */
@Composable
fun PhoneSaveScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val records by vm.records.collectAsState()
    val savedOnPhone by vm.phoneSaved.collectAsState()
    val link by vm.phoneLink.state.collectAsState()

    val buckets = remember(records, savedOnPhone) { PhoneSave.buckets(records, savedOnPhone) }

    // "Select and save" shows the very same list as "Save all Wi-Fi" (buckets.plans: the
    // networks that are not on the phone yet); the user only picks which of them to save.

    var status by remember { mutableStateOf("") }
    var hasLocation by remember { mutableStateOf(hasFineLocation(context)) }
    var phoneSsid by remember { mutableStateOf("") }
    // The plans sent to the Android dialog, so its answer can be matched back to the network names.
    var pending by remember { mutableStateOf<List<WifiConnectPlan>>(emptyList()) }
    var forgetTarget by remember { mutableStateOf<WifiRecord?>(null) }
    // A "Save all" press may need several Android dialogs (five networks each): queue holds the
    // batches still waiting, toLaunch the batch to open next, runTotal / runDone count the whole press.
    var queue by remember { mutableStateOf<List<List<WifiConnectPlan>>>(emptyList()) }
    var toLaunch by remember { mutableStateOf<List<WifiConnectPlan>?>(null) }
    var running by remember { mutableStateOf(false) }
    var runTotal by remember { mutableStateOf(0) }
    var runDone by remember { mutableStateOf(0) }
    // Counts every "open the next Android dialog" request. The dialog opener waits on this count,
    // not on toLaunch, so clearing toLaunch cannot cancel the launch.
    var launchSeq by remember { mutableStateOf(0) }
    // "Select and save": true while the user picks networks, and the picked network names.
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Back while picking closes the picker instead of leaving the screen.
    BackHandler(enabled = selecting) {
        selecting = false
        picked = emptySet()
    }

    fun launchNext(batch: List<WifiConnectPlan>) {
        toLaunch = batch
        launchSeq += 1
    }

    fun refreshPhoneSsid() {
        phoneSsid = if (hasFineLocation(context)) vm.phoneLink.currentSsid() else ""
    }

    val addLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val plans = pending
        pending = emptyList()
        if (result.resultCode == Activity.RESULT_OK) {
            val ok = PhoneSave.savedFromCodes(WifiConnector.addResultCodes(result.data), plans.size)
            val saved = plans.filterIndexed { i, _ -> ok[i] }.map { it.ssid }
            vm.markPhoneSaved(saved)
            runDone += saved.size
            val rest = queue
            if (rest.isNotEmpty()) {
                // Android accepts at most five networks in one dialog: open the next one.
                launchNext(rest.first())
                queue = rest.drop(1)
                status = "Saved $runDone of $runTotal network(s) so far..."
            } else {
                status = when {
                    runTotal == 0 -> ""
                    runDone == runTotal -> "Saved $runDone of $runTotal network(s) on the phone."
                    runDone == 0 -> "Android did not save any of the $runTotal network(s)."
                    else -> "Saved $runDone of $runTotal network(s). The others were not saved."
                }
                running = false
            }
        } else {
            val done = runDone
            val total = runTotal
            queue = emptyList()
            toLaunch = null
            running = false
            status = if (done > 0) {
                "Stopped. Saved $done of $total network(s). The Android dialog was closed."
            } else {
                "Nothing was saved. The Android dialog was closed."
            }
        }
    }

    // Opens the next group of a save run in Android's add-network dialog.
    LaunchedEffect(launchSeq) {
        val batch = toLaunch ?: return@LaunchedEffect
        // Give the previous Android dialog time to close before opening the next one.
        delay(350)
        val (intent, problem) = WifiConnector.addNetworksIntent(batch)
        toLaunch = null
        if (intent == null) {
            queue = emptyList()
            running = false
            showToast(context, if (problem.isNotEmpty()) problem else "Could not open the Android save dialog.")
            return@LaunchedEffect
        }
        pending = batch
        try {
            addLauncher.launch(intent)
        } catch (e: Exception) {
            pending = emptyList()
            queue = emptyList()
            running = false
            showToast(context, "Could not open the Android save dialog.")
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasLocation = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        refreshPhoneSsid()
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshPhoneSsid() }

    LaunchedEffect(Unit) { refreshPhoneSsid() }
    LaunchedEffect(link.ssid, link.phase) {
        if (link.phase == PhoneLinkState.CONNECTED) refreshPhoneSsid()
    }

    /**
     * "Save all Wi-Fi": Android only lets an app add networks to the phone's own Saved Wi-Fi list
     * through its add-network dialog, and that dialog accepts at most five networks at a time.
     * So Save all opens Android's dialog again and again in groups of five, one after the other;
     * every group the user confirms is saved in Wi-Fi settings > Saved networks. Android 10 has no
     * add-network dialog, so there the networks are added as Wi-Fi Vault suggestions instead
     * (Android 10 does not show those in Saved Wi-Fi).
     */
    fun saveAll(plans: List<WifiConnectPlan>) {
        if (running) return
        if (plans.isEmpty()) return
        if (Build.VERSION.SDK_INT < 30) {
            val code = WifiConnector.addSuggestions(context, plans)
            if (PhoneSave.suggestionsSaved(code)) {
                // Suggestions are not saved networks, so these names stay in Unsaved Wi-Fi.
                status = "Android 10 cannot add networks to Saved Wi-Fi. Added all ${plans.size} " +
                    "network(s) as Wi-Fi Vault suggestions instead."
            } else {
                status = "Android 10 cannot add networks to Saved Wi-Fi. Add them in Wi-Fi settings."
            }
            return
        }
        val batches = PhoneSave.batches(plans)
        runTotal = plans.size
        runDone = 0
        queue = batches.drop(1)
        running = true
        status = ""
        launchNext(batches.first())
    }

    /** "Save on phone" on one row: Android's own add-network dialog for that one network. */
    fun saveOne(plan: WifiConnectPlan) {
        if (running) return
        runTotal = 1
        runDone = 0
        queue = emptyList()
        running = true
        status = ""
        launchNext(listOf(plan))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Header("One-Click Save") { vm.goBack() }

        if (selecting) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${picked.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    val all = buckets.plans.map { it.ssid }.toSet()
                    picked = if (picked.size == all.size) emptySet() else all
                }) {
                    Text(if (buckets.plans.isNotEmpty() && picked.size == buckets.plans.size) "Clear all" else "Select all")
                }
                TextButton(onClick = { selecting = false; picked = emptySet() }) { Text("Cancel") }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(16.dp)
            ) {
                if (buckets.plans.isEmpty()) {
                    item { EmptyLine("No Wi-Fi record can be saved on the phone.") }
                }
                items(buckets.plans, key = { "pick-" + it.ssid }) { plan ->
                    val checked = plan.ssid in picked
                    fun toggle() {
                        picked = if (checked) picked - plan.ssid else picked + plan.ssid
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .vaultCardBorder()
                            .clickable { toggle() }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { toggle() })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (plan.ssid.isBlank()) "(no name)" else plan.ssid,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (plan.pass.isNotBlank()) {
                                    Text(
                                        text = "PASS: ${plan.pass}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { selecting = false; picked = emptySet() }
                ) { Text("Cancel") }
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = picked.isNotEmpty() && !running,
                    onClick = {
                        val chosen = buckets.plans.filter { it.ssid in picked }
                        selecting = false
                        picked = emptySet()
                        saveAll(chosen)
                    }
                ) { Text("Save selected (${picked.size})") }
            }
        } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Save every Wi-Fi record from the app into your phone's own Saved Wi-Fi list. " +
                            "Save all Wi-Fi sends every network that is not on the phone yet; Select and " +
                            "save shows the same list with check boxes, so you can pick only the networks " +
                            "you want, then saves them the same way. Android's add-network dialog " +
                            "accepts at most five networks at a time, so the app opens it again and again " +
                            "in groups of five: confirm each dialog and all networks are saved in Wi-Fi " +
                            "settings > Saved networks. Keep the app open until the last dialog is done.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = buckets.plans.isNotEmpty() && !running,
                            onClick = { saveAll(buckets.plans) }
                        ) {
                            Text(
                                when {
                                    running -> "Saving..."
                                    buckets.plans.isEmpty() -> "Save all Wi-Fi"
                                    else -> "Save all Wi-Fi (${buckets.plans.size})"
                                }
                            )
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = buckets.plans.isNotEmpty() && !running,
                            onClick = { picked = emptySet(); selecting = true }
                        ) { Text("Select and save") }
                    }
                    if (records.isEmpty()) {
                        Text(
                            "No Wi-Fi records in the app yet. Add them first with the QR Scanner, OCR import or Paste / Import.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else if (buckets.plans.isEmpty() && buckets.unsaved.isEmpty()) {
                        Text(
                            "Every record that Android can add is already saved on the phone.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (status.isNotEmpty()) {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (link.message.isNotEmpty()) Text(link.message, style = MaterialTheme.typography.bodyMedium)
                    if (!hasLocation) {
                        OutlinedButton(onClick = {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }) { Text("Allow location to see the current Wi-Fi") }
                    } else if (phoneSsid.isNotEmpty()) {
                        Text("Phone is on Wi-Fi: $phoneSsid", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "Android does not let apps read every Wi-Fi saved on the phone, so Saved Wi-Fi here " +
                            "means networks this app saved on the phone through Android's add-network dialog. " +
                            "Connect and Reconnect use Android's network request: the phone stays on that Wi-Fi " +
                            "while Wi-Fi Vault asks for it, and lets go when you disconnect or leave the app. " +
                            "Android does not let apps forget a saved network, so Forget opens Wi-Fi settings: " +
                            "tap the network there, tap Forget, come back here, then tap \"I forgot it\".",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item { SectionTitle("Saved Wi-Fi (${buckets.saved.size})") }
            if (buckets.saved.isEmpty()) {
                item { EmptyLine("Nothing saved on the phone yet. Press \"Save all Wi-Fi\" or \"Select and save\".") }
            } else {
                items(buckets.saved, key = { "saved-" + it.id }) { r ->
                    val plan = PhoneSave.plan(r).plan
                    if (plan != null) {
                        SavedPhoneRow(
                            record = r,
                            plan = plan,
                            link = link,
                            phoneSsid = phoneSsid,
                            onConnect = { vm.phoneLink.connect(plan) },
                            onDisconnect = { vm.phoneLink.disconnect() },
                            onForget = { forgetTarget = r }
                        )
                    }
                }
            }

            item { SectionTitle("Unsaved Wi-Fi (${buckets.unsaved.size})") }
            if (buckets.unsaved.isEmpty()) {
                item {
                    EmptyLine(
                        if (records.isEmpty()) "No records yet."
                        else "Every network that Android can save is on the phone."
                    )
                }
            } else {
                items(buckets.unsaved, key = { "unsaved-" + it.id }) { r ->
                    val plan = PhoneSave.plan(r).plan
                    if (plan != null) {
                        UnsavedPhoneRow(
                            record = r,
                            link = link,
                            onSave = { saveOne(plan) },
                            onConnect = { vm.phoneLink.connect(plan) },
                            onDisconnect = { vm.phoneLink.disconnect() }
                        )
                    }
                }
            }

            item { SectionTitle("Unrecognized Wi-Fi (${buckets.unrecognized.size})") }
            if (buckets.unrecognized.isEmpty()) {
                item { EmptyLine("No unrecognized records.") }
            } else {
                items(buckets.unrecognized, key = { "unknown-" + it.record.id }) { u ->
                    Card(modifier = Modifier.fillMaxWidth().vaultCardBorder()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (u.record.ssid.isBlank()) "(no name)" else u.record.ssid,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (u.record.pass.isNotBlank()) Text("PASS: ${u.record.pass}")
                            Text(u.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        }
    }

    val target = forgetTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { forgetTarget = null },
            title = { Text("Forget ${target.ssid}?") },
            text = {
                                    Text(
                    "Android does not let apps forget a saved network: tap \"Open Wi-Fi settings\", " +
                        "tap ${target.ssid}, tap Forget, come back here, then tap \"I forgot it\"."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        settingsLauncher.launch(Intent(Settings.ACTION_WIFI_SETTINGS))
                    } catch (e: Exception) {
                        showToast(context, "Could not open Wi-Fi settings.")
                    }
                }) { Text("Open Wi-Fi settings") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { forgetTarget = null }) { Text("Cancel") }
                    TextButton(onClick = {
                        vm.forgetPhoneNetwork(target)
                        forgetTarget = null
                        status = "${target.ssid} moved to Unsaved Wi-Fi."
                        refreshPhoneSsid()
                    }) { Text("I forgot it") }
                }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp)
    )
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall)
}

/** A network the app saved on the phone: Connect / Reconnect / Disconnect, and Forget. */
@Composable
private fun SavedPhoneRow(
    record: WifiRecord,
    plan: WifiConnectPlan,
    link: PhoneLinkState,
    phoneSsid: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onForget: () -> Unit
) {
    val mine = link.ssid == record.ssid
    val connectedHere = mine && link.phase == PhoneLinkState.CONNECTED
    val connectingHere = mine && link.phase == PhoneLinkState.CONNECTING
    Card(modifier = Modifier.fillMaxWidth().vaultCardBorder()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (record.ssid.isBlank()) "(no name)" else record.ssid,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (record.pass.isNotBlank()) {
                Text(
                    "PASS: ${record.pass}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (connectedHere) Text("Connected from this app", style = MaterialTheme.typography.bodySmall)
            if (connectingHere) Text("Connecting...", style = MaterialTheme.typography.bodySmall)
            if (!connectedHere && phoneSsid.isNotEmpty() && phoneSsid == record.ssid) {
                Text("Phone is on this Wi-Fi now", style = MaterialTheme.typography.bodySmall)
            }
            if (connectedHere) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onDisconnect) { Text("Disconnect") }
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onConnect) { Text("Reconnect") }
                }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = onForget) { Text("Forget") }
            } else if (connectingHere) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onDisconnect) { Text("Cancel") }
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onForget) { Text("Forget") }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(modifier = Modifier.weight(1f), onClick = onConnect) { Text("Connect") }
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onForget) { Text("Forget") }
                }
            }
        }
    }
}

/** A record that can still be saved on the phone: Save (one Android dialog) or Connect. */
@Composable
private fun UnsavedPhoneRow(
    record: WifiRecord,
    link: PhoneLinkState,
    onSave: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val mine = link.ssid == record.ssid
    val connectedHere = mine && link.phase == PhoneLinkState.CONNECTED
    val connectingHere = mine && link.phase == PhoneLinkState.CONNECTING
    Card(modifier = Modifier.fillMaxWidth().vaultCardBorder()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (record.ssid.isBlank()) "(no name)" else record.ssid,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (record.pass.isNotBlank()) {
                Text(
                    "PASS: ${record.pass}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (connectedHere) Text("Connected from this app", style = MaterialTheme.typography.bodySmall)
            if (connectingHere) Text("Connecting...", style = MaterialTheme.typography.bodySmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(modifier = Modifier.weight(1f), onClick = onSave) { Text("Save on phone") }
                when {
                    connectedHere -> OutlinedButton(modifier = Modifier.weight(1f), onClick = onDisconnect) {
                        Text("Disconnect")
                    }
                    connectingHere -> OutlinedButton(modifier = Modifier.weight(1f), onClick = onDisconnect) {
                        Text("Cancel")
                    }
                    else -> OutlinedButton(modifier = Modifier.weight(1f), onClick = onConnect) {
                        Text("Connect")
                    }
                }
            }
        }
    }
}
