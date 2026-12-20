package com.trydent.pantry.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trydent.pantry.data.FileRepository
import com.trydent.pantry.data.PantrySettings
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Periodic (6 h, needs network) sync. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = FileRepository.get(applicationContext)
        repo.isLoaded.first { it }
        return if (repo.syncNow()) Result.success() else Result.retry()
    }
}

/** Daily backup to Documents/Pantry Backups (if the setting is on). */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!PantrySettings.autoBackupNow(applicationContext)) return Result.success()
        val repo = FileRepository.get(applicationContext)
        return if (repo.runAutoBackup()) Result.success() else Result.retry()
    }
}

object SyncScheduler {
    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.enqueueUniquePeriodicWork(
            "pantry-sync", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
        wm.enqueueUniquePeriodicWork(
            "pantry-backup", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).build(),
        )
    }
}
