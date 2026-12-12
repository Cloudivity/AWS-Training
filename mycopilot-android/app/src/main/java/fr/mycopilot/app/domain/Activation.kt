package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.ActivityCategory
import fr.mycopilot.app.data.db.ActivityEntity
import fr.mycopilot.app.data.db.BlockReason
import fr.mycopilot.app.data.db.CheckInEntity
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.data.db.ExperienceEntity
import fr.mycopilot.app.data.db.ExperienceStatus
import fr.mycopilot.app.data.db.FocusSessionEntity
import fr.mycopilot.app.data.db.FocusStatus
import fr.mycopilot.app.data.db.Remedy
import fr.mycopilot.app.data.db.StarterLogEntity
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/*
 * Activation : agir avant l'envie. Quand le plaisir anticipé manque (anhédonie) et que l'effort paraît énorme,
 * l'application propose de petites actions, mesure ce qui est réellement vécu et le montre.
 * Tout ce fichier est pur (sans Android) et testé.
 */

/** Énergie disponible d'après le check-in du jour (échelles 0–10) : la fatigue forte abaisse l'énergie déclarée. */
object EnergyLevel {
    fun from(checkIn: CheckInEntity?): Energy? {
        if (checkIn == null) return null
        val energy = checkIn.energy ?: checkIn.fatigue?.let { 10 - it } ?: return null
        val tired = (checkIn.fatigue ?: 0) >= 8
        return when {
            energy <= 3 || tired -> Energy.FAIBLE
            energy <= 6 -> Energy.MOYENNE
            else -> Energy.ELEVEE
        }
    }

    /** Une activité convient si elle ne demande pas plus que l'énergie disponible. */
    fun fits(needed: Energy, available: Energy?): Boolean = available == null || needed.ordinal <= available.ordinal

    /** Brouillard : concentration déclarée basse aujourd'hui. */
    fun foggy(checkIn: CheckInEntity?, threshold: Int = 3): Boolean = (checkIn?.concentration ?: Int.MAX_VALUE) <= threshold
}

/** Moyennes prévu / vécu sur un ensemble d'expériences. */
data class Gap(val count: Int, val expected: Double, val actual: Double) {
    val delta: Double get() = actual - expected
}

/** Bilan d'une activité du menu : nombre d'expériences vécues et plaisir réellement noté. */
data class ActivityStats(val count: Int, val avgActual: Double?, val avgExpected: Double?, val lastAt: Long?)

object ExperienceInsights {
    private fun lived(list: List<ExperienceEntity>) = list.filter { it.status == ExperienceStatus.VECUE }

    fun pleasureGap(list: List<ExperienceEntity>): Gap? = gap(lived(list).mapNotNull { e ->
        val x = e.expectedPleasure ?: return@mapNotNull null
        val y = e.actualPleasure ?: return@mapNotNull null
        x to y
    })

    fun effortGap(list: List<ExperienceEntity>): Gap? = gap(lived(list).mapNotNull { e ->
        val x = e.expectedEffort ?: return@mapNotNull null
        val y = e.actualEffort ?: return@mapNotNull null
        x to y
    })

    private fun gap(pairs: List<Pair<Int, Int>>): Gap? =
        if (pairs.isEmpty()) null else Gap(pairs.size, pairs.map { it.first }.average(), pairs.map { it.second }.average())

    /** Écart de plaisir par activité (ou titre), les plus sous-estimées d'abord ; au moins [minCount] expériences. */
    fun byTitle(list: List<ExperienceEntity>, minCount: Int = 2): List<Pair<String, Gap>> =
        lived(list).groupBy { it.title }
            .mapNotNull { (title, items) -> pleasureGap(items)?.takeIf { it.count >= minCount }?.let { title to it } }
            .sortedByDescending { it.second.delta }

    fun statsByActivity(list: List<ExperienceEntity>): Map<Long, ActivityStats> =
        lived(list).filter { it.activityId != null }.groupBy { it.activityId!! }.mapValues { (_, items) ->
            ActivityStats(
                count = items.size,
                avgActual = items.mapNotNull { it.actualPleasure }.takeIf { it.isNotEmpty() }?.average(),
                avgExpected = items.mapNotNull { it.expectedPleasure }.takeIf { it.isNotEmpty() }?.average(),
                lastAt = items.maxOfOrNull { it.doneAt ?: it.plannedAt },
            )
        }

