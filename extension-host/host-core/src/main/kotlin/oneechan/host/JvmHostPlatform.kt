package oneechan.host

import android.app.Application
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.sourcePreferences
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import oneechan.host.install.InstalledRecord
import oneechan.host.install.JvmPackageFormat
import oneechan.host.install.PackageFormat
import oneechan.host.net.NativeNet
import oneechan.host.net.NetworkPlatform
import oneechan.host.net.RpcChallengeSolver
import oneechan.host.net.RpcNativeNet
import oneechan.host.platform.Graphics
import oneechan.host.platform.JsEngines
import oneechan.host.platform.Toasts
import oneechan.host.platform.WebViewBackends
import oneechan.host.rpc.AcceptedDto
import oneechan.host.rpc.ChallengeResolvedParams
import oneechan.host.rpc.CookieDto
import oneechan.host.rpc.HostToastEvent
import oneechan.host.rpc.InitParams
import oneechan.host.rpc.NetFetchResultParams
import oneechan.host.rpc.PreferenceDto
import oneechan.host.rpc.RpcEvent
import oneechan.host.rpc.WebViewEventParams
import oneechan.host.rpc.WebViewInterceptResult
import oneechan.host.rpc.WebViewJsCallParams
import oneechan.host.rpc.WebViewJsCallResult
import oneechan.host.rpc.WebViewOverrideResult
import oneechan.host.rpc.WebViewRequestParams
import oneechan.host.source.PreferenceCodec
import oneechan.host.webview.RpcWebViewHost
import oneechan.host.webview.WebViewCalls
import suwayomi.tachidesk.manga.impl.util.PackageTools
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.nio.file.Path
import kotlin.io.path.absolutePathString

/**
 * The JVM platform (desktop host, iOS embedded host): Suwayomi's AndroidCompat runs the Android
 * APIs extensions call, extensions are converted to jars, and extension HTTP, challenges and
 * WebViews can be handed to the app over RPC.
 */
class JvmHostPlatform(
    /** The platform HTTP stack when embedded (JNI); in development it is reached over RPC. */
    private val platformNativeNet: NativeNet? = null,
    /** Whether an app is listening for events (dev host); the RPC transport needs one. */
    private val appConnected: () -> Boolean = { true },
    private val events: EventSink,
) : HostPlatform {
    private val json = hostJson

    override fun boot(paths: HostPaths) = HostRuntime.ensureBooted(paths)

    private val network: NetworkHelper by lazy { Injekt.get() }

    override val client: OkHttpClient get() = network.client

    override fun defaultUserAgent(): String = network.defaultUserAgentProvider()

    override fun setUserAgent(userAgent: String) = network.setDefaultUserAgent(userAgent)

    override fun cookies(url: String): List<CookieDto> =
        network.cookieStore.get(url.toHttpUrl()).map {
            CookieDto(it.name, it.value, it.domain, it.path, it.expiresAt.takeIf { _ -> it.persistent }, it.secure, it.httpOnly, it.hostOnly)
        }

    override fun storeCookies(
        url: String,
        cookies: List<CookieDto>,
    ) {
        val httpUrl = url.toHttpUrl()
        network.cookieStore.addAll(
            httpUrl,
            cookies.map { dto ->
                Cookie
                    .Builder()
                    .name(dto.name)
                    .value(dto.value)
                    .apply { if (dto.hostOnly) hostOnlyDomain(dto.domain.trimStart('.')) else domain(dto.domain.trimStart('.')) }
                    .path(dto.path)
                    .apply { dto.expiresAt?.let(::expiresAt) }
                    .apply { if (dto.secure) secure() }
                    .apply { if (dto.httpOnly) httpOnly() }
                    .build()
            },
        )
    }

    override fun clearCookies() {
        network.cookieStore.removeAll()
    }

    override val capabilities =
        listOf("repo.index.pb", "repo.legacy", "ext.installFile", "lib.legacyDispatch", "cloudflare.solver", "net.native", "net.cookies", "webview", "source.related")

    override val engines: Map<String, String>
        get() = mapOf("js" to JsEngines.name, "graphics" to Graphics.backend().name, "webview" to WebViewBackends.name)

    private val rpcNativeNet by lazy { RpcNativeNet(events, json, appConnected) }
    private val rpcChallengeSolver by lazy { RpcChallengeSolver(events, json, ::storeCookies) }
    private val rpcWebViewHost by lazy { RpcWebViewHost(events, json, appConnected) }

    override fun init(params: InitParams) {
        params.replaceAndroidUserAgents?.let { NetworkPlatform.replaceAndroidUserAgents = it }
        params.bypassEnabled?.let { NetworkPlatform.bypassEnabled = it }
        params.nativeNet?.let { enabled -> NetworkPlatform.nativeNet = if (enabled) platformNativeNet ?: rpcNativeNet else null }
        // An app is connected: it can solve challenges hit on the JVM-network path too.
        NetworkPlatform.challengeSolver = rpcChallengeSolver
        // The app runs extension WebViews on WKWebView (webview.* events and RPCs).
        params.webView?.let { enabled -> WebViewBackends.host = if (enabled) rpcWebViewHost else null }
        // ... and shows extension Toasts like its own.
        Toasts.sink = { text, long -> events.emit(RpcEvent("host.toast", json.encodeToJsonElement(HostToastEvent(text, long)))) }
    }

    override fun fetchResult(params: NetFetchResultParams): Boolean = rpcNativeNet.complete(params)

    override fun challengeResolved(params: ChallengeResolvedParams): Boolean = rpcChallengeSolver.complete(params)

    override fun webViewEvent(params: WebViewEventParams): AcceptedDto = WebViewCalls.event(params)

    override suspend fun webViewIntercept(params: WebViewRequestParams): WebViewInterceptResult = WebViewCalls.intercept(params)

    override suspend fun webViewOverrideUrl(params: WebViewRequestParams): WebViewOverrideResult = WebViewCalls.overrideUrl(params)

    override suspend fun webViewJsCall(params: WebViewJsCallParams): WebViewJsCallResult = WebViewCalls.jsCall(params)

    override val packages: PackageFormat = JvmPackageFormat

    override suspend fun loadExtension(
        file: Path,
        record: InstalledRecord,
    ): List<Any> = listOf(PackageTools.loadExtensionSources(file, record.className))

    override fun unloadExtension(file: Path) {
        PackageTools.jarLoaderMap.remove(file.absolutePathString())?.close()
    }

    override fun createPreferenceScreen(source: ConfigurableSource): PreferenceScreen {
        val screen = PreferenceScreen(Injekt.get<Application>())
        screen.sharedPreferences = source.sourcePreferences()
        source.setupPreferenceScreen(screen)
        return screen
    }

    override fun preferencesOf(screen: PreferenceScreen): List<Preference> = screen.preferences

    override fun encodePreferences(preferences: List<Preference>): List<PreferenceDto> = PreferenceCodec.encode(preferences)

    override fun applyPreference(
        preference: Preference,
        value: JsonElement,
    ): Boolean {
        val newValue = PreferenceCodec.decodeValue(preference, value)
        return preference.callChangeListener(newValue).also { ok -> if (ok) preference.saveNewValue(newValue) }
    }
}
