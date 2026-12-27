package com.homelab.app.util

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate

/**
 * Resolves a string resource in the language chosen inside the app.
 * Needed outside composables (view models, helpers): the application context
 * does not follow the per-app language on Android versions before 13.
 */
fun Context.localizedString(@StringRes id: Int): String {
    val locale = AppCompatDelegate.getApplicationLocales().get(0) ?: return getString(id)
    val config = Configuration(resources.configuration)
    config.setLocale(locale)
    return createConfigurationContext(config).getString(id)
}
