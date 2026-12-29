package com.tomsawyerlabs.freshcoat.kiosk

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.tomsawyerlabs.freshcoat.config.AdminConfig
import com.tomsawyerlabs.freshcoat.config.DeviceProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** How a tablet is locked down, and the PIN that unlocks it. */
@Serializable
data class TabletAccess(val profile: DeviceProfile, val admin: AdminConfig) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        // After an app update, this reads what another build saved.
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): TabletAccess = json.decodeFromString(serializer(), text)
    }
}

/** Keeps the last [TabletAccess] HA gave, in app-private storage, for when HA can't be reached. */
class AccessStore(context: Context) {
    private val prefs = context.getSharedPreferences("access", Context.MODE_PRIVATE)

    /** Null if there is none, or it's from a build this one can't read; the next config from HA replaces it. */
    fun load(): TabletAccess? {
        val text = prefs.getString(KEY, null) ?: return null
        return try {
            TabletAccess.fromJson(text)
        } catch (e: SerializationException) {
            Log.e(TAG, "the saved access is unreadable", e)
            null
        }
    }

    fun save(access: TabletAccess) = prefs.edit { putString(KEY, access.toJson()) }

    fun clear() = prefs.edit { remove(KEY) }

    private companion object {
        const val TAG = "FreshCoat/Kiosk"
        const val KEY = "last"
    }
}
