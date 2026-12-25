package de.sonosmusiccontroller.app.system

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import de.sonosmusiccontroller.app.data.model.NfcTagAction
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object NfcSonosHelper {

    const val SCHEME = "sonoscontroller"
    const val HOST = "open"

    const val ACTION_PLAY_FAVORITE = "play_favorite"
    const val ACTION_PLAY_RADIO = "play_radio"
    const val ACTION_RUN_SCENE = "run_scene"
    const val ACTION_PAUSE_ALL = "pause_all"

    private val SUPPORTED_ACTIONS = setOf(
        ACTION_PLAY_FAVORITE,
        ACTION_PLAY_RADIO,
        ACTION_RUN_SCENE,
        ACTION_PAUSE_ALL,
    )

    fun buildUri(action: NfcTagAction): String {
        val params = mutableListOf<Pair<String, String>>()
        val cleanAction = action.action.trim()
        if (cleanAction.isNotEmpty()) {
            params.add("action" to cleanAction)
        }
        action.targetId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("target_id" to it)
        }
        action.targetSource?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("target_source" to it)
        }
        action.deviceId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("device_id" to it)
        }

        val query = params.joinToString("&") { (key, value) ->
            "${encodeParam(key)}=${encodeParam(value)}"
        }
        return if (query.isEmpty()) {
            "$SCHEME://$HOST"
        } else {
            "$SCHEME://$HOST?$query"
        }
    }

    fun parseUri(rawUri: String): NfcTagAction? {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) return null

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return null
        if (!uri.host.equals(HOST, ignoreCase = true)) return null

        val params = parseQueryParams(uri.rawQuery)
        val rawAction = params["action"]?.trim()?.lowercase(Locale.ROOT)
        val deviceId = params["device_id"]?.trim()?.ifBlank { null }

        if (!rawAction.isNullOrEmpty()) {
            if (rawAction !in SUPPORTED_ACTIONS) return null
            val targetId = params["target_id"]?.trim()?.ifBlank { null }
            val targetSource = params["target_source"]?.trim()?.ifBlank { null }
            if (rawAction != ACTION_PAUSE_ALL && targetId == null) return null
            return NfcTagAction(
                action = rawAction,
                targetId = targetId,
                targetSource = targetSource,
                deviceId = deviceId,
            )
        }

        // Rückwärtskompatibilität für ältere Deep-Links (favorite_id & source)
        val legacyFavoriteId = params["favorite_id"]?.trim()?.ifBlank { null } ?: return null
        val legacySource = params["source"]?.trim()?.ifBlank { null }
        return NfcTagAction(
            action = ACTION_PLAY_FAVORITE,
            targetId = legacyFavoriteId,
            targetSource = legacySource,
            deviceId = deviceId,
        )
    }

    fun writeNdefUriToTag(tag: Tag, uriString: String): Result<Unit> {
        val cleanUri = uriString.trim()
        if (cleanUri.isEmpty()) {
            return Result.failure(IllegalArgumentException("Keine gültige Aktion zum Beschreiben des NFC-Tags."))
        }

        val message = NdefMessage(arrayOf(NdefRecord.createUri(cleanUri)))
        val payloadSize = message.toByteArray().size

        val ndef = Ndef.get(tag)
        if (ndef != null) {
            return try {
                ndef.connect()
                if (!ndef.isWritable) {
                    Result.failure(IllegalStateException("Der NFC-Tag ist schreibgeschützt."))
                } else if (ndef.maxSize < payloadSize) {
                    Result.failure(
                        IllegalStateException(
                            "Der NFC-Tag hat zu wenig Speicher ($payloadSize Byte benötigt, ${ndef.maxSize} Byte verfügbar).",
                        ),
                    )
                } else {
                    ndef.writeNdefMessage(message)
                    Result.success(Unit)
                }
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(
                        "NFC-Tag konnte nicht beschrieben werden. Bitte halte den Tag ruhig an das Gerät.",
                        e,
                    ),
                )
            } finally {
                runCatching { ndef.close() }
            }
        }

        val formatable = NdefFormatable.get(tag)
        if (formatable != null) {
            return try {
                formatable.connect()
                formatable.format(message)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(
                        "NFC-Tag konnte nicht formatiert und beschrieben werden.",
                        e,
                    ),
                )
            } finally {
                runCatching { formatable.close() }
            }
        }

        return Result.failure(
            IllegalStateException("Dieser NFC-Tag wird nicht unterstützt (kein NDEF-Format)."),
        )
    }

    fun extractUriFromNfcIntent(intent: Intent?): String? {
        if (intent == null) return null

        val dataString = intent.dataString?.trim()?.takeIf { it.isNotEmpty() }
        if (dataString != null && dataString.startsWith("$SCHEME://", ignoreCase = true)) {
            return dataString
        }

        val rawMessages: Array<*>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
        }

        if (rawMessages != null) {
            for (entry in rawMessages) {
                val msg = entry as? NdefMessage ?: continue
                for (record in msg.records) {
                    val uriText = runCatching { record.toUri()?.toString() }.getOrNull()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    if (uriText != null) {
                        return uriText
                    }
                }
            }
        }

        if (intent.action == NfcAdapter.ACTION_NDEF_DISCOVERED && dataString != null) {
            return dataString
        }

        return dataString
    }

    private fun encodeParam(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

    private fun decodeParam(value: String): String {
        return runCatching {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        }.getOrDefault(value)
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val parts = pair.split('=', limit = 2)
            val key = decodeParam(parts[0]).trim()
            if (key.isEmpty()) continue
            val value = if (parts.size > 1) decodeParam(parts[1]) else ""
            map[key] = value
        }
        return map
    }
}