    fun fmt(x: Double): String = String.format(Locale.FRANCE, "%.1f", x).removeSuffix(",0")

    /** Phrase principale de l'écran « Prévu / vécu ». */
    fun pleasureHeadline(g: Gap): String {
        val base = "Sur ${g.count} expérience${if (g.count > 1) "s" else ""}, vous prévoyez en moyenne ${fmt(g.expected)}/10 de plaisir et vous vivez ${fmt(g.actual)}/10."
        return base + " " + when {
            g.delta >= 1 -> "Votre envie à l'avance sous-estime ce que vous vivez : c'est fréquent quand l'envie manque. Fiez-vous aux chiffres plutôt qu'à l'envie."
            g.delta <= -1 -> "En ce moment c'est moins bien que prévu : choisissez plus court ou plus simple. C'est une donnée, pas un échec."
            else -> "Vos prévisions sont proches de ce que vous vivez."
        }
    }

    fun effortHeadline(g: Gap): String =
        "Effort prévu ${fmt(g.expected)}/10, vécu ${fmt(g.actual)}/10. " + when {
            g.delta <= -1 -> "C'est souvent moins dur que prévu : le plus difficile est de commencer."
            g.delta >= 1 -> "C'est plus dur que prévu : découpez davantage ou choisissez un meilleur moment."
            else -> "Vos estimations d'effort sont justes."
        }

    /** Retour immédiat après avoir noté une expérience. */
    fun feedback(e: ExperienceEntity): String {
        val parts = mutableListOf<String>()
        val ep = e.expectedPleasure; val ap = e.actualPleasure
        if (ep != null && ap != null) parts += when {
            ap - ep >= 2 -> "Plaisir prévu $ep, vécu $ap : votre cerveau avait sous-estimé de ${ap - ep} points."
            ap > ep -> "Plaisir prévu $ep, vécu $ap : un peu mieux que prévu."
            ap == ep -> "Plaisir prévu $ep, vécu $ap : exactement comme prévu."
            else -> "Plaisir prévu $ep, vécu $ap : moins bien cette fois. C'est une donnée, pas un échec."
        }
        val ee = e.expectedEffort; val ae = e.actualEffort
        if (ee != null && ae != null && abs(ae - ee) >= 2) parts += if (ae < ee) "Effort prévu $ee, vécu $ae : moins dur que prévu." else "Effort prévu $ee, vécu $ae : plus dur que prévu."
        if (parts.isEmpty()) parts += "C'est noté. Chaque expérience rend le tableau plus juste."
        return parts.joinToString(" ")
    }
}

/** Menu d'activités : filtres et tirage pondéré (le plaisir déjà vécu compte, la nouveauté aussi). */
object ActivityPicker {
    fun filter(all: List<ActivityEntity>, energy: Energy?, maxMinutes: Int?, category: ActivityCategory?): List<ActivityEntity> =
        all.filter { !it.archived && EnergyLevel.fits(it.energy, energy) && (maxMinutes == null || it.minutes <= maxMinutes) && (category == null || it.category == category) }

    fun weight(a: ActivityEntity, stats: ActivityStats?, now: Long): Double {
        var w = if (stats == null || stats.avgActual == null) 6.0 else 1.0 + stats.avgActual
        if (stats?.lastAt != null && now - stats.lastAt < 12 * 3_600_000L) w *= 0.5
        return w
    }

    fun pick(candidates: List<ActivityEntity>, stats: Map<Long, ActivityStats>, exclude: Set<Long>, now: Long, random: Random = Random.Default): ActivityEntity? {
        val pool = candidates.filter { it.id !in exclude }.ifEmpty { candidates }
        if (pool.isEmpty()) return null
        val weights = pool.map { weight(it, stats[it.id], now) }
        var r = random.nextDouble() * weights.sum()
        pool.forEachIndexed { i, a -> r -= weights[i]; if (r <= 0) return a }
        return pool.last()
    }
}

