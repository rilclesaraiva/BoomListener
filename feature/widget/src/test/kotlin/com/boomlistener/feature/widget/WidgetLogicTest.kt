// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {
    private val key = RefreshKey("a", "Как дела", "Shluzov", true, false, false)

    @Test
    fun `refreshes on the first state`() {
        assertTrue(shouldRefresh(null, key))
    }

    @Test
    fun `refreshes when the song or the play state changes`() {
        assertTrue(shouldRefresh(key, key.copy(isPlaying = false)))
        assertTrue(shouldRefresh(key, key.copy(uri = "b", title = "Outra")))
        assertTrue(shouldRefresh(key, key.copy(artist = "Outro")))
        assertTrue(shouldRefresh(key, key.copy(shuffle = true)))
        assertTrue(shouldRefresh(key, key.copy(favorite = true)))
    }

    @Test
    fun `does not refresh when nothing visible changed`() {
        assertFalse(shouldRefresh(key, key.copy()))
    }

    @Test
    fun `line joins title and artist like YouTube Music`() {
        assertEquals("тело (Remix Slowed) – lyneu", widgetLine("тело (Remix Slowed)", "lyneu"))
        assertEquals("Sem artista", widgetLine("Sem artista", null))
        assertEquals("Sem artista", widgetLine("Sem artista", "  "))
    }
}
