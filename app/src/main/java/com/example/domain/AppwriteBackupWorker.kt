package com.example.domain

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import com.example.core.SecurePreferences
import com.example.data.local.MgTravelsDatabase
import com.example.data.remote.AppwriteClient
import com.example.data.remote.OsmMapsService
import com.example.data.repository.MgTravelsRepository
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * WorkManager background worker that automatically retries failed/pending:
 * 1. Offline Appwrite Cloud Database operations (pending_sync_ops)
 * 2. Appwrite Storage Excel backups (cloud_backup_queue)
 * using NetworkType.CONNECTED constraint and exponential backoff.
 */
class AppwriteBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SecurePreferences(applicationContext)
        val state = prefs.stateFlow.first()
        if (!state.isLoggedIn || state.accountId.isBlank()) return Result.success()

        if (!isOnline(applicationContext)) {
            val pendingCount = MgTravelsDatabase.getInstance(applicationContext)
                .backupQueueDao().getPendingOnce(state.accountId).size
            if (pendingCount > 0) {
                prefs.setCloudBackupStatus(
                    "PENDING",
                    "Offline — $pendingCount Excel backup(s) queued; waiting for internet."
                )
            }
            return Result.retry()
        }

        val db = MgTravelsDatabase.getInstance(applicationContext)
        val repo = MgTravelsRepository(
            context = applicationContext,
            db = db,
            prefs = prefs,
            appwrite = AppwriteClient(),
            osm = OsmMapsService()
        )

        // 1. Flush Appwrite Cloud Database sync queue
        if (state.appwriteProjectId.isNotBlank()) {
            repo.syncAll()
        }

        // 2. Flush Appwrite Cloud Storage Excel backup queue
        val pendingBackups = db.backupQueueDao().getPendingOnce(state.accountId)
        if (pendingBackups.isEmpty()) return Result.success()

        val token = prefs.getDecryptedSessionToken()
        val coordinator = DualBackupCoordinator(
            stagingReportsDir = File(applicationContext.filesDir, "reports"),
            localBackupStorage = AndroidLocalBackupStorage(applicationContext),
            appwrite = AppwriteClient(),
            store = RoomDualBackupStore(db, prefs)
        )
        db.backupQueueDao().resetRetryableErrors(state.accountId)
        val result = coordinator.processPendingCloudQueue(
            accountId = state.accountId,
            appwriteEndpoint = state.appwriteEndpoint,
            appwriteProjectId = state.appwriteProjectId,
            appwriteBucketId = state.appwriteBucketId,
            sessionSecret = token,
            isOnline = true,
            authMode = state.authMode
        )

        return if (result.needsRetry) Result.retry() else Result.success()
    }

    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        const val WORK_NAME = "mg_travels_appwrite_cloud_sync_backup"

        fun buildOneTimeRequest(): OneTimeWorkRequest {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            return OneTimeWorkRequestBuilder<AppwriteBackupWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                .build()
        }

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                buildOneTimeRequest()
            )
        }
    }
}
