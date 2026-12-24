package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.ApiErrorEnvelope
import de.sonosmusiccontroller.app.data.model.DeviceListResponse
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoritesResponse
import de.sonosmusiccontroller.app.data.model.HealthResponse
import de.sonosmusiccontroller.app.data.model.LocalMediaResponse
import de.sonosmusiccontroller.app.data.model.MusicListResponse
import de.sonosmusiccontroller.app.data.model.PlayResult
import de.sonosmusiccontroller.app.data.model.QueueResponse
import de.sonosmusiccontroller.app.data.model.RadioListResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SonosModelsJsonTest {
    private val json = NetworkClientFactory.json

    @Test
    fun deserializeHealthResponse() {
        val raw = """
            {"status":"ok","version":"1.0.0","soco_version":"0.33.2","amazon_authenticated":true,"devices_known":3,"upnp_events_active":true,"extra_field":"ignored"}
        """.trimIndent()
        val parsed = json.decodeFromString(HealthResponse.serializer(), raw)
        assertEquals("ok", parsed.status)
        assertEquals("1.0.0", parsed.version)
        assertEquals("0.33.2", parsed.socoVersion)
        assertTrue(parsed.amazonAuthenticated)
        assertEquals(3, parsed.devicesKnown)
        assertTrue(parsed.upnpEventsActive)
    }

    @Test
    fun deserializeDeviceListAndGroups() {
        val raw = """
            {
              "devices": [{
                "id": "RINCON_001",
                "name": "Wohnzimmer",
                "ip_address": "192.168.1.50",
                "model_name": "Sonos Era 100",
                "model_number": "S42",
                "firmware_version": "81.1-58074",
                "display_version": "16.5",
                "online": true,
                "is_coordinator": true,
                "coordinator_id": "RINCON_001",
                "volume": 28,
                "mute": false,
                "group_id": "GRP_1",
                "group_members": ["RINCON_001", "RINCON_002"]
              }],
              "groups": [{
                "id": "GRP_1",
                "coordinator_id": "RINCON_001",
                "coordinator_name": "Wohnzimmer",
                "member_ids": ["RINCON_001", "RINCON_002"],
                "member_names": ["Wohnzimmer", "Küche"],
                "volume": 28,
                "mute": false
              }]
            }
        """.trimIndent()
        val parsed = json.decodeFromString(DeviceListResponse.serializer(), raw)
        assertEquals(1, parsed.devices.size)
        assertEquals("Wohnzimmer", parsed.devices.first().name)
        assertEquals(28, parsed.devices.first().volume)
        assertEquals(2, parsed.groups.first().memberIds.size)
    }

    @Test
    fun deserializeDeviceStatusWithNullableFields() {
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
                "album_art_url": "/api/v1/artwork?url=abc",
                "duration_seconds": 210,
                "position_seconds": 45,
                "remaining_seconds": 165,
                "queue_position": 2,
                "source": "amazon",
                "uri": "x-sonos-http:track",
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
        assertEquals("Testtitel", parsed.currentTrack?.title)
        assertEquals(3, parsed.sound?.bass)
        assertNull(parsed.sound?.treble)
        assertFalse(parsed.sound?.supportsTreble ?: true)
        assertTrue(parsed.sound?.supportsAny ?: false)
    }

    @Test
    fun deserializeQueueFavoritesRadioLocalAndMusicModels() {
        val queueRaw = """
            {"device_id":"RINCON_001","total":1,"items":[{"index":0,"title":"Song","artist":"A","album":"B","album_art_url":null,"duration_seconds":180,"uri":"u","is_current":true}]}
        """.trimIndent()
        val queue = json.decodeFromString(QueueResponse.serializer(), queueRaw)
        assertEquals(1, queue.total)
        assertTrue(queue.items.first().isCurrent)

        val favRaw = """
            {"sonos_favorites":[{"id":"s1","source":"sonos","title":"SWR3","subtitle":null,"kind":"radio","uri":"http://stream","album_art_url":null,"playable":true,"is_quick_tile":true}],"custom_favorites":[]}
        """.trimIndent()
        val favs = json.decodeFromString(FavoritesResponse.serializer(), favRaw)
        assertEquals("SWR3", favs.sonosFavorites.first().title)

        val radioRaw = """
            {"stations":[{"id":"r1","name":"Bayern 3","stream_url":"https://streams.br.de/bayern3_2.m3u","source":"custom","last_ok":false,"last_error":"Timeout"}]}
        """.trimIndent()
        val radio = json.decodeFromString(RadioListResponse.serializer(), radioRaw)
        assertEquals(false, radio.stations.first().lastOk)

        val localRaw = """
            {"enabled":true,"media_dir":"/music","total":1,"tracks":[{"id":"t1","title":"Demo","artist":"Artist","album":"LP","duration_seconds":120,"format":"flac","size_bytes":2048,"has_cover":false,"cover_url":null}]}
        """.trimIndent()
        val local = json.decodeFromString(LocalMediaResponse.serializer(), localRaw)
        assertTrue(local.enabled)
        assertEquals("flac", local.tracks.first().format)

        val musicRaw = """
            {"service":"amazon","category":"playlists","query":"weihnachten","index":0,"total_returned":1,"has_more":false,"items":[{"id":"catalog:playlist:asin:B01","item_type":"playlist","title":"Weihnachtslieder","can_play":true,"can_enumerate":true,"service":"amazon"}]}
        """.trimIndent()
        val music = json.decodeFromString(MusicListResponse.serializer(), musicRaw)
        assertTrue(music.items.first().canEnumerate)

        val authRaw = """
            {"authenticated":false,"pending":true,"reg_url":"https://www.amazon.de/a/code","link_code":"ABCD-1234","service_id":"201","message":"Bitte bestätigen"}
        """.trimIndent()
        val auth = json.decodeFromString(AmazonAuthStatus.serializer(), authRaw)
        assertTrue(auth.pending)
        assertEquals("ABCD-1234", auth.linkCode)

        val playRaw = """{"ok":true,"device_id":"RINCON_001","message":"Gestartet","status":null}"""
        val play = json.decodeFromString(PlayResult.serializer(), playRaw)
        assertTrue(play.ok)
        assertNull(play.status)

        val errRaw = """{"error":{"code":"AMAZON_AUTH_REQUIRED","message":"Bitte melde dich bei Amazon Music an."}}"""
        val err = json.decodeFromString(ApiErrorEnvelope.serializer(), errRaw)
        assertEquals("AMAZON_AUTH_REQUIRED", err.error?.code)
    }
}
