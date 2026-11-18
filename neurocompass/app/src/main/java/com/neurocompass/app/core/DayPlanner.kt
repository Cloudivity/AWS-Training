package com.neurocompass.app.core

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Agenda adaptatif (M05, §07).
 *
 * Gabarits indicatifs par type de journée, raccourcis selon le mode du jour.
 * Règle de sécurité RA-03 : le planning ne déplace jamais une activité après l'heure
 * du coucher et ne compresse jamais le sommeil ; il propose plutôt le lendemain.
 */
object DayPlanner {

    const val DAY = 24 * 60

    data class Config(
        val wakeMinutes: Int = 6 * 60,
        val bedtimeMinutes: Int = 22 * 60,
        val bedtimeLatestMinutes: Int = 22 * 60 + 30,
        val commuteMinutes: Int = 20,
    )

    data class BlockSpec(
        val start: Int,
        val end: Int,
        val title: String,
        val intention: String,
        val kind: BlockKind,
        val isProtected: Boolean = false,
        val isEssential: Boolean = false,
        val optional: Boolean = false,
    )

    sealed interface MoveResult {
        data class Moved(val start: Int, val end: Int) : MoveResult
        data class ProposeTomorrow(val reason: String) : MoveResult
        data class NotMovable(val reason: String) : MoveResult
    }

    fun dayTypeFor(date: LocalDate, telework: Set<DayOfWeek>, office: Set<DayOfWeek>): DayType = when (date.dayOfWeek) {
        in office -> DayType.BUREAU
        in telework -> DayType.TELETRAVAIL
        else -> DayType.REPOS
    }

    fun parseDays(csv: String): Set<DayOfWeek> =
        csv.split(',').mapNotNull { runCatching { DayOfWeek.valueOf(it.trim()) }.getOrNull() }.toSet()

    fun build(dayType: DayType, mode: DayMode, cfg: Config): List<BlockSpec> =
        adaptToMode(template(dayType, cfg), mode).sortedBy { it.start }

    fun template(dayType: DayType, cfg: Config): List<BlockSpec> {
        val w = cfg.wakeMinutes
        val b = cfg.bedtimeMinutes
        val common = listOf(
            BlockSpec(w, w + 15, "Réveil, hydratation, bref point sur l'état", "Ancrage", BlockKind.ROUTINE),
        )
        val evening = listOf(
            BlockSpec(20 * 60, b - 30, if (dayType == DayType.REPOS) "Temps personnel" else "Temps familial / personnel", "Relations", BlockKind.FAMILLE),
            BlockSpec(b - 30, b, "Diminution des sollicitations numériques", "Préparation au sommeil", BlockKind.DECONNEXION),
            BlockSpec(
                b,
                w + DAY,
                "Sommeil protégé (coucher ${b.hhmm()}–${cfg.bedtimeLatestMinutes.hhmm()})",
                "Régularité",
                BlockKind.SOMMEIL,
                isProtected = true,
            ),
        )
        val day = when (dayType) {
            DayType.TELETRAVAIL -> listOf(
                BlockSpec(w + 15, w + 30, "Lumière naturelle si possible, mouvement doux", "Rythme et mobilité", BlockKind.SANTE, optional = true),
                BlockSpec(w + 30, w + 45, "Lecture ou apprentissage léger (10–15 min)", "Activation", BlockKind.APPRENTISSAGE, optional = true),
                BlockSpec(w + 60, w + 90, "Petit-déjeuner et préparation", "Stabilité", BlockKind.ROUTINE),
                BlockSpec(8 * 60 + 30, 9 * 60 + 15, "Session focalisée (ex. : DAT-G)", "Priorité professionnelle", BlockKind.FOCUS),
                BlockSpec(9 * 60 + 15, 9 * 60 + 30, "Pause et point de reprise", "Gestion de l'effort", BlockKind.PAUSE),
                BlockSpec(11 * 60 + 45, 12 * 60 + 15, "Outlook / Teams / messages", "Communication", BlockKind.COMMUNICATION),
                BlockSpec(13 * 60, 17 * 60, "Travaux projets ou réunions", "Production", BlockKind.TRAVAIL),
                BlockSpec(17 * 60, 17 * 60 + 20, "Synthèse ; préparer la prochaine action", "Clôture cognitive", BlockKind.TRAVAIL),
                BlockSpec(18 * 60, 18 * 60 + 30, "Marche douce ou récupération selon l'état", "Santé", BlockKind.SANTE, optional = true),
                BlockSpec(19 * 60, 19 * 60 + 30, "AWS : 20–30 min selon capacité", "Apprentissage", BlockKind.APPRENTISSAGE, optional = true),
            )
            DayType.BUREAU -> {
                val leave = 8 * 60 + 30 - cfg.commuteMinutes - 5
                val back = 17 * 60 + 30
                listOf(
                    BlockSpec(w + 15, w + 30, "Lumière naturelle si possible, mouvement doux", "Rythme et mobilité", BlockKind.SANTE, optional = true),
                    BlockSpec(w + 60, w + 85, "Petit-déjeuner et préparation", "Stabilité", BlockKind.ROUTINE),
                    BlockSpec(leave, leave + cfg.commuteMinutes, "Trajet aller (~${cfg.commuteMinutes} min)", "Transition", BlockKind.TRAJET),
                    BlockSpec(8 * 60 + 30, 9 * 60 + 15, "Session focalisée au bureau (selon réunions)", "Priorité professionnelle", BlockKind.FOCUS),
                    BlockSpec(9 * 60 + 15, 9 * 60 + 30, "Pause et point de reprise", "Gestion de l'effort", BlockKind.PAUSE),
                    BlockSpec(11 * 60 + 45, 12 * 60 + 15, "Outlook / Teams / messages", "Communication", BlockKind.COMMUNICATION),
                    BlockSpec(13 * 60, 17 * 60, "Réunions et travaux projets", "Production", BlockKind.TRAVAIL),
                    BlockSpec(17 * 60, 17 * 60 + 20, "Synthèse ; préparer la prochaine action", "Clôture cognitive", BlockKind.TRAVAIL),
                    BlockSpec(back, back + cfg.commuteMinutes, "Trajet retour (~${cfg.commuteMinutes} min)", "Transition", BlockKind.TRAJET),
                    BlockSpec(18 * 60 + 15, 18 * 60 + 45, "Récupération après le trajet", "Santé", BlockKind.SANTE, optional = true),
                    BlockSpec(19 * 60, 19 * 60 + 20, "AWS : 20 min si l'énergie le permet", "Apprentissage", BlockKind.APPRENTISSAGE, optional = true),
                )
            }
            DayType.REPOS -> listOf(
                BlockSpec(w + 60, w + 90, "Petit-déjeuner sans contrainte", "Stabilité", BlockKind.ROUTINE),
                BlockSpec(10 * 60, 11 * 60, "Activité librement choisie", "Plaisir possible, sans obligation", BlockKind.LIBRE, optional = true),
                BlockSpec(11 * 60, 12 * 60, "Mouvement doux ou sortie", "Santé", BlockKind.SANTE, optional = true),
                BlockSpec(14 * 60, 18 * 60, "Temps familial, liens, repos", "Relations", BlockKind.FAMILLE),
                BlockSpec(18 * 60, 19 * 60, "Récupération", "Repos", BlockKind.PAUSE, optional = true),
            )
        }
        return (common + day + evening).filter { it.end > it.start }
    }

