package oneechan.host

import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.OkHttpClient
import oneechan.host.install.ExtensionPackage
import oneechan.host.install.InstalledRecord
import oneechan.host.install.PackageFormat
import oneechan.host.install.PackageMeta
import oneechan.host.rpc.AcceptedDto
import oneechan.host.rpc.ChallengeResolvedParams
import oneechan.host.rpc.CookieDto
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.ExtInstallFileParams
import oneechan.host.rpc.ExtProgressEvent
import oneechan.host.rpc.ExtTrustParams
import oneechan.host.rpc.InitParams
import oneechan.host.rpc.InstallPhase
import oneechan.host.rpc.JobDto
import oneechan.host.rpc.NetFetchResultParams
import oneechan.host.rpc.PreferenceDto
import oneechan.host.rpc.RpcDispatcher
import oneechan.host.rpc.RpcEvent
import oneechan.host.rpc.RpcException
import oneechan.host.rpc.RpcRequest
import oneechan.host.rpc.WebViewEventParams
import oneechan.host.rpc.WebViewInterceptResult
import oneechan.host.rpc.WebViewJsCallParams
import oneechan.host.rpc.WebViewJsCallResult
import oneechan.host.rpc.WebViewOverrideResult
import oneechan.host.rpc.WebViewRequestParams
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.copyTo
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [CommonExtensionHost] leaves booting, package files, loading and network to its [HostPlatform]. */
@OptIn(ExperimentalPathApi::class)
class PlatformSplitTest {
    private val root = Files.createTempDirectory("platform-split")
    private val paths = HostPaths(root.resolve("d"), root.resolve("c"), root.resolve("t"))
    private val events = LinkedBlockingQueue<RpcEvent>()
    private val platform = FakePlatform()
    private val host = CommonExtensionHost(paths, platform) { events.add(it) }

    @AfterEach
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `the platform boots once with the host paths`() {
        assertEquals(listOf(paths), platform.boots)
    }

    @Test
    fun `hello reports the platform's capabilities and engines and the common lib range`() {
        val hello = host.hello()
        assertEquals(platform.capabilities, hello.capabilities)
        assertEquals(platform.engines, hello.engines)
        assertEquals(ExtensionPackage.LIB_VERSION_MIN, hello.libVersionMin)
        assertEquals(ExtensionPackage.LIB_VERSION_MAX, hello.libVersionMax)
    }

    @Test
    fun `init sets a new user agent and hands the rest to the platform`() {
        host.init(InitParams(userAgent = "Agent/2", nativeNet = false))
        assertEquals("Agent/2", platform.agent)
        assertEquals(false, platform.inits.single().nativeNet)
    }

    @Test
    fun `an installed package is the platform's file and loads only once trusted`() {
        val done = install(fakeApk("1.4.3"))
        assertEquals(InstallPhase.DONE, done.phase, done.error?.message)
        val record = assertNotNull(host.installed.get(PKG))
        assertEquals(FakeFormat.ARTIFACT, Path.of(record.jarPath).name)
        assertTrue(paths.extensionsDir.resolve(record.jarPath).exists())
        assertEquals(emptyList(), platform.loads, "untrusted code must not load")

        runBlocking { host.extTrust(ExtTrustParams(PKG, 7, SIGNER)) }

        assertEquals(listOf(paths.extensionsDir.resolve(record.jarPath)), platform.loads)
        assertEquals(listOf(FakeSource.ID.toString()), host.sourceList().map { it.id })
    }

    @Test
    fun `a package outside the lib range fails before the platform prepares it`() {
        val failed = install(fakeApk("1.2.1"))
        assertEquals(InstallPhase.FAILED, failed.phase)
        assertEquals(ErrorCode.UNSUPPORTED_LIB, failed.error?.code)
        assertEquals(0, platform.format.prepared)
        assertNull(host.installed.get(PKG))
    }

    @Test
    fun `a jar on a platform without jars fails with the platform's error`() {
        val jar = root.resolve("ext.jar").also { it.writeText("not a jar") }
        val failed = install(jar)
        assertEquals(InstallPhase.FAILED, failed.phase)
        assertEquals(ErrorCode.INVALID_PARAMS, failed.error?.code)
    }

    @Test
    fun `a new user agent drops loaded sources so they load again`() {
        install(fakeApk("1.4.3"))
        runBlocking { host.extTrust(ExtTrustParams(PKG, 7, SIGNER)) }
        assertEquals(1, platform.loads.size)

        host.setUserAgent("Agent/3")
        runBlocking { host.registry.get(FakeSource.ID) }

        assertEquals("Agent/3", platform.agent)
        assertEquals(2, platform.loads.size)
    }

    @Test
    fun `uninstall unloads the package file through the platform`() {
        install(fakeApk("1.4.3"))
        runBlocking { host.extTrust(ExtTrustParams(PKG, 7, SIGNER)) }
        val file = paths.extensionsDir.resolve(host.installed.get(PKG)!!.jarPath)

        runBlocking { host.extUninstall(PKG) }

        assertTrue(file in platform.unloads)
        assertFalse(file.exists())
    }

