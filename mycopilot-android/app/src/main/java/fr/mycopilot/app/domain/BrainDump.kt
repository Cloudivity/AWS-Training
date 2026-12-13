package fr.mycopilot.app.domain

/**
 * Vide-tête (brain dump TDAH) : tout sortir de la tête d'abord, trier ensuite.
 *
 * 1. [split] découpe une dictée ou un texte en éléments, y compris quand la reconnaissance vocale ne
 *    renvoie aucune ponctuation (« appeler le garage et puis réserver le resto je dois finir le DAT »).
 * 2. [suggest] propose un rangement pour chaque élément, avec l'analyseur des commandes vocales
 *    (mêmes règles que la saisie vocale des tâches : échéance, heure, espace).
 * Tout reste local et rien n'est rangé sans action de l'utilisateur.
 */
enum class DumpKind(val label: String) {
    TACHE("Tâche"),
    RDV("Rendez-vous"),
    COURSES("Courses"),
    NOTE("Note"),
    IDEE("Idée"),
    SOUCI("Souci"),
    ASSISTANT("Assistant"),
    A_TRIER("À clarifier"),
}

data class DumpSuggestion(
    val kind: DumpKind,
    val reason: String,
    val tasks: List<TaskProposal> = emptyList(),
    val event: EventProposal? = null,
    val other: Proposal? = null,
)

/** Piste pour relancer la mémoire quand la tête semble « vide ». */
data class DumpPrompt(val theme: String, val question: String)

object BrainDump {
    /** Contexte des entrées de journal créées comme « souci » : relues pendant le moment soucis. */
    const val SOUCI_CONTEXT = "Souci (vide-tête)"


    val prompts = listOf(
        DumpPrompt("Travail", "Un mail, un dossier, une réunion à préparer ?"),
        DumpPrompt("Promesses", "Qu'avez-vous promis à quelqu'un ?"),
        DumpPrompt("Personnes", "Quelqu'un à rappeler, remercier ou relancer ?"),
        DumpPrompt("Maison", "Une réparation, du rangement, un objet à rendre ?"),
        DumpPrompt("Courses", "Qu'est-ce qui manque à la maison ?"),
        DumpPrompt("Argent", "Une facture, un remboursement, un abonnement ?"),
        DumpPrompt("Papiers", "Une démarche, un formulaire, une échéance ?"),
        DumpPrompt("Santé", "Un rendez-vous, une ordonnance, un renouvellement ?"),
        DumpPrompt("Formation", "Un cours, une révision, un lab à faire ?"),
        DumpPrompt("Soucis", "Qu'est-ce qui vous tracasse en ce moment ?"),
        DumpPrompt("Idées", "Une envie, un projet, un « et si… » ?"),
        DumpPrompt("Agenda", "Un événement à venir à préparer ?"),
    )

    /* ------------------------------------------------------------------------------------------
     * Découpage
     * ---------------------------------------------------------------------------------------- */

    /** Mots de liaison qui annoncent un nouvel élément ; ils sont retirés du texte. */
    private val connectors: List<List<String>> = listOf(
        listOf("et", "puis"), listOf("et", "ensuite"), listOf("et", "aussi"), listOf("et", "apres", "ca"),
        listOf("une", "autre", "chose"), listOf("autre", "chose"), listOf("apres", "ca"), listOf("a", "part", "ca"),
        listOf("deuxieme", "chose"), listOf("troisieme", "chose"), listOf("derniere", "chose"),
        listOf("ah", "et"), listOf("oh", "et"), listOf("puis"), listOf("ensuite"),
    ).sortedByDescending { it.size }