/** Démarreur : remèdes selon ce qui bloque, et ce qui a vraiment aidé jusqu'ici. */
object StarterAdvisor {
    fun remediesFor(reason: BlockReason): List<Remedy> = when (reason) {
        BlockReason.FLOU -> listOf(Remedy.PREMIER_GESTE)
        BlockReason.TROP_GROS -> listOf(Remedy.DECOUPER)
        BlockReason.ENNUI -> listOf(Remedy.PLAISIR_ASSOCIE, Remedy.DEFI_CHRONO)
        BlockReason.PEUR -> listOf(Remedy.BROUILLON)
        BlockReason.ENERGIE -> listOf(Remedy.DEUX_MINUTES)
        BlockReason.ENVIE -> listOf(Remedy.PARI)
        BlockReason.AUTRE -> listOf(Remedy.CINQ_MINUTES)
    }

    fun defaultMinutes(remedy: Remedy): Int = when (remedy) {
        Remedy.PREMIER_GESTE, Remedy.DEUX_MINUTES -> 2
        Remedy.BROUILLON, Remedy.DEFI_CHRONO -> 10
        else -> 5
    }

    /** Explication courte, montrée avec le remède. */
    fun explain(remedy: Remedy): String = when (remedy) {
        Remedy.PREMIER_GESTE -> "Le cerveau démarre mieux sur un geste concret que sur une tâche floue. Quel est le tout premier geste physique ?"
        Remedy.DECOUPER -> "Une tâche trop grosse ne se commence pas : ses morceaux, si. Notez deux ou trois morceaux, le premier suffit pour aujourd'hui."
        Remedy.PLAISIR_ASSOCIE -> "Associez la tâche à quelque chose d'agréable, uniquement pendant qu'elle se fait : musique, podcast, boisson."
        Remedy.DEFI_CHRONO -> "Transformez-la en défi : pariez sur le temps nécessaire, puis battez le chrono."
        Remedy.BROUILLON -> "Une version moche d'abord. On améliorera après, ou pas : « suffisant » est un vrai objectif."
        Remedy.DEUX_MINUTES -> "Avec peu d'énergie, deux minutes comptent. Vous avez le droit d'arrêter ensuite."
        Remedy.PARI -> "L'envie vient souvent après avoir commencé, pas avant. Pariez sur le plaisir et l'effort, puis comparez après."
        Remedy.CINQ_MINUTES -> "Juste cinq minutes. Vous avez le droit d'arrêter ensuite, sans culpabilité."
    }

    /** Une session « a aidé » si au moins deux minutes de concentration ont eu lieu ou si elle s'est terminée. */
    fun helped(session: FocusSessionEntity?): Boolean? = when {
        session == null -> null
        session.status == FocusStatus.EN_COURS -> null
        else -> session.status == FocusStatus.TERMINEE || session.focusSeconds >= 120
    }

    data class Tally(val helped: Int, val total: Int)

    fun tally(logs: List<StarterLogEntity>, sessions: Map<Long, FocusSessionEntity>): Map<Remedy, Tally> =
        logs.groupBy { it.remedy }.mapValues { (_, items) ->
            val outcomes = items.mapNotNull { l -> l.focusSessionId?.let { helped(sessions[it]) } }
            Tally(outcomes.count { it }, outcomes.size)
        }.filterValues { it.total > 0 }

    fun tallyText(t: Tally): String = "a aidé ${t.helped} fois sur ${t.total}"

    /** Après trois reports, on propose de décider autrement plutôt que de relancer. */
    fun isStalled(task: TaskEntity?): Boolean = (task?.postponeCount ?: 0) >= 3
}

/** Une suggestion du mode brouillard : une seule chose à la fois. */
data class FogSuggestion(
    val kind: Kind,
    val title: String,
    val why: String,
    val step: String? = null,
    val minutes: Int = 5,
    val taskId: Long? = null,
    val activityId: Long? = null,
) {
    enum class Kind { TACHE, RECHARGE, PAUSE }

    /** Texte lu à voix haute. */
    fun spoken(): String = listOfNotNull(title, why, step?.let { "Premier geste : $it" }).joinToString(". ")
}

