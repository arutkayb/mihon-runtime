package oneechan.host.android

import android.annotation.SuppressLint
import android.content.Context
import androidx.preference.CheckBoxPreference
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.TwoStatePreference
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.preferenceKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.PreferenceDto
import oneechan.host.rpc.RpcException

/** Source preference screens on real androidx.preference classes, encoded like the JVM host does. */
class AndroidPreferences(
    private val context: Context,
) {
    @SuppressLint("RestrictedApi")
    fun createScreen(source: ConfigurableSource): PreferenceScreen {
        val manager = PreferenceManager(context)
        manager.sharedPreferencesName = source.preferenceKey()
        val screen = manager.createPreferenceScreen(context)
        source.setupPreferenceScreen(screen)
        return screen
    }

    fun preferencesOf(screen: PreferenceScreen): List<Preference> = (0 until screen.preferenceCount).map(screen::getPreference)

    fun encode(preferences: List<Preference>): List<PreferenceDto> = preferences.mapNotNull(::encodeOne)

    @Suppress("UNCHECKED_CAST")
    private fun encodeOne(pref: Preference): PreferenceDto? {
        val key = pref.key
        val title = pref.title?.toString()
        val summary = runCatching { pref.summary?.toString() }.getOrNull()
        val visible = pref.isVisible
        val enabled = pref.isEnabled
        val default = defaultValue(pref)
        return when (pref) {
            is EditTextPreference ->
                PreferenceDto.EditText(
                    key = key,
                    title = title,
                    summary = summary,
                    visible = visible,
                    enabled = enabled,
                    dialogTitle = pref.dialogTitle?.toString(),
                    dialogMessage = pref.dialogMessage?.toString(),
                    text = pref.text,
                    default = default as? String,
                    value = pref.text,
                )

            is ListPreference ->
                PreferenceDto.List(
                    key = key,
                    title = title,
                    summary = summary,
                    visible = visible,
                    enabled = enabled,
                    entries = pref.entries.orEmpty().map { it.toString() },
                    entryValues = pref.entryValues.orEmpty().map { it.toString() },
                    default = default as? String,
                    value = pref.value,
                )

            is MultiSelectListPreference ->
                PreferenceDto.MultiSelectList(
                    key = key,
                    title = title,
                    summary = summary,
                    visible = visible,
                    enabled = enabled,
                    dialogTitle = pref.dialogTitle?.toString(),
                    dialogMessage = pref.dialogMessage?.toString(),
                    entries = pref.entries.orEmpty().map { it.toString() },
                    entryValues = pref.entryValues.orEmpty().map { it.toString() },
                    default = (default as? Set<String>)?.toList(),
                    value = pref.values?.toList(),
                )

            is TwoStatePreference ->
                if (pref is CheckBoxPreference) {
                    PreferenceDto.CheckBox(key, title, summary, visible, enabled, default as? Boolean ?: false, pref.isChecked)
                } else {
                    PreferenceDto.Switch(key, title, summary, visible, enabled, default as? Boolean ?: false, pref.isChecked)
                }

            else -> null
        }
    }

    /** Asks the change listener, then sets the value; the preference saves it to the source's SharedPreferences. */
    fun apply(
        pref: Preference,
        value: JsonElement,
    ): Boolean =
        when (pref) {
            is EditTextPreference -> string(pref, value).let { v -> pref.callChangeListener(v).also { if (it) pref.text = v } }
            is ListPreference -> string(pref, value).let { v -> pref.callChangeListener(v).also { if (it) pref.value = v } }
            is MultiSelectListPreference -> stringSet(pref, value).let { v -> pref.callChangeListener(v).also { if (it) pref.values = v } }
            is TwoStatePreference -> boolean(pref, value).let { v -> pref.callChangeListener(v).also { if (it) pref.isChecked = v } }
            else -> throw RpcException(ErrorCode.INVALID_PARAMS, "Preference '${pref.key}' cannot be set")
        }

    private fun string(
        pref: Preference,
        value: JsonElement,
    ): String = (value as? JsonPrimitive)?.contentOrNull ?: invalid(pref, "a string")

    private fun boolean(
        pref: Preference,
        value: JsonElement,
    ): Boolean = (value as? JsonPrimitive)?.booleanOrNull ?: invalid(pref, "a boolean")

    private fun stringSet(
        pref: Preference,
        value: JsonElement,
    ): Set<String> =
        (value as? JsonArray)
            ?.map { (it as? JsonPrimitive)?.contentOrNull ?: invalid(pref, "an array of strings") }
            ?.toSet()
            ?: invalid(pref, "an array of strings")

    private fun invalid(
        pref: Preference,
        expected: String,
    ): Nothing = throw RpcException(ErrorCode.INVALID_PARAMS, "Preference '${pref.key}' expects $expected")

    private companion object {
        /** androidx.preference has no getter for the default value. */
        val defaultValueField =
            runCatching { Preference::class.java.getDeclaredField("mDefaultValue").apply { isAccessible = true } }.getOrNull()

        fun defaultValue(pref: Preference): Any? = runCatching { defaultValueField?.get(pref) }.getOrNull()
    }
}
