package de.sonosmusiccontroller.app.data.api

import java.net.URI

object UrlUtils {
    private val IPV4_REGEX = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    )

    fun isValidIpv4(raw: String): Boolean {
        return IPV4_REGEX.matches(raw.trim())
    }

    fun normalizeIpAddress(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore(":")
        return cleaned.trim()
    }

    fun isValidStreamUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun speakerBaseUrl(ipAddress: String, port: Int = 1400): String {
        return "http://${normalizeIpAddress(ipAddress)}:$port"
    }

    fun resolveSpeakerArtworkUrl(rawUrl: String?, speakerIp: String?): String? {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty()) return null
        if (candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true)
        ) {
            return unwrapSonosThumbnailProxy(candidate) ?: candidate
        }
        val ip = speakerIp?.let(::normalizeIpAddress).orEmpty()
        if (ip.isEmpty()) return null
        val path = if (candidate.startsWith("/")) candidate else "/$candidate"
        return "http://$ip:1400$path"
    }

    private fun unwrapSonosThumbnailProxy(url: String): String? {
        return runCatching {
            val uri = URI(url)
            val host = uri.host?.lowercase() ?: return@runCatching null
            if (host != "sali.sonos.superhi.fi") return@runCatching null
            val query = uri.rawQuery ?: return@runCatching null
            val imageParam = query.split('&')
                .firstOrNull { it.startsWith("image=") }
                ?.substringAfter("image=")
                ?.takeIf { it.isNotBlank() }
                ?: return@runCatching null
            val decoded = java.net.URLDecoder.decode(imageParam, Charsets.UTF_8.name())
            if (decoded.startsWith("https://", ignoreCase = true) ||
                decoded.startsWith("http://", ignoreCase = true)
            ) {
                decoded
            } else {
                null
            }
        }.getOrNull()
    }

    fun extractHostFromUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return runCatching { URI(rawUrl.trim()).host }.getOrNull()
    }

    fun redactSecretsInLog(message: String): String {
        return message
            .replace(Regex("(<token>)[^<]+(</token>)", RegexOption.IGNORE_CASE), "$1***$2")
            .replace(Regex("(<key>)[^<]+(</key>)", RegexOption.IGNORE_CASE), "$1***$2")
            .replace(Regex("(<authToken>)[^<]+(</authToken>)", RegexOption.IGNORE_CASE), "$1***$2")
            .replace(Regex("(<privateKey>)[^<]+(</privateKey>)", RegexOption.IGNORE_CASE), "$1***$2")
            .replace(Regex("([?&]token=)[^&\\s]+", RegexOption.IGNORE_CASE), "$1***")
    }
}
