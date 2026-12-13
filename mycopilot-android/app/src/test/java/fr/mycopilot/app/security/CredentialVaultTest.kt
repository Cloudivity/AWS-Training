package fr.mycopilot.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class CredentialVaultTest {
    private class MemStore : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys() = map.keys.toSet()
    }

    /** Même schéma que KeystoreCipher (AES-256-GCM, IV de 12 octets en tête) avec une clé logicielle. */
    private class JvmCipher : SecretCipher {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            return iv + c.doFinal(plain)
        }
        override fun decrypt(blob: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
            return c.doFinal(blob, 12, blob.size - 12)
        }
    }

    @Test fun roundTripAndNoPlaintextAtRest() {
        val store = MemStore()
        val vault = CredentialVault(store, JvmCipher())
        val creds = Credentials("jean.dupont@exemple.fr", "p@ss\nw0rd « é »")
        vault.save(7, creds)
        assertEquals(creds, vault.load(7))
        assertTrue(vault.has(7))
        val raw = store.map.values.single()
        assertFalse(raw.contains("jean"))
        assertFalse(raw.contains("w0rd"))
        assertEquals("Credentials(username=***, password=***)", creds.toString())
    }

    @Test fun tamperedBlobIsRejected() {
        val store = MemStore()
        val vault = CredentialVault(store, JvmCipher())
        vault.save(1, Credentials("a", "b"))
        val k = store.map.keys.single()
        val bytes = java.util.Base64.getDecoder().decode(store.map[k]); bytes[bytes.size - 1] = (bytes.last() + 1).toByte()
        store.map[k] = java.util.Base64.getEncoder().encodeToString(bytes)
        assertNull(vault.load(1))
    }

    @Test fun wipeAndMask() {
        val vault = CredentialVault(MemStore(), JvmCipher())
        vault.save(1, Credentials("a", "b")); vault.save(2, Credentials("c", "d"))
        vault.wipe()
        assertFalse(vault.has(1) || vault.has(2))
        assertEquals("je•••@exemple.fr", CredentialVault.mask("jean.dupont@exemple.fr"))
    }

    @Test fun hostRestriction() {
        val hosts = HostMatcher.parse("learn.cantrill.io, https://sso.teachable.com/, *.udemy.com")
        assertEquals(listOf("learn.cantrill.io", "sso.teachable.com", "udemy.com"), hosts)
        assertTrue(HostMatcher.isAutofillAllowed("https://sso.teachable.com/secure/123/identity/login", hosts))
        assertTrue(HostMatcher.isAutofillAllowed("https://www.udemy.com/join/login-popup/", hosts))
        assertFalse(HostMatcher.isAutofillAllowed("http://www.udemy.com/join/login-popup/", hosts)) // pas de HTTP
        assertFalse(HostMatcher.isAutofillAllowed("https://udemy.com.evil.example/login", hosts))
        assertFalse(HostMatcher.isAutofillAllowed("https://evil-udemy.com/login", hosts))
        assertFalse(HostMatcher.isAutofillAllowed("https://school.teachable.com/login", hosts))
    }
}
