package com.tomsawyerlabs.freshcoat.kiosk

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.app.admin.SystemUpdatePolicy
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import android.util.Log
import com.tomsawyerlabs.freshcoat.MainActivity

/**
 * What Device Owner lets FreshCoat do to the tablet. Every call checks
 * [isDeviceOwner] first: without it, Android would throw, and the app still
 * works as an ordinary app (with a banner saying it isn't locked down).
 */
class KioskPolicy(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, KioskAdminReceiver::class.java)
    private val home = ComponentName(context, MainActivity::class.java)

    val isDeviceOwner: Boolean
        get() = dpm.isDeviceOwnerApp(context.packageName)

    /**
     * The device-wide settings for a kiosk: FreshCoat is the home screen (so it
     * starts on boot), may pin itself, no lock screen, no status bar, screen
     * on while powered, OS updates installed as they come.
     */
    fun applyKioskSettings() {
        check(isDeviceOwner) { "applyKioskSettings needs Device Owner" }
        dpm.setLockTaskPackages(admin, arrayOf(context.packageName))
        // Lock task shows nothing but the app: no home, recents, notifications
        // or status bar icons. Global actions (the power menu) stay, so the
        // tablet can still be restarted by hand.
        dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS)
        val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addPersistentPreferredActivity(admin, homeFilter, home)
        dpm.setKeyguardDisabled(admin, true)
        dpm.setStatusBarDisabled(admin, true)
        dpm.setGlobalSetting(
            admin,
            Settings.Global.STAY_ON_WHILE_PLUGGED_IN,
            (BatteryManager.BATTERY_PLUGGED_AC or BatteryManager.BATTERY_PLUGGED_USB or BatteryManager.BATTERY_PLUGGED_WIRELESS).toString(),
        )
        dpm.setSystemUpdatePolicy(admin, SystemUpdatePolicy.createAutomaticInstallPolicy())
    }

    /** The settings that apply to every FreshCoat tablet, kiosk or not. */
    fun applyCommonSettings() {
        check(isDeviceOwner) { "applyCommonSettings needs Device Owner" }
        dpm.setSystemUpdatePolicy(admin, SystemUpdatePolicy.createAutomaticInstallPolicy())
    }

    fun startLockTask(activity: Activity) {
        if (!isDeviceOwner) return
        if (lockTaskMode() == ActivityManager.LOCK_TASK_MODE_NONE) activity.startLockTask()
    }

    fun stopLockTask(activity: Activity) {
        if (lockTaskMode() != ActivityManager.LOCK_TASK_MODE_NONE) activity.stopLockTask()
    }

    /** The admin escape hatch: lets Android's own home screen and status bar back, until [relock]. */
    fun unlockForAdmin(activity: Activity) {
        check(isDeviceOwner) { "unlockForAdmin needs Device Owner" }
        stopLockTask(activity)
        dpm.clearPackagePersistentPreferredActivities(admin, context.packageName)
        dpm.setStatusBarDisabled(admin, false)
        Log.i(TAG, "unlocked for admin")
    }

    fun relock(activity: Activity) {
        applyKioskSettings()
        startLockTask(activity)
        Log.i(TAG, "locked again")
    }

    /** See [WirelessDebugging]. */
    fun turnOnWirelessDebugging() {
        check(isDeviceOwner) { "turnOnWirelessDebugging needs Device Owner" }
        dpm.setGlobalSetting(admin, WirelessDebugging.SETTING, "1")
    }

    fun reboot() {
        check(isDeviceOwner) { "reboot needs Device Owner" }
        dpm.reboot(admin)
    }

    private fun lockTaskMode(): Int = context.getSystemService(ActivityManager::class.java).lockTaskModeState

    private companion object {
        const val TAG = "FreshCoat/Kiosk"
    }
}
