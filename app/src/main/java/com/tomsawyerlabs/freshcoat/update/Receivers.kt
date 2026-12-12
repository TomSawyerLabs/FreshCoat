package com.tomsawyerlabs.freshcoat.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import com.tomsawyerlabs.freshcoat.FreshCoatApp
import com.tomsawyerlabs.freshcoat.MainActivity

/** The installer's verdict on a self-update session. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> Log.i(TAG, "update installed")
            // Not Device Owner: Android wants a tap to confirm. Show its dialog.
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                Log.e(TAG, "update failed: $message")
                (context.applicationContext as FreshCoatApp).updaterOrNull()?.installFailed("Install failed: $message")
            }
        }
    }

    private companion object {
        const val TAG = "FreshCoat/Update"
    }
}

/** After a self-update replaces the app, bring it back up. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
