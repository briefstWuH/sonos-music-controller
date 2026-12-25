package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun validatesIpv4Addresses() {
        assertTrue(UrlUtils.isValidIpv4("192.168.1.50"))
        assertTrue(UrlUtils.isValidIpv4("10.0.0.1"))
        assertTrue(UrlUtils.isValidIpv4("192.168.1.50"))
        assertFalse(UrlUtils.isValidIpv4("999.1.1.1"))
        assertFalse(UrlUtils.isValidIpv4("192.168.1"))
        assertFalse(UrlUtils.isValidIpv4("sonos.local"))
        assertFalse(UrlUtils.isValidIpv4(""))
    }

    @Test
    fun normalizesIpAddressInput() {
        assertEquals("192.168.1.50", UrlUtils.normalizeIpAddress("http://192.168.1.50:1400/xml/device_description.xml"))
        assertEquals("192.168.1.50", UrlUtils.normalizeIpAddress("  192.168.1.50  "))
    }

    @Test
    fun validatesRadioStreamUrls() {
        assertTrue(UrlUtils.isValidStreamUrl("https://streams.br.de/bayern3_2.m3u"))
        assertTrue(UrlUtils.isValidStreamUrl("http://ice1.somafm.com/groovesalad-128-mp3"))
        assertFalse(UrlUtils.isValidStreamUrl("ftp://example.com/stream.mp3"))
        assertFalse(UrlUtils.isValidStreamUrl(""))
    }

    @Test
    fun resolvesSpeakerRelativeArtworkAgainstSpeakerIp() {
        assertEquals(
            "http://192.168.1.50:1400/getaa?s=1&u=abc",
            UrlUtils.resolveSpeakerArtworkUrl("/getaa?s=1&u=abc", "192.168.1.50"),
        )
        assertEquals(
            "https://m.media-amazon.com/images/cover.jpg",
            UrlUtils.resolveSpeakerArtworkUrl("https://m.media-amazon.com/images/cover.jpg", "192.168.1.50"),
        )
        assertEquals(
            "https://cdn-profiles.tunein.com/s99172/images/logog.jpg?t=1",
            UrlUtils.resolveSpeakerArtworkUrl(
                "https://sali.sonos.superhi.fi/image?w=60&image=https%3A%2F%2Fcdn-profiles.tunein.com%2Fs99172%2Fimages%2Flogog.jpg%3Ft%3D1&partnerId=tunein",
                "192.168.1.50",
            ),
        )
        assertNull(UrlUtils.resolveSpeakerArtworkUrl("  ", "192.168.1.50"))
    }

    @Test
    fun redactsAmazonTokensInLogs() {
        val raw = "<loginToken><token>SECRET_TOK</token><key>SECRET_KEY</key></loginToken>"
        val redacted = UrlUtils.redactSecretsInLog(raw)
        assertFalse(redacted.contains("SECRET_TOK"))
        assertFalse(redacted.contains("SECRET_KEY"))
        assertTrue(redacted.contains("<token>***</token>"))
        assertTrue(redacted.contains("<key>***</key>"))
    }
}
