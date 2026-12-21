package com.francoestaile.fotosfaceis.burst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BurstTest {
    @Test
    fun `burst session json round trip`() {
        val session = BurstSession("s1", 1000L, "traseira", 4032, 3024, 90, false, 750L)
        val json = Json.encodeToString(session)
        val back = Json.decodeFromString<BurstSession>(json)
        assertEquals(session, back)
    }

    @Test
    fun `slow capture adjusts interval without overlap`() {
        val adjusted = BurstScheduling.adjustedInterval(750L, 1200L)
        assertEquals(1200L, adjusted)
        assertFalse(BurstScheduling.scheduleNext(0L, 100L, 750L, 1200L) < 250L)
    }

    @Test
    fun `limit enforces count and safety space`() {
        assertEquals(20, BurstScheduling.limitByCount(20, 1024L * 1024 * 1024))
        assertEquals(150, BurstScheduling.limitByCount(500, 1024L * 1024 * 1024))
        assertEquals(0, BurstScheduling.limitByCount(20, 32L * 1024 * 1024))
    }

    @Test
    fun `failure tolerant schedule repeats target interval`() {
        val first = BurstScheduling.scheduleNext(1000L, 1750L, 750L, 750L)
        assertEquals(750L, first)
    }
}
