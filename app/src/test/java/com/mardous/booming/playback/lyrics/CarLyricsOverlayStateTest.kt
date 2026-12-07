package com.mardous.booming.playback.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarLyricsOverlayStateTest {
    private val state = CarLyricsOverlayState("loading card")
    private val text = CarLyricsTextOverride("Current line", "Next line")

    @Test
    fun `lyrics display text belongs only to the matching song in lyrics mode`() {
        state.modes = BOTH
        state.publish("first", null, text)
        assertEquals(text, state.resolve("first").text)
        assertNull(state.resolve("second").text)
        state.modes = CarLyricsModes()
        assertNull(state.resolve("first").text)
    }

    @Test
    fun `title and artwork surfaces are independent`() {
        state.modes = CarLyricsModes(title = true)
        state.publish("first", "lyrics card", text)
        assertEquals(CarLyricsOverlayState.Resolved<String>(null, text), state.resolve("first"))

        state.modes = CarLyricsModes(artwork = true)
        state.publish("first", "lyrics card", text)
        assertEquals(CarLyricsOverlayState.Resolved("lyrics card", null), state.resolve("first"))
    }

    @Test
    fun `transition keeps a card surface before the transition callbacks run`() {
        state.modes = BOTH
        state.publish("first", "first card")
        assertEquals("loading card", state.resolve("second").artwork)
    }

    @Test
    fun `late artwork cannot replace the current lyrics presentation`() {
        state.modes = BOTH
        state.publish("second", "second card")
        state.publish("first", "late first card")
        assertEquals("loading card", state.resolve("second").artwork)
    }

    @Test
    fun `first artwork render uses a placeholder without flashing the album`() {
        state.modes = BOTH
        state.publish("first", null)
        assertEquals("loading card", state.resolve("first").artwork)
    }

    @Test
    fun `reopening lyrics discards the previous mode card`() {
        state.modes = BOTH
        state.publish("first", "lyrics card")
        state.modes = CarLyricsModes()
        state.modes = BOTH
        assertEquals("loading card", state.resolve("first").artwork)
        state.publish("first", "updated lyrics")
        assertEquals("updated lyrics", state.resolve("first").artwork)
    }

    @Test
    fun `disabling the mode restores the source artwork`() {
        state.modes = BOTH
        state.publish("first", "lyrics card")
        state.modes = CarLyricsModes()
        assertNull(state.resolve("first").artwork)
        state.modes = BOTH
        assertEquals("loading card", state.resolve("first").artwork)
    }

    @Test
    fun `empty timeline has no overlay and clearing retains the selected surface`() {
        state.modes = BOTH
        state.publish("first", "first card")
        assertNull(state.resolve(null).artwork)
        state.clear()
        assertEquals("loading card", state.resolve("first").artwork)
    }

    private companion object {
        val BOTH = CarLyricsModes(title = true, artwork = true)
    }
}
