package fr.memovocal.traitement

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.memovocal.MainActivity
import fr.memovocal.MemoVocalApp
import fr.memovocal.R
import fr.memovocal.app
import fr.memovocal.donnees.Resume
import fr.memovocal.donnees.Transcription
import fr.memovocal.resume.ErreurResume
import fr.memovocal.resume.FormatResume
import fr.memovocal.resume.Resumeur
import fr.memovocal.transcription.LangueTranscription
import fr.memovocal.transcription.Transcripteur
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Un travail long lancé depuis l'interface. [cle] identifie ce qu'il concerne. */
sealed interface Tache {
    val cle: String

    data class Transcrire(val idEnregistrement: String, val langue: LangueTranscription) : Tache {
        override val cle get() = idEnregistrement
    }

    /** Résume l'enregistrement ; le transcrit d'abord si nécessaire. */
    data class Resumer(
        val idEnregistrement: String,
        val format: FormatResume,
        val langue: LangueTranscription,
    ) : Tache {
        override val cle get() = idEnregistrement
    }

    data class TelechargerModele(val langue: LangueTranscription) : Tache {
        override val cle get() = cleModele(langue)
    }

    companion object {
        fun cleModele(langue: LangueTranscription) = "modele:${langue.code}"
    }
}

enum class Etape(val libelle: String) {
    ATTENTE("En attente…"),
    TELECHARGEMENT_MODELE("Téléchargement du modèle de reconnaissance"),
    CHARGEMENT_MODELE("Préparation de la reconnaissance vocale…"),
    TRANSCRIPTION("Transcription hors ligne"),
    RESUME("Rédaction du résumé par Claude…"),
}

data class Avancement(
    val tache: Tache,
    val etape: Etape,
    /** Entre 0 et 1, ou null si la durée est inconnue. */
    val progression: Float? = null,
    /** Texte du résumé reçu jusqu'ici (affiché en direct). */
    val texteResume: String = "",
)

/** Message destiné à l'utilisateur. */
class ErreurUtilisateur(message: String) : Exception(message)

/**
 * Exécute les transcriptions, résumés et téléchargements de modèles.
 * Les travaux tournent dans la portée de l'application ; [ServiceTraitement] maintient
 * l'application au premier plan tant qu'il en reste.
 */
object Traitements {

    private val _avancements = MutableStateFlow<Map<String, Avancement>>(emptyMap())
    val avancements: StateFlow<Map<String, Avancement>> = _avancements.asStateFlow()

    private val _erreurs = MutableStateFlow<Map<String, String>>(emptyMap())
    val erreurs: StateFlow<Map<String, String>> = _erreurs.asStateFlow()

    private val travaux = ConcurrentHashMap<String, Job>()

    /** Un seul calcul lourd à la fois (transcription, installation de modèle). */
    private val verrouCalcul = Mutex()
    private var modeleCharge: Pair<LangueTranscription, Model>? = null

    fun estEnCours(cle: String) = travaux[cle]?.isActive == true

    fun lancer(context: Context, tache: Tache) {
        val app = context.app
        if (estEnCours(tache.cle)) return
        effacerErreur(tache.cle)
        publier(Avancement(tache, Etape.ATTENTE))
        val travail = app.portee.launch(Dispatchers.Default) {
            try {
                executer(app, tache)
                notifierFin(app, tache)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _erreurs.update { it + (tache.cle to message(e)) }
            } finally {
                _avancements.update { it - tache.cle }
                travaux.remove(tache.cle, currentCoroutineContext()[Job])
            }
        }
        travaux[tache.cle] = travail
        ServiceTraitement.demarrer(context)
    }

    fun annuler(cle: String) {
        travaux[cle]?.cancel()
    }

    fun effacerErreur(cle: String) = _erreurs.update { it - cle }

    /** Libère la mémoire du modèle de reconnaissance s'il n'est pas utilisé. */
    fun libererModele() {
        if (verrouCalcul.tryLock()) {
            try {
                modeleCharge?.second?.close()
                modeleCharge = null
            } finally {
                verrouCalcul.unlock()
            }
        }
    }

    private suspend fun executer(app: MemoVocalApp, tache: Tache) {
        when (tache) {
            is Tache.TelechargerModele -> verrouCalcul.withLock { assurerModele(app, tache, tache.langue) }
            is Tache.Transcrire -> transcrire(app, tache, tache.idEnregistrement, tache.langue)
            is Tache.Resumer -> {
                val e = app.depot.obtenir(tache.idEnregistrement) ?: throw ErreurUtilisateur("Enregistrement introuvable.")
                if (e.transcription == null) transcrire(app, tache, tache.idEnregistrement, tache.langue)
                resumer(app, tache)
            }
        }
    }

    private suspend fun assurerModele(app: MemoVocalApp, tache: Tache, langue: LangueTranscription) {
        if (app.modeles.estInstalle(langue)) return
        publier(Avancement(tache, Etape.TELECHARGEMENT_MODELE, 0f))
        var derniere = -1
        withContext(Dispatchers.IO) {
            try {
                app.modeles.telecharger(langue) { p ->
                    val pourMille = (p * 1000).toInt()
                    if (pourMille != derniere) {
                        derniere = pourMille
                        publier(Avancement(tache, Etape.TELECHARGEMENT_MODELE, p))
                    }
                }
            } catch (e: IOException) {
                throw ErreurUtilisateur(
                    "Impossible de télécharger le modèle « ${langue.libelle} » (${langue.tailleMo} Mo). " +
                        "Vérifiez la connexion Internet puis réessayez."
                )
            }
        }
    }