    /** Formules qui ouvrent un nouvel élément même sans ponctuation ; elles restent dans le texte. */
    private val leads: List<List<String>> = listOf(
        listOf("il", "faut"), listOf("il", "faudrait"), listOf("faut", "que"), listOf("je", "dois"), listOf("je", "devrais"),
        listOf("penser", "a"), listOf("ne", "pas", "oublier"), listOf("n'oublie", "pas"), listOf("rappelle-moi"),
        listOf("j'ai", "peur"), listOf("je", "m'inquiete"), listOf("ca", "m'inquiete"), listOf("ca", "me", "stresse"),
        listOf("ca", "me", "tracasse"), listOf("je", "me", "demande"), listOf("j'ai", "une", "idee"),
        listOf("et", "si", "on"), listOf("et", "si", "je"), listOf("je", "voudrais"), listOf("j'aimerais"),
        listOf("je", "veux"), listOf("j'ai", "besoin"),
    ).sortedByDescending { it.size }

    /** Un nouvel élément ne commence pas juste après ces mots (« ce que je dois faire », « il faut penser à… »). */
    private val noSplitAfter = setOf(
        "que", "qu'", "de", "d'", "si", "s'", "car", "parce", "quand", "comme", "dont", "ou", "qui", "dit", "sais", "pense", "crois",
        "faut", "faudrait", "dois", "devrais", "veux", "voudrais", "aimerais", "pas", "oublier", "oublie", "moi", "je", "j'", "il",
        "on", "ne", "n'", "le", "la", "les", "un", "une", "du", "des", "pour", "a", "au", "aux", "en", "mon", "ma", "mes", "ce", "cette",
    )

    private val fillers = setOf("euh", "heu", "hum", "hmm", "bon", "ben", "alors", "voila", "donc", "enfin", "bref", "et", "mais", "ou", "ok", "okay", "bah")

    private const val W0 = "(?<![\\p{L}\\p{N}])"
    private const val W1 = "(?![\\p{L}\\p{N}])"

    private fun key(word: String): String = FrenchText.normalize(word).trim(',', '.', ';', ':', '!', '?', '…', '"', '«', '»', ' ')

    /** Découpe un texte libre en éléments distincts. */
    fun split(raw: String): List<String> {
        var text = raw.replace('’', '\'').replace('\r', '\n')
        // Ponctuation dictée (bornes de mots explicites : « \\b » ne reconnaît pas les lettres accentuées partout)
        text = text.replace(Regex("(?i)\\s*$W0(?:point à la ligne|point a la ligne|à la ligne|a la ligne|nouvelle ligne|point suivant)$W1[.,]?"), "\n")
        text = text.replace(Regex("(?i)\\s*${W0}point[- ]virgule$W1"), ";")
        text = text.replace(Regex("(?i)\\s*${W0}virgule$W1"), ",")
        val sentences = text.split(Regex("[\\n;•]+|(?<=[.!?…])\\s+|(?m)^\\s*[-*]\\s+"))
        val items = sentences.flatMap { splitSentence(it) }
        return items.fold(mutableListOf<String>()) { acc, s ->
            if (acc.isEmpty() || FrenchText.normalize(acc.last()) != FrenchText.normalize(s)) acc += s
            acc
        }
    }

    private fun matchAt(keys: List<String>, i: Int, phrases: List<List<String>>): List<String>? =
        phrases.firstOrNull { p -> i + p.size <= keys.size && p.indices.all { keys[i + it] == p[it] } }

    private fun splitSentence(sentence: String): List<String> {
        val words = sentence.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val keys = words.map(::key)
        val items = mutableListOf<String>()
        val current = mutableListOf<String>()
        fun flush() {
            clean(current.joinToString(" "))?.let { items += it }
            current.clear()
        }
        fun prevKey() = current.lastOrNull()?.let(::key)
        fun contentWords() = current.count { key(it) !in fillers && key(it).isNotEmpty() }

        var i = 0
        while (i < words.size) {
            // 1. Mot de liaison (« et puis », « ensuite »…) : nouvel élément, mot retiré.
            val connector = matchAt(keys, i, connectors)
            if (connector != null && (contentWords() >= 1 || current.isEmpty())) {
                // « puis » juste après « je » (« je puis ») n'est pas une liaison.
                if (!(connector == listOf("puis") && prevKey() == "je")) {
                    flush()
                    i += connector.size
                    continue
                }
            }
            // 2. Formule d'ouverture (« il faut », « je dois », « j'ai peur »…) au milieu d'une phrase.
            val lead = matchAt(keys, i, leads)
            if (lead != null && contentWords() >= 2 && prevKey() !in noSplitAfter) {
                flush()
            }
            // 3. « , » ou « et » suivi d'un infinitif : « appeler le garage et acheter du lait ».
            val w = words[i]
            if (keys[i] == "et" && i + 1 < words.size && contentWords() >= 1 && prevKey() !in noSplitAfter &&
                (FrenchText.looksLikeInfinitive(keys[i + 1]) || matchAt(keys, i + 1, leads) != null)
            ) {
                flush()
                i++
                continue
            }
            val previous = current.lastOrNull()
            if (previous != null && previous.endsWith(",") && contentWords() >= 1 &&
                (FrenchText.looksLikeInfinitive(keys[i]) || lead != null)
            ) {
                flush()
            }
            current += w
            i++
        }
        flush()
        return items
    }

