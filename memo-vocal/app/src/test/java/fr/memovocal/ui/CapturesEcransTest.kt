package fr.memovocal.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import fr.memovocal.donnees.Enregistrement
import fr.memovocal.donnees.EtatReglages
import fr.memovocal.donnees.Resume
import fr.memovocal.donnees.Segment
import fr.memovocal.donnees.Transcription
import fr.memovocal.enregistrement.EtatEnregistreur
import fr.memovocal.resume.FormatResume
import fr.memovocal.traitement.Avancement
import fr.memovocal.traitement.Etape
import fr.memovocal.traitement.Tache
import fr.memovocal.transcription.LangueTranscription
import fr.memovocal.ui.composants.LecteurAudio
import fr.memovocal.ui.ecrans.ContenuAccueil
import fr.memovocal.ui.ecrans.ContenuDetail
import fr.memovocal.ui.ecrans.ContenuEnregistrement
import fr.memovocal.ui.ecrans.ContenuReglages
import fr.memovocal.ui.theme.ThemeMemoVocal
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

/** Génère des captures des écrans principaux (build/captures) pour vérifier la mise en page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
class CapturesEcransTest {

    private val dossier = System.getProperty("captures.dossier") ?: "build/captures"

    private fun capture(nom: String, sombre: Boolean = false, contenu: @Composable () -> Unit) {
        captureRoboImage(filePath = "$dossier/$nom.png") {
            ThemeMemoVocal(sombre = sombre, couleursDynamiques = false) { contenu() }
        }
    }

    private val maintenant = 1_796_212_800_000L // 2 déc. 2026

    private val reunion = Enregistrement(
        id = "a",
        titre = "Réunion budget T1",
        creeLe = maintenant,
        dureeMs = 1_384_000,
        fichierAudio = "a.m4a",
        tailleOctets = 16_900_000,
        transcription = Transcription(
            langue = "fr",
            modele = "vosk-model-small-fr-0.22",
            creeLe = maintenant,
            segments = listOf(
                Segment(1_200, "Bonjour à tous merci d'être là on commence par le budget du premier trimestre."),
                Segment(9_800, "Les dépenses de déplacement ont augmenté de quinze pour cent par rapport à l'an dernier."),
                Segment(21_400, "Marie propose de regrouper les commandes de matériel pour obtenir une remise."),
                Segment(33_000, "On valide le budget sous réserve de l'accord de la direction financière."),
                Segment(45_600, "Julien enverra le compte rendu avant vendredi."),
            ),
        ),
        resume = Resume(
            format = FormatResume.REUNION.name,
            modele = "claude-opus-5-5",
            creeLe = maintenant,
            texte = """
                ## Objet
                Validation du budget du premier trimestre.

                ## Points abordés
                - Hausse de **15 %** des frais de déplacement par rapport à l'an dernier.
                - Proposition de Marie : regrouper les commandes de matériel pour obtenir une remise.

                ## Décisions
                - Budget validé, sous réserve de l'accord de la direction financière.

                ## Actions à mener
                - Envoyer le compte rendu — Julien — avant vendredi
            """.trimIndent(),
        ),
    )
    private val idee = Enregistrement("b", "Idée d'application", maintenant - 86_400_000, 74_000, "b.m4a", 900_000)
    private val cours = Enregistrement(
        "c", "Enregistrement du 28 novembre 2026 à 9h12", maintenant - 4 * 86_400_000, 3_725_000, "c.m4a", 45_000_000,
        transcription = Transcription("fr", "m", listOf(Segment(0, "Texte.")), maintenant),
    )
    private val reglages = EtatReglages(LangueTranscription.FRANCAIS, FormatResume.DETAILLE, apercuCle = "…x9Qa")

    @Test
    fun accueil() = capture("1-accueil") {
        ContenuAccueil(
            liste = listOf(reunion, idee, cours),
            etat = EtatEnregistreur.Inactif,
            avancements = mapOf("b" to Avancement(Tache.Transcrire("b", LangueTranscription.FRANCAIS), Etape.TRANSCRIPTION, 0.42f)),
            snackbars = SnackbarHostState(),
            onOuvrir = {}, onEnregistrer = {}, onEnregistrement = {}, onReglages = {},
        )
    }

    @Test
    fun accueilVide() = capture("1b-accueil-vide") {
        ContenuAccueil(emptyList(), EtatEnregistreur.Inactif, emptyMap(), SnackbarHostState(), {}, {}, {}, {})
    }

    @Test
    fun enregistrement() = capture("2-enregistrement") {
        val niveaux = (0 until 120).map { i -> (abs(sin(i / 3.0)) * 0.7 + 0.1).toFloat() }
        ContenuEnregistrement(
            etat = EtatEnregistreur.EnCours("x", 83_000, enPause = false, niveaux = niveaux),
            onRetour = {}, onPause = {}, onReprendre = {}, onArreter = {}, onAnnuler = {},
        )
    }

    @Composable
    private fun detail(
        e: Enregistrement,
        onglet: Int,
        avancement: Avancement? = null,
        erreur: String? = null,
        reglagesEcran: EtatReglages = reglages,
        modeleInstalle: Boolean = true,
    ) = ContenuDetail(
        e = e, avancement = avancement, erreur = erreur, reglages = reglagesEcran, modeleInstalle = modeleInstalle,
        lecteur = LecteurAudio(File("inexistant.m4a"), e.dureeMs),
        onRetour = {}, onReglages = {}, onRenommer = {}, onSupprimer = {}, onPartagerAudio = {},
        onEnregistrerAudio = {}, onEnregistrerTexte = {}, onChoisirLangue = {}, onTranscrire = {},
        onResumer = {}, onAnnulerTraitement = {}, onFermerErreur = {}, onCopier = { _, _ -> },
        onPartagerTexte = { _, _ -> }, ongletInitial = onglet,
    )

    @Test
    fun detailTranscription() = capture("3-transcription") { detail(reunion, 0) }

    @Test
    fun detailResume() = capture("4-resume") { detail(reunion, 1) }

    @Test
    fun detailResumeSombre() = capture("4b-resume-sombre", sombre = true) { detail(reunion, 1) }

    @Test
    fun detailATranscrire() = capture("5-a-transcrire") { detail(idee, 0, modeleInstalle = false) }

    @Test
    fun detailTranscriptionEnCours() = capture("5b-transcription-en-cours") {
        detail(idee, 0, avancement = Avancement(Tache.Transcrire("b", LangueTranscription.FRANCAIS), Etape.TRANSCRIPTION, 0.42f))
    }

    @Test
    fun detailResumeSansCle() = capture("6-resume-sans-cle") {
        detail(cours, 1, reglagesEcran = reglages.copy(apercuCle = null), erreur = "Pas de connexion à Internet, ou connexion interrompue.")
    }

    @Test
    fun detailResumeEnCours() = capture("6b-resume-en-cours") {
        detail(
            cours, 1,
            avancement = Avancement(
                Tache.Resumer("c", FormatResume.DETAILLE, LangueTranscription.FRANCAIS), Etape.RESUME,
                texteResume = "## Synthèse\nLe cours présente les bases de la photosynthèse et",
            ),
        )
    }

    @Test
    fun reglages() = capture("7-reglages") {
        ContenuReglages(
            reglages = reglages,
            installes = setOf(LangueTranscription.FRANCAIS),
            avancements = mapOf(
                Tache.cleModele(LangueTranscription.ANGLAIS) to
                    Avancement(Tache.TelechargerModele(LangueTranscription.ANGLAIS), Etape.TELECHARGEMENT_MODELE, 0.63f)
            ),
            erreurs = emptyMap(),
            nombreEnregistrements = 3,
            tailleEnregistrements = 62_800_000,
            onRetour = {}, onEnregistrerCle = {}, onSupprimerCle = {}, onOuvrirConsole = {},
            onChoisirLangue = {}, onTelecharger = {}, onAnnulerTelechargement = {}, onSupprimerModele = {},
        )
    }
}
