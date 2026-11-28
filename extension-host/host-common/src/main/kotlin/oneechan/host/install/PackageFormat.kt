package oneechan.host.install

import java.nio.file.Path

/** Everything the installer needs from an extension package's manifest and signature. */
data class PackageMeta(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val label: String?,
    val reqFeatures: List<String>,
    val metaData: Map<String, String>,
    val signatureHashes: List<String>,
)

/** Manifest keys and the extension-lib range of Tachiyomi/Mihon extension packages. */
object ExtensionPackage {
    const val EXTENSION_FEATURE = "tachiyomi.extension"
    const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
    const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
    const val METADATA_NSFW = "tachiyomi.extension.nsfw"

    const val METADATA_NAME = "tachiyomix.name"
    const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
    const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"

    const val LIB_VERSION_MIN = 1.3
    const val LIB_VERSION_MAX = 1.6
}

/** How a platform reads extension packages and turns them into the file it loads. */
interface PackageFormat {
    /** Name of the loadable file inside a version directory. */
    val artifactName: String

    /** Whether a repo's JVM jar is installed instead of its APK when the repo offers one. */
    val prefersJar: Boolean

    fun inspectApk(apk: Path): PackageMeta

    /** Manifest of a pre-converted jar; [PackageMeta.signatureHashes] holds its signers, or its content hash when unsigned. */
    fun inspectJar(jar: Path): PackageMeta

    /** Writes the loadable file for [apk] to [out]. */
    fun prepareApk(
        apk: Path,
        out: Path,
    )

    fun prepareJar(
        jar: Path,
        out: Path,
    )

    fun apkIcon(apk: Path): ByteArray?

    fun jarIcon(jar: Path): ByteArray?
}
