package com.neurocompass.app.core

import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.HabitDefinition
import com.neurocompass.app.data.HabitPlan
import com.neurocompass.app.data.Task

/**
 * Moteur adaptatif (§06) : déterministe, explicable, testable et versionné.
 *
 * Les seuils sont des paramètres de conception provisoires, PAS des seuils médicaux.
 * Le moteur ne prend aucune décision de santé : il suggère un mode (toujours modifiable)
 * et au plus trois suggestions facultatives, chacune accompagnée de sa raison (EF-06).
 */
object AdaptiveEngine {

    const val VERSION = "1.0.0"
    const val MAX_SUGGESTIONS = 3

    /** Seuils provisoires de conception (non médicaux). */
    object Thresholds {
        const val HIGH_FATIGUE = 8
        const val BAD_SLEEP = 2
        const val INTERMEDIATE_FATIGUE = 5
        const val LOW_MOTIVATION = 3
        const val LOW_ATTENTION = 4
        const val MEDIOCRE_SLEEP = 4
        const val BLOCKED_POSTPONES = 2
        const val EVENING_BUFFER_MINUTES = 30
    }

    data class HabitCandidate(
        val definition: HabitDefinition,
        val plan: HabitPlan,
        val doneToday: Boolean,
    )

    data class Input(
        val today: Long,
        val nowMinutes: Int,
        val dayType: DayType,
        val checkIn: DailyCheckIn?,
        val manualMode: DayMode? = null,
        val pauseActive: Boolean = false,
        val distressActive: Boolean = false,
        val bedtimeMinutes: Int = 22 * 60,
        val tasks: List<Task> = emptyList(),
        val habits: List<HabitCandidate> = emptyList(),
        /** Clés des suggestions refusées ou reportées aujourd'hui (aucune sanction, on passe à autre chose). */
        val dismissedKeys: Set<String> = emptySet(),
    )

    data class Suggestion(
        val key: String,
        val kind: SuggestionKind,
        val title: String,
        val detail: String,
        val minutes: Int?,
        val ruleId: String,
        val reason: String,
        val taskId: Long? = null,
        val habitId: Long? = null,
    )

    data class Decision(
        val suggestedMode: DayMode,
        val mode: DayMode,
        val modeIsManual: Boolean,
        val modeReasons: List<String>,
        val firedRules: List<String>,
        val suggestions: List<Suggestion>,
        val notificationLevel: NotificationLevel,
        val showHelpResources: Boolean,
        val notes: List<String>,
        val inputSummary: String,
        val engineVersion: String = VERSION,
    ) {
        /** EF-02 : une seule « prochaine action » immédiatement exécutable. */
        val nextAction: Suggestion? get() = suggestions.firstOrNull()
    }

