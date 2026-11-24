package com.neurocompass.app.ui.voice

import com.neurocompass.app.core.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {
    @Test
    fun `segments ajoutes en lignes ou a la suite`() {
        assertEquals("Appeler le plombier", VoiceText.append("", "  appeler   le plombier ", newLine = true))
        assertEquals("Appeler le plombier\nIdée pour le DAT-G", VoiceText.append("Appeler le plombier", "idée pour le DAT-G", newLine = true))
        assertEquals("Préparer la réunion avec Paul", VoiceText.append("Préparer la réunion", "Avec Paul", newLine = false))
        assertEquals("Fini. Ensuite", VoiceText.append("Fini.", "ensuite", newLine = false))
        assertEquals("Inchangé", VoiceText.append("Inchangé", "   ", newLine = true))
    }

    @Test
    fun `decoupage d'une dictee en taches`() {
        assertEquals(listOf("Appeler le plombier", "Réserver le restaurant"), VoiceText.toTaskTitles("penser à appeler le plombier et réserver le restaurant"))
        assertEquals(listOf("Envoyer le devis", "Relire la note"), VoiceText.toTaskTitles("Envoyer le devis. Relire la note."))
        assertEquals(listOf("Acheter pain et lait"), VoiceText.toTaskTitles("acheter pain et lait"))
        assertTrue(VoiceText.toTaskTitles("   ").isEmpty())
    }
}

private class FakeEngine : SpeechEngine {
    var events: SpeechEvents? = null
    var starts = 0
    var stops = 0
    var cancels = 0
    var destroyed = false
    var downloads = 0
    override fun start(events: SpeechEvents) { this.events = events; starts++ }
    override fun stop() { stops++ }
    override fun cancel() { cancels++ }
    override fun destroy() { destroyed = true }
    override fun downloadModel() { downloads++ }
}

class DictationControllerTest {
    private val engines = mutableListOf<FakeEngine>()
    private val onDeviceFlags = mutableListOf<Boolean>()
    private val controller = DictationController { onDevice -> onDeviceFlags += onDevice; FakeEngine().also { engines += it } }
    private val segments = mutableListOf<String>()

    @Test
    fun `ecoute continue jusqu'a ce que l'utilisateur termine`() {
        controller.start(onDevice = true) { segments += it }
        val e = engines.single()
        assertEquals(listOf(true), onDeviceFlags)
        assertTrue(controller.state is DictationState.Listening)
        e.events!!.onPartial("appeler le")
        assertEquals("appeler le", (controller.state as DictationState.Listening).partial)
        e.events!!.onFinal("appeler le plombier")
        assertEquals("l'écoute reprend après une phrase", 2, e.starts)
        e.events!!.onFinal("réserver le restaurant")
        controller.finish()
        assertEquals(1, e.stops)
        e.events!!.onFinal("et le pain")
        assertEquals(listOf("appeler le plombier", "réserver le restaurant", "et le pain"), segments)
        assertEquals(DictationState.Idle, controller.state)
        assertEquals("pas de reprise après Terminer", 3, e.starts)
    }

    @Test
    fun `deux silences consecutifs arretent l'ecoute sans erreur si du texte a ete dicte`() {
        controller.start(onDevice = true) { segments += it }
        val e = engines.single()
        e.events!!.onFinal("une idée")
        e.events!!.onError(SpeechErrors.NO_MATCH)
        assertEquals("un silence : on réécoute", 3, e.starts)
        e.events!!.onError(SpeechErrors.SPEECH_TIMEOUT)
        assertEquals(DictationState.Idle, controller.state)
    }

    @Test
    fun `rien entendu du tout`() {
        controller.start(onDevice = true) { segments += it }
        val e = engines.single()
        e.events!!.onError(SpeechErrors.NO_MATCH)
        e.events!!.onError(SpeechErrors.NO_MATCH)
        val s = controller.state as DictationState.Problem
        assertTrue(s.message.contains("rien entendu"))
        controller.dismissProblem()
        assertEquals(DictationState.Idle, controller.state)
    }

    @Test
    fun `francais hors ligne absent - telechargement et proposition en ligne`() {
        controller.start(onDevice = true) { segments += it }
        val e = engines.single()
        e.events!!.onError(SpeechErrors.LANGUAGE_UNAVAILABLE)
        assertEquals(1, e.downloads)
        val s = controller.state as DictationState.Problem
        assertTrue(s.canUseOnline)
        controller.start(onDevice = false) { segments += it }
        assertTrue(engines.first().destroyed)
        assertEquals(listOf(true, false), onDeviceFlags)
        assertEquals(false, (controller.state as DictationState.Listening).onDevice)
    }

    @Test
    fun `annuler et liberer`() {
        controller.start(onDevice = true) { segments += it }
        val e = engines.single()
        controller.cancel()
        assertEquals(1, e.cancels)
        assertEquals(DictationState.Idle, controller.state)
        e.events!!.onFinal("trop tard")
        assertEquals("un résultat après annulation n'est pas relancé", 1, e.starts)
        controller.release()
        assertTrue(e.destroyed)
    }
}
