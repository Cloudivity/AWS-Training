package fr.mycopilot.app.ui.video

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.PlatformEntity
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.data.db.VideoStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.security.BiometricGate
import fr.mycopilot.app.security.CredentialVault
import fr.mycopilot.app.security.HostMatcher
import fr.mycopilot.app.security.findActivity
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.enc
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.video.AutofillScripts
import fr.mycopilot.app.video.VideoOpen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Hôtes d'identification tiers qui refusent les vues web intégrées : on propose le navigateur externe. */
private val BLOCKED_SSO_HOSTS = listOf("accounts.google.com", "appleid.apple.com")

private suspend fun WebView.eval(js: String): String? = suspendCancellableCoroutine { cont ->
    evaluateJavascript(js) { if (cont.isActive) cont.resume(it) }
}

private fun desktopUserAgent(default: String): String {
    val chrome = Regex("Chrome/([\\d.]+)").find(default)?.groupValues?.get(1) ?: "131.0.0.0"
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
}

private enum class LoginState { NONE, LOCKED, NO_CREDENTIALS, FILLED, RETRY_BLOCKED, OUTSIDE }

/**
 * Site de formation intégré (VID-03) : vue web avec session persistante (cookies), lecture des cours
 * sur le site d'origine, remplissage des identifiants chiffrés uniquement sur les domaines autorisés.
 * Aucun téléchargement de contenu, aucun contournement de restriction (VID-02).
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(nav: NavController, platformId: Long, videoId: Long?, startUrl: String?) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember { ctx.findActivity() }

    var platform by remember { mutableStateOf<PlatformEntity?>(null) }
    var video by remember { mutableStateOf<VideoEntity?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var pageGen by remember { mutableIntStateOf(0) }
    var loginState by remember { mutableStateOf(LoginState.NONE) }
    var submitLog by remember { mutableStateOf(listOf<Pair<Long, String>>()) }
    var ssoNotice by remember { mutableStateOf<String?>(null) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var menu by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var crashed by remember { mutableStateOf(false) }
    var webGen by remember { mutableIntStateOf(0) }
    val online = remember { VideoOpen.isOnline(ctx) }

    LaunchedEffect(platformId, videoId) {
        platform = if (platformId > 0) c.db.videos().platform(platformId) else null
        video = videoId?.let { c.db.videos().get(it) }
        video?.let { v ->
            c.db.videos().savePosition(v.id, v.positionMs, if (v.status == VideoStatus.A_VOIR) VideoStatus.EN_COURS else v.status)
        }
        loaded = true
    }

    val allowedHosts = remember(platform) { platform?.let { HostMatcher.parse(it.allowedHosts) } ?: emptyList() }
    val hasCredentials = remember(platform, loginState) { platform?.let { c.vault.has(it.id) } == true }

    fun isAllowed(url: String?) = platform != null && HostMatcher.isAutofillAllowed(url, allowedHosts)

    /** Remplit le formulaire de la page courante. Les secrets ne quittent jamais cette fonction. */
    fun fill(kind: String) {
        val wv = webView ?: return
        val p = platform ?: return
        val url = wv.url
        if (!isAllowed(url)) { loginState = LoginState.OUTSIDE; return }
        val creds = c.vault.load(p.id) ?: run { loginState = LoginState.NO_CREDENTIALS; return }
        val now = System.currentTimeMillis()
        // Pas de boucle ni de verrouillage de compte : au plus deux validations automatiques (identifiant puis
        // mot de passe) en deux minutes, et jamais deux fois la même étape.
        val recent = submitLog.filter { now - it.first < 120_000 }
        val blocked = p.autoSubmit && (recent.size >= 2 || recent.any { it.second == kind })
        val submit = p.autoSubmit && !blocked
        val script = AutofillScripts.fill(creds.username, creds.password, submit, allowUserOnly = kind == "user")
        wv.evaluateJavascript(script) { raw ->
            val res = VideoOpen.decodeJs(raw)
            val filled = res?.optBoolean("pass") == true || res?.optBoolean("user") == true
            if (res?.optBoolean("submitted") == true) submitLog = recent + (System.currentTimeMillis() to kind)
            loginState = when {
                blocked -> LoginState.RETRY_BLOCKED
                filled -> LoginState.FILLED
                else -> loginState
            }
            if (filled) scope.launch {
                if (res?.optBoolean("pass") == true) c.db.videos().markLogin(p.id)
                c.db.history().insert(
                    HistoryEntity(entityType = "platform", entityId = p.id, automatic = true,
                        text = "Identifiants remplis sur ${HostMatcher.hostOf(url)} (${CredentialVault.mask(creds.username)})"),
                )
            }
        }
    }

    fun unlockThenFill(kind: String) {
        val act = activity ?: return
        BiometricGate.authenticate(act, "Connexion à ${platform?.name.orEmpty()}", "Déverrouillez pour utiliser vos identifiants") { ok, msg ->
            if (ok) { c.vaultLock.markUnlocked(); fill(kind) }
            msg?.let { toast(ctx, it) }
        }
    }

    // Détection périodique du formulaire de connexion (pages classiques et applications monopages).
    LaunchedEffect(pageGen, webView, platform) {
        val wv = webView ?: return@LaunchedEffect
        if (platform == null) return@LaunchedEffect
        val done = mutableSetOf<String>()
        var i = 0
        while (true) {
            delay(if (i < 6) 700 else 2500); i++
            val url = wv.url
            val det = VideoOpen.decodeJs(wv.eval(AutofillScripts.DETECT)) ?: continue
            val kind = when {
                det.optBoolean("pass") -> "pass"
                det.optBoolean("user") && AutofillScripts.looksLikeLoginUrl(url) -> "user"
                else -> null
            }
            if (kind == null) {
                if (loginState == LoginState.LOCKED || loginState == LoginState.NO_CREDENTIALS) loginState = LoginState.NONE
                continue
            }
            if (kind in done) continue
            when {
                !isAllowed(url) -> loginState = LoginState.OUTSIDE
                !c.vault.has(platform!!.id) -> loginState = LoginState.NO_CREDENTIALS
                c.vaultLock.isUnlocked() -> { done += kind; fill(kind) }
                else -> loginState = LoginState.LOCKED
            }
        }
    }

    fun exitFullscreen() {
        customCallback?.onCustomViewHidden()
        customView = null; customCallback = null
    }

    DisposableEffect(Unit) {
        onDispose { CookieManager.getInstance().flush() }
    }

    BackHandler {
        when {
            customView != null -> exitFullscreen()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> nav.popBackStack()
        }
    }

    if (!loaded) return
    val p = platform
    val initialUrl = remember(loaded) {
        startUrl?.ifBlank { null } ?: video?.markerUrl ?: video?.url ?: p?.lastUrl ?: p?.homeUrl
    }

    // Plein écran du lecteur du site : fenêtre dédiée sans barres système ; la vue web reste active dessous.
    customView?.let { cv ->
        Dialog(
            onDismissRequest = { exitFullscreen() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
        ) {
            val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
            LaunchedEffect(dialogWindow) {
                dialogWindow?.let { w ->
                    WindowCompat.getInsetsController(w, w.decorView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { cv.also { (it.parent as? ViewGroup)?.removeView(it) } }, modifier = Modifier.fillMaxSize())
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(title.ifBlank { p?.name ?: "Navigateur" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val secure = currentUrl?.startsWith("https://") == true
                        Icon(if (secure) Icons.Default.Lock else Icons.Default.Warning, null, Modifier.size(12.dp),
                            tint = if (secure) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        Text(" " + (HostMatcher.hostOf(currentUrl) ?: ""), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Default.Close, "Fermer") } },
            actions = {
                IconButton(enabled = canGoBack, onClick = { webView?.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Page précédente") }
                IconButton(onClick = { webView?.reload() }) { Icon(Icons.Default.Refresh, "Recharger") }
                IconButton(onClick = {
                    val wv = webView ?: return@IconButton
                    val url = wv.url ?: return@IconButton
                    scope.launch {
                        val pos = VideoOpen.decodeJs(wv.eval(AutofillScripts.VIDEO_POSITION))
                        val sec = pos?.optDouble("t", 0.0)?.toLong() ?: 0L
                        val dur = pos?.optDouble("d", 0.0)?.toLong()?.takeIf { it > 0 }
                        val v = video
                        if (v != null) {
                            val marker = listOfNotNull(title.ifBlank { null }?.take(60), sec.takeIf { it > 0 }?.let { Dates.formatTimecode(it * 1000) }).joinToString(" – ")
                            val updated = v.copy(
                                markerUrl = url, manualMarker = marker.ifBlank { v.manualMarker },
                                positionMs = if (sec > 0) sec * 1000 else v.positionMs, durationSec = v.durationSec ?: dur,
                                status = if (v.status == VideoStatus.A_VOIR) VideoStatus.EN_COURS else v.status, lastOpenedAt = System.currentTimeMillis(),
                            )
                            c.db.videos().upsert(updated); video = updated
                            toast(ctx, "Repère enregistré : ${marker.ifBlank { "page actuelle" }}")
                        } else {
                            nav.go("videoEdit/0?url=${enc(url)}&title=${enc(title)}&platformId=${p?.id ?: 0}&collection=${enc(p?.defaultCollection)}")
                        }
                    }
                }) { Icon(if (video != null) Icons.Default.BookmarkAdd else Icons.Default.LibraryAdd, if (video != null) "Enregistrer un repère" else "Ajouter à la vidéothèque") }
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Plus") }
                DropdownMenu(menu, { menu = false }) {
                    if (video != null) DropdownMenuItem(text = { Text("Ajouter cette page comme nouvelle vidéo") }, onClick = {
                        menu = false
                        nav.go("videoEdit/0?url=${enc(webView?.url)}&title=${enc(title)}&platformId=${p?.id ?: 0}&collection=${enc(p?.defaultCollection)}")
                    })
                    if (p != null && hasCredentials) DropdownMenuItem(text = { Text("Remplir mes identifiants") }, onClick = {
                        menu = false
                        if (c.vaultLock.isUnlocked()) fill(if (AutofillScripts.looksLikeLoginUrl(webView?.url)) "user" else "pass") else unlockThenFill("pass")
                    })
                    if (p != null) DropdownMenuItem(text = { Text(if (p.desktopMode) "Version mobile du site" else "Version ordinateur du site") }, onClick = {
                        menu = false
                        scope.launch {
                            val updated = p.copy(desktopMode = !p.desktopMode)
                            c.db.videos().upsertPlatform(updated); platform = updated
                            webView?.settings?.userAgentString = if (updated.desktopMode) desktopUserAgent(WebSettings.getDefaultUserAgent(ctx)) else null
                            webView?.reload()
                        }
                    })
                    if (p != null) DropdownMenuItem(text = { Text("Paramètres et identifiants du site") }, onClick = { menu = false; nav.go("platformEdit/${p.id}") })
                    DropdownMenuItem(text = { Text("Ouvrir dans le navigateur") }, onClick = {
                        menu = false
                        webView?.url?.let { u -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
                    })
                    DropdownMenuItem(text = { Text("Se déconnecter des sites intégrés") }, onClick = { menu = false; confirmLogout = true })
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth())
            LoginBanner(
                state = loginState, platform = p, hasCredentials = hasCredentials,
                onUnlock = { unlockThenFill(if (AutofillScripts.looksLikeLoginUrl(webView?.url)) "user" else "pass") },
                onConfigure = { p?.let { nav.go("platformEdit/${it.id}") } },
                onDismiss = { loginState = LoginState.NONE },
            )
            when {
                !online -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("Hors connexion : ce site de formation nécessite internet. Les vidéos locales restent lisibles depuis la vidéothèque.")
                }
                initialUrl == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text("Aucune adresse à ouvrir.") }
                crashed -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("La page s'est arrêtée de manière inattendue.")
                    Button(onClick = { crashed = false; webGen++ }) { Text("Recharger") }
                }
                else -> key(webGen) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    mediaPlaybackRequiresUserGesture = true // aucun autoplay imposé
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    setSupportMultipleWindows(false)
                                    javaScriptCanOpenWindowsAutomatically = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    safeBrowsingEnabled = true
                                    saveFormData = false
                                    if (p?.desktopMode == true) userAgentString = desktopUserAgent(WebSettings.getDefaultUserAgent(context))
                                }
                                CookieManager.getInstance().setAcceptCookie(true)
                                // Connexions unifiées (Teachable, AWS Builder ID…) : cookies tiers nécessaires.
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                setDownloadListener { _, _, _, _, _ ->
                                    toast(context, "Téléchargement non pris en charge : le contenu reste sur le site d'origine.")
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        val uri = request.url
                                        val scheme = uri.scheme?.lowercase()
                                        if (scheme == "http" || scheme == "https") {
                                            val host = uri.host?.lowercase()
                                            if (request.isForMainFrame && BLOCKED_SSO_HOSTS.any { host == it }) {
                                                ssoNotice = uri.toString(); return true
                                            }
                                            return false
                                        }
                                        // mailto:, intent:, applications tierces : hors de la vue intégrée.
                                        runCatching {
                                            val intent = if (scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                                                addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null
                                            } else Intent(Intent.ACTION_VIEW, uri)
                                            context.startActivity(intent)
                                        }
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                        currentUrl = url
                                        if (loginState == LoginState.FILLED || loginState == LoginState.OUTSIDE) loginState = LoginState.NONE
                                    }

                                    override fun onPageFinished(view: WebView, url: String?) {
                                        currentUrl = url
                                        canGoBack = view.canGoBack()
                                        pageGen++
                                        val pl = platform
                                        if (pl != null && url != null && HostMatcher.isAutofillAllowed(url, allowedHosts) && !AutofillScripts.looksLikeLoginUrl(url)) {
                                            scope.launch { c.db.videos().saveLastUrl(pl.id, url) }
                                        }
                                    }

                                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                        currentUrl = url
                                        canGoBack = view.canGoBack()
                                    }

                                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                        (view.parent as? ViewGroup)?.removeView(view)
                                        view.destroy()
                                        if (webView === view) webView = null
                                        crashed = true
                                        return true
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                                    override fun onReceivedTitle(view: WebView, t: String?) { title = t.orEmpty() }
                                    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                                        customView = view; customCallback = callback
                                    }
                                    override fun onHideCustomView() { customView = null; customCallback = null }
                                    override fun onPermissionRequest(request: PermissionRequest) {
                                        // Lecture protégée (Widevine) autorisée uniquement pour les domaines du site configuré.
                                        val host = request.origin?.host
                                        val wanted = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                                        if (wanted.isNotEmpty() && HostMatcher.matches(host, allowedHosts)) request.grant(wanted.toTypedArray())
                                        else request.deny()
                                    }
                                }
                                webView = this
                                loadUrl(initialUrl)
                            }
                        },
                        onRelease = { wv ->
                            wv.url?.let { u -> platform?.let { pl -> if (HostMatcher.isAutofillAllowed(u, allowedHosts) && !AutofillScripts.looksLikeLoginUrl(u)) c.appScope.launch { c.db.videos().saveLastUrl(pl.id, u) } } }
                            wv.stopLoading()
                            wv.destroy()
                            if (webView === wv) webView = null
                        },
                    )
                }
            }
        }
    }

    ssoNotice?.let { url ->
        AlertDialog(
            onDismissRequest = { ssoNotice = null },
            title = { Text("Connexion externe non disponible ici") },
            text = {
                Text(
                    "Ce fournisseur (Google, Apple…) refuse les connexions dans une application intégrée. " +
                        "Utilisez l'e-mail et le mot de passe propres au site de formation (vous pouvez en définir un depuis votre compte), " +
                        "ou ouvrez le site dans votre navigateur.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ssoNotice = null
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webView?.url ?: url))) }
                }) { Text("Ouvrir dans le navigateur") }
            },
            dismissButton = { TextButton(onClick = { ssoNotice = null }) { Text("Rester ici") } },
        )
    }

    if (confirmLogout) ConfirmDialog(
        "Se déconnecter ?",
        "Les sessions (cookies et stockage) de tous les sites intégrés sont effacées. Vos identifiants enregistrés sont conservés.",
        "Se déconnecter",
        onConfirm = {
            confirmLogout = false
            CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush() }
            WebStorage.getInstance().deleteAllData()
            webView?.clearCache(false)
            submitLog = emptyList()
            p?.homeUrl?.let { webView?.loadUrl(it) }
            toast(ctx, "Sessions effacées")
        },
        onDismiss = { confirmLogout = false },
    )
}

