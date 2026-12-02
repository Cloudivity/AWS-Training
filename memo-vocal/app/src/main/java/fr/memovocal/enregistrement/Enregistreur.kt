package fr.memovocal.enregistrement

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface EtatEnregistreur {
    data object Inactif : EtatEnregistreur

    data class EnCours(
        val id: String,
        val dureeMs: Long,
        val enPause: Boolean,
        /** Niveaux sonores récents (0..1), du plus ancien au plus récent. */
        val niveaux: List<Float>,
    ) : EtatEnregistreur
}

/** Point d'entrée de l'interface vers le [ServiceEnregistrement] et son état observable. */
object Enregistreur {

    private val _etat = MutableStateFlow<EtatEnregistreur>(EtatEnregistreur.Inactif)
    val etat: StateFlow<EtatEnregistreur> = _etat.asStateFlow()

    /** Identifiant du dernier enregistrement sauvegardé, que l'interface peut ouvrir. */
    val termine = MutableStateFlow<String?>(null)

    /** Dernière erreur à afficher à l'utilisateur. */
    val erreur = MutableStateFlow<String?>(null)

    internal fun publier(etat: EtatEnregistreur) {
        _etat.value = etat
    }

    fun demarrer(context: Context) {
        if (_etat.value is EtatEnregistreur.EnCours) return
        erreur.value = null
        // État publié tout de suite pour que l'écran d'enregistrement s'affiche sans attendre le service.
        _etat.value = EtatEnregistreur.EnCours(id = "", dureeMs = 0, enPause = false, niveaux = emptyList())
        try {
            ContextCompat.startForegroundService(context, intention(context, ServiceEnregistrement.ACTION_DEMARRER))
        } catch (e: Exception) {
            _etat.value = EtatEnregistreur.Inactif
            erreur.value = "Impossible de démarrer l'enregistrement."
        }
    }

    fun pause(context: Context) = envoyer(context, ServiceEnregistrement.ACTION_PAUSE)
    fun reprendre(context: Context) = envoyer(context, ServiceEnregistrement.ACTION_REPRENDRE)
    fun arreter(context: Context) = envoyer(context, ServiceEnregistrement.ACTION_ARRETER)
    fun annuler(context: Context) = envoyer(context, ServiceEnregistrement.ACTION_ANNULER)

    private fun envoyer(context: Context, action: String) {
        if (_etat.value is EtatEnregistreur.EnCours) {
            context.startService(intention(context, action))
        }
    }

    internal fun intention(context: Context, action: String) =
        Intent(context, ServiceEnregistrement::class.java).setAction(action)
}
