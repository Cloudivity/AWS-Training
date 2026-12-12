package fr.mycopilot.app.data

import android.content.ContentValues
import fr.mycopilot.app.data.db.ActivityCategory
import fr.mycopilot.app.data.db.ActivityEntity
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.data.db.EvidenceLevel
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.data.db.HabitEntity
import fr.mycopilot.app.data.db.HomeListEntity
import fr.mycopilot.app.data.db.IfThenRuleEntity
import fr.mycopilot.app.data.db.ListKind
import fr.mycopilot.app.data.db.PlaylistEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Contenus initiaux, tous éditables ou supprimables. Les messages flottants sont créés désactivés :
 * ils ne se déclenchent qu'après activation explicite (§11).
 */
object Seed {
    // Démarrage de l'application et réinitialisation peuvent se chevaucher : sans verrou, tout serait inséré deux fois.
    private val lock = Mutex()

    suspend fun ensure(db: AppDatabase) = lock.withLock { ensureLocked(db) }

    private suspend fun ensureLocked(db: AppDatabase) {
        if (db.videos().queue() == null) db.videos().upsertPlaylist(PlaylistEntity(name = "File de lecture", isQueue = true))
        if (db.habits().count() > 0) return

        habits.forEach { db.habits().upsert(it) }
        if (db.activation().activityCount() == 0) activities.forEach { db.activation().upsertActivity(it.copy(createdAt = System.currentTimeMillis())) }
        floating.forEach { db.selfControl().upsertMessage(it) }
        rules.forEach { db.selfControl().upsertRule(it) }
        db.home().upsertList(HomeListEntity(name = "Courses", kind = ListKind.COURSES))
        db.home().upsertList(HomeListEntity(name = "Démarches", kind = ListKind.DEMARCHES))
    }

    private const val NO_PROOF = "Inspiration personnelle : ne constitue pas une preuve d'efficacité."

    val habits = listOf(
        HabitEntity(name = "Règle des deux minutes", domain = "Initiation", source = "James Clear ; BJ Fogg",
            evidence = EvidenceLevel.PRAGMATIQUE, description = "Réduire une action à une version de moins de deux minutes pour démarrer.",
            minMinutes = 1, stdMinutes = 2, maxMinutes = 5, trigger = "Tâche bloquée", energy = Energy.FAIBLE,
            substitution = "Simple préparation (ouvrir le fichier)", limits = NO_PROOF),
        HabitEntity(name = "Micro-action signifiante", domain = "Initiation", source = "Activation graduée (TCC, TDAH)",
            evidence = EvidenceLevel.ETAYEE, description = "Choisir une action courte reliée à une valeur et l'observer avant/après.",
            minMinutes = 1, stdMinutes = 5, maxMinutes = 10, energy = Energy.FAIBLE,
            limits = "Accompagnement pratique, pas un traitement autonome."),
        HabitEntity(name = "Geste associé", domain = "Routines", source = "BJ Fogg (Tiny Habits)",
            evidence = EvidenceLevel.PRAGMATIQUE, description = "Après un geste existant (café), faire un geste minuscule (ouvrir la liste du jour).",
            minMinutes = 1, stdMinutes = 1, maxMinutes = 2, trigger = "Après le café", routineSlot = "Préparation", limits = NO_PROOF),
        HabitEntity(name = "Lecture matinale libre", domain = "Apprentissage", source = "Jim Kwik",
            evidence = EvidenceLevel.INSPIRATION, description = "Quelques pages ou une fiche, sans objectif de volume.",
            minMinutes = 2, stdMinutes = 10, maxMinutes = 20, routineSlot = "Lever", limits = NO_PROOF),
        HabitEntity(name = "Bloc de travail profond souple", domain = "Concentration", source = "Cal Newport (Deep Work)",
            evidence = EvidenceLevel.PRAGMATIQUE, description = "Un bloc sans interruption sur une seule tâche importante.",
            minMinutes = 10, stdMinutes = 45, maxMinutes = 90, energy = Energy.ELEVEE,
            limits = "Aucun allongement imposé de la journée."),
        HabitEntity(name = "Time blocking souple", domain = "Organisation", source = "Elon Musk ; Cal Newport",
            evidence = EvidenceLevel.INSPIRATION, description = "Réserver des créneaux indicatifs, déplaçables sans culpabilité.",
            minMinutes = 2, stdMinutes = 5, maxMinutes = 10, limits = "Aucun allongement imposé de la journée. $NO_PROOF"),
        HabitEntity(name = "Lumière naturelle le matin", domain = "Sommeil", source = "Andrew Huberman ; hygiène du sommeil",
            evidence = EvidenceLevel.INSPIRATION, description = "S'exposer à la lumière du jour selon le contexte (fenêtre, trajet).",
            minMinutes = 2, stdMinutes = 10, maxMinutes = 20, context = "Selon météo et trajet",
            limits = "Aucune allégation non vérifiée ; adapter selon votre situation."),
        HabitEntity(name = "Horaires de coucher réguliers", domain = "Sommeil", source = "Recommandations générales d'hygiène du sommeil",
            evidence = EvidenceLevel.ETAYEE, description = "Viser une heure de coucher stable ; ne jamais compresser le sommeil.",
            minMinutes = 1, stdMinutes = 1, maxMinutes = 1, routineSlot = "Coucher"),
        HabitEntity(name = "Micro-moments positifs", domain = "Bien-être", source = "Barbara Fredrickson",
            evidence = EvidenceLevel.INSPIRATION, description = "Observer facultativement un moment agréable de la journée.",
            minMinutes = 1, stdMinutes = 2, maxMinutes = 5, limits = NO_PROOF),
        HabitEntity(name = "Attention / méditation courte", domain = "Bien-être", source = "Richard Davidson",
            evidence = EvidenceLevel.PRAGMATIQUE, description = "Quelques respirations en portant attention, sans objectif de performance.",
            minMinutes = 1, stdMinutes = 3, maxMinutes = 10, limits = "Arrêter en cas d'inconfort."),
        HabitEntity(name = "Marche courte adaptée", domain = "Santé", source = "Recommandations générales d'activité physique",
            evidence = EvidenceLevel.ETAYEE, description = "Une marche à allure confortable, adaptée à votre état du jour.",
            minMinutes = 5, stdMinutes = 15, maxMinutes = 30, energy = Energy.MOYENNE,
            limits = "Aucune intensification proposée à partir des mesures."),
        HabitEntity(name = "Rappel actif", domain = "Apprentissage", source = "Psychologie cognitive (récupération, espacement)",
            evidence = EvidenceLevel.ETAYEE, description = "Se tester de mémoire sur une notion AWS avant de relire.",
            minMinutes = 2, stdMinutes = 10, maxMinutes = 20),
        HabitEntity(name = "Savourer une activité", domain = "Bien-être", source = "Savoring (exploratoire)",
            evidence = EvidenceLevel.INSPIRATION, description = "Prolonger consciemment un moment agréable.",
            minMinutes = 1, stdMinutes = 3, maxMinutes = 5, limits = "Ressource exploratoire ; aucune promesse thérapeutique."),
    )

