package oneechan.host.android

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.graphics.drawable.toBitmap
import oneechan.host.install.PackageFormat
import oneechan.host.install.PackageMeta
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.RpcException
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * Packages on Android: ART runs the APK itself. The installer keeps a read-only copy, because
 * Android 14 and later refuse to load code from a writable file.
 */
class AndroidPackageFormat(
    private val context: Context,
) : PackageFormat {
    override val artifactName = APK_NAME

    override val prefersJar = false

    override fun inspectApk(apk: Path): PackageMeta {
        val info =
            AndroidPackages.archiveInfo(context, apk.toFile())
                ?: throw RpcException(ErrorCode.INVALID_EXTENSION, "Not a valid APK")
        val appInfo = info.applicationInfo
        return PackageMeta(
            packageName = info.packageName,
            versionName = info.versionName.orEmpty(),
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            label = appInfo?.let { it.nonLocalizedLabel?.toString() ?: context.packageManager.getApplicationLabel(it).toString() },
            reqFeatures = info.reqFeatures.orEmpty().mapNotNull { it.name },
            metaData = AndroidPackages.metaData(info),
            signatureHashes = AndroidPackages.signatureHashes(info),
        )
    }

    override fun inspectJar(jar: Path): PackageMeta = throw jarsUnsupported()

    override fun prepareApk(
        apk: Path,
        out: Path,
    ) {
        Files.copy(apk, out)
        if (!out.toFile().setReadOnly()) throw RpcException(ErrorCode.INTERNAL, "Could not make $out read-only")
    }

    override fun prepareJar(
        jar: Path,
        out: Path,
    ) = throw jarsUnsupported()

    override fun apkIcon(apk: Path): ByteArray? {
        val appInfo = AndroidPackages.archiveInfo(context, apk.toFile())?.applicationInfo ?: return null
        val bitmap = context.packageManager.getApplicationIcon(appInfo).toBitmap()
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    override fun jarIcon(jar: Path): ByteArray? = null

    private fun jarsUnsupported() = RpcException(ErrorCode.INVALID_PARAMS, "Android installs extension APKs, not jars")

    companion object {
        const val APK_NAME = "ext.apk"
    }
}
