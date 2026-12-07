package com.mardous.booming.data.local.lyrics

import com.mardous.booming.data.local.lyrics.lrc.LrcLyricsParser
import com.mardous.booming.data.model.lyrics.LyricsActor
import org.junit.Assert.assertEquals
import org.junit.Test

class LrcLyricsParserTest {
    @Test
    fun `voice prefixes are removed from line and word synced text`() {
        val text = "[00:01.00]v1:Si estoy solo\n[00:03.00]V2: <00:03.00>tú <00:04.00>me acoges\n[00:05.00]M: Mi guía"
        val lines = LrcLyricsParser().parse(text, 10_000, true)!!.lines.filterNot { it.content.isEmpty }

        assertEquals(listOf("Si estoy solo", "tú me acoges", "Mi guía"), lines.map { it.content.content })
        assertEquals(listOf(LyricsActor.Voice1, LyricsActor.Voice2, LyricsActor.Male), lines.map { it.actor })
    }
}
