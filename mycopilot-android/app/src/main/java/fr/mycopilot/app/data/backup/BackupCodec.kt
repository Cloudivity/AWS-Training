package fr.mycopilot.app.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Erreur lisible par l'utilisateur (mot de passe faux, fichier étranger ou abîmé…). */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Format de fichier des sauvegardes chiffrées (.mcb).
 *
 * `MYCOPILOT-BACKUP` (16 octets) · version (1) · itérations PBKDF2 (4) · sel (16) · IV (12) · données chiffrées + étiquette.
 * Clé : PBKDF2-HMAC-SHA256 du mot de passe ; chiffrement AES-256-GCM avec l'en-tête en données authentifiées,
 * donc toute modification du fichier, y compris de l'en-tête, est détectée. Le contenu est du JSON compressé.
 * Le mot de passe n'est jamais écrit : sans lui, le fichier est illisible.
 */
object BackupCodec {
    private val MAGIC = "MYCOPILOT-BACKUP".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Byte = 1
    const val DEFAULT_ITERATIONS = 310_000
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val HEADER_LEN = 16 + 1 + 4 + SALT_LEN + IV_LEN
    const val MIN_PASSWORD = 8
    const val EXTENSION = "mcb"

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray {
        require(password.size >= MIN_PASSWORD) { "Mot de passe trop court" }
        val rnd = SecureRandom()
        val salt = ByteArray(SALT_LEN).also(rnd::nextBytes)
        val iv = ByteArray(IV_LEN).also(rnd::nextBytes)
        val header = ByteBuffer.allocate(HEADER_LEN).put(MAGIC).put(VERSION).putInt(iterations).put(salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(gzip(plain))
    }

    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        if (!looksLikeBackup(file)) throw BackupException("Ce fichier n'est pas une sauvegarde MY COPILOT.")
        val buf = ByteBuffer.wrap(file)
        buf.position(MAGIC.size)
        val version = buf.get()
        if (version > VERSION) throw BackupException("Sauvegarde créée par une version plus récente de MY COPILOT : mettez l'application à jour.")
        val iterations = buf.int
        if (iterations !in 10_000..5_000_000) throw BackupException("Sauvegarde endommagée.")
        val salt = ByteArray(SALT_LEN).also { buf.get(it) }
        val iv = ByteArray(IV_LEN).also { buf.get(it) }
        val header = file.copyOfRange(0, HEADER_LEN)
        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
            cipher.updateAAD(header)
            cipher.doFinal(file, HEADER_LEN, file.size - HEADER_LEN)
        } catch (e: GeneralSecurityException) {
            throw BackupException("Mot de passe incorrect, ou fichier modifié depuis la sauvegarde.", e)
        }
        return try { gunzip(plain) } catch (e: java.io.IOException) { throw BackupException("Sauvegarde endommagée.", e) }
    }

    fun looksLikeBackup(file: ByteArray): Boolean =
        file.size > HEADER_LEN + 16 && file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(b) } }.toByteArray()
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
}
