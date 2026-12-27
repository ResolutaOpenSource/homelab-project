package com.rackpocket.app.core.store

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** Language tags offered in Settings; an empty tag follows the phone's language. */
enum class LanguageChoice(val tag: String) { SYSTEM(""), ENGLISH("en"), PORTUGUESE_BR("pt-BR") }

/** Small, non-secret app preferences. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(
        runCatching { ThemeChoice.valueOf(sp.getString(KEY_THEME, null) ?: "") }.getOrDefault(ThemeChoice.SYSTEM)
    )
    val theme: StateFlow<ThemeChoice> = _theme

    private val _language = MutableStateFlow(
        LanguageChoice.entries.firstOrNull { it.tag == sp.getString(KEY_LANG, "") } ?: LanguageChoice.SYSTEM
    )
    val language: StateFlow<LanguageChoice> = _language

    fun setTheme(choice: ThemeChoice) {
        sp.edit().putString(KEY_THEME, choice.name).apply()
        _theme.value = choice
    }

    fun setLanguage(choice: LanguageChoice) {
        sp.edit().putString(KEY_LANG, choice.tag).apply()
        _language.value = choice
        applyLanguage()
    }

    fun applyLanguage() {
        val tag = _language.value.tag
        val locales = if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        AppCompatDelegate.setApplicationLocales(locales)
    }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_LANG = "language"
    }
}
