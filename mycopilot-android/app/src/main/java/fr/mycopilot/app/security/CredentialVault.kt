package fr.mycopilot.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Identifiants d'un site de formation. Jamais journalisés, jamais exportés (SEC-02, SEC-04). */
data class Credentials(val username: String, val password: String) {
    override fun toString(): String = "Credentials(username=***, password=***)"
}

/** Chiffrement authentifié ; le résultat contient l'IV suivi du texte chiffré. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
}

/** Stockage clé/valeur minimal (SharedPreferences sur l'appareil, mémoire en test). */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

/**
 * Coffre des identifiants des plateformes vidéo.
 * - chiffrement AES-256-GCM, clé générée et conservée dans l'Android Keystore (non exportable) ;
 * - stockage séparé de la base de données : les exports et sauvegardes de données n'incluent jamais les secrets ;
 * - l'accès peut être conditionné au déverrouillage de l'appareil (voir [VaultLock]).
 */
class CredentialVault(private val store: KeyValueStore, private val cipher: SecretCipher) {

    private fun key(platformId: Long) = "cred_$platformId"

    fun save(platformId: Long, credentials: Credentials) {
        val payload = encodeField(credentials.username) + "\n" + encodeField(credentials.password)
        val blob = cipher.encrypt(payload.toByteArray(StandardCharsets.UTF_8))
        store.put(key(platformId), Base64.getEncoder().encodeToString(blob))
    }

    fun load(platformId: Long): Credentials? {
        val stored = store.get(key(platformId)) ?: return null
        return runCatching {
            val plain = String(cipher.decrypt(Base64.getDecoder().decode(stored)), StandardCharsets.UTF_8)
            val (u, p) = plain.split('\n', limit = 2)
            Credentials(decodeField(u), decodeField(p))
        }.getOrNull()
    }

    fun has(platformId: Long): Boolean = store.get(key(platformId)) != null

    fun usernameHint(platformId: Long): String? = load(platformId)?.username?.let { mask(it) }

    fun delete(platformId: Long) = store.remove(key(platformId))

    fun wipe() = store.keys().filter { it.startsWith("cred_") }.forEach { store.remove(it) }

    private fun encodeField(s: String) = Base64.getEncoder().encodeToString(s.toByteArray(StandardCharsets.UTF_8))
    private fun decodeField(s: String) = String(Base64.getDecoder().decode(s), StandardCharsets.UTF_8)

    companion object {
        /** « jean.dupont@exemple.fr » → « je•••@exemple.fr ». */
        fun mask(username: String): String {
            val at = username.indexOf('@')
            val local = if (at > 0) username.substring(0, at) else username
            val shown = local.take(2)
            return shown + "•••" + if (at > 0) username.substring(at) else ""
        }
    }
}

/** Clé AES-GCM dans l'Android Keystore. */
class KeystoreCipher(private val alias: String = "mycopilot_vault_v1") : SecretCipher {
    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        return c.iv + c.doFinal(plain)
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, blob, 0, 12))
        return c.doFinal(blob, 12, blob.size - 12)
    }
}

class PrefsKeyValueStore(context: Context, name: String = "credential_vault") : KeyValueStore {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) { prefs.edit().putString(key, value).commit() }
    override fun remove(key: String) { prefs.edit().remove(key).commit() }
    override fun keys(): Set<String> = prefs.all.keys
}

/**
 * Restreint le remplissage automatique aux domaines déclarés pour la plateforme, en HTTPS uniquement.
 * Un identifiant n'est jamais injecté dans une page d'un autre domaine (redirection, publicité, hameçonnage).
 */
object HostMatcher {
    fun parse(csv: String): List<String> = csv.split(',', ';', ' ', '\n')
        .map {
            it.trim().lowercase()
                .removePrefix("https://").removePrefix("http://").removePrefix("*.")
                .substringBefore('/').trimEnd('.')
        }
        .filter { it.isNotEmpty() && it.contains('.') }
        .distinct()

    fun hostOf(url: String?): String? = url?.let { runCatching { URI(it.trim()).host?.lowercase()?.trimEnd('.') }.getOrNull() }

    fun matches(host: String?, allowed: List<String>): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        return allowed.any { a -> h == a || h.endsWith(".$a") }
    }

    fun isAutofillAllowed(url: String?, allowed: List<String>): Boolean {
        if (url == null || !url.startsWith("https://", ignoreCase = true)) return false
        return matches(hostOf(url), allowed)
    }

    /** Domaines déduits d'une adresse saisie (« https://learn.cantrill.io/x » → « learn.cantrill.io »). */
    fun suggestFrom(vararg urls: String): String =
        urls.mapNotNull { hostOf(it) }.map { it.removePrefix("www.") }.distinct().joinToString(", ")
}
