package com.wifivault.app.scan

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import com.wifivault.app.core.WifiConnect
import com.wifivault.app.core.WifiConnectPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The network the app asked Android to connect to, and how that request is going. */
data class PhoneLinkState(
    val ssid: String = "",
    val phase: String = IDLE,
    val message: String = ""
) {
    companion object {
        const val IDLE = "idle"
        const val CONNECTING = "connecting"
        const val CONNECTED = "connected"
    }
}

/**
 * Connects the phone to one Wi-Fi network and disconnects it again. Android 10 and newer do not let
 * an app change the phone's saved networks, so this uses Android's network request: the system
 * asks the user once, connects the phone to the network while Wi-Fi Vault keeps the request, and
 * lets go when [disconnect] is called (or the app closes).
 */
class WifiPhoneLink(context: Context) {

    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _state = MutableStateFlow(PhoneLinkState())
    val state: StateFlow<PhoneLinkState> = _state.asStateFlow()

    private var active: ConnectivityManager.NetworkCallback? = null
    private var generation = 0

    /** Asks Android to connect the phone to [plan]. A connection already asked for is dropped first. */
    fun connect(plan: WifiConnectPlan) {
        disconnect(quiet = true)
        val gen = ++generation
        val ssid = plan.ssid
        try {
            val builder = WifiNetworkSpecifier.Builder().setSsid(ssid)
            when (plan.kind) {
                WifiConnect.WPA3 -> builder.setWpa3Passphrase(plan.pass)
                WifiConnect.WPA2 -> builder.setWpa2Passphrase(plan.pass)
                WifiConnect.OWE -> builder.setIsEnhancedOpen(true)
                // OPEN: no password and no Enhanced Open: a plain open network.
            }
            if (plan.hidden) builder.setIsHiddenSsid(true)
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(builder.build())
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (gen == generation) _state.value = PhoneLinkState(ssid, PhoneLinkState.CONNECTED)
                }

                override fun onUnavailable() {
                    if (gen != generation) return
                    active = null
                    _state.value = PhoneLinkState(
                        message = "Could not connect to $ssid. Check the name, the password and that the network is in range."
                    )
                }

                override fun onLost(network: Network) {
                    if (gen != generation) return
                    active = null
                    _state.value = PhoneLinkState(message = "Disconnected from $ssid.")
                }
            }
            active = callback
            _state.value = PhoneLinkState(ssid, PhoneLinkState.CONNECTING)
            cm.requestNetwork(request, callback, TIMEOUT_MS)
        } catch (e: Exception) {
            active = null
            _state.value = PhoneLinkState(message = "Android did not allow the connection request.")
        }
    }

    /** Stops the request: the phone leaves the network the app asked for. */
    fun disconnect(quiet: Boolean = false) {
        generation++
        val cb = active
        active = null
        if (cb != null) {
            try {
                cm.unregisterNetworkCallback(cb)
            } catch (e: Exception) {
                // The request was already gone.
            }
        }
        _state.value = if (quiet) PhoneLinkState() else PhoneLinkState(message = "Disconnected.")
    }

    /**
     * The name of the Wi-Fi network the phone is on now, or "" when Android does not tell the app
     * (no Location permission, or no Wi-Fi connection).
     */
    fun currentSsid(): String {
        return try {
            val wm = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val raw = wm.connectionInfo?.ssid ?: return ""
            if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                raw.substring(1, raw.length - 1)
            } else {
                ""
            }
        } catch (e: Exception) {
            ""
        }
    }

    private companion object {
        const val TIMEOUT_MS = 60_000
    }
}
