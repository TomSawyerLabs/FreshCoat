package com.tomsawyerlabs.freshcoat

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    private var suggestedHaUrl by mutableStateOf<String?>(null)

    /** The system bars stay hidden: a kiosk not unlocked for an admin. */
    private var fullScreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        suggestedHaUrl = intent.getStringExtra(EXTRA_HA_URL)
        val versionInfo = packageManager.getPackageInfo(packageName, 0)
        val host = object : Host {
            override val isDeviceOwner get() = app.kiosk.isDeviceOwner
            override val versionName = versionInfo.versionName ?: "?"
            override val versionCode = versionInfo.longVersionCode
            override val suggestedHaUrl get() = this@MainActivity.suggestedHaUrl

            override fun openSettings() {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }

            override fun openWifiSettings() {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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

    override fun onResume() {
        super.onResume()
        // The tablet may have slept, and lost its connection without noticing.
        app.controller.checkConnection()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_HA_URL)?.let { suggestedHaUrl = it }
    }

    // Android 9 brings the bars back whenever the window loses focus (a dialog,
    // the lock-task toast), and the policy only reruns when state changes.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    private fun applySystemBars() {
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        if (fullScreen) {
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insets.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) app.controller.touched()
        return super.dispatchTouchEvent(ev)
    }

    private fun applyPolicy(state: AppState, adminUnlocked: Boolean) {
        val kiosk = app.kiosk
        val profile = if (state is AppState.SignedOut) null else app.controller.access?.profile
        if (profile?.keepScreenOn == true) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        fullScreen = profile?.kiosk == true && !adminUnlocked
        applySystemBars()
        if (!kiosk.isDeviceOwner || profile == null) return
        kiosk.applyCommonSettings()
        when {
            !profile.kiosk -> kiosk.stopLockTask(this)
            adminUnlocked -> kiosk.unlockForAdmin(this)
            else -> kiosk.relock(this)
        }
    }

    companion object {
        /**
         * Prefills the sign-in URL, so setup needn't type it:
         * `adb shell am start -n com.tomsawyerlabs.freshcoat/.MainActivity --es ha_url https://…`
         */
        const val EXTRA_HA_URL = "ha_url"
    }
}
