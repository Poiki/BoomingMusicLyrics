package com.mardous.booming.playback.lyrics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLyricsModesTest {
    @Test
    fun `either surface enables the lyrics overlay`() {
        assertFalse(CarLyricsModes().isEnabled)
        assertTrue(CarLyricsModes(title = true).isEnabled)
        assertTrue(CarLyricsModes(artwork = true).isEnabled)
        assertTrue(CarLyricsModes(title = true, artwork = true).isEnabled)
    }
}
