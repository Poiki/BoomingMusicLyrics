package com.mardous.booming.playback

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Test

class ImprovedShuffleOrderTest {
    @Test
    fun `a new queue starts at the selected item and still shuffles every item`() {
        val order = ImprovedShuffleOrder(0, 0, 42L).apply { playerIndex = 7 }
        val filled = order.cloneAndClear().cloneAndInsert(0, 20)

        assertEquals(7, filled.firstIndex)
        val visited = generateSequence(filled.firstIndex) {
            filled.getNextIndex(it).takeIf { next -> next != C.INDEX_UNSET }
        }.toList()
        assertEquals((0 until 20).toList(), visited.sorted())
    }
}
