package oneechan.host.rpc

import eu.kanade.tachiyomi.network.asObservableSuccess
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import oneechan.host.net.NetworkPlatform
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFails

/** A challenge keeps its code and address through each way an extension makes a request. */
class ChallengeReportTest {
    private val server = MockWebServer()
    private val client = OkHttpClient.Builder().addInterceptor(CloudflareInterceptor()).build()

    @BeforeEach
    fun setUp() {
        NetworkPlatform.bypassEnabled = false
        server.start()
        server.enqueue(MockResponse.Builder().code(403).addHeader("cf-mitigated", "challenge").build())
    }

    @AfterEach
    fun tearDown() {
        NetworkPlatform.bypassEnabled = true
        server.close()
    }

    private fun check(request: (Call) -> Unit) {
        val url = server.url("/list").toString()
        val call = client.newCall(Request.Builder().url(url).header("User-Agent", "agent").build())
        val error = assertFails { request(call) }.toRpcError(inSource = true, sourceId = 7)
        assertEquals(ErrorCode.CLOUDFLARE, error.code)
        assertEquals(url, error.url)
        assertEquals("agent", error.userAgent)
        assertEquals("7", error.sourceId)
    }

    @Test
    fun `a suspended call`() = check { runBlocking { it.awaitSuccess() } }

    @Suppress("DEPRECATION")
    @Test
    fun `an observable call`() = check { it.asObservableSuccess().toBlocking().first() }

    @Test
    fun `a blocking call`() = check { it.execute() }

    @Test
    fun `an error that the extension wraps itself`() =
        check {
            try {
                runBlocking { it.awaitSuccess() }
            } catch (e: IOException) {
                throw IllegalStateException("list failed", e)
            }
        }
}
