package com.mgtravels.shared.domain

import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.core.HashUtils
import com.mgtravels.shared.model.BackupHistoryRecord
import com.mgtravels.shared.model.BackupQueueRecord
import com.mgtravels.shared.model.BookingRecord
import com.mgtravels.shared.model.LocalBackupStorage
import com.mgtravels.shared.remote.AppwriteClient
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class DualBackupResult(
    val localStatus: String,
    val localMessage: String,
    val localPath: String? = null,
    val cloudStatus: String,
    val cloudMessage: String,
    val uploadedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val pendingCount: Int = 0,
    val failedCount: Int = 0,
    val needsRetry: Boolean = false
)

interface DualBackupStore {
    suspend fun getQueueItem(id: String): BackupQueueRecord?
    suspend fun getPendingQueue(accountId: String): List<BackupQueueRecord>
    suspend fun upsertQueueItem(item: BackupQueueRecord)
    suspend fun resetRetryableErrors(accountId: String)
    suspend fun getCloudUploadedHash(periodKey: String): String
    suspend fun recordCloudUploadedHash(periodKey: String, sha256: String)
    suspend fun getLocalSavedHash(periodKey: String): String
    suspend fun recordLocalSavedHash(periodKey: String, sha256: String)
    suspend fun setLocalBackupStatus(status: String, message: String, timeMillis: Long? = null)
    suspend fun setCloudBackupStatus(status: String, message: String, timeMillis: Long? = null)
    suspend fun insertBackupHistory(entry: BackupHistoryRecord)
    suspend fun markReportUploaded(accountId: String, periodKey: String, remoteFileId: String)
}

