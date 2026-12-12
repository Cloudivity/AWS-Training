package fr.mycopilot.app.ui.selfcontrol

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun prefs(ctx: Context) = ctx.getSharedPreferences("selfcontrol", Context.MODE_PRIVATE)

/** SC-02 : tableau de bord SelfControl. */
@Composable
fun SelfControlScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = Dates.todayEpoch()
    var intention by remember { mutableStateOf(prefs(ctx).getString("intention_$today", "").orEmpty()) }
    var editIntention by remember { mutableStateOf(false) }
    val since30 = remember { System.currentTimeMillis() - 30L * 86_400_000 }
    val since7 = remember { System.currentTimeMillis() - 7L * 86_400_000 }
    val behaviors by remember { c.db.selfControl().observeBehaviorSince(since30) }.collectAsStateWithLifecycle(emptyList())
    val journal by remember { c.db.selfControl().observeJournalSince(since30) }.collectAsStateWithLifecycle(emptyList())
    val rules by c.db.selfControl().observeRules().collectAsStateWithLifecycle(emptyList())
    val deliveries by c.db.selfControl().observeDeliveries().collectAsStateWithLifecycle(emptyList())
    val checkIns by remember { c.checkInsSince(since30) }.collectAsStateWithLifecycle(emptyList())

    AppScreen("SelfControl", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            SectionCard("Intention du jour", trailing = { IconButton(onClick = { editIntention = true }) { Icon(Icons.Default.Edit, "Modifier") } }) {
                Text(intention.ifBlank { "Aucune intention choisie. Exemple : « Je laisse l'autre finir avant de répondre. »" },
                    style = if (intention.isBlank()) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleMedium)
                rules.firstOrNull { it.active }?.let { Text("Si ${it.condition}, alors ${it.action}.", style = MaterialTheme.typography.bodySmall) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickTile("STOP", Icons.Default.PanTool, Modifier.weight(1f)) { nav.go("stop") }
                QuickTile("Calme", Icons.Default.Spa, Modifier.weight(1f)) { nav.go("calm") }
                QuickTile("Voix", Icons.Default.RecordVoiceOver, Modifier.weight(1f)) { nav.go("vocal") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickTile("Journal", Icons.Default.Book, Modifier.weight(1f)) { nav.go("journal") }
                QuickTile("Si… alors…", Icons.Default.AltRoute, Modifier.weight(1f)) { nav.go("ifthen") }
                QuickTile("Rappels", Icons.Default.ChatBubble, Modifier.weight(1f)) { nav.go("floating") }
            }

            SectionCard("Noter un moment (sans jugement)") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(BehaviorType.IMPULSION_MAITRISEE, BehaviorType.ECOUTE, BehaviorType.DIVULGATION, BehaviorType.INTERRUPTION, BehaviorType.VOIX_HAUTE).forEach { t ->
                        AssistChip(onClick = {
                            scope.launch {
                                val id = c.db.selfControl().insertBehavior(BehaviorEventEntity(type = t))
                                c.undo.offer("« ${t.label} » noté") { c.db.selfControl().deleteBehavior(BehaviorEventEntity(id = id, type = t)) }
                            }
                        }, label = { Text(t.label) })
                    }
                }
            }

            SectionCard("Tendances (déclaré)") {
                Text("7 jours / 30 jours", style = MaterialTheme.typography.labelMedium)
                BehaviorType.entries.forEach { t ->
                    val n30 = behaviors.count { it.type == t }
                    val n7 = behaviors.count { it.type == t && it.at >= since7 }
                    if (n30 > 0) Row { Text(t.label, Modifier.weight(1f)); Text("$n7 / $n30", fontWeight = FontWeight.SemiBold) }
                }
                if (behaviors.isEmpty()) EmptyHint("Aucun moment noté sur 30 jours.")
                val tensions = journal.mapNotNull { it.tension }
                if (tensions.isNotEmpty()) KeyValue("Tension moyenne déclarée (journal)", "%.1f / 10 sur %d entrées".format(tensions.average(), tensions.size))
                val fatigue = checkIns.mapNotNull { it.fatigue }
                if (fatigue.isNotEmpty()) KeyValue("Fatigue moyenne (check-in)", "%.1f / 10".format(fatigue.average()))
                val useful = deliveries.count { it.outcome == DeliveryOutcome.STOP }
                val shown = deliveries.count { it.outcome == DeliveryOutcome.AFFICHE || it.outcome == DeliveryOutcome.NOTIFICATION }
                if (shown > 0) KeyValue("Rappels flottants", "$shown affichés, $useful ont ouvert STOP")
                Text("Sources : déclarations personnelles ; aucune mesure automatique de vos conversations.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (editIntention) TextInputDialog("Intention du jour", "Intention", initial = intention, singleLine = true, onConfirm = {
        intention = it.trim(); prefs(ctx).edit().putString("intention_$today", intention).apply(); editIntention = false
    }, onDismiss = { editIntention = false })
}

