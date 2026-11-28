package oneechan.host

import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import oneechan.host.install.InstalledRecord
import oneechan.host.install.PackageFormat
import oneechan.host.rpc.AcceptedDto
import oneechan.host.rpc.ChallengeResolvedParams
import oneechan.host.rpc.CookieDto
import oneechan.host.rpc.InitParams
import oneechan.host.rpc.NetFetchResultParams
import oneechan.host.rpc.PreferenceDto
import oneechan.host.rpc.WebViewEventParams
import oneechan.host.rpc.WebViewInterceptResult
import oneechan.host.rpc.WebViewJsCallParams
import oneechan.host.rpc.WebViewJsCallResult
import oneechan.host.rpc.WebViewOverrideResult
import oneechan.host.rpc.WebViewRequestParams
import java.nio.file.Path

/**
 * What differs between the platforms the host runs on: the JVM with AndroidCompat (desktop, iOS)
 * and Android itself. [CommonExtensionHost] holds everything else.
 */
interface HostPlatform {
    /** Starts the runtime extensions need. Called once per host, before anything else. */
    fun boot(paths: HostPaths)

    // ---- network ----------------------------------------------------------------------------

    /** The client extensions get from `NetworkHelper.client`; repo and package downloads use it too. */
    val client: OkHttpClient

    fun defaultUserAgent(): String

    fun setUserAgent(userAgent: String)

    fun cookies(url: String): List<CookieDto>

    fun storeCookies(
        url: String,
        cookies: List<CookieDto>,
    )

    fun clearCookies()

    // ---- host -------------------------------------------------------------------------------

    val capabilities: List<String>

    val engines: Map<String, String>

    /** The platform part of `host.init`. */
    fun init(params: InitParams)

    fun fetchResult(params: NetFetchResultParams): Boolean

    fun challengeResolved(params: ChallengeResolvedParams): Boolean

    fun webViewEvent(params: WebViewEventParams): AcceptedDto

    suspend fun webViewIntercept(params: WebViewRequestParams): WebViewInterceptResult

    suspend fun webViewOverrideUrl(params: WebViewRequestParams): WebViewOverrideResult

    suspend fun webViewJsCall(params: WebViewJsCallParams): WebViewJsCallResult

    // ---- extensions -------------------------------------------------------------------------

    val packages: PackageFormat

    /**
     * Loads the package file the installer prepared and returns the instances of its source
     * classes (each a Source or a SourceFactory).
     */
    suspend fun loadExtension(
        file: Path,
        record: InstalledRecord,
    ): List<Any>

    /** Releases what [loadExtension] holds for [file]. */
    fun unloadExtension(file: Path)

    // ---- source preferences -----------------------------------------------------------------

    /** A screen bound to the source's preferences, after `setupPreferenceScreen` ran on it. */
    fun createPreferenceScreen(source: ConfigurableSource): PreferenceScreen

    fun preferencesOf(screen: PreferenceScreen): List<Preference>

    fun encodePreferences(preferences: List<Preference>): List<PreferenceDto>

    /** Converts [value], asks the change listener and saves the value. False when the listener refused. */
    fun applyPreference(
        preference: Preference,
        value: JsonElement,
    ): Boolean
}
