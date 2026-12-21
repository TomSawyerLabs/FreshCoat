package com.tomsawyerlabs.freshcoat

import android.app.Application
import androidx.core.content.edit
import com.tomsawyerlabs.freshcoat.kiosk.KioskPolicy
import com.tomsawyerlabs.freshcoat.kiosk.WirelessDebugging
import com.tomsawyerlabs.freshcoat.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

class FreshCoatApp : Application() {
    lateinit var controller: AppController
        private set
    lateinit var kiosk: KioskPolicy
        private set

    override fun onCreate() {
        super.onCreate()
        kiosk = KioskPolicy(this)
        controller = AppController(this)
        controller.start()
        keepWirelessDebugging()
    }

    /**
     * Follows the profile's `wireless_debugging`, starting from what it last
     * said: adb is the way in when HA or the config is what's broken.
     */
    private fun keepWirelessDebugging() {
        val prefs = getSharedPreferences("device", MODE_PRIVATE)
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            controller.state
                .filterIsInstance<AppState.Ready>()
                .map { it.profile.wirelessDebugging }
                .onStart { emit(prefs.getBoolean(WIRELESS_DEBUGGING, false)) }
                .distinctUntilChanged()
                .collectLatest { keep ->
                    prefs.edit { putBoolean(WIRELESS_DEBUGGING, keep) }
                    if (keep) WirelessDebugging.forDevice(this@FreshCoatApp, kiosk)?.run()
                }
        }
    }

    fun updaterOrNull(): Updater? = (controller.state.value as? AppState.Ready)?.updater

    private companion object {
        const val WIRELESS_DEBUGGING = "wireless_debugging"
    }
}
