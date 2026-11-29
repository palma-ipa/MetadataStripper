package app.metastripper.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val keepOrientation: Boolean = true,
    val autoSave: Boolean = true,
    val addSuffix: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
)

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit {
            putBoolean(KEY_ORIENTATION, updated.keepOrientation)
            putBoolean(KEY_AUTO_SAVE, updated.autoSave)
            putBoolean(KEY_SUFFIX, updated.addSuffix)
            putString(KEY_THEME, updated.themeMode.name)
            putBoolean(KEY_DYNAMIC, updated.dynamicColor)
        }
    }

    var mediaLocationAsked: Boolean
        get() = prefs.getBoolean(KEY_MEDIA_LOCATION_ASKED, false)
        set(value) = prefs.edit { putBoolean(KEY_MEDIA_LOCATION_ASKED, value) }

    private fun load(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            keepOrientation = prefs.getBoolean(KEY_ORIENTATION, defaults.keepOrientation),
            autoSave = prefs.getBoolean(KEY_AUTO_SAVE, defaults.autoSave),
            addSuffix = prefs.getBoolean(KEY_SUFFIX, defaults.addSuffix),
            themeMode = prefs.getString(KEY_THEME, null)
                ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                ?: defaults.themeMode,
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC, defaults.dynamicColor),
        )
    }

    private companion object {
        const val KEY_ORIENTATION = "keep_orientation"
        const val KEY_AUTO_SAVE = "auto_save"
        const val KEY_SUFFIX = "add_suffix"
        const val KEY_THEME = "theme_mode"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_MEDIA_LOCATION_ASKED = "media_location_asked"
    }
}