    fun decide(input: Input): Decision {
        val rules = mutableListOf<String>()
        val reasons = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val c = input.checkIn
        val summary = summarize(input)

        // 1. Sécurité d'abord (RA-06), puis pause choisie (sans justification).
        if (input.distressActive || c?.distress == true) {
            rules += "RA-06"
            reasons += "Tu as signalé une détresse importante : les conseils de productivité sont suspendus."
            return pauseDecision(rules, reasons, summary, help = true)
        }
        if (input.pauseActive || input.manualMode == DayMode.PAUSE) {
            rules += "M-PAUSE"
            reasons += "Mode pause choisi : aucune justification n'est nécessaire."
            return pauseDecision(rules, reasons, summary, help = false)
        }

        // 2. Mode suggéré à partir des données déclarées (toutes facultatives).
        val suggested: DayMode = when {
            c?.fatigue != null && c.fatigue >= Thresholds.HIGH_FATIGUE -> {
                rules += "RA-01"
                reasons += "Fatigue déclarée à ${c.fatigue}/10."
                DayMode.PRESERVATION
            }
            c?.sleepQuality != null && c.sleepQuality <= Thresholds.BAD_SLEEP -> {
                rules += "RA-01"
                reasons += "Mauvaise nuit déclarée (sommeil ${c.sleepQuality}/10)."
                DayMode.PRESERVATION
            }
            c == null || c.isEmpty -> {
                rules += "R-DEFAUT"
                reasons += "Pas de check-in aujourd'hui : mode doux par défaut, sans aucune conséquence."
                DayMode.PROGRESSION_DOUCE
            }
            isIntermediate(c) -> {
                rules += "R-DOUX"
                reasons += intermediateReasons(c)
                DayMode.PROGRESSION_DOUCE
            }
            else -> {
                rules += "R-CONSOLIDATION"
                reasons += "Fatigue modérée et attention disponible d'après ton check-in."
                DayMode.CONSOLIDATION
            }
        }

        val manual = input.manualMode
        val mode = manual ?: suggested
        if (manual != null) {
            rules += "M-CHOIX"
            reasons.add(0, "Mode choisi par toi : ${manual.label}. Il reste modifiable à tout moment.")
        }

        // 3. Contexte : soirée protégée, jour de repos.
        val late = input.bedtimeMinutes - input.nowMinutes < Thresholds.EVENING_BUFFER_MINUTES
        if (late) {
            rules += "R-SOMMEIL"
            notes += "La soirée est protégée : aucune tâche n'est proposée près de l'heure du coucher."
        }
        val candidates = candidateTasks(input)
        if (input.dayType == DayType.REPOS && input.tasks.any { it.isProfessional && it.status.isOpen && !it.isEssential }) {
            rules += "R-REPOS"
            notes += "Jour de repos : les tâches professionnelles non réalisées ne sont pas transférées automatiquement."
        }

        // 4. Suggestions (au plus 3).
        val suggestions = mutableListOf<Suggestion>()
        if (late) {
            suggestions += restSuggestion(
                "rest:soir",
                "Préparer le coucher",
                "Diminuer les sollicitations numériques. Rien d'autre n'est attendu ce soir.",
                "R-SOMMEIL",
                "Heure du coucher proche : le sommeil est protégé.",
            )
        } else {
            when (mode) {
                DayMode.PRESERVATION -> buildPreservation(input, candidates, suggestions, rules)
                DayMode.PROGRESSION_DOUCE -> buildGentle(input, candidates, suggestions, rules)
                DayMode.CONSOLIDATION -> {
                    buildConsolidation(input, candidates, suggestions, rules)
                    rules += "RA-05"
                    notes += "Journée plus favorable : pas de rattrapage ni de « dette de productivité ». " +
                        "Un ou deux blocs suffisent."
                }
                DayMode.PAUSE -> Unit
            }
        }

        val level = when (mode) {
            DayMode.PRESERVATION -> NotificationLevel.MINIMAL
            DayMode.PROGRESSION_DOUCE -> NotificationLevel.REDUIT
            DayMode.CONSOLIDATION -> NotificationLevel.NORMAL
            DayMode.PAUSE -> NotificationLevel.ESSENTIEL_SEULEMENT
        }

        return Decision(
            suggestedMode = suggested,
            mode = mode,
            modeIsManual = manual != null,
            modeReasons = reasons,
            firedRules = rules.distinct(),
            suggestions = suggestions.distinctBy { it.key }.take(MAX_SUGGESTIONS),
            notificationLevel = level,
            showHelpResources = false,
            notes = notes,
            inputSummary = summary,
        )
    }

    // --- Modes -------------------------------------------------------------------------------

    private fun buildPreservation(
        input: Input,
        candidates: List<Task>,
        out: MutableList<Suggestion>,
        rules: MutableList<String>,
    ) {
        val essential = candidates.firstOrNull { it.isEssential || it.priorityDay == input.today }
        if (essential != null) {
            val ladder = TaskShrinker.ladder(essential.firstStep.ifBlank { essential.title })
            out += Suggestion(
                key = "task:${essential.id}",
                kind = SuggestionKind.TACHE,
                title = essential.firstStep.ifBlank { ladder.twoMinutes },
                detail = "Version minimale de « ${essential.title} ». Facultatif : tu peux aussi ne rien faire.",
                minutes = 2,
                ruleId = "MODE-PRESERVATION",
                reason = "Mode Préservation : une seule tâche essentielle, en version minimale et facultative.",
                taskId = essential.id,
            )
        }
        out += lowEnergyHabitOrRest(input, rules, preservation = true)
    }

    private fun buildGentle(
        input: Input,
        candidates: List<Task>,
        out: MutableList<Suggestion>,
        rules: MutableList<String>,
    ) {
        candidates.firstOrNull()?.let { out += taskSuggestion(it, input, 10, 25, "MODE-DOUX", rules) }
        out += lowEnergyHabitOrRest(input, rules, preservation = false)
        input.habits.firstOrNull { !it.doneToday && it.definition.energy != Energy.ELEVEE && "habit:${it.definition.id}" !in input.dismissedKeys && out.none { s -> s.habitId == it.definition.id } }
            ?.let { out += habitSuggestion(it, "MODE-DOUX", "Habitude en essai, compatible avec une énergie intermédiaire.") }
        if (out.isEmpty()) out += activationSuggestion()
    }

