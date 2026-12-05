package com.bracu.studenthub.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Keeps the JWT and basic profile info on the device, encrypted when the keystore allows it. */
class TokenStore(context: Context) {

    private val prefs: SharedPreferences = try {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "auth_prefs",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        // Some devices have a broken keystore; fall back so the app still works.
        context.getSharedPreferences("auth_prefs_fallback", Context.MODE_PRIVATE)
    }

    val token: String? get() = prefs.getString(KEY_TOKEN, null)
    val name: String get() = prefs.getString(KEY_NAME, "") ?: ""
    val email: String get() = prefs.getString(KEY_EMAIL, "") ?: ""
    val role: String get() = prefs.getString(KEY_ROLE, "student") ?: "student"
    val isLoggedIn: Boolean get() = !token.isNullOrEmpty()

    fun save(auth: AuthResponse) {
        prefs.edit()
            .putString(KEY_TOKEN, auth.token)
            .putString(KEY_NAME, auth.user.name)
            .putString(KEY_EMAIL, auth.user.email)
            .putString(KEY_ROLE, auth.user.role)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_NAME = "name"
        const val KEY_EMAIL = "email"
        const val KEY_ROLE = "role"
    }
}
