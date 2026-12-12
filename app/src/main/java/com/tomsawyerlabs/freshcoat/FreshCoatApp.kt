package com.tomsawyerlabs.freshcoat

import android.app.Application
import com.tomsawyerlabs.freshcoat.kiosk.KioskPolicy
import com.tomsawyerlabs.freshcoat.update.Updater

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
    }

    fun updaterOrNull(): Updater? = (controller.state.value as? AppState.Ready)?.updater
}
