package fr.memovocal.ui.composants

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Barres verticales représentant les niveaux sonores récents (le plus récent à droite). */
@Composable
fun FormeOnde(
    niveaux: List<Float>,
    couleur: Color,
    modifier: Modifier = Modifier,
    nombreBarres: Int = 60,
) {
    Canvas(modifier) {
        val pas = size.width / nombreBarres
        val largeur = (pas * 0.6f).coerceAtLeast(1f)
        val minimum = 3.dp.toPx()
        val recents = niveaux.takeLast(nombreBarres)
        val decalage = nombreBarres - recents.size
        for (i in 0 until nombreBarres) {
            val niveau = if (i >= decalage) recents[i - decalage] else 0f
            val hauteur = (niveau * size.height).coerceAtLeast(minimum)
            val x = i * pas + (pas - largeur) / 2
            drawRoundRect(
                color = if (i >= decalage) couleur else couleur.copy(alpha = 0.25f),
                topLeft = Offset(x, (size.height - hauteur) / 2),
                size = Size(largeur, hauteur),
                cornerRadius = CornerRadius(largeur / 2, largeur / 2),
            )
        }
    }
}
