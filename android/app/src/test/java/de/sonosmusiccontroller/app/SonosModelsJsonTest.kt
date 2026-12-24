package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.AmazonTokenPair
import de.sonosmusiccontroller.app.data.model.ConfiguredSpeaker
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.PendingAmazonLink
import de.sonosmusiccontroller.app.data.model.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SonosModelsJsonTest {
    private val json = NetworkClientFactory.json

    @Test
    fun roundTripsConfiguredSpeakerAndAmazonTokens() {
        val speaker = ConfiguredSpeaker(
            ipAddress = "192.168.1.50",
            customName = "Wohnzimmer",
            cachedUid = "RINCON_001",
            cachedRoomName = "Living Room",
            cachedModel = "Sonos Era 100",
        )
        val encodedSpeaker = json.encodeToString(ConfiguredSpeaker.serializer(), speaker)
        assertEquals(speaker, json.decodeFromString(ConfiguredSpeaker.serializer(), encodedSpeaker))

        val pair = AmazonTokenPair("tok_abc", "key_xyz")
        val encodedPair = json.encodeToString(AmazonTokenPair.serializer(), pair)
        assertEquals(pair, json.decodeFromString(AmazonTokenPair.serializer(), encodedPair))

        val pending = PendingAmazonLink("CODE-1234", "DEV_1", "https://www.amazon.de/a/code")
        val encodedPending = json.encodeToString(PendingAmazonLink.serializer(), pending)
        assertEquals(pending, json.decodeFromString(PendingAmazonLink.serializer(), encodedPending))
    }

    @Test
    fun deserializesDeviceStatusWithNullableFields() {
        val raw = """
            {
              "device_id": "RINCON_001",
              "room_name": "Wohnzimmer",
              "online": true,
              "transport_state": "PLAYING",
              "volume": 35,
              "mute": false,
              "shuffle": true,
              "repeat": "ONE",
              "crossfade": false,
              "sleep_timer_seconds": null,
              "current_track": {
                "title": "Testtitel",
                "artist": "Künstler",
                "album": "Album",
                "album_art_url": "http://192.168.1.50:1400/getaa?s=1",
                "duration_seconds": 210,
                "position_seconds": 45,
                "remaining_seconds": 165,
                "queue_position": 2,
                "source": "amazon",
                "uri": "soco://test",
                "can_seek": true
              },
              "sound": {
                "device_id": "RINCON_001",
                "bass": 3,
                "treble": null,
                "loudness": true,
                "balance": 0,
                "supports_bass": true,
                "supports_treble": false,
                "supports_loudness": true,
                "supports_balance": true
              },
              "updated_at": "2026-12-24T12:00:00Z"
            }
        """.trimIndent()
        val parsed = json.decodeFromString(DeviceStatus.serializer(), raw)
        assertTrue(parsed.isPlaying)
        assertNull(parsed.sleepTimerSeconds)
        assertEquals(3, parsed.sound?.bass)
        assertFalse(parsed.sound?.supportsTreble ?: true)
    }

    @Test
    fun deserializesFavoriteRadioMusicAndAuthModels() {
        val fav = json.decodeFromString(
            FavoriteItem.serializer(),
            """{"id":"f1","source":"custom","title":"SWR3","kind":"radio","uri":"http://stream","playable":true,"is_quick_tile":true}""",
        )
        assertTrue(fav.isQuickTile)

        val radio = json.decodeFromString(
            RadioStation.serializer(),
            """{"id":"r1","name":"Bayern 3","stream_url":"https://streams.br.de/bayern3_2.m3u","last_ok":false,"last_error":"Timeout"}""",
        )
        assertEquals(false, radio.lastOk)

        val music = json.decodeFromString(
            MusicItem.serializer(),
            """{"id":"catalog:playlist:asin:B01","item_type":"playlist","title":"Weihnachten","can_play":true,"can_enumerate":true,"service":"amazon"}""",
        )
        assertTrue(music.canEnumerate)

        val auth = json.decodeFromString(
            AmazonAuthStatus.serializer(),
            """{"authenticated":false,"pending":true,"reg_url":"https://amazon.de/code","link_code":"ABCD","service_id":"201"}""",
        )
        assertTrue(auth.pending)
    }
}