    /** §24 : 4 à 5 rappels par jour au plus, créés désactivés. */
    val floating = listOf(
        FloatingMessageEntity(text = "Une chose à la fois.", category = "Concentration", enabled = false, timeMinutes = 8 * 60 + 45, windows = "525", days = "1,2,3,4,5"),
        FloatingMessageEntity(text = "Écoute. Laisse l'autre terminer.", category = "Écoute", enabled = false, timeMinutes = 9 * 60 + 20, windows = "560", days = "2,4", contextFilter = "SUR_SITE"),
        FloatingMessageEntity(text = "Ta vie privée t'appartient.", category = "Discrétion", enabled = false, timeMinutes = 12 * 60 + 10, windows = "730", days = "2,4"),
        FloatingMessageEntity(text = "Parle calmement et lentement.", category = "Voix", enabled = false, timeMinutes = 14 * 60, windows = "840-870", days = "1,2,3,4,5", jitterMin = 30),
        FloatingMessageEntity(text = "Prends trois secondes avant de répondre.", category = "Impulsivité", enabled = false, timeMinutes = 16 * 60, windows = "960-990", days = "1,2,3,4,5", jitterMin = 30),
    )

    /** SC-08 */
    val rules = listOf(
        IfThenRuleEntity(condition = "Si j'ai envie de raconter ma santé", action = "alors pause et réponse neutre"),
        IfThenRuleEntity(condition = "Si ma voix monte", action = "alors je ralentis"),
        IfThenRuleEntity(condition = "Si je suis en désaccord", action = "alors je laisse finir"),
        IfThenRuleEntity(condition = "Si j'ai envie d'interrompre", action = "alors je note l'idée"),
    )