private fun fr.mycopilot.app.AppContainer.checkInsSince(from: Long) = db.checkIns().observeSince(from)

@Composable
private fun QuickTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    ElevatedCard(modifier.clickable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

/* ------------------------------ STOP (SC-03) ------------------------------ */

private val DISCREET_ANSWERS = listOf(
    "Un peu fatigué aujourd'hui, merci de demander. Et toi ?",
    "Ça va, merci. Et de ton côté ?",
    "Je préfère garder ça pour moi, mais merci.",
    "On en reparle plus tard si tu veux.",
    "Bonne question, je te réponds après la réunion.",
)

@Composable
fun StopScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(3) }
    var ideaDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { c.db.selfControl().insertBehavior(BehaviorEventEntity(type = BehaviorType.STOP)) }
    LaunchedEffect(step) {
        if (step == 1) { countdown = 3; while (countdown > 0) { delay(1000); countdown-- }; step = 2 }
    }

    AppScreen("STOP", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            val steps = listOf(
                "Stop" to "Je m'arrête. Rien ne presse.",
                "Pause" to "Trois secondes. Une respiration.",
                "Observer" to "Qu'est-ce que je ressens ? Est-ce utile, ici, maintenant ?",
                "Poursuivre consciemment" to "Je choisis : me taire, différer, répondre brièvement, écouter.",
            )
            steps.forEachIndexed { i, (t, d) ->
                SectionCard(container = if (i == step) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
                    Text(t, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(d)
                    if (i == 1 && step == 1) Text("$countdown", fontSize = 48.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
            if (step < 3) Button(onClick = { step = if (step == 1) 2 else step + 1 }, Modifier.fillMaxWidth()) { Text(if (step == 0) "Commencer la pause" else "Suivant") }

            SectionCard("Réponses discrètes") {
                Text("Vous choisissez légitimement où parler de votre vie privée.", style = MaterialTheme.typography.bodySmall)
                DISCREET_ANSWERS.forEach { Text("« $it »") }
            }
            SectionCard("Alternatives") {
                Text("• Laisser l'autre finir, puis reformuler.")
                Text("• Noter l'idée pour l'exprimer plus tard.")
                Text("• Accepter un silence.")
                Text("• Réorienter : « Revenons au sujet… »")
                OutlinedButton(onClick = { ideaDialog = true }) { Icon(Icons.Default.Lightbulb, null); Text(" Noter une idée pour plus tard") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch { c.db.selfControl().insertBehavior(BehaviorEventEntity(type = BehaviorType.IMPULSION_MAITRISEE)); nav.popBackStack() }
                }) { Text("Impulsion maîtrisée") }
                OutlinedButton(onClick = { nav.popBackStack() }) { Text("Fermer") }
            }
        }
    }
    if (ideaDialog) TextInputDialog("Idée à exprimer plus tard", "Idée", onConfirm = { text ->
        ideaDialog = false
        if (text.isNotBlank()) scope.launch { c.db.captures().upsert(CaptureEntity(text = text.trim())) }
    }, onDismiss = { ideaDialog = false })
}

/* ------------------------------ Calme (SC-10) ------------------------------ */

private val EMOTIONS = listOf("Colère", "Irritation", "Anxiété", "Tristesse", "Frustration", "Honte", "Excitation", "Fatigue")
private val TECHNIQUES = listOf("Pause", "Ancrage 5-4-3-2-1", "Respiration douce", "Cohérence cardiaque", "Défusion", "Restructuration", "M'éloigner")

@Composable
fun CalmScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var before by remember { mutableStateOf<Int?>(null) }
    var after by remember { mutableStateOf<Int?>(null) }
    var emotion by remember { mutableStateOf<String?>(null) }
    var physical by remember { mutableStateOf("") }
    var thought by remember { mutableStateOf("") }
    var trigger by remember { mutableStateOf("") }
    var technique by remember { mutableStateOf<String?>(null) }

    AppScreen("Calme", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            ScaleInput("Tension maintenant (0–10)", before) { before = it }
            Text("Émotion", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(EMOTIONS, emotion, { it }, allowDeselect = true) { emotion = it }
            Field(physical, { physical = it }, "Manifestations physiques (facultatif)")
            Field(thought, { thought = it }, "Pensée (facultatif)")
            Field(trigger, { trigger = it }, "Déclencheur (facultatif)")
            Text("Choisir une aide", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(TECHNIQUES, technique, { it }, allowDeselect = true) { technique = it }
            when (technique) {
                "Pause" -> SectionCard { Text("Arrêtez ce que vous faites. Posez les pieds au sol. Laissez passer 30 secondes sans agir.") }
                "Ancrage 5-4-3-2-1" -> SectionCard {
                    Text("Nommez 5 choses que vous voyez, 4 que vous touchez, 3 que vous entendez, 2 que vous sentez, 1 que vous goûtez.")
                }
                "Respiration douce" -> Breathing(inhaleSec = 4, exhaleSec = 6, note = "Respiration naturelle, jamais forcée. Arrêtez si inconfort.")
                "Cohérence cardiaque" -> Breathing(inhaleSec = 5, exhaleSec = 5, note = "Facultatif : environ 3 minutes. Arrêtez si inconfort.")
                "Défusion" -> SectionCard { Text("Reformulez : « J'ai la pensée que… ». Observez-la comme un nuage qui passe, sans la suivre.") }
                "Restructuration" -> SectionCard {
                    Text("• Quels faits soutiennent cette pensée ? Lesquels la nuancent ?")
                    Text("• Que dirais-je à un ami dans cette situation ?")
                    Text("• Quelle réponse serait utile dans 1 heure ? dans 1 semaine ?")
                }
                "M'éloigner" -> SectionCard { Text("Vous pouvez quitter la situation quelques minutes : « Je reviens dans 5 minutes. »") }
            }
            ScaleInput("Tension après (0–10)", after) { after = it }
            Button(onClick = {
                scope.launch {
                    c.db.selfControl().upsertJournal(JournalEntity(
                        kind = JournalKind.SELFCONTROL, emotion = emotion.orEmpty(), tension = after ?: before, physical = physical, thought = thought, trigger = trigger,
                        behaviorAdopted = technique.orEmpty(), success = if (before != null && after != null) after!! < before!! else null,
                        note = "Calme : tension ${before ?: "—"} → ${after ?: "—"}",
                    ))
                    c.db.selfControl().insertBehavior(BehaviorEventEntity(type = BehaviorType.CALME))
                    nav.popBackStack()
                }
            }) { Text("Enregistrer dans le journal") }
            TextButton(onClick = { nav.popBackStack() }) { Text("Fermer sans enregistrer") }
        }
    }
}

@Composable
private fun Breathing(inhaleSec: Int, exhaleSec: Int, note: String) {
    var running by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("Prêt") }
    val scale = remember { Animatable(0.6f) }
    LaunchedEffect(running) {
        while (running) {
            phase = "Inspirez"; scale.animateTo(1f, tween(inhaleSec * 1000, easing = LinearEasing))
            phase = "Expirez"; scale.animateTo(0.6f, tween(exhaleSec * 1000, easing = LinearEasing))
        }
        phase = "Prêt"
    }
    SectionCard {
        Text(note, style = MaterialTheme.typography.bodySmall)
        Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(160.dp).scale(scale.value).background(MaterialTheme.colorScheme.primaryContainer, CircleShape))
            Text(phase, style = MaterialTheme.typography.titleMedium)
        }
        Button(onClick = { running = !running }) { Text(if (running) "Arrêter" else "Démarrer") }
    }
}

