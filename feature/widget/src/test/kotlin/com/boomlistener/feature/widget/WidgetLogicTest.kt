// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import com.boomlistener.core.player.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {
    private val key = RefreshKey("a", "Как дела", "Shluzov", true, false, RepeatMode.Off, false)

    @Test
    fun `bar at the start has no played line and keeps the rest`() {
        val g = barGeometry(300f, 0f)
        assertNull(g.playedEnd)
        assertNotNull(g.restStart)
        assertEquals(BarDims.THUMB_RADIUS, g.thumbX, 0.01f)
    }

    @Test
    fun `bar at the end has no rest line and hides the end dot`() {
        val g = barGeometry(300f, 1f)
        assertNotNull(g.playedEnd)
        assertNull(g.restStart)
        assertEquals(0f, g.dotAlpha, 0.01f)
        assertEquals(300f - BarDims.THUMB_RADIUS, g.thumbX, 0.01f)
    }

    @Test
    fun `gap around the thumb is the same on both sides`() {
        val g = barGeometry(300f, 0.4f)
        val before = g.thumbX - BarDims.THUMB_RADIUS - (g.playedEnd!! + BarDims.PLAYED_STROKE / 2)
        val after = (g.restStart!! - BarDims.TRACK_STROKE / 2) - (g.thumbX + BarDims.THUMB_RADIUS)
        assertEquals(BarDims.GAP, before, 0.01f)
        assertEquals(BarDims.GAP, after, 0.01f)
    }

    @Test
    fun `fraction out of range is clamped`() {
        assertEquals(barGeometry(300f, 1f).thumbX, barGeometry(300f, 3f).thumbX, 0.01f)
        assertEquals(barGeometry(300f, 0f).thumbX, barGeometry(300f, -1f).thumbX, 0.01f)
    }

    @Test
    fun `progress fraction handles unknown duration`() {
        assertEquals(0f, progressFraction(5_000, 0), 0f)
        assertEquals(0.5f, progressFraction(30_000, 60_000), 0.001f)
        assertEquals(1f, progressFraction(70_000, 60_000), 0f)
    }

    @Test
    fun `refresh on first state and on any visible change`() {
        assertTrue(shouldRefresh(null, key, 0, 0))
        assertTrue(shouldRefresh(key, key.copy(shuffle = true), 0, 100))
        assertTrue(shouldRefresh(key, key.copy(favorite = true), 0, 100))
        assertTrue(shouldRefresh(key, key.copy(uri = "b", title = "Outra"), 0, 100))
    }

    @Test
    fun `while playing refresh only after the progress interval`() {
        assertFalse(shouldRefresh(key, key, 0, PROGRESS_REFRESH_MS - 1))
        assertTrue(shouldRefresh(key, key, 0, PROGRESS_REFRESH_MS))
    }

    @Test
    fun `paused never refreshes by time`() {
        val paused = key.copy(isPlaying = false)
        assertFalse(shouldRefresh(paused, paused, 0, PROGRESS_REFRESH_MS * 10))
    }
}
