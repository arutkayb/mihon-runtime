// Modified from Mihon (Apache-2.0): only the text toast the network interceptors use.
package eu.kanade.tachiyomi.util.system

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

fun Context.toast(
    text: String,
    duration: Int = Toast.LENGTH_SHORT,
) {
    Handler(Looper.getMainLooper()).post { Toast.makeText(applicationContext, text, duration).show() }
}
