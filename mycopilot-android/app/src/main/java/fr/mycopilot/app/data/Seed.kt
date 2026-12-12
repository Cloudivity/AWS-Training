package fr.mycopilot.app.data

import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.data.db.EvidenceLevel
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.data.db.HabitEntity
import fr.mycopilot.app.data.db.HomeListEntity
import fr.mycopilot.app.data.db.IfThenRuleEntity
import fr.mycopilot.app.data.db.ListKind
import fr.mycopilot.app.data.db.PlaylistEntity

/**
 * Contenus initiaux, tous éditables ou supprimables. Les messages flottants sont créés désactivés :
 * ils ne se déclenchent qu'après activation explicite (§11).
 */
object Seed {
    suspend fun ensure(db: AppDatabase) {
        if (db.videos().queue() == null) db.videos().upsertPlaylist(PlaylistEntity(name = "File de lecture", isQueue = true))
        if (db.habits().count() > 0) return

        habits.forEach { db.habits().upsert(it) }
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
}
