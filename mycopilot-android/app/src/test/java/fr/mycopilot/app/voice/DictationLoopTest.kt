package fr.mycopilot.app.voice

import fr.mycopilot.app.voice.DictationLoop.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationLoopTest {
    private var clock = 0L
    private val loop = DictationLoop(now = { clock })

    @Test
    fun keepsListeningAfterEachSentenceAndStopsOnStopPhrase() {
        loop.start(onDeviceAvailable = true)
        assertEquals("appeler le garage" to Next.Listen, loop.onFinal("appeler le garage"))
        val (rest, next) = loop.onFinal("acheter du pain c'est tout")
        assertEquals("acheter du pain", rest)
        assertEquals(Next.Stop(StopReason.STOP_PHRASE), next)
    }

    @Test
    fun stopsAfterTwoSilencesInARowButASentenceResetsTheCount() {
        loop.start(onDeviceAvailable = false)
        assertEquals(Next.Listen, loop.onError(RecognizerErrors.SPEECH_TIMEOUT))
        loop.onFinal("une idée")
        assertEquals(Next.Listen, loop.onError(RecognizerErrors.NO_MATCH))
        assertEquals(Next.Stop(StopReason.SILENCE), loop.onError(RecognizerErrors.NO_MATCH))
    }

    @Test
    fun stopsAfterFifteenMinutes() {
        loop.start(onDeviceAvailable = false)
        clock += 14 * 60_000L
        assertEquals(Next.Listen, loop.onFinal("encore une chose").second)
        clock += 60_000L
        assertEquals(Next.Stop(StopReason.MAX_DURATION), loop.onFinal("et la dernière").second)
    }

    @Test
    fun fallsBackFromOnDeviceToStandardEngineOnceThenStops() {
        loop.start(onDeviceAvailable = true)
        assertTrue(loop.onDevice)
        assertEquals(Next.SwitchToStandardEngine, loop.onError(RecognizerErrors.LANGUAGE_NOT_SUPPORTED))
        assertFalse(loop.onDevice)
        assertEquals(Next.Stop(StopReason.UNAVAILABLE), loop.onError(RecognizerErrors.LANGUAGE_UNAVAILABLE))
        assertTrue(StopReason.UNAVAILABLE.fallback)
    }

    @Test
    fun busyRecognizerIsRetriedAFewTimesAndPermissionStopsImmediately() {
        loop.start(onDeviceAvailable = false)
        assertEquals(Next.Retry(400), loop.onError(RecognizerErrors.RECOGNIZER_BUSY))
        assertEquals(Next.Retry(800), loop.onError(RecognizerErrors.RECOGNIZER_BUSY))
        assertEquals(Next.Retry(1200), loop.onError(RecognizerErrors.CLIENT))
        assertEquals(Next.Stop(StopReason.ERROR), loop.onError(RecognizerErrors.CLIENT))
        loop.start(onDeviceAvailable = false)
        assertEquals(Next.Stop(StopReason.PERMISSION), loop.onError(RecognizerErrors.INSUFFICIENT_PERMISSIONS))
        assertEquals(Next.Stop(StopReason.NETWORK), loop.onError(RecognizerErrors.NETWORK))
    }
}
