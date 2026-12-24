package de.sonosmusiccontroller.app.data.api

import java.net.URI
import java.net.URLEncoder

object UrlUtils {
    const val PLACEHOLDER_HOST = "sonos-backend.invalid"
    const val PLACEHOLDER_BASE_URL = "https://$PLACEHOLDER_HOST/"

    fun normalizeBackendUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.contains("://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme.trimEnd('/')
    }

    fun isValidBackendUrl(raw: String): Boolean {
        val normalized = normalizeBackendUrl(raw)
        if (normalized.isEmpty()) return false
        return try {
            val uri = URI(normalized)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun buildWebSocketUrl(backendUrl: String, token: String): String? {
        val normalized = normalizeBackendUrl(backendUrl)
        if (!isValidBackendUrl(normalized)) return null
        val wsBase = when {
            normalized.startsWith("https://", ignoreCase = true) ->
                "wss://" + normalized.substring(8)
            normalized.startsWith("http://", ignoreCase = true) ->
                "ws://" + normalized.substring(7)
            else -> return null
        }
        val encodedToken = URLEncoder.encode(token.trim(), Charsets.UTF_8.name())
        return "$wsBase/api/v1/events?token=$encodedToken"
    }

    fun resolveMediaUrl(rawUrl: String?, backendUrl: String): String? {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty()) return null
        if (candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true)
        ) {
            return candidate
        }
        val normalizedBase = normalizeBackendUrl(backendUrl)
        if (!isValidBackendUrl(normalizedBase)) return null
        val path = if (candidate.startsWith("/")) candidate else "/$candidate"
        return "$normalizedBase$path"
    }

    fun isSameOrigin(targetUrl: String, backendUrl: String): Boolean {
        return try {
            val target = URI(targetUrl)
            val base = URI(normalizeBackendUrl(backendUrl))
            target.scheme?.equals(base.scheme, ignoreCase = true) == true &&
                target.host?.equals(base.host, ignoreCase = true) == true &&
                effectivePort(target) == effectivePort(base)
        } catch (_: Exception) {
            false
        }
    }

    fun redactTokenInLog(message: String): String {
        return message.replace(Regex("([?&]token=)[^&\\s]+", RegexOption.IGNORE_CASE), "$1***")
    }

    private fun effectivePort(uri: URI): Int {
        if (uri.port != -1) return uri.port
        return if (uri.scheme?.equals("https", ignoreCase = true) == true) 443 else 80
    }
}
