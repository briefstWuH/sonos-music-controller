package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.direct.DirectLocalStore
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.SonosAlarm
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.data.model.TrackInfo
import de.sonosmusiccontroller.app.data.repository.SonosRepository
import de.sonosmusiccontroller.app.ui.format.Formatters
import de.sonosmusiccontroller.app.ui.state.SonosViewModel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1And2FeaturesTest {

    // --- Phase 1 ---

    @Test
    fun searchHistoryUpdateAndRemoveTrimDeduplicateAndLimitTo15() {
        val initial = listOf("Jazz", "Rock", "Klassik")

        // Blank inputs are ignored
        assertEquals(initial, DirectLocalStore.updateSearchHistoryList(initial, "   "))

        // Trims and moves case-insensitive duplicate to front
        val deduplicated = DirectLocalStore.updateSearchHistoryList(initial, "  rock  ")
        assertEquals(listOf("rock", "Jazz", "Klassik"), deduplicated)

        // Respects max limit of 15
        var history = emptyList<String>()
        for (i in 1..20) {
            history = DirectLocalStore.updateSearchHistoryList(history, "Suche $i")
        }
        assertEquals(DirectLocalStore.MAX_SEARCH_HISTORY, history.size)
        assertEquals(15, history.size)
        assertEquals("Suche 20", history.first())
        assertEquals("Suche 6", history.last())

        // Case-insensitive removal and blank removal no-op
        assertEquals(history, DirectLocalStore.removeSearchHistoryItem(history, "   "))
        val removed = DirectLocalStore.removeSearchHistoryItem(history, "SUCHE 20")
        assertEquals(14, removed.size)
        assertEquals("Suche 19", removed.first())
    }

    @Test
    fun computeEndOfTrackSleepSecondsHandlesLiveNormalAndMinClamp() {
        // Live stream / unknown duration -> null
        assertNull(SonosViewModel.computeEndOfTrackSleepSeconds(durationSeconds = 0, positionSeconds = 12))
        assertNull(SonosViewModel.computeEndOfTrackSleepSeconds(durationSeconds = -5, positionSeconds = 0))

        // Normal remaining duration
        assertEquals(135, SonosViewModel.computeEndOfTrackSleepSeconds(durationSeconds = 200, positionSeconds = 65))

        // Clamped to minimum 5 seconds near/past end of track
        assertEquals(5, SonosViewModel.computeEndOfTrackSleepSeconds(durationSeconds = 200, positionSeconds = 198))
        assertEquals(5, SonosViewModel.computeEndOfTrackSleepSeconds(durationSeconds = 200, positionSeconds = 250))
    }

    @Test
    fun buildFavoriteFromStatusDistinguishesRadioAndTrackAndPreventsDuplicates() {
        // Empty / missing track -> null
        val emptyStatus = DeviceStatus(deviceId = "RINCON_1", currentTrack = null)
        assertNull(SonosRepository.buildFavoriteFromStatus(emptyStatus, emptyList()))

        val blankTitleStatus = DeviceStatus(
            deviceId = "RINCON_1",
            currentTrack = TrackInfo(title = "   ", uri = "soco://track-1"),
        )
        assertNull(SonosRepository.buildFavoriteFromStatus(blankTitleStatus, emptyList()))

        // Radio status -> kind = "radio"
        val radioStatus = DeviceStatus(
            deviceId = "RINCON_1",
            currentTrack = TrackInfo(
                title = "SWR3",
                artist = "Pop",
                source = "radio",
                uri = "x-sonosapi-stream:s24896",
                albumArtUrl = "https://example.com/swr3.png",
            ),
        )
        val radioFav = SonosRepository.buildFavoriteFromStatus(radioStatus, emptyList())
        assertNotNull(radioFav)
        assertEquals("radio", radioFav?.kind)
        assertEquals("custom", radioFav?.source)
        assertEquals("SWR3", radioFav?.title)
        assertEquals("x-sonosapi-stream:s24896", radioFav?.uri)
        assertTrue(radioFav?.playable == true)

        // Music track -> kind = "music_item"
        val musicStatus = DeviceStatus(
            deviceId = "RINCON_1",
            currentTrack = TrackInfo(
                title = "Bohemian Rhapsody",
                artist = "Queen",
                album = "A Night at the Opera",
                source = "amazon",
                uri = "soco://0ffffffftrack123?sid=201&sn=0",
            ),
        )
        val musicFav = SonosRepository.buildFavoriteFromStatus(musicStatus, emptyList())
        assertNotNull(musicFav)
        assertEquals("music_item", musicFav?.kind)
        assertEquals("Queen • A Night at the Opera", musicFav?.subtitle)
        assertEquals("amazon", musicFav?.service)

        // Duplicate protection by URI (case-insensitive)
        val existingWithUpperUri = listOf(
            FavoriteItem(
                id = "fav-1",
                title = "Anderer Titel",
                uri = "SOCO://0FFFFFFFTRACK123?SID=201&SN=0",
            )
        )
        assertNull(SonosRepository.buildFavoriteFromStatus(musicStatus, existingWithUpperUri))
    }

    // --- Phase 2 ---

    @Test
    fun clampVolumeToLimitAppliesBoundsAndClampsLimitRange() {
        // No limit
        assertEquals(80, SonosRepository.clampVolumeToLimit(volume = 80, maxLimit = null))
        assertEquals(100, SonosRepository.clampVolumeToLimit(volume = 120, maxLimit = null))
        assertEquals(0, SonosRepository.clampVolumeToLimit(volume = -5, maxLimit = null))

        // Limit 50 clamps 80 -> 50, leaves 30 -> 30
        assertEquals(50, SonosRepository.clampVolumeToLimit(volume = 80, maxLimit = 50))
        assertEquals(30, SonosRepository.clampVolumeToLimit(volume = 30, maxLimit = 50))

        // Limit itself is clamped to 10..100
        assertEquals(10, SonosRepository.clampVolumeToLimit(volume = 25, maxLimit = 3))
        assertEquals(100, SonosRepository.clampVolumeToLimit(volume = 110, maxLimit = 150))
    }

    @Test
    fun sonosSceneAndSonosAlarmJsonSerializationRoundtrip() {
        val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        val scene = SonosScene(
            id = "scene-morning",
            name = "Guten Morgen",
            iconName = "wb_sunny",
            targetDeviceIds = listOf("RINCON_1", "RINCON_2"),
            groupTargets = true,
            volumeByDeviceId = mapOf("RINCON_1" to 25, "RINCON_2" to 20),
            defaultVolume = 22,
            sourceKind = "radio",
            sourceId = "radio-1",
            sourceTitle = "SWR3",
            sourceUri = "https://stream.example.com/swr3.mp3",
            sleepTimerMinutes = 45,
            ledState = true,
        )
        val encodedScene = json.encodeToString(SonosScene.serializer(), scene)
        val decodedScene = json.decodeFromString(SonosScene.serializer(), encodedScene)
        assertEquals(scene, decodedScene)

        val alarm = SonosAlarm(
            id = "17",
            startLocalTime = "06:30:00",
            duration = "00:45:00",
            recurrence = "WEEKDAYS",
            enabled = true,
            roomUuid = "RINCON_1",
            programUri = "x-sonosapi-stream:s12345",
            programMetaData = "<DIDL-Lite/>",
            playMode = "SHUFFLE",
            volume = 30,
            includeLinkedZones = true,
        )
        val encodedAlarm = json.encodeToString(SonosAlarm.serializer(), alarm)
        val decodedAlarm = json.decodeFromString(SonosAlarm.serializer(), encodedAlarm)
        assertEquals(alarm, decodedAlarm)
    }

    @Test
    fun formatAlarmRecurrenceAndTimeFormatAllExpectedCases() {
        assertEquals("Einmalig", Formatters.formatAlarmRecurrence("ONCE"))
        assertEquals("Täglich", Formatters.formatAlarmRecurrence("DAILY"))
        assertEquals("Werktags", Formatters.formatAlarmRecurrence("WEEKDAYS"))
        assertEquals("Wochenende", Formatters.formatAlarmRecurrence("WEEKENDS"))
        assertEquals("Mo, Di, Mi, Do, Fr", Formatters.formatAlarmRecurrence("ON_12345"))
        assertEquals("So, Sa", Formatters.formatAlarmRecurrence("ON_06"))
        assertEquals("—", Formatters.formatAlarmRecurrence(null))
        assertEquals("—", Formatters.formatAlarmRecurrence("  "))

        assertEquals("07:30", Formatters.formatAlarmTime("07:30:00"))
        assertEquals("—", Formatters.formatAlarmTime(null))
        assertEquals("—", Formatters.formatAlarmTime("   "))
    }
}
