package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.direct.AmazonSmapiClient
import de.sonosmusiccontroller.app.data.direct.AmazonTokenStore
import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.direct.SonosXmlUtils
import de.sonosmusiccontroller.app.data.model.AmazonTokenPair
import de.sonosmusiccontroller.app.data.model.PendingAmazonLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in Live-Hardware-Test gegen einen echten Sonos-Lautsprecher (und optional Amazon Music SMAPI).
 * Wird im normalen `./gradlew testDebugUnitTest` sauber uebersprungen, sofern SONOS_LIVE_IP nicht gesetzt ist.
 * Es werden niemals Token-Werte ausgegeben.
 */
class LiveSonosDirectIntegrationTest {

    @Test
    fun liveSonosAndOptionalAmazonPlaybackTest() = runTest {
        val ip = System.getenv("SONOS_LIVE_IP")?.trim().orEmpty()
        assumeTrue("SONOS_LIVE_IP not set; skipping live hardware test", ip.isNotEmpty())

        val okHttp = OkHttpClient()
        val soap = SonosSoapClient(okHttp)

        val desc = soap.fetchDeviceDescription(ip)
        assertTrue(desc.uid.isNotBlank())
        val groups = soap.getZoneGroupState(ip)
        assertTrue(groups.isNotEmpty())
        val status = soap.getDeviceStatus(ip, ip, desc.uid, desc.roomName)
        assertTrue(status.online)
        val sound = soap.getSoundSettings(ip, desc.uid)
        assertTrue(sound.deviceId == desc.uid)
        soap.getFavorites(ip)
        soap.getQueue(ip, desc.uid)

        val amazonToken = System.getenv("SONOS_LIVE_AMAZON_TOKEN")?.trim().orEmpty()
        val amazonKey = System.getenv("SONOS_LIVE_AMAZON_KEY")?.trim().orEmpty()
        if (amazonToken.isEmpty() || amazonKey.isEmpty()) return@runTest

        val initialVolume = soap.getVolume(ip)
        val memoryStore = object : AmazonTokenStore {
            var pair: AmazonTokenPair? = AmazonTokenPair(amazonToken, amazonKey)
            var pending: PendingAmazonLink? = null
            override fun loadTokens(): AmazonTokenPair? = pair
            override fun saveTokens(tokens: AmazonTokenPair) { pair = tokens }
            override fun clearTokens() { pair = null }
            override fun loadPendingLink(): PendingAmazonLink? = pending
            override fun savePendingLink(link: PendingAmazonLink) { pending = link }
            override fun clearPendingLink() { pending = null }
        }
        val amazon = AmazonSmapiClient(okHttp, soap, memoryStore)
        try {
            val cats = amazon.getSearchCategories(ip)
            println("LIVE_CATS=$cats")
            assertTrue("Expected search categories, got empty", cats.isNotEmpty())
            val results = amazon.search(ip, "playlists", "Weihnachten", 0, 5)
            println("LIVE_PLAYLISTS=${results.items.map { it.title }}")
            assertTrue("Expected Weihnachten playlists, got 0", results.items.isNotEmpty())
            val root = amazon.browse(ip, "root", 0, 10)
            println("LIVE_ROOT=${root.items.map { it.title }}")
            assertTrue("Expected root browse items, got 0", root.items.isNotEmpty())

            val playlist = results.items.first()
            val endpoint = amazon.resolveServiceEndpoint(ip)
            val (uri, meta) = SonosXmlUtils.buildAmazonPlayPayload(
                playlist.id,
                playlist.itemType,
                endpoint.serviceId,
                endpoint.serviceType,
            )
            soap.setVolume(ip, 12)
            soap.clearQueue(ip)
            soap.addUriToQueue(ip, uri, meta)
            soap.setAvTransportUri(ip, "x-rincon-queue:${desc.uid}#0", "")
            soap.seekTrack(ip, 0)
            soap.play(ip)

            var playing = false
            repeat(10) {
                delay(1_000L)
                val poll = soap.getDeviceStatus(ip, ip, desc.uid, desc.roomName)
                if (poll.isPlaying) {
                    playing = true
                    return@repeat
                }
            }
            assertTrue("Expected speaker to reach PLAYING state", playing)
            soap.pause(ip)
        } finally {
            runCatching { soap.stop(ip) }
            runCatching { soap.setVolume(ip, initialVolume) }
        }
    }
}
