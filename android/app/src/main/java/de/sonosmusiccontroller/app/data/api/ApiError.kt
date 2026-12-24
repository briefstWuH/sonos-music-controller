package de.sonosmusiccontroller.app.data.api

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class SonosApiException(
    val code: String,
    override val message: String,
    val httpStatus: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    val isAmazonAuthRequired: Boolean
        get() = code.equals("AMAZON_AUTH_REQUIRED", ignoreCase = true)

    val isDeviceUnreachable: Boolean
        get() = code.equals("DEVICE_UNREACHABLE", ignoreCase = true)
}

object ApiErrorMapper {

    fun map(throwable: Throwable): SonosApiException {
        if (throwable is SonosApiException) return throwable
        return when (throwable) {
            is UnknownHostException -> SonosApiException(
                code = "NETWORK_HOST",
                message = "Zieladresse nicht gefunden. Prüfe WLAN-Verbindung und IP-Adresse.",
                cause = throwable,
            )
            is NoRouteToHostException -> SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Lautsprecher im lokalen WLAN nicht erreichbar.",
                httpStatus = 503,
                cause = throwable,
            )
            is SocketTimeoutException -> SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Zeitüberschreitung beim Verbindungsaufbau zum Lautsprecher oder Dienst.",
                httpStatus = 503,
                cause = throwable,
            )
            is ConnectException -> SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Verbindung abgelehnt. Ist der Sonos-Lautsprecher eingeschaltet und im selben WLAN?",
                httpStatus = 503,
                cause = throwable,
            )
            is SSLException -> SonosApiException(
                code = "SSL_ERROR",
                message = "Sichere HTTPS-Verbindung zu Amazon Music konnte nicht aufgebaut werden.",
                cause = throwable,
            )
            is IOException -> SonosApiException(
                code = "NETWORK_IO",
                message = "Netzwerkfehler bei der direkten Kommunikation.",
                cause = throwable,
            )
            else -> SonosApiException(
                code = "UNKNOWN",
                message = throwable.message?.takeIf { it.isNotBlank() && !it.contains("Exception") }
                    ?: "Ein unerwarteter Fehler ist aufgetreten.",
                cause = throwable,
            )
        }
    }

    fun localizeError(code: String, httpStatus: Int?, detailMessage: String?): String {
        return when (code.uppercase()) {
            "AMAZON_AUTH_REQUIRED" ->
                detailMessage ?: "Bitte melde dich erneut bei Amazon Music an."
            "DEVICE_UNREACHABLE" ->
                detailMessage ?: "Der Sonos-Lautsprecher ist derzeit im WLAN nicht erreichbar."
            "INVALID_STREAM_URL" ->
                detailMessage ?: "Die Stream-Adresse ist ungültig oder wird nicht unterstützt."
            "INVALID_IP" ->
                detailMessage ?: "Bitte gib eine gültige IPv4-Adresse ein (z. B. 192.168.1.50)."
            "NOT_SUPPORTED" ->
                detailMessage ?: "Diese Funktion wird von diesem Lautsprecher nicht unterstützt."
            "NOT_FOUND" ->
                detailMessage ?: "Der angeforderte Eintrag wurde nicht gefunden."
            "UPNP_ERROR" ->
                detailMessage ?: "Der Sonos-Lautsprecher hat den Befehl abgelehnt."
            else -> detailMessage ?: when (httpStatus) {
                401 -> "Anmeldung bei Amazon Music erforderlich."
                404 -> "Eintrag nicht gefunden."
                502, 503, 504 -> "Lautsprecher oder Musikdienst vorübergehend nicht erreichbar."
                else -> "Fehler bei der Kommunikation (${httpStatus ?: code})."
            }
        }
    }
}
