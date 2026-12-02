package fr.memovocal.resume

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ResumeurTest {

    private lateinit var serveur: MockWebServer

    @Before
    fun demarrer() {
        serveur = MockWebServer().apply { start() }
    }

    @After
    fun arreter() {
        serveur.shutdown()
    }

    private fun sse(vararg evenements: Pair<String, String>): MockResponse = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setBody(evenements.joinToString("") { (type, donnees) -> "event: $type\ndata: $donnees\n\n" })

    private fun debut(modele: String = "claude-opus-5-5") = "message_start" to
        """{"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"$modele","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":120,"output_tokens":1}}}"""

    private fun texte(index: Int, t: String) = "content_block_delta" to
        """{"type":"content_block_delta","index":$index,"delta":{"type":"text_delta","text":${Json.encodeToString(String.serializer(), t)}}}"""

    private fun fin(raison: String) = arrayOf(
        "message_delta" to """{"type":"message_delta","delta":{"stop_reason":"$raison","stop_sequence":null},"usage":{"output_tokens":42}}""",
        "message_stop" to """{"type":"message_stop"}""",
    )

    private fun resumer(resumeur: Resumeur, recus: MutableList<String> = mutableListOf()) = resumeur.resumer(
        titre = "Réunion budget",
        dureeMs = 185_000,
        langue = "français",
        transcription = "Bonjour à tous.\nOn valide le budget.",
        format = FormatResume.REUNION,
        surTexte = { recus += it },
    )

    @Test
    fun `resume en streaming et requete conforme`() {
        serveur.enqueue(
            sse(
                debut(),
                "content_block_start" to """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}""",
                "content_block_delta" to """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"abc"}}""",
                "content_block_stop" to """{"type":"content_block_stop","index":0}""",
                "content_block_start" to """{"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}""",
                texte(1, "## Objet\n"),
                texte(1, "Validation du **budget**."),
                "content_block_stop" to """{"type":"content_block_stop","index":1}""",
                *fin("end_turn"),
            )
        )
        val recus = mutableListOf<String>()
        val resultat = Resumeur("sk-ant-test", serveur.url("/").toString()).use { resumer(it, recus) }

        assertEquals("## Objet\nValidation du **budget**.", resultat.texte)
        assertEquals("claude-opus-5-5", resultat.modele)
        assertFalse(resultat.tronque)
        assertEquals(listOf("## Objet\n", "## Objet\nValidation du **budget**."), recus)

        val requete = serveur.takeRequest()
        assertTrue(requete.path!!.startsWith("/v1/messages"))
        // La clé saisie par l'utilisateur est transmise (en-tête x-api-key ou Authorization selon la version du SDK).
        assertTrue(
            requete.getHeader("x-api-key") == "sk-ant-test" ||
                requete.getHeader("Authorization") == "Bearer sk-ant-test"
        )
        assertTrue(requete.getHeader("anthropic-beta")!!.contains("server-side-fallback-2026-07-01"))
        val corps = Json.parseToJsonElement(requete.body.readUtf8()).jsonObject
        assertEquals("claude-opus-5-5", corps["model"]!!.jsonPrimitive.content)
        assertEquals("default", corps["fallbacks"]!!.jsonPrimitive.content)
        assertEquals("true", corps["stream"]!!.jsonPrimitive.content)
        assertEquals("medium", corps["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertTrue(corps["system"].toString().contains("n'invente aucun fait"))
        val message = corps["messages"]!!.jsonArray.single().jsonObject
        assertEquals("user", message["role"]!!.jsonPrimitive.content)
        val contenu = message["content"].toString()
        assertTrue(contenu.contains("On valide le budget."))
        assertTrue(contenu.contains("Actions à mener"))
        assertTrue(contenu.contains("Durée : 3 min 05 s"))
    }

    @Test
    fun `reponse coupee signalee comme tronquee`() {
        serveur.enqueue(
            sse(
                debut(),
                "content_block_start" to """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
                texte(0, "Début du résumé"),
                "content_block_stop" to """{"type":"content_block_stop","index":0}""",
                *fin("max_tokens"),
            )
        )
        val resultat = Resumeur("sk-ant-test", serveur.url("/").toString()).use { resumer(it) }
        assertTrue(resultat.tronque)
        assertEquals("Début du résumé", resultat.texte)
    }

    @Test
    fun `refus de Claude`() {
        serveur.enqueue(sse(debut(), *fin("refusal")))
        try {
            Resumeur("sk-ant-test", serveur.url("/").toString()).use { resumer(it) }
            fail("Une ErreurResume était attendue")
        } catch (e: ErreurResume) {
            assertEquals("Claude a refusé de résumer ce contenu.", e.message)
        }
    }

    @Test
    fun `cle API refusee`() {
        serveur.enqueue(
            MockResponse().setResponseCode(401).setHeader("Content-Type", "application/json").setBody(
                """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""
            )
        )
        try {
            Resumeur("sk-ant-mauvaise", serveur.url("/").toString()).use { resumer(it) }
            fail("Une ErreurResume était attendue")
        } catch (e: ErreurResume) {
            assertEquals("Clé API refusée. Vérifiez la clé Anthropic dans les réglages.", e.message)
        }
    }

    @Test
    fun `surcharge apres nouvelles tentatives`() {
        repeat(3) {
            serveur.enqueue(
                MockResponse().setResponseCode(529).setHeader("Content-Type", "application/json")
                    .setHeader("retry-after", "0").setBody(
                        """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""
                    )
            )
        }
        try {
            Resumeur("sk-ant-test", serveur.url("/").toString()).use { resumer(it) }
            fail("Une ErreurResume était attendue")
        } catch (e: ErreurResume) {
            assertEquals("Claude est surchargé. Réessayez dans quelques minutes.", e.message)
        }
    }
}
