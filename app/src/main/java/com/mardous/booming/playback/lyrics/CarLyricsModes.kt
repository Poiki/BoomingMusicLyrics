package com.mardous.booming.playback.lyrics

/** The two independent car lyrics surfaces: the display title and the session artwork. */
internal data class CarLyricsModes(
    val title: Boolean = false,
    val artwork: Boolean = false
) {
    val isEnabled: Boolean
        get() = title || artwork
}

internal data class CarLyricsTextOverride(
    val primary: String,
    val secondary: String?
)
