package com.mnemo.app.background.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mnemo.app.MnemoApplication

/**
 * Real WorkManager CoroutineWorker that refreshes local connector indexes,
 * re-verifies SAF URI grants, updates semantic embeddings, and logs sync state.
 */
class IndexSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val app = applicationContext as? MnemoApplication ?: return Result.retry()
            app.container.memoryIngestionPipeline.runPeriodicSync()
            Result.success()
        } catch (_: SecurityException) {
            Result.failure()
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
