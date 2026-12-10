package com.example.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.*
import com.example.data.remote.DriveFileItem
import com.example.data.remote.DriveFolderStructure
import com.example.data.repository.BackupPreview
import com.example.data.repository.SyncConflict
import com.example.ui.components.ConflictResolverModal
import com.example.ui.components.StatusPill
import com.example.ui.theme.RoyalCobalt
import com.example.ui.theme.SoftEmeraldBg
import com.example.ui.theme.StatusCancelled
import com.example.ui.theme.WhatsAppGreen
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope

@Composable
fun GoogleDriveBackupScreen(
    prefs: AppPreferencesState,
    driveProgress: Float?,
    driveBackups: List<DriveFileItem>,
    backupHistory: List<BackupHistoryEntity>,
    backupPreview: BackupPreview?,
    lang: AppLanguage,
    onDriveAuthorized: (String, String) -> Unit,
    onDisconnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onRefreshDriveList: () -> Unit,
    onPreviewRestore: (DriveFileItem) -> Unit,
    onDismissPreview: () -> Unit,
    onConfirmRestore: () -> Unit,
    onSetDriveToggles: (Boolean, Boolean) -> Unit
) {
    val context = LocalContext.current
    var authError by remember { mutableStateOf<String?>(null) }

    val authLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            runCatching {
                val authRes = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data)
                val token = authRes.accessToken
                if (!token.isNullOrBlank()) {
                    onDriveAuthorized(prefs.email, token)
                } else {
                    authError = "Google Drive access token was empty."
                }
            }.onFailure { authError = it.message }
        } else {
            authError = "Google Drive authorization cancelled."
        }
    }

    fun requestDriveAuthorization() {
        authError = null
        val req = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file")))
            .build()
        Identity.getAuthorizationClient(context)
            .authorize(req)
            .addOnSuccessListener { authRes ->
                if (authRes.hasResolution()) {
                    val pendingIntent = authRes.pendingIntent
                    if (pendingIntent != null) {
                        authLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
                    }
                } else {
                    val token = authRes.accessToken
                    if (!token.isNullOrBlank()) {
                        onDriveAuthorized(prefs.email, token)
                    } else {
                        authError = "No access token returned by Google Play Services."
                    }
                }
            }
            .addOnFailureListener { err ->
                authError = "OAuth unavailable on this device: ${err.message}"
            }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.AddToDrive, contentDescription = null, tint = WhatsAppGreen, modifier = Modifier.size(32.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Google Drive Cloud Backup", style = MaterialTheme.typography.titleLarge)
                            Text(
                                if (prefs.driveConnectedEmail.isBlank()) "Not connected" else "Connected: ${prefs.driveConnectedEmail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (prefs.driveConnectedEmail.isBlank()) StatusCancelled else WhatsAppGreen
                            )
                        }
                    }

                    Text(
                        "Last Backup: ${DateTimeUtils.formatDateTime12(prefs.lastBackupTimeMillis)}",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Automatic Scheduled Backups", "स्वचालित बैकअप"), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = prefs.driveAutoBackup, onCheckedChange = { onSetDriveToggles(it, prefs.driveAutoUploadReports) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Auto-Upload Excel & PDFs", "Excel और PDF स्वतः अपलोड"), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = prefs.driveAutoUploadReports, onCheckedChange = { onSetDriveToggles(prefs.driveAutoBackup, it) })
                    }

                    if (driveProgress != null) {
                        LinearProgressIndicator(progress = { driveProgress }, modifier = Modifier.fillMaxWidth())
                    }

                    authError?.let {
                        Text(it, color = StatusCancelled, style = MaterialTheme.typography.bodySmall)
                    }

                    if (prefs.driveConnectedEmail.isBlank()) {
                        Button(onClick = { requestDriveAuthorization() }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.LockOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Connect Google Drive (OAuth 2.0)")
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onBackupNow, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Backup Now")
                            }
                            OutlinedButton(onClick = onRefreshDriveList, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Restore Data")
                            }
                        }
                        TextButton(onClick = onDisconnectDrive) {
                            Text("Disconnect Google Drive", color = StatusCancelled)
                        }
                    }
                }
            }
        }

        // Folder Structure Display
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Managed Google Drive Folder Tree", style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                    Text("📁 ${DriveFolderStructure.ROOT}/", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                    DriveFolderStructure.ALL_SUBFOLDERS.forEach { folder ->
                        Text("   ├── 📁 $folder/", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (driveBackups.isNotEmpty()) {
            item { Text("Available Cloud Backups on Drive", style = MaterialTheme.typography.titleMedium) }
            items(driveBackups, key = { it.id }) { file ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, fontWeight = FontWeight.SemiBold)
                            Text("${file.size / 1024} KB • ${file.modifiedTime}", style = MaterialTheme.typography.labelSmall)
                            if (file.description.isNotBlank()) Text(file.description, style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(onClick = { onPreviewRestore(file) }) {
                            Text("Verify & Restore")
                        }
                    }
                }
            }
        }

        if (backupHistory.isNotEmpty()) {
            item { Text("Backup & Restore History", style = MaterialTheme.typography.titleMedium) }
            items(backupHistory, key = { it.id }) { b ->
                ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.fileName, fontWeight = FontWeight.SemiBold)
                            Text("${b.recordCount} records • SHA-256: ${b.sha256Checksum.take(12)}...", style = MaterialTheme.typography.labelSmall)
                        }
                        StatusPill(b.status)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    backupPreview?.let { prev ->
        AlertDialog(
            onDismissRequest = onDismissPreview,
            icon = { Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = WhatsAppGreen) },
            title = { Text("Backup Verified • Confirm Restore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = SoftEmeraldBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "SHA-256 Integrity & AES-256-GCM Decryption Verified",
                            color = WhatsAppGreen,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text("File: ${prev.fileName}")
                    Text("Created: ${DateTimeUtils.formatDateTime12(prev.exportedAt)}")
                    Text("• Bookings: ${prev.bookingCount}")
                    Text("• Drivers: ${prev.driverCount}")
                    Text("• Vehicles: ${prev.vehicleCount}")
                    Text("• Payments: ${prev.paymentCount}")
                    Text(
                        "Warning: Restoring will merge/overwrite matching local records and rebuild Excel reports.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusCancelled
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
    onSaveAppwrite: (String, String, String) -> Unit,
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
            onDismiss = { showAppwriteDialog = false },
            onSave = { ep, pid, db ->
                onSaveAppwrite(ep, pid, db)
                showAppwriteDialog = false
            }
        )
    }
}
