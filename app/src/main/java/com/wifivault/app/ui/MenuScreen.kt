package com.wifivault.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wifivault.app.MainViewModel
import com.wifivault.app.Screen

@Composable
fun MenuScreen(vm: MainViewModel) {
    val records by vm.records.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Wi-Fi Vault", style = MaterialTheme.typography.headlineMedium)
        Text(
            "${records.size} saved networks · works fully offline",
            style = MaterialTheme.typography.bodyMedium
        )

        MenuCard("Scanner", "Scan nearby Wi-Fi networks") { vm.screen = Screen.Scanner }
        MenuCard("QR Scanner", "Scan a Wi-Fi QR code with the camera or from a picture") { vm.screen = Screen.Qr }
        MenuCard("OCR / Screenshot Import", "Read Wi-Fi info from screenshots, one or hundreds") { vm.screen = Screen.Ocr }
        MenuCard("Saved Wi-Fi", "Search, edit, favorite, make QR codes") { vm.openSaved() }
        MenuCard("One-Click Save", "Save all Wi-Fi on the phone, then connect, reconnect, disconnect or forget") { vm.screen = Screen.PhoneSave }
        MenuCard("Copy All to Note", "Copy every record as text, or save a .txt / .csv file") { vm.screen = Screen.CopyAll }
        MenuCard("Paste / Import from Note", "Restore records from text or a file") { vm.screen = Screen.Paste }
        MenuCard("Wi-Fi Migration", "How to move your Wi-Fi to a new phone") { vm.screen = Screen.Migration }
        MenuCard("Check for Update", "Check GitHub for a new version of Wi-Fi Vault") { vm.openUpdate() }
        MenuCard("Settings", "Theme, duplicate option, delete all") { vm.screen = Screen.Settings }
    }
}

@Composable
fun MenuCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
