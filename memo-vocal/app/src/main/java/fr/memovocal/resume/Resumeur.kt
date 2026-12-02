package fr.memovocal.resume

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.http.StreamResponse
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.InternalServerException
import com.anthropic.errors.NotFoundException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.helpers.BetaMessageAccumulator
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import fr.memovocal.util.Formats
import java.io.Closeable
import kotlin.coroutines.cancellation.CancellationException

/** Erreur de résumé, avec un message lisible par l'utilisateur. */
class ErreurResume(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Rédige le résumé d'une transcription avec Claude (API Anthropic), en streaming :
 * le texte s'affiche au fur et à mesure de sa génération.
 */
class Resumeur(cleApi: String, urlBase: String? = null) : Closeable {

    data class Resultat(val texte: String, val modele: String, val tronque: Boolean)

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(cleApi)
        .apply { if (urlBase != null) baseUrl(urlBase) }
        .build()

    @Volatile
    private var fluxEnCours: StreamResponse<BetaRawMessageStreamEvent>? = null

    @Volatile
    private var ferme = false

    fun resumer(
        titre: String,
        dureeMs: Long,
        langue: String,
        transcription: String,
        format: FormatResume,
        estAnnule: () -> Boolean = { false },
        surTexte: (String) -> Unit = {},
    ): Resultat {
        val parametres = parametres(titre, dureeMs, langue, transcription, format)
        val accumulateur = BetaMessageAccumulator.create()
        val texte = StringBuilder()
        try {
            client.beta().messages().createStreaming(parametres).use { flux ->
                fluxEnCours = flux
                if (ferme) throw CancellationException("Résumé annulé")
                val evenements = flux.stream().iterator()
                while (evenements.hasNext()) {
                    if (estAnnule()) throw CancellationException("Résumé annulé")
                    val evenement = evenements.next()
                    accumulateur.accumulate(evenement)
                    evenement.contentBlockDelta()
                        .flatMap { it.delta().text() }
                        .ifPresent { delta ->
                            texte.append(delta.text())
                            surTexte(texte.toString())
                        }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (ferme || estAnnule()) throw CancellationException("Résumé annulé")
            throw traduire(e)
        } finally {
            fluxEnCours = null
        }

        val message = accumulateur.message()
        val raisonArret = message.stopReason().orElse(null)
        if (raisonArret == BetaStopReason.REFUSAL) {
            // Réponse partielle éventuelle à ignorer : elle n'est pas fiable.
            throw ErreurResume("Claude a refusé de résumer ce contenu.")
        }
        // Texte final : tous les blocs de texte (une éventuelle reprise par un modèle
        // de secours continue le texte déjà produit).
        val final = message.content()
            .mapNotNull { bloc -> bloc.text().orElse(null)?.text() }
            .joinToString("")
            .trim()
            .ifEmpty { texte.toString().trim() }
        if (final.isEmpty()) throw ErreurResume("Claude n'a renvoyé aucun texte. Réessayez.")
        return Resultat(
            texte = final,
            modele = message.model().asString(),
            tronque = raisonArret == BetaStopReason.MAX_TOKENS,
        )
    }

    /** Annule un résumé en cours (depuis un autre thread) et libère le client. */
    override fun close() {
        ferme = true
        runCatching { fluxEnCours?.close() }
        runCatching { client.close() }
    }

    private fun traduire(e: Exception): ErreurResume {
        val message = when (e) {
            is UnauthorizedException -> "Clé API refusée. Vérifiez la clé Anthropic dans les réglages."
            is PermissionDeniedException -> "Cette clé API n'a pas accès au modèle demandé."
            is NotFoundException -> "Modèle Claude introuvable pour cette clé API."
            is RateLimitException -> "Trop de requêtes envoyées à Claude. Réessayez dans une minute."
            is InternalServerException ->
                if (e.statusCode() == 529) {
                    "Claude est surchargé. Réessayez dans quelques minutes."
                } else {
                    "Le service Claude est momentanément indisponible. Réessayez plus tard."
                }
            is BadRequestException -> "Requête refusée par l'API Anthropic : ${e.message}"
            is AnthropicServiceException ->
                if (e.statusCode() == 402) "Crédit API Anthropic insuffisant." else "Erreur de l'API Anthropic (${e.statusCode()})."
            is AnthropicIoException -> "Pas de connexion à Internet, ou connexion interrompue."
            else -> "Erreur pendant le résumé : ${e.message ?: e.javaClass.simpleName}"
        }
        return ErreurResume(message, e)
    }

    companion object {
        const val MODELE = "claude-opus-5-5"

        private val CONSIGNES_SYSTEME = """
            Tu résumes des enregistrements audio pour la personne qui les a faits.

            Tu reçois une transcription produite automatiquement, hors ligne, par un petit modèle de
            reconnaissance vocale. Elle n'a pas de vraie ponctuation, elle est découpée aux pauses et
            contient des erreurs de reconnaissance : mots mal entendus, homophones, noms propres déformés.
            Reconstitue le sens le plus probable à partir du contexte, mais n'invente aucun fait, chiffre,
            nom ou décision qui ne soit pas dans l'enregistrement. Si un passage important est
            incompréhensible, signale-le brièvement au lieu de deviner.

            Mise en forme : Markdown simple uniquement — titres de section commençant par « ## »,
            listes à puces commençant par « - », gras avec **…**. Pas de tableau, pas de titre
            principal. Commence directement par le contenu du résumé, sans phrase d'introduction
            ni commentaire sur ton travail.
        """.trimIndent()

        fun messageUtilisateur(
            titre: String,
            dureeMs: Long,
            langue: String,
            transcription: String,
            format: FormatResume,
        ): String = buildString {
            appendLine("<enregistrement>")
            appendLine("Titre : $titre")
            appendLine("Durée : ${Formats.dureeLongue(dureeMs)}")
            appendLine("Langue parlée : $langue")
            appendLine("</enregistrement>")
            appendLine()
            appendLine("<transcription>")
            appendLine(transcription.trim())
            appendLine("</transcription>")
            appendLine()
            appendLine(format.consigne)
            append("Rédige le résumé en $langue.")
        }

        fun parametres(
            titre: String,
            dureeMs: Long,
            langue: String,
            transcription: String,
            format: FormatResume,
        ): MessageCreateParams = MessageCreateParams.builder()
            .model(MODELE)
            .maxTokens(64_000L)
            .system(CONSIGNES_SYSTEME)
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
            // Si les filtres de sécurité refusent la requête, l'API la relance sur un modèle de secours.
            .addBeta("server-side-fallback-2026-07-01")
            .fallbacksDefault()
            .addUserMessage(messageUtilisateur(titre, dureeMs, langue, transcription, format))
            .build()
    }
}
