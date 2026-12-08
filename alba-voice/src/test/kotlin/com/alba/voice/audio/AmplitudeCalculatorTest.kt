package com.alba.voice.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmplitudeCalculatorTest {

    @Test
    fun `silence measures zero`() {
        assertEquals(0f, AmplitudeCalculator.rmsLevel(ShortArray(512)), 0.0001f)
        assertEquals(0f, AmplitudeCalculator.peakLevel(ShortArray(512)), 0.0001f)
    }

    @Test
    fun `empty input measures zero`() {
        assertEquals(0f, AmplitudeCalculator.rmsLevel(ShortArray(0)), 0.0001f)
    }

    @Test
    fun `full scale signal measures near one`() {
        val samples = ShortArray(512) { Short.MAX_VALUE }
        assertEquals(1f, AmplitudeCalculator.rmsLevel(samples), 0.0001f)
        assertEquals(1f, AmplitudeCalculator.peakLevel(samples), 0.0001f)
    }

    @Test
    fun `louder input measures higher than quieter input`() {
        val quiet = ShortArray(512) { 1000 }
        val loud = ShortArray(512) { 20000 }
        assertTrue(AmplitudeCalculator.rmsLevel(loud) > AmplitudeCalculator.rmsLevel(quiet))
    }

    @Test
    fun `count limits how many samples are measured`() {
        val samples = ShortArray(512) { Short.MAX_VALUE }
        samples.fill(0, 256, 512)
        // Only the silent second half is counted.
        assertEquals(0f, AmplitudeCalculator.peakLevel(samples.copyOfRange(256, 512)), 0.0001f)
        assertTrue(AmplitudeCalculator.peakLevel(samples, 256) == 1f)
    }
}
