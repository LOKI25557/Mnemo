package com.mnemo.app.background.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mnemo.app.MnemoApplication

/**
 * WorkManager CoroutineWorker driving periodic and manual Cloudflare encrypted archiving
 * plus retention-based local payload pruning. Runs cleanly as a no-op in Offline builds.
 */
class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MnemoApplication ?: return Result.retry()
        if (!app.container.cloudArchiveBridge.isAvailableInBuild()) {
            return Result.success()
        }
        val prefs = app.container.appPreferencesManager.state.value
        if (!prefs.isCloudArchivingEnabled) {
            return Result.success()
        }

        return try {
            val outcome = app.container.cloudArchiveBridge.syncAndApplyRetention()
            if (outcome.failedCount > 0 && outcome.uploadedCount == 0 && runAttemptCount < 3) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (_: SecurityException) {
            Result.failure()
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
