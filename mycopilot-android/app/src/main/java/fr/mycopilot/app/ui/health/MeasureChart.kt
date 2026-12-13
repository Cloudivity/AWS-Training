package fr.mycopilot.app.ui.health

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.Num
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

data class ChartPoint(val day: Long, val value: Double)

/** Couleur de la série : bleu validé (contraste, daltonisme) sur les cartes claires et sombres de l'application. */
@Composable
fun seriesColor(): Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF338CED) else Color(0xFF257DE0)

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Dates.FR)
private val shortDayYear = DateTimeFormatter.ofPattern("d MMM yyyy", Dates.FR)

/** « 3 déc. » cette année, « 3 déc. 2025 » sinon. */
fun shortDate(day: Long): String {
    val d = LocalDate.ofEpochDay(day)
    return d.format(if (d.year == Dates.today().year) shortDay else shortDayYear)
}

/** Pour les listes : « Aujourd'hui », « Hier », puis « 3 déc. » / « 3 déc. 2025 ». */
fun listDate(day: Long): String = when (Dates.todayEpoch() - day) {
    0L -> "Aujourd'hui"
    1L -> "Hier"
    else -> shortDate(day)
}

/** Graduations « rondes » (pas de 1, 2, 2,5 ou 5 × 10ⁿ) couvrant [min, max]. */
internal fun niceTicks(min: Double, max: Double, count: Int = 4): List<Double> {
    // Une seule valeur (ou toutes égales) : une marge de 10 % autour, pour qu'elle soit au milieu de l'échelle.
    val pad = if (max > min) 0.0 else abs(max).takeIf { it > 0 }?.times(0.1) ?: 1.0
    val lo = min - pad; val hi = max + pad
    val raw = (hi - lo) / (count - 1)
    val mag = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw }
    val start = floor(lo / step) * step
    val end = ceil(hi / step) * step
    return generateSequence(start) { it + step }.takeWhile { it <= end + step / 1000 }.toList()
}

/**
 * Courbe dans le temps, une seule échelle. Pour les analyses : la série (ligne et points) et l'intervalle de référence
 * (bande discrète et bornes en pointillés, nommées). Pour le poids : les pesées en points discrets et la moyenne sur
 * 7 jours en ligne ([average]). Un appui ou un glissement lit les valeurs à la date la plus proche ; la liste sous la
 * courbe donne toutes les valeurs sans la toucher.
 */
