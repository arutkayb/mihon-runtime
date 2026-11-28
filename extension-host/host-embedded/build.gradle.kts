plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.shadowjar)
    id("app.cash.licensee")
}

// The iOS app ships this jar. No GPL or AGPL library may enter it; weak copyleft (MPL, EPL, a
// dual LGPL offer) is allowed by the app's license rules.
licensee {
    allow("Apache-2.0")
    allow("MIT")
    allow("MIT-0")
    allow("BSD-2-Clause")
    allow("BSD-3-Clause")
    allow("ISC")
    allow("Zlib")
    allow("Unicode-3.0")
    allow("Unicode-DFS-2016")
    allow("CC0-1.0")
    allow("MPL-2.0")
    allow("EPL-1.0")
    allow("EPL-2.0")
    // POMs that name a license only by URL; each license file was read.
    allowUrl("https://github.com/null2264/injekt-koin/blob/master/LICENSE") { because("MIT") }
    allowUrl("https://github.com/usefulness/webp-imageio/blob/master/LICENSE") { because("Apache-2.0") }
    allowUrl("https://raw.githubusercontent.com/unicode-org/icu/maint/maint-78/LICENSE") { because("Unicode-3.0") }
    allowUrl("https://github.com/haraldk/TwelveMonkeys#license") { because("BSD-3-Clause") }
    allowUrl("https://github.com/hsiafan/apk-parser/blob/master/LICENSE.txt") { because("BSD-2-Clause") }
    allowUrl("http://antlr.org/license.html") { because("BSD-3-Clause") }
    allowUrl("https://www.antlr.org/license.html") { because("BSD-3-Clause") }
    allowUrl("https://www.bouncycastle.org/licence.html") { because("MIT (Bouncy Castle Licence)") }
    allowUrl("https://jsoup.org/license") { because("MIT") }
    allowUrl("http://www.mozilla.org/MPL/2.0/index.txt") { because("MPL-2.0") }
    allowUrl("https://asm.ow2.io/license.html") { because("BSD-3-Clause") }
    allowUrl("https://opensource.org/license/mit") { because("MIT") }
    allowDependency("com.github.Aliucord", "axml", "ed26565eb0") { because("Apache-2.0 (LICENSE.txt of the repo)") }
}

dependencies {
    implementation(project(":host-core"))

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(hostLibs.junit.jupiter)
    testRuntimeOnly(hostLibs.junit.launcher)
}

// The jar the iOS app embeds (jvm-ios/package.sh copies it into the app bundle).
tasks.shadowJar {
    archiveBaseName = "oneechan-host-embedded"
    archiveClassifier = ""
    archiveVersion = ""
    mergeServiceFiles()

    // Desktop-only resources that iOS can never use. An app cannot load a native library out of a
    // jar, and these are desktop builds anyway: on iOS images are decoded by the native backend,
    // HTTP bodies are decoded by the app, and nothing else calls JNA. The Java classes of
    // webp-imageio, zstd-kmp and JNA stay in the jar; only their platform binaries go.
    //   native/**   webp-imageio (Windows, Linux, macOS libraries)
    //   jni/**      zstd-kmp (Windows, Linux, macOS libraries)
    //   com/sun/jna/**/*jnidispatch*   JNA's platform binaries (not its Java classes)
    exclude("native/**", "jni/**", "com/sun/jna/**/*jnidispatch*")
    // Noto fonts from Suwayomi's AndroidCompat. Only its Typeface loads them, and the jar has
    // Oneechan's own android.graphics.Typeface (android-compat/src/overlay), which only names a
    // font; the native backend resolves it through CoreText. The desktop host keeps the fonts.
    exclude("font/**")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs(JvmFlags.extensionHost)
}
