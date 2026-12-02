package fr.memovocal

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.memovocal.enregistrement.Enregistreur
import fr.memovocal.enregistrement.EtatEnregistreur
import fr.memovocal.ui.ecrans.EcranAccueil
import fr.memovocal.ui.ecrans.EcranDetail
import fr.memovocal.ui.ecrans.EcranEnregistrement
import fr.memovocal.ui.ecrans.EcranReglages
import fr.memovocal.ui.theme.ThemeMemoVocal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MainActivity : ComponentActivity() {

    /** Dernière intention reçue (lancement, notification…), consommée par la navigation. */
    private val intentions = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) intentions.value = intent
        setContent {
            ThemeMemoVocal {
                NavigationApp(intentions) { intentions.value = null }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.interfaceVisible = true
    }

    override fun onStop() {
        app.interfaceVisible = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intentions.value = intent
    }

    companion object {
        const val ACTION_OUVRIR_ENREGISTREMENT = "fr.memovocal.OUVRIR_ENREGISTREMENT"
        const val EXTRA_ID_ENREGISTREMENT = "fr.memovocal.ID_ENREGISTREMENT"
    }
}

private object Routes {
    const val ACCUEIL = "accueil"
    const val ENREGISTREMENT = "enregistrement"
    const val DETAIL = "detail/{id}"
    const val REGLAGES = "reglages"
    fun detail(id: String) = "detail/$id"
}

@Composable
private fun NavigationApp(intentions: StateFlow<Intent?>, consommer: () -> Unit) {
    val nav = rememberNavController()
    val intention by intentions.collectAsStateWithLifecycle()
    val termine by Enregistreur.termine.collectAsStateWithLifecycle()

    LaunchedEffect(intention) {
        val i = intention ?: return@LaunchedEffect
        val id = i.getStringExtra(MainActivity.EXTRA_ID_ENREGISTREMENT)
        when {
            id != null -> nav.navigate(Routes.detail(id)) { launchSingleTop = true }
            i.action == MainActivity.ACTION_OUVRIR_ENREGISTREMENT &&
                Enregistreur.etat.value is EtatEnregistreur.EnCours ->
                nav.navigate(Routes.ENREGISTREMENT) { launchSingleTop = true }
        }
        consommer()
    }

    // À la fin d'un enregistrement, on ouvre directement sa fiche.
    LaunchedEffect(termine) {
        val id = termine ?: return@LaunchedEffect
        Enregistreur.termine.value = null
        nav.navigate(Routes.detail(id)) {
            popUpTo(Routes.ACCUEIL)
            launchSingleTop = true
        }
    }

    NavHost(navController = nav, startDestination = Routes.ACCUEIL) {
        composable(Routes.ACCUEIL) {
            EcranAccueil(
                onOuvrir = { nav.navigate(Routes.detail(it)) },
                onEnregistrement = { nav.navigate(Routes.ENREGISTREMENT) { launchSingleTop = true } },
                onReglages = { nav.navigate(Routes.REGLAGES) },
            )
        }
        composable(Routes.ENREGISTREMENT) {
            EcranEnregistrement(onRetour = { nav.popBackStack(Routes.ACCUEIL, inclusive = false) })
        }
        composable(Routes.DETAIL, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entree ->
            EcranDetail(
                id = entree.arguments?.getString("id").orEmpty(),
                onRetour = { nav.popBackStack() },
                onReglages = { nav.navigate(Routes.REGLAGES) },
            )
        }
        composable(Routes.REGLAGES) {
            EcranReglages(onRetour = { nav.popBackStack() })
        }
    }
}
