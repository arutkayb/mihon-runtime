package oneechan.host.android

import oneechan.host.install.ExtensionPackage
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.RpcException

/** The checks Mihon's ExtensionLoader runs before it creates a class loader for an extension. */
object ExtensionLoadChecks {
    /**
     * The extension-lib version of a package: the `tachiyomix.extensionLib` metadata, else the
     * version name without its last part ("1.4.12" is lib 1.4). Fails outside the range the host
     * reports in `host.hello`.
     */
    fun libVersion(
        metaDataLib: String?,
        versionName: String?,
    ): Double {
        val lib =
            metaDataLib?.toDoubleOrNull()?.takeUnless { it == 0.0 }
                ?: versionName?.substringBeforeLast('.')?.toDoubleOrNull()
        if (lib == null || lib < ExtensionPackage.LIB_VERSION_MIN || lib > ExtensionPackage.LIB_VERSION_MAX) {
            throw RpcException(
                ErrorCode.UNSUPPORTED_LIB,
                "Lib version is $lib, while only versions ${ExtensionPackage.LIB_VERSION_MIN} to ${ExtensionPackage.LIB_VERSION_MAX} are supported",
            )
        }
        return lib
    }

    /**
     * The package must be signed, by the same certificates the host recorded and trusted at
     * install time. Hashes are SHA-256 of the certificates, in hex.
     */
    fun requireRecordedSigners(
        packageSigners: List<String>,
        recordedSigners: List<String>,
    ) {
        if (packageSigners.isEmpty()) throw RpcException(ErrorCode.UNTRUSTED, "The extension isn't signed")
        val actual = packageSigners.map { it.lowercase() }.toSet()
        val recorded = recordedSigners.map { it.lowercase() }.toSet()
        if (actual != recorded) {
            throw RpcException(ErrorCode.UNTRUSTED, "The extension file is not signed with the key it was installed with")
        }
    }

    /** Source classes of the `tachiyomi.extension.class` metadata: `;`-separated, a leading `.` is relative to the package. */
    fun sourceClassNames(
        metaDataClass: String?,
        packageName: String,
    ): List<String> {
        if (metaDataClass.isNullOrBlank()) throw RpcException(ErrorCode.INVALID_EXTENSION, "Missing source class for $packageName")
        return metaDataClass.split(";").map { it.trim() }.filter { it.isNotEmpty() }.map { if (it.startsWith(".")) packageName + it else it }
    }
}