@Composable
private fun LoginBanner(
    state: LoginState,
    platform: PlatformEntity?,
    hasCredentials: Boolean,
    onUnlock: () -> Unit,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (platform == null || state == LoginState.NONE) return
    val (text, action) = when (state) {
        LoginState.LOCKED -> "Formulaire de connexion détecté." to ("Déverrouiller et remplir" to onUnlock)
        LoginState.NO_CREDENTIALS -> "Enregistrez vos identifiants pour vous connecter automatiquement." to ("Enregistrer" to onConfigure)
        LoginState.FILLED -> (if (platform.autoSubmit) "Identifiants remplis, connexion en cours…" else "Identifiants remplis : validez la connexion dans la page.") to null
        LoginState.RETRY_BLOCKED -> "La connexion n'a pas abouti. Vérifiez la page (code de validation, mot de passe modifié ?)." to ("Modifier mes identifiants" to onConfigure)
        LoginState.OUTSIDE -> "Page hors des domaines autorisés : identifiants non remplis." to null
        LoginState.NONE -> return
    }
    if (state == LoginState.LOCKED && !hasCredentials) return
    Surface(color = if (state == LoginState.RETRY_BLOCKED || state == LoginState.OUTSIDE) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Key, null, Modifier.size(18.dp))
            Text(text, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            action?.let { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
            IconButton(onClick = onDismiss, Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Masquer", Modifier.size(16.dp)) }
        }
    }
}
