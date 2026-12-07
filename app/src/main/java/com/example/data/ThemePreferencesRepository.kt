package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.DEFAULT_APEX_RED_ARGB
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.apexThemeDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "apex_theme_prefs"
)

class ThemePreferencesRepository(private val context: Context) {

  val accentColorArgb: Flow<Int> =
    context.apexThemeDataStore.data.map { prefs ->
      prefs[KEY_ACCENT_ARGB] ?: DEFAULT_APEX_RED_ARGB
    }

  suspend fun setAccentColor(argb: Int) {
    context.apexThemeDataStore.edit { prefs ->
      prefs[KEY_ACCENT_ARGB] = argb
    }
  }

  suspend fun resetToDefault() {
    setAccentColor(DEFAULT_APEX_RED_ARGB)
  }

  companion object {
    private val KEY_ACCENT_ARGB = intPreferencesKey("accent_color_argb")
  }
}
