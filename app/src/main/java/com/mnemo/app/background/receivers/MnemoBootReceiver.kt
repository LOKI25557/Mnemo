package com.mnemo.app.background.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mnemo.app.background.workers.IndexSyncWorkerContract

/**
 * Restores local periodic index synchronization and reminder workers after system reboot
 * or app package replacement.
 */
class MnemoBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == BootReceiverContract.ACTION_RESTART_TASKS
        ) {
            IndexSyncWorkerContract.schedulePeriodicSync(context)
            IndexSyncWorkerContract.scheduleReminderChecks(context)
        }
    }
}
