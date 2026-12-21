package com.francoestaile.fotosfaceis.data

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsKeysTest {

    @Test
    fun `defaults match addition requirements`() {
        val s = SettingsKeys.fromPreferences(preferencesOf())
        assertEquals(ResolutionOption.FHD_1080P, s.resolution)
        assertEquals(FpsOption.FPS_30, s.fps)
        assertEquals(QualityOption.HIGH, s.quality)
        assertFalse(s.mirrorSelfie)
        assertEquals(TimerOption.OFF, s.timer)
        assertEquals(MaxDurationOption.LIVRE, s.maxDuration)
        assertTrue(s.timerFeedback)
    }

    @Test
    fun `preferences map to settings and back`() {
        val prefs = mutablePreferencesOf(
            SettingsKeys.resolution to ResolutionOption.UHD_4K.name,
            SettingsKeys.fps to FpsOption.FPS_60.name,
            SettingsKeys.quality to QualityOption.MAX.name,
            SettingsKeys.mirrorSelfie to true,
            SettingsKeys.timer to TimerOption.S10.name,
            SettingsKeys.maxDuration to MaxDurationOption.S30.name,
            SettingsKeys.timerFeedback to false,
        )
        val s = SettingsKeys.fromPreferences(prefs)
        assertEquals(ResolutionOption.UHD_4K, s.resolution)
        assertEquals(FpsOption.FPS_60, s.fps)
        assertEquals(QualityOption.MAX, s.quality)
        assertTrue(s.mirrorSelfie)
        assertEquals(TimerOption.S10, s.timer)
        assertEquals(MaxDurationOption.S30, s.maxDuration)
        assertFalse(s.timerFeedback)
    }

    @Test
    fun `invalid stored names fall back to defaults`() {
        val prefs = preferencesOf(
            SettingsKeys.resolution to "8K",
            SettingsKeys.fps to "120",
            SettingsKeys.quality to "Ultra",
            SettingsKeys.timer to "7s",
            SettingsKeys.maxDuration to "999",
        )
        val s = SettingsKeys.fromPreferences(prefs)
        assertEquals(ResolutionOption.FHD_1080P, s.resolution)
        assertEquals(FpsOption.FPS_30, s.fps)
        assertEquals(QualityOption.HIGH, s.quality)
        assertEquals(TimerOption.OFF, s.timer)
        assertEquals(MaxDurationOption.LIVRE, s.maxDuration)
    }

    @Test
    fun `timer and duration options expose expected seconds`() {
        assertEquals(listOf(0, 3, 5, 10), TimerOption.entries.map { it.seconds })
        assertEquals(listOf(null, 15, 30, 60), MaxDurationOption.entries.map { it.seconds })
        assertEquals(listOf(30, 60), FpsOption.entries.map { it.fps })
        assertEquals(listOf(1080, 2160), ResolutionOption.entries.map { it.shortSide })
    }
}
