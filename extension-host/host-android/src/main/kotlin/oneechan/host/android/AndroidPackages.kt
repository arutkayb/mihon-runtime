package oneechan.host.android

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import oneechan.host.util.sha256Hex
import java.io.File

/** Reads an extension APK that is not installed, through the package manager (as Mihon reads private extensions). */
internal object AndroidPackages {
    @Suppress("DEPRECATION")
    private val FLAGS =
        PackageManager.GET_CONFIGURATIONS or
            PackageManager.GET_META_DATA or
            PackageManager.GET_SIGNATURES or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0)

    fun archiveInfo(
        context: Context,
        apk: File,
    ): PackageInfo? {
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, FLAGS) ?: return null
        info.applicationInfo?.apply {
            sourceDir = apk.absolutePath
            publicSourceDir = apk.absolutePath
        }
        return info
    }

    /** SHA-256 of the signer certificates, like Mihon's `ExtensionLoader.getSignatures`. */
    @Suppress("DEPRECATION")
    fun signatureHashes(info: PackageInfo): List<String> {
        val signatures =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = info.signingInfo ?: return emptyList()
                if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
            } else {
                info.signatures
            }
        return signatures.orEmpty().map { sha256Hex(it.toByteArray()) }.distinct()
    }

    fun metaData(info: PackageInfo): Map<String, String> {
        val bundle = info.applicationInfo?.metaData ?: return emptyMap()
        @Suppress("DEPRECATION")
        return bundle.keySet().associateWith { key -> bundle.get(key)?.toString().orEmpty() }
    }
}
