// The extension host on Android. This module is built by the app's Android build (it includes it
// as a project); the JVM build of this repository does not include it, as it has no Android SDK.
// It compiles host-common's sources itself, against the extension API in src/main/kotlin (ported
// from Mihon) instead of AndroidCompat.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

private val hostDir = projectDir.parentFile

/** The vendored Suwayomi repo-index classes and the Cloudflare types that host-common uses. */
abstract class SyncSharedSources : DefaultTask() {
    @get:Internal
    abstract val hostDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    private val vendorIncludes =
        listOf(
            "suwayomi/tachidesk/manga/impl/extension/github/**",
            "suwayomi/tachidesk/manga/model/dataclass/ExtensionStore.kt",
            "suwayomi/tachidesk/manga/model/dataclass/ExtensionInfo.kt",
        )
    private val sourceApiIncludes = listOf("oneechan/host/net/Cloudflare.kt")

    @get:InputFiles
    val inputs: FileCollection
        get() =
            hostDir.dir("vendor/suwayomi/server/src/main/kotlin").get().asFileTree.matching { include(vendorIncludes) } +
                hostDir.dir("source-api/src/main/kotlin").get().asFileTree.matching { include(sourceApiIncludes) }

    @TaskAction
    fun sync() {
        fs.sync {
            from(hostDir.dir("vendor/suwayomi/server/src/main/kotlin")) { include(vendorIncludes) }
            from(hostDir.dir("source-api/src/main/kotlin")) { include(sourceApiIncludes) }
            into(outputDir)
        }
    }
}

val syncSharedSources =
    tasks.register<SyncSharedSources>("syncSharedSources") {
        hostDir.set(project.layout.projectDirectory.dir(".."))
        outputDir.set(layout.buildDirectory.dir("shared-src/kotlin"))
    }

androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addStaticSourceDirectory(File(hostDir, "host-common/src/main/kotlin").absolutePath)
        variant.sources.kotlin?.addGeneratedSourceDirectory(syncSharedSources, SyncSharedSources::outputDir)
    }
}

android {
    namespace = "oneechan.host.android"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        freeCompilerArgs.addAll("-Xcontext-parameters")
        optIn.addAll("kotlin.concurrent.atomics.ExperimentalAtomicApi", "kotlinx.serialization.ExperimentalSerializationApi")
    }
}

// The libraries extensions are compiled against, at the versions Mihon ships. The app keeps them
// whole in R8 (consumer-rules.pro): extensions call into them by name.
dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json-okio:1.13.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.13.0")
    api("com.squareup.okhttp3:okhttp:5.5.1")
    api("com.squareup.okhttp3:logging-interceptor:5.5.1")
    api("com.squareup.okhttp3:okhttp-brotli:5.5.1")
    api("com.squareup.okhttp3:okhttp-dnsoverhttps:5.5.1")
    api("com.squareup.okhttp3:okhttp-zstd:5.5.1")
    api("com.squareup.okio:okio:3.18.2")
    api("org.jsoup:jsoup:1.24.1")
    api("io.reactivex:rxjava:1.3.8")
    api("uy.kohesive.injekt:injekt-core:1.16.1")
    api("androidx.preference:preference-ktx:1.2.1")
    api("androidx.webkit:webkit:1.18.0")
    api("androidx.core:core-ktx:1.18.0")
    api("com.github.zhanghai.quickjs-java:quickjs-android:547f5b1597")
    implementation("io.github.oshai:kotlin-logging-android:8.0.4")
}
