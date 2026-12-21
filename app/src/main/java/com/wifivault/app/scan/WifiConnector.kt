package com.wifivault.app.scan

import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import com.wifivault.app.core.PhoneSave
import com.wifivault.app.core.WifiConnect
import com.wifivault.app.core.WifiConnectPlan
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
        return addNetworksIntent(listOf(plan))
    }

    /**
     * One system dialog that saves every network in [plans] at once (Android 11 and newer).
     * Android accepts at most five networks in one dialog (see [PhoneSave.MAX_PER_DIALOG]): a
     * longer list opens a dialog that closes at once and saves nothing, so split it with
     * [PhoneSave.batches] first. Returns null with a message when Android 10 cannot show the dialog.
     */
    fun addNetworksIntent(plans: List<WifiConnectPlan>): Pair<Intent?, String> {
        if (plans.isEmpty()) return Pair(null, "Nothing to save.")
        if (Build.VERSION.SDK_INT < 30) return Pair(null, OLD_ANDROID_MESSAGE)
        return try {
            val list = ArrayList<WifiNetworkSuggestion>()
            for (plan in plans) list.add(suggestion(plan))
            val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
            intent.putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, list)
            Pair(intent, "")
        } catch (e: Exception) {
            Pair(null, FAILED_MESSAGE)
        }
    }

    /**
     * The per-network result codes from the add-network dialog's answer (Android 11 and newer),
     * or null when the answer holds no list. The codes match [PhoneSave] RESULT_* constants.
     */
    fun addResultCodes(data: Intent?): List<Int>? {
        if (data == null) return null
        return try {
            data.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Hands every network in [plans] to Android as a Wi-Fi network suggestion in ONE call, with no
     * limit of five: the phone saves all of them and joins them on its own when they are in range.
     * This is the only way for an app to add more than five networks at once (the add-network
     * dialog accepts at most five). Returns Android's status code: 0 (and on Android 10 also 3,
     * "already suggested") means every network is stored; any other value is a failure (-1 when
     * the call could not be made).
     */
    fun addSuggestions(context: Context, plans: List<WifiConnectPlan>): Int {
        if (plans.isEmpty()) return -1
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wm.addNetworkSuggestions(suggestionList(plans))
        } catch (e: Exception) {
            -1
        }
    }

    /** Removes the app's suggestions for [plans]: the phone stops using those networks. */
    fun removeSuggestions(context: Context, plans: List<WifiConnectPlan>): Int {
        if (plans.isEmpty()) return -1
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wm.removeNetworkSuggestions(suggestionList(plans))
        } catch (e: Exception) {
            -1
        }
    }

    private fun suggestionList(plans: List<WifiConnectPlan>): List<WifiNetworkSuggestion> =
        plans.map { suggestion(it) }

    private fun suggestion(plan: WifiConnectPlan): WifiNetworkSuggestion {
        val builder = WifiNetworkSuggestion.Builder().setSsid(plan.ssid)
        when (plan.kind) {
            WifiConnect.WPA3 -> builder.setWpa3Passphrase(plan.pass)
            WifiConnect.WPA2 -> builder.setWpa2Passphrase(plan.pass)
            WifiConnect.OWE -> builder.setIsEnhancedOpen(true)
            // OPEN: no password and no Enhanced Open: a plain open network.
        }
        if (plan.hidden) builder.setIsHiddenSsid(true)
        return builder.build()
    }
}
