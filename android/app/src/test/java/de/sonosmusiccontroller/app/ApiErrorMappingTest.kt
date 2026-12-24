package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.ApiErrorMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ApiErrorMappingTest {

    @Test
    fun parsesAmazonAuthRequiredEnvelope() {
        val body = """{"error":{"code":"AMAZON_AUTH_REQUIRED","message":"Bitte melde dich bei Amazon Music an."}}"""
        val err = ApiErrorMapper.parseErrorBody(401, body)
        assertTrue(err.isAmazonAuthRequired)
        assertFalse(err.isUnauthorized)
        assertEquals("AMAZON_AUTH_REQUIRED", err.code)
        assertEquals("Bitte melde dich bei Amazon Music an.", err.message)
    }

    @Test
    fun parsesUnauthorizedEnvelope() {
        val body = """{"error":{"code":"UNAUTHORIZED","message":"Invalid token"}}"""
        val err = ApiErrorMapper.parseErrorBody(401, body)
        assertTrue(err.isUnauthorized)
        assertFalse(err.isAmazonAuthRequired)
        assertTrue(err.message.contains("API-Token"))
    }

    @Test
    fun parsesFallbackStatusWhenBodyMissing() {
        val err = ApiErrorMapper.parseErrorBody(503, null)
        assertEquals("DEVICE_UNREACHABLE", err.code)
        assertTrue(err.message.contains("nicht erreichbar"))
    }

    @Test
    fun mapsNetworkExceptionsToGermanMessages() {
        val hostErr = ApiErrorMapper.map(UnknownHostException("host"))
        assertEquals("NETWORK_HOST", hostErr.code)
        assertTrue(hostErr.message.contains("Backend-Server"))

        val timeoutErr = ApiErrorMapper.map(SocketTimeoutException("timeout"))
        assertEquals("NETWORK_TIMEOUT", timeoutErr.code)
        assertTrue(timeoutErr.message.contains("Zeitüberschreitung"))
    }
}
