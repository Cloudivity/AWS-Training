package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.neurocompass.app.BuildConfig
import com.neurocompass.app.core.ActivityCategory
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.data.UserProfile
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun MoreScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    ScreenScaffold(title = "Plus") { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val last = profile?.lastBackupAt
            if (profile != null && (last == null || System.currentTimeMillis() - last > 14L * 86_400_000L)) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.clickable { nav.navigate(Routes.BACKUP) }) {
                        Text(if (last == null) "Aucune sauvegarde pour l'instant" else "Dernière sauvegarde il y a plus de 2 semaines", style = MaterialTheme.typography.titleSmall)
                        Text("Tes données ne sont que sur ce téléphone. Une sauvegarde chiffrée prend une minute.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val entries = listOf(
                Triple("Vider ma tête", "Déposer ce qui occupe l'esprit, trier plus tard", Routes.CAPTURE),
                Triple("Démarrer ma journée", "Rituel du matin en 2 minutes", Routes.ritual(true)),
                Triple("Clôturer ma journée", "Rituel du soir en 2 minutes", Routes.ritual(false)),
                Triple("Habitudes", "Catalogue par niveau de preuve, essais en version minimale", Routes.HABITS),
                Triple("Check-in", "Envie, plaisir, fatigue, concentration — facultatif", Routes.CHECKIN),
                Triple("Aide-moi à commencer", "2 minutes, 30 secondes ou une simple préparation", Routes.start()),
                Triple("Bilan", "Tendances, activités utiles, export PDF/CSV", Routes.REPORT),
                Triple("Compléments", "Rappels aux heures choisies et confirmation de prise", Routes.SUPPLEMENTS),
                Triple("Santé et vie personnelle", "Activité douce, récupération, moments choisis", Routes.LIFE),
                Triple("Coach", "Démarrer, réorganiser, expliquer, faire le bilan", Routes.COACH),
                Triple("Pause et aide", "Mode pause sans justification, aide humaine", Routes.PAUSE),
                Triple("Confidentialité", "Autorisations, export, suppression, traçabilité", Routes.PRIVACY),
                Triple("Réglages", "Horaires, semaine, rappels, contact de confiance", Routes.SETTINGS),
                Triple("Sauvegarde et restauration", "Fichier chiffré par mot de passe", Routes.BACKUP),
                Triple("Journal des erreurs", "Informations techniques, pour signaler un problème", Routes.ERRORS),
            )
            items(entries) { (title, subtitle, route) ->
                AppCard(modifier = Modifier.clickable { nav.navigate(route) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                }
            }
            item {
                Spacer(Modifier.size(8.dp))
                InfoCard(
                    "Cadre",
                    "NeuroCompass est un outil d'accompagnement et de suivi personnel. Il ne pose aucun diagnostic, " +
                        "ne fait aucune promesse thérapeutique et ne remplace pas un professionnel de santé. " +
                        "Toute décision clinique reste entre tes mains et celles de tes soignants.",
                )
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** M07 · Santé et vie personnelle : moments choisis, sans objectif quantitatif ni suivi des proches. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LifeScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val today = remember { repo.today() }
    val moments by repo.experiencesBetween(today - 6, today).collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pair<String, ActivityCategory>?>(null) }

    ScreenScaffold(title = "Santé et vie personnelle", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (profile?.wellbeingConsent != true) {
                InfoCard("Consentement", "Ces moments sont des données de bien-être, conservées uniquement sur cet appareil.")
                BigButton("J'accepte l'enregistrement local", onClick = { scope.launch { repo.setConsent(ConsentType.BIEN_ETRE, true) } })
                return@Column
            }
            Text("Noter un moment, sans objectif imposé :", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Marche ou activité douce" to ActivityCategory.SANTE,
                    "Récupération / repos" to ActivityCategory.SANTE,
                    "Moment avec mes proches" to ActivityCategory.PERSONNEL,
                    "Moment pour moi" to ActivityCategory.PERSONNEL,
                ).forEach { (label, cat) -> SoftButton(label, onClick = { pending = label to cat }) }
            }
            pending?.let { (label, cat) ->
                var meaning by remember(label) { mutableStateOf<Int?>(null) }
                var pleasure by remember(label) { mutableStateOf<Int?>(null) }
                AppCard(container = MaterialTheme.colorScheme.primaryContainer) {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    OptionalScale("Apaisement ou sens", meaning, { meaning = it })
                    OptionalScale("Plaisir ressenti", pleasure, { pleasure = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton("Enregistrer", onClick = {
                            scope.launch { repo.logMoment(label, cat, meaning, pleasure) }
                            pending = null
                        })
                        SoftButton("Annuler", onClick = { pending = null })
                    }
                }
            }
            SoftButton("Mes compléments et leurs rappels", onClick = { nav.navigate(Routes.SUPPLEMENTS) }, modifier = Modifier.fillMaxWidth())
            Text(
                "Le sommeil se renseigne dans le check-in (options facultatives). Aucune donnée sur tes proches n'est enregistrée.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionTitle("Ces 7 derniers jours")
            if (moments.isEmpty()) EmptyHint("Rien de noté. Une semaine sans saisie n'a aucune conséquence.")
            moments.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${LocalDate.ofEpochDay(m.epochDay)} · ${m.label}", style = MaterialTheme.typography.bodyMedium)
                        Text(m.category.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { scope.launch { repo.deleteExperience(m.id) } }) { Icon(Icons.Filled.Delete, contentDescription = "Supprimer") }
                }
            }
        }
    }
}

