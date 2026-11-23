package com.wifivault.app.scan

import android.net.wifi.ScanResult

data class ScanItem(
    val ssid: String,
    val bssid: String,
    val level: Int,
    val frequency: Int,
    val channel: Int,
    val security: String,
    val wps: Boolean
)

object WifiScanHelper {

    fun channelFor(freq: Int): Int {
        return when {
            freq == 2484 -> 14
            freq in 2412..2472 -> (freq - 2407) / 5
            freq in 5160..5885 -> (freq - 5000) / 5
            freq in 5955..7115 -> (freq - 5950) / 5
            else -> 0
        }
    }

    fun securityFor(capabilities: String): String {
        val c = capabilities.uppercase()
        val parts = ArrayList<String>()
        if (c.contains("WEP")) parts.add("WEP")
        if (c.contains("WPA-") || c.contains("[WPA]")) parts.add("WPA")
        val sae = c.contains("SAE") || c.contains("WPA3")
        val psk = c.contains("PSK")
        val rsn = c.contains("WPA2") || c.contains("RSN")
        if (rsn && !(sae && !psk && !c.contains("EAP"))) parts.add("WPA2")
        if (sae) parts.add("WPA3")
        if (c.contains("OWE")) parts.add("Enhanced Open")
        var text = if (parts.isEmpty()) "Open" else parts.joinToString("/")
        if (c.contains("EAP")) text += " (Enterprise)"
        return text
    }

    @Suppress("DEPRECATION")
    fun toItem(r: ScanResult): ScanItem {
        val caps = r.capabilities ?: ""
        return ScanItem(
            ssid = r.SSID ?: "",
            bssid = r.BSSID ?: "",
            level = r.level,
            frequency = r.frequency,
            channel = channelFor(r.frequency),
            security = securityFor(caps),
            wps = caps.uppercase().contains("WPS")
        )
    }
}
