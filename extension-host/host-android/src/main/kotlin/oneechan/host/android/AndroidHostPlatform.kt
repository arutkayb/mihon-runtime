package oneechan.host.android

import android.app.Application
import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.ConfigurableSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import oneechan.host.HostPaths
import oneechan.host.HostPlatform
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
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.get
import java.nio.file.Path

/**
 * Android: extensions run in ART against the real Android APIs, with Mihon's NetworkHelper
 * (OkHttp, the WebView cookie store and the WebView Cloudflare interceptor). The app answers no
 * `net.fetch`, challenge or `webview.*` calls here; the host does all of it itself.
 */
class AndroidHostPlatform(
    private val app: Application,
) : HostPlatform {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val loader = AndroidExtensionLoader(app)
    private val preferenceScreens = AndroidPreferences(app)

    override fun boot(paths: HostPaths) = registerInjekt(app, scope)

    private val network: NetworkHelper get() = Injekt.get()

    override val client: OkHttpClient get() = network.client

    override fun defaultUserAgent(): String = network.defaultUserAgentProvider()

    override fun setUserAgent(userAgent: String) = network.setDefaultUserAgent(userAgent)

    override fun cookies(url: String): List<CookieDto> =
        network.cookieJar.get(url.toHttpUrl()).map {
            CookieDto(it.name, it.value, it.domain, it.path, it.expiresAt.takeIf { _ -> it.persistent }, it.secure, it.httpOnly, it.hostOnly)
        }

    override fun storeCookies(
        url: String,
        cookies: List<CookieDto>,
    ) {
        val httpUrl = url.toHttpUrl()
        network.cookieJar.saveFromResponse(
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

    override fun clearCookies() = network.cookieJar.removeAll()

    override val capabilities =
        listOf("repo.index.pb", "repo.legacy", "ext.installFile", "lib.legacyDispatch", "net.cookies", "source.related")

    override val engines = mapOf("js" to "quickjs", "graphics" to "android", "webview" to "android")

    override fun init(params: InitParams) = Unit

    override fun fetchResult(params: NetFetchResultParams) = false

    override fun challengeResolved(params: ChallengeResolvedParams) = false

    override fun webViewEvent(params: WebViewEventParams) = AcceptedDto(false)

    override suspend fun webViewIntercept(params: WebViewRequestParams) = WebViewInterceptResult(null)

    override suspend fun webViewOverrideUrl(params: WebViewRequestParams) = WebViewOverrideResult(false)

    override suspend fun webViewJsCall(params: WebViewJsCallParams) = WebViewJsCallResult(null)

    override val packages: PackageFormat = AndroidPackageFormat(app)

    override suspend fun loadExtension(
        file: Path,
        record: InstalledRecord,
    ): List<Any> = loader.load(file, record)

    override fun unloadExtension(file: Path) = loader.unload(file)

    override fun createPreferenceScreen(source: ConfigurableSource): PreferenceScreen = preferenceScreens.createScreen(source)

    override fun preferencesOf(screen: PreferenceScreen): List<Preference> = preferenceScreens.preferencesOf(screen)

    override fun encodePreferences(preferences: List<Preference>): List<PreferenceDto> = preferenceScreens.encode(preferences)

    override fun applyPreference(
        preference: Preference,
        value: JsonElement,
    ): Boolean = preferenceScreens.apply(preference, value)

    private companion object {
        @Volatile
        private var registered = false

        /** What extensions take from Injekt, as Mihon's MetroInjektRegistrar exposes it. */
        @OptIn(ExperimentalSerializationApi::class)
        @Synchronized
        fun registerInjekt(
            app: Application,
            scope: CoroutineScope,
        ) {
            if (registered) return
            Injekt.addSingleton<Application>(app)
            Injekt.addSingleton<Context>(app)
            Injekt.addSingleton<Json>(
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                },
            )
            Injekt.addSingleton<ProtoBuf>(ProtoBuf)
            Injekt.addSingleton<NetworkHelper>(NetworkHelper(app, scope))
            Injekt.addSingleton<JavaScriptEngine>(JavaScriptEngine(app))
            registered = true
        }
    }
}