@Composable
fun MeasureChart(
    points: List<ChartPoint>,
    unit: String,
    description: String,
    modifier: Modifier = Modifier,
    average: List<ChartPoint>? = null,
    refLow: Double? = null,
    refHigh: Double? = null,
    decimals: Int = 2,
) {
    if (points.isEmpty()) return
    val series = seriesColor()
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.onSurface
    val inkSecondary = scheme.onSurfaceVariant
    val grid = scheme.outlineVariant.copy(alpha = 0.7f)
    // Anneau de séparation : la couleur réelle des cartes (SectionCard) sur le fond de l'écran.
    val ring = scheme.surfaceVariant.copy(alpha = 0.45f).compositeOver(scheme.background)
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(fontSize = 11.sp, color = inkSecondary)
    var selected by remember(points, average) { mutableStateOf<Int?>(null) }
    val days = remember(points, average) { (points.map { it.day } + (average?.map { it.day } ?: emptyList())).distinct().sorted() }
    fun valueText(v: Double) = if (unit.isBlank()) Num.format(v, decimals) else "${Num.format(v, decimals)} $unit"

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Lecture : la date choisie (ou la dernière), toutes les séries à cette date. La valeur d'abord.
        val day = days[selected ?: days.lastIndex]
        val p = points.lastOrNull { it.day == day }
        val a = average?.lastOrNull { it.day == day }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (average != null) {
                a?.let { Text(valueText(it.value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                Text(listOfNotNull("moyenne 7 j", p?.let { "pesée ${valueText(it.value)}" }, shortDate(day)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = inkSecondary)
            } else {
                p?.let { Text(valueText(it.value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                Text(shortDate(day), style = MaterialTheme.typography.bodySmall, color = inkSecondary)
            }
        }
        if (average != null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendKey(dot = true, color = inkSecondary.copy(alpha = 0.55f), label = "Pesées")
            LegendKey(dot = false, color = series, label = "Moyenne sur 7 jours")
        }

        Canvas(
            Modifier.fillMaxWidth().height(180.dp)
                .semantics { contentDescription = description }
                .pointerInput(days) {
                    detectTapGestures { o -> selected = nearest(o.x, size.width.toFloat(), days) }
                }
                .pointerInput(days) {
                    detectHorizontalDragGestures { change, _ -> selected = nearest(change.position.x, size.width.toFloat(), days) }
                },
        ) {
            val all = points.map { it.value } + (average?.map { it.value } ?: emptyList()) + listOfNotNull(refLow, refHigh)
            val ticks = niceTicks(all.min(), all.max())
            val yMin = ticks.first(); val yMax = ticks.last()
            val labels = ticks.map { measurer.measure(Num.format(it, 2), axisStyle) }
            val left = (labels.maxOf { it.size.width } + 8.dp.toPx())
            val right = size.width - 8.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 22.dp.toPx()
            val x0 = days.first(); val x1 = days.last()
            fun x(d: Long) = if (x1 == x0) (left + right) / 2 else left + (right - left) * (d - x0).toFloat() / (x1 - x0).toFloat()
            fun y(v: Double) = bottom - (bottom - top) * ((v - yMin) / (yMax - yMin).takeIf { it > 0 }.let { it ?: 1.0 }).toFloat()

            // Grille discrète et graduations.
            ticks.forEachIndexed { i, t ->
                val ty = y(t)
                drawLine(grid, Offset(left, ty), Offset(right, ty), strokeWidth = 1f)
                drawText(labels[i], topLeft = Offset(left - 6.dp.toPx() - labels[i].size.width, ty - labels[i].size.height / 2f))
            }
            // Dates : première et dernière (et celle du milieu s'il y a la place).
            val xLabels = listOf(x0, x1).distinct().map { it to measurer.measure(shortDate(it), axisStyle) }
            xLabels.forEachIndexed { i, (d, l) ->
                val lx = if (xLabels.size == 1) x(d) - l.size.width / 2f else if (i == 0) left else right - l.size.width
                drawText(l, topLeft = Offset(lx, bottom + 6.dp.toPx()))
            }

            // Intervalle de référence : bande légère, bornes en pointillés nommées.
            if (refLow != null || refHigh != null) {
                val bandTop = y(refHigh ?: yMax); val bandBottom = y(refLow ?: yMin)
                drawRect(ink.copy(alpha = 0.06f), topLeft = Offset(left, bandTop), size = Size(right - left, bandBottom - bandTop))
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                listOfNotNull(refHigh?.let { it to "max " }, refLow?.let { it to "min " }).forEach { (v, name) ->
                    val ry = y(v)
                    drawLine(inkSecondary, Offset(left, ry), Offset(right, ry), strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
                    val l = measurer.measure(name + Num.format(v, 3), axisStyle)
                    val gap = 2.dp.toPx()
                    val above = ry - l.size.height - gap
                    val below = ry + gap
                    // Au-dessus pour le max, en dessous pour le min, sauf si l'étiquette sortirait de la zone de tracé.
                    val ly = if (name == "max ") (if (above >= 0f) above else below) else (if (below + l.size.height <= bottom) below else above)
                    drawText(l, topLeft = Offset(right - l.size.width, ly))
                }
            }

            // Repère de lecture.
            selected?.let { i -> drawLine(inkSecondary, Offset(x(days[i]), top), Offset(x(days[i]), bottom), strokeWidth = 1f) }

            if (average != null) {
                // Pesées : points discrets ; moyenne : la ligne qui raconte la tendance.
                points.forEach { pt -> drawCircle(inkSecondary.copy(alpha = 0.55f), 3.dp.toPx(), Offset(x(pt.day), y(pt.value))) }
                drawSeries(average.map { Offset(x(it.day), y(it.value)) }, series, ring, dots = false)
            } else {
                drawSeries(points.map { Offset(x(it.day), y(it.value)) }, series, ring, dots = true)
            }
            selected?.let { i ->
                val d = days[i]
                val v = (average ?: points).lastOrNull { it.day == d }?.value ?: return@let
                drawCircle(ring, 6.dp.toPx(), Offset(x(d), y(v)))
                drawCircle(series, 4.dp.toPx(), Offset(x(d), y(v)))
            }
        }
    }
}

private fun nearest(px: Float, width: Float, days: List<Long>): Int {
    if (days.size == 1) return 0
    // Même projection que le tracé, à la marge gauche près : assez juste pour choisir la date la plus proche.
    val x0 = days.first(); val x1 = days.last()
    val d = x0 + ((px / width).coerceIn(0f, 1f) * (x1 - x0))
    return days.indices.minBy { abs(days[it] - d) }
}

private fun DrawScope.drawSeries(pts: List<Offset>, color: Color, ring: Color, dots: Boolean) {
    if (pts.size > 1) {
        val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val marks = if (dots) pts else listOf(pts.last())
    marks.forEach {
        drawCircle(ring, 6.dp.toPx(), it)
        drawCircle(color, 4.dp.toPx(), it)
    }
}

@Composable
private fun LegendKey(dot: Boolean, color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width = 16.dp, height = 8.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(width = 16.dp, height = 8.dp)) {
                if (dot) drawCircle(color, 3.dp.toPx(), center)
                else drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