    private suspend fun transcrire(app: MemoVocalApp, tache: Tache, id: String, langue: LangueTranscription) {
        verrouCalcul.withLock {
            assurerModele(app, tache, langue)
            publier(Avancement(tache, Etape.CHARGEMENT_MODELE))
            val modele = withContext(Dispatchers.IO) { chargerModele(app, langue) }
            val enregistrement = app.depot.obtenir(id) ?: throw ErreurUtilisateur("Enregistrement introuvable.")
            val fichier = app.depot.fichierAudio(enregistrement)
            if (!fichier.exists()) throw ErreurUtilisateur("Le fichier audio est introuvable.")

            publier(Avancement(tache, Etape.TRANSCRIPTION, 0f))
            val travail = currentCoroutineContext()[Job]
            var derniere = -1
            val segments = withContext(Dispatchers.Default) {
                Transcripteur(modele).transcrire(
                    fichier = fichier,
                    dureeMs = enregistrement.dureeMs,
                    estAnnule = { travail?.isActive == false },
                    progression = { p ->
                        val pourMille = (p * 1000).toInt()
                        if (pourMille != derniere) {
                            derniere = pourMille
                            publier(Avancement(tache, Etape.TRANSCRIPTION, p))
                        }
                    },
                )
            }
            app.depot.modifier(id) {
                it.copy(
                    transcription = Transcription(
                        langue = langue.code,
                        modele = langue.modele,
                        segments = segments,
                        creeLe = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    private fun chargerModele(app: MemoVocalApp, langue: LangueTranscription): Model {
        modeleCharge?.let { (l, m) -> if (l == langue) return m else m.close() }
        modeleCharge = null
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        val modele = try {
            Model(app.modeles.dossierModele(langue).absolutePath)
        } catch (e: IOException) {
            // Modèle corrompu : on le supprime pour pouvoir le retélécharger.
            app.modeles.supprimer(langue)
            throw ErreurUtilisateur("Le modèle « ${langue.libelle} » est endommagé. Relancez la transcription pour le retélécharger.")
        }
        modeleCharge = langue to modele
        return modele
    }

    private suspend fun resumer(app: MemoVocalApp, tache: Tache.Resumer) {
        val cle = app.reglages.cleApi()
            ?: throw ErreurUtilisateur("Ajoutez votre clé API Anthropic dans les réglages pour générer des résumés.")
        val enregistrement = app.depot.obtenir(tache.idEnregistrement)
            ?: throw ErreurUtilisateur("Enregistrement introuvable.")
        val transcription = enregistrement.transcription
            ?: throw ErreurUtilisateur("Transcrivez d'abord l'enregistrement.")
        if (transcription.estVide) {
            throw ErreurUtilisateur("La transcription est vide : aucune parole n'a été reconnue, rien à résumer.")
        }
        val langue = LangueTranscription.depuisCode(transcription.langue)
        publier(Avancement(tache, Etape.RESUME))
        val travail = currentCoroutineContext()[Job]
        val resumeur = Resumeur(cle)
        val resultat = coroutineScope {
            // La lecture du flux est bloquante : en cas d'annulation, fermer le Resumeur l'interrompt.
            val surveillance = launch {
                try {
                    awaitCancellation()
                } finally {
                    resumeur.close()
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    resumeur.resumer(
                        titre = enregistrement.titre,
                        dureeMs = enregistrement.dureeMs,
                        langue = langue.libelle.lowercase(),
                        transcription = transcription.texte,
                        format = tache.format,
                        estAnnule = { travail?.isActive == false },
                        surTexte = { texte -> publier(Avancement(tache, Etape.RESUME, texteResume = texte)) },
                    )
                }
            } finally {
                surveillance.cancel()
            }
        }
        app.depot.modifier(tache.idEnregistrement) {
            it.copy(
                resume = Resume(
                    format = tache.format.name,
                    texte = resultat.texte,
                    modele = resultat.modele,
                    creeLe = System.currentTimeMillis(),
                    tronque = resultat.tronque,
                )
            )
        }
    }

    private fun publier(avancement: Avancement) {
        _avancements.update { it + (avancement.tache.cle to avancement) }
    }

    private fun message(e: Throwable): String = when (e) {
        is ErreurUtilisateur -> e.message.orEmpty()
        is ErreurResume -> e.message.orEmpty()
        is OutOfMemoryError -> "Mémoire insuffisante pour terminer ce traitement."
        else -> "Erreur inattendue : ${e.message ?: e.javaClass.simpleName}"
    }

    @SuppressLint("MissingPermission")
    private fun notifierFin(app: MemoVocalApp, tache: Tache) {
        val autorise = ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!autorise || app.interfaceVisible) return
        val (titre, id) = when (tache) {
            is Tache.Transcrire -> "Transcription terminée" to tache.idEnregistrement
            is Tache.Resumer -> "Résumé prêt" to tache.idEnregistrement
            is Tache.TelechargerModele -> return
        }
        val nom = app.depot.obtenir(id)?.titre.orEmpty()
        val ouvrir = PendingIntent.getActivity(
            app, id.hashCode(),
            Intent(app, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_ID_ENREGISTREMENT, id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, MemoVocalApp.CANAL_TRAITEMENT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(titre)
            .setContentText(nom)
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(id.hashCode(), notification)
    }
}
