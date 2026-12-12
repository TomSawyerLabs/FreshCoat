package com.tomsawyerlabs.freshcoat

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.tomsawyerlabs.freshcoat.ui.FreshCoatTheme
import com.tomsawyerlabs.freshcoat.ui.Host
import com.tomsawyerlabs.freshcoat.ui.Root
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The one screen. It renders [Root] and applies the kiosk policy whenever the
 * app is in front: locked unless an admin has unlocked it, screen kept on if
 * this tablet's profile says so.
 */
class MainActivity : ComponentActivity() {
    private val app get() = application as FreshCoatApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val versionInfo = packageManager.getPackageInfo(packageName, 0)
        val host = object : Host {
            override val isDeviceOwner get() = app.kiosk.isDeviceOwner
            override val versionName = versionInfo.versionName ?: "?"
            override val versionCode = versionInfo.longVersionCode

            override fun openSettings() {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }

            override fun reboot() = app.kiosk.reboot()
        }
        setContent {
            FreshCoatTheme {
                Root(app.controller, host)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                combine(app.controller.state, app.controller.adminUntil) { s, admin -> s to admin }
                    .collect { (s, admin) -> applyPolicy(s, admin != null) }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) app.controller.touched()
        return super.dispatchTouchEvent(ev)
    }

    private fun applyPolicy(state: AppState, adminUnlocked: Boolean) {
        val kiosk = app.kiosk
        val profile = (state as? AppState.Ready)?.profile
        if (profile?.keepScreenOn == true) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        if (profile?.kiosk == true && !adminUnlocked) {
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insets.show(WindowInsetsCompat.Type.systemBars())
        }
        if (!kiosk.isDeviceOwner || profile == null) return
        kiosk.applyCommonSettings()
        when {
            !profile.kiosk -> kiosk.stopLockTask(this)
            adminUnlocked -> kiosk.unlockForAdmin(this)
            else -> kiosk.relock(this)
        }
    }
}
