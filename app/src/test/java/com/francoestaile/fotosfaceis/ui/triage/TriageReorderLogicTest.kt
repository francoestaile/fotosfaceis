package com.francoestaile.fotosfaceis.ui.triage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TriageReorderLogicTest {
    @Test
    fun `discard removes only middle item and keeps order`() {
        val ids = listOf(1L, 2L, 3L, 4L)
        assertEquals(listOf(1L, 3L, 4L), TriageReorderLogic.discard(ids, 2L))
    }

    @Test
    fun `undo restores original position`() {
        val original = listOf(1L, 2L, 3L, 4L)
        val discarded = TriageReorderLogic.discard(original, 2L)
        assertEquals(original, TriageReorderLogic.undo(discarded, original, 2L))
    }

    @Test
    fun `rapid discard preserves remaining unique items`() {
        val result = TriageReorderLogic.rapidDiscard(listOf(1L, 2L, 3L, 4L), listOf(2L, 4L))
        assertEquals(listOf(1L, 3L), result)
        assertEquals(result.size, result.toSet().size)
    }

    @Test
    fun `refilter maintains stable order`() {
        val ids = listOf(1L, 2L, 3L, 4L)
        assertEquals(listOf(2L, 4L), TriageReorderLogic.refilter(ids, setOf(2L, 4L), setOf(1L, 3L), 1))
        assertEquals(listOf(1L, 3L), TriageReorderLogic.refilter(ids, setOf(2L, 4L), setOf(1L, 3L), 2))
    }
}
