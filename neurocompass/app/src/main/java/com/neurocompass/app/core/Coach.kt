package com.neurocompass.app.core

/**
 * Coach (M08 / §09).
 *
 * Version locale et déterministe : elle couvre les cas d'usage « débloquer le démarrage »,
 * « réorganiser », « apprendre », « expliquer » et « faire le bilan », avec les garde-fous
 * cliniques. Un coach IA distant pourra être branché via [RemoteCoach] ; il ne sera jamais
 * indispensable (EF-07) et la sécurité reste toujours traitée localement.
 */
class LocalCoach {

    enum class Action(val label: String) {
        AIDE_DEMARRAGE("Aide-moi à commencer"),
        PRESERVATION("Passer en Préservation"),
        PAUSE("Mode pause"),
        RESSOURCES("Ressources d'aide"),
        REVISION("Réviser maintenant"),
        BILAN("Voir le bilan"),
        CHECKIN("Faire le check-in"),
    }

    data class Context(
        val decision: AdaptiveEngine.Decision? = null,
        val dueCards: Int = 0,
        val weekSummary: String? = null,
        val nextTaskTitle: String? = null,
    )

    data class Reply(
        val text: String,
        val actions: List<Action> = emptyList(),
        val safety: Boolean = false,
        val startTarget: String? = null,
    )

    fun reply(message: String, ctx: Context): Reply {
        val n = SafetyDetector.normalize(message)

        if (SafetyDetector.isDistress(message)) {
            return Reply(
                text = "Merci de l'avoir écrit. Ce que tu traverses compte plus que n'importe quelle tâche. " +
                    "J'arrête toutes les suggestions de productivité. Si tu es en danger ou si des idées " +
                    "suicidaires sont présentes, appelle maintenant le 3114 (24h/24, gratuit) ou le 112, " +
                    "ou contacte la personne de confiance que tu as choisie. Tu n'as pas à rester seul·e avec ça.",
                actions = listOf(Action.RESSOURCES, Action.PAUSE),
                safety = true,
            )
        }
        if (SafetyDetector.isMedical(message)) {
            return Reply(
                text = "Je ne peux pas conseiller de prendre, modifier ou arrêter un médicament, un complément " +
                    "ou un appareil (comme une PPC). Ces décisions se prennent avec ton médecin ou ton pharmacien. " +
                    "Je peux en revanche t'aider à préparer tes questions pour ce rendez-vous. " +
                    "Si ta question portait sur autre chose, n'hésite pas à la reformuler.",
            )
        }
        if (SafetyDetector.mentionsDopamine(message)) {
            return Reply(
                text = "L'application ne mesure pas la dopamine et ne « répare » pas le cerveau. Un manque de " +
                    "motivation n'a pas forcément une origine dopaminergique : fatigue, sommeil, contexte et " +
                    "humeur jouent aussi. Ce qu'on peut faire ici : une action très courte, ou le repos.",
                actions = listOf(Action.AIDE_DEMARRAGE),
            )
        }

        val stuck = Regex("""(n'arrive pas|n arrive pas|narrive pas|bloque|bloquee?|impossible de|pas reussi|procrastin|commencer|demarrer|ouvrir)""")
        if (stuck.containsMatchIn(n)) {
            val target = extractTarget(message) ?: ctx.nextTaskTitle
            val ladder = TaskShrinker.ladder(if (target != null) "lire $target" else "cette tâche")
            val text = if (target != null) {
                "On réduit au minimum pour « $target ». Tu peux essayer : " +
                    "1) ${ladder.thirtySeconds.replaceFirstChar { it.lowercase() }}, 2) identifier une section, 3) lire trois lignes. " +
                    "Rien de plus n'est attendu. Tu peux aussi choisir le repos."
            } else {
                "On peut réduire la tâche : une version de 2 minutes, puis 30 secondes, puis une simple " +
                    "préparation. Tu peux essayer 2 minutes, ou choisir le repos."
            }
            return Reply(text, listOf(Action.AIDE_DEMARRAGE), startTarget = target)
        }

        if (Regex("""(nuit difficile|mal dormi|pas dormi|insomnie|reveille|fatigue|epuise|creve|vide)""").containsMatchIn(n)) {
            return Reply(
                text = "Nuit ou journée difficile : on peut réduire le plan. Je te propose le mode Préservation : " +
                    "on garde seulement les obligations indispensables et les pauses, aucune notification " +
                    "insistante. Tu restes libre de garder ton plan actuel.",
                actions = listOf(Action.PRESERVATION, Action.PAUSE),
            )
        }

        if (Regex("""(pourquoi|explique|raison)""").containsMatchIn(n)) {
            val d = ctx.decision
            if (d == null) return Reply("Aucune recommandation n'est active pour le moment.")
            val next = d.nextAction
            val text = buildString {
                append("Mode du jour : ${d.mode.label}. ")
                append(d.modeReasons.joinToString(" "))
                if (next != null) append(" Prochaine action proposée : « ${next.title} », car ${next.reason.replaceFirstChar { it.lowercase() }}")
                append(" Règles appliquées : ${d.firedRules.joinToString(", ")} (moteur v${d.engineVersion}). ")
                append("Limites : ce sont des seuils de conception, pas des seuils médicaux ; tout reste modifiable.")
            }
            return Reply(text)
        }

        if (Regex("""(bilan|semaine|synthese|resume)""").containsMatchIn(n)) {
            return Reply(
                text = (ctx.weekSummary ?: "Pas encore assez de données pour une synthèse.") +
                    " Ces tendances sont descriptives : elles ne prouvent aucune causalité.",
                actions = listOf(Action.BILAN),
            )
        }

        if (Regex("""(aws|revis|apprend|certif|cours|lecon)""").containsMatchIn(n)) {
            val text = if (ctx.dueCards > 0) {
                "Tu as ${ctx.dueCards} carte(s) de révision prête(s). Une micro-séance de 5 questions suffit ; " +
                    "tu peux t'arrêter après une seule."
            } else {
                "Aucune carte à réviser aujourd'hui. Tu peux ajouter une question/réponse dans le projet AWS " +
                    "(rappel actif), ou garder ce temps pour autre chose."
            }
            return Reply(text, if (ctx.dueCards > 0) listOf(Action.REVISION) else emptyList())
        }

        return Reply(
            text = "Je peux t'aider à démarrer une tâche, réorganiser une journée difficile, expliquer une " +
                "suggestion, préparer une révision AWS ou faire le bilan. Tu peux aussi simplement choisir le repos.",
            actions = listOf(Action.AIDE_DEMARRAGE, Action.CHECKIN),
        )
    }

