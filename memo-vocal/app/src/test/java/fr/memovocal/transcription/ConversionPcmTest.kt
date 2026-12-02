package fr.memovocal.transcription

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ConversionPcmTest {

    @Test
    fun `mono inchange`() {
        val pcm = shortArrayOf(1, 2, 3)
        assertArrayEquals(pcm, ConversionPcm.versMono(pcm, 1))
    }

    @Test
    fun `stereo moyenne des canaux`() {
        val stereo = shortArrayOf(100, 300, -200, 200, Short.MAX_VALUE, Short.MAX_VALUE)
        assertArrayEquals(shortArrayOf(200, 0, Short.MAX_VALUE), ConversionPcm.versMono(stereo, 2))
    }

    @Test
    fun `flottants convertis et bornes`() {
        val stereo = floatArrayOf(0.5f, 0.5f, -2f, -2f, 0f, 1f)
        assertArrayEquals(
            shortArrayOf((0.5f * Short.MAX_VALUE).toInt().toShort(), (-Short.MAX_VALUE).toShort(), (0.5f * Short.MAX_VALUE).toInt().toShort()),
            ConversionPcm.flottantsVersMono(stereo, 2),
        )
    }
}
