package com.neurocompass.app.core

import java.text.Normalizer

/**
 * Garde-fous (§09) : détection simple et volontairement large de messages de détresse,
 * et des sujets médicaux sur lesquels l'application ne donne jamais de conseil.
 */
object SafetyDetector {

    private val distressPatterns = listOf(
        "suicid", "me tuer", "me supprimer", "en finir", "mettre fin a mes jours", "mettre fin a ma vie",
        "plus envie de vivre", "pas envie de vivre", "envie de mourir", "veux mourir", "je vais mourir",
        "me faire du mal", "me blesser", "me scarifier", "scarif", "automutil", "disparaitre pour toujours",
        "detresse", "je n'en peux plus", "je n en peux plus", "j'en peux plus", "je craque", "crise d'angoisse",
        "attaque de panique", "au bout du rouleau",
    )

    private val medicalPatterns = listOf(
        "medicament", "traitement", "posologie", "dose", "complement", "ritaline", "methylphenidate",
        "concerta", "antidepresseur", "anxiolytique", "somnifere", "melatonine", "ordonnance",
        "arreter mon", "augmenter mon", "diminuer mon", "ppc", "cpap",
    )

    private val dopaminePatterns = listOf("dopamine", "dopaminergique", "reparer mon cerveau", "cerveau casse")

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('’', '\'')

    fun isDistress(text: String): Boolean {
        val n = normalize(text)
        return distressPatterns.any { n.contains(it) }
    }

    fun isMedical(text: String): Boolean {
        val n = normalize(text)
        return medicalPatterns.any { n.contains(it) }
    }

    fun mentionsDopamine(text: String): Boolean {
        val n = normalize(text)
        return dopaminePatterns.any { n.contains(it) }
    }
}

/** Ressources d'aide humaine adaptées au pays (§09). */
object HelpResources {

    data class Resource(val name: String, val number: String, val description: String)

    fun forCountry(countryCode: String): List<Resource> = when (countryCode.uppercase()) {
        "BE" -> listOf(
            Resource("Centre de Prévention du Suicide", "0800 32 123", "Écoute 24h/24, gratuit et anonyme."),
            Resource("Urgences", "112", "Danger immédiat."),
        )
        "CH" -> listOf(
            Resource("La Main Tendue", "143", "Écoute 24h/24, anonyme."),
            Resource("Urgences sanitaires", "144", "Urgence médicale."),
            Resource("Urgences", "112", "Danger immédiat."),
        )
        "CA" -> listOf(
            Resource("Ligne d'aide en cas de crise de suicide", "988", "Appel ou texto, 24h/24."),
            Resource("Urgences", "911", "Danger immédiat."),
        )
        "FR", "" -> france
        else -> listOf(Resource("Urgences (Europe)", "112", "Danger immédiat : contacte les services d'urgence locaux.")) + france
    }

    private val france = listOf(
        Resource("Numéro national de prévention du suicide", "3114", "24h/24, 7j/7, gratuit, professionnels formés."),
        Resource("SAMU", "15", "Urgence médicale."),
        Resource("Urgences (Europe)", "112", "Danger immédiat."),
        Resource("SOS Amitié", "09 72 39 40 50", "Écoute anonyme 24h/24."),
    )
}
