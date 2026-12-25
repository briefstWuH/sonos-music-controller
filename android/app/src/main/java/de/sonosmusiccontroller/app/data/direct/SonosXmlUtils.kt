package de.sonosmusiccontroller.app.data.direct

import de.sonosmusiccontroller.app.data.model.SonosAlarm
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class SoapFault(
    val faultCode: String,
    val faultString: String,
    val upnpErrorCode: Int?,
    val upnpErrorDescription: String?,
    val detailXml: String?,
    val detailElement: Element?,
)

data class DidlEntry(
    val id: String,
    val parentId: String,
    val isContainer: Boolean,
    val title: String,
    val creator: String,
    val album: String,
    val albumArtUri: String?,
    val upnpClass: String,
    val resUri: String?,
    val resDuration: String?,
    val resProtocolInfo: String?,
    val resMd: String?,
    val desc: String?,
    val streamContent: String? = null,
)

data class ZoneGroupInfo(
    val id: String,
    val coordinatorId: String,
    val members: List<ZoneMemberInfo>,
)

data class ZoneMemberInfo(
    val uuid: String,
    val ipAddress: String,
    val zoneName: String,
    val invisible: Boolean,
)

data class MusicServiceDescriptor(
    val id: Int,
    val name: String,
    val serviceType: Int,
    val secureUri: String,
    val auth: String,
    val presentationMapUri: String?,
    val manifestUri: String?,
)

object SonosXmlUtils {

    private val SAFE_UNRESERVED = BooleanArray(128).apply {
        for (c in 'A'..'Z') this[c.code] = true
        for (c in 'a'..'z') this[c.code] = true
        for (c in '0'..'9') this[c.code] = true
        this['-'.code] = true
        this['_'.code] = true
        this['.'.code] = true
        this['~'.code] = true
    }

    fun xmlEscape(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Exact RFC-3986 percent-encoding (uppercase hex), matching Python urllib.parse.quote(s, safe='').
     */
    fun percentEncodeRfc3986(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        val hex = "0123456789ABCDEF"
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            if (b < 128 && SAFE_UNRESERVED[b]) {
                sb.append(b.toChar())
            } else {
                sb.append('%')
                sb.append(hex[b ushr 4])
                sb.append(hex[b and 0x0F])
            }
        }
        return sb.toString()
    }

    fun parseXml(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isValidating = false
        }
        // XXE hardening with Android XML parser fallback catches
        trySetFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
        trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
        trySetFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        runCatching { factory.isExpandEntityReferences = false }
        runCatching { factory.isXIncludeAware = false }

