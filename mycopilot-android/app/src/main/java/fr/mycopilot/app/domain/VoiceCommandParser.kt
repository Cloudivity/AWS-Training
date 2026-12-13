package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.DayContext
import fr.mycopilot.app.data.db.Space
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/*
 * Pipeline vocal (VOICE-03) : transcription → détection des intentions et entités → propositions
 * à confirmer, corriger ou annuler. Rien n'est créé sans validation. Plusieurs intentions dans une
 * même dictée donnent plusieurs propositions. Les valeurs ambiguës ne sont jamais devinées (VOICE-05) :
 * elles produisent un avertissement et un brouillon à corriger.
 */

sealed interface Proposal {
    /** Pourquoi cette proposition (AI-03) : éléments reconnus. */
    val reason: String
    val warnings: List<String>
}

data class TaskProposal(
    val title: String,
    val dueDate: LocalDate? = null,
    val dueTime: LocalTime? = null,
    val space: Space = Space.PERSONNEL,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class EventProposal(
    val title: String,
    val date: LocalDate?,
    val time: LocalTime?,
    val durationMin: Int = 60,
    val space: Space = Space.PERSONNEL,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class FocusProposal(
    val minutes: Int?,
    val goal: String?,
    val projectName: String?,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

enum class FocusAction(val label: String) { PAUSE("Mettre en pause"), RESUME("Reprendre"), STOP("Arrêter") }

data class FocusControlProposal(
    val action: FocusAction,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class ExpenseProposal(
    val amount: Double?,
    val currency: String?,
    val category: String,
    val date: LocalDate,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

enum class CheckField(val label: String) {
    MOTIVATION("Motivation"), PLAISIR("Plaisir"), FATIGUE("Fatigue"), CONCENTRATION("Concentration"),
    ENERGIE("Énergie"), HUMEUR("Humeur"), SOMMEIL("Sommeil (qualité)"), RECUPERATION("Récupération"), TENSION("Tension")
}

data class CheckInProposal(
    val values: Map<CheckField, Int>,
    val sleepHours: Float? = null,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class NoteProposal(
    val text: String,
    val idea: Boolean,
    val projectName: String?,
    val projectFound: Boolean,
    val space: Space,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class ReminderRuleProposal(
    val message: String,
    val days: Set<DayOfWeek>,
    val time: LocalTime?,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class JournalProposal(
    val text: String,
    val context: String,
    val tension: Int?,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class DayModeProposal(
    val context: DayContext?,
    val minimum: Boolean,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class VideoProposal(
    val titleHint: String,
    val collection: String,
    val tags: String,
    val reviewDate: LocalDate?,
    override val reason: String,
    override val warnings: List<String> = emptyList(),
) : Proposal

data class InboxProposal(
    val text: String,
    override val reason: String = "Dictée libre : rangée dans la boîte de réception.",
    override val warnings: List<String> = emptyList(),
) : Proposal

/** « Vider ma tête » : ouvre le vide-tête, avec ce qui suit éventuellement les deux-points. */
data class BrainDumpProposal(
    val text: String,
    override val reason: String = "« vider ma tête » : ouverture du vide-tête",
    override val warnings: List<String> = emptyList(),
) : Proposal

data class ParserContext(
    val today: LocalDate,
    val projectNames: List<String> = emptyList(),
)

object VoiceCommandParser {
    private val NUM = FrenchText.NUM
    private fun rx(p: String) = Regex(p)

    fun parse(input: String, ctx: ParserContext): List<Proposal> {
        val text = FrenchText.aligned(input.trim())
        if (text.isBlank()) return emptyList()
        val norm = FrenchText.normalize(text)

        // 1. Intentions qui portent sur l'ensemble de la dictée (elles peuvent contenir « ; »).
        parseBrainDump(text, norm)?.let { return listOf(it) }
        parseVideo(text, norm, ctx)?.let { return listOf(it) }
        parseExpense(text, norm, ctx)?.let { return listOf(it) }
        parseJournal(text, norm)?.let { return listOf(it) }
        parseCheckIn(norm)?.let { return listOf(it) }
        parseReminderRule(text, norm)?.let { return listOf(it) }

        // 2. Découpage en segments, puis une ou plusieurs propositions par segment.
        val segments = splitSegments(text)
        return segments.flatMap { parseSegment(it, ctx) }
    }

    private fun splitSegments(text: String): List<String> =
        text.split(Regex("\\s*;\\s*|(?<=[.!?])\\s+")).map { it.trim().trimEnd('.') }.filter { it.isNotBlank() }

    private fun parseSegment(text: String, ctx: ParserContext): List<Proposal> {
        val norm = FrenchText.normalize(text)
        parseFocusControl(norm)?.let { return listOf(it) }
        parseFocus(text, norm, ctx)?.let { return listOf(it) }
        parseDayMode(norm)?.let { return listOf(it) }
        parseNote(text, norm, ctx)?.let { return listOf(it) }
        parseEvent(text, norm, ctx)?.let { return listOf(it) }
        parseTasks(text, norm, ctx)?.let { return it }
        return listOf(InboxProposal(FrenchText.capitalize(text)))
    }

    /* ------------------------------- Vide-tête ------------------------------- */

    private val brainDump = rx("^(?:je veux |je voudrais |j'ai besoin de |il faut que je |on |lance |lancer |ouvre |ouvrir |demarre |demarrer |commence |commencer |faire )?(?:le |un |une |mon |ma |du )?(?:vider? (?:ma|la) tete|vide[- ]?tete|brain ?dump)\\b\\s*[:,.]?\\s*")

    private fun parseBrainDump(text: String, norm: String): BrainDumpProposal? {
        val m = brainDump.find(norm) ?: return null
        return BrainDumpProposal(text.substring(m.range.last + 1).trim())
    }

    /* --------------------------------- Vidéo --------------------------------- */

    private fun parseVideo(text: String, norm: String, ctx: ParserContext): VideoProposal? {
        val m = rx("^ajoute[rz]? (?:cette|la|une) video\\s*(.*?)\\s+(?:dans|a|en)\\s+([^;]+?)\\s*(?:;|$|,? et )").find(norm) ?: return null
        val titleRange = m.groups[1]!!.range
        val title = text.substring(titleRange.first, titleRange.last + 1).trim()
        val target = text.substring(m.groups[2]!!.range).trim()
        val parts = target.split("/").map { it.trim() }.filter { it.isNotBlank() }
        val collection = parts.lastOrNull() ?: target
        val tags = parts.dropLast(1).joinToString(", ")
        val rest = norm.substring(m.range.last + 1)
        val review = if (rest.contains("revoir") || rest.contains("rappel")) FrenchText.findDate(rest, ctx.today) else null
        val warnings = buildList {
            add("Le lien de la vidéo doit être partagé ou collé avant l'enregistrement.")
            review?.note?.let { add(it) }
        }
        return VideoProposal(
            titleHint = FrenchText.capitalize(title),
            collection = collection,
            tags = tags,
            reviewDate = review?.date,
            reason = "« ajoute … vidéo … dans $target »" + (review?.let { " ; rappel de révision le ${Dates.formatDay(it.date.toEpochDay())}" } ?: ""),
            warnings = warnings,
        )
    }

    /* -------------------------------- Dépense -------------------------------- */

    private fun parseExpense(text: String, norm: String, ctx: ParserContext): ExpenseProposal? {
        val start = rx("^(?:depense|nouvelle depense|j'ai depense|j ai depense|j'ai paye|j ai paye|achat de|achat)\\b").find(norm) ?: return null
        val amountRx = rx("(?<![\\p{L}\\d])($NUM)\\s*(euros?|eur|€|dollars?|usd|\\$|livres?)?(?:\\s+(?:et\\s+)?($NUM)\\s*(?:centimes?|cts?))?")
        val amountMatch = amountRx.findAll(norm, start.range.last + 1).firstOrNull { m ->
            // Ne pas confondre avec une date (« le 12 ») : ignorer un nombre précédé de « le ».
            !norm.substring(0, m.range.first).trimEnd().endsWith(" le")
        }
        var amount = amountMatch?.groupValues?.get(1)?.let { FrenchText.parseNumber(it) }
        val cents = amountMatch?.groupValues?.get(3)?.takeIf { it.isNotBlank() }?.let { FrenchText.parseNumber(it) }
        if (amount != null && cents != null) amount += cents / 100.0
        val currency = when (amountMatch?.groupValues?.get(2)) {
            null, "" -> null
            "€", "euro", "euros", "eur" -> "EUR"
            "dollar", "dollars", "usd", "$" -> "USD"
            else -> "GBP"
        }
        val date = FrenchText.findDate(norm, ctx.today)
        val ranges = listOfNotNull(start.range, amountMatch?.range, date?.range)
        val category = FrenchText.removeRanges(text, ranges)
            .replace(Regex("^(?i)(de |d'|en |pour |pour les |pour la |pour le )"), "")
            .let { FrenchText.tidy(it) }
        val warnings = buildList {
            if (amount == null) add("Montant non reconnu : à saisir.")
            if (amount != null && currency == null) add("Devise non précisée : à confirmer (aucune supposition).")
            if (category.isBlank()) add("Catégorie non précisée.")
            date?.note?.let { add(it) }
            add("Le contrôle de doublon est effectué avant enregistrement.")
        }
        return ExpenseProposal(
            amount = amount,
            currency = currency,
            category = FrenchText.capitalize(category),
            date = date?.date ?: ctx.today,
            reason = "Mot-clé « ${start.value.trim()} »" + (amountMatch?.let { " et montant « ${it.value.trim()} »" } ?: ""),
            warnings = warnings,
        )
    }

    /* ----------------------------- Journal (SC-12) ---------------------------- */

    private val contexts = listOf(
        "reunion" to "Réunion", "pause-cafe" to "Pause-café", "pause cafe" to "Pause-café", "telephone" to "Téléphone",
        "famille" to "Famille", "bureau" to "Bureau", "teletravail" to "Télétravail", "client" to "Client",
    )

    private fun detectContext(norm: String): String = contexts.firstOrNull { norm.contains(it.first) }?.second ?: ""

    private fun parseJournal(text: String, norm: String): JournalProposal? {
        if (!rx("^(?:j'ai |j ai |je me suis |je n'ai pas |j'etais |je suis )").containsMatchIn(norm)) return null
        if (rx("^(?:j'ai|j ai) (?:un |une )?(?:rendez-vous|rdv|reunion|visio)\\b").containsMatchIn(norm)) return null
        val tension = rx("tension\\s*(?:a|de|:)?\\s*($NUM)").find(norm)
        val tensionValue = tension?.groupValues?.get(1)?.let { FrenchText.parseInt(it) }?.takeIf { it in 0..10 }
        val body = FrenchText.removeRanges(text, listOfNotNull(tension?.range))
        val warnings = buildList {
            if (tension != null && tensionValue == null) add("Tension hors échelle 0–10 : à corriger.")
            add("Journal privé : visible uniquement dans l'espace SelfControl.")
        }
        return JournalProposal(
            text = FrenchText.capitalize(body),
            context = detectContext(norm),
            tension = tensionValue,
            reason = "Récit à la première personne" + (tensionValue?.let { " ; tension $it/10" } ?: ""),
            warnings = warnings,
        )
    }

    /* ---------------------------- Check-in (NC-01) ---------------------------- */

    private val checkKeywords = mapOf(
        "motivation" to CheckField.MOTIVATION, "plaisir" to CheckField.PLAISIR, "fatigue" to CheckField.FATIGUE,
        "concentration" to CheckField.CONCENTRATION, "attention" to CheckField.CONCENTRATION, "energie" to CheckField.ENERGIE,
        "humeur" to CheckField.HUMEUR, "sommeil" to CheckField.SOMMEIL, "recuperation" to CheckField.RECUPERATION,
        "tension" to CheckField.TENSION,
    )

    private fun parseCheckIn(norm: String): CheckInProposal? {
        val pattern = rx("(${checkKeywords.keys.joinToString("|")})\\s*(?:a|à|:|de|est de|niveau)?\\s*($NUM)(\\s*(?:h|heures?))?(?:\\s*(?:/|sur)\\s*10)?")
        val matches = pattern.findAll(norm).toList()
        if (matches.isEmpty()) return null
        val startsWithKeyword = checkKeywords.keys.any { norm.startsWith(it) } || norm.startsWith("check-in") || norm.startsWith("bilan")
        if (matches.size < 2 && !startsWithKeyword) return null
        val values = linkedMapOf<CheckField, Int>()
        val warnings = mutableListOf<String>()
        var sleepHours: Float? = null
        for (m in matches) {
            val field = checkKeywords.getValue(m.groupValues[1])
            val number = FrenchText.parseNumber(m.groupValues[2]) ?: continue
            if (field == CheckField.SOMMEIL && m.groupValues[3].isNotBlank()) {
                sleepHours = number.toFloat()
                continue
            }
            if (number < 0 || number > 10) {
                warnings += "${field.label} = ${number.toInt()} hors échelle 0–10 : non retenu."
                continue
            }
            values[field] = number.toInt()
        }
        if (values.isEmpty() && sleepHours == null) return null
        warnings += "Valeurs déclarées, sans interprétation médicale."
        return CheckInProposal(
            values = values,
            sleepHours = sleepHours,
            reason = "Échelles reconnues : " + (values.keys.map { it.label } + listOfNotNull(sleepHours?.let { "durée de sommeil" })).joinToString(", "),
            warnings = warnings,
        )
    }

    /* ---------------------- Rappels récurrents / flottants ---------------------- */

    private fun parseReminderRule(text: String, norm: String): ReminderRuleProposal? {
        if (!rx("\\b(?:tous les|toutes les|chaque)\\b").containsMatchIn(norm) || !norm.contains("rappelle")) return null
        val days = mutableSetOf<DayOfWeek>()
        when {
            rx("(?:tous les jours|chaque jour)").containsMatchIn(norm) -> days += DayOfWeek.entries
            rx("(?:jours ouvres|jours de semaine|en semaine)").containsMatchIn(norm) -> days += DayOfWeek.entries.take(5)
        }
        FrenchText.WEEKDAYS.forEach { (name, dow) -> if (rx("\\b${name}s?\\b").containsMatchIn(norm)) days += dow }
        val time = FrenchText.findTime(norm)
        val msgMatch = rx("rappelle[- ]moi (?:de |d'|qu'|que )?(.+)$").find(norm) ?: return null
        val msgStart = msgMatch.groups[1]!!.range.first
        val local = text.substring(msgStart)
        val shifted = time?.range?.takeIf { it.first >= msgStart }?.let { (it.first - msgStart)..(it.last - msgStart) }
        val message = FrenchText.tidy(FrenchText.removeRanges(local, listOfNotNull(shifted)).replace(Regex("(?i)\\s+(?:a|à)\\s*$"), ""))
        val warnings = buildList {
            if (days.isEmpty()) add("Jours non reconnus : à préciser.")
            if (time == null) add("Heure non précisée : à préciser.")
            add("Rappel discret, désactivable à tout moment ; soumis aux heures silencieuses et au mode Focus.")
        }
        return ReminderRuleProposal(
            message = FrenchText.capitalize(message),
            days = days,
            time = time?.time,
            reason = "Récurrence « tous les … » et « rappelle-moi »",
            warnings = warnings,
        )
    }

    /* --------------------------------- Focus --------------------------------- */

    private fun parseFocusControl(norm: String): FocusControlProposal? {
        val target = "(?:le |la )?(?:pomodoro|minuteur|focus|session|chrono)"
        return when {
            rx("^(?:mets?|mettre) $target en pause|^pause (?:du |de la )?(?:pomodoro|minuteur|focus|session)").containsMatchIn(norm) ->
                FocusControlProposal(FocusAction.PAUSE, "Commande « pause »")
            rx("^(?:reprends?|reprendre|relance) $target").containsMatchIn(norm) ->
                FocusControlProposal(FocusAction.RESUME, "Commande « reprendre »")
            rx("^(?:arrete|arreter|stoppe|stop|termine|terminer) $target").containsMatchIn(norm) ->
                FocusControlProposal(FocusAction.STOP, "Commande « arrêter »")
            else -> null
        }
    }

    private fun parseFocus(text: String, norm: String, ctx: ParserContext): FocusProposal? {
        val m = rx("^(?:lance|lancer|demarre|demarrer|commence|commencer|start)\\w*\\s+(?:un |une |le |la )?(?:pomodoro|focus|session(?: de concentration)?|minuteur|bloc(?: de concentration)?)").find(norm)
            ?: return null
        val minutes = rx("($NUM)\\s*(?:min|minutes?)").find(norm)?.groupValues?.get(1)?.let { FrenchText.parseInt(it) }
        val sur = rx("\\bsur (?:le |la |les |l')?(.+)$").find(norm)
        val goal = sur?.let { FrenchText.tidy(text.substring(it.groups[1]!!.range)) }
        val project = goal?.let { matchProject(it, ctx.projectNames) }
        val warnings = buildList {
            if (minutes == null) add("Durée non précisée : 25 min proposées par défaut.")
            if (goal != null && project == null && ctx.projectNames.isNotEmpty()) add("Aucun projet ne correspond à « $goal » : objectif libre.")
        }
        return FocusProposal(minutes, goal, project, "Commande « ${m.value} »", warnings)
    }

    private fun matchProject(name: String, projects: List<String>): String? {
        val n = FrenchText.normalize(name)
        val exact = projects.filter { FrenchText.normalize(it) == n }
        if (exact.size == 1) return exact.first()
        val partial = projects.filter { p -> val pn = FrenchText.normalize(p); pn.isNotBlank() && (n.contains(pn) || pn.contains(n)) }
        return partial.singleOrNull()
    }

    /* ------------------------------ Mode de journée ------------------------------ */

    private fun parseDayMode(norm: String): DayModeProposal? {
        if (!rx("^(?:passe |mets |active |activer |bascule )?(?:en |le )?(?:mode|journee)").containsMatchIn(norm)) return null
        val ctx = when {
            norm.contains("minimum") -> return DayModeProposal(null, true, "Mode minimum demandé")
            norm.contains("allege") -> DayContext.ALLEGEE
            norm.contains("teletravail") -> DayContext.TELETRAVAIL
            norm.contains("sur site") || norm.contains("bureau") -> DayContext.SUR_SITE
            norm.contains("conge") -> DayContext.CONGE
            norm.contains("week-end") || norm.contains("weekend") -> DayContext.WEEK_END
            else -> return null
        }
        return DayModeProposal(ctx, false, "Mode de journée « ${ctx.label} »")
    }

    /* --------------------------------- Notes --------------------------------- */

    private fun parseNote(text: String, norm: String, ctx: ParserContext): NoteProposal? {
        val m = rx("^(?:ajoute|ajouter|note|noter|nouvelle|nouvel)\\w*\\s+(?:une |un )?(idee|note)\\s+(?:au|a|dans le|dans|pour le|pour)\\s+projet\\s+(.+?)\\s*:\\s*(.+)$").find(norm)
        if (m != null) {
            val projectSaid = text.substring(m.groups[2]!!.range).trim()
            val project = matchProject(projectSaid, ctx.projectNames)
            val content = text.substring(m.groups[3]!!.range).trim()
            return NoteProposal(
                text = FrenchText.capitalize(content),
                idea = m.groupValues[1] == "idee",
                projectName = project ?: projectSaid,
                projectFound = project != null,
                space = Space.TRAVAIL,
                reason = "« ${m.groupValues[1]} » pour le projet « $projectSaid »",
                warnings = if (project == null) listOf("Projet « $projectSaid » introuvable : il sera créé après confirmation.") else emptyList(),
            )
        }
        val simple = rx("^(?:idee|note)\\s*:\\s*(.+)$").find(norm) ?: return null
        return NoteProposal(
            text = FrenchText.capitalize(text.substring(simple.groups[1]!!.range).trim()),
            idea = norm.startsWith("idee"),
            projectName = null,
            projectFound = false,
            space = guessSpace(norm),
            reason = "Préfixe « ${norm.substringBefore(':').trim()} : »",
        )
    }

    /* ------------------------------ Rendez-vous ------------------------------ */

    private fun parseEvent(text: String, norm: String, ctx: ParserContext): EventProposal? {
        val head = rx("^(?:ajoute |planifie |cree |nouveau |nouvelle |j'ai |j ai )?(?:un |une )?(rendez-vous|rdv|reunion|visio)\\b").find(norm) ?: return null
        val date = FrenchText.findDate(norm, ctx.today)
        val time = FrenchText.findTime(norm)
        if (date == null && time == null) return null
        val duration = rx("(?:pendant|de|duree)\\s*($NUM)\\s*(?:min|minutes|h|heures?)").find(norm)
        val durationMin = duration?.let { d ->
            val n = FrenchText.parseInt(d.groupValues[1]) ?: return@let null
            if (d.value.contains("h")) n * 60 else n
        }
        val ranges = listOfNotNull(date?.range, time?.range, duration?.range)
        var title = FrenchText.removeRanges(text, ranges)
        title = FrenchText.tidy(title.replace(Regex("^(?i)(ajoute|planifie|crée|cree|nouveau|nouvelle|j'ai|j ai)\\s+(un |une )?"), ""))
        val warnings = buildList {
            if (date == null) add("Date non précisée : aujourd'hui proposé, à confirmer.")
            if (time == null) add("Heure non précisée : à saisir.")
            date?.note?.let { add(it) }
            if (durationMin == null) add("Durée par défaut : 1 h.")
        }
        return EventProposal(
            title = FrenchText.capitalize(title.ifBlank { head.groupValues[1] }),
            date = date?.date ?: ctx.today,
            time = time?.time,
            durationMin = durationMin ?: 60,
            space = guessSpace(norm),
            reason = "« ${head.groupValues[1]} »" + listOfNotNull(date?.let { " le ${Dates.formatDay(it.date.toEpochDay())}" }, time?.let { " à ${it.time}" }).joinToString(""),
            warnings = warnings,
        )
    }

    /* --------------------------------- Tâches --------------------------------- */

    private val taskLead = rx("^(?:je dois|il faut que je|il faut|il faudrait que je|il faudrait|faut que je|je devrais|je veux|je voudrais|penser a|pense a|n'oublie pas de|ne pas oublier de|rappelle[- ]moi de|rappelle[- ]moi d'|a faire\\s*:?|ajoute(?:r)? (?:une )?tache\\s*:?|tache\\s*:?|nouvelle tache\\s*:?)\\s*")

    private fun parseTasks(text: String, norm: String, ctx: ParserContext): List<Proposal>? {
        val lead = taskLead.find(norm)
        val bodyStart = lead?.range?.last?.plus(1) ?: 0
        val date = FrenchText.findDate(norm, ctx.today)
        val time = FrenchText.findTime(norm)
        val firstWord = norm.substring(bodyStart).trim().substringBefore(' ')
        // Une date seule ne suffit pas (« une pensée sur le livre de ce matin ») : il faut une formule ou un verbe d'action.
        if (lead == null && !FrenchText.looksLikeInfinitive(firstWord)) return null

        val ranges = listOfNotNull(date?.range, time?.range)
        val bodyText = text.substring(bodyStart)
        val shifted = ranges.mapNotNull { r -> if (r.first >= bodyStart) (r.first - bodyStart)..(r.last - bodyStart) else null }
        val cleaned = FrenchText.removeRanges(bodyText, shifted)
        val parts = splitTasks(cleaned)
        val shared = buildList {
            date?.note?.let { add(it) }
            if (parts.size > 1 && date != null) add("Échéance commune appliquée aux ${parts.size} propositions.")
        }
        val reason = listOfNotNull(
            lead?.let { "« ${it.value.trim()} »" },
            date?.let { "échéance ${Dates.formatDay(it.date.toEpochDay())}" },
            time?.let { "heure ${it.time}" },
        ).joinToString(", ").ifBlank { "Verbe d'action en tête" }
        return parts.map { part ->
            val pn = FrenchText.normalize(part)
            TaskProposal(
                title = FrenchText.capitalize(part),
                dueDate = date?.date,
                dueTime = time?.time,
                space = guessSpace(pn),
                reason = reason,
                warnings = shared,
            )
        }
    }

    /** Sépare « préparer X, terminer Y et reprendre Z » quand chaque partie commence par un infinitif. */
    private fun splitTasks(body: String): List<String> {
        val pieces = mutableListOf<String>()
        var current = StringBuilder()
        val tokens = body.split(Regex("(?<=,)\\s+|\\s+(?=et\\s)")).filter { it.isNotEmpty() }
        for (tok in tokens) {
            val t = tok.trim()
            val isEt = t.startsWith("et ")
            val candidate = if (isEt) t.removePrefix("et ").trim() else t
            val firstWord = candidate.substringBefore(' ')
            val canSplit = current.isNotEmpty() && (isEt || current.endsWith(",")) && FrenchText.looksLikeInfinitive(firstWord)
            if (canSplit) {
                pieces += FrenchText.tidy(current.toString())
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(t)
            }
        }
        if (current.isNotBlank()) pieces += FrenchText.tidy(current.toString())
        return pieces.filter { it.isNotBlank() }.ifEmpty { listOf(FrenchText.tidy(body)) }
    }

    /** Cloisonnement (AI-08) : chaque proposition reste dans son espace. */
    fun guessSpace(norm: String): Space = when {
        rx("medic|medecin|sante|docteur|analyse|ordonnance|traitement|cpap|kine|dentiste").containsMatchIn(norm) -> Space.SANTE
        rx("depense|budget|banque|impot|facture|abonnement").containsMatchIn(norm) -> Space.FINANCES
        rx("\\bdat\\b|projet|reunion|client|sql|citrix|elm|architecture|collegue|comite|livrable|tasc").containsMatchIn(norm) -> Space.TRAVAIL
        rx("aws|revision|certif|cours|formation|examen|quiz|lab\\b|maarek|cantrill").containsMatchIn(norm) -> Space.ETUDES
        rx("courses|menage|ecole|maison|famille|anniversaire|garage").containsMatchIn(norm) -> Space.FOYER
        else -> Space.PERSONNEL
    }
}
