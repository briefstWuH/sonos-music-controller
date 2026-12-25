package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.direct.AppBackupManager
import de.sonosmusiccontroller.app.data.direct.RadioBrowserClient
import de.sonosmusiccontroller.app.data.model.AppBackupPayload
import de.sonosmusiccontroller.app.data.model.ConfiguredSpeaker
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.NfcTagAction
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.system.CallPauseStateMachine
import de.sonosmusiccontroller.app.system.CallTransition
import de.sonosmusiccontroller.app.system.NfcSonosHelper
import de.sonosmusiccontroller.app.system.SimpleCallState
import de.sonosmusiccontroller.app.ui.format.Formatters
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Phase3And4FeaturesTest {

    // --- Phase 3: RadioBrowserClient & Formatters ---

    @Test
    fun radioBrowserSearchStationsSendsQueryParamsUserAgentAndFiltersInvalidEntries() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setBody(
                    """
                    [
                      {
                        "stationuuid": "uuid-1",
                        "name": "  Bayern 3  ",
                        "url": "https://fallback.example.com/b3.mp3",
                        "url_resolved": "https://resolved.example.com/b3.mp3",
                        "favicon": "https://example.com/b3.png",
                        "countrycode": "DE",
                        "tags": "pop,rock",
                        "codec": "MP3",
                        "bitrate": 128,
                        "votes": 500
                      },
                      {
                        "stationuuid": "uuid-blank-name",
                        "name": "   ",
                        "url_resolved": "https://resolved.example.com/noname.mp3"
                      },
                      {
                        "stationuuid": "uuid-bad-url",
                        "name": "Ungültiger Stream",
                        "url": "ftp://invalid.example.com/stream.mp3",
                        "url_resolved": ""
                      }
                    ]
                    """.trimIndent()
                )
            )

            val client = RadioBrowserClient(
                baseClient = OkHttpClient(),
                baseUrls = listOf(server.url("/").toString()),
            )
            val stations = client.searchStations(
                query = "Bayern",
                countryCode = "de",
                tag = "pop",
                limit = 25,
            )

            val req = server.takeRequest()
            assertEquals("SonosMusicController-Android/1.0", req.getHeader("User-Agent"))
            assertEquals("/json/stations/search", req.requestUrl?.encodedPath)
            assertEquals("Bayern", req.requestUrl?.queryParameter("name"))
            assertEquals("DE", req.requestUrl?.queryParameter("countrycode"))
            assertEquals("pop", req.requestUrl?.queryParameter("tag"))
            assertEquals("25", req.requestUrl?.queryParameter("limit"))

            assertEquals(1, stations.size)
            assertEquals("uuid-1", stations[0].stationUuid)
            assertEquals("Bayern 3", stations[0].name)
            assertEquals("https://resolved.example.com/b3.mp3", stations[0].streamUrl)
            assertEquals("MP3", stations[0].codec)
            assertEquals(128, stations[0].bitrate)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun radioBrowserGetTopStationsSupportsCountryCodeAndGlobalTop() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val stationJson = """
                [{"stationuuid":"u1","name":"Top FM","url_resolved":"https://stream.example.com/top.mp3","bitrate":192}]
            """.trimIndent()
            server.enqueue(MockResponse().setBody(stationJson))
            server.enqueue(MockResponse().setBody(stationJson))

            val client = RadioBrowserClient(
                baseClient = OkHttpClient(),
                baseUrls = listOf(server.url("/").toString()),
            )

            val withCountry = client.getTopStations(countryCode = "de", limit = 15)
            val reqWithCountry = server.takeRequest()
            assertEquals("/json/stations/bycountrycodeexact/DE", reqWithCountry.requestUrl?.encodedPath)
            assertEquals("15", reqWithCountry.requestUrl?.queryParameter("limit"))
            assertEquals(1, withCountry.size)

            val globalTop = client.getTopStations(countryCode = null, limit = 20)
            val reqGlobal = server.takeRequest()
            assertEquals("/json/stations/topvote/20", reqGlobal.requestUrl?.encodedPath)
            assertEquals(1, globalTop.size)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun radioBrowserFallsBackOnHttp500AndThrowsNetworkIoWhenAllMirrorsFail() = runTest {
        val mirror1 = MockWebServer()
        val mirror2 = MockWebServer()
        mirror1.start()
        mirror2.start()
        try {
            mirror1.enqueue(MockResponse().setResponseCode(500).setBody("Internal Server Error"))
            mirror2.enqueue(
                MockResponse().setBody(
                    """[{"stationuuid":"m2","name":"Mirror 2 FM","url_resolved":"https://stream.example.com/m2.aac"}]"""
                )
            )

            val client = RadioBrowserClient(
                baseClient = OkHttpClient(),
                baseUrls = listOf(mirror1.url("/").toString(), mirror2.url("/").toString()),
            )

            val result = client.searchStations(query = "Mirror")
            assertEquals(1, result.size)
            assertEquals("Mirror 2 FM", result[0].name)

            // Both mirrors fail -> SonosApiException with NETWORK_IO
            mirror1.enqueue(MockResponse().setResponseCode(503))
            mirror2.enqueue(MockResponse().setResponseCode(500))
            try {
                client.searchStations(query = "Fail")
                fail("Expected SonosApiException with NETWORK_IO")
            } catch (ex: SonosApiException) {
                assertEquals("NETWORK_IO", ex.code)
            }
        } finally {
            mirror1.shutdown()
            mirror2.shutdown()
        }
    }

    @Test
    fun formattersFormatBitrateAndLocalLibrarySourceLabel() {
        assertEquals("MP3 • 128 kbit/s", Formatters.formatBitrate("mp3", 128))
        assertEquals("AAC", Formatters.formatBitrate("aac", 0))
        assertEquals("192 kbit/s", Formatters.formatBitrate(null, 192))
        assertEquals("", Formatters.formatBitrate("  ", 0))
        assertEquals("Musikbibliothek", Formatters.sourceLabel("local_library"))
    }

    // --- Phase 4: AppBackupManager, NfcSonosHelper, CallPauseStateMachine ---

    @Test
    fun appBackupManagerRoundtripSanitizesRejectsUnsupportedVersionAndExcludesTokens() {
        val manager = AppBackupManager()
        val payload = AppBackupPayload(
            backupVersion = AppBackupManager.CURRENT_BACKUP_VERSION,
            exportedAt = "2026-01-01T10:00:00Z",
            configuredSpeakers = listOf(
                ConfiguredSpeaker(ipAddress = "192.0.2.10", customName = "Wohnzimmer"),
                ConfiguredSpeaker(ipAddress = "999.0.0.1", customName = "Ungültig"),
            ),
            customFavorites = listOf(
                FavoriteItem(id = "fav-1", title = "Lieblingssender", uri = "https://stream.example.com/fav.mp3"),
            ),
            radioStations = listOf(
                RadioStation(id = "r-1", name = "Test Radio", streamUrl = "https://stream.example.com/live.mp3"),
                RadioStation(id = "r-bad", name = "Bad Radio", streamUrl = "ftp://bad.example.com/live.mp3"),
            ),
            savedPlaylists = listOf(SavedPlaylist(id = "pl-1", title = "Sommer")),
            scenes = listOf(SonosScene(id = "sc-1", name = "Abend")),
            searchHistory = (1..20).map { "Begriff $it" },
            volumeLimits = mapOf("RINCON_LOW" to 3, "RINCON_OK" to 65, "RINCON_HIGH" to 140),
            themeMode = "DARK",
            dynamicColor = false,
        )

        val exportedJson = manager.exportJsonFromPayload(payload)

        // Explicit security check: no token fields in backup JSON
        assertFalse(exportedJson.contains("auth_token"))
        assertFalse(exportedJson.contains("private_key"))
        assertFalse(exportedJson.contains("amazon_tokens"))
        assertFalse(exportedJson.contains("loginToken"))

        val parsedResult = manager.parseBackupJson(exportedJson)
        assertTrue(parsedResult.isSuccess)
        val parsed = parsedResult.getOrThrow()

        assertEquals(listOf("192.0.2.10"), parsed.configuredSpeakers.map { it.ipAddress })
        assertEquals(listOf("https://stream.example.com/live.mp3"), parsed.radioStations.map { it.streamUrl })
        assertEquals(15, parsed.searchHistory.size)
        assertEquals(10, parsed.volumeLimits["RINCON_LOW"])
        assertEquals(65, parsed.volumeLimits["RINCON_OK"])
        assertEquals(100, parsed.volumeLimits["RINCON_HIGH"])
        assertEquals("DARK", parsed.themeMode)
        assertFalse(parsed.dynamicColor)

        // Unsupported version 99 -> Failure
        val unsupportedJson = """{"backup_version":99}"""
        assertTrue(manager.parseBackupJson(unsupportedJson).isFailure)
    }

    @Test
    fun appBackupManagerMergeDeduplicatesAllCollections() {
        val existing = AppBackupPayload(
            configuredSpeakers = listOf(
                ConfiguredSpeaker(ipAddress = "192.0.2.10", customName = "Wohnzimmer"),
            ),
            customFavorites = listOf(
                FavoriteItem(id = "fav-1", title = "Fav 1", uri = "https://stream.example.com/a.mp3"),
                FavoriteItem(id = "fav-2", title = "Fav 2", uri = "https://stream.example.com/b.mp3"),
            ),
            radioStations = listOf(
                RadioStation(id = "r-1", name = "Radio A", streamUrl = "https://Stream.Example.com/radio.mp3"),
            ),
            savedPlaylists = listOf(
                SavedPlaylist(id = "pl-1", title = "Chill"),
            ),
            scenes = listOf(
                SonosScene(id = "sc-1", name = "Morgen"),
            ),
            searchHistory = listOf("Jazz", "Rock"),
            volumeLimits = mapOf("RINCON_1" to 60, "RINCON_2" to 70),
        )

        val incoming = AppBackupPayload(
            configuredSpeakers = listOf(
                ConfiguredSpeaker(ipAddress = "192.0.2.10", customName = "Duplikat"),
                ConfiguredSpeaker(ipAddress = "192.0.2.20", customName = "Küche"),
            ),
            customFavorites = listOf(
                FavoriteItem(id = "fav-1", title = "Selbe ID", uri = "https://stream.example.com/other.mp3"),
                FavoriteItem(id = "fav-dup-uri", title = "Selbe URI", uri = "HTTPS://STREAM.EXAMPLE.COM/B.MP3"),
                FavoriteItem(id = "fav-3", title = "Fav 3", uri = "https://stream.example.com/c.mp3"),
            ),
            radioStations = listOf(
                RadioStation(id = "r-dup", name = "Radio A Dup", streamUrl = "https://stream.example.com/radio.mp3"),
                RadioStation(id = "r-2", name = "Radio B", streamUrl = "https://stream.example.com/radio-b.mp3"),
            ),
            savedPlaylists = listOf(
                SavedPlaylist(id = "pl-1", title = "Andere ID-Kollision"),
                SavedPlaylist(id = "pl-dup-title", title = "chill"),
                SavedPlaylist(id = "pl-2", title = "Workout"),
            ),
            scenes = listOf(
                SonosScene(id = "sc-1", name = "Morgen Neu"),
                SonosScene(id = "sc-2", name = "Kino"),
            ),
            searchHistory = listOf("rock", "Klassik"),
            volumeLimits = mapOf("RINCON_2" to 55, "RINCON_3" to 80),
        )

        val merged = AppBackupManager.mergeBackupPayloads(existing, incoming)
        assertEquals(listOf("192.0.2.10", "192.0.2.20"), merged.configuredSpeakers.map { it.ipAddress })
        assertEquals(listOf("fav-1", "fav-2", "fav-3"), merged.customFavorites.map { it.id })
        assertEquals(listOf("r-1", "r-2"), merged.radioStations.map { it.id })
        assertEquals(listOf("pl-1", "pl-2"), merged.savedPlaylists.map { it.id })
        assertEquals(listOf("sc-1", "sc-2"), merged.scenes.map { it.id })
        assertEquals(listOf("Jazz", "Rock", "Klassik"), merged.searchHistory)
        assertEquals(mapOf("RINCON_1" to 60, "RINCON_2" to 55, "RINCON_3" to 80), merged.volumeLimits)
    }

    @Test
    fun nfcSonosHelperBuildAndParseRoundtripAllActionsLegacyAndRejectsInvalid() {
        val actions = listOf(
            NfcTagAction(
                action = NfcSonosHelper.ACTION_PLAY_FAVORITE,
                targetId = "FV:2/1",
                targetSource = "sonos",
                deviceId = "RINCON_1",
            ),
            NfcTagAction(
                action = NfcSonosHelper.ACTION_PLAY_RADIO,
                targetId = "radio-42",
                deviceId = "RINCON_2",
            ),
            NfcTagAction(
                action = NfcSonosHelper.ACTION_RUN_SCENE,
                targetId = "scene-evening",
            ),
            NfcTagAction(
                action = NfcSonosHelper.ACTION_PAUSE_ALL,
            ),
        )

        for (expected in actions) {
            val uri = NfcSonosHelper.buildUri(expected)
            val parsed = NfcSonosHelper.parseUri(uri)
            assertNotNull("Failed to parse $uri", parsed)
            assertEquals(expected.action, parsed?.action)
            assertEquals(expected.targetId, parsed?.targetId)
            assertEquals(expected.targetSource, parsed?.targetSource)
            assertEquals(expected.deviceId, parsed?.deviceId)
        }

        // Legacy format ?favorite_id=...&source=...
        val legacy = NfcSonosHelper.parseUri("sonoscontroller://open?favorite_id=fav-99&source=custom&device_id=RINCON_1")
        assertNotNull(legacy)
        assertEquals(NfcSonosHelper.ACTION_PLAY_FAVORITE, legacy?.action)
        assertEquals("fav-99", legacy?.targetId)
        assertEquals("custom", legacy?.targetSource)
        assertEquals("RINCON_1", legacy?.deviceId)

        // Invalid scheme / host / unknown action
        assertNull(NfcSonosHelper.parseUri("https://open?action=pause_all"))
        assertNull(NfcSonosHelper.parseUri("sonoscontroller://other?action=pause_all"))
        assertNull(NfcSonosHelper.parseUri("sonoscontroller://open?action=unknown_action"))
    }

    @Test
    fun callPauseStateMachineHandlesRingingOffhookResumeToggleAndDisabled() {
        val machine = CallPauseStateMachine()

        // IDLE -> RINGING -> IDLE with resumeAfterCall = true
        assertEquals(
            CallTransition.PausePlaying,
            machine.onCallStateChanged(SimpleCallState.RINGING, enabled = true, resumeAfterCall = true),
        )
        machine.recordPausedDevices(listOf("RINCON_1", "RINCON_2"))
        assertEquals(
            CallTransition.Resume(listOf("RINCON_1", "RINCON_2")),
            machine.onCallStateChanged(SimpleCallState.IDLE, enabled = true, resumeAfterCall = true),
        )

        // IDLE -> OFFHOOK -> OFFHOOK (no second PausePlaying) -> IDLE with resumeAfterCall = false
        assertEquals(
            CallTransition.PausePlaying,
            machine.onCallStateChanged(SimpleCallState.OFFHOOK, enabled = true, resumeAfterCall = false),
        )
        machine.recordPausedDevices(listOf("RINCON_1"))
        assertEquals(
            CallTransition.None,
            machine.onCallStateChanged(SimpleCallState.OFFHOOK, enabled = true, resumeAfterCall = false),
        )
        assertEquals(
            CallTransition.None,
            machine.onCallStateChanged(SimpleCallState.IDLE, enabled = true, resumeAfterCall = false),
        )
        // Subsequent IDLE with resumeAfterCall = true must not resume cleared list
        assertEquals(
            CallTransition.None,
            machine.onCallStateChanged(SimpleCallState.IDLE, enabled = true, resumeAfterCall = true),
        )

        // enabled = false -> None and clears recorded devices
        assertEquals(
            CallTransition.PausePlaying,
            machine.onCallStateChanged(SimpleCallState.RINGING, enabled = true, resumeAfterCall = true),
        )
        machine.recordPausedDevices(listOf("RINCON_3"))
        assertEquals(
            CallTransition.None,
            machine.onCallStateChanged(SimpleCallState.OFFHOOK, enabled = false, resumeAfterCall = true),
        )
        assertEquals(
            CallTransition.None,
            machine.onCallStateChanged(SimpleCallState.IDLE, enabled = true, resumeAfterCall = true),
        )
    }
}
