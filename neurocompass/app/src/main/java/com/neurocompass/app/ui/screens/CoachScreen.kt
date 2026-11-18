package com.neurocompass.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.AdaptiveEngine
import com.neurocompass.app.core.CoachService
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.DayType
import com.neurocompass.app.core.LocalCoach
import com.neurocompass.app.data.Repository
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Les échanges avec le coach restent en mémoire et ne sont jamais enregistrés. */
class CoachViewModel(private val repo: Repository, private val coach: CoachService) : ViewModel() {

    data class Message(val fromUser: Boolean, val text: String, val actions: List<LocalCoach.Action> = emptyList(), val startTarget: String? = null)

    val messages = mutableStateListOf(
        Message(
            false,
            "Bonjour. Je suis un coach local : je ne remplace pas un professionnel de santé et rien de ce que tu écris " +
                "n'est envoyé sur Internet ni conservé. Je peux t'aider à démarrer, réorganiser, expliquer une suggestion " +
                "ou faire le bilan.",
        ),
    )
    var input by mutableStateOf("")

    fun send(text: String = input) {
        val msg = text.trim()
        if (msg.isEmpty()) return
        input = ""
        messages += Message(true, msg)
        viewModelScope.launch {
            val ctx = buildContext()
            val profile = repo.profileNow()
            val (reply, _) = coach.reply(msg, ctx, profile.aiEnabled)
            if (reply.safety) repo.setDistress(true)
            messages += Message(false, reply.text, reply.actions, reply.startTarget)
        }
    }

    private suspend fun buildContext(): LocalCoach.Context {
        val today = repo.today()
        val profile = repo.profileNow()
        val planDay = repo.planDay(today).first()
        val checkIn = repo.checkIn(today).first()
        val tasks = repo.tasks().first()
        val decision = AdaptiveEngine.decide(
            AdaptiveEngine.Input(
                today = today,
                nowMinutes = repo.clock.nowMinutes(),
                dayType = planDay?.dayType ?: DayType.TELETRAVAIL,
                checkIn = if (profile.wellbeingConsent) checkIn else null,
                manualMode = planDay?.manualMode,
                pauseActive = profile.pauseActive,
                distressActive = profile.distressActive,
                bedtimeMinutes = profile.bedtimeMinutes,
                tasks = tasks,
                habits = repo.habitCandidates(today).first(),
                dismissedKeys = repo.dismissedKeys(today).first(),
            ),
        )
        val weekStart = LocalDate.ofEpochDay(today).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return LocalCoach.Context(
            decision = decision,
            dueCards = repo.dueCardCount().first(),
            weekSummary = repo.weeklyReport(weekStart).summaryText(),
            nextTaskTitle = decision.nextAction?.takeIf { it.taskId != null }?.let { s -> tasks.firstOrNull { it.id == s.taskId }?.title },
        )
    }

    fun preservation() = viewModelScope.launch {
        repo.setManualMode(repo.today(), DayMode.PRESERVATION)
        messages += Message(false, "Mode Préservation activé pour aujourd'hui. Tu peux le changer à tout moment.")
    }

    fun pause() = viewModelScope.launch {
        repo.setPause(true)
        messages += Message(false, "Mode pause activé. Les rappels non essentiels sont suspendus.")
    }

    suspend fun reviewProject(): Long? = repo.projectWithMostDueCards()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoachScreen(nav: NavController) {
    val container = LocalAppContainer.current
    val vm: CoachViewModel = viewModel { CoachViewModel(container.repository, container.coach) }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(vm.messages.size) { listState.animateScrollToItem(vm.messages.size) }

    ScreenScaffold(title = "Coach", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(vm.messages) { m ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
                        Surface(
                            color = if (m.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 320.dp),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(m.text, style = MaterialTheme.typography.bodyLarge)
                                if (m.actions.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        m.actions.forEach { a ->
                                            SoftButton(a.label, onClick = {
                                                when (a) {
                                                    LocalCoach.Action.AIDE_DEMARRAGE -> nav.navigate(Routes.start(text = m.startTarget?.let { "lire $it" }))
                                                    LocalCoach.Action.PRESERVATION -> vm.preservation()
                                                    LocalCoach.Action.PAUSE -> vm.pause()
                                                    LocalCoach.Action.RESSOURCES -> nav.navigate(Routes.PAUSE)
                                                    LocalCoach.Action.REVISION -> scope.launch {
                                                        vm.reviewProject()?.let { nav.navigate(Routes.review(it)) }
                                                    }
                                                    LocalCoach.Action.BILAN -> nav.navigate(Routes.REPORT)
                                                    LocalCoach.Action.CHECKIN -> nav.navigate(Routes.CHECKIN)
                                                }
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Je n'arrive pas à ouvrir mon DAT-G",
                    "Nuit difficile",
                    "Pourquoi cette suggestion ?",
                    "Réviser AWS",
                    "Faire le bilan",
                ).forEach { q -> AssistChip(onClick = { vm.send(q) }, label = { Text(q) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                OutlinedTextField(
                    value = vm.input,
                    onValueChange = { vm.input = it.take(500) },
                    placeholder = { Text("Écris ici…") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                )
                IconButton(onClick = { vm.send() }) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Envoyer") }
            }
        }
    }
}
