package com.mardous.booming.playback.lyrics

/** Resolves overlays against the current song even before transition listeners have run. */
internal class CarLyricsOverlayState<Artwork>(private val placeholder: Artwork) {
    var modes = CarLyricsModes()
        set(value) {
            if (field == value) return
            field = value
            clear()
        }
    private var mediaId: String? = null
    private var presentation: Resolved<Artwork>? = null

    fun publish(mediaId: String, artwork: Artwork?, text: CarLyricsTextOverride? = null) {
        this.mediaId = mediaId
        presentation = Resolved(artwork, text)
    }

    fun resolve(currentMediaId: String?): Resolved<Artwork> {
        if (currentMediaId == null || !modes.isEnabled) return Resolved(null)
        val current = presentation?.takeIf { currentMediaId == mediaId }
        return Resolved(
            artwork = if (modes.artwork) current?.artwork ?: placeholder else null,
            text = if (modes.title) current?.text else null
        )
    }

    fun clear() {
        mediaId = null
        presentation = null
    }

    data class Resolved<Artwork>(val artwork: Artwork?, val text: CarLyricsTextOverride? = null)
}