    private fun buildConsolidation(
        input: Input,
        candidates: List<Task>,
        out: MutableList<Suggestion>,
        rules: MutableList<String>,
    ) {
        candidates.take(2).forEach { out += taskSuggestion(it, input, 25, 45, "MODE-CONSOLIDATION", rules) }
        out += Suggestion(
            key = "rest:pause-protegee",
            kind = SuggestionKind.RECUPERATION,
            title = "Pause protégée de 10 à 15 minutes entre deux blocs",
            detail = "Se lever, boire de l'eau, regarder au loin. La pause fait partie du plan.",
            minutes = 15,
            ruleId = "MODE-CONSOLIDATION",
            reason = "Mode Consolidation : un à deux blocs de 25 à 45 min avec une pause protégée.",
        )
        if (out.size < MAX_SUGGESTIONS) {
            input.habits.firstOrNull { !it.doneToday && "habit:${it.definition.id}" !in input.dismissedKeys }
                ?.let { out += habitSuggestion(it, "MODE-CONSOLIDATION", "Habitude en essai.") }
        }
    }

    private fun pauseDecision(
        rules: List<String>,
        reasons: List<String>,
        summary: String,
        help: Boolean,
    ): Decision {
        val suggestions = buildList {
            if (help) {
                add(
                    Suggestion(
                        key = "help",
                        kind = SuggestionKind.AIDE,
                        title = "Contacter une aide humaine",
                        detail = "Numéros d'écoute et d'urgence, ou ton contact de confiance.",
                        minutes = null,
                        ruleId = "RA-06",
                        reason = "La priorité est ta sécurité, pas la productivité.",
                    ),
                )
            }
            add(
                restSuggestion(
                    "rest:pause",
                    "Ne rien faire est une option valable",
                    "Les rappels non essentiels sont suspendus. Reprends quand tu veux.",
                    rules.first(),
                    if (help) "Optimisation arrêtée (RA-06)." else "Pause choisie, sans justification.",
                ),
            )
        }
        return Decision(
            suggestedMode = DayMode.PAUSE,
            mode = DayMode.PAUSE,
            modeIsManual = !help,
            modeReasons = reasons,
            firedRules = rules,
            suggestions = suggestions,
            notificationLevel = NotificationLevel.ESSENTIEL_SEULEMENT,
            showHelpResources = help,
            notes = emptyList(),
            inputSummary = summary,
        )
    }

    // --- Construction des suggestions ----------------------------------------------------------

    /** Tâches ouvertes, prévues aujourd'hui ou sans date, triées par priorité. */
    fun candidateTasks(input: Input): List<Task> {
        val openParents = input.tasks
            .filter { it.parentId != null && it.status.isOpen }
            .mapNotNull { it.parentId }
            .toSet()
        val doneIds = input.tasks.filter { it.status == TaskStatus.FAITE }.map { it.id }.toSet()
        return input.tasks
            .asSequence()
            .filter { it.status.isOpen }
            .filter { it.plannedDay == null || it.plannedDay <= input.today }
            .filter { it.id !in openParents } // on propose plutôt la sous-étape
            .filter { it.dependsOnTaskId == null || it.dependsOnTaskId in doneIds }
            .filter { !(input.dayType == DayType.REPOS && it.isProfessional && !it.isEssential) }
            .filter { "task:${it.id}" !in input.dismissedKeys }
            .sortedWith(
                compareByDescending<Task> { it.priorityDay == input.today }
                    .thenByDescending { it.isEssential }
                    .thenByDescending { it.status == TaskStatus.EN_COURS }
                    .thenBy { Quadrant.rank(it.quadrant) }
                    .thenByDescending { it.importance }
                    .thenBy { it.deadlineDay ?: Long.MAX_VALUE }
                    .thenBy { it.plannedDay ?: Long.MAX_VALUE }
                    .thenBy { it.createdAt },
            )
            .toList()
    }

    private fun taskSuggestion(
        task: Task,
        input: Input,
        minMinutes: Int,
        maxMinutes: Int,
        modeRule: String,
        rules: MutableList<String>,
    ): Suggestion {
        if (task.postponeCount >= Thresholds.BLOCKED_POSTPONES) {
            rules += "RA-02"
            val ladder = TaskShrinker.ladder(task.title)
            return Suggestion(
                key = "task:${task.id}",
                kind = SuggestionKind.TACHE,
                title = task.firstStep.ifBlank { ladder.twoMinutes },
                detail = "Version réduite de « ${task.title} », avec démarrage guidé.",
                minutes = 2,
                ruleId = "RA-02",
                reason = "Cette tâche a été reportée ${task.postponeCount} fois : sa taille est réduite " +
                    "et une étape non essentielle est retirée.",
                taskId = task.id,
            )
        }
        val minutes = task.durationMinutes.coerceIn(minMinutes, maxMinutes)
        val why = buildString {
            when {
                task.priorityDay == input.today -> append("Priorité choisie pour aujourd'hui")
                task.isEssential -> append("Tâche marquée essentielle")
                task.status == TaskStatus.EN_COURS -> append("Tâche déjà commencée")
                else -> append("Prochaine tâche disponible")
            }
            append(" ; bloc de $minMinutes à $maxMinutes min adapté au mode du jour.")
        }
        val resume = task.resumeNote.takeIf { it.isNotBlank() }?.let { " Point de reprise : $it" }.orEmpty()
        return Suggestion(
            key = "task:${task.id}",
            kind = SuggestionKind.TACHE,
            title = task.title,
            detail = "Bloc de $minutes min.$resume",
            minutes = minutes,
            ruleId = modeRule,
            reason = why,
            taskId = task.id,
        )
    }

