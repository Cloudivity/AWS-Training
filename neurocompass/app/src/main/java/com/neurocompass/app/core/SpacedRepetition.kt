package com.neurocompass.app.core

import com.neurocompass.app.data.RevisionCard

/** Révisions espacées (système de boîtes de Leitner) pour le rappel actif (M06). */
object SpacedRepetition {

    /** Intervalle en jours associé à chaque boîte. */
    val INTERVALS = intArrayOf(1, 2, 4, 7, 15, 30)

    fun review(card: RevisionCard, success: Boolean, today: Long, nowMillis: Long): RevisionCard {
        val box = if (success) (card.box + 1).coerceAtMost(INTERVALS.lastIndex) else 0
        return card.copy(
            box = box,
            dueDay = today + INTERVALS[box],
            lastReviewedAt = nowMillis,
            reviews = card.reviews + 1,
            successes = card.successes + if (success) 1 else 0,
        )
    }

    fun isDue(card: RevisionCard, today: Long): Boolean = card.dueDay <= today
}
