// Modified from Mihon (Apache-2.0): no Metro DI and no network preferences screen; the default
// User-Agent is kept in the host's own SharedPreferences and set over RPC.
package eu.kanade.tachiyomi.network

import android.content.Context
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.security.KeyStore
import java.security.NoSuchAlgorithmException
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class NetworkHelper(
    private val context: Context,
) {
    private val preferences = context.getSharedPreferences("mihon_host_network", Context.MODE_PRIVATE)

    @Volatile
    private var userAgent: String = preferences.getString(KEY_USER_AGENT, null) ?: DEFAULT_USER_AGENT

    val cookieJar = AndroidCookieJar()

    private fun clientBuilder(): OkHttpClient.Builder =
        OkHttpClient
            .Builder()
            .enableTls13()
            .cookieJar(cookieJar)
            .connectTimeout(30.seconds)
            .readTimeout(30.seconds)
            .callTimeout(2.minutes)
            .cache(
                Cache(
                    directory = File(context.cacheDir, "network_cache"),
                    maxSize = 5L * 1024 * 1024, // 5 MiB
                ),
            ).addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))

    /**
     * Play services can put its own TLS provider before Android's, and the "TLS" context of that provider has
     * TLS 1.3 off. Sites that accept only TLS 1.3 then fail with "Handshake failed".
     */
    private fun OkHttpClient.Builder.enableTls13(): OkHttpClient.Builder {
        val sslContext =
            try {
                SSLContext.getInstance("TLSv1.3")
            } catch (_: NoSuchAlgorithmException) {
                return this
            }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagers.init(null as KeyStore?)
        val trustManager = trustManagers.trustManagers.filterIsInstance<X509TrustManager>().single()
        sslContext.init(null, arrayOf(trustManager), null)
        return sslSocketFactory(sslContext.socketFactory, trustManager)
    }

    val client: OkHttpClient by lazy {
        clientBuilder()
            .addInterceptor(CloudflareInterceptor())
            .build()
    }

    /**
     * @deprecated Since extension-lib 1.5
     */
    @Deprecated("The regular client handles Cloudflare by default")
    @Suppress("UNUSED")
    val cloudflareClient: OkHttpClient get() = client

    fun defaultUserAgentProvider() = userAgent.trim()

    fun setDefaultUserAgent(value: String) {
        userAgent = value
        preferences.edit().putString(KEY_USER_AGENT, value).apply()
    }

    companion object {
        private const val KEY_USER_AGENT = "default_user_agent"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Mobile Safari/537.36"
    }
}
