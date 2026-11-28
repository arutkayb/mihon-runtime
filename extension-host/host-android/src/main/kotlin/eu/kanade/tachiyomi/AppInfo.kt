// Modified from Mihon (Apache-2.0): the version comes from the package manager.
package eu.kanade.tachiyomi

import android.app.Application
import androidx.core.content.pm.PackageInfoCompat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Used by extensions.
 */
@Suppress("UNUSED")
object AppInfo {
    private val packageInfo by lazy {
        val app = Injekt.get<Application>()
        app.packageManager.getPackageInfo(app.packageName, 0)
    }

    /** @since extension-lib 1.3 */
    fun getVersionCode(): Int = PackageInfoCompat.getLongVersionCode(packageInfo).toInt()

    /** @since extension-lib 1.3 */
    fun getVersionName(): String = packageInfo.versionName.orEmpty()

    /** @since extension-lib 1.5 */
    fun getSupportedImageMimeTypes(): List<String> =
        listOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/avif", "image/heif", "image/jxl")
}
