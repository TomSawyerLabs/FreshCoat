package com.tomsawyerlabs.freshcoat.kiosk

import android.content.Context
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * Keeps Android's Wireless debugging (adb over Wi-Fi, for paired computers
 * only) switched on. Android switches it off when the tablet drops off the
 * Wi-Fi or changes access points, and a wall tablet has nobody at hand to
 * switch it back.
 *
 * Android trusts one access point (BSSID) at a time. On one nobody has
 * answered "Always allow on this network" for, it asks on the screen and
 * switches the setting straight back off; [run] then waits [RETRY_MS] rather
 * than asking over and over.
 */
class WirelessDebugging(
    private val wifi: Flow<Boolean>,
    /** The setting now, then every change. */
    private val enabled: Flow<Boolean>,
    private val turnOn: () -> Unit,
    private val log: (String) -> Unit,
) {
    /** Runs until cancelled. */
    suspend fun run() = wifi.distinctUntilChanged().collectLatest { connected ->
        while (connected) {
            enabled.first { !it }
            delay(SETTLE_MS)
            if (enabled.first()) continue
            turnOn()
            delay(ANSWER_MS)
            if (enabled.first()) {
                log("switched on")
            } else {
                log("Android switched it back off: this access point may need \"Always allow\" on the tablet. Trying again in ${RETRY_MS / 60_000} min")
                delay(RETRY_MS)
            }
        }
    }

    companion object {
        /** After Wi-Fi connects or the setting goes off, before switching it on. */
        const val SETTLE_MS = 5_000L

        /** How long Android gets to accept or refuse. */
        const val ANSWER_MS = 10_000L
        const val RETRY_MS = 60 * 60_000L

        /** `Settings.Global.ADB_WIFI_ENABLED`, which the SDK hides. Device Owner may set it. */
        const val SETTING = "adb_wifi_enabled"

        private const val TAG = "FreshCoat/Adb"

        /** Null, with the reason logged, on a tablet where this can't work. */
        fun forDevice(context: Context, policy: KioskPolicy): WirelessDebugging? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                Log.e(TAG, "wireless_debugging is set, but Android ${Build.VERSION.RELEASE} has no Wireless debugging (11 is the first)")
                return null
            }
            if (!policy.isDeviceOwner) {
                Log.e(TAG, "wireless_debugging is set, but FreshCoat isn't Device Owner, so it can't switch it on")
                return null
            }
            return WirelessDebugging(wifiConnected(context), settingEnabled(context), policy::turnOnWirelessDebugging) { Log.i(TAG, it) }
        }

        private fun wifiConnected(context: Context): Flow<Boolean> = callbackFlow {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val callback = object : ConnectivityManager.NetworkCallback() {
                private val up = mutableSetOf<Network>()

                override fun onAvailable(network: Network) {
                    up += network
                    trySend(true)
                }

                override fun onLost(network: Network) {
                    up -= network
                    trySend(up.isNotEmpty())
                }
            }
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                callback,
            )
            awaitClose { connectivity.unregisterNetworkCallback(callback) }
        }.conflate()

        private fun settingEnabled(context: Context): Flow<Boolean> = callbackFlow {
            val resolver = context.contentResolver
            fun read() = Settings.Global.getInt(resolver, SETTING, 0) == 1
            val observer = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    trySend(read())
                }
            }
            resolver.registerContentObserver(Settings.Global.getUriFor(SETTING), false, observer)
            trySend(read())
            awaitClose { resolver.unregisterContentObserver(observer) }
        }.conflate()
    }
}
