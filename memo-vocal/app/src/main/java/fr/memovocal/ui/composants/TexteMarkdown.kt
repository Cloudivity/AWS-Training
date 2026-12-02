package fr.memovocal.ui.composants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Blocs reconnus dans le Markdown simple produit pour les résumés. */
sealed interface BlocMarkdown {
    data class Titre(val texte: String) : BlocMarkdown
    data class Puce(val texte: String, val niveau: Int) : BlocMarkdown
    data class Paragraphe(val texte: String) : BlocMarkdown
}

object Markdown {

    fun analyser(source: String): List<BlocMarkdown> {
        val blocs = mutableListOf<BlocMarkdown>()
        val paragraphe = StringBuilder()
        fun viderParagraphe() {
            if (paragraphe.isNotBlank()) blocs += BlocMarkdown.Paragraphe(paragraphe.toString().trim())
            paragraphe.clear()
        }
        for (ligneBrute in source.lines()) {
            val ligne = ligneBrute.trimEnd()
            val sansRetrait = ligne.trimStart()
            val retrait = ligne.length - sansRetrait.length
            when {
                sansRetrait.isEmpty() -> viderParagraphe()
                sansRetrait.startsWith("#") -> {
                    viderParagraphe()
                    blocs += BlocMarkdown.Titre(sansRetrait.trimStart('#').trim())
                }
                sansRetrait.startsWith("- ") || sansRetrait.startsWith("* ") || sansRetrait.startsWith("• ") -> {
                    viderParagraphe()
                    blocs += BlocMarkdown.Puce(sansRetrait.substring(2).trim(), if (retrait >= 2) 1 else 0)
                }
                Regex("^\\d+[.)] ").containsMatchIn(sansRetrait) -> {
                    viderParagraphe()
                    blocs += BlocMarkdown.Puce(sansRetrait, if (retrait >= 2) 1 else 0)
                }
                else -> {
                    if (paragraphe.isNotEmpty()) paragraphe.append(' ')
                    paragraphe.append(sansRetrait)
                }
            }
        }
        viderParagraphe()
        return blocs
    }

    /** Interprète **gras** et *italique* dans une ligne. */
    fun enLigne(texte: String): AnnotatedString = buildAnnotatedString {
        var i = 0
        while (i < texte.length) {
            when {
                texte.startsWith("**", i) && texte.indexOf("**", i + 2) > i + 2 -> {
                    val fin = texte.indexOf("**", i + 2)
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(texte.substring(i + 2, fin)) }
                    i = fin + 2
                }
                texte[i] == '*' && texte.indexOf('*', i + 1) > i + 1 && !texte.startsWith("**", i) -> {
                    val fin = texte.indexOf('*', i + 1)
                    withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) {
                        append(texte.substring(i + 1, fin))
                    }
                    i = fin + 1
                }
                else -> {
                    append(texte[i])
                    i++
                }
            }
        }
    }
}

@Composable
fun TexteMarkdown(source: String, modifier: Modifier = Modifier) {
    val blocs = remember(source) { Markdown.analyser(source) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocs.forEachIndexed { index, bloc ->
            when (bloc) {
                is BlocMarkdown.Titre -> Text(
                    Markdown.enLigne(bloc.texte),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (index == 0) 0.dp else 8.dp),
                )
                is BlocMarkdown.Puce -> Row(Modifier.padding(start = (bloc.niveau * 16).dp)) {
                    Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer8()
                    Text(Markdown.enLigne(bloc.texte), style = MaterialTheme.typography.bodyLarge)
                }
                is BlocMarkdown.Paragraphe -> Text(Markdown.enLigne(bloc.texte), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
