package de.sonosmusiccontroller.app.data.direct

import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.model.RadioBrowserStation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class RadioBrowserClient(
    baseClient: OkHttpClient,
    private val json: Json = NetworkClientFactory.json,
    private val baseUrls: List<String> = DEFAULT_MIRRORS,
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class RadioBrowserStationDto(
        val stationuuid: String = "",
        val name: String = "",
        val url: String = "",
        @SerialName("url_resolved") val urlResolved: String = "",
        val favicon: String? = null,
        val countrycode: String? = null,
        val tags: String? = null,
        val codec: String? = null,
        val bitrate: Int = 0,
        val votes: Int = 0,
    )

    suspend fun searchStations(
        query: String = "",
        countryCode: String? = null,
        tag: String? = null,
        limit: Int = 30,
    ): List<RadioBrowserStation> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 100)
        executeWithFallback { baseUrl ->
            val builder = baseUrl.toHttpUrlOrNull()?.newBuilder() ?: return@executeWithFallback null
            builder.addPathSegments("json/stations/search")
                .addQueryParameter("hidebroken", "true")
                .addQueryParameter("order", "votes")
                .addQueryParameter("reverse", "true")
                .addQueryParameter("limit", safeLimit.toString())

            val cleanQuery = query.trim()
            if (cleanQuery.isNotEmpty()) {
                builder.addQueryParameter("name", cleanQuery)
            }
            val cleanCountry = countryCode?.trim()?.uppercase(Locale.ROOT)
            if (!cleanCountry.isNullOrBlank()) {
                builder.addQueryParameter("countrycode", cleanCountry)
            }
            val cleanTag = tag?.trim()
            if (!cleanTag.isNullOrBlank()) {
                builder.addQueryParameter("tag", cleanTag)
            }
            builder.build()
        }
    }

    suspend fun getTopStations(
        countryCode: String? = null,
        limit: Int = 30,
    ): List<RadioBrowserStation> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 100)
        val cleanCountry = countryCode?.trim()?.uppercase(Locale.ROOT)?.ifBlank { null }
        executeWithFallback { baseUrl ->
            val builder = baseUrl.toHttpUrlOrNull()?.newBuilder() ?: return@executeWithFallback null
            if (cleanCountry != null) {
                builder.addPathSegments("json/stations/bycountrycodeexact")
                    .addPathSegment(cleanCountry)
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", safeLimit.toString())
            } else {
                builder.addPathSegments("json/stations/topvote")
                    .addPathSegment(safeLimit.toString())
                    .addQueryParameter("hidebroken", "true")
            }
            builder.build()
        }
    }

    private fun executeWithFallback(
        urlBuilder: (String) -> HttpUrl?,
    ): List<RadioBrowserStation> {
        var lastError: Throwable? = null
        val mirrors = baseUrls.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }

        for (mirror in mirrors) {
            val url = urlBuilder(mirror) ?: continue
            val request = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (response.code >= 500) {
                        lastError = IOException("HTTP ${response.code}")
                        return@use
                    }
                    if (!response.isSuccessful) {
                        throw SonosApiException(
                            code = "HTTP_${response.code}",
                            message = "Radio-Suche fehlgeschlagen (HTTP ${response.code}).",
                            httpStatus = response.code,
                        )
                    }
                    val body = response.body?.string().orEmpty()
                    val dtos = json.decodeFromString(
                        ListSerializer(RadioBrowserStationDto.serializer()),
                        body,
                    )
                    return dtos.mapNotNull(::mapStation)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (apiEx: SonosApiException) {
                throw apiEx
            } catch (e: IOException) {
                lastError = e
            } catch (e: Exception) {
                // Invalid JSON or serialization error -> try next mirror
                lastError = e
            }
        }

        throw SonosApiException(
            code = "NETWORK_IO",
            message = "Radio-Suche ist derzeit nicht erreichbar.",
            httpStatus = 502,
            cause = lastError,
        )
    }

    private fun mapStation(dto: RadioBrowserStationDto): RadioBrowserStation? {
        val cleanName = dto.name.trim()
        if (cleanName.isBlank()) return null

        val streamUrl = dto.urlResolved.trim().ifBlank { dto.url.trim() }
        if (!UrlUtils.isValidStreamUrl(streamUrl)) return null

        return RadioBrowserStation(
            stationUuid = dto.stationuuid.trim().ifBlank { streamUrl },
            name = cleanName,
            streamUrl = streamUrl,
            favicon = dto.favicon?.trim()?.ifBlank { null },
            countryCode = dto.countrycode?.trim()?.ifBlank { null },
            tags = dto.tags?.trim()?.ifBlank { null },
            codec = dto.codec?.trim()?.ifBlank { null },
            bitrate = dto.bitrate.coerceAtLeast(0),
            votes = dto.votes.coerceAtLeast(0),
        )
    }

    companion object {
        val DEFAULT_MIRRORS: List<String> = listOf(
            "https://de1.api.radio-browser.info",
            "https://at1.api.radio-browser.info",
            "https://nl1.api.radio-browser.info",
        )
        private const val USER_AGENT = "SonosMusicController-Android/1.0"
    }
}
