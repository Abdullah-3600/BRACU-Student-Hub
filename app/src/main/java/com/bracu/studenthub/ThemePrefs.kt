package com.bracu.studenthub

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Light / Dark / System choice, saved on the device. Dark is the default (matches the wireframe). */
object ThemePrefs {
    const val LIGHT = "light"
    const val DARK = "dark"
    const val SYSTEM = "system"

    private const val PREFS = "theme_prefs"
    private const val KEY = "mode"

    fun get(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, DARK) ?: DARK

    fun set(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode).apply()
        applyMode(mode)
    }

    fun apply(context: Context) = applyMode(get(context))

    private fun applyMode(mode: String) {
        AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_YES
            },
        )
    }
}
