package com.tomsawyerlabs.freshcoat.kiosk

import android.app.admin.DeviceAdminReceiver

/**
 * FreshCoat's device admin. Made Device Owner once, at setup, with
 * `adb shell dpm set-device-owner com.tomsawyerlabs.freshcoat/.kiosk.KioskAdminReceiver`.
 */
class KioskAdminReceiver : DeviceAdminReceiver()
