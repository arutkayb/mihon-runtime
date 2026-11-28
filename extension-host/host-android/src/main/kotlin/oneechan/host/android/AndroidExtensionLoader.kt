package oneechan.host.android

import android.content.Context
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import oneechan.host.install.ExtensionPackage
import oneechan.host.install.InstalledRecord
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.RpcException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads extension APKs into ART as Mihon's ExtensionLoader does: lib version and signer checks
 * first, then a delegate-last class loader with the app's class loader as parent, so extensions
 * use the host's copies of the extension API and its libraries.
 */
class AndroidExtensionLoader(
    private val context: Context,
) {
    private val loaders = ConcurrentHashMap<String, ClassLoader>()

    fun load(
        file: Path,
        record: InstalledRecord,
    ): List<Any> {
        val apk = file.toFile()
        val info =
            AndroidPackages.archiveInfo(context, apk)
                ?: throw RpcException(ErrorCode.INVALID_EXTENSION, "Cannot read ${record.pkgName} at $apk")
        if (info.packageName != record.pkgName) {
            throw RpcException(ErrorCode.INVALID_EXTENSION, "$apk is ${info.packageName}, not ${record.pkgName}")
        }
        val metaData = AndroidPackages.metaData(info)
        ExtensionLoadChecks.libVersion(metaData[ExtensionPackage.METADATA_EXTENSION_LIB], info.versionName)
        ExtensionLoadChecks.requireRecordedSigners(AndroidPackages.signatureHashes(info), record.signatureHashes)
        if (apk.canWrite() && !apk.setReadOnly()) throw RpcException(ErrorCode.INTERNAL, "Could not make $apk read-only")

        val loader = loaders.computeIfAbsent(apk.absolutePath) { DelegateLastClassLoaderCompat(it, null, context.classLoader) }
        return ExtensionLoadChecks.sourceClassNames(metaData[ExtensionPackage.METADATA_SOURCE_CLASS], info.packageName).map { name ->
            Class.forName(name, false, loader).getDeclaredConstructor().newInstance()
        }
    }

    /** ART cannot close a class loader; dropping it lets the extension's classes be collected. */
    fun unload(file: Path) {
        loaders.remove(file.toFile().absolutePath)
    }
}
