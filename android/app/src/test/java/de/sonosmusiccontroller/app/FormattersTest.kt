package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.ui.format.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {

    @Test
    fun formatDurationHandlesMinutesAndHours() {
        assertEquals("0:00", Formatters.formatDuration(0))
        assertEquals("0:00", Formatters.formatDuration(-5))
        assertEquals("3:07", Formatters.formatDuration(187))
        assertEquals("1:05:09", Formatters.formatDuration(3909))
    }

    @Test
    fun formatRemainingPrefixesMinus() {
        assertEquals("-2:15", Formatters.formatRemaining(135))
        assertEquals("-0:00", Formatters.formatRemaining(-1))
    }

    @Test
    fun formatBalanceReturnsGermanDirection() {
        assertEquals("Mitte", Formatters.formatBalance(0))
        assertEquals("L 35", Formatters.formatBalance(-35))
        assertEquals("R 40", Formatters.formatBalance(40))
    }

    @Test
    fun formatSleepTimerFormatsMinutesAndHours() {
        assertEquals("Aus", Formatters.formatSleepTimer(null))
        assertEquals("Aus", Formatters.formatSleepTimer(0))
        assertEquals("15 Min.", Formatters.formatSleepTimer(900))
        assertEquals("1 Std.", Formatters.formatSleepTimer(3600))
        assertEquals("1 Std. 30 Min.", Formatters.formatSleepTimer(5400))
    }

    @Test
    fun labelsTranslateCategoriesAndSources() {
        assertEquals("Amazon Music", Formatters.sourceLabel("amazon"))
        assertEquals("Radio", Formatters.sourceLabel("tunein"))
        assertEquals("Titel", Formatters.categoryLabel("tracks"))
        assertEquals("Playlists", Formatters.categoryLabel("playlists"))
        assertEquals("Album", Formatters.itemTypeLabel("album"))
    }
}
