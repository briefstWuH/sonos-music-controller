package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.ApiErrorMapper
import de.sonosmusiccontroller.app.data.api.SonosApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ApiErrorMappingTest {

    @Test
    fun preservesSonosApiExceptionFlags() {
        val authErr = SonosApiException("AMAZON_AUTH_REQUIRED", "Bitte anmelden.", 401)
        assertTrue(authErr.isAmazonAuthRequired)
        assertFalse(authErr.isDeviceUnreachable)

        val unreachErr = SonosApiException("DEVICE_UNREACHABLE", "Offline", 503)
        assertTrue(unreachErr.isDeviceUnreachable)
        assertFalse(unreachErr.isAmazonAuthRequired)
    }

    @Test
    fun mapsNetworkExceptionsToGermanMessages() {
        val hostErr = ApiErrorMapper.map(UnknownHostException("host"))
        assertEquals("NETWORK_HOST", hostErr.code)
        assertTrue(hostErr.message.contains("WLAN"))

        val timeoutErr = ApiErrorMapper.map(SocketTimeoutException("timeout"))
        assertEquals("DEVICE_UNREACHABLE", timeoutErr.code)
        assertTrue(timeoutErr.message.contains("Zeitüberschreitung"))

        val connErr = ApiErrorMapper.map(ConnectException("refused"))
        assertEquals("DEVICE_UNREACHABLE", connErr.code)
        assertTrue(connErr.message.contains("Sonos-Lautsprecher"))
    }

    @Test
    fun localizesErrorCodesInGerman() {
        assertTrue(ApiErrorMapper.localizeError("INVALID_IP", 422, null).contains("IPv4"))
        assertTrue(ApiErrorMapper.localizeError("AMAZON_AUTH_REQUIRED", 401, null).contains("Amazon Music"))
        assertTrue(ApiErrorMapper.localizeError("UPNP_ERROR", 502, null).contains("abgelehnt"))
    }
}
