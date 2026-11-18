package com.neurocompass.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Gestion de la clé de la base chiffrée.
 *
 * Une phrase secrète aléatoire de 32 octets est chiffrée (AES-256-GCM) avec une clé
 * non exportable stockée dans l'Android Keystore, puis conservée sous forme chiffrée.
 * Si la clé matérielle a disparu (restauration sur un autre appareil, réinitialisation),
 * la base devenue illisible est supprimée et recréée.
 */
// commit() est volontaire : la clé doit être écrite avant la création de la base.
@SuppressLint("ApplySharedPref", "UseKtx")
class DatabaseKeyManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getOrCreatePassphrase(databaseName: String): ByteArray {
        prefs.getString(KEY_WRAPPED, null)?.let { stored ->
            try {
                return unwrap(stored)
            } catch (e: Exception) {
                context.deleteDatabase(databaseName)
                prefs.edit().remove(KEY_WRAPPED).putBoolean(KEY_RESET_NOTICE, true).commit()
            }
        }
        if (context.getDatabasePath(databaseName).exists()) {
            // Base existante sans clé connue : illisible, on repart proprement.
            context.deleteDatabase(databaseName)
        }
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString(KEY_WRAPPED, wrap(passphrase)).commit()
        return passphrase
    }

    fun consumeResetNotice(): Boolean {
        val v = prefs.getBoolean(KEY_RESET_NOTICE, false)
        if (v) prefs.edit().remove(KEY_RESET_NOTICE).apply()
        return v
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun wrap(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain)
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun unwrap(stored: String): ByteArray {
        val (ivB64, ctB64) = stored.split(":").also { require(it.size == 2) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP))
    }

    private companion object {
        const val PREFS = "nc_db_key"
        const val KEY_WRAPPED = "wrapped_passphrase"
        const val KEY_RESET_NOTICE = "reset_notice"
        const val ALIAS = "neurocompass_db_kek"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
