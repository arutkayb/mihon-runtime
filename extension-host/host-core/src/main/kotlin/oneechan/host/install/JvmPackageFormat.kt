package oneechan.host.install

import net.dongliu.apk.parser.ApkFile
import net.dongliu.apk.parser.bean.Icon
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.RpcException
import oneechan.host.util.sha256Hex
import suwayomi.tachidesk.manga.impl.util.PackageTools
import suwayomi.tachidesk.manga.impl.util.ResourceArscIconParser
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.deleteIfExists
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream

/**
 * Packages on the JVM: an APK goes through dex2jar (+ BytecodeEditor) and gets its `assets/`
 * merged; a repo's JVM jar is used as it is. Both end up as `ext.jar` without `META-INF/`.
 */
object JvmPackageFormat : PackageFormat {
    const val JAR_NAME = "ext.jar"

    override val artifactName = JAR_NAME

    override val prefersJar = true

    override fun inspectApk(apk: Path): PackageMeta = PackageInspector.inspectApk(apk)

    override fun inspectJar(jar: Path): PackageMeta {
        val signers = PackageInspector.jarSignerHashes(jar)
        // An unsigned jar has no signer: its content hash acts as the trust identity.
        return PackageInspector.inspectJar(jar).copy(signatureHashes = signers.ifEmpty { listOf(sha256Hex(jar)) })
    }

    override fun prepareApk(
        apk: Path,
        out: Path,
    ) {
        val rawJar = out.resolveSibling("raw.jar")
        try {
            PackageTools.dex2jar(apk, rawJar)
        } catch (e: Exception) {
            throw RpcException(ErrorCode.DEX2JAR_FAILED, "dex2jar failed: ${e.message}", cause = e)
        }
        mergeAssets(apk, rawJar, out)
        rawJar.deleteIfExists()
    }

    /** The signature was verified by [inspectJar]; META-INF is dropped like for converted APKs. */
    override fun prepareJar(
        jar: Path,
        out: Path,
    ) {
        ZipOutputStream(out.outputStream().buffered()).use { output ->
            ZipInputStream(jar.inputStream().buffered()).use { input ->
                generateSequence { input.nextEntry }.forEach { entry ->
                    if (!entry.isDirectory && !entry.name.startsWith("META-INF/")) {
                        output.putNextEntry(ZipEntry(entry.name))
                        input.copyTo(output)
                        output.closeEntry()
                    }
                }
            }
        }
    }

    override fun apkIcon(apk: Path): ByteArray? =
        ApkFile(apk.toFile()).use { parsed ->
            parsed.allIcons
                .filterIsInstance<Icon>()
                .mapNotNull { icon -> icon.data?.let { it to icon.density } }
                .maxByOrNull { it.second }
                ?.first
        }

    override fun jarIcon(jar: Path): ByteArray? =
        org.apache.commons.compress.archivers.zip.ZipFile.builder().setPath(jar).get().use { zip ->
            ResourceArscIconParser.extractIcon(zip).use { it.readBytes() }
        }

    private fun mergeAssets(
        apk: Path,
        jar: Path,
        out: Path,
    ) {
        val written = HashSet<String>()
        ZipOutputStream(out.outputStream().buffered()).use { output ->
            ZipInputStream(jar.inputStream().buffered()).use { input ->
                generateSequence { input.nextEntry }.forEach { entry ->
                    if (!entry.name.startsWith("META-INF/") && written.add(entry.name)) {
                        output.putNextEntry(ZipEntry(entry.name))
                        input.copyTo(output)
                        output.closeEntry()
                    }
                }
            }
            ZipFile(apk.toFile()).use { apkZip ->
                apkZip.entries().asSequence().filter { it.name.startsWith("assets/") && !it.isDirectory }.forEach { entry ->
                    if (written.add(entry.name)) {
                        output.putNextEntry(ZipEntry(entry.name))
                        apkZip.getInputStream(entry).use { it.copyTo(output) }
                        output.closeEntry()
                    }
                }
            }
        }
    }
}
