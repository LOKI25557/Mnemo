package com.mnemo.app

import android.app.Application
import com.mnemo.app.background.workers.IndexSyncWorkerContract
import com.mnemo.app.di.AppContainer

/**
 * Application entry point for Mnemo.
 * Initializes the dependency injection container and schedules local background workers.
 */
class MnemoApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.startConnectivityModeSync()
        try {
            IndexSyncWorkerContract.schedulePeriodicSync(this)
            IndexSyncWorkerContract.scheduleReminderChecks(this)
        } catch (_: Exception) {}
    }
}
