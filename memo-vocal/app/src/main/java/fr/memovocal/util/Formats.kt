package fr.memovocal.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formats {

    private val FRANCAIS: Locale = Locale.FRANCE

    /** 75 000 ms → « 01:15 » ; 3 723 000 ms → « 1:02:03 ». */
    fun duree(ms: Long): String {
        val totalSecondes = (ms.coerceAtLeast(0) / 1000)
        val heures = totalSecondes / 3600
        val minutes = (totalSecondes % 3600) / 60
        val secondes = totalSecondes % 60
        return if (heures > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", heures, minutes, secondes)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, secondes)
        }
    }

    /** Durée lisible : « 45 s », « 3 min 05 s », « 1 h 02 min ». */
    fun dureeLongue(ms: Long): String {
        val totalSecondes = (ms.coerceAtLeast(0) / 1000)
        val heures = totalSecondes / 3600
        val minutes = (totalSecondes % 3600) / 60
        val secondes = totalSecondes % 60
        return when {
            heures > 0 -> String.format(Locale.ROOT, "%d h %02d min", heures, minutes)
            minutes > 0 -> String.format(Locale.ROOT, "%d min %02d s", minutes, secondes)
            else -> "$secondes s"
        }
    }

    /** « 2 déc. 2026 à 14:30 » */
    fun dateHeure(epochMs: Long): String =
        SimpleDateFormat("d MMM yyyy 'à' HH:mm", FRANCAIS).format(Date(epochMs))

    /** Titre par défaut d'un nouvel enregistrement. */
    fun titreParDefaut(epochMs: Long): String =
        "Enregistrement du " + SimpleDateFormat("d MMMM yyyy 'à' HH'h'mm", FRANCAIS).format(Date(epochMs))

    /** 1 536 000 → « 1,5 Mo ». */
    fun taille(octets: Long): String = when {
        octets >= 1_000_000_000 -> String.format(FRANCAIS, "%.1f Go", octets / 1e9)
        octets >= 1_000_000 -> String.format(FRANCAIS, "%.1f Mo", octets / 1e6)
        octets >= 1_000 -> String.format(FRANCAIS, "%.0f Ko", octets / 1e3)
        else -> "$octets o"
    }

    /** Nom de fichier sûr à partir d'un titre libre. */
    fun nomFichier(titre: String): String =
        titre.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(80).ifBlank { "enregistrement" }
}