class DualBackupCoordinator(
    private val stagingReportsDir: File,
    private val localBackupStorage: LocalBackupStorage,
    private val appwrite: AppwriteClient,
    private val store: DualBackupStore
) {
    fun buildAppwriteBackupPath(dateKey: String, suffix: String = ""): String {
        val (year, month) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
        val base = dateKey.replace("/", "-")
        val name = if (suffix.isBlank()) "$base.xlsx" else "${base}_$suffix.xlsx"
        return "${AppwriteClient.APPWRITE_EXCEL_ROOT}/$year/$month/$name"
    }

    suspend fun runDualBackupForDates(
        accountId: String,
        dateKeys: List<String>,
        allAccountBookings: List<BookingRecord>,
        autoLocalEnabled: Boolean,
        autoCloudEnabled: Boolean,
        appwriteEndpoint: String,
        appwriteProjectId: String,
        appwriteBucketId: String,
        sessionSecret: String,
        isOnline: Boolean,
        customRootDir: String = "",
        forceSave: Boolean = false,
        authMode: String = "APPWRITE"
    ): DualBackupResult {
        val uniqueDates = dateKeys.filter { it.isNotBlank() }.distinct()
            .ifEmpty { listOf(DateTimeUtils.todayDateString()) }

        var localSavedCount = 0
        var localUnchangedCount = 0
        var localFailMessage: String? = null
        var lastLocalPath: String? = null
        val now = System.currentTimeMillis()

        if (autoLocalEnabled || forceSave) {
            for (dateKey in uniqueDates) {
                val dateBookings = allAccountBookings.filter { !it.isDeleted && it.journeyDate == dateKey }
                val report = XlsxReportEngine.generateReportToDir(
                    reportsDir = stagingReportsDir,
                    periodType = "DAILY_BACKUP",
                    periodKey = dateKey,
                    bookings = dateBookings
                )
                val bytes = report.file.readBytes()
                val sha256 = HashUtils.sha256Hex(bytes)

                queueForCloudIfChanged(accountId, dateKey, report.file, sha256, dateBookings.size, forceSave)

                val prevLocalHash = store.getLocalSavedHash(dateKey)
                if (!forceSave && prevLocalHash.equals(sha256, ignoreCase = true)) {
                    localUnchangedCount++
                    continue
                }

                val writeRes = localBackupStorage.saveXlsxBackup(
                    dateKey = dateKey,
                    preferredFileName = "$dateKey.xlsx",
                    bytes = bytes,
                    customRootDir = customRootDir
                )
                writeRes.fold(
                    onSuccess = { saved ->
                        localSavedCount++
                        lastLocalPath = "${saved.relativeFolder}/${saved.savedFileName}"
                        store.recordLocalSavedHash(dateKey, sha256)
                        store.insertBackupHistory(
                            BackupHistoryRecord(
                                id = "LOC-${UUID.randomUUID().toString().take(8)}",
                                accountId = accountId,
                                fileName = "${saved.relativeFolder}/${saved.savedFileName}",
                                remoteFileId = "",
                                storageLocation = "LOCAL_DESKTOP",
                                backupType = "XLSX_LOCAL",
                                sha256Checksum = sha256,
                                sizeBytes = saved.sizeBytes,
                                recordCount = dateBookings.size,
                                status = "SAVED_LOCAL",
                                createdAt = System.currentTimeMillis()
                            )
                        )
                    },
                    onFailure = { err ->
                        localFailMessage = err.message ?: "Local backup write failed"
                    }
                )
            }
        } else {
            for (dateKey in uniqueDates) {
                val dateBookings = allAccountBookings.filter { !it.isDeleted && it.journeyDate == dateKey }
                val report = XlsxReportEngine.generateReportToDir(
                    reportsDir = stagingReportsDir,
                    periodType = "DAILY_BACKUP",
                    periodKey = dateKey,
                    bookings = dateBookings
                )
                val sha256 = HashUtils.sha256Hex(report.file.readBytes())
                queueForCloudIfChanged(accountId, dateKey, report.file, sha256, dateBookings.size, forceSave)
            }
        }

        val errMsg = localFailMessage
        val (localStatus, localMessage) = when {
            errMsg != null -> {
                store.setLocalBackupStatus("FAILED", errMsg)
                "FAILED" to errMsg
            }
            !autoLocalEnabled && !forceSave -> {
                "IDLE" to "Local desktop backup paused"
            }
            localSavedCount > 0 -> {
                val msg = "Saved $localSavedCount Excel file(s) to ${lastLocalPath ?: "Documents/MG TRAVELS/Backups/"}"
                store.setLocalBackupStatus("SUCCESSFUL", msg, now)
                "SUCCESSFUL" to msg
            }
            else -> {
                val msg = "Local Excel backups verified ($localUnchangedCount up to date)"
                store.setLocalBackupStatus("SUCCESSFUL", msg, now)
                "SUCCESSFUL" to msg
            }
        }

        if (!autoCloudEnabled && !forceSave) {
            val pending = store.getPendingQueue(accountId).size
            val msg = if (pending > 0) "Cloud auto-backup paused ($pending pending)" else "Cloud auto-backup paused"
            store.setCloudBackupStatus("PENDING", msg)
            return DualBackupResult(
                localStatus = localStatus,
                localMessage = localMessage,
                localPath = lastLocalPath,
                cloudStatus = "PENDING",
                cloudMessage = msg,
                pendingCount = pending
            )
        }

        val cloudResult = processPendingCloudQueue(
            accountId = accountId,
            appwriteEndpoint = appwriteEndpoint,
            appwriteProjectId = appwriteProjectId,
            appwriteBucketId = appwriteBucketId,
            sessionSecret = sessionSecret,
            isOnline = isOnline,
            authMode = authMode
        )

        return cloudResult.copy(
            localStatus = localStatus,
            localMessage = localMessage,
            localPath = lastLocalPath
        )
    }

    suspend fun queueForCloudIfChanged(
        accountId: String,
        dateKey: String,
        localFile: File,
        sha256: String,
        bookingCount: Int,
        forceQueue: Boolean = false
    ): BackupQueueRecord? {
        val queueId = "XLSX_${accountId}_$dateKey"
        val existingQueue = store.getQueueItem(queueId)
        val lastCloudHash = store.getCloudUploadedHash(dateKey)

        if (!forceQueue &&
            lastCloudHash.equals(sha256, ignoreCase = true) &&
            (existingQueue == null || existingQueue.status == "UPLOADED")
        ) {
            return null
        }

        val remotePath = buildAppwriteBackupPath(dateKey)
        val item = BackupQueueRecord(
            id = queueId,
            accountId = accountId,
            periodKey = dateKey,
            remoteFileName = remotePath,
            displayFileName = "$dateKey.xlsx",
            localFilePath = localFile.absolutePath,
            sha256Checksum = sha256,
            bookingCount = bookingCount,
            status = "PENDING",
            remoteFileId = existingQueue?.remoteFileId.orEmpty(),
            retryCount = existingQueue?.retryCount ?: 0,
            lastError = "",
            updatedAt = System.currentTimeMillis()
        )
        store.upsertQueueItem(item)
        return item
    }

    suspend fun processPendingCloudQueue(
        accountId: String,
        appwriteEndpoint: String,
        appwriteProjectId: String,
        appwriteBucketId: String,
        sessionSecret: String,
        isOnline: Boolean,
        authMode: String = "APPWRITE"
    ): DualBackupResult {
        val pending = store.getPendingQueue(accountId)
        if (pending.isEmpty()) {
            val msg = "Appwrite Cloud Storage is up to date"
            store.setCloudBackupStatus("SUCCESSFUL", msg)
            return DualBackupResult(
                localStatus = "SUCCESSFUL",
                localMessage = "",
                cloudStatus = "SUCCESSFUL",
                cloudMessage = msg
            )
        }

        if (appwriteProjectId.isBlank()) {
            val msg = "${pending.size} Excel backup(s) pending Appwrite Project ID configuration."
            store.setCloudBackupStatus("PENDING", msg)
            return DualBackupResult(
                localStatus = "SUCCESSFUL",
                localMessage = "",
                cloudStatus = "PENDING",
                cloudMessage = msg,
                pendingCount = pending.size
            )
        }

        if (authMode != "APPWRITE" || sessionSecret.isBlank() || sessionSecret.startsWith("SES-")) {
            val msg = "Appwrite Cloud authentication required (${pending.size} queued). Sign out and sign in with your Appwrite account to upload."
            store.setCloudBackupStatus("FAILED", msg)
            return DualBackupResult(
                localStatus = "SUCCESSFUL",
                localMessage = "",
                cloudStatus = "FAILED",
                cloudMessage = msg,
                pendingCount = pending.size,
                failedCount = pending.size,
                needsRetry = false
            )
        }

        if (!isOnline) {
            val msg = "Offline — ${pending.size} Excel backup(s) queued; will upload automatically when internet returns."
            store.setCloudBackupStatus("PENDING", msg)
            return DualBackupResult(
                localStatus = "SUCCESSFUL",
                localMessage = "",
                cloudStatus = "PENDING",
                cloudMessage = msg,
                pendingCount = pending.size,
                needsRetry = true
            )
        }

        var uploaded = 0
        var skipped = 0
        var failed = 0
        var lastError = ""

        for (item in pending) {
            val f = File(item.localFilePath)
            if (!f.exists() || f.length() <= 0L) {
                failed++
                lastError = "Staged Excel file missing for ${item.displayFileName}"
                store.upsertQueueItem(
                    item.copy(
                        status = "FAILED_RETRY",
                        retryCount = item.retryCount + 1,
                        lastError = lastError,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                continue
            }

            val bytes = f.readBytes()
            val sha256 = HashUtils.sha256Hex(bytes)
            val prevHash = store.getCloudUploadedHash(item.periodKey)
            if (prevHash.equals(sha256, ignoreCase = true) && item.status != "FAILED_RETRY") {
                skipped++
                store.upsertQueueItem(
                    item.copy(status = "UPLOADED", sha256Checksum = sha256, lastError = "", updatedAt = System.currentTimeMillis())
                )
                continue
            }

            store.upsertQueueItem(item.copy(status = "UPLOADING", updatedAt = System.currentTimeMillis()))

            val uploadFileName = if (item.remoteFileId.isNotBlank() || item.retryCount > 0) {
                val stamp = SimpleDateFormat("HHmmss", Locale.ENGLISH).format(Date(System.currentTimeMillis()))
                buildAppwriteBackupPath(item.periodKey, stamp)
            } else {
                item.remoteFileName
            }

            val uploadRes = appwrite.uploadStorageFile(
                endpoint = appwriteEndpoint,
                projectId = appwriteProjectId,
                bucketId = appwriteBucketId.ifBlank { AppwriteClient.DEFAULT_BUCKET_ID },
                fileId = "unique()",
                fileName = uploadFileName,
                bytes = bytes,
                accountId = accountId,
                sessionSecret = sessionSecret,
                mimeType = AppwriteClient.XLSX_MIME
            )

            uploadRes.fold(
                onSuccess = { remoteFile ->
                    if (remoteFile.id.isBlank()) {
                        failed++
                        lastError = "Appwrite Storage did not confirm a file ID."
                        store.upsertQueueItem(
                            item.copy(
                                status = "FAILED_RETRY",
                                retryCount = item.retryCount + 1,
                                lastError = lastError,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    } else {
                        val now = System.currentTimeMillis()
                        uploaded++
                        store.recordCloudUploadedHash(item.periodKey, sha256)
                        store.upsertQueueItem(
                            item.copy(
                                remoteFileName = uploadFileName,
                                sha256Checksum = sha256,
                                status = "UPLOADED",
                                remoteFileId = remoteFile.id,
                                lastError = "",
                                updatedAt = now
                            )
                        )
                        store.markReportUploaded(accountId, item.periodKey, remoteFile.id)
                        store.insertBackupHistory(
                            BackupHistoryRecord(
                                id = "AW-${UUID.randomUUID().toString().take(8)}",
                                accountId = accountId,
                                fileName = uploadFileName,
                                remoteFileId = remoteFile.id,
                                storageLocation = "APPWRITE_STORAGE",
                                backupType = "XLSX_BACKUP",
                                sha256Checksum = sha256,
                                sizeBytes = bytes.size.toLong(),
                                recordCount = item.bookingCount,
                                status = "UPLOADED",
                                createdAt = now
                            )
                        )
                    }
                },
                onFailure = { err ->
                    failed++
                    lastError = err.message ?: "Appwrite Storage upload failed"
                    store.upsertQueueItem(
                        item.copy(
                            status = "FAILED_RETRY",
                            retryCount = item.retryCount + 1,
                            lastError = lastError,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            )
        }

        val remaining = store.getPendingQueue(accountId).size
        val now = System.currentTimeMillis()
        val (cloudStatus, cloudMsg) = when {
            failed > 0 -> {
                val msg = lastError.ifBlank { "$failed cloud upload(s) failed; queued for automatic retry." }
                store.setCloudBackupStatus("FAILED", msg)
                "FAILED" to msg
            }
            remaining > 0 -> {
                val msg = "$remaining cloud upload(s) pending."
                store.setCloudBackupStatus("PENDING", msg)
                "PENDING" to msg
            }
            uploaded > 0 -> {
                val msg = "Uploaded $uploaded Excel backup(s) to Appwrite Storage (${AppwriteClient.APPWRITE_EXCEL_ROOT}/)"
                store.setCloudBackupStatus("SUCCESSFUL", msg, now)
                "SUCCESSFUL" to msg
            }
            else -> {
                val msg = "Appwrite Cloud backups up to date ($skipped unchanged)"
                store.setCloudBackupStatus("SUCCESSFUL", msg, now)
                "SUCCESSFUL" to msg
            }
        }

        return DualBackupResult(
            localStatus = "SUCCESSFUL",
            localMessage = "",
            cloudStatus = cloudStatus,
            cloudMessage = cloudMsg,
            uploadedCount = uploaded,
            skippedDuplicateCount = skipped,
            pendingCount = remaining,
            failedCount = failed,
            needsRetry = failed > 0 || remaining > 0
        )
    }
}
