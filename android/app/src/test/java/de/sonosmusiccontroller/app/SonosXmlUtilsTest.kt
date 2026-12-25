package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.direct.SonosXmlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SonosXmlUtilsTest {

    @Test
    fun xmlEscapeHandlesAllSpecialChars() {
        assertEquals(
            "&lt;tag attr=&quot;a&apos;b&quot;&gt;&amp;",
            SonosXmlUtils.xmlEscape("<tag attr=\"a'b\">&"),
        )
    }

    @Test
    fun percentEncodeMatchesRfc3986Uppercase() {
        assertEquals("catalog%3Aplaylist%3Aasin%3AB01M8Q0IC9", SonosXmlUtils.percentEncodeRfc3986("catalog:playlist:asin:B01M8Q0IC9"))
        assertEquals("A-Za-z0-9._~", SonosXmlUtils.percentEncodeRfc3986("A-Za-z0-9._~"))
        assertEquals("%C3%A4%20%2F", SonosXmlUtils.percentEncodeRfc3986("ä /"))
    }

    @Test
    fun buildAmazonPlayPayloadMatchesSoCoWireFormat() {
        val (trackUri, trackMeta) = SonosXmlUtils.buildAmazonPlayPayload(
            rawItemId = "catalog:track:asin:B09XYZ",
            itemType = "track",
            serviceId = 201,
            serviceType = 51463,
        )
        assertEquals("soco://0fffffffcatalog%253Atrack%253Aasin%253AB09XYZ?sid=201&sn=0", trackUri)
        assertTrue(trackMeta.contains("""<res protocolInfo="DUMMY">soco://0fffffffcatalog%253Atrack%253Aasin%253AB09XYZ?sid=201&amp;sn=0</res>"""))
        assertTrue(trackMeta.contains("""<item id="0fffffffcatalog%3Atrack%3Aasin%3AB09XYZ" parentID="DUMMY" restricted="true">"""))
        assertTrue(trackMeta.contains("<dc:title>DUMMY</dc:title>"))
        assertTrue(trackMeta.contains("<upnp:class>object.item</upnp:class>"))
        assertTrue(trackMeta.contains("""<desc id="cdudn" nameSpace="urn:schemas-rinconnetworks-com:metadata-1-0/">SA_RINCON51463_</desc>"""))

        val (playlistUri, playlistMeta) = SonosXmlUtils.buildAmazonPlayPayload(
            rawItemId = "catalog:playlist:asin:B01M8Q0IC9",
            itemType = "playlist",
            serviceId = 201,
            serviceType = 51463,
        )
        assertEquals("x-rincon-cpcontainer:0fffffffcatalog%3Aplaylist%3Aasin%3AB01M8Q0IC9", playlistUri)
        assertTrue(playlistMeta.contains("<res protocolInfo=\"DUMMY\">x-rincon-cpcontainer:0fffffffcatalog%3Aplaylist%3Aasin%3AB01M8Q0IC9</res>"))
    }

    @Test
    fun parseZoneGroupStateSkipsInvisibleMembers() {
        val xml = """
            <ZoneGroupState>
              <ZoneGroups>
                <ZoneGroup Coordinator="RINCON_A" ID="RINCON_A:1">
                  <ZoneGroupMember UUID="RINCON_A" Location="http://192.168.1.10:1400/xml/device_description.xml" ZoneName="Wohnzimmer" Invisible="0"/>
                  <ZoneGroupMember UUID="RINCON_SUB" Location="http://192.168.1.11:1400/xml/device_description.xml" ZoneName="Sub" Invisible="1"/>
                  <ZoneGroupMember UUID="RINCON_B" Location="http://192.168.1.12:1400/xml/device_description.xml" ZoneName="Küche"/>
                </ZoneGroup>
              </ZoneGroups>
            </ZoneGroupState>
        """.trimIndent()
        val groups = SonosXmlUtils.parseZoneGroupState(xml)
        assertEquals(1, groups.size)
        assertEquals("RINCON_A", groups.first().coordinatorId)
        assertEquals(2, groups.first().members.size)
        assertEquals(listOf("192.168.1.10", "192.168.1.12"), groups.first().members.map { it.ipAddress })
    }

    @Test
    fun classifyFavoritesDistinguishesStreamContainerAndUnplayable() {
        val didl = """
            <DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">
              <item id="FV:2/1" parentID="FV:2">
                <dc:title>SWR3</dc:title>
                <upnp:albumArtURI>/getaa?s=1</upnp:albumArtURI>
                <res>x-sonosapi-stream:s12345</res>
              </item>
              <item id="FV:2/2" parentID="FV:2">
                <dc:title>Rock Mix</dc:title>
                <res>x-rincon-cpcontainer:0fffffffplaylist</res>
                <r:resMD>&lt;DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"&gt;&lt;container id="p1"&gt;&lt;dc:title&gt;Rock Mix&lt;/dc:title&gt;&lt;upnp:class&gt;object.container.playlistContainer&lt;/upnp:class&gt;&lt;/container&gt;&lt;/DIDL-Lite&gt;</r:resMD>
              </item>
              <item id="FV:2/3" parentID="FV:2">
                <dc:title>Leerer Eintrag</dc:title>
              </item>
            </DIDL-Lite>
        """.trimIndent()
        val entries = SonosXmlUtils.parseDidlLite(didl)
        assertEquals(3, entries.size)

        val streamFav = SonosSoapClient.classifyFavorite(entries[0], "192.168.1.10")
        assertEquals("stream", streamFav.kind)
        assertTrue(streamFav.playable)
        assertEquals("http://192.168.1.10:1400/getaa?s=1", streamFav.albumArtUrl)

        val containerFav = SonosSoapClient.classifyFavorite(entries[1], "192.168.1.10")
        assertEquals("container", containerFav.kind)
        assertTrue(containerFav.playable)

        val unplayableFav = SonosSoapClient.classifyFavorite(entries[2], "192.168.1.10")
        assertEquals("unplayable", unplayableFav.kind)
        assertFalse(unplayableFav.playable)
        assertNull(unplayableFav.uri)
    }

    @Test
    fun reorderInsertBeforeAndBalanceMathMatchSoCo() {
        assertEquals(5, SonosXmlUtils.computeReorderInsertBefore(fromIndex = 1, toIndex = 3))
        assertEquals(2, SonosXmlUtils.computeReorderInsertBefore(fromIndex = 3, toIndex = 1))

        assertEquals(100 to 100, SonosXmlUtils.balanceToChannels(0))
        assertEquals(100 to 60, SonosXmlUtils.balanceToChannels(-40))
        assertEquals(70 to 100, SonosXmlUtils.balanceToChannels(30))

        assertEquals(0, SonosXmlUtils.channelsToBalance(100, 100))
        assertEquals(-40, SonosXmlUtils.channelsToBalance(100, 60))
        assertEquals(30, SonosXmlUtils.channelsToBalance(70, 100))
    }

    @Test
    fun parsesAvailableServicesAndHhMmSs() {
        val xml = """
            <Services>
              <Service Id="201" Name="Amazon Music" SecureUri="https://sonos.smapi.amazonmusic.com/">
                <Policy Auth="AppLink"/>
                <Presentation><PresentationMap Uri="https://example.com/pmap.xml"/></Presentation>
                <Manifest Uri="https://example.com/manifest.json"/>
              </Service>
            </Services>
        """.trimIndent()
        val svcs = SonosXmlUtils.parseAvailableServices(xml)
        assertEquals(1, svcs.size)
        assertEquals(201, svcs[0].id)
        assertEquals(51463, svcs[0].serviceType)
        assertEquals("https://sonos.smapi.amazonmusic.com/", svcs[0].secureUri)
        assertEquals("https://example.com/pmap.xml", svcs[0].presentationMapUri)
        assertEquals("https://example.com/manifest.json", svcs[0].manifestUri)

        assertEquals("01:02:03", SonosXmlUtils.formatHhMmSs(3723))
        assertEquals(3723, SonosXmlUtils.parseHhMmSs("01:02:03"))
        assertEquals(0, SonosXmlUtils.parseHhMmSs("NOT_IMPLEMENTED"))
    }

    @Test
    fun detectsRawStreamTitlesAndParsesStreamContent() {
        assertTrue(SonosXmlUtils.isRawStreamTitle("stream.mp3?aggregator=tunein&cid=01FBS05PV4"))
        assertTrue(SonosXmlUtils.isRawStreamTitle("https://example.com/live.aac"))
        assertTrue(SonosXmlUtils.isRawStreamTitle("x-rincon-mp3radio://https://example.com/stream"))
        assertTrue(SonosXmlUtils.isRawStreamTitle("  "))
        assertFalse(SonosXmlUtils.isRawStreamTitle("Radio Beispiel"))
        assertFalse(SonosXmlUtils.isRawStreamTitle("Last Christmas"))

        assertEquals("Wir sind der Westen" to null, SonosXmlUtils.parseRadioStreamContent("*** Wir sind der Westen"))
        assertEquals("Last Christmas" to "Wham!", SonosXmlUtils.parseRadioStreamContent("Wham! - Last Christmas"))
        assertEquals(
            "Jingle Bells" to "Test Artist",
            SonosXmlUtils.parseRadioStreamContent("TYPE=SNG|TITLE Jingle Bells|ARTIST Test Artist|ALBUM X"),
        )
        assertNull(SonosXmlUtils.parseRadioStreamContent("ZPSTR_CONNECTING"))
        assertNull(SonosXmlUtils.parseRadioStreamContent("ZPSTR_BUFFERING"))
        assertNull(SonosXmlUtils.parseRadioStreamContent("   "))
    }

    @Test
    fun buildSonosPlaylistDidlMetadataEscapesSpecialChars() {
        val didl = SonosXmlUtils.buildSonosPlaylistDidlMetadata(
            objectId = "SQ:12&<\"x\"",
            title = "Rock & Roll <\"Live\">",
        )
        assertTrue(didl.contains("""<container id="SQ:12&amp;&lt;&quot;x&quot;" parentID="SQ:" restricted="true">"""))
        assertTrue(didl.contains("<dc:title>Rock &amp; Roll &lt;&quot;Live&quot;&gt;</dc:title>"))
        assertTrue(didl.contains("<upnp:class>object.container.playlistContainer</upnp:class>"))
    }

    @Test
    fun buildTrackDidlMetadataHandlesOptionalFieldsAndEscaping() {
        val minimal = SonosXmlUtils.buildTrackDidlMetadata(title = "A & B <1>")
        assertTrue(minimal.contains("<dc:title>A &amp; B &lt;1&gt;</dc:title>"))
        assertTrue(minimal.contains("<upnp:class>object.item.audioItem.musicTrack</upnp:class>"))
        assertFalse(minimal.contains("<dc:creator>"))
        assertFalse(minimal.contains("<upnp:album>"))
        assertFalse(minimal.contains("<upnp:albumArtURI>"))

        val full = SonosXmlUtils.buildTrackDidlMetadata(
            title = "Song \"One\"",
            artist = "Simon & Garfunkel",
            album = "Best <Of>",
            albumArtUrl = "https://example.com/art.jpg?a=1&b=2",
        )
        assertTrue(full.contains("<dc:title>Song &quot;One&quot;</dc:title>"))
        assertTrue(full.contains("<dc:creator>Simon &amp; Garfunkel</dc:creator>"))
        assertTrue(full.contains("<upnp:album>Best &lt;Of&gt;</upnp:album>"))
        assertTrue(full.contains("<upnp:albumArtURI>https://example.com/art.jpg?a=1&amp;b=2</upnp:albumArtURI>"))
        assertTrue(full.contains("<upnp:class>object.item.audioItem.musicTrack</upnp:class>"))
    }

    @Test
    fun buildLocalContainerDidlMetadataSetsParentIdAndEscapes() {
        val didl = SonosXmlUtils.buildLocalContainerDidlMetadata(
            objectId = "A:ALBUM/Best & \"Hits\"",
            parentId = "A:ALBUM",
            title = "Best <Hits> & More",
        )
        assertTrue(didl.contains("""<container id="A:ALBUM/Best &amp; &quot;Hits&quot;" parentID="A:ALBUM" restricted="true">"""))
        assertTrue(didl.contains("<dc:title>Best &lt;Hits&gt; &amp; More</dc:title>"))
        assertTrue(didl.contains("<upnp:class>object.container</upnp:class>"))
    }

    @Test
    fun parseAlarmListHandlesAttributesChildFallbackVolumeClampAndEmpty() {
        assertTrue(SonosXmlUtils.parseAlarmList("").isEmpty())
        assertTrue(SonosXmlUtils.parseAlarmList("   ").isEmpty())

        val xml = """
            <Alarms>
              <Alarm ID="1" StartTime="07:30:00" Duration="01:00:00" Recurrence="WEEKDAYS" Enabled="1"
                     RoomUUID="RINCON_ROOM_A" ProgramURI="x-rincon-buzzer:0" ProgramMetaData=""
                     PlayMode="NORMAL" Volume="140" IncludeLinkedZones="1" />
              <Alarm>
                <ID>2</ID>
                <StartLocalTime>09:15:00</StartLocalTime>
                <Duration>00:45:00</Duration>
                <Recurrence>ON_06</Recurrence>
                <Enabled>false</Enabled>
                <RoomUUID>RINCON_ROOM_B</RoomUUID>
                <ProgramURI>x-sonosapi-stream:s12345</ProgramURI>
                <ProgramMetaData>&lt;DIDL-Lite/&gt;</ProgramMetaData>
                <PlayMode>SHUFFLE</PlayMode>
                <Volume>-10</Volume>
                <IncludeLinkedZones>0</IncludeLinkedZones>
              </Alarm>
            </Alarms>
        """.trimIndent()

        val alarms = SonosXmlUtils.parseAlarmList(xml)
        assertEquals(2, alarms.size)

        val first = alarms[0]
        assertEquals("1", first.id)
        assertEquals("07:30:00", first.startLocalTime)
        assertEquals("01:00:00", first.duration)
        assertEquals("WEEKDAYS", first.recurrence)
        assertTrue(first.enabled)
        assertEquals("RINCON_ROOM_A", first.roomUuid)
        assertEquals(100, first.volume)
        assertTrue(first.includeLinkedZones)

        val second = alarms[1]
        assertEquals("2", second.id)
        assertEquals("09:15:00", second.startLocalTime)
        assertEquals("00:45:00", second.duration)
        assertEquals("ON_06", second.recurrence)
        assertFalse(second.enabled)
        assertEquals("RINCON_ROOM_B", second.roomUuid)
        assertEquals("x-sonosapi-stream:s12345", second.programUri)
        assertEquals("<DIDL-Lite/>", second.programMetaData)
        assertEquals("SHUFFLE", second.playMode)
        assertEquals(0, second.volume)
        assertFalse(second.includeLinkedZones)
    }
}
