package fr.memovocal.donnees

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import fr.memovocal.resume.FormatResume
import fr.memovocal.transcription.LangueTranscription
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EtatReglages(
    val langue: LangueTranscription,
    val formatResume: FormatResume,
    /** Fin de la clé API (ex. « …a1b2 ») si une clé est enregistrée. */
    val apercuCle: String?,
)

/**
 * Préférences de l'application. La clé API Anthropic est chiffrée avec une clé AES
 * conservée dans l'Android Keystore (jamais stockée en clair).
 */
class Reglages(context: Context) {

    private val prefs = context.getSharedPreferences("reglages", Context.MODE_PRIVATE)
    private val _etat = MutableStateFlow(lireEtat())
    val etat: StateFlow<EtatReglages> = _etat.asStateFlow()

    fun definirLangue(langue: LangueTranscription) {
        prefs.edit().putString(CLE_LANGUE, langue.code).apply()
        _etat.value = lireEtat()
    }

    fun definirFormatResume(format: FormatResume) {
        prefs.edit().putString(CLE_FORMAT, format.name).apply()
        _etat.value = lireEtat()
    }

    fun cleApi(): String? = prefs.getString(CLE_API, null)?.let { dechiffrer(it) }

    fun definirCleApi(cle: String?) {
        val propre = cle?.trim().orEmpty()
        if (propre.isEmpty()) {
            prefs.edit().remove(CLE_API).apply()
        } else {
            prefs.edit().putString(CLE_API, chiffrer(propre)).apply()
        }
        _etat.value = lireEtat()
    }

    private fun lireEtat(): EtatReglages {
        val cle = cleApi()
        return EtatReglages(
            langue = LangueTranscription.depuisCode(prefs.getString(CLE_LANGUE, null)),
            formatResume = FormatResume.entries.firstOrNull { it.name == prefs.getString(CLE_FORMAT, null) }
                ?: FormatResume.DETAILLE,
            apercuCle = cle?.let { "…" + it.takeLast(4) },
        )
    }

    // --- Chiffrement de la clé API -------------------------------------------------------

    private fun cleKeystore(): SecretKey {
        val keystore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keystore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generateur = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generateur.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generateur.generateKey()
    }

    private fun chiffrer(texte: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, cleKeystore())
        val donnees = cipher.doFinal(texte.toByteArray(Charsets.UTF_8))
        return b64(cipher.iv) + ":" + b64(donnees)
    }

    private fun dechiffrer(valeur: String): String? = runCatching {
        val (iv, donnees) = valeur.split(":", limit = 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, cleKeystore(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(donnees, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private fun b64(octets: ByteArray) = Base64.encodeToString(octets, Base64.NO_WRAP)

    private companion object {
        const val CLE_LANGUE = "langue"
        const val CLE_FORMAT = "format_resume"
        const val CLE_API = "cle_api_anthropic"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "memovocal_cle_api"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