    private fun lowEnergyHabitOrRest(input: Input, rules: MutableList<String>, preservation: Boolean): Suggestion {
        val habit = input.habits.firstOrNull {
            !it.doneToday && it.definition.energy == Energy.BASSE && "habit:${it.definition.id}" !in input.dismissedKeys
        }
        if (habit != null) {
            return habitSuggestion(
                habit,
                if (preservation) "MODE-PRESERVATION" else "MODE-DOUX",
                "Activité de récupération à faible énergie, issue de tes habitudes en essai.",
                minimal = true,
            )
        }
        return if (preservation) {
            restSuggestion(
                "rest:preservation",
                "Repos ou récupération",
                "S'allonger 10 minutes, boire un verre d'eau, ou ne rien faire. C'est un choix valable.",
                "MODE-PRESERVATION",
                "Mode Préservation : soutien au repos.",
            )
        } else {
            restSuggestion(
                "rest:recuperation",
                "Marche douce de 10 minutes ou pause sans écran",
                "Activité de récupération facultative, à ton rythme.",
                "MODE-DOUX",
                "Mode Progression douce : un bloc court et une activité de récupération.",
            )
        }
    }

    private fun habitSuggestion(
        h: HabitCandidate,
        rule: String,
        reason: String,
        minimal: Boolean = false,
    ): Suggestion {
        val minutes = if (minimal) h.definition.minMinutes else h.plan.targetMinutes
        val trigger = h.plan.trigger.ifBlank { h.definition.trigger }
        return Suggestion(
            key = "habit:${h.definition.id}",
            kind = SuggestionKind.HABITUDE,
            title = h.definition.name,
            detail = "Version de $minutes min. Déclencheur : $trigger.",
            minutes = minutes,
            ruleId = rule,
            reason = reason,
            habitId = h.definition.id,
        )
    }

    private fun restSuggestion(key: String, title: String, detail: String, rule: String, reason: String) =
        Suggestion(key, SuggestionKind.REPOS, title, detail, null, rule, reason)

    private fun activationSuggestion() = Suggestion(
        key = "activation",
        kind = SuggestionKind.RECUPERATION,
        title = "Choisir une petite activité signifiante (5 min)",
        detail = "Sans attendre d'en avoir envie : arroser une plante, écrire à un proche, sortir prendre l'air.",
        minutes = 5,
        ruleId = "R-ACTIVATION",
        reason = "Activation graduée : une action courte et accessible, sans exiger d'envie préalable.",
    )

    // --- Utilitaires ------------------------------------------------------------------------

    internal fun isIntermediate(c: DailyCheckIn): Boolean =
        (c.fatigue != null && c.fatigue >= Thresholds.INTERMEDIATE_FATIGUE) ||
            (c.motivation != null && c.motivation <= Thresholds.LOW_MOTIVATION) ||
            (c.attention != null && c.attention <= Thresholds.LOW_ATTENTION) ||
            (c.sleepQuality != null && c.sleepQuality <= Thresholds.MEDIOCRE_SLEEP)

    private fun intermediateReasons(c: DailyCheckIn): String {
        val parts = buildList {
            if (c.fatigue != null && c.fatigue >= Thresholds.INTERMEDIATE_FATIGUE) add("fatigue ${c.fatigue}/10")
            if (c.motivation != null && c.motivation <= Thresholds.LOW_MOTIVATION) add("envie d'agir ${c.motivation}/10")
            if (c.attention != null && c.attention <= Thresholds.LOW_ATTENTION) add("concentration ${c.attention}/10")
            if (c.sleepQuality != null && c.sleepQuality <= Thresholds.MEDIOCRE_SLEEP) add("sommeil ${c.sleepQuality}/10")
        }
        return "Énergie intermédiaire déclarée (${parts.joinToString(", ")})."
    }

    private fun summarize(input: Input): String {
        val c = input.checkIn
        fun v(x: Int?) = x?.toString() ?: "–"
        return buildString {
            append("motivation=${v(c?.motivation)}; plaisir=${v(c?.pleasure)}; fatigue=${v(c?.fatigue)}; ")
            append("concentration=${v(c?.attention)}; sommeil=${v(c?.sleepQuality)}; ")
            append("journée=${input.dayType.label}; pause=${input.pauseActive}; ")
            append("mode choisi=${input.manualMode?.label ?: "auto"}; ")
            append("tâches ouvertes=${input.tasks.count { it.status.isOpen }}; habitudes en essai=${input.habits.size}")
        }
    }
}
