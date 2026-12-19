package com.vvce.tremortracker.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Per-account preferences and live status for the battery-saving background tremor monitor
 * (2-minute scan every 10 minutes, notifying only the currently signed-in account owner).
 */
class BackgroundMonitorPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "tremor_bg_monitor_prefs",
        Context.MODE_PRIVATE
    )

    private var activeUserId: String = ""
    private var activeUserLabel: String = ""

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _statusText = MutableStateFlow(DEFAULT_OFF_STATUS)
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    fun bindUser(userId: String, userLabel: String?) {
        val normalized = userId.trim()
        if (normalized.isEmpty()) {
            unbindUser()
            return
        }
        activeUserId = normalized
        activeUserLabel = userLabel?.trim().orEmpty()
        val enabled = prefs.getBoolean("enabled_$normalized", false)
        _isEnabled.value = enabled
        _statusText.value = if (enabled) "Starting background monitor…" else DEFAULT_OFF_STATUS
    }

    fun unbindUser() {
        activeUserId = ""
        activeUserLabel = ""
        _isEnabled.value = false
        _statusText.value = DEFAULT_OFF_STATUS
    }

    fun setEnabled(enabled: Boolean) {
        val userKey = activeUserId
        if (userKey.isNotEmpty()) {
            prefs.edit()
                .putBoolean("enabled_$userKey", enabled)
                .putString("last_bound_owner_id", if (enabled) userKey else "")
                .putString("last_bound_owner_label", if (enabled) activeUserLabel else "")
                .apply()
        }
        _isEnabled.value = enabled
        _statusText.value = if (enabled) "Scanning soon (2 min check)…" else DEFAULT_OFF_STATUS
    }

    fun updateRuntimeStatus(status: String) {
        _statusText.value = status
    }

    fun getBoundOwnerUserId(): String =
        activeUserId.ifBlank { prefs.getString("last_bound_owner_id", "").orEmpty() }

    fun getBoundOwnerLabel(): String =
        activeUserLabel.ifBlank { prefs.getString("last_bound_owner_label", "").orEmpty() }

    companion object {
        const val DEFAULT_OFF_STATUS = "Off • Scans 2 min every 10 min"
    }
}
