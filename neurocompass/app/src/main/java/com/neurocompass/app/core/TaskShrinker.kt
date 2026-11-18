package com.neurocompass.app.core

import java.util.Locale

/**
 * Réduction de la taille d'une tâche (EF-03, RA-02).
 *
 * Pour toute tâche on propose successivement :
 *  - éventuellement une version réduite (quantité diminuée) ;
 *  - une action de 2 minutes ;
 *  - une action de 30 secondes ;
 *  - une simple préparation.
 *
 * Moteur purement déterministe : aucune IA n'est nécessaire (EF-07).
 */
object TaskShrinker {

    data class Ladder(
        val original: String,
        val reduced: String?,
        val twoMinutes: String,
        val thirtySeconds: String,
        val preparation: String,
    ) {
        /** Étapes proposées dans l'ordre EF-03 : 2 min → 30 s → préparation. */
        val startSteps: List<String> get() = listOf(twoMinutes, thirtySeconds, preparation)
    }

    private val french = Locale.FRENCH

    private val quantityRegex = Regex(
        """(\d+)\s*(pages?|chapitres?|exercices?|questions?|mails?|e-mails?|messages?|lignes?|slides?|diapos?|sections?|fiches?|modules?|leçons?|cartes?)""",
        RegexOption.IGNORE_CASE,
    )

    private val leadingDeterminers = listOf(
        "sur ", "le ", "la ", "les ", "l'", "l’", "mon ", "ma ", "mes ", "un ", "une ", "des ", "du ", "de la ", "de l'", "ce ", "cet ", "cette ", "ces ",
    )

    fun ladder(title: String): Ladder {
        val original = title.trim().trimEnd('.', ' ').ifBlank { "cette tâche" }
        val lower = original.lowercase(french)
        val words = lower.split(Regex("\\s+"), limit = 2)
        val verb = words.first()
        val rest = original.split(Regex("\\s+"), limit = 2).getOrNull(1).orEmpty()
        val obj = objectOf(rest).ifBlank { original }
        val reduced = reduceQuantity(original)

        val ladder = when {
            verb in setOf("lire", "relire", "parcourir", "analyser", "étudier", "etudier") && words.size > 1 -> Ladder(
                original = original,
                reduced = reduced,
                twoMinutes = "Identifier une section de $obj et en lire trois lignes",
                thirtySeconds = "Ouvrir le fichier $obj",
                preparation = "Mettre $obj à portée (onglet ouvert ou document posé devant toi)",
            )
            verb in setOf("écrire", "ecrire", "rédiger", "rediger", "compléter", "completer", "finaliser", "terminer", "synthétiser", "synthetiser") && words.size > 1 -> Ladder(
                original = original,
                reduced = reduced,
                twoMinutes = "Écrire une phrase brouillon pour $obj (imparfaite, c'est permis)",
                thirtySeconds = "Ouvrir le document $obj et écrire un titre",
                preparation = "Créer ou ouvrir un document vide pour $obj",
            )
            verb in setOf("réviser", "reviser", "apprendre", "travailler", "suivre", "approfondir") && words.size > 1 -> Ladder(
                original = original,
                reduced = reduced,
                twoMinutes = "Répondre à une seule question sur $obj",
                thirtySeconds = "Ouvrir le support de $obj",
                preparation = "Poser le support de $obj à portée de main",
            )
            verb in setOf("appeler", "contacter", "téléphoner", "telephoner", "joindre") && words.size > 1 -> Ladder(
                original = original,
                reduced = null,
                twoMinutes = "Noter les deux points à dire à $obj",
                thirtySeconds = "Afficher le numéro ou l'adresse de $obj",
                preparation = "Choisir un moment pour contacter $obj",
            )
            verb in setOf("envoyer", "répondre", "repondre", "relancer") -> Ladder(
                original = original,
                reduced = reduced,
                twoMinutes = "Écrire la première phrase du message",
                thirtySeconds = "Ouvrir la messagerie",
                preparation = "Repérer le message concerné",
            )
            verb in setOf("ranger", "nettoyer", "trier", "classer") && words.size > 1 -> Ladder(
                original = original,
                reduced = null,
                twoMinutes = "Ranger cinq objets ($obj)",
                thirtySeconds = "Ranger un seul objet",
                preparation = "Choisir la zone à ranger",
            )
            else -> Ladder(
                original = original,
                reduced = reduced,
                twoMinutes = "Faire 2 minutes de « $original », puis s'arrêter si besoin",
                thirtySeconds = "Identifier la toute première étape de « $original »",
                preparation = "Préparer ce qu'il faut pour « $original »",
            )
        }
        return ladder.copy(
            reduced = ladder.reduced?.capitalized(),
            twoMinutes = ladder.twoMinutes.capitalized(),
            thirtySeconds = ladder.thirtySeconds.capitalized(),
            preparation = ladder.preparation.capitalized(),
        )
    }

    /** « 60 pages de DAT-G » → « DAT-G » ; « mon DAT-G » → « DAT-G ». */
    internal fun objectOf(rest: String): String {
        var r = rest.trim()
        val q = Regex(
            """^\d+\s*\p{L}+\s+(?:du |de la |de l'|de l’|des |de |d'|d’)(.+)$""",
            RegexOption.IGNORE_CASE,
        ).find(r)
        if (q != null) r = q.groupValues[1].trim()
        var changed = true
        while (changed) {
            changed = false
            for (d in leadingDeterminers) {
                if (r.lowercase(french).startsWith(d)) {
                    r = r.substring(d.length).trim()
                    changed = true
                }
            }
        }
        return r
    }

    /** « Lire 60 pages de DAT-G » → « Lire 5 pages de DAT-G ». Null si aucune quantité. */
    internal fun reduceQuantity(title: String): String? {
        val m = quantityRegex.find(title) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        if (n <= 1) return null
        val small = when {
            n <= 3 -> 1
            else -> (n / 10).coerceIn(1, 5)
        }
        if (small >= n) return null
        val unit = m.groupValues[2]
        val singularUnit = if (small == 1) unit.removeSuffix("s") else unit
        return title.replaceRange(m.range, "$small $singularUnit")
    }

    private fun String.capitalized(): String =
        replaceFirstChar { if (it.isLowerCase()) it.titlecase(french) else it.toString() }
}