    /**
     * Menu d'activités de départ : courtes, concrètes, classées par durée et par énergie. Tout est modifiable.
     * Mêmes lignes pour une nouvelle installation, la migration v2 → v3 et une sauvegarde v2 restaurée.
     */
    val activities: List<ActivityEntity> = listOf(
        a("S'étirer une minute", ActivityCategory.BOUGER, 1, hint = "Bras au ciel, épaules, nuque. Lentement."),
        a("Marcher 5 minutes, même dans l'appartement", ActivityCategory.BOUGER, 5),
        a("Danser sur une chanson", ActivityCategory.BOUGER, 5, Energy.MOYENNE),
        a("Marche rapide de 15 minutes", ActivityCategory.BOUGER, 15, Energy.MOYENNE),
        a("Ouvrir la fenêtre et respirer l'air frais", ActivityCategory.DEHORS, 1),
        a("Regarder le ciel ou un arbre pendant 2 minutes", ActivityCategory.DEHORS, 2),
        a("Sortir 5 minutes à la lumière du jour", ActivityCategory.DEHORS, 5),
        a("Faire le tour du pâté de maisons", ActivityCategory.DEHORS, 15, Energy.MOYENNE),
        a("Envoyer une photo ou un mème à quelqu'un", ActivityCategory.CONTACT, 1),
        a("Envoyer un message, même juste « je pense à toi »", ActivityCategory.CONTACT, 2),
        a("Caresser un animal", ActivityCategory.CONTACT, 5),
        a("Appeler une personne que vous aimez bien", ActivityCategory.CONTACT, 10, Energy.MOYENNE),
        a("Sentir une odeur agréable (café, savon, plante)", ActivityCategory.SENS, 1),
        a("Écouter une chanson que vous aimiez avant", ActivityCategory.SENS, 5, hint = "Même si le plaisir est faible aujourd'hui : notez ce que vous vivez."),
        a("Boire une boisson chaude en la savourant", ActivityCategory.SENS, 5),
        a("Manger quelque chose de bon, lentement", ActivityCategory.SENS, 5),
        a("Prendre une douche bien chaude", ActivityCategory.SENS, 10, Energy.MOYENNE),
        a("Prendre une photo de quelque chose de beau ou de bizarre", ActivityCategory.CREER, 2),
        a("Gribouiller ou dessiner", ActivityCategory.CREER, 5),
        a("Écrire trois lignes sur n'importe quoi", ActivityCategory.CREER, 5),
        a("Jouer d'un instrument ou chanter", ActivityCategory.CREER, 10, Energy.MOYENNE),
        a("Cuisiner quelque chose de simple", ActivityCategory.CREER, 15, Energy.MOYENNE),
        a("Apprendre un mot ou un fait nouveau", ActivityCategory.CURIOSITE, 2),
        a("Ouvrir un livre au hasard et lire une page", ActivityCategory.CURIOSITE, 5),
        a("Regarder une courte vidéo qui explique quelque chose", ActivityCategory.CURIOSITE, 10, hint = "Science, histoire, technique : une seule."),
        a("Lire un article sur un sujet inconnu", ActivityCategory.CURIOSITE, 10, Energy.MOYENNE),
        a("Résoudre une énigme, un sudoku ou des mots croisés", ActivityCategory.CURIOSITE, 10, Energy.MOYENNE),
        a("Boire un grand verre d'eau", ActivityCategory.SOIN, 1),
        a("Cinq respirations lentes", ActivityCategory.SOIN, 1),
        a("Se laver le visage ou se brosser les dents", ActivityCategory.SOIN, 2),
        a("Mettre des vêtements confortables", ActivityCategory.SOIN, 2),
        a("S'allonger 10 minutes sans écran", ActivityCategory.SOIN, 10),
        a("Arroser une plante", ActivityCategory.ACCOMPLIR, 2),
        a("Faire son lit", ActivityCategory.ACCOMPLIR, 2),
        a("Ranger une seule surface", ActivityCategory.ACCOMPLIR, 5),
        a("Jeter cinq objets inutiles", ActivityCategory.ACCOMPLIR, 5),
        a("Faire la vaisselle avec un podcast", ActivityCategory.ACCOMPLIR, 15, Energy.MOYENNE),
    )

    private fun a(title: String, category: ActivityCategory, minutes: Int, energy: Energy = Energy.FAIBLE, hint: String = "") =
        ActivityEntity(title = title, category = category, minutes = minutes, energy = energy, hint = hint, createdAt = 0)

    /** Lignes SQL du menu de départ (migration). */
    fun activityRows(): List<ContentValues> = activities.map { x ->
        ContentValues().apply {
            put("title", x.title); put("category", x.category.name); put("minutes", x.minutes); put("energy", x.energy.name)
            put("hint", x.hint); put("archived", 0); put("createdAt", System.currentTimeMillis())
        }
    }
}
