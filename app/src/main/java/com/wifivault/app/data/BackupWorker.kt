package com.wifivault.app.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The background task that WorkManager runs on the schedule chosen in Settings. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val wrote = BackupManager.runBackupNow(applicationContext)
            if (wrote) Result.success() else Result.retry()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
