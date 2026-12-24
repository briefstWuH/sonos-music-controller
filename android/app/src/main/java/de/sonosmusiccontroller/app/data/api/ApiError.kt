package de.sonosmusiccontroller.app.data.api

import de.sonosmusiccontroller.app.data.model.ApiErrorEnvelope
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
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

    val isUnauthorized: Boolean
        get() = code.equals("UNAUTHORIZED", ignoreCase = true) ||
            (httpStatus == 401 && !isAmazonAuthRequired)
}

object ApiErrorMapper {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun map(throwable: Throwable): SonosApiException {
        if (throwable is SonosApiException) return throwable
        return when (throwable) {
            is HttpException -> mapHttpException(throwable)
            is UnknownHostException -> SonosApiException(
                code = "NETWORK_HOST",
                message = "Backend-Server nicht gefunden. Prüfe die Server-Adresse in den Einstellungen.",
                cause = throwable,
            )
            is SocketTimeoutException -> SonosApiException(
                code = "NETWORK_TIMEOUT",
                message = "Zeitüberschreitung bei der Verbindung zum Backend.",
                cause = throwable,
            )
            is ConnectException -> SonosApiException(
                code = "NETWORK_CONNECT",
                message = "Verbindung zum Backend abgelehnt. Ist der Dienst erreichbar?",
                cause = throwable,
            )
            is SSLException -> SonosApiException(
                code = "SSL_ERROR",
                message = "Sichere HTTPS-Verbindung konnte nicht aufgebaut werden.",
                cause = throwable,
            )
            is IOException -> SonosApiException(
                code = "NETWORK_IO",
                message = "Netzwerkfehler bei der Kommunikation mit dem Backend.",
                cause = throwable,
            )
            else -> SonosApiException(
                code = "UNKNOWN",
                message = "Ein unerwarteter Fehler ist aufgetreten. Bitte erneut versuchen.",
                cause = throwable,
            )
        }
    }

    fun mapHttpException(exception: HttpException): SonosApiException {
        val status = exception.code()
        val body = runCatching { exception.response()?.errorBody()?.string() }.getOrNull()
        return parseErrorBody(status, body, exception)
    }

    fun parseErrorBody(
        httpStatus: Int,
        rawBody: String?,
        cause: Throwable? = null,
    ): SonosApiException {
        val envelope = rawBody?.takeIf { it.isNotBlank() }?.let { body ->
            runCatching { json.decodeFromString(ApiErrorEnvelope.serializer(), body) }.getOrNull()
        }
        val code = envelope?.error?.code?.takeIf { it.isNotBlank() } ?: defaultCodeForStatus(httpStatus)
        val serverMessage = envelope?.error?.message?.takeIf { it.isNotBlank() }
            ?: envelope?.detail?.takeIf { it.isNotBlank() }
        val userMessage = localizeError(code, httpStatus, serverMessage)
        return SonosApiException(
            code = code,
            message = userMessage,
            httpStatus = httpStatus,
            cause = cause,
        )
    }

    fun localizeError(code: String, httpStatus: Int?, serverMessage: String?): String {
        return when (code.uppercase()) {
            "AMAZON_AUTH_REQUIRED" ->
                serverMessage ?: "Bitte melde dich bei Amazon Music an."
            "UNAUTHORIZED" ->
                "Anmeldung fehlgeschlagen. Bitte prüfe dein API-Token in den Einstellungen."
            "DEVICE_UNREACHABLE" ->
                serverMessage ?: "Der ausgewählte Sonos-Lautsprecher ist derzeit nicht erreichbar."
            "INVALID_STREAM_URL" ->
                serverMessage ?: "Die Stream-Adresse ist ungültig oder wird nicht unterstützt."
            "RATE_LIMITED" ->
                "Zu viele Anfragen. Bitte warte einen Moment und versuche es erneut."
            "NOT_SUPPORTED" ->
                serverMessage ?: "Diese Funktion wird von diesem Lautsprecher nicht unterstützt."
            "NOT_FOUND" ->
                serverMessage ?: "Der angeforderte Eintrag wurde nicht gefunden."
            "VALIDATION_ERROR" ->
                serverMessage ?: "Bitte überprüfe deine Eingaben."
            "UPNP_ERROR" ->
                serverMessage ?: "Der Sonos-Lautsprecher hat den Befehl abgelehnt."
            else -> serverMessage ?: when (httpStatus) {
                401 -> "Nicht autorisiert. Bitte prüfe dein API-Token."
                403 -> "Zugriff verweigert."
                404 -> "Eintrag nicht gefunden."
                422 -> "Ungültige Eingabe."
                429 -> "Zu viele Anfragen. Bitte kurz warten."
                502, 503, 504 -> "Backend oder Lautsprecher ist vorübergehend nicht erreichbar."
                else -> "Fehler bei der Kommunikation mit dem Backend (Code $httpStatus)."
            }
        }
    }

    private fun defaultCodeForStatus(status: Int): String = when (status) {
        401 -> "UNAUTHORIZED"
        404 -> "NOT_FOUND"
        422 -> "VALIDATION_ERROR"
        429 -> "RATE_LIMITED"
        502 -> "UPNP_ERROR"
        503 -> "DEVICE_UNREACHABLE"
        else -> "HTTP_$status"
    }
}