/** Mode brouillard : l'application choisit, dans l'ordre le plus utile, une chose à la fois. */
object FogAdvisor {
    fun suggestions(
        tasks: List<TaskEntity>,
        activities: List<ActivityEntity>,
        stats: Map<Long, ActivityStats>,
        energy: Energy?,
        todayEpoch: Long,
        now: Long,
        random: Random = Random.Default,
    ): List<FogSuggestion> {
        val open = tasks.filter { it.status.isOpen && it.status != TaskStatus.EN_ATTENTE && it.parentId == null }
        val minutes = if (energy == Energy.FAIBLE) 2 else 5
        fun taskItem(t: TaskEntity, why: String) = FogSuggestion(
            FogSuggestion.Kind.TACHE, t.title, why,
            step = t.resumeNote.takeIf { it.isNotBlank() } ?: t.firstStep.takeIf { it.isNotBlank() } ?: FirstSteps.suggest(t.title),
            minutes = minutes, taskId = t.id,
        )

        val seen = mutableSetOf<Long>()
        val taskItems = mutableListOf<FogSuggestion>()
        open.filter { it.resumeNote.isNotBlank() }.sortedByDescending { it.resumeAt ?: 0 }.take(1).forEach {
            seen += it.id; taskItems += taskItem(it, "Vous en étiez là : reprenez au point noté.")
        }
        open.filter { it.priorityDay == todayEpoch && it.id !in seen }.sortedBy { it.plannedStart ?: Long.MAX_VALUE }.forEach {
            seen += it.id; taskItems += taskItem(it, "Priorité du jour.")
        }
        open.filter { it.id !in seen && it.dueDate != null && it.dueDate <= todayEpoch }
            .sortedWith(compareByDescending<TaskEntity> { it.priority.weight }.thenBy { it.dueDate }).forEach {
                seen += it.id; taskItems += taskItem(it, if (it.dueDate!! < todayEpoch) "En retard : un petit pas suffit." else "Échéance aujourd'hui.")
            }

        // Recharges : une activité courte adaptée à l'énergie, et les soins de base.
        val short = ActivityPicker.filter(activities, energy ?: Energy.FAIBLE, 5, null)
        val care = short.filter { it.category == ActivityCategory.SOIN }
        val recharge = ActivityPicker.pick(short.filter { it.category != ActivityCategory.SOIN }, stats, emptySet(), now, random)
        fun act(a: ActivityEntity, why: String) = FogSuggestion(FogSuggestion.Kind.RECHARGE, a.title, why, step = a.hint.takeIf { it.isNotBlank() }, minutes = a.minutes, activityId = a.id)
        val rechargeItems = listOfNotNull(recharge?.let { act(it, "Pour recharger un peu avant de reprendre.") }) +
            care.take(2).map { act(it, "Un soin de base : le brouillard aime l'eau, l'air et le mouvement.") }

        val out = mutableListOf<FogSuggestion>()
        if (energy == Energy.FAIBLE) {
            out += rechargeItems.take(1); out += taskItems.take(2); out += rechargeItems.drop(1); out += taskItems.drop(2)
        } else {
            out += taskItems.take(2); out += rechargeItems.take(1); out += taskItems.drop(2); out += rechargeItems.drop(1)
        }
        out += FogSuggestion(
            FogSuggestion.Kind.PAUSE, "Une vraie pause de 5 minutes",
            "Rien ne convient ? C'est une information, pas un échec : 5 minutes sans écran, puis on réessaie.",
            minutes = 5,
        )
        return out
    }
}

/** Durée proposée par « Commencer » : courte quand l'énergie est basse, sinon l'estimation (5 à 25 min). */
object StartPlan {
    fun minutesFor(task: TaskEntity, energy: Energy?): Int = when {
        energy == Energy.FAIBLE -> 5
        task.estimateMin != null -> task.estimateMin.coerceIn(5, 25)
        else -> 10
    }
}
