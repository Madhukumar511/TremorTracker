package com.vvce.tremortracker.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists whether the signed-in user has completed the first-time Tremor AI
 * data-sharing prompt and whether sharing tremor history with Tremor AI is enabled.
 */
class AiPrivacyPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "tremor_ai_privacy_prefs",
        Context.MODE_PRIVATE
    )

    private var activeUserId: String = ""

    private val _hasAnsweredConsent = MutableStateFlow(true)
    val hasAnsweredConsent: StateFlow<Boolean> = _hasAnsweredConsent.asStateFlow()

    private val _shareHistoryEnabled = MutableStateFlow(false)
    val shareHistoryEnabled: StateFlow<Boolean> = _shareHistoryEnabled.asStateFlow()

    fun bindUser(userId: String) {
        val normalized = userId.ifBlank { "default" }
        activeUserId = normalized
        _hasAnsweredConsent.value = prefs.getBoolean("answered_$normalized", false)
        _shareHistoryEnabled.value = prefs.getBoolean("share_$normalized", false)
    }

    fun setShareHistory(allow: Boolean) {
        val keySuffix = activeUserId.ifBlank { "default" }
        prefs.edit()
            .putBoolean("answered_$keySuffix", true)
            .putBoolean("share_$keySuffix", allow)
            .apply()
        _hasAnsweredConsent.value = true
        _shareHistoryEnabled.value = allow
    }
}
