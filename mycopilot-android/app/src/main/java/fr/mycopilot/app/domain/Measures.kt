package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.WeightEntity
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** Nombres saisis et affichés à la française : virgule décimale, sans zéros inutiles. */
object Num {
    /** « 72,4 », « 72.4 », « 1 250 » → 72.4 / 1250.0 ; vide ou illisible → null. */
    fun parse(text: String): Double? {
        val t = text.trim().replace(" ", "").replace(" ", "").replace(" ", "").replace(',', '.')
        if (t.isEmpty()) return null
        return t.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** 72.4 → « 72,4 » ; 1.0 → « 1 » ; au plus [decimals] décimales. */
    fun format(v: Double, decimals: Int = 2): String {
        val s = BigDecimal(v).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
        return if (s == "-0") "0" else s
    }

    /** Écart signé : « +0,8 », « −1,2 », « 0 » (signe moins typographique). */
    fun signed(v: Double, decimals: Int = 1): String {
        val body = format(abs(v), decimals)
        return when {
            body == "0" -> "0"
            v > 0 -> "+$body"
            else -> "−$body"
        }
    }
}

data class WeightPoint(val day: Long, val kg: Double)

/**
 * Suivi du poids, sans jugement : la dernière pesée de chaque jour, une moyenne sur 7 jours (le poids varie
 * naturellement d'un jour à l'autre) et l'écart de cette moyenne sur une période.
 */
object WeightStats {
    /** Bornes de saisie : protège des fautes de frappe (« 724 » pour 72,4), sans rien juger. */
    fun isPlausible(kg: Double): Boolean = kg in 20.0..400.0

    fun daily(entries: List<WeightEntity>): List<WeightPoint> =
        entries.groupBy { it.day }.map { (day, list) -> WeightPoint(day, list.maxBy { it.at }.kg) }.sortedBy { it.day }

    /** Moyenne des pesées des 7 jours qui se terminent à chaque date (jours sans pesée ignorés). */
    fun movingAverage(points: List<WeightPoint>, window: Int = 7): List<WeightPoint> = points.map { p ->
        WeightPoint(p.day, points.filter { it.day in (p.day - window + 1)..p.day }.map { it.kg }.average())
    }

    /** Écart de la moyenne sur 7 jours en [days] jours ; null sans pesée assez ancienne. */
    fun change(points: List<WeightPoint>, days: Int = 30): Double? {
        val avg = movingAverage(points)
        val last = avg.lastOrNull() ?: return null
        val ref = avg.lastOrNull { it.day <= last.day - days } ?: return null
        return last.kg - ref.kg
    }
}

/** Position d'un résultat par rapport à l'intervalle de référence recopié du compte rendu (aucune interprétation). */
enum class LabStatus(val label: String) {
    DANS("Dans l'intervalle"),
    AU_DESSUS("Au-dessus de l'intervalle"),
    EN_DESSOUS("En dessous de l'intervalle"),
    SANS("Sans intervalle"),
}

object LabRanges {
    fun status(value: Double, low: Double?, high: Double?): LabStatus = when {
        low == null && high == null -> LabStatus.SANS
        high != null && value > high -> LabStatus.AU_DESSUS
        low != null && value < low -> LabStatus.EN_DESSOUS
        else -> LabStatus.DANS
    }

    /** « 20 – 200 µg/L », « ≤ 5 mg/L », « ≥ 30 ng/mL » ; null sans borne. */
    fun label(low: Double?, high: Double?, unit: String = ""): String? = when {
        low != null && high != null -> "${Num.format(low, 3)} – ${Num.format(high, 3)}"
        low != null -> "≥ ${Num.format(low, 3)}"
        high != null -> "≤ ${Num.format(high, 3)}"
        else -> null
    }?.let { if (unit.isBlank()) it else "$it $unit" }

    fun isValid(low: Double?, high: Double?): Boolean = low == null || high == null || low <= high

    /** « 15 µg/L », jusqu'à 3 décimales (TSH, créatinine…). */
    fun value(v: Double, unit: String): String = if (unit.isBlank()) Num.format(v, 3) else "${Num.format(v, 3)} $unit"
}

/** Analyse courante proposée à l'ajout : nom et unité habituels, modifiables (les unités varient selon les laboratoires). */
data class LabSuggestion(val name: String, val unit: String, val category: String)

object LabSuggestions {
    val ALL = listOf(
        LabSuggestion("Hémoglobine", "g/dL", "Numération"),
        LabSuggestion("Globules blancs (leucocytes)", "G/L", "Numération"),
        LabSuggestion("Plaquettes", "G/L", "Numération"),
        LabSuggestion("Ferritine", "µg/L", "Fer et vitamines"),
        LabSuggestion("Fer sérique", "µmol/L", "Fer et vitamines"),
        LabSuggestion("Vitamine D (25-OH)", "ng/mL", "Fer et vitamines"),
        LabSuggestion("Vitamine B12", "pg/mL", "Fer et vitamines"),
        LabSuggestion("Folates (vitamine B9)", "ng/mL", "Fer et vitamines"),
        LabSuggestion("TSH", "mUI/L", "Thyroïde"),
        LabSuggestion("Glycémie à jeun", "g/L", "Glycémie"),
        LabSuggestion("HbA1c (hémoglobine glyquée)", "%", "Glycémie"),
        LabSuggestion("Cholestérol total", "g/L", "Lipides"),
        LabSuggestion("LDL-cholestérol", "g/L", "Lipides"),
        LabSuggestion("HDL-cholestérol", "g/L", "Lipides"),
        LabSuggestion("Triglycérides", "g/L", "Lipides"),
        LabSuggestion("Créatinine", "µmol/L", "Rein"),
        LabSuggestion("ASAT (TGO)", "UI/L", "Foie"),
        LabSuggestion("ALAT (TGP)", "UI/L", "Foie"),
        LabSuggestion("Gamma-GT", "UI/L", "Foie"),
        LabSuggestion("CRP", "mg/L", "Inflammation"),
        LabSuggestion("Sodium", "mmol/L", "Ionogramme"),
        LabSuggestion("Potassium", "mmol/L", "Ionogramme"),
        LabSuggestion("Magnésium", "mmol/L", "Ionogramme"),
    )

    /** Suggestions pas encore suivies (comparaison sans tenir compte de la casse ni des accents). */
    fun notYetAdded(existing: Collection<String>): List<LabSuggestion> {
        val names = existing.map { FrenchText.normalize(it) }.toSet()
        return ALL.filter { FrenchText.normalize(it.name) !in names }
    }
}