/* ------------------------------ Journal (SC-12) ------------------------------ */

@Composable
fun JournalScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(JournalKind.SELFCONTROL) }
    var query by remember { mutableStateOf("") }
    val entries by remember(kind, query) {
        if (query.isBlank()) c.db.selfControl().observeJournal(kind) else c.db.selfControl().searchJournal(kind, query)
    }.collectAsStateWithLifecycle(emptyList())
    var quick by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf<String?>(null) }

    AppScreen("Journal privé", onBack = { nav.popBackStack() }, fab = {
        ExtendedFloatingActionButton(onClick = { nav.go("journal/0") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Entrée détaillée") })
    }) { padding ->
        SensitiveGate("Journal") {
            ScrollColumn(padding) {
                ChoiceChips(JournalKind.entries, kind, { it.label }) { it?.let { k -> kind = k } }
                SectionCard("Capture rapide") {
                    ChoiceChips(listOf("😌", "🙂", "😐", "😟", "😠"), mood, { it }, allowDeselect = true) { mood = it }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(quick, { quick = it }, "En une phrase", Modifier.weight(1f))
                        MicButton("Que s'est-il passé ?") { quick = it }
                    }
                    Button(enabled = quick.isNotBlank() || mood != null, onClick = {
                        scope.launch {
                            c.db.selfControl().upsertJournal(JournalEntity(kind = kind, note = listOfNotNull(mood, quick.ifBlank { null }).joinToString(" ")))
                            quick = ""; mood = null
                        }
                    }) { Text("Enregistrer") }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Rechercher") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
                if (entries.isEmpty()) EmptyHint("Aucune entrée.")
                entries.forEach { j ->
                    SectionCard(Dates.formatDateTime(j.at), modifier = Modifier.clickable { nav.go("journal/${j.id}") }, trailing = {
                        j.success?.let { Pill(if (!it) "Écart" else if (j.context == fr.mycopilot.app.domain.BrainDump.SOUCI_CONTEXT) "Apaisé" else "Réussite") }
                    }) {
                        val line = listOf(j.context, j.emotion, j.tension?.let { "tension $it/10" } ?: "").filter { it.isNotBlank() }.joinToString(" · ")
                        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall)
                        if (j.note.isNotBlank()) Text(j.note, maxLines = 3)
                    }
                }
                Spacer(Modifier.height(72.dp))
            }
        }
    }
}