    @Test
    fun `the dispatcher answers host calls through the platform`() {
        val response = runBlocking { RpcDispatcher(host).dispatch(RpcRequest("1", "host.hello")) }
        assertNull(response.error)
        assertTrue(response.result.toString().contains("fake.engine"))
    }

    private fun install(file: Path): ExtProgressEvent {
        val job = host.extInstallFile(ExtInstallFileParams(file.toString()))
        return awaitJob(job)
    }

    private fun awaitJob(job: JobDto): ExtProgressEvent {
        while (true) {
            val event = events.poll(30, TimeUnit.SECONDS) ?: error("No progress for job ${job.jobId}")
            if (event.event != "ext.progress") continue
            val progress = host.json.decodeFromJsonElement<ExtProgressEvent>(event.data)
            if (progress.jobId == job.jobId && progress.phase in setOf(InstallPhase.DONE, InstallPhase.FAILED)) return progress
        }
    }

    private fun fakeApk(versionName: String): Path =
        root.resolve("fake-$versionName.apk").also {
            it.writeText("$PKG\n$versionName\n7\n$SIGNER\n.FakeSource\n")
        }

    private class FakeFormat : PackageFormat {
        var prepared = 0

        override val artifactName = ARTIFACT
        override val prefersJar = false

        override fun inspectApk(apk: Path): PackageMeta {
            val (pkg, versionName, versionCode, signer, sourceClass) = apk.readLines()
            return PackageMeta(
                packageName = pkg,
                versionName = versionName,
                versionCode = versionCode.toLong(),
                label = "Tachiyomi: Fake",
                reqFeatures = listOf(ExtensionPackage.EXTENSION_FEATURE),
                metaData = mapOf(ExtensionPackage.METADATA_SOURCE_CLASS to sourceClass),
                signatureHashes = listOf(signer),
            )
        }

        override fun inspectJar(jar: Path): PackageMeta = throw RpcException(ErrorCode.INVALID_PARAMS, "This platform installs APKs only")

        override fun prepareApk(
            apk: Path,
            out: Path,
        ) {
            prepared++
            apk.copyTo(out)
        }

        override fun prepareJar(
            jar: Path,
            out: Path,
        ) = error("not used")

        override fun apkIcon(apk: Path): ByteArray? = null

        override fun jarIcon(jar: Path): ByteArray? = null

        companion object {
            const val ARTIFACT = "ext.fake"
        }
    }

    private class FakeSource : Source {
        override val id = ID
        override val name = "Fake"
        override val lang = "en"
        override val supportsLatest = false

        override suspend fun getPopularManga(page: Int) = MangasPage(emptyList(), false)

        override suspend fun getLatestUpdates(page: Int) = MangasPage(emptyList(), false)

        override suspend fun getSearchManga(
            page: Int,
            query: String,
            filters: FilterList,
        ) = MangasPage(emptyList(), false)

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ) = SMangaUpdate(manga, chapters)

        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()

        companion object {
            const val ID = 4242L
        }
    }

    private class FakePlatform : HostPlatform {
        val boots = mutableListOf<HostPaths>()
        val inits = mutableListOf<InitParams>()
        val loads = mutableListOf<Path>()
        val unloads = mutableListOf<Path>()
        var agent = "Agent/1"
        val format = FakeFormat()

        override fun boot(paths: HostPaths) {
            boots += paths
        }

        override val client = OkHttpClient()

        override fun defaultUserAgent() = agent

        override fun setUserAgent(userAgent: String) {
            agent = userAgent
        }

        override fun cookies(url: String) = emptyList<CookieDto>()

        override fun storeCookies(
            url: String,
            cookies: List<CookieDto>,
        ) = Unit

        override fun clearCookies() = Unit

        override val capabilities = listOf("fake.capability")
        override val engines = mapOf("js" to "fake.engine")

        override fun init(params: InitParams) {
            inits += params
        }

        override fun fetchResult(params: NetFetchResultParams) = false

        override fun challengeResolved(params: ChallengeResolvedParams) = false

        override fun webViewEvent(params: WebViewEventParams) = AcceptedDto(false)

        override suspend fun webViewIntercept(params: WebViewRequestParams) = WebViewInterceptResult(null)

        override suspend fun webViewOverrideUrl(params: WebViewRequestParams) = WebViewOverrideResult(false)

        override suspend fun webViewJsCall(params: WebViewJsCallParams) = WebViewJsCallResult(null)

        override val packages: PackageFormat = format

        override suspend fun loadExtension(
            file: Path,
            record: InstalledRecord,
        ): List<Any> {
            loads.add(file)
            return listOf(FakeSource())
        }

        override fun unloadExtension(file: Path) {
            unloads.add(file)
        }

        override fun createPreferenceScreen(source: ConfigurableSource): PreferenceScreen = error("not used")

        override fun preferencesOf(screen: PreferenceScreen): List<Preference> = emptyList()

        override fun encodePreferences(preferences: List<Preference>) = emptyList<PreferenceDto>()

        override fun applyPreference(
            preference: Preference,
            value: JsonElement,
        ) = false
    }

    private companion object {
        const val PKG = "eu.kanade.tachiyomi.extension.en.fake"
        const val SIGNER = "ab12"
    }
}