/** Accueil initial : cadre, horaires, consentements. Court et modifiable ensuite. */
@Composable
fun OnboardingScreen() {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<UserProfile?>(null) }
    if (draft == null && profile != null) draft = profile
    val d = draft ?: return

    var restoreMode by remember { mutableStateOf(false) }
    ScreenScaffold(title = "Bienvenue") { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (restoreMode) {
                Text("Restaurer une sauvegarde", style = MaterialTheme.typography.headlineSmall)
                RestoreSection(onRestored = {})
                TextButton(onClick = { restoreMode = false }) { Text("Revenir à la configuration") }
                return@Column
            }
            Text("NeuroCompass", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Un assistant pour agir même quand la motivation ne vient pas, sans transformer le quotidien en course à la performance.",
                style = MaterialTheme.typography.bodyLarge,
            )
            InfoCard(
                "Cadre",
                "Outil d'accompagnement et de suivi, sans fonction de diagnostic ni promesse thérapeutique. " +
                    "Il ne remplace pas un professionnel de santé. Le manque de motivation, la fatigue ou le TDAH ne sont jamais traités comme un défaut de volonté.",
            )
            ProfileEditor(d, onChange = { draft = it })

            SectionTitle("Consentements (modifiables à tout moment)")
            AppCard {
                ConsentCheck(
                    "Enregistrer localement mes données de bien-être (check-in, sommeil, ressenti). Sans cela, l'application fonctionne avec des modes choisis manuellement.",
                    d.wellbeingConsent,
                ) { draft = d.copy(wellbeingConsent = it) }
                ConsentCheck(
                    "Conserver le détail des données utilisées par chaque recommandation (sinon seule la règle est gardée).",
                    d.detailedAuditConsent,
                ) { draft = d.copy(detailedAuditConsent = it) }
                Text(
                    "Les rappels sont désactivés par défaut ; tu peux les activer dans les réglages. Aucune donnée ne quitte l'appareil.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            BigButton("Commencer", onClick = { scope.launch { repo.completeOnboarding(d) } })
            TextButton(onClick = { restoreMode = true }) { Text("J'ai une sauvegarde : la restaurer") }
        }
    }
}

@Composable
private fun ConsentCheck(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
