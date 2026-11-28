plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Host logic shared by every platform. It compiles against the extension API of :source-api but
// does not ship it: each platform provides its own build of that API (AndroidCompat on the JVM,
// the real Android classes in host-android), behind oneechan.host.HostPlatform.
dependencies {
    compileOnly(project(":source-api"))

    testImplementation(project(":source-api"))
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.coroutines.test)
    testImplementation(hostLibs.junit.jupiter)
    testRuntimeOnly(hostLibs.junit.launcher)
}
