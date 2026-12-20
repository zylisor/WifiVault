package com.wifivault.app.scan

import android.content.Intent
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import com.wifivault.app.core.WifiConnect
import com.wifivault.app.core.WifiQr

/**
 * Asks Android to add the network of a Wi-Fi QR code and connect to it. Android 10 and newer do
 * not let an app connect to Wi-Fi by itself, so this opens Android's own "Connect to network?"
 * dialog: the user taps Connect once and the phone joins the network.
 */
object WifiConnector {

    /** Android 10 (API 29) has no add-network dialog; Android 11 (API 30) added it. */
    const val OLD_ANDROID_MESSAGE =
        "Connecting from a picture works on Android 11 and newer. Save the network and add it in Wi-Fi settings."

    private const val FAILED_MESSAGE =
        "Android could not use this Wi-Fi QR code. Add the network in Wi-Fi settings."

    /**
     * The system dialog for [qr], or null with a message when the phone cannot be asked:
     * a WEP or enterprise code, a bad password, or Android 10 or older.
     */
    fun addNetworksIntent(qr: WifiQr): Pair<Intent?, String> {
        val decision = WifiConnect.plan(qr)
        val plan = decision.plan ?: return Pair(null, decision.message)
        if (Build.VERSION.SDK_INT < 30) return Pair(null, OLD_ANDROID_MESSAGE)
        return try {
            val builder = WifiNetworkSuggestion.Builder().setSsid(plan.ssid)
            when (plan.kind) {
                WifiConnect.WPA3 -> builder.setWpa3Passphrase(plan.pass)
                WifiConnect.WPA2 -> builder.setWpa2Passphrase(plan.pass)
                WifiConnect.OWE -> builder.setIsEnhancedOpen(true)
                // OPEN: no password and no Enhanced Open: a plain open network.
            }
            if (plan.hidden) builder.setIsHiddenSsid(true)
            val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
            intent.putParcelableArrayListExtra(
                Settings.EXTRA_WIFI_NETWORK_LIST,
                arrayListOf(builder.build())
            )
            Pair(intent, "")
        } catch (e: Exception) {
            Pair(null, FAILED_MESSAGE)
        }
    }
}