    fun adaptToMode(blocks: List<BlockSpec>, mode: DayMode): List<BlockSpec> = when (mode) {
        DayMode.PRESERVATION -> blocks.mapNotNull { b ->
            when (b.kind) {
                BlockKind.APPRENTISSAGE -> null
                BlockKind.FOCUS -> b.copy(end = b.start + 10, title = "Une tâche essentielle, facultative (10 min)", optional = true)
                BlockKind.SANTE -> b.copy(title = "Repos ou marche très douce", optional = true)
                BlockKind.TRAVAIL -> if (b.end - b.start > 60) b.copy(title = "${b.title} — obligations seulement") else b.copy(optional = true)
                else -> b
            }
        }
        DayMode.PROGRESSION_DOUCE -> blocks.map { b ->
            when (b.kind) {
                BlockKind.FOCUS -> b.copy(end = b.start + 25, title = "Bloc de 10 à 25 min (${b.title.substringAfter("(").substringBefore(")").ifBlank { "priorité" }})")
                BlockKind.APPRENTISSAGE -> b.copy(end = minOf(b.end, b.start + 15))
                else -> b
            }
        }
        DayMode.CONSOLIDATION -> blocks.map { b ->
            when (b.kind) {
                BlockKind.FOCUS -> b.copy(title = "Bloc de 25 à 45 min (${b.title.substringAfter("(").substringBefore(")").ifBlank { "priorité" }})")
                BlockKind.PAUSE -> b.copy(title = "Pause protégée", isProtected = true)
                else -> b
            }
        }
        DayMode.PAUSE -> blocks.filter {
            it.kind in setOf(BlockKind.ROUTINE, BlockKind.SOMMEIL, BlockKind.FAMILLE, BlockKind.DECONNEXION, BlockKind.TRAJET) ||
                it.isEssential
        }
    }

    /**
     * Reporter un bloc de [byMinutes]. Jamais au-delà de l'heure du coucher (RA-03) :
     * dans ce cas on propose le lendemain au lieu de compresser le sommeil.
     */
    fun postpone(start: Int, end: Int, byMinutes: Int, kind: BlockKind, cfg: Config): MoveResult {
        if (kind == BlockKind.SOMMEIL) return MoveResult.NotMovable("Le sommeil est protégé : il n'est jamais déplacé ni compressé.")
        val newStart = start + byMinutes
        val newEnd = end + byMinutes
        if (newEnd > cfg.bedtimeMinutes) {
            return MoveResult.ProposeTomorrow(
                "Ce déplacement dépasserait l'heure du coucher (${cfg.bedtimeMinutes.hhmm()}). " +
                    "Le sommeil reste protégé : proposer demain ?",
            )
        }
        return MoveResult.Moved(newStart, newEnd)
    }

    /**
     * Cherche un créneau libre de [duration] minutes entre [earliest] et l'heure du coucher.
     * Les blocs facultatifs ou libres peuvent être recouverts ; les autres non.
     * Retourne null s'il n'existe aucun créneau : l'appelant propose alors un autre jour.
     */
    fun findSlot(busy: List<BlockSpec>, duration: Int, earliest: Int, cfg: Config): Int? {
        val hard = busy.filter { !it.optional && it.kind != BlockKind.LIBRE && it.kind != BlockKind.SOMMEIL }
        var t = maxOf(earliest, cfg.wakeMinutes).roundUpTo(5)
        val lastStart = cfg.bedtimeMinutes - duration
        while (t <= lastStart) {
            val end = t + duration
            val conflict = hard.firstOrNull { it.start < end && t < it.end }
            if (conflict == null) return t
            t = conflict.end.roundUpTo(5)
        }
        return null
    }

    private fun Int.roundUpTo(step: Int): Int = ((this + step - 1) / step) * step
}

/** Formatage hh:mm (gère les valeurs au-delà de minuit). */
fun Int.hhmm(): String {
    val m = ((this % DayPlanner.DAY) + DayPlanner.DAY) % DayPlanner.DAY
    return "%02d:%02d".format(m / 60, m % 60)
}
