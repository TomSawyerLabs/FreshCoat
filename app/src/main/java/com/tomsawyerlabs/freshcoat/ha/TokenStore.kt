package com.tomsawyerlabs.freshcoat.ha

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What a tablet keeps between runs: which HA it signed in to, and how. */
@Serializable
data class SavedLogin(val baseUrl: String, val refreshToken: String)

/**
 * Keeps the login in app-private storage, encrypted with an AES key that
 * lives in the Android Keystore and never leaves it. Backups are off for the
 * whole app, so the login stays on this tablet.
 */
class TokenStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "login.bin")

    fun load(): SavedLogin? {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val iv = bytes.copyOfRange(0, IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        return Json.decodeFromString(SavedLogin.serializer(), plain.decodeToString())
    }

    fun save(login: SavedLogin) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.doFinal(Json.encodeToString(SavedLogin.serializer(), login).encodeToByteArray())
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(cipher.iv + sealed)
        if (!tmp.renameTo(file)) error("Could not save the login to ${file.path}")
    }

    fun clear() {
        if (file.exists() && !file.delete()) error("Could not delete ${file.path}")
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "freshcoat-login"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
