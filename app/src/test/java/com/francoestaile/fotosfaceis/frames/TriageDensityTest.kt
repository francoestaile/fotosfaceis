package com.francoestaile.fotosfaceis.frames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TriageDensityTest {
    @Test
    fun `densities have requested windows and limits`() {
        assertEquals(1_000_000L, TriageDensity.FEW.windowUs)
        assertEquals(500_000L, TriageDensity.NORMAL.windowUs)
        assertEquals(250_000L, TriageDensity.MANY.windowUs)
        assertEquals(300, TriageDensity.MANY.candidateLimit)
    }

    @Test
    fun `irregular timestamps are grouped without crash`() {
        val times = listOf(0L, 10_000L, 700_000L, 1_100_000L, 2_000_000L, 3_050_000L)
        val normal = TriageLogic.timestampsByDensity(times, TriageDensity.NORMAL)
        val many = TriageLogic.timestampsByDensity(times, TriageDensity.MANY)
        assertTrue(normal.isNotEmpty())
        assertTrue(many.isNotEmpty())
    }

    @Test
    fun `minimum candidate count is nine`() {
        val result = TriageLogic.minimumCandidateCount(listOf(1L, 2L, 3L))
        assertEquals(9, result.size)
    }

    @Test
    fun `density switch reuses existing points up to new limit`() {
        assertEquals(120, TriageLogic.reusedCandidateCount(300, TriageDensity.FEW))
        assertEquals(180, TriageLogic.reusedCandidateCount(300, TriageDensity.NORMAL))
        assertEquals(300, TriageLogic.reusedCandidateCount(300, TriageDensity.MANY))
    }
}
