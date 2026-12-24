package de.sonosmusiccontroller.app.data.direct

import android.content.Context
import android.net.wifi.WifiManager
import de.sonosmusiccontroller.app.data.api.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Optionale LAN-SSDP-Multicast-Suche nach Sonos-Lautsprechern (ZonePlayer:1).
 * Erwirbt kurzzeitig ein MulticastLock waehrend des Scans und gibt es im finally-Block frei.
 */
class SsdpDiscovery(private val context: Context) {

    suspend fun discoverIps(timeoutMs: Long = 2_500L): List<String> = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("sonos_ssdp_lock")?.apply {
            setReferenceCounted(false)
        }
        val discovered = linkedSetOf<String>()
        var socket: DatagramSocket? = null
        try {
            runCatching { multicastLock?.acquire() }
            socket = DatagramSocket().apply {
                reuseAddress = true
                soTimeout = 400
            }
            val payload = M_SEARCH_PAYLOAD.toByteArray(Charsets.UTF_8)
            val group = InetAddress.getByName(SSDP_ADDR)
            val packet = DatagramPacket(payload, payload.size, group, SSDP_PORT)
            // Send twice for UDP reliability on congested Wi-Fi
            repeat(2) {
                runCatching { socket.send(packet) }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val recv = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(recv)
                    val text = String(recv.data, 0, recv.length, Charsets.UTF_8)
                    val ip = parseLocationIp(text)
                        ?: recv.address?.hostAddress?.takeIf(UrlUtils::isValidIpv4)
                    if (ip != null && UrlUtils.isValidIpv4(ip)) {
                        discovered.add(ip)
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue until deadline
                }
            }
        } catch (_: Exception) {
            // Wi-Fi multicast might be blocked on some routers; return whatever we found
        } finally {
            runCatching { socket?.close() }
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            }
        }
        discovered.toList()
    }

    internal fun parseLocationIp(response: String): String? {
        if (!response.contains("ZonePlayer", ignoreCase = true) &&
            !response.contains("Sonos", ignoreCase = true)
        ) {
            return null
        }
        val line = response.lineSequence()
            .firstOrNull { it.trimStart().startsWith("LOCATION:", ignoreCase = true) }
            ?: return null
        val url = line.substringAfter(":").trim()
        return SonosXmlUtils.extractIpFromLocation(url)
    }

    companion object {
        private const val SSDP_ADDR = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val M_SEARCH_PAYLOAD =
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: urn:schemas-upnp-org:device:ZonePlayer:1\r\n" +
                "\r\n"
    }
}
