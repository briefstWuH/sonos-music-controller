package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.system.QuickLaunchKind
import de.sonosmusiccontroller.app.system.WidgetHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetHelpersTest {

    @Test
    fun formatRoomHeaderHandlesNormalMutedAndNull() {
        assertEquals("Kein Lautsprecher", WidgetHelpers.formatRoomHeader(null, "Kein Lautsprecher"))
        assertEquals(
            "Wohnzimmer • 35%",
            WidgetHelpers.formatRoomHeader(
                DeviceStatus(deviceId = "d1", roomName = "Wohnzimmer", volume = 35, mute = false),
                "Kein Lautsprecher",
            ),
        )
        assertEquals(
            "Küche • Stumm",
            WidgetHelpers.formatRoomHeader(
                DeviceStatus(deviceId = "d2", roomName = "Küche", volume = 20, mute = true),
                "Kein Lautsprecher",
            ),
        )
        assertEquals(
            "Kein Lautsprecher • 10%",
            WidgetHelpers.formatRoomHeader(
                DeviceStatus(deviceId = "d3", roomName = " ", volume = 10, mute = false),
                "Kein Lautsprecher",
            ),
        )
    }

    @Test
    fun formatRoomLineShowsOfflineMutedOrVolume() {
        assertEquals("Offline", WidgetHelpers.formatRoomLine(DeviceInfo(id = "1", name = "Bad", online = false, volume = 40)))
        assertEquals("Stumm", WidgetHelpers.formatRoomLine(DeviceInfo(id = "2", name = "Flur", online = true, volume = 40, mute = true)))
        assertEquals("42%", WidgetHelpers.formatRoomLine(DeviceInfo(id = "3", name = "Wohnzimmer", online = true, volume = 42)))
    }

    @Test
    fun computeProgressAndTrackTimesClampCorrectly() {
        assertEquals(0, WidgetHelpers.computeProgress(30, 0))
        assertEquals(500, WidgetHelpers.computeProgress(90, 180))
        assertEquals(1000, WidgetHelpers.computeProgress(999, 180))
        assertEquals(0, WidgetHelpers.computeProgress(-10, 180))

        assertEquals("1:30" to "3:00", WidgetHelpers.formatTrackTimes(90, 180))
        assertEquals("Live" to "", WidgetHelpers.formatTrackTimes(45, 0))
    }

    @Test
    fun sleepPresetMatchingFollowsActiveBuckets() {
        assertTrue(WidgetHelpers.isSleepPresetActive(null, 0))
        assertTrue(WidgetHelpers.isSleepPresetActive(0, 0))
        assertFalse(WidgetHelpers.isSleepPresetActive(900, 0))

        assertTrue(WidgetHelpers.isSleepPresetActive(900, 15))
        assertTrue(WidgetHelpers.isSleepPresetActive(600, 15))
        assertFalse(WidgetHelpers.isSleepPresetActive(900, 30))

        assertTrue(WidgetHelpers.isSleepPresetActive(1800, 30))
        assertTrue(WidgetHelpers.isSleepPresetActive(1200, 30))
        assertFalse(WidgetHelpers.isSleepPresetActive(1800, 60))

        assertTrue(WidgetHelpers.isSleepPresetActive(3600, 60))
        assertTrue(WidgetHelpers.isSleepPresetActive(2400, 60))
    }

    @Test
    fun buildQuickLaunchEntriesPrioritizesQuickTilesAndDeduplicates() {
        val favorites = listOf(
            FavoriteItem(id = "f1", title = "Chill", kind = "music_item", isQuickTile = false, playable = true, itemId = "a1"),
            FavoriteItem(id = "f2", title = "Morgenmix", kind = "music_item", isQuickTile = true, playable = true, itemId = "a2"),
            FavoriteItem(id = "f3", title = "SWR3", kind = "radio", uri = "http://stream.example/swr3", playable = true),
            FavoriteItem(id = "f4", title = "Gesperrt", kind = "music_item", playable = false, itemId = "a3"),
        )
        val stations = listOf(
            RadioStation(id = "r1", name = "SWR3 Duplikat", streamUrl = "HTTP://stream.example/swr3"),
            RadioStation(id = "r2", name = "DLF", streamUrl = "http://stream.example/dlf", genre = "News"),
            RadioStation(id = "r3", name = "WDR2", streamUrl = "http://stream.example/wdr2"),
        )

        val entries = WidgetHelpers.buildQuickLaunchEntries(favorites, stations, limit = 6)
        assertEquals(listOf("Morgenmix", "Chill", "SWR3", "DLF", "WDR2"), entries.map { it.title })
        assertEquals(QuickLaunchKind.FAVORITE, entries[0].kind)
        assertEquals(QuickLaunchKind.RADIO, entries[2].kind)
        assertEquals(QuickLaunchKind.RADIO, entries[3].kind)
        assertEquals("News", entries[3].subtitle)
    }

    @Test
    fun selectDisplayRoomsOrdersSelectedOnlineCoordinatorFirst() {
        val devices = listOf(
            DeviceInfo(id = "off", name = "Keller", online = false, isCoordinator = true),
            DeviceInfo(id = "mem", name = "Bad", online = true, isCoordinator = false),
            DeviceInfo(id = "coord2", name = "Arbeitszimmer", online = true, isCoordinator = true),
            DeviceInfo(id = "coord1", name = "Küche", online = true, isCoordinator = true),
            DeviceInfo(id = "sel", name = "Wohnzimmer", online = true, isCoordinator = false),
        )

        val selected = WidgetHelpers.selectDisplayRooms(devices, selectedDeviceId = "sel", limit = 4)
        assertEquals(listOf("sel", "coord2", "coord1", "mem"), selected.map { it.id })
    }
}