@Composable
fun JournalEditScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var j by remember { mutableStateOf<JournalEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) { j = if (id != 0L) c.db.selfControl().journal(id) else JournalEntity() }
    AppScreen(if (id == 0L) "Nouvelle entrée" else "Entrée du journal", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer") }
    }) { padding ->
        SensitiveGate("Journal") {
            val cur = j ?: return@SensitiveGate
            ScrollColumn(padding) {
                ChoiceChips(JournalKind.entries, cur.kind, { it.label }) { it?.let { k -> j = cur.copy(kind = k) } }
                Field(cur.context, { j = cur.copy(context = it) }, "Contexte (réunion, famille, téléphone…)")
                Field(cur.emotion, { j = cur.copy(emotion = it) }, "Émotion")
                ScaleInput("Tension (0–10)", cur.tension) { j = cur.copy(tension = it) }
                Field(cur.physical, { j = cur.copy(physical = it) }, "Manifestations physiques")
                Field(cur.thought, { j = cur.copy(thought = it) }, "Pensée", singleLine = false)
                Field(cur.trigger, { j = cur.copy(trigger = it) }, "Déclencheur")
                Field(cur.behaviorConsidered, { j = cur.copy(behaviorConsidered = it) }, "Comportement envisagé")
                Field(cur.behaviorAdopted, { j = cur.copy(behaviorAdopted = it) }, "Comportement adopté")
                Field(cur.alternative, { j = cur.copy(alternative = it) }, "Alternative pour la prochaine fois")
                Text("Résultat", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(true, false), cur.success, { if (it) "Réussite" else "Écart (sans jugement)" }, allowDeselect = true) { j = cur.copy(success = it) }
                Row {
                    Field(cur.note, { j = cur.copy(note = it) }, "Note", Modifier.weight(1f), singleLine = false, minLines = 3)
                    MicButton("Votre note") { s -> j = cur.copy(note = (cur.note + " " + s).trim()) }
                }
                Button(onClick = { scope.launch { c.db.selfControl().upsertJournal(cur); nav.popBackStack() } }) { Text("Enregistrer") }
            }
        }
        if (confirmDelete) j?.let { cur ->
            ConfirmDialog("Supprimer l'entrée ?", "Suppression définitive après quelques secondes.", "Supprimer", onConfirm = {
                scope.launch { c.db.selfControl().deleteJournal(cur); nav.popBackStack(); c.undo.offer("Entrée supprimée") { c.db.selfControl().upsertJournal(cur) } }
            }, onDismiss = { confirmDelete = false })
        }
    }
}

