package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun normalizeBackendUrlHandlesSchemeAndTrailingSlash() {
        assertEquals("https://example.ts.net:8448", UrlUtils.normalizeBackendUrl("https://example.ts.net:8448/"))
        assertEquals("http://192.168.1.100:8780", UrlUtils.normalizeBackendUrl("  http://192.168.1.100:8780/// "))
        assertEquals("https://my-host.local:8448", UrlUtils.normalizeBackendUrl("my-host.local:8448/"))
        assertEquals("", UrlUtils.normalizeBackendUrl("   "))
    }

    @Test
    fun isValidBackendUrlChecksHttpAndHost() {
        assertTrue(UrlUtils.isValidBackendUrl("https://mein-host.ts.net:8448"))
        assertTrue(UrlUtils.isValidBackendUrl("http://192.168.1.100:8780"))
        assertFalse(UrlUtils.isValidBackendUrl(""))
        assertFalse(UrlUtils.isValidBackendUrl("ftp://192.168.1.100:21"))
    }

    @Test
    fun buildWebSocketUrlUsesMatchingSchemeAndEncodesToken() {
        assertEquals(
            "wss://host.example:8448/api/v1/events?token=abc%2B123",
            UrlUtils.buildWebSocketUrl("https://host.example:8448/", "abc+123"),
        )
        assertEquals(
            "ws://192.168.1.100:8780/api/v1/events?token=secret",
            UrlUtils.buildWebSocketUrl("http://192.168.1.100:8780", "secret"),
        )
    }

    @Test
    fun resolveMediaUrlResolvesRelativeAndKeepsAbsolute() {
        assertEquals(
            "https://host.example:8448/api/v1/artwork?url=xyz",
            UrlUtils.resolveMediaUrl("/api/v1/artwork?url=xyz", "https://host.example:8448/"),
        )
        assertEquals(
            "https://host.example:8448/api/v1/local-media/cover/t1",
            UrlUtils.resolveMediaUrl("api/v1/local-media/cover/t1", "https://host.example:8448"),
        )
        assertEquals(
            "https://m.media-amazon.com/images/cover.jpg",
            UrlUtils.resolveMediaUrl("https://m.media-amazon.com/images/cover.jpg", "https://host.example:8448"),
        )
        assertNull(UrlUtils.resolveMediaUrl("  ", "https://host.example:8448"))
    }

    @Test
    fun isSameOriginProtectsBearerToken() {
        assertTrue(
            UrlUtils.isSameOrigin(
                "https://host.example:8448/api/v1/artwork?url=1",
                "https://host.example:8448",
            )
        )
        assertFalse(
            UrlUtils.isSameOrigin(
                "https://m.media-amazon.com/cover.jpg",
                "https://host.example:8448",
            )
        )
        assertFalse(
            UrlUtils.isSameOrigin(
                "http://host.example:80/api/v1/devices",
                "https://host.example:8448",
            )
        )
    }

    @Test
    fun redactTokenInLogMasksTokenQueryParam() {
        assertEquals(
            "GET wss://host/api/v1/events?token=***&foo=bar",
            UrlUtils.redactTokenInLog("GET wss://host/api/v1/events?token=supersecret123&foo=bar"),
        )
    }
}
