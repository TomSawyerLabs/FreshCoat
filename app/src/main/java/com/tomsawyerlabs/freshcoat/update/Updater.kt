package com.tomsawyerlabs.freshcoat.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * The pin ops publishes: the one APK every tablet should run. Only public
 * facts, so it is served without auth.
 */
@Serializable
data class UpdatePin(
    @SerialName("version_code") val versionCode: Long,
    @SerialName("version_name") val versionName: String,
    @SerialName("apk_url") val apkUrl: String,
    /** Lower-case hex SHA-256 of the APK. */
    val sha256: String,
) {
    init {
        require(apkUrl.startsWith("https://")) { "apk_url must be https" }
        require(Regex("^[0-9a-f]{64}$").matches(sha256)) { "sha256 must be 64 lower-case hex digits" }
    }

    companion object {
        fun parse(text: String): UpdatePin = Json.decodeFromString(serializer(), text)
    }
}

sealed interface UpdateState {
    data object Idle : UpdateState

    data class UpToDate(val checkedAtMillis: Long) : UpdateState

    /** Downloaded and verified; installs when the screen has been left alone. */
    data class Ready(val pin: UpdatePin, val apk: File) : UpdateState

    data class Installing(val pin: UpdatePin) : UpdateState

    data class Failed(val message: String) : UpdateState
}

/**
 * Self-update. Fetches the pin; if it names a newer build, downloads it,
 * checks its SHA-256 against the pin and its signing certificate against the
 * running app's, and installs it with [PackageInstaller]. As Device Owner the
 * install needs no tap. Android never installs a lower versionCode over a
 * higher one, so a rollback ships as a new build.
 */
class Updater(
    private val context: Context,
    private val client: OkHttpClient,
    private val pinUrl: String,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val installedVersionCode: Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    suspend fun check() {
        try {
            val pin = withContext(Dispatchers.IO) { fetchPin() }
            if (!shouldInstall(installedVersionCode, pin)) {
                _state.value = UpdateState.UpToDate(System.currentTimeMillis())
                return
            }
            val current = _state.value
            if (current is UpdateState.Ready && current.pin == pin) return
            val apk = withContext(Dispatchers.IO) { download(pin) }
            _state.value = UpdateState.Ready(pin, apk)
        } catch (e: Exception) {
            Log.e(TAG, "update check failed", e)
            _state.value = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Installs a [UpdateState.Ready] build. The app is replaced and restarts. */
    suspend fun install() {
        val ready = _state.value as? UpdateState.Ready ?: return
        _state.value = UpdateState.Installing(ready.pin)
        try {
            withContext(Dispatchers.IO) { commit(ready.apk) }
        } catch (e: Exception) {
            Log.e(TAG, "install failed", e)
            _state.value = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Called by [InstallStatusReceiver] when the installer reports failure. */
    fun installFailed(message: String) {
        _state.value = UpdateState.Failed(message)
    }

    private fun fetchPin(): UpdatePin {
        val request = Request.Builder().url(pinUrl).header("Cache-Control", "no-cache").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Update pin: HTTP ${response.code}")
            return UpdatePin.parse(response.body.string())
        }
    }

    private fun download(pin: UpdatePin): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val apk = File(dir, "freshcoat-${pin.versionCode}.apk")
        client.newCall(Request.Builder().url(pin.apkUrl).build()).execute().use { response ->
            if (!response.isSuccessful) error("APK download: HTTP ${response.code}")
            apk.outputStream().use { out -> response.body.byteStream().copyTo(out) }
        }
        val actual = sha256(apk)
        check(actual == pin.sha256) { "APK SHA-256 is $actual, the pin says ${pin.sha256}" }
        checkSameSigner(apk)
        return apk
    }

    private fun checkSameSigner(apk: File) {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val ours = pm.getPackageInfo(context.packageName, flags).signingInfo
            ?: error("No signing info for the running app")
        val theirs = pm.getPackageArchiveInfo(apk.path, flags)?.signingInfo
            ?: error("The downloaded APK isn't a readable, signed package")
        val digest = { sigs: Array<android.content.pm.Signature> -> sigs.map { sha256(it.toByteArray()) }.toSet() }
        check(digest(ours.apkContentsSigners) == digest(theirs.apkContentsSigners)) {
            "The downloaded APK is signed with a different key"
        }
    }

    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("freshcoat.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallStatusReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context,
                sessionId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
    }

    companion object {
        private const val TAG = "FreshCoat/Update"

        fun shouldInstall(installedVersionCode: Long, pin: UpdatePin): Boolean = pin.versionCode > installedVersionCode

        fun sha256(file: File): String = file.inputStream().use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
            md.digest().toHex()
        }

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}
