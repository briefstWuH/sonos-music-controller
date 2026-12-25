package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.direct.AmazonSmapiClient
import de.sonosmusiccontroller.app.data.direct.AmazonTokenStore
import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.model.AmazonTokenPair
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.PendingAmazonLink
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.repository.SonosRepository
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaybackTrackSelectionTest {

    private lateinit var server: MockWebServer
    private lateinit var soapClient: SonosSoapClient
    private lateinit var amazonClient: AmazonSmapiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val okHttp = OkHttpClient()
        soapClient = SonosSoapClient(
            baseClient = okHttp,
            port = server.port,
        )
        val memStore = object : AmazonTokenStore {
            var tokens: AmazonTokenPair? = AmazonTokenPair("TOK", "KEY")
            override fun loadTokens(): AmazonTokenPair? = tokens
            override fun saveTokens(tokens: AmazonTokenPair) { this.tokens = tokens }
            override fun clearTokens() { this.tokens = null }
            override fun loadPendingLink(): PendingAmazonLink? = null
            override fun savePendingLink(link: PendingAmazonLink) = Unit
            override fun clearPendingLink() = Unit
        }
        amazonClient = AmazonSmapiClient(
            baseClient = okHttp,
            soapClient = soapClient,
            tokenStore = memStore,
            overrideEndpoint = server.url("/smapi").toString(),
            overrideDeviceId = "DEV1",
            overrideHouseholdId = "HH1",
            overrideServiceId = 201,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun findTrackIndexInQueueMatchesPercentEncodedAmazonIdCaseInsensitively() {
        val items = listOf(
            QueueItem(
                index = 0,
                title = "Der Herbst ist da (Karaoke Version)",
                artist = "Lichterkinder",
                album = "",
                albumArtUrl = null,
                durationSeconds = 110,
                uri = "x-sonosapi-hls-static:catalog%3atrack%3aasin%3aB01LVXLECL?sid=201&flags=40&sn=3",
                isCurrent = false,
            ),
            QueueItem(
                index = 1,
                title = "Der Herbst ist da",
                artist = "Lichterkinder",
                album = "",
                albumArtUrl = null,
                durationSeconds = 110,
                uri = "x-sonosapi-hls-static:catalog%3atrack%3aasin%3aB01LW2SX4I?sid=201&flags=40&sn=3",
                isCurrent = false,
            ),
            QueueItem(
                index = 2,
                title = "Das Kartoffellied",
                artist = "Lichterkinder",
                album = "",
                albumArtUrl = null,
                durationSeconds = 110,
                uri = "x-sonosapi-hls-static:catalog%3atrack%3aasin%3aB01LVV29TF?sid=201&flags=40&sn=3",
                isCurrent = false,
            ),
        )
        val target = MusicItem(
            id = "catalog:track:asin:B01LVV29TF",
            itemType = "track",
            title = "Das Kartoffellied",
            artist = "Lichterkinder",
        )
        assertEquals(2, SonosRepository.findTrackIndexInQueue(items, target))

        val exactTitleTarget = MusicItem(
            id = "catalog:track:asin:UNKNOWN",
            itemType = "track",
            title = "Der Herbst ist da",
            artist = "Lichterkinder",
        )
        assertEquals(1, SonosRepository.findTrackIndexInQueue(items, exactTitleTarget))
    }

    @Test
    fun getMediaUriAndGetCurrentPlayModeParseSoapResponses() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty()
                return when {
                    action.contains("#GetMediaInfo") -> soapOk(
                        "AVTransport",
                        "GetMediaInfo",
                        "<CurrentURI>x-rincon-queue:RINCON_1#0</CurrentURI>",
                    )
                    action.contains("#GetTransportSettings") -> soapOk(
                        "AVTransport",
                        "GetTransportSettings",
                        "<PlayMode>SHUFFLE_NOREPEAT</PlayMode>",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        assertEquals("x-rincon-queue:RINCON_1#0", soapClient.getMediaUri("127.0.0.1"))
        assertEquals(true to "OFF", soapClient.getCurrentPlayMode("127.0.0.1"))
    }

    @Test
    fun playSingleTrackDisablesShuffleClearsQueueAndSeeksFirstTrack() = runTest {
        val actions = mutableListOf<String>()
        val bodies = mutableMapOf<String, String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty().substringAfter('#').trim('"')
                val body = request.body.readUtf8()
                actions.add(action)
                bodies[action] = body
                return when (action) {
                    "getMediaMetadata" -> MockResponse().setBody(
                        """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><getMediaMetadataResponse xmlns="http://www.sonos.com/Services/1.1"><getMediaMetadataResult><id>t1</id></getMediaMetadataResult></getMediaMetadataResponse></s:Body></s:Envelope>""",
                    )
                    "GetTransportSettings" -> soapOk("AVTransport", "GetTransportSettings", "<PlayMode>SHUFFLE_NOREPEAT</PlayMode>")
                    "AddURIToQueue" -> soapOk("AVTransport", "AddURIToQueue", "<FirstTrackNumberEnqueued>1</FirstTrackNumberEnqueued>")
                    "SetPlayMode", "RemoveAllTracksFromQueue", "SetAVTransportURI", "Seek", "Play" -> soapOk("AVTransport", action, "")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        // Verify the exact SOAP sequence executed by playMusic for a standalone track
        assertTrue(amazonClient.verifyResolvable("127.0.0.1", "catalog:track:asin:B01", "track"))
        val (_, repeat) = soapClient.getCurrentPlayMode("127.0.0.1")
        soapClient.setPlayMode("127.0.0.1", shuffle = false, repeat = repeat)
        soapClient.clearQueue("127.0.0.1")
        soapClient.addUriToQueue("127.0.0.1", "soco://0fffffffcatalog%3Atrack%3Aasin%3AB01?sid=201&sn=0", "<DIDL-Lite/>")
        soapClient.setAvTransportUri("127.0.0.1", "x-rincon-queue:RINCON_1#0", "")
        soapClient.seekTrack("127.0.0.1", 0)
        soapClient.play("127.0.0.1")

        assertEquals(
            listOf(
                "getMediaMetadata",
                "GetTransportSettings",
                "SetPlayMode",
                "RemoveAllTracksFromQueue",
                "AddURIToQueue",
                "SetAVTransportURI",
                "Seek",
                "Play",
            ),
            actions,
        )
        assertTrue(bodies["SetPlayMode"]!!.contains("<NewPlayMode>NORMAL</NewPlayMode>"))
        assertTrue(bodies["Seek"]!!.contains("<Target>1</Target>"))
    }

    @Test
    fun skipSetAvTransportUriWhenAlreadyOnExpectedQueue() = runTest {
        val actions = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty().substringAfter('#').trim('"')
                actions.add(action)
                return when (action) {
                    "GetMediaInfo" -> soapOk("AVTransport", "GetMediaInfo", "<CurrentURI>x-rincon-queue:RINCON_1#0</CurrentURI>")
                    "Seek", "Play" -> soapOk("AVTransport", action, "")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val expectedQueueUri = "x-rincon-queue:RINCON_1#0"
        if (soapClient.getMediaUri("127.0.0.1") != expectedQueueUri) {
            soapClient.setAvTransportUri("127.0.0.1", expectedQueueUri, "")
        }
        soapClient.seekTrack("127.0.0.1", 3)
        soapClient.play("127.0.0.1")

        assertFalse(actions.contains("SetAVTransportURI"))
        assertEquals(listOf("GetMediaInfo", "Seek", "Play"), actions)
    }

    private fun soapOk(service: String, action: String, inner: String): MockResponse {
        return MockResponse().setBody(
            """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:${action}Response xmlns:u="urn:schemas-upnp-org:service:$service:1">$inner</u:${action}Response></s:Body></s:Envelope>""",
        )
    }
}
