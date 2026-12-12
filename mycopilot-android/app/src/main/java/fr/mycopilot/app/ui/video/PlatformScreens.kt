package fr.mycopilot.app.ui.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.PlatformEntity
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.security.BiometricGate
import fr.mycopilot.app.security.Credentials
import fr.mycopilot.app.security.HostMatcher
import fr.mycopilot.app.security.findActivity
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.Pill
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.video.PlatformPresets
import kotlinx.coroutines.launch

/** Sites de formation intégrés à la vidéothèque. */
@Composable
fun PlatformsScreen(nav: NavController) {
    val c = LocalContainer.current
    val platforms by c.db.videos().observePlatforms().collectAsStateWithLifecycle(emptyList())
    val usedPresets = platforms.mapNotNull { it.presetKey }.toSet()

    AppScreen("Sites de formation", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            SectionCard(container = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, null)
                    Text("  Connexion intégrée sécurisée", fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "Vos identifiants sont chiffrés sur l'appareil (clé Android Keystore), jamais exportés ni transmis à MY COPILOT. " +
                        "Ils ne sont remplis que dans les pages HTTPS des domaines que vous autorisez, après déverrouillage de l'appareil si l'option est active.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (platforms.isEmpty()) EmptyHint("Aucun site configuré. Choisissez un site ci-dessous ou ajoutez le vôtre.")
            platforms.forEach { p ->
                val hasCreds = remember(p.id, p.lastLoginAt) { c.vault.has(p.id) }
                SectionCard(p.name, trailing = {
                    IconButton(onClick = { nav.go("browser/${p.id}") }) { Icon(Icons.Default.OpenInBrowser, "Ouvrir ${p.name}") }
                }, modifier = Modifier.clickable { nav.go("platformEdit/${p.id}") }) {
                    Text(HostMatcher.parse(p.allowedHosts).joinToString(", "), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasCreds) Pill("Identifiants enregistrés", Icons.Default.Lock) else Pill("Sans identifiants", Icons.Default.LockOpen, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                        p.lastLoginAt?.let { Pill("Connexion ${Dates.formatDateTime(it)}") }
                    }
                }
            }
            Text("Ajouter un site", style = MaterialTheme.typography.titleMedium)
            PlatformPresets.ALL.filter { it.key !in usedPresets }.forEach { preset ->
                SectionCard(preset.name, modifier = Modifier.clickable { nav.go("platformEdit/0?preset=${preset.key}") }, trailing = { Icon(Icons.Default.Add, "Ajouter") }) {
                    Text(preset.hint, style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedButton(onClick = { nav.go("platformEdit/0") }, modifier = Modifier.fillMaxWidth()) { Text("Autre site de formation…") }
        }
    }
}

@Composable
fun PlatformEditScreen(nav: NavController, id: Long, presetKey: String?) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var p by remember { mutableStateOf<PlatformEntity?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var hasCreds by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var hostsTouched by remember { mutableStateOf(id != 0L) }

    LaunchedEffect(id) {
        p = if (id != 0L) c.db.videos().platform(id) else {
            val preset = PlatformPresets.byKey(presetKey)
            if (preset != null) PlatformEntity(
                name = preset.name, homeUrl = preset.homeUrl, loginUrl = preset.loginUrl, allowedHosts = preset.hosts.joinToString(", "),
                defaultCollection = preset.collection, presetKey = preset.key, hint = preset.hint,
            ).also { hostsTouched = true } else PlatformEntity(name = "", homeUrl = "https://", allowedHosts = "")
        }
        hasCreds = id != 0L && c.vault.has(id)
    }

    fun revealStored() {
        val activity = ctx.findActivity() ?: return
        val load = {
            c.vault.load(id)?.let { username = it.username; password = it.password; showPassword = true }
                ?: toast(ctx, "Identifiants illisibles : saisissez-les à nouveau.")
        }
        if (c.vaultLock.isUnlocked()) load()
        else BiometricGate.authenticate(activity, "Afficher les identifiants", p?.name ?: "") { ok, msg ->
            if (ok) { c.vaultLock.markUnlocked(); load() }
            msg?.let { toast(ctx, it) }
        }
    }

    AppScreen(if (id == 0L) "Nouveau site" else "Site de formation", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer") }
    }) { padding ->
        val plat = p ?: return@AppScreen
        val hosts = HostMatcher.parse(plat.allowedHosts)
        val homeOk = plat.homeUrl.startsWith("https://") && HostMatcher.hostOf(plat.homeUrl) != null
        val homeCovered = HostMatcher.matches(HostMatcher.hostOf(plat.homeUrl), hosts)
        val loginCovered = plat.loginUrl.isBlank() || HostMatcher.matches(HostMatcher.hostOf(plat.loginUrl), hosts)
        val credsIncomplete = username.isBlank() != password.isBlank()
        val valid = plat.name.isNotBlank() && homeOk && hosts.isNotEmpty() && (plat.loginUrl.isBlank() || plat.loginUrl.startsWith("https://")) && !credsIncomplete

        suspend fun save(): Long {
            val savedId = c.db.videos().upsertPlatform(plat).let { if (it <= 0) plat.id else it }
            if (username.isNotBlank() && password.isNotBlank()) {
                c.vault.save(savedId, Credentials(username.trim(), password))
                c.db.history().insert(fr.mycopilot.app.data.db.HistoryEntity(entityType = "platform", entityId = savedId, text = "Identifiants enregistrés (chiffrés)", automatic = false))
            }
            return savedId
        }

        ScrollColumn(padding) {
            if (plat.hint.isNotBlank()) Text(plat.hint, style = MaterialTheme.typography.bodySmall)
            Field(plat.name, { p = plat.copy(name = it) }, "Nom")
            Field(plat.homeUrl, { v ->
                p = plat.copy(homeUrl = v.trim(), allowedHosts = if (hostsTouched) plat.allowedHosts else HostMatcher.suggestFrom(v.trim(), plat.loginUrl))
            }, "Adresse d'accueil (https://…)")
            Field(plat.loginUrl, { v ->
                p = plat.copy(loginUrl = v.trim(), allowedHosts = if (hostsTouched) plat.allowedHosts else HostMatcher.suggestFrom(plat.homeUrl, v.trim()))
            }, "Adresse de la page de connexion (facultative)")
            Field(plat.allowedHosts, { hostsTouched = true; p = plat.copy(allowedHosts = it) }, "Domaines autorisés pour le remplissage")
            Text("Le remplissage n'a lieu que sur ces domaines et leurs sous-domaines, en HTTPS.", style = MaterialTheme.typography.bodySmall)
            if (!homeOk) Warn("L'adresse d'accueil doit commencer par https://")
            if (homeOk && !homeCovered) Warn("Le domaine de l'adresse d'accueil n'est pas dans la liste autorisée.")
            if (!loginCovered) Warn("Le domaine de la page de connexion n'est pas dans la liste autorisée.")

            Text("Collection par défaut", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(PlatformPresets.COLLECTIONS, plat.defaultCollection.takeIf { it in PlatformPresets.COLLECTIONS }, { it }, allowDeselect = true) { p = plat.copy(defaultCollection = it ?: "") }
            Field(plat.defaultCollection, { p = plat.copy(defaultCollection = it) }, "Ou autre collection")

            SectionCard("Identifiants") {
                if (hasCreds && username.isBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null)
                        Text("  Enregistrés : ${remember(id) { c.vault.usernameHint(id) ?: "•••" }}")
                    }
                    TextButton(onClick = { revealStored() }) { Text("Afficher / modifier (déverrouillage)") }
                    Text("Ou saisissez de nouveaux identifiants pour les remplacer.", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = username, onValueChange = { username = it }, label = { Text("Identifiant ou e-mail") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text("Mot de passe") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showPassword) "Masquer" else "Afficher")
                        }
                    },
                )
                if (credsIncomplete) Text("Saisissez l'identifiant et le mot de passe (les deux sont nécessaires).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text("Code de validation (MFA, e-mail) : à saisir directement dans la page. Les connexions « Continuer avec Google » ne fonctionnent pas dans une vue intégrée : utilisez l'e-mail et le mot de passe du site.", style = MaterialTheme.typography.bodySmall)
                if (hasCreds) TextButton(onClick = {
                    c.vault.delete(id); hasCreds = false; username = ""; password = ""
                    toast(ctx, "Identifiants supprimés de l'appareil")
                }) { Text("Supprimer les identifiants enregistrés") }
            }

            LabeledSwitch("Valider automatiquement la connexion", plat.autoSubmit, "Après remplissage, appuie sur « Se connecter ». Désactivé : vous validez vous-même.") { p = plat.copy(autoSubmit = it) }
            LabeledSwitch("Version ordinateur du site", plat.desktopMode, "Utile pour certains lecteurs de cours ou laboratoires.") { p = plat.copy(desktopMode = it) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = valid, onClick = {
                    scope.launch { save(); nav.popBackStack() }
                }) { Text("Enregistrer") }
                FilledTonalButton(enabled = valid, onClick = {
                    scope.launch {
                        val savedId = save()
                        nav.popBackStack()
                        nav.go("browser/$savedId?url=${fr.mycopilot.app.ui.enc(plat.loginUrl.ifBlank { plat.homeUrl })}")
                    }
                }) { Text("Enregistrer et se connecter") }
            }
        }
        if (confirmDelete) ConfirmDialog(
            "Supprimer ce site ?",
            "Le site et ses identifiants chiffrés seront supprimés de l'appareil. Les vidéos de la vidéothèque sont conservées.",
            "Supprimer",
            onConfirm = {
                scope.launch {
                    c.vault.delete(id)
                    c.db.videos().detachPlatform(id)
                    c.db.videos().deletePlatform(plat)
                    nav.popBackStack()
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun Warn(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
        Text("  $text", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
