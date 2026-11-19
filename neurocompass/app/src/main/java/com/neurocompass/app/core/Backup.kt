package com.neurocompass.app.core

import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(val reason: Reason, cause: Throwable? = null) : Exception(reason.message, cause) {
    enum class Reason(val message: String) {
        NOT_A_BACKUP("Ce fichier n'est pas une sauvegarde NeuroCompass."),
        WRONG_PASSWORD("Mot de passe incorrect, ou fichier endommagé."),
        UNSUPPORTED("Cette sauvegarde vient d'une version plus récente de l'application."),
        INVALID_CONTENT("Le contenu de la sauvegarde est illisible."),
    }
}

/**
 * Sauvegarde chiffrée (OPS-01) : JSON compressé, chiffré en AES-256-GCM avec une clé dérivée
 * du mot de passe (PBKDF2-HMAC-SHA256). Sans le mot de passe, le fichier est illisible.
 *
 * Format : "NCBK" | version (1 octet) | itérations (4 octets) | sel (16) | IV (12) | données chiffrées.
 */
object BackupCrypto {

    private val MAGIC = byteArrayOf('N'.code.toByte(), 'C'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
    private const val VERSION: Byte = 1
    const val ITERATIONS = 210_000
    const val MIN_PASSWORD_LENGTH = 8
    private const val SALT = 16
    private const val IV = 12
    private const val HEADER = 4 + 1 + 4 + SALT + IV

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION).putInt(iterations).put(salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        if (data.size < HEADER + 16 || !data.copyOfRange(0, 4).contentEquals(MAGIC)) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        }
        val buf = ByteBuffer.wrap(data)
        buf.position(4)
        if (buf.get() != VERSION) throw BackupException(BackupException.Reason.UNSUPPORTED)
        val iterations = buf.int
        if (iterations !in 10_000..5_000_000) throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        val salt = ByteArray(SALT).also { buf.get(it) }
        val iv = ByteArray(IV).also { buf.get(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(data.copyOfRange(0, HEADER))
        return try {
            cipher.doFinal(data, HEADER, data.size - HEADER)
        } catch (e: AEADBadTagException) {
            throw BackupException(BackupException.Reason.WRONG_PASSWORD, e)
        }
    }

    /** Instantané → fichier chiffré. */
    fun seal(snapshot: DataSnapshot, password: CharArray): ByteArray {
        val raw = json.encodeToString(DataSnapshot.serializer(), snapshot).toByteArray(Charsets.UTF_8)
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(raw) } }.toByteArray()
        return encrypt(zipped, password)
    }

    /** Fichier chiffré → instantané. */
    fun open(data: ByteArray, password: CharArray): DataSnapshot {
        val zipped = decrypt(data, password)
        return try {
            val raw = GZIPInputStream(ByteArrayInputStream(zipped)).use { it.readBytes() }
            json.decodeFromString(DataSnapshot.serializer(), raw.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException(BackupException.Reason.INVALID_CONTENT, e)
        }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
