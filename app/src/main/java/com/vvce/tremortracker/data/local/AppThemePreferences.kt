package com.vvce.tremortracker.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists user theme selection (Light Mode vs Dark Mode) per account.
 * Defaults strictly to Light Mode on logged-out screens and new accounts so OEM/previous account
 * dark mode never leaks or switches unexpectedly.
 */
class AppThemePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "tremor_theme_prefs",
        Context.MODE_PRIVATE
    )

    private var activeUserId: String = ""

    private val _isDarkMode = MutableStateFlow(false)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun bindUser(userId: String) {
        val normalized = userId.trim()
        if (normalized.isEmpty()) {
            unbindUser()
            return
        }
        activeUserId = normalized
        _isDarkMode.value = prefs.getBoolean("is_dark_mode_$normalized", false)
    }

    fun unbindUser() {
        activeUserId = ""
        _isDarkMode.value = false
    }

    fun setDarkMode(enabled: Boolean) {
        val userKey = activeUserId
        if (userKey.isNotEmpty()) {
            prefs.edit().putBoolean("is_dark_mode_$userKey", enabled).apply()
        }
        _isDarkMode.value = enabled
    }
}
