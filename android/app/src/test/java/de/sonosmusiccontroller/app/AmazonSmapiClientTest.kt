package de.sonosmusiccontroller.app

import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.direct.AmazonSmapiClient
import de.sonosmusiccontroller.app.data.direct.AmazonTokenStore
import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.model.AmazonTokenPair
import de.sonosmusiccontroller.app.data.model.PendingAmazonLink
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AmazonSmapiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var tokenStore: FakeTokenStore
    private lateinit var amazonClient: AmazonSmapiClient

    private class FakeTokenStore : AmazonTokenStore {
        var tokens: AmazonTokenPair? = null
        var pending: PendingAmazonLink? = null
        override fun loadTokens(): AmazonTokenPair? = tokens
        override fun saveTokens(tokens: AmazonTokenPair) { this.tokens = tokens }
        override fun clearTokens() { tokens = null }
        override fun loadPendingLink(): PendingAmazonLink? = pending
        override fun savePendingLink(link: PendingAmazonLink) { pending = link }
        override fun clearPendingLink() { pending = null }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokenStore = FakeTokenStore()
        val okHttp = OkHttpClient()
        amazonClient = AmazonSmapiClient(
            baseClient = okHttp,
            soapClient = SonosSoapClient(okHttp),
            tokenStore = tokenStore,
            overrideEndpoint = server.url("/").toString(),
            overrideDeviceId = "DEV_SERIAL_1",
            overrideHouseholdId = "HH_1",
            overrideServiceId = 201,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun appLinkBeginAndCompleteStoresTokens() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body>
                    <getAppLinkResponse xmlns="http://www.sonos.com/Services/1.1">
                      <getAppLinkResult>
                        <authorizeAccount>
                          <deviceLink>
                            <regUrl>https://www.amazon.de/a/code?c=ABCD</regUrl>
                            <linkCode>ABCD-1234</linkCode>
                            <linkDeviceId>LINK_DEV_9</linkDeviceId>
                          </deviceLink>
                        </authorizeAccount>
                      </getAppLinkResult>
                    </getAppLinkResponse>
                  </s:Body>
                </s:Envelope>
                """.trimIndent()
            )
        )
        val begin = amazonClient.beginAuthentication("192.168.1.50")
        assertEquals("ABCD-1234", begin.linkCode)
        assertEquals("https://www.amazon.de/a/code?c=ABCD", begin.regUrl)
        assertEquals("LINK_DEV_9", tokenStore.pending?.linkDeviceId)

        val beginReq = server.takeRequest()
        assertEquals("\"http://www.sonos.com/Services/1.1#getAppLink\"", beginReq.getHeader("SOAPACTION"))
        assertEquals(AmazonSmapiClient.SOCO_USER_AGENT, beginReq.getHeader("User-Agent"))
        val beginBody = beginReq.body.readUtf8()
        assertTrue(beginBody.contains("<deviceId>DEV_SERIAL_1</deviceId>"))
        assertTrue(beginBody.contains("<householdId>HH_1</householdId>"))

        // First complete returns NOT_LINKED_RETRY
        server.enqueue(
            MockResponse().setResponseCode(500).setBody(
                """
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body><s:Fault><faultcode>Client.NOT_LINKED_RETRY</faultcode><faultstring>Retry</faultstring></s:Fault></s:Body>
                </s:Envelope>
                """.trimIndent()
            )
        )
        val retryStatus = amazonClient.completeAuthentication("192.168.1.50")
        assertFalse(retryStatus.authenticated)
        assertTrue(retryStatus.pending)

        // Second complete succeeds
        server.enqueue(
            MockResponse().setBody(
                """
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body>
                    <getDeviceAuthTokenResponse xmlns="http://www.sonos.com/Services/1.1">
                      <getDeviceAuthTokenResult>
                        <authToken>NEW_TOK</authToken>
                        <privateKey>NEW_KEY</privateKey>
                      </getDeviceAuthTokenResult>
                    </getDeviceAuthTokenResponse>
                  </s:Body>
                </s:Envelope>
                """.trimIndent()
            )
        )
        val done = amazonClient.completeAuthentication("192.168.1.50")
        assertTrue(done.authenticated)
        assertFalse(done.pending)
        assertEquals("NEW_TOK", tokenStore.tokens?.authToken)
        assertEquals("NEW_KEY", tokenStore.tokens?.privateKey)
        assertNull(tokenStore.pending)
    }

    @Test
    fun tokenRefreshRequiredUpdatesTokensAndRetriesOnce() = runTest {
        tokenStore.tokens = AmazonTokenPair("OLD_TOK", "OLD_KEY")
        server.enqueue(
            MockResponse().setResponseCode(500).setBody(
                """
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body>
                    <s:Fault>
                      <faultcode>Client.TokenRefreshRequired</faultcode>
                      <faultstring>Refresh</faultstring>
                      <detail>
                        <refreshAuthTokenResult xmlns="http://www.sonos.com/Services/1.1">
                          <authToken>REFRESHED_TOK</authToken>
                          <privateKey>REFRESHED_KEY</privateKey>
                        </refreshAuthTokenResult>
                      </detail>
                    </s:Fault>
                  </s:Body>
                </s:Envelope>
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body>
                    <getMetadataResponse xmlns="http://www.sonos.com/Services/1.1">
                      <getMetadataResult>
                        <index>0</index><count>1</count><total>1</total>
                        <mediaCollection>
                          <id>catalog:playlist:asin:B01</id>
                          <itemType>playlist</itemType>
                          <title>Weihnachten</title>
                          <albumArtURI requiresAuthentication="false">https://m.media-amazon.com/cover.jpg</albumArtURI>
                        </mediaCollection>
                      </getMetadataResult>
                    </getMetadataResponse>
                  </s:Body>
                </s:Envelope>
                """.trimIndent()
            )
        )
        val result = amazonClient.browse("192.168.1.50", "root")
        assertEquals(1, result.items.size)
        assertEquals("Weihnachten", result.items[0].title)
        assertEquals("https://m.media-amazon.com/cover.jpg", result.items[0].albumArtUrl)
        assertEquals("REFRESHED_TOK", tokenStore.tokens?.authToken)
        assertEquals("REFRESHED_KEY", tokenStore.tokens?.privateKey)

        server.takeRequest()
        val retryBody = server.takeRequest().body.readUtf8()
        assertTrue(retryBody.contains("<token>REFRESHED_TOK</token>"))
    }

    @Test
    fun authTokenExpiredAndHttp401MapToAmazonAuthRequired() = runTest {
        tokenStore.tokens = AmazonTokenPair("EXP_TOK", "EXP_KEY")
        server.enqueue(
            MockResponse().setResponseCode(500).setBody(
                """
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body><s:Fault><faultcode>Client.AuthTokenExpired</faultcode><faultstring>Expired</faultstring></s:Fault></s:Body>
                </s:Envelope>
                """.trimIndent()
            )
        )
        val firstErr = runCatching { amazonClient.search("192.168.1.50", "playlists", "test") }.exceptionOrNull()
        assertTrue(firstErr is SonosApiException && firstErr.isAmazonAuthRequired)

        server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
        val secondErr = runCatching { amazonClient.verifyResolvable("192.168.1.50", "t1", "track") }.exceptionOrNull()
        assertTrue(secondErr is SonosApiException && secondErr.isAmazonAuthRequired)
    }

    @Test
    fun parsesDynamicSearchCategoriesFromPresentationMapXml() {
        val pmapXml = """
            <Presentation>
              <PresentationMap type="Search">
                <Match>
                  <SearchCategories>
                    <Category id="tracks" mappedId="tracks"/>
                    <Category id="albums" mappedId="albums"/>
                    <CustomCategory mappedId="podcasts"/>
                    <CustomCategory mappedId="episodes"/>
                  </SearchCategories>
                </Match>
              </PresentationMap>
            </Presentation>
        """.trimIndent()
        val parsed = amazonClient.parseSearchCategoriesXml(pmapXml)
        assertEquals(listOf("tracks", "albums", "podcasts", "episodes"), parsed)
    }

    @Test
    fun verifyResolvableCallsGetMediaMetadataForTracksAndGetMetadataForContainers() = runTest {
        tokenStore.tokens = AmazonTokenPair("TOK", "KEY")
        server.enqueue(
            MockResponse().setBody(
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><getMediaMetadataResponse xmlns="http://www.sonos.com/Services/1.1"><getMediaMetadataResult><id>t1</id></getMediaMetadataResult></getMediaMetadataResponse></s:Body></s:Envelope>"""
            )
        )
        assertTrue(amazonClient.verifyResolvable("192.168.1.50", "t1", "track"))
        assertTrue(server.takeRequest().getHeader("SOAPACTION")!!.contains("#getMediaMetadata"))

        server.enqueue(
            MockResponse().setBody(
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><getMetadataResponse xmlns="http://www.sonos.com/Services/1.1"><getMetadataResult><index>0</index><count>0</count><total>0</total></getMetadataResult></getMetadataResponse></s:Body></s:Envelope>"""
            )
        )
        assertTrue(amazonClient.verifyResolvable("192.168.1.50", "p1", "playlist"))
        assertTrue(server.takeRequest().getHeader("SOAPACTION")!!.contains("#getMetadata"))
    }
}