    /** Retire les mots de remplissage en bordure, la ponctuation finale, et met une majuscule. */
    private fun clean(s: String): String? {
        val words = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        while (words.isNotEmpty() && key(words.first()) in fillers + setOf("", "puis", "ensuite", "aussi")) words.removeAt(0)
        while (words.isNotEmpty() && key(words.last()) in fillers + setOf("", "quoi")) words.removeAt(words.size - 1)
        var t = words.joinToString(" ").trim().trimEnd(',', '.', ';', ':', ' ').trimStart(',', '.', ';', ':', '-', ' ')
        t = t.replace(Regex("\\s+,"), ",")
        if (t.length < 2) return null
        return FrenchText.capitalize(t)
    }

    /* ------------------------------------------------------------------------------------------
     * Fin de dictée enchaînée
     * ---------------------------------------------------------------------------------------- */

    private val stopAlone = setOf(
        "stop", "fini", "termine", "fin", "c'est tout", "c'est bon", "j'ai fini", "j'ai termine", "ca suffit", "c'est fini", "voila c'est tout",
    )
    private val stopEnd = Regex("(?:^|[\\s,.;])(?:et )?(?:voila )?(?:c'est tout(?: pour (?:moi|l'instant|le moment))?|j'ai fini|j'ai termine|fin de la dictee|c'est fini pour (?:moi|l'instant|le moment))[.!]?$")

    /** Retire la formule de fin (« … c'est tout ») et indique s'il faut arrêter d'enchaîner les dictées. */
    fun stripStop(text: String): Pair<String, Boolean> {
        val aligned = FrenchText.aligned(text.trim())
        val norm = FrenchText.normalize(aligned).trimEnd('.', '!', ' ')
        if (norm in stopAlone) return "" to true
        val m = stopEnd.find(norm) ?: return text.trim() to false
        return aligned.substring(0, m.range.first).trim().trimEnd(',', '.', ';') to true
    }

    /* ------------------------------------------------------------------------------------------
     * Suggestions de rangement
     * ---------------------------------------------------------------------------------------- */

    private val worry = Regex(
        "\\b(?:j'ai peur|peur (?:de|d'|que|qu')|je m'inquiete|ca m'inquiete|inquiete?s?\\b|je stresse|ca me stresse|je suis stresse|" +
            "ca m'angoisse|j'angoisse|angoisse|ca me tracasse|ca me travaille|ca me pese|je culpabilise|j'ai honte|je redoute|j'apprehende|ca m'obsede|je rumine)",
    )
    private val idea = Regex(
        "^(?:idee\\b|j'ai une idee|et si\\b|ce serait (?:bien|cool|chouette|top|genial) de|ca serait (?:bien|cool|chouette|top|genial) de|" +
            "pourquoi (?:pas|ne pas)\\b|un jour\\b|envie de|j'aimerais bien|ca pourrait etre)",
    )
    private val shop = Regex("\\b(?:acheter|racheter|courses)\\b|\\bil (?:n'y a|y a) plus d|\\bil manque\\b|^plus d(?:e |u |es |')")
    private val shopNoun = Regex("^(?:du|de la|de l'|des) \\S+")
    private val thought = Regex("^(?:je pense|je me dis|je me demande|je trouve|je crois|j'ai l'impression|est-ce que|pourquoi|comment|peut-etre que|souvenir)")
    private val appointment = Regex("\\b(?:rdv|rendez-vous|dentiste|medecin|docteur|kine|ophtalmo|coiffeur|veterinaire)\\b")

