package fr.memovocal.resume

/** Les types de résumé proposés, avec la consigne correspondante envoyée à Claude. */
enum class FormatResume(
    val libelle: String,
    val description: String,
    val consigne: String,
) {
    COURT(
        libelle = "Court",
        description = "L'essentiel en quelques phrases",
        consigne = """
            Rédige un résumé court : un seul paragraphe de 3 à 5 phrases qui donne l'essentiel
            du propos (sujet, idées principales, conclusion éventuelle). Pas de titre ni de liste.
        """.trimIndent(),
    ),
    DETAILLE(
        libelle = "Détaillé",
        description = "Synthèse et points clés",
        consigne = """
            Rédige un résumé structuré avec ces sections :
            ## Synthèse — un paragraphe de 3 à 6 phrases.
            ## Points clés — une liste à puces des idées, faits et chiffres importants.
            ## À retenir — les conclusions, décisions ou prochaines étapes, s'il y en a.
            Omets une section si l'enregistrement ne contient rien qui s'y rapporte.
        """.trimIndent(),
    ),
    REUNION(
        libelle = "Compte rendu",
        description = "Réunion : décisions et actions",
        consigne = """
            Rédige un compte rendu de réunion avec ces sections :
            ## Objet — une phrase sur le sujet de la réunion.
            ## Points abordés — une liste à puces, un point par sujet discuté, avec l'essentiel des échanges.
            ## Décisions — une liste à puces des décisions prises.
            ## Actions à mener — une liste à puces « action — responsable — échéance » ; écris « non précisé »
            quand le responsable ou l'échéance n'est pas mentionné.
            Si une section est vide, écris « Aucune mentionnée. ».
        """.trimIndent(),
    ),
}
