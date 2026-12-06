package com.wavechord.app

import android.app.Application
import androidx.work.Configuration

/**
 * Application entry point implementing lazy WorkManager initialization so cold-start
 * does not eagerly spin up WorkManager SQLite until Downloads or background sync requires it.
 */
class WaveChordApplication : Application(), Configuration.Provider {

    val container: AppContainer by lazy { AppContainer(this) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.WARN)
            .build()

    override fun onCreate() {
        super.onCreate()
        container.onAppCreated()
    }
}