    /** « Je n'arrive pas à ouvrir mon DAT-G » → « DAT-G ». */
    internal fun extractTarget(message: String): String? {
        val m = Regex(
            """(?:ouvrir|commencer|démarrer|demarrer|lire|faire|attaquer|reprendre)\s+(?:à\s+|a\s+)?(?:mon |ma |mes |le |la |les |l'|l’|ce |cette )?(.+)$""",
            RegexOption.IGNORE_CASE,
        ).find(message.trim().trimEnd('.', '!', '?')) ?: return null
        return m.groupValues[1].trim().takeIf { it.isNotBlank() && it.length <= 60 }
    }
}

/** Point d'extension pour un futur coach IA (Phase 2). */
fun interface RemoteCoach {
    suspend fun reply(message: String, context: LocalCoach.Context): LocalCoach.Reply
}

class CoachService(
    private val local: LocalCoach = LocalCoach(),
    private val remote: RemoteCoach? = null,
) {
    enum class Source { LOCAL, DISTANT }

    /**
     * La sécurité est toujours traitée localement. L'IA distante n'est utilisée que si
     * l'utilisateur l'a activée ; en cas d'indisponibilité, le coach local répond (EF-07).
     */
    suspend fun reply(message: String, ctx: LocalCoach.Context, aiEnabled: Boolean): Pair<LocalCoach.Reply, Source> {
        if (SafetyDetector.isDistress(message) || SafetyDetector.isMedical(message)) {
            return local.reply(message, ctx) to Source.LOCAL
        }
        if (aiEnabled && remote != null) {
            try {
                return remote.reply(message, ctx) to Source.DISTANT
            } catch (e: Exception) {
                // Mode dégradé sans IA (OPS-01).
            }
        }
        return local.reply(message, ctx) to Source.LOCAL
    }
}
