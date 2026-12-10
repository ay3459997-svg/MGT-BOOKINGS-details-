package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.*
import com.example.data.remote.AppwriteClient
import com.example.data.remote.AppwriteStorageFile
import com.example.data.repository.SyncConflict
import com.example.data.repository.XlsxRestorePreview
import com.example.domain.LocalBackupFileItem
import com.example.ui.components.ConflictResolverModal
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.RoyalCobalt
import com.example.ui.theme.SoftAmberBg
import com.example.ui.theme.SoftEmeraldBg
import com.example.ui.theme.StatusCancelled
import com.example.ui.theme.StatusPending
import com.example.ui.theme.WhatsAppGreen
import com.example.ui.viewmodel.CloudBackupListState

@Composable
fun DualBackupScreen(
    prefs: AppPreferencesState,
    backupBusy: Boolean,
    cloudQueue: List<BackupQueueEntity>,
    cloudBackupListState: CloudBackupListState,
    localFiles: List<LocalBackupFileItem>,
    backupHistory: List<BackupHistoryEntity>,
    restorePreview: XlsxRestorePreview?,
    lang: AppLanguage,
    onSetBackupToggles: (Boolean, Boolean) -> Unit,
    onSelectSafFolder: (Uri) -> Unit,
    onBackupNow: () -> Unit,
    onRetryCloud: () -> Unit,
    onRefreshLists: () -> Unit,
    onDownloadAppwriteToPhone: (AppwriteStorageFile) -> Unit,
    onPreviewRestoreAppwrite: (AppwriteStorageFile) -> Unit,
    onPreviewRestoreLocal: (LocalBackupFileItem) -> Unit,
    onPreviewRestoreUri: (Uri, String) -> Unit,
    onDismissPreview: () -> Unit,
    onConfirmRestore: () -> Unit
) {
    val context = LocalContext.current

    val safFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onSelectSafFolder(uri)
    }

    val importXlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "imported_backup.xlsx"
            onPreviewRestoreUri(uri, displayName)
        }
    }

    val pendingQueueCount = remember(cloudQueue) { cloudQueue.count { it.status != "UPLOADED" } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Overview Actions Card
        item {
            ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.Backup, contentDescription = null, tint = RoyalCobalt, modifier = Modifier.size(30.dp))
                        Column(Modifier.weight(1f)) {
                            Text(bi(lang, "Dual Backup System", "दोहरा बैकअप सिस्टम"), style = MaterialTheme.typography.titleLarge)
                            Text(
                                bi(lang, "Independent Phone Storage & Appwrite Cloud Storage", "फ़ोन और Appwrite क्लाउड बैकअप स्वतंत्र रूप से काम करते हैं"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (backupBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onBackupNow,
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f).testTag("dual_backup_now_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(bi(lang, "Backup Now", "अभी बैकअप लें"))
                        }
                        OutlinedButton(
                            onClick = onRetryCloud,
                            enabled = !backupBusy && pendingQueueCount > 0,
                            modifier = Modifier.weight(1f).testTag("retry_cloud_backup_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (pendingQueueCount > 0) "Retry Cloud ($pendingQueueCount)" else "Retry Cloud")
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onRefreshLists,
                            modifier = Modifier.weight(1f).testTag("refresh_backups_button")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(bi(lang, "Refresh", "रीफ्रेश"))
                        }
                        OutlinedButton(
                            onClick = {
                                importXlsxLauncher.launch(
                                    arrayOf(
                                        AppwriteClient.XLSX_MIME,
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("import_xlsx_restore_button")
                        ) {
                            Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(bi(lang, "Import .xlsx", ".xlsx रीस्टोर"))
                        }
                    }
                }
            }
        }

        // A. Local Phone Backup Status Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = WhatsAppGreen)
                            Text(bi(lang, "Local Backup", "फ़ोन बैकअप"), style = MaterialTheme.typography.titleMedium)
                        }
                        StatusPill(prefs.localBackupStatus)
                    }
                    Text(
                        prefs.localBackupMessage.ifBlank { "Saves .xlsx files automatically to Documents/MG TRAVELS/Backups/<Year>/<Month>/ (never overwrites or auto-deletes)." },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (prefs.localBackupStatus == "FAILED") StatusCancelled else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Last Local Backup: ${DateTimeUtils.formatDateTime12(prefs.lastLocalBackupTimeMillis)}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        "Folder: Documents/MG TRAVELS/Backups/<Year>/<Month>/",
                        style = MaterialTheme.typography.labelSmall,
                        color = RoyalCobalt
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Auto Local Backup (Offline Supported)", "ऑटो फ़ोन बैकअप (ऑफ़लाइन)"), style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = prefs.autoLocalBackup,
                            onCheckedChange = { onSetBackupToggles(it, prefs.autoCloudBackup) }
                        )
                    }
                    OutlinedButton(
                        onClick = { safFolderLauncher.launch(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (prefs.safBackupTreeUri.isBlank()) "Choose Additional SAF Folder (Optional)"
                            else "Change Custom SAF Folder"
                        )
                    }
                }
            }
        }

        // B. Appwrite Cloud Storage Backup Status Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = RoyalCobalt)
                            Text(bi(lang, "Cloud Backup (Appwrite)", "क्लाउड बैकअप (Appwrite)"), style = MaterialTheme.typography.titleMedium)
                        }
                        StatusPill(prefs.cloudBackupStatus)
                    }
                    Surface(
                        color = when (prefs.cloudBackupStatus) {
                            "FAILED" -> StatusCancelled.copy(alpha = 0.08f)
                            "PENDING" -> SoftAmberBg
                            "SUCCESSFUL" -> SoftEmeraldBg
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            prefs.cloudBackupMessage.ifBlank {
                                if (prefs.appwriteProjectId.isBlank()) "Configure Appwrite Project ID & Storage Bucket to enable cloud Excel backups."
                                else "Automatically uploads daily .xlsx backups to Appwrite Storage with retry."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when (prefs.cloudBackupStatus) {
                                "FAILED" -> StatusCancelled
                                "PENDING" -> StatusPending
                                "SUCCESSFUL" -> WhatsAppGreen
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Text(
                        "Last Cloud Backup: ${DateTimeUtils.formatDateTime12(prefs.lastCloudBackupTimeMillis)}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        "Path: ${AppwriteClient.APPWRITE_EXCEL_ROOT}/<Year>/<Month>/<dd-MM-yyyy>.xlsx • Bucket: ${prefs.appwriteBucketId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = RoyalCobalt
                    )
                    Text(
                        text = when {
                            prefs.appwriteProjectId.isBlank() -> "Appwrite Project ID: Not configured"
                            prefs.authMode != "APPWRITE" -> "Session: Offline Vault (Sign out & sign in with Appwrite Cloud for uploads/listing)"
                            else -> "Session: Authenticated Appwrite User (${prefs.email.ifBlank { prefs.accountId }})"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (prefs.appwriteProjectId.isNotBlank() && prefs.authMode != "APPWRITE") StatusCancelled else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Auto Appwrite Cloud Backup", "ऑटो Appwrite क्लाउड बैकअप"), style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = prefs.autoCloudBackup,
                            onCheckedChange = { onSetBackupToggles(prefs.autoLocalBackup, it) }
                        )
                    }
                }
            }
        }

        // Queued Cloud Uploads
        if (cloudQueue.isNotEmpty()) {
            item { Text("Cloud Upload Queue (${AppwriteClient.APPWRITE_EXCEL_ROOT}/)", style = MaterialTheme.typography.titleMedium) }
            items(cloudQueue, key = { it.id }) { q ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(q.remoteFileName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "${q.bookingCount} booking(s) • Attempts: ${q.retryCount}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            StatusPill(q.status)
                        }
                        if (q.lastError.isNotBlank()) {
                            Text(q.lastError, color = StatusCancelled, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Appwrite Cloud Storage Files
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    bi(lang, "Appwrite Cloud Storage Excel Backups", "Appwrite क्लाउड Excel बैकअप"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onRefreshLists,
                    modifier = Modifier.testTag("cloud_backups_inline_refresh_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(bi(lang, "Refresh", "रीफ्रेश"))
                }
            }
        }
        when (cloudBackupListState) {
            CloudBackupListState.Idle, CloudBackupListState.Loading -> {
                item(key = "cloud_loading_card") {
                    ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Column(Modifier.weight(1f)) {
                                val activeBucket = prefs.appwriteBucketId.trim().ifBlank { AppwriteClient.DEFAULT_BUCKET_ID }
                                Text(
                                    bi(lang, "Loading Cloud Excel Backups…", "क्लाउड Excel बैकअप लोड हो रहे हैं…"),
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    "Bucket: $activeBucket",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            is CloudBackupListState.Error -> {
                item(key = "cloud_error_card") {
                    val activeBucket = prefs.appwriteBucketId.trim().ifBlank { AppwriteClient.DEFAULT_BUCKET_ID }
                    Surface(
                        color = StatusCancelled.copy(alpha = 0.09f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("cloud_backups_error_card")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = StatusCancelled)
                                Text(
                                    bi(lang, "Appwrite Storage Listing Failed", "Appwrite स्टोरेज सूची विफल रही"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusCancelled
                                )
                            }
                            Text(
                                text = cloudBackupListState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusCancelled
                            )
                            Text(
                                text = "Endpoint: ${prefs.appwriteEndpoint} • Bucket: $activeBucket",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onRefreshLists,
                                modifier = Modifier.testTag("cloud_backups_retry_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(bi(lang, "Retry", "पुनः प्रयास करें"))
                            }
                        }
                    }
                }

                if (cloudBackupListState.cachedFiles.isNotEmpty()) {
                    item(key = "cloud_cached_note") {
                        Text(
                            "Showing ${cloudBackupListState.cachedFiles.size} previously loaded cloud file(s):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val groupedCached = cloudBackupListState.cachedFiles.groupBy { AppwriteClient.yearMonthFolderLabel(it) }
                    groupedCached.forEach { (folderLabel, folderFiles) ->
                        item(key = "cached_folder_$folderLabel") {
                            CloudFolderHeader(folderLabel = folderLabel, fileCount = folderFiles.size)
                        }
                        items(folderFiles, key = { "cached_${it.id}" }) { file ->
                            CloudExcelFileCard(
                                file = file,
                                onDownloadAppwriteToPhone = onDownloadAppwriteToPhone,
                                onPreviewRestoreAppwrite = onPreviewRestoreAppwrite
                            )
                        }
                    }
                }
            }

            is CloudBackupListState.Success -> {
                val files = cloudBackupListState.files
                if (files.isEmpty()) {
                    item(key = "cloud_empty_card") {
                        val activeBucket = prefs.appwriteBucketId.trim().ifBlank { AppwriteClient.DEFAULT_BUCKET_ID }
                        EmptyStateCard(
                            icon = Icons.Default.CloudQueue,
                            title = bi(lang, "No Cloud Excel Files Listed", "कोई क्लाउड Excel फ़ाइल नहीं मिली"),
                            subtitle = bi(
                                lang,
                                "Bucket '$activeBucket' has no .xlsx backups visible for this account yet. Tap Backup Now or Refresh.",
                                "बकेट '$activeBucket' में अभी कोई .xlsx फ़ाइल नहीं मिली। Backup Now या Refresh दबाएं।"
                            )
                        )
                    }
                } else {
                    val groupedFiles = files.groupBy { AppwriteClient.yearMonthFolderLabel(it) }
                    groupedFiles.forEach { (folderLabel, folderFiles) ->
                        item(key = "folder_$folderLabel") {
                            CloudFolderHeader(folderLabel = folderLabel, fileCount = folderFiles.size)
                        }
                        items(folderFiles, key = { "cloud_${it.id}" }) { file ->
                            CloudExcelFileCard(
                                file = file,
                                onDownloadAppwriteToPhone = onDownloadAppwriteToPhone,
                                onPreviewRestoreAppwrite = onPreviewRestoreAppwrite
                            )
                        }
                    }
                }
            }
        }

        // Local Phone Backups
        item {
            Text(bi(lang, "Local Phone Backups (Documents/MG TRAVELS/Backups/)", "फ़ोन में सहेजे गए बैकअप"), style = MaterialTheme.typography.titleMedium)
        }
        if (localFiles.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Folder,
                    title = bi(lang, "No Local Phone Backups Yet", "अभी कोई फ़ोन बैकअप नहीं"),
                    subtitle = bi(lang, "Save any booking or tap Backup Now to create non-overwriting .xlsx backups on your phone.", "बुकिंग सहेजें या Backup Now पर टैप करें।")
                )
            }
        } else {
            items(localFiles, key = { it.id }) { item ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.fileName, fontWeight = FontWeight.SemiBold)
                            Text("${item.folderPath} • ${(item.sizeBytes / 1024).coerceAtLeast(1)} KB", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(onClick = { onPreviewRestoreLocal(item) }) {
                            Text("Restore")
                        }
                    }
                }
            }
        }

        if (backupHistory.isNotEmpty()) {
            item { Text(bi(lang, "Backup & Restore Audit Log", "बैकअप इतिहास"), style = MaterialTheme.typography.titleMedium) }
            items(backupHistory.take(25), key = { it.id }) { b ->
                ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.fileName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            Text("${b.storageLocation} • ${b.recordCount} record(s) • ${DateTimeUtils.formatDateTime12(b.createdAt)}", style = MaterialTheme.typography.labelSmall)
                        }
                        StatusPill(b.status)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    restorePreview?.let { prev ->
        AlertDialog(
            onDismissRequest = onDismissPreview,
            icon = { Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = WhatsAppGreen) },
            title = { Text("Excel Backup Verified • Restore?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = SoftEmeraldBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Parsed ${prev.bookings.size} booking record(s) from ${prev.sourceLabel}",
                            color = WhatsAppGreen,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text("File: ${prev.fileName}", style = MaterialTheme.typography.bodySmall)
                    Text("Total Booking Value: ${DateTimeUtils.formatInr(prev.totalRevenue)}", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Matching booking codes will be updated and new bookings added without deleting unrelated local records, then queued for Appwrite sync.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = onConfirmRestore) { Text("Confirm Restore") }
            },
            dismissButton = {
                TextButton(onClick = onDismissPreview) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun SyncStatusScreen(
    prefs: AppPreferencesState,
    syncState: String,
    pendingOps: List<PendingSyncOpEntity>,
    syncHistory: List<SyncHistoryEntity>,
    conflicts: List<SyncConflict>,
    lang: AppLanguage,
    onSyncNow: () -> Unit,
    onResolveConflict: (SyncConflict, Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Appwrite Multi-Device Sync", "Appwrite मल्टी-डिवाइस सिंक"), style = MaterialTheme.typography.titleLarge)
                        StatusPill(if (syncState.startsWith("Synced")) "SUCCESS" else "PENDING")
                    }
                    Text("Status: $syncState", style = MaterialTheme.typography.bodyMedium)
                    Text("Last Successful Sync: ${DateTimeUtils.formatDateTime12(prefs.lastSyncTimeMillis)}", style = MaterialTheme.typography.bodySmall)
                    Text("Queued Offline Operations (SQLite): ${pendingOps.size}", style = MaterialTheme.typography.bodySmall)
                    Text("Device ID: ${prefs.deviceId} • Mode: ${prefs.authMode}", style = MaterialTheme.typography.labelSmall)
                    Button(onClick = onSyncNow, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Sync, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(bi(lang, "Synchronize Now", "अभी सिंक करें"))
                    }
                }
            }
        }

        if (conflicts.isNotEmpty()) {
            item { Text("Pending Conflicts (${conflicts.size})", style = MaterialTheme.typography.titleMedium, color = StatusCancelled) }
            items(conflicts, key = { it.id }) { conf ->
                ConflictResolverModal(
                    conflict = conf,
                    onKeepLocal = { onResolveConflict(conf, false) },
                    onKeepServer = { onResolveConflict(conf, true) }
                )
            }
        }

        item { Text(bi(lang, "Synchronization History", "सिंक इतिहास"), style = MaterialTheme.typography.titleMedium) }
        items(syncHistory, key = { it.id }) { item ->
            ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.message, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(DateTimeUtils.formatDateTime12(item.syncedAt), style = MaterialTheme.typography.labelSmall)
                    }
                    StatusPill(item.status)
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
fun SettingsScreen(
    prefs: AppPreferencesState,
    sessions: List<AuthSessionEntity>,
    lang: AppLanguage,
    onSetTheme: (String) -> Unit,
    onSetLanguage: (String) -> Unit,
    onSaveAppwrite: (String, String, String, String) -> Unit,
    onSaveMapProviders: (String, String) -> Unit,
    onSetDailyNotifs: (Boolean) -> Unit,
    onRefreshSessions: () -> Unit,
    onRevokeSession: (String) -> Unit,
    onRevokeAllSessions: () -> Unit,
    onLogout: () -> Unit
) {
    var showAppwriteDialog by remember { mutableStateOf(false) }
    var nominatimUrl by remember(prefs.nominatimBaseUrl) { mutableStateOf(prefs.nominatimBaseUrl) }
    var osrmUrl by remember(prefs.osrmBaseUrl) { mutableStateOf(prefs.osrmBaseUrl) }

    LaunchedEffect(Unit) { onRefreshSessions() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(bi(lang, "Settings & Security", "सेटिंग्स और सुरक्षा"), style = MaterialTheme.typography.headlineSmall)
        }

        // Theme & Language
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(bi(lang, "Appearance & Language", "थीम और भाषा"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SYSTEM", "LIGHT", "DARK").forEach { m ->
                            FilterChip(selected = prefs.themeMode == m, onClick = { onSetTheme(m) }, label = { Text(m) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = prefs.languageCode == "en", onClick = { onSetLanguage("en") }, label = { Text("English") })
                        FilterChip(selected = prefs.languageCode == "hi", onClick = { onSetLanguage("hi") }, label = { Text("हिन्दी (Hindi)") })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Daily Summary Notifications", "दैनिक सारांश सूचनाएं"))
                        Switch(checked = prefs.dailySummaryNotifications, onCheckedChange = onSetDailyNotifs)
                    }
                }
            }
        }

        // Appwrite Cloud Backend Config
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Appwrite Cloud Configuration", style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                    Text("Endpoint: ${prefs.appwriteEndpoint}", style = MaterialTheme.typography.bodySmall)
                    Text("Project ID: ${prefs.appwriteProjectId.ifBlank { "Not Configured (Offline Vault)" }}", style = MaterialTheme.typography.bodySmall)
                    Text("Database: ${prefs.appwriteDatabaseId} • Bucket: ${prefs.appwriteBucketId}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { showAppwriteDialog = true }) {
                        Text("Configure Appwrite Server")
                    }
                }
            }
        }

        // Configurable Map Providers
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("OpenStreetMap Providers (Configurable)", style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                    OutlinedTextField(nominatimUrl, { nominatimUrl = it }, label = { Text("Nominatim Geocoding URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(osrmUrl, { osrmUrl = it }, label = { Text("OSRM Routing URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { onSaveMapProviders(nominatimUrl, osrmUrl) }) {
                        Text("Save Map Providers")
                    }
                }
            }
        }

        // Active Devices & Session Management
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Active Devices & Sessions", "सक्रिय डिवाइस और सत्र"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                        IconButton(onClick = onRefreshSessions) { Icon(Icons.Default.Refresh, contentDescription = "Refresh sessions") }
                    }
                    sessions.forEach { s ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(s.deviceName + if (s.isCurrent) " (This Device)" else "", fontWeight = FontWeight.SemiBold)
                                Text("${s.platform} ${s.ipAddress}", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { onRevokeSession(s.id) }) {
                                Text("Revoke", color = StatusCancelled)
                            }
                        }
                        HorizontalDivider()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onLogout,
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalCobalt),
                            modifier = Modifier.weight(1f)
                        ) { Text(bi(lang, "Logout This Device", "लॉगआउट करें")) }
                        OutlinedButton(
                            onClick = onRevokeAllSessions,
                            modifier = Modifier.weight(1f)
                        ) { Text("Revoke All", color = StatusCancelled) }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    if (showAppwriteDialog) {
        AppwriteServerDialog(
            currentEndpoint = prefs.appwriteEndpoint,
            currentProjectId = prefs.appwriteProjectId,
            currentDbId = prefs.appwriteDatabaseId,
            currentBucketId = prefs.appwriteBucketId,
            onDismiss = { showAppwriteDialog = false },
            onSave = { ep, pid, db, bucket ->
                onSaveAppwrite(ep, pid, db, bucket)
                showAppwriteDialog = false
            }
        )
    }
}

@Composable
private fun CloudFolderHeader(
    folderLabel: String,
    fileCount: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            tint = RoyalCobalt,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "$folderLabel ($fileCount)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = RoyalCobalt
        )
    }
}

@Composable
private fun CloudExcelFileCard(
    file: AppwriteStorageFile,
    onDownloadAppwriteToPhone: (AppwriteStorageFile) -> Unit,
    onPreviewRestoreAppwrite: (AppwriteStorageFile) -> Unit
) {
    val displayName = remember(file.name) { AppwriteClient.shortFileName(file) }
    val sizeText = remember(file.sizeOriginal) { AppwriteClient.formatFileSize(file.sizeOriginal) }
    val dateText = remember(file.updatedAt, file.createdAt) { AppwriteClient.formatUploadDateTime(file) }

    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloud_excel_file_${file.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = displayName,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (file.name != displayName) {
                        Text(
                            text = file.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Uploaded: $dateText • Size: $sizeText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill("UPLOADED")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onDownloadAppwriteToPhone(file) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("download_cloud_file_${file.id}")
                ) {
                    Icon(Icons.Default.Download, contentDescription = "Save to Phone", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save to Phone")
                }
                FilledTonalButton(
                    onClick = { onPreviewRestoreAppwrite(file) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("restore_cloud_file_${file.id}")
                ) {
                    Icon(Icons.Default.Restore, contentDescription = "Restore", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Restore")
                }
            }
        }
    }
}

