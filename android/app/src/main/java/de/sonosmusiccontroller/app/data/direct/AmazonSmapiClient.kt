package de.sonosmusiccontroller.app.data.direct

import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.model.AmazonAuthBeginResponse
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.AmazonTokenPair
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.MusicListResponse
import de.sonosmusiccontroller.app.data.model.PendingAmazonLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.IOException
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

interface AmazonTokenStore {
    fun loadTokens(): AmazonTokenPair?
    fun saveTokens(tokens: AmazonTokenPair)
    fun clearTokens()
    fun loadPendingLink(): PendingAmazonLink?
    fun savePendingLink(link: PendingAmazonLink)
    fun clearPendingLink()
}

data class AmazonServiceEndpoint(
    val serviceId: Int,
    val serviceType: Int,
    val secureUri: String,
    val manifestUri: String?,
    val presentationMapUri: String?,
)

/**
 * Direkter HTTPS/SOAP-Client fuer Amazon Music SMAPI (ohne PC-Backend).
 * Implementiert AppLink-OAuth, TokenRefreshRequired-Auto-Refresh, dynamische
 * SearchCategories aus dem presentationMap-XML und exakte SoCo 0.33.2-Header.
 */
class AmazonSmapiClient(
    baseClient: OkHttpClient,
    private val soapClient: SonosSoapClient,
    private val tokenStore: AmazonTokenStore,
    private val json: Json = NetworkClientFactory.json,
    private val overrideEndpoint: String? = null,
    private val overrideDeviceId: String? = null,
    private val overrideHouseholdId: String? = null,
    private val overrideServiceId: Int? = null,
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val xmlMediaType = "text/xml; charset=\"utf-8\"".toMediaType()

    @Volatile
    private var cachedEndpoint: AmazonServiceEndpoint? = null

    @Volatile
    private var cachedDeviceId: String? = null

    @Volatile
    private var cachedHouseholdId: String? = null

    @Volatile
    private var cachedSearchPrefixMap: Map<String, String>? = null

    suspend fun resolveServiceEndpoint(speakerIp: String?): AmazonServiceEndpoint {
        if (!overrideEndpoint.isNullOrBlank()) {
            val svcId = overrideServiceId ?: DEFAULT_SERVICE_ID
            return AmazonServiceEndpoint(
                serviceId = svcId,
                serviceType = svcId * 256 + 7,
                secureUri = overrideEndpoint,
                manifestUri = null,
                presentationMapUri = null,
            )
        }
        cachedEndpoint?.let { return it }
        if (!speakerIp.isNullOrBlank()) {
            val discovered = runCatching {
                soapClient.listAvailableServices(speakerIp).firstOrNull {
                    it.name.contains("Amazon Music", ignoreCase = true) ||
                        it.secureUri.contains("amazonmusic", ignoreCase = true) ||
                        it.id == DEFAULT_SERVICE_ID
                }
            }.getOrNull()
            if (discovered != null && discovered.secureUri.isNotBlank()) {
                val resolved = AmazonServiceEndpoint(
                    serviceId = discovered.id,
                    serviceType = discovered.serviceType,
                    secureUri = discovered.secureUri,
                    manifestUri = discovered.manifestUri,
                    presentationMapUri = discovered.presentationMapUri,
                )
                cachedEndpoint = resolved
                return resolved
            }
        }
        return AmazonServiceEndpoint(
            serviceId = DEFAULT_SERVICE_ID,
            serviceType = DEFAULT_SERVICE_ID * 256 + 7,
            secureUri = FALLBACK_ENDPOINT,
            manifestUri = null,
            presentationMapUri = null,
        )
    }

    fun authStatus(serviceId: String = DEFAULT_SERVICE_ID.toString()): AmazonAuthStatus {
        val tokens = tokenStore.loadTokens()
        val pending = tokenStore.loadPendingLink()
        val svc = cachedEndpoint?.serviceId?.toString() ?: serviceId
        return when {
            tokens != null -> AmazonAuthStatus(
                authenticated = true,
                pending = false,
                serviceId = svc,
                lastCheckedAt = Instant.now().toString(),
                message = "Amazon Music ist verbunden.",
            )
            pending != null -> AmazonAuthStatus(
                authenticated = false,
                pending = true,
                regUrl = pending.regUrl,
                linkCode = pending.linkCode,
                serviceId = svc,
                lastCheckedAt = Instant.now().toString(),
                message = "Bitte melde dich im Browser an und bestätige anschließend die Verknüpfung.",
            )
            else -> AmazonAuthStatus(
                authenticated = false,
                pending = false,
                serviceId = svc,
                lastCheckedAt = Instant.now().toString(),
                message = "Nicht mit Amazon Music verbunden.",
            )
        }
    }

    suspend fun beginAuthentication(speakerIp: String): AmazonAuthBeginResponse {
        val endpoint = resolveServiceEndpoint(speakerIp)
        val householdId = resolveHouseholdId(speakerIp)
        val deviceId = resolveDeviceId(speakerIp)

        val responseDoc = callSmapi(
            endpoint = endpoint.secureUri,
            method = "getAppLink",
            bodyXml = "<householdId>${SonosXmlUtils.xmlEscape(householdId)}</householdId>",
            deviceId = deviceId,
            householdId = householdId,
            includeTokens = false,
        )
        val root = responseDoc.documentElement
        val regUrl = SonosXmlUtils.descendantText(root, "regUrl").orEmpty()
        val linkCode = SonosXmlUtils.descendantText(root, "linkCode").orEmpty()
        val linkDeviceId = SonosXmlUtils.descendantText(root, "linkDeviceId").orEmpty()
        if (regUrl.isBlank() || linkCode.isBlank()) {
            throw SonosApiException("UPNP_ERROR", "Amazon Music hat keinen Anmeldelink zurückgegeben.", 502)
        }
        tokenStore.savePendingLink(
            PendingAmazonLink(
                linkCode = linkCode,
                linkDeviceId = linkDeviceId,
                regUrl = regUrl,
            )
        )
        return AmazonAuthBeginResponse(
            regUrl = regUrl,
            linkCode = linkCode,
            message = "Bitte melde dich im Browser bei Amazon Music an und tippe anschließend auf „Verknüpfung abschließen“.",
        )
    }

    suspend fun completeAuthentication(speakerIp: String): AmazonAuthStatus {
        val pending = tokenStore.loadPendingLink()
            ?: return authStatus()
        val endpoint = resolveServiceEndpoint(speakerIp)
        val householdId = resolveHouseholdId(speakerIp)
        val deviceId = resolveDeviceId(speakerIp)
        val bodyXml = buildString {
            append("<householdId>${SonosXmlUtils.xmlEscape(householdId)}</householdId>")
            append("<linkCode>${SonosXmlUtils.xmlEscape(pending.linkCode)}</linkCode>")
            append("<linkDeviceId>${SonosXmlUtils.xmlEscape(pending.linkDeviceId.ifBlank { deviceId })}</linkDeviceId>")
        }
        return try {
            val doc = callSmapi(
                endpoint = endpoint.secureUri,
                method = "getDeviceAuthToken",
                bodyXml = bodyXml,
                deviceId = deviceId,
                householdId = householdId,
                includeTokens = false,
            )
            val root = doc.documentElement
            val authToken = SonosXmlUtils.descendantText(root, "authToken").orEmpty()
            val privateKey = SonosXmlUtils.descendantText(root, "privateKey").orEmpty()
            if (authToken.isBlank() || privateKey.isBlank()) {
                return AmazonAuthStatus(
                    authenticated = false,
                    pending = true,
                    regUrl = pending.regUrl,
                    linkCode = pending.linkCode,
                    serviceId = endpoint.serviceId.toString(),
                    message = "Verknüpfung noch nicht bestätigt. Bitte schließe die Anmeldung im Browser ab.",
                )
            }
            tokenStore.saveTokens(AmazonTokenPair(authToken, privateKey))
            tokenStore.clearPendingLink()
            cachedSearchPrefixMap = null
            AmazonAuthStatus(
                authenticated = true,
                pending = false,
                serviceId = endpoint.serviceId.toString(),
                lastCheckedAt = Instant.now().toString(),
                message = "Amazon Music erfolgreich verknüpft!",
            )
        } catch (err: SonosApiException) {
            if (err.code == "NOT_LINKED_RETRY") {
                AmazonAuthStatus(
                    authenticated = false,
                    pending = true,
                    regUrl = pending.regUrl,
                    linkCode = pending.linkCode,
                    serviceId = endpoint.serviceId.toString(),
                    message = "Anmeldung im Browser noch ausstehend. Bitte kurz warten und erneut tippen.",
                )
            } else {
                throw err
            }
        }
    }

    fun logout() {
        tokenStore.clearTokens()
        tokenStore.clearPendingLink()
        cachedSearchPrefixMap = null
    }

    private suspend fun getSearchPrefixMap(speakerIp: String?): Map<String, String> = withContext(Dispatchers.IO) {
        cachedSearchPrefixMap?.let { return@withContext it }
        val endpoint = resolveServiceEndpoint(speakerIp)
        val pmapUrl = endpoint.presentationMapUri ?: fetchPresentationMapUrlFromManifest(endpoint.manifestUri)
        if (!pmapUrl.isNullOrBlank()) {
            val parsed = runCatching { fetchAndParseSearchPrefixMap(pmapUrl) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                cachedSearchPrefixMap = parsed
                return@withContext parsed
            }
        }
        emptyMap()
    }

    suspend fun getSearchCategories(speakerIp: String?): List<String> {
        val map = getSearchPrefixMap(speakerIp)
        return if (map.isNotEmpty()) map.keys.toList() else DEFAULT_CATEGORIES
    }

    suspend fun search(
        speakerIp: String,
        category: String,
        query: String,
        index: Int = 0,
        count: Int = 30,
    ): MusicListResponse {
        val term = query.trim()
        if (term.isEmpty()) {
            return MusicListResponse(service = "amazon", category = category, query = term)
        }
        if (category.equals("all", ignoreCase = true)) {
            val available = getSearchCategories(speakerIp)
            val targets = listOf("tracks", "albums", "playlists", "artists")
                .filter { it in available }
                .ifEmpty { available.take(4) }
            val merged = linkedMapOf<String, MusicItem>()
            val perCatCount = (count / targets.size.coerceAtLeast(1)).coerceIn(6, 15)
            for (cat in targets) {
                val list = try {
                    searchSingleCategory(speakerIp, cat, term, 0, perCatCount)
                } catch (err: SonosApiException) {
                    if (err.isAmazonAuthRequired) throw err
                    null
                } catch (_: Exception) {
                    null
                }
                list?.items?.forEach { merged.putIfAbsent(it.id, it) }
            }
            return MusicListResponse(
                service = "amazon",
                category = "all",
                query = term,
                index = 0,
                totalReturned = merged.size,
                hasMore = false,
                items = merged.values.toList(),
            )
        }
        return searchSingleCategory(speakerIp, category, term, index, count)
    }

    private suspend fun searchSingleCategory(
        speakerIp: String,
        category: String,
        term: String,
        index: Int,
        count: Int,
    ): MusicListResponse {
        val endpoint = resolveServiceEndpoint(speakerIp)
        val householdId = resolveHouseholdId(speakerIp)
        val deviceId = resolveDeviceId(speakerIp)
        val mappedCategoryId = getSearchPrefixMap(speakerIp)[category] ?: category
        val bodyXml = buildString {
            append("<id>${SonosXmlUtils.xmlEscape(mappedCategoryId)}</id>")
            append("<term>${SonosXmlUtils.xmlEscape(term)}</term>")
            append("<index>${index.coerceAtLeast(0)}</index>")
            append("<count>${count.coerceIn(1, 100)}</count>")
        }
        val doc = callSmapi(
            endpoint = endpoint.secureUri,
            method = "search",
            bodyXml = bodyXml,
            deviceId = deviceId,
            householdId = householdId,
            includeTokens = true,
        )
        return parseMusicList(doc.documentElement, category = category, query = term, defaultIndex = index)
    }

    suspend fun browse(
        speakerIp: String,
        itemId: String = "root",
        index: Int = 0,
        count: Int = 50,
    ): MusicListResponse {
        val endpoint = resolveServiceEndpoint(speakerIp)
        val householdId = resolveHouseholdId(speakerIp)
        val deviceId = resolveDeviceId(speakerIp)
        val bodyXml = buildString {
            append("<id>${SonosXmlUtils.xmlEscape(itemId)}</id>")
            append("<index>${index.coerceAtLeast(0)}</index>")
            append("<count>${count.coerceIn(1, 100)}</count>")
        }
        val doc = callSmapi(
            endpoint = endpoint.secureUri,
            method = "getMetadata",
            bodyXml = bodyXml,
            deviceId = deviceId,
            householdId = householdId,
            includeTokens = true,
        )
        return parseMusicList(doc.documentElement, category = null, query = null, defaultIndex = index)
    }

    /**
     * Prueft vor dem Leeren der Sonos-Warteschlange, ob ein Amazon-Eintrag ueber SMAPI aufloesbar ist.
     */
    suspend fun verifyResolvable(speakerIp: String, itemId: String, itemType: String): Boolean {
        val endpoint = resolveServiceEndpoint(speakerIp)
        val householdId = resolveHouseholdId(speakerIp)
        val deviceId = resolveDeviceId(speakerIp)
        val isTrackLike = itemType.equals("track", ignoreCase = true) ||
            itemType.equals("episode", ignoreCase = true)
        return try {
            if (isTrackLike) {
                callSmapi(
                    endpoint = endpoint.secureUri,
                    method = "getMediaMetadata",
                    bodyXml = "<id>${SonosXmlUtils.xmlEscape(itemId)}</id>",
                    deviceId = deviceId,
                    householdId = householdId,
                    includeTokens = true,
                )
            } else {
                callSmapi(
                    endpoint = endpoint.secureUri,
                    method = "getMetadata",
                    bodyXml = "<id>${SonosXmlUtils.xmlEscape(itemId)}</id><index>0</index><count>1</count>",
                    deviceId = deviceId,
                    householdId = householdId,
                    includeTokens = true,
                )
            }
            true
        } catch (e: SonosApiException) {
            if (e.isAmazonAuthRequired) throw e
            false
        }
    }

    private suspend fun fetchPresentationMapUrlFromManifest(manifestUrl: String?): String? {
        if (manifestUrl.isNullOrBlank()) return null
        val req = Request.Builder().url(manifestUrl).get().build()
        val body = runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull() ?: return null
        return runCatching {
            val obj = json.decodeFromString(JsonObject.serializer(), body)
            obj["presentationMap"]?.jsonObject?.get("uri")?.jsonPrimitive?.content
        }.getOrNull()
    }

    private fun fetchAndParseSearchPrefixMap(pmapUrl: String): Map<String, String> {
        val req = Request.Builder().url(pmapUrl).get().build()
        val xml = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyMap()
            resp.body?.string().orEmpty()
        }
        return parseSearchPrefixMapXml(xml)
    }

    internal fun parseSearchPrefixMapXml(xml: String): Map<String, String> {
        val doc = runCatching { SonosXmlUtils.parseXml(xml) }.getOrNull() ?: return emptyMap()
        val searchRoot = SonosXmlUtils.findFirstDescendant(doc.documentElement, "SearchCategories")
            ?: return emptyMap()
        val mapping = linkedMapOf<String, String>()
        for (el in SonosXmlUtils.findAllDescendants(searchRoot, "Category")) {
            val id = el.getAttribute("id").trim()
            val mappedId = el.getAttribute("mappedId").trim().ifBlank { id }
            if (id.isNotBlank() && mappedId.isNotBlank()) {
                mapping[id] = mappedId
            }
        }
        for (el in SonosXmlUtils.findAllDescendants(searchRoot, "CustomCategory")) {
            val key = el.getAttribute("stringId").trim().ifBlank { el.getAttribute("mappedId").trim() }
            val mappedId = el.getAttribute("mappedId").trim().ifBlank { key }
            if (key.isNotBlank() && mappedId.isNotBlank()) {
                mapping[key] = mappedId
            }
        }
        return mapping
    }

    internal fun parseSearchCategoriesXml(xml: String): List<String> =
        parseSearchPrefixMapXml(xml).keys.toList()

    private fun parseMusicList(
        root: Element,
        category: String?,
        query: String?,
        defaultIndex: Int,
    ): MusicListResponse {
        val index = SonosXmlUtils.descendantText(root, "index")?.toIntOrNull() ?: defaultIndex
        val total = SonosXmlUtils.descendantText(root, "total")?.toIntOrNull() ?: 0
        val items = mutableListOf<MusicItem>()

        for (el in SonosXmlUtils.findAllDescendants(root, "mediaCollection")) {
            parseMediaCollection(el)?.let(items::add)
        }
        for (el in SonosXmlUtils.findAllDescendants(root, "mediaMetadata")) {
            parseMediaMetadata(el)?.let(items::add)
        }
        val hasMore = total > (index + items.size)
        return MusicListResponse(
            service = "amazon",
            category = category,
            query = query,
            index = index,
            totalReturned = items.size,
            hasMore = hasMore,
            items = items,
        )
    }

    private fun parseMediaCollection(el: Element): MusicItem? {
        val id = SonosXmlUtils.childText(el, "id").orEmpty()
        val title = SonosXmlUtils.childText(el, "title").orEmpty()
        if (id.isBlank() || title.isBlank()) return null
        val rawType = SonosXmlUtils.childText(el, "itemType").orEmpty().lowercase(Locale.ROOT)
        val itemType = when {
            rawType.contains("album") -> "album"
            rawType.contains("playlist") -> "playlist"
            rawType.contains("artist") -> "artist"
            rawType.contains("podcast") || rawType.contains("program") || rawType.contains("show") -> "podcast"
            rawType.contains("stream") || rawType.contains("station") -> "stream"
            else -> "container"
        }
        val canPlayAttr = el.getAttribute("canPlay")
        val canPlay = if (canPlayAttr.isNotBlank()) {
            canPlayAttr.equals("true", ignoreCase = true) || canPlayAttr == "1"
        } else {
            SonosXmlUtils.childText(el, "canPlay")?.let {
                it.equals("true", ignoreCase = true) || it == "1"
            } ?: (itemType != "container")
        }
        val canEnumAttr = el.getAttribute("canEnumerate")
        val canEnum = if (canEnumAttr.isNotBlank()) {
            canEnumAttr.equals("true", ignoreCase = true) || canEnumAttr == "1"
        } else {
            SonosXmlUtils.childText(el, "canEnumerate")?.let {
                it.equals("true", ignoreCase = true) || it == "1"
            } ?: true
        }
        val artist = SonosXmlUtils.childText(el, "artist")
        val summary = SonosXmlUtils.childText(el, "summary")
        val artUri = SonosXmlUtils.childText(el, "albumArtURI")?.takeIf { it.isNotBlank() }
        return MusicItem(
            id = id,
            itemType = itemType,
            title = title,
            subtitle = artist ?: summary,
            artist = artist,
            albumArtUrl = artUri,
            canPlay = canPlay,
            canEnumerate = canEnum,
            service = "amazon",
        )
    }

    private fun parseMediaMetadata(el: Element): MusicItem? {
        val id = SonosXmlUtils.childText(el, "id").orEmpty()
        val title = SonosXmlUtils.childText(el, "title").orEmpty()
        if (id.isBlank() || title.isBlank()) return null
        val rawType = SonosXmlUtils.childText(el, "itemType").orEmpty().lowercase(Locale.ROOT)
        val itemType = when {
            rawType.contains("episode") -> "episode"
            rawType.contains("stream") -> "stream"
            else -> "track"
        }
        val trackMeta = SonosXmlUtils.findFirstElement(el, "trackMetadata")
        val streamMeta = SonosXmlUtils.findFirstElement(el, "streamMetadata")
        val artist = trackMeta?.let { SonosXmlUtils.childText(it, "artist") }
        val album = trackMeta?.let { SonosXmlUtils.childText(it, "album") }
        val duration = trackMeta?.let { SonosXmlUtils.childText(it, "duration")?.toIntOrNull() }
        val artUri = (trackMeta?.let { SonosXmlUtils.childText(it, "albumArtURI") }
            ?: streamMeta?.let { SonosXmlUtils.childText(it, "logo") }
            ?: SonosXmlUtils.childText(el, "albumArtURI"))
            ?.takeIf { it.isNotBlank() }
        return MusicItem(
            id = id,
            itemType = itemType,
            title = title,
            subtitle = artist ?: album,
            artist = artist,
            album = album,
            albumArtUrl = artUri,
            durationSeconds = duration,
            canPlay = true,
            canEnumerate = false,
            service = "amazon",
        )
    }

    private suspend fun resolveDeviceId(speakerIp: String): String {
        overrideDeviceId?.takeIf { it.isNotBlank() }?.let { return it }
        cachedDeviceId?.takeIf { it.isNotBlank() }?.let { return it }
        val fetched = soapClient.getSonosDeviceId(speakerIp)
        if (fetched.isNotBlank()) cachedDeviceId = fetched
        return fetched.ifBlank { "sonos-android-controller" }
    }

    private suspend fun resolveHouseholdId(speakerIp: String): String {
        overrideHouseholdId?.takeIf { it.isNotBlank() }?.let { return it }
        cachedHouseholdId?.takeIf { it.isNotBlank() }?.let { return it }
        val fetched = soapClient.getHouseholdId(speakerIp)
        if (fetched.isNotBlank()) cachedHouseholdId = fetched
        return fetched
    }

    private suspend fun callSmapi(
        endpoint: String,
        method: String,
        bodyXml: String,
        deviceId: String,
        householdId: String,
        includeTokens: Boolean,
        retried: Boolean = false,
    ): org.w3c.dom.Document = withContext(Dispatchers.IO) {
        val tokens = if (includeTokens) {
            tokenStore.loadTokens() ?: throw SonosApiException(
                code = "AMAZON_AUTH_REQUIRED",
                message = "Bitte melde dich bei Amazon Music an.",
                httpStatus = 401,
            )
        } else {
            null
        }

        val loginTokenXml = if (tokens != null) {
            buildString {
                append("<loginToken>")
                append("<token>${SonosXmlUtils.xmlEscape(tokens.authToken)}</token>")
                append("<key>${SonosXmlUtils.xmlEscape(tokens.privateKey)}</key>")
                append("<householdId>${SonosXmlUtils.xmlEscape(householdId)}</householdId>")
                append("</loginToken>")
            }
        } else {
            ""
        }

        val envelope = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?>""")
            append("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
            append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
            append("""<s:Header><credentials xmlns="http://www.sonos.com/Services/1.1">""")
            append("""<deviceId>${SonosXmlUtils.xmlEscape(deviceId)}</deviceId>""")
            append("""<deviceProvider>Sonos</deviceProvider>""")
            append("""<context/>""")
            append(loginTokenXml)
            append("""</credentials></s:Header>""")
            append("""<s:Body><$method xmlns="http://www.sonos.com/Services/1.1">$bodyXml</$method></s:Body>""")
            append("""</s:Envelope>""")
        }

        val request = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPACTION", "\"http://www.sonos.com/Services/1.1#$method\"")
            .header("User-Agent", SOCO_USER_AGENT)
            .post(envelope.toRequestBody(xmlMediaType))
            .build()

        val (code, text) = try {
            client.newCall(request).execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
        } catch (io: IOException) {
            throw SonosApiException(
                code = "NETWORK_IO",
                message = "Amazon Music ist derzeit nicht erreichbar.",
                cause = io,
            )
        }

        if (code == 401) {
            throw SonosApiException(
                code = "AMAZON_AUTH_REQUIRED",
                message = "Bitte melde dich erneut bei Amazon Music an.",
                httpStatus = 401,
            )
        }
        val doc = runCatching { SonosXmlUtils.parseXml(text) }.getOrElse {
            throw SonosApiException("UPNP_ERROR", "Ungültige Antwort von Amazon Music ($code).", 502, it)
        }
        val fault = SonosXmlUtils.parseSoapFault(doc)
        if (fault != null) {
            val combined = "${fault.faultCode} ${fault.faultString} ${fault.detailXml.orEmpty()}"
            if (combined.contains("TokenRefreshRequired", ignoreCase = true) && !retried && includeTokens) {
                val detailEl = fault.detailElement
                val newToken = detailEl?.let { SonosXmlUtils.descendantText(it, "authToken") }.orEmpty()
                val newKey = detailEl?.let { SonosXmlUtils.descendantText(it, "privateKey") }.orEmpty()
                if (newToken.isNotBlank() && newKey.isNotBlank()) {
                    tokenStore.saveTokens(AmazonTokenPair(newToken, newKey))
                    return@withContext callSmapi(
                        endpoint = endpoint,
                        method = method,
                        bodyXml = bodyXml,
                        deviceId = deviceId,
                        householdId = householdId,
                        includeTokens = true,
                        retried = true,
                    )
                }
            }
            if (combined.contains("NOT_LINKED_RETRY", ignoreCase = true)) {
                throw SonosApiException(
                    code = "NOT_LINKED_RETRY",
                    message = "Verknüpfung noch nicht bestätigt.",
                    httpStatus = 409,
                )
            }
            if (combined.contains("AuthTokenExpired", ignoreCase = true) ||
                combined.contains("NOT_LINKED", ignoreCase = true)
            ) {
                throw SonosApiException(
                    code = "AMAZON_AUTH_REQUIRED",
                    message = "Bitte melde dich erneut bei Amazon Music an.",
                    httpStatus = 401,
                )
            }
            throw SonosApiException(
                code = "UPNP_ERROR",
                message = "Amazon Music meldete einen Fehler: ${fault.faultString.ifBlank { fault.faultCode }}",
                httpStatus = 502,
            )
        }
        if (code !in 200..299) {
            throw SonosApiException("UPNP_ERROR", "Amazon Music HTTP-Fehler $code.", 502)
        }
        doc
    }

    companion object {
        const val DEFAULT_SERVICE_ID = 201
        const val FALLBACK_ENDPOINT = "https://sonos.smapi.amazonmusic.com/"
        const val SOCO_USER_AGENT = "Linux UPnP/1.0 Sonos/29.3-87071 (ICRU_iPhone7,1); iOS/Version 8.2 (Build 12D508)"
        val DEFAULT_CATEGORIES = listOf("tracks", "albums", "playlists", "artists", "podcasts", "episodes")
    }
}
