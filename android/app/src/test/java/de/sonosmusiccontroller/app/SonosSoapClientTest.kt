package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.direct.SonosXmlUtils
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

class SonosSoapClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: SonosSoapClient
    private val hostIp = "127.0.0.1"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = SonosSoapClient(OkHttpClient(), port = server.port)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchDeviceDescriptionParsesRoomModelAndUid() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                <?xml version="1.0"?>
                <root xmlns="urn:schemas-upnp-org:device-1-0">
                  <device>
                    <roomName>Wohnzimmer</roomName>
                    <modelName>Sonos Era 100</modelName>
                    <modelNumber>S42</modelNumber>
                    <softwareVersion>81.1-58074</softwareVersion>
                    <displayVersion>16.5</displayVersion>
                    <UDN>uuid:RINCON_ABCDEF12345601400</UDN>
                  </device>
                </root>
                """.trimIndent()
            )
        )
        val desc = client.fetchDeviceDescription(hostIp)
        assertEquals("RINCON_ABCDEF12345601400", desc.uid)
        assertEquals("Wohnzimmer", desc.roomName)
        assertEquals("Sonos Era 100", desc.modelName)
        assertEquals("16.5", desc.displayVersion)
    }

    @Test
    fun soundSettingsProbesCapabilitiesAndHandlesUnsupportedFaults() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty()
                return when {
                    action.contains("GetBass") -> soapOk("RenderingControl", "GetBass", "<CurrentBass>4</CurrentBass>")
                    action.contains("GetTreble") -> soapFault(401, "Invalid Action")
                    action.contains("GetLoudness") -> soapOk("RenderingControl", "GetLoudness", "<CurrentLoudness>1</CurrentLoudness>")
                    action.contains("GetVolume") && request.body.readUtf8().contains("<Channel>LF</Channel>") ->
                        soapOk("RenderingControl", "GetVolume", "<CurrentVolume>100</CurrentVolume>")
                    action.contains("GetVolume") ->
                        soapOk("RenderingControl", "GetVolume", "<CurrentVolume>75</CurrentVolume>")
                    else -> soapFault(401, "Unknown")
                }
            }
        }
        val sound = client.getSoundSettings(hostIp, "RINCON_1")
        assertTrue(sound.supportsBass)
        assertEquals(4, sound.bass)
        assertFalse(sound.supportsTreble)
        assertTrue(sound.supportsLoudness)
        assertEquals(true, sound.loudness)
        assertTrue(sound.supportsBalance)
        assertEquals(-25, sound.balance)
    }

    @Test
    fun getDeviceStatusParsesPositionPlayModeAndArtwork() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty()
                return when {
                    action.contains("GetTransportInfo") ->
                        soapOk("AVTransport", "GetTransportInfo", "<CurrentTransportState>PLAYING</CurrentTransportState>")
                    action.contains("GetPositionInfo") -> {
                        val meta = """&lt;DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"&gt;&lt;item id="1"&gt;&lt;dc:title&gt;Stille Nacht&lt;/dc:title&gt;&lt;dc:creator&gt;Chor&lt;/dc:creator&gt;&lt;upnp:album&gt;Weihnachten&lt;/upnp:album&gt;&lt;upnp:albumArtURI&gt;/getaa?s=1&amp;amp;u=abc&lt;/upnp:albumArtURI&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;"""
                        soapOk(
                            "AVTransport",
                            "GetPositionInfo",
                            "<Track>2</Track><TrackDuration>00:03:20</TrackDuration><RelTime>00:00:50</RelTime><TrackURI>soco://x?sid=201&amp;sn=0</TrackURI><TrackMetaData>$meta</TrackMetaData>",
                        )
                    }
                    action.contains("GetTransportSettings") ->
                        soapOk("AVTransport", "GetTransportSettings", "<PlayMode>SHUFFLE_REPEAT_ONE</PlayMode>")
                    action.contains("GetCrossfadeMode") ->
                        soapOk("AVTransport", "GetCrossfadeMode", "<CrossfadeMode>1</CrossfadeMode>")
                    action.contains("GetRemainingSleepTimerDuration") ->
                        soapOk("AVTransport", "GetRemainingSleepTimerDuration", "<RemainingSleepTimerDuration>00:15:00</RemainingSleepTimerDuration>")
                    action.contains("GetCurrentTransportActions") ->
                        soapOk("AVTransport", "GetCurrentTransportActions", "<Actions>Play,Pause,Stop,Seek,Next</Actions>")
                    action.contains("GetVolume") ->
                        soapOk("RenderingControl", "GetVolume", "<CurrentVolume>22</CurrentVolume>")
                    action.contains("GetMute") ->
                        soapOk("RenderingControl", "GetMute", "<CurrentMute>0</CurrentMute>")
                    else -> soapFault(401, "Unknown")
                }
            }
        }
        val status = client.getDeviceStatus(hostIp, hostIp, "RINCON_1", "Wohnzimmer")
        assertTrue(status.isPlaying)
        assertEquals(22, status.volume)
        assertTrue(status.shuffle)
        assertEquals("ONE", status.repeat)
        assertTrue(status.crossfade)
        assertEquals(900, status.sleepTimerSeconds)
        assertEquals("Stille Nacht", status.currentTrack?.title)
        assertEquals("amazon", status.currentTrack?.source)
        assertEquals("http://$hostIp:${server.port}".replace(":${server.port}", ":1400") + "/getaa?s=1&u=abc", status.currentTrack?.albumArtUrl)
        assertEquals(200, status.currentTrack?.durationSeconds)
        assertEquals(50, status.currentTrack?.positionSeconds)
        assertTrue(status.currentTrack?.canSeek ?: false)
    }

    @Test
    fun queueAndPlayPauseVolumeCommandsSendExpectedSoapActions() = runTest {
        val seenActions = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty()
                seenActions.add(action)
                val body = request.body.readUtf8()
                return when {
                    action.contains("#Browse") -> {
                        val didl = """&lt;DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"&gt;&lt;item id="Q:0/1"&gt;&lt;dc:title&gt;Track 1&lt;/dc:title&gt;&lt;dc:creator&gt;Artist 1&lt;/dc:creator&gt;&lt;res duration="0:03:00"&gt;soco://t1&lt;/res&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;"""
                        soapOk("ContentDirectory", "Browse", "<Result>$didl</Result><TotalMatches>1</TotalMatches>")
                    }
                    action.contains("#GetPositionInfo") ->
                        soapOk("AVTransport", "GetPositionInfo", "<Track>1</Track>")
                    action.contains("#SetVolume") -> {
                        assertTrue(body.contains("<DesiredVolume>33</DesiredVolume>"))
                        soapOk("RenderingControl", "SetVolume", "")
                    }
                    else -> soapOk("AVTransport", "OK", "")
                }
            }
        }
        val queue = client.getQueue(hostIp, "RINCON_1")
        assertEquals(1, queue.total)
        assertEquals("Track 1", queue.items.first().title)
        assertTrue(queue.items.first().isCurrent)

        client.play(hostIp)
        client.pause(hostIp)
        client.setVolume(hostIp, 33)
        assertTrue(seenActions.any { it.contains("AVTransport:1#Play") })
        assertTrue(seenActions.any { it.contains("AVTransport:1#Pause") })
        assertTrue(seenActions.any { it.contains("RenderingControl:1#SetVolume") })
    }

    @Test
    fun getDeviceStatusMergesMediaInfoStationNameHdLogoAndStreamContentForRadio() = runTest {
        val rawTrackMeta = """
            <DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">
              <item id="-1" parentID="-1" restricted="true">
                <res protocolInfo="x-rincon-mp3radio:*:*:*">x-rincon-mp3radio://https://radio.example/stream.mp3?aggregator=tunein</res>
                <r:streamContent>*** Die beste Musik</r:streamContent>
                <dc:title>stream.mp3?aggregator=tunein&amp;cid=TEST123</dc:title>
                <upnp:class>object.item</upnp:class>
              </item>
            </DIDL-Lite>
        """.trimIndent()
        val mediaMeta = """
            <DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">
              <item id="-1" parentID="-1" restricted="true">
                <dc:title>Radio Beispiel</dc:title>
                <upnp:class>object.item.audioItem.audioBroadcast</upnp:class>
                <desc id="cdudn" nameSpace="urn:schemas-rinconnetworks-com:metadata-1-0/">SA_RINCON77575_X_#Svc77575-0-Token</desc>
                <upnp:albumArtURI>https://sali.sonos.superhi.fi/image?w=60&amp;image=https%3A%2F%2Fcdn-profiles.tunein.com%2Fs99172%2Fimages%2Flogog.jpg%3Ft%3D1&amp;partnerId=tunein</upnp:albumArtURI>
              </item>
            </DIDL-Lite>
        """.trimIndent()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.getHeader("SOAPACTION").orEmpty()
                return when {
                    action.contains("#GetTransportInfo") -> soapOk("AVTransport", "GetTransportInfo", "<CurrentTransportState>PLAYING</CurrentTransportState>")
                    action.contains("#GetPositionInfo") -> soapOk(
                        "AVTransport",
                        "GetPositionInfo",
                        "<Track>1</Track><TrackDuration>0:00:00</TrackDuration><RelTime>0:00:05</RelTime><TrackURI>x-rincon-mp3radio://https://radio.example/stream.mp3?aggregator=tunein</TrackURI><TrackMetaData>${SonosXmlUtils.xmlEscape(rawTrackMeta)}</TrackMetaData>",
                    )
                    action.contains("#GetMediaInfo") -> soapOk(
                        "AVTransport",
                        "GetMediaInfo",
                        "<CurrentURI>x-sonosapi-stream:tunein%3a12345?sid=303&amp;flags=8232&amp;sn=1</CurrentURI><CurrentURIMetaData>${SonosXmlUtils.xmlEscape(mediaMeta)}</CurrentURIMetaData>",
                    )
                    action.contains("#GetTransportSettings") -> soapOk("AVTransport", "GetTransportSettings", "<PlayMode>NORMAL</PlayMode>")
                    action.contains("#GetCrossfadeMode") -> soapOk("AVTransport", "GetCrossfadeMode", "<CrossfadeMode>0</CrossfadeMode>")
                    action.contains("#GetRemainingSleepTimerDuration") -> soapOk("AVTransport", "GetRemainingSleepTimerDuration", "<RemainingSleepTimerDuration></RemainingSleepTimerDuration>")
                    action.contains("#GetCurrentTransportActions") -> soapOk("AVTransport", "GetCurrentTransportActions", "<Actions>Set, Stop, Pause, Play</Actions>")
                    action.contains("#GetVolume") -> soapOk("RenderingControl", "GetVolume", "<CurrentVolume>11</CurrentVolume>")
                    action.contains("#GetMute") -> soapOk("RenderingControl", "GetMute", "<CurrentMute>0</CurrentMute>")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val status = client.getDeviceStatus(hostIp, hostIp, "RINCON_1", "Wohnzimmer")
        assertEquals("Radio Beispiel", status.currentTrack?.title)
        assertEquals("Die beste Musik", status.currentTrack?.artist)
        assertEquals("https://cdn-profiles.tunein.com/s99172/images/logog.jpg?t=1", status.currentTrack?.albumArtUrl)
        assertEquals("radio", status.currentTrack?.source)
        assertFalse(status.currentTrack?.canSeek ?: true)
    }

    private fun soapOk(service: String, action: String, inner: String): MockResponse {
        return MockResponse().setBody(
            """
            <?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:${action}Response xmlns:u="urn:schemas-upnp-org:service:$service:1">$inner</u:${action}Response>
              </s:Body>
            </s:Envelope>
            """.trimIndent()
        )
    }

    private fun soapFault(code: Int, desc: String): MockResponse {
        return MockResponse().setResponseCode(500).setBody(
            """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <s:Fault>
                  <faultcode>s:Client</faultcode>
                  <faultstring>UPnPError</faultstring>
                  <detail>
                    <UPnPError xmlns="urn:schemas-upnp-org:control-1-0">
                      <errorCode>$code</errorCode>
                      <errorDescription>$desc</errorDescription>
                    </UPnPError>
                  </detail>
                </s:Fault>
              </s:Body>
            </s:Envelope>
            """.trimIndent()
        )
    }
}
