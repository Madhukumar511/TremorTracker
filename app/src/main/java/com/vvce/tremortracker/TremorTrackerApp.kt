package com.vvce.tremortracker

import android.app.Application
import com.vvce.tremortracker.data.auth.AuthRepository
import com.vvce.tremortracker.data.local.AiPrivacyPreferences
import com.vvce.tremortracker.data.local.AppDatabase
import com.vvce.tremortracker.data.local.AppThemePreferences
import com.vvce.tremortracker.data.local.BackgroundMonitorPreferences
import com.vvce.tremortracker.data.local.PendingCloudSyncPreferences

/**
 * Android Application entry point.
 * Initializes core singletons and database cleanly.
 */
class TremorTrackerApp : Application() {

    val database: AppDatabase by lazy {
        AppDatabase.getInstance(this)
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository()
    }

    val aiPrivacyPreferences: AiPrivacyPreferences by lazy {
        AiPrivacyPreferences(this)
    }

    val themePreferences: AppThemePreferences by lazy {
        AppThemePreferences(this)
    }

    val pendingCloudSyncPreferences: PendingCloudSyncPreferences by lazy {
        PendingCloudSyncPreferences(this)
    }

    val backgroundMonitorPreferences: BackgroundMonitorPreferences by lazy {
        BackgroundMonitorPreferences(this)
    }

    override fun onCreate() {
        super.onCreate()
    }
}