/* ------------------------------ Si… alors… (SC-08) ------------------------------ */

@Composable
fun IfThenScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val rules by c.db.selfControl().observeRules().collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<IfThenRuleEntity?>(null) }
    AppScreen("Si… alors…", onBack = { nav.popBackStack() }, fab = {
        ExtendedFloatingActionButton(onClick = { editing = IfThenRuleEntity(condition = "", action = "") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Règle") })
    }) { padding ->
        ScrollColumn(padding) {
            Text("Des intentions précises, choisies par vous, pour les moments difficiles.", style = MaterialTheme.typography.bodySmall)
            if (rules.isEmpty()) EmptyHint("Aucune règle.")
            rules.forEach { r ->
                SectionCard(modifier = Modifier.clickable { editing = r }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Si ${r.condition}", fontWeight = FontWeight.SemiBold)
                            Text("alors ${r.action}")
                        }
                        Switch(r.active, { a -> scope.launch { c.db.selfControl().upsertRule(r.copy(active = a)) } })
                    }
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }
    editing?.let { r ->
        var cond by remember(r) { mutableStateOf(r.condition) }
        var act by remember(r) { mutableStateOf(r.action) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (r.id == 0L) "Nouvelle règle" else "Modifier la règle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(cond, { cond = it }, label = { Text("Si…") })
                    OutlinedTextField(act, { act = it }, label = { Text("alors…") })
                }
            },
            confirmButton = {
                TextButton(enabled = cond.isNotBlank() && act.isNotBlank(), onClick = {
                    scope.launch { c.db.selfControl().upsertRule(r.copy(condition = cond.trim(), action = act.trim())) }; editing = null
                }) { Text("Enregistrer") }
            },
            dismissButton = {
                Row {
                    if (r.id != 0L) TextButton(onClick = {
                        scope.launch { c.db.selfControl().deleteRule(r); c.undo.offer("Règle supprimée") { c.db.selfControl().upsertRule(r) } }; editing = null
                    }) { Text("Supprimer") }
                    TextButton(onClick = { editing = null }) { Text("Annuler") }
                }
            },
        )
    }
}