        val builder = factory.newDocumentBuilder()
        // Strip leading BOM / whitespace that some Sonos firmware emits
        val cleaned = xml.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return builder.parse(InputSource(StringReader(cleaned)))
    }

    private fun trySetFeature(factory: DocumentBuilderFactory, name: String, value: Boolean) {
        try {
            factory.setFeature(name, value)
        } catch (_: Exception) {
            // Android's Expat/XMLPull DocumentBuilderFactory does not support all Xerces features
        }
    }

    fun localNameOf(node: Node): String {
        return node.localName ?: node.nodeName.substringAfter(':')
    }

    fun findFirstElement(parent: Element, localName: String): Element? {
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val child = nodes.item(i)
            if (child is Element && localNameOf(child).equals(localName, ignoreCase = false)) {
                return child
            }
        }
        return null
    }

    fun findFirstDescendant(parent: Element, localName: String): Element? {
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val child = nodes.item(i)
            if (child is Element) {
                if (localNameOf(child) == localName) return child
                val nested = findFirstDescendant(child, localName)
                if (nested != null) return nested
            }
        }
        return null
    }

    fun findAllDescendants(parent: Element, localName: String): List<Element> {
        val result = mutableListOf<Element>()
        fun walk(el: Element) {
            val nodes = el.childNodes
            for (i in 0 until nodes.length) {
                val child = nodes.item(i)
                if (child is Element) {
                    if (localNameOf(child) == localName) result.add(child)
                    walk(child)
                }
            }
        }
        walk(parent)
        return result
    }

    fun findDirectChildren(parent: Element, localName: String): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val child = nodes.item(i)
            if (child is Element && localNameOf(child) == localName) {
                result.add(child)
            }
        }
        return result
    }

    fun childText(parent: Element, localName: String): String? {
        return findFirstElement(parent, localName)?.textContent?.trim()
    }

    fun descendantText(parent: Element, localName: String): String? {
        return findFirstDescendant(parent, localName)?.textContent?.trim()
    }

    fun parseSoapFault(doc: Document): SoapFault? {
        val root = doc.documentElement ?: return null
        val faultEl = findFirstDescendant(root, "Fault") ?: return null
        val faultCode = descendantText(faultEl, "faultcode").orEmpty()
        val faultString = descendantText(faultEl, "faultstring").orEmpty()
        val detailEl = findFirstElement(faultEl, "detail")
        val upnpErrorCode = detailEl?.let { descendantText(it, "errorCode")?.toIntOrNull() }
        val upnpErrorDesc = detailEl?.let { descendantText(it, "errorDescription") }
        return SoapFault(
            faultCode = faultCode,
            faultString = faultString,
            upnpErrorCode = upnpErrorCode,
            upnpErrorDescription = upnpErrorDesc,
            detailXml = detailEl?.textContent?.trim(),
            detailElement = detailEl,
        )
    }

    fun parseSoapResponseValues(doc: Document, responseTagName: String): Map<String, String> {
        val root = doc.documentElement ?: return emptyMap()
        val respEl = findFirstDescendant(root, responseTagName)
            ?: findFirstDescendant(root, "Body")?.let { body ->
                val children = body.childNodes
                (0 until children.length).mapNotNull { children.item(it) as? Element }.firstOrNull()
            }
            ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        val nodes = respEl.childNodes
        for (i in 0 until nodes.length) {
            val child = nodes.item(i)
            if (child is Element) {
                map[localNameOf(child)] = child.textContent.orEmpty()
            }
        }
        return map
    }

    fun parseDidlLite(xml: String): List<DidlEntry> {
        if (xml.isBlank() || xml.equals("NOT_IMPLEMENTED", ignoreCase = true)) return emptyList()
        val doc = runCatching { parseXml(xml) }.getOrNull() ?: return emptyList()
        val root = doc.documentElement ?: return emptyList()
        val entries = mutableListOf<DidlEntry>()
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val child = nodes.item(i)
            if (child !is Element) continue
            val tag = localNameOf(child)
            if (tag != "item" && tag != "container") continue
            val resEl = findFirstElement(child, "res")
            entries.add(
                DidlEntry(
                    id = child.getAttribute("id").orEmpty(),
                    parentId = child.getAttribute("parentID").orEmpty(),
                    isContainer = tag == "container",
                    title = childText(child, "title").orEmpty(),
                    creator = childText(child, "creator")
                        ?: childText(child, "artist")
                        ?: "",
                    album = childText(child, "album").orEmpty(),
                    albumArtUri = childText(child, "albumArtURI")?.takeIf { it.isNotBlank() },
                    upnpClass = childText(child, "class").orEmpty(),
                    resUri = resEl?.textContent?.trim()?.takeIf { it.isNotBlank() },
                    resDuration = resEl?.getAttribute("duration")?.takeIf { it.isNotBlank() },
                    resProtocolInfo = resEl?.getAttribute("protocolInfo")?.takeIf { it.isNotBlank() },
                    resMd = childText(child, "resMD")?.takeIf { it.isNotBlank() },
                    desc = childText(child, "desc")?.takeIf { it.isNotBlank() },
                    streamContent = childText(child, "streamContent")?.takeIf { it.isNotBlank() },
                )
            )
        }
        return entries
    }

    /**
     * Parses Sonos GetZoneGroupState inner XML, skipping Invisible="1" bonded subs/surrounds.
     */
    fun parseZoneGroupState(xml: String): List<ZoneGroupInfo> {
        if (xml.isBlank()) return emptyList()
        val doc = runCatching { parseXml(xml) }.getOrNull() ?: return emptyList()
        val root = doc.documentElement ?: return emptyList()
        val groups = mutableListOf<ZoneGroupInfo>()
        for (groupEl in findAllDescendants(root, "ZoneGroup")) {
            val coordinatorId = groupEl.getAttribute("Coordinator").orEmpty()
            val groupId = groupEl.getAttribute("ID").orEmpty().ifBlank { coordinatorId }
            val members = findDirectChildren(groupEl, "ZoneGroupMember").mapNotNull { memberEl ->
                val invisible = memberEl.getAttribute("Invisible") == "1"
                val uuid = memberEl.getAttribute("UUID").orEmpty()
                val location = memberEl.getAttribute("Location").orEmpty()
                val ip = extractIpFromLocation(location) ?: return@mapNotNull null
                ZoneMemberInfo(
                    uuid = uuid,
                    ipAddress = ip,
                    zoneName = memberEl.getAttribute("ZoneName").orEmpty(),
                    invisible = invisible,
                )
            }.filterNot { it.invisible }
            if (members.isNotEmpty()) {
                groups.add(
                    ZoneGroupInfo(
                        id = groupId,
                        coordinatorId = coordinatorId.ifBlank { members.first().uuid },
                        members = members,
                    )
                )
            }
        }
        return groups
    }

    fun extractIpFromLocation(location: String): String? {
        return runCatching {
            val uri = java.net.URI(location.trim())
            uri.host?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun parseAvailableServices(xml: String): List<MusicServiceDescriptor> {
        if (xml.isBlank()) return emptyList()
        val doc = runCatching { parseXml(xml) }.getOrNull() ?: return emptyList()
        val root = doc.documentElement ?: return emptyList()
        val list = mutableListOf<MusicServiceDescriptor>()
        for (el in findAllDescendants(root, "Service")) {
            val id = el.getAttribute("Id").toIntOrNull() ?: continue
            val name = el.getAttribute("Name").orEmpty()
            val secureUri = el.getAttribute("SecureUri").orEmpty().ifBlank { el.getAttribute("Uri").orEmpty() }
            val policyEl = findFirstElement(el, "Policy")
            val auth = policyEl?.getAttribute("Auth").orEmpty()
            val presentationEl = findFirstElement(el, "Presentation")
            val pmapUri = presentationEl?.let { findFirstElement(it, "PresentationMap")?.getAttribute("Uri") }
                ?.takeIf { it.isNotBlank() }
            val manifestEl = findFirstElement(el, "Manifest")
            val manifestUri = manifestEl?.getAttribute("Uri")?.takeIf { it.isNotBlank() }
            list.add(
                MusicServiceDescriptor(
                    id = id,
                    name = name,
                    serviceType = id * 256 + 7,
                    secureUri = secureUri,
                    auth = auth,
                    presentationMapUri = pmapUri,
                    manifestUri = manifestUri,
                )
            )
        }
        return list
    }

    /**
     * Exact SoCo 0.33.2 verified Amazon Music URI & DIDL-Lite metadata builder.
     */
    fun buildAmazonPlayPayload(
        rawItemId: String,
        itemType: String,
        serviceId: Int,
        serviceType: Int,
    ): Pair<String, String> {
        val didlItemId = "0fffffff${percentEncodeRfc3986(rawItemId)}"
        val isTrackLike = itemType.equals("track", ignoreCase = true) ||
            itemType.equals("episode", ignoreCase = true) ||
            itemType.equals("stream", ignoreCase = true)
        val uri = if (isTrackLike) {
            "soco://${percentEncodeRfc3986(didlItemId)}?sid=$serviceId&sn=0"
        } else {
            "x-rincon-cpcontainer:$didlItemId"
        }
        val desc = "SA_RINCON${serviceType}_"
        val metadata = buildString {
            append("""<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """)
            append("""xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" """)
            append("""xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">""")
            append("""<item id="${xmlEscape(didlItemId)}" parentID="DUMMY" restricted="true">""")
            append("""<dc:title>DUMMY</dc:title>""")
            append("""<upnp:class>object.item</upnp:class>""")
            append("""<desc id="cdudn" nameSpace="urn:schemas-rinconnetworks-com:metadata-1-0/">${xmlEscape(desc)}</desc>""")
            append("""<res protocolInfo="DUMMY">${xmlEscape(uri)}</res>""")
            append("""</item></DIDL-Lite>""")
        }
        return uri to metadata
    }

    fun buildStreamDidlMetadata(title: String): String {
        val safeTitle = xmlEscape(title.ifBlank { "Radio" })
        return buildString {
            append("""<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """)
            append("""xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" """)
            append("""xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">""")
            append("""<item id="-1" parentID="-1" restricted="true">""")
            append("""<dc:title>$safeTitle</dc:title>""")
            append("""<upnp:class>object.item.audioItem.audioBroadcast</upnp:class>""")
            append("""<desc id="cdudn" nameSpace="urn:schemas-rinconnetworks-com:metadata-1-0/">SA_RINCON65031_</desc>""")
            append("""</item></DIDL-Lite>""")
        }
    }

    fun buildSonosPlaylistDidlMetadata(objectId: String, title: String): String {
        val safeId = xmlEscape(objectId)
        val safeTitle = xmlEscape(title)
        return buildString {
            append("""<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """)
            append("""xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" """)
            append("""xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">""")
            append("""<container id="$safeId" parentID="SQ:" restricted="true">""")
            append("""<dc:title>$safeTitle</dc:title>""")
            append("""<upnp:class>object.container.playlistContainer</upnp:class>""")
            append("""</container></DIDL-Lite>""")
        }
    }

    fun buildTrackDidlMetadata(
        title: String,
        artist: String = "",
        album: String = "",
        albumArtUrl: String? = null,
    ): String {
        val safeTitle = xmlEscape(title)
        return buildString {
            append("""<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """)
            append("""xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" """)
            append("""xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">""")
            append("""<item id="-1" parentID="-1" restricted="true">""")
            append("""<dc:title>$safeTitle</dc:title>""")
            if (artist.isNotBlank()) {
                append("""<dc:creator>${xmlEscape(artist)}</dc:creator>""")
            }
            if (album.isNotBlank()) {
                append("""<upnp:album>${xmlEscape(album)}</upnp:album>""")
            }
            if (!albumArtUrl.isNullOrBlank()) {
                append("""<upnp:albumArtURI>${xmlEscape(albumArtUrl)}</upnp:albumArtURI>""")
            }
            append("""<upnp:class>object.item.audioItem.musicTrack</upnp:class>""")
            append("""</item></DIDL-Lite>""")
        }
    }

    fun buildLocalContainerDidlMetadata(objectId: String, parentId: String, title: String): String {
        val safeId = xmlEscape(objectId)
        val safeParent = xmlEscape(parentId)
        val safeTitle = xmlEscape(title)
        return buildString {
            append("""<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """)
            append("""xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" """)
            append("""xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">""")
            append("""<container id="$safeId" parentID="$safeParent" restricted="true">""")
            append("""<dc:title>$safeTitle</dc:title>""")
            append("""<upnp:class>object.container</upnp:class>""")
            append("""</container></DIDL-Lite>""")
        }
    }

    private fun readAlarmField(el: Element, vararg names: String): String? {
        for (name in names) {
            val attr = el.getAttribute(name)
            if (attr.isNotBlank()) return attr.trim()
            val child = childText(el, name)
            if (!child.isNullOrBlank()) return child
        }
        return null
    }

    fun parseAlarmList(xml: String): List<SonosAlarm> {
        if (xml.isBlank()) return emptyList()
        val doc = runCatching { parseXml(xml) }.getOrNull() ?: return emptyList()
        val root = doc.documentElement ?: return emptyList()
        val alarmElements = if (localNameOf(root) == "Alarm") {
            listOf(root)
        } else {
            findAllDescendants(root, "Alarm")
        }
        return alarmElements.map { el ->
            val enabledRaw = readAlarmField(el, "Enabled")
            val includeLinkedRaw = readAlarmField(el, "IncludeLinkedZones")
            SonosAlarm(
                id = readAlarmField(el, "ID", "id").orEmpty(),
                startLocalTime = readAlarmField(el, "StartTime", "StartLocalTime") ?: "07:00:00",
                duration = readAlarmField(el, "Duration") ?: "01:00:00",
                recurrence = readAlarmField(el, "Recurrence") ?: "DAILY",
                enabled = enabledRaw == "1" || enabledRaw.equals("true", ignoreCase = true),
                roomUuid = readAlarmField(el, "RoomUUID").orEmpty(),
                programUri = readAlarmField(el, "ProgramURI") ?: "x-rincon-buzzer:0",
                programMetaData = readAlarmField(el, "ProgramMetaData").orEmpty(),
                playMode = readAlarmField(el, "PlayMode") ?: "NORMAL",
                volume = (readAlarmField(el, "Volume")?.toIntOrNull() ?: 25).coerceIn(0, 100),
                includeLinkedZones = includeLinkedRaw == "1" || includeLinkedRaw.equals("true", ignoreCase = true),
            )
        }
    }

    fun formatHhMmSs(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    fun parseHhMmSs(raw: String?): Int {
        if (raw.isNullOrBlank() || raw.equals("NOT_IMPLEMENTED", ignoreCase = true)) return 0
        val parts = raw.trim().split(":")
        return try {
            when (parts.size) {
                3 -> parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].substringBefore('.').toInt()
                2 -> parts[0].toInt() * 60 + parts[1].substringBefore('.').toInt()
                1 -> parts[0].substringBefore('.').toInt()
                else -> 0
            }.coerceAtLeast(0)
        } catch (_: Exception) {
            0
        }
    }

    fun balanceToChannels(balance: Int): Pair<Int, Int> {
        val clamped = balance.coerceIn(-100, 100)
        return when {
            clamped < 0 -> 100 to (100 + clamped).coerceIn(0, 100)
            clamped > 0 -> (100 - clamped).coerceIn(0, 100) to 100
            else -> 100 to 100
        }
    }

    fun channelsToBalance(lf: Int, rf: Int): Int {
        val left = lf.coerceIn(0, 100)
        val right = rf.coerceIn(0, 100)
        return when {
            left == right -> 0
            left > right && left > 0 -> -(100 - (right * 100) / left).coerceIn(0, 100)
            right > left && right > 0 -> (100 - (left * 100) / right).coerceIn(0, 100)
            else -> 0
        }
    }

    fun computeReorderInsertBefore(fromIndex: Int, toIndex: Int): Int {
        return if (fromIndex < toIndex) toIndex + 2 else toIndex + 1
    }

    fun isRawStreamTitle(title: String?): Boolean {
        val t = title?.trim().orEmpty()
        if (t.isEmpty()) return true
        val lower = t.lowercase(java.util.Locale.ROOT)
        if (lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("x-rincon-") ||
            lower.startsWith("x-sonosapi-") ||
            lower.startsWith("hls-radio:") ||
            lower.startsWith("aac://")
        ) {
            return true
        }
        val beforeQuery = lower.substringBefore('?')
        val hasAudioExt = beforeQuery.endsWith(".mp3") ||
            beforeQuery.endsWith(".aac") ||
            beforeQuery.endsWith(".m3u8") ||
            beforeQuery.endsWith(".pls") ||
            beforeQuery.endsWith(".ogg") ||
            beforeQuery.endsWith(".flac")
        if (hasAudioExt) return true
        if (t.contains('?') && t.contains('=')) return true
        return false
    }

    /**
     * Parst Sonos/TuneIn <r:streamContent>.
     * Gibt Pair(titelOderText, interpretOptional) zurueck oder null bei Leer-/Status-Tokens.
     */
    fun parseRadioStreamContent(raw: String?): Pair<String, String?>? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val upper = trimmed.uppercase(java.util.Locale.ROOT)
        if (upper == "ZPSTR_CONNECTING" || upper == "ZPSTR_BUFFERING" || upper.startsWith("BR_")) {
            return null
        }

        // Structured Sonos/TuneIn format: TYPE=SNG|TITLE ...|ARTIST ...|ALBUM ...
        if (trimmed.contains("|") && upper.contains("TITLE ")) {
            val fields = trimmed.split("|")
            var songTitle = ""
            var artist = ""
            for (part in fields) {
                val p = part.trim()
                when {
                    p.startsWith("TITLE ", ignoreCase = true) -> songTitle = p.substring(6).trim()
                    p.startsWith("ARTIST ", ignoreCase = true) -> artist = p.substring(7).trim()
                }
            }
            if (songTitle.isNotBlank()) {
                return songTitle to artist.takeIf { it.isNotBlank() }
            }
        }

        val cleaned = trimmed
            .trim('*', ' ', '-', '•', '|')
            .trim()
        if (cleaned.isEmpty()) return null

        val dashIndex = cleaned.indexOf(" - ")
        if (dashIndex > 0) {
            val left = cleaned.substring(0, dashIndex).trim()
            val right = cleaned.substring(dashIndex + 3).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                return right to left
            }
        }
        return cleaned to null
    }
}
