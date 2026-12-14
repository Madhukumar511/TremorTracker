package com.vvce.tremortracker

import android.app.Application
import com.vvce.tremortracker.data.auth.AuthRepository
import com.vvce.tremortracker.data.local.AiPrivacyPreferences
import com.vvce.tremortracker.data.local.AppDatabase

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

    override fun onCreate() {
        super.onCreate()
    }
}