    fun suggest(text: String, ctx: ParserContext): DumpSuggestion {
        val norm = FrenchText.normalize(text.trim())
        if (norm.isBlank()) return DumpSuggestion(DumpKind.A_TRIER, "Élément vide.")
        if (worry.containsMatchIn(norm)) {
            return DumpSuggestion(DumpKind.SOUCI, "Inquiétude exprimée : la poser par écrit suffit pour l'instant.")
        }
        val proposals = VoiceCommandParser.parse(text, ctx)
        when (val first = proposals.firstOrNull()) {
            is EventProposal -> return DumpSuggestion(DumpKind.RDV, first.reason, event = first)
            is NoteProposal -> return DumpSuggestion(if (first.idea) DumpKind.IDEE else DumpKind.NOTE, first.reason)
            is TaskProposal -> {
                val tasks = proposals.filterIsInstance<TaskProposal>()
                if (shop.containsMatchIn(norm) && tasks.all { it.dueDate == null }) {
                    return DumpSuggestion(DumpKind.COURSES, "Achat à faire : ajout à la liste de courses.", tasks = tasks)
                }
                return DumpSuggestion(DumpKind.TACHE, first.reason, tasks = tasks)
            }
            is InboxProposal, null -> Unit
            // Dépense, check-in, rappel récurrent, journal, vidéo… : l'assistant sait les traiter.
            else -> return DumpSuggestion(DumpKind.ASSISTANT, first.reason, other = first)
        }
        if (idea.containsMatchIn(norm)) return DumpSuggestion(DumpKind.IDEE, "Formulé comme une envie ou une idée.")
        if (shop.containsMatchIn(norm) || (shopNoun.containsMatchIn(norm) && norm.split(' ').size <= 5)) {
            return DumpSuggestion(DumpKind.COURSES, "Ressemble à un article à acheter.")
        }
        if (thought.containsMatchIn(norm) || norm.endsWith("?")) return DumpSuggestion(DumpKind.NOTE, "Réflexion ou question : à garder en note.")
        if (appointment.containsMatchIn(norm)) {
            val task = TaskProposal(
                title = FrenchText.capitalize(text.trim()),
                space = VoiceCommandParser.guessSpace(norm),
                reason = "Rendez-vous à caler (date inconnue) : à transformer en tâche « prendre rendez-vous ».",
            )
            return DumpSuggestion(DumpKind.TACHE, task.reason, tasks = listOf(task))
        }
        return DumpSuggestion(DumpKind.A_TRIER, "Rien de reconnu : à vous de dire ce que c'est.")
    }

    /* ------------------------------------------------------------------------------------------
     * Courses
     * ---------------------------------------------------------------------------------------- */

    private val shopLead = Regex(
        "(?i)^(?:.*?\\b(?:r?acheter|j'ach[eè]te|prendre)\\s+|(?:faire les |liste de |les )?courses\\s*:?\\s*|il n'y a plus\\s+|il y a plus\\s+|il manque\\s+|plus\\s+(?=d))",
    )
    private val article = Regex("(?i)^(?:de la\\s+|de l'|du\\s+|des\\s+|de\\s+|d'|une?\\s+|les\\s+|le\\s+|la\\s+|l'|quelques\\s+|encore\\s+)")

    /** « Acheter du pain et du lait » → [Pain, Lait]. */
    fun shoppingItems(text: String): List<String> {
        val body = text.replace('’', '\'').trim().replace(shopLead, "")
        return body.split(Regex("\\s*[,;\\n]\\s*|\\s+(?:et|puis)\\s+"))
            .map { it.trim().trimEnd('.', '!', ' ').replace(article, "").trim() }
            .filter { it.length >= 2 }
            .map { FrenchText.capitalize(it) }
            .ifEmpty { listOf(FrenchText.capitalize(text.trim())) }
    }
}
