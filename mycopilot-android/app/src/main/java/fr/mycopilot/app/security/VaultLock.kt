package fr.mycopilot.app.security

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Session de déverrouillage : après authentification de l'appareil (biométrie ou code), l'accès reste
 * ouvert pendant une durée limitée (SEC-02 « verrouillage par mécanisme du terminal lorsque disponible »).
 */
class UnlockSession(private val policy: () -> Pair<Boolean, Int>) {
    @Volatile private var unlockedUntil = 0L

    fun required(): Boolean = policy().first
    fun isUnlocked(now: Long = System.currentTimeMillis()) = !policy().first || now < unlockedUntil
    fun markUnlocked(now: Long = System.currentTimeMillis()) { unlockedUntil = now + policy().second.coerceAtLeast(1) * 60_000L }
    fun lock() { unlockedUntil = 0 }
}

object BiometricGate {
    private const val AUTH = BIOMETRIC_STRONG or DEVICE_CREDENTIAL

    /** Vrai si l'appareil dispose d'un verrouillage utilisable. */
    fun available(ctx: Context): Boolean = BiometricManager.from(ctx).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Demande l'authentification. Sans verrouillage d'écran configuré, l'accès est accordé avec un avertissement
     * (la protection dépend du terminal).
     */
    fun authenticate(activity: FragmentActivity, title: String, subtitle: String, onResult: (ok: Boolean, message: String?) -> Unit) {
        if (!available(activity)) {
            onResult(true, "Aucun verrouillage d'écran configuré : la protection par l'appareil est indisponible.")
            return
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true, null)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false, errString.toString())
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(AUTH)
                .build()
        )
    }
}

fun Context.findActivity(): FragmentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}
