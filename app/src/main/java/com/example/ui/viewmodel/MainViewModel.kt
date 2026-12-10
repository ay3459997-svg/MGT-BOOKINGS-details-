package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MgTravelsApp
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.data.local.*
import com.example.data.remote.AppwriteStorageFile
import com.example.data.remote.GeoSearchResult
import com.example.data.remote.RoadRouteResult
import com.example.data.remote.RoutePoint
import com.example.data.repository.SyncConflict
import com.example.data.repository.XlsxRestorePreview
import com.example.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

sealed interface CloudBackupListState {
    data object Idle : CloudBackupListState
    data object Loading : CloudBackupListState
    data class Success(val files: List<AppwriteStorageFile>) : CloudBackupListState
    data class Error(
        val message: String,
        val cachedFiles: List<AppwriteStorageFile> = emptyList()
    ) : CloudBackupListState
}

sealed class UiEvent {
    data class ShowMessage(val message: String, val isError: Boolean = false) : UiEvent()
    data class Navigate(val route: String) : UiEvent()
    data class PreviewPdf(val file: File, val bookingCode: String) : UiEvent()
    data class ShareFile(val file: File, val mimeType: String, val title: String) : UiEvent()
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MgTravelsApp
    private val repo = app.repository

    val prefsState: StateFlow<AppPreferencesState> = repo.prefsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppPreferencesState()
    )

    private val accountIdFlow = prefsState.map { it.accountId }.distinctUntilChanged()

    val bookings: StateFlow<List<BookingEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeBookings(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val drivers: StateFlow<List<DriverEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeDrivers(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vehicles: StateFlow<List<VehicleEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeVehicles(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val payments: StateFlow<List<BookingPaymentEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observePayments(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val statusHistory: StateFlow<List<BookingStatusHistoryEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeStatusHistory(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<NotificationEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeNotifications(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupHistory: StateFlow<List<BackupHistoryEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeBackups(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reportHistory: StateFlow<List<ReportHistoryEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeReports(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cloudBackupQueue: StateFlow<List<BackupQueueEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeCloudBackupQueue(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val whatsAppHistory: StateFlow<List<WhatsAppMessageHistoryEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeWhatsAppHistory(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncHistory: StateFlow<List<SyncHistoryEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeSyncHistory(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingOps: StateFlow<List<PendingSyncOpEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observePendingOps(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessions: StateFlow<List<AuthSessionEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeSessions(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val devices: StateFlow<List<DeviceEntity>> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(emptyList()) else repo.observeDevices(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<AppSettingsEntity?> = accountIdFlow.flatMapLatest { acc ->
        if (acc.isBlank()) flowOf(null) else repo.observeSettings(acc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val syncState: StateFlow<String> = repo.syncState
    val conflicts: StateFlow<List<SyncConflict>> = repo.conflicts
    val backupBusy: StateFlow<Boolean> = repo.backupBusy

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val _appwriteStorageBackups = MutableStateFlow<List<AppwriteStorageFile>>(emptyList())
    val appwriteStorageBackups: StateFlow<List<AppwriteStorageFile>> = _appwriteStorageBackups.asStateFlow()

    private val _cloudBackupListState = MutableStateFlow<CloudBackupListState>(CloudBackupListState.Idle)
    val cloudBackupListState: StateFlow<CloudBackupListState> = _cloudBackupListState.asStateFlow()

    private val _localPhoneBackups = MutableStateFlow<List<LocalBackupFileItem>>(emptyList())
    val localPhoneBackups: StateFlow<List<LocalBackupFileItem>> = _localPhoneBackups.asStateFlow()

    private val _xlsxRestorePreview = MutableStateFlow<XlsxRestorePreview?>(null)
    val xlsxRestorePreview: StateFlow<XlsxRestorePreview?> = _xlsxRestorePreview.asStateFlow()

    private val _uiEvents = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            prefsState.filter { it.isLoggedIn && it.accountId.isNotBlank() }.first().let { st ->
                ReminderAndSyncWorker.scanAndGenerateReminders(
                    context = application,
                    db = app.database,
                    accountId = st.accountId,
                    reminderHoursBefore = st.reminderHoursBefore,
                    expiryThresholdDays = st.expiryReminderDays,
                    includeSummary = st.dailySummaryNotifications
                )
                if (st.appwriteProjectId.isNotBlank() && repo.isNetworkAvailable()) {
                    repo.syncAll()
                    if (st.autoCloudBackup && app.database.backupQueueDao().getPendingOnce(st.accountId).isNotEmpty()) {
                        repo.retryCloudBackups(st.accountId)
                    }
                }
                refreshAllBackupLists()
            }
        }
    }

    fun currentLanguage(): AppLanguage =
        if (prefsState.value.languageCode == "hi") AppLanguage.HI else AppLanguage.EN

    // ==================== AUTH ====================

    fun login(identifier: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            val res = repo.login(identifier, password)
            _authBusy.value = false
            res.fold(
                onSuccess = { msg ->
                    refreshAllBackupLists()
                    _uiEvents.emit(UiEvent.ShowMessage(msg))
                },
                onFailure = { err -> _uiEvents.emit(UiEvent.ShowMessage(err.message ?: "Login failed", true)) }
            )
        }
    }

    fun signUp(username: String, email: String, password: String, displayName: String) {
        viewModelScope.launch {
            _authBusy.value = true
            val res = repo.signUp(username, email, password, displayName)
            _authBusy.value = false
            res.fold(
                onSuccess = { msg ->
                    refreshAllBackupLists()
                    _uiEvents.emit(UiEvent.ShowMessage(msg))
                },
                onFailure = { err -> _uiEvents.emit(UiEvent.ShowMessage(err.message ?: "Signup failed", true)) }
            )
        }
    }

    fun sendPasswordRecovery(email: String) {
        viewModelScope.launch {
            _authBusy.value = true
            val res = repo.requestPasswordRecovery(email)
            _authBusy.value = false
            res.fold(
                onSuccess = { msg -> _uiEvents.emit(UiEvent.ShowMessage(msg)) },
                onFailure = { err -> _uiEvents.emit(UiEvent.ShowMessage(err.message ?: "Recovery failed", true)) }
            )
        }
    }

    fun saveAppwriteConfig(
        endpoint: String,
        projectId: String,
        databaseId: String,
        bucketId: String = "mg_travels_excel_backups"
    ) {
        viewModelScope.launch {
            repo.prefs.saveAppwriteConfig(endpoint, projectId, databaseId, bucketId)
            _uiEvents.emit(UiEvent.ShowMessage("Appwrite configuration saved"))
        }
    }

    fun logoutCurrentDevice() {
        viewModelScope.launch {
            repo.logoutCurrentDevice()
            _appwriteStorageBackups.value = emptyList()
            _cloudBackupListState.value = CloudBackupListState.Idle
            _uiEvents.emit(UiEvent.ShowMessage("Logged out on this device"))
        }
    }

    fun refreshSessions() {
        viewModelScope.launch {
            repo.refreshActiveSessions()
        }
    }

    fun revokeSession(sessionId: String) {
        viewModelScope.launch {
            repo.revokeSession(sessionId).fold(
                onSuccess = { _uiEvents.emit(UiEvent.ShowMessage("Device session revoked")) },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Failed", true)) }
            )
        }
    }

    fun revokeAllSessions() {
        viewModelScope.launch {
            repo.revokeAllSessions().fold(
                onSuccess = { _uiEvents.emit(UiEvent.ShowMessage("All device sessions revoked")) },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Failed", true)) }
            )
        }
    }

    // ==================== BOOKINGS, DRIVERS, VEHICLES, PAYMENTS ====================

    suspend fun checkScheduleConflicts(
        journeyDate: String,
        driverId: String,
        vehicleId: String,
        excludeBookingId: String?
    ): Pair<BookingEntity?, BookingEntity?> {
        val acc = prefsState.value.accountId
        return repo.findScheduleConflicts(acc, journeyDate, driverId, vehicleId, excludeBookingId)
    }

    fun saveBooking(booking: BookingEntity, statusNote: String = "", onDone: (BookingEntity) -> Unit = {}) {
        viewModelScope.launch {
            val saved = repo.saveBooking(booking.copy(accountId = prefsState.value.accountId), statusNote)
            refreshAllBackupLists()
            val st = repo.prefsFlow.first()
            _uiEvents.emit(
                UiEvent.ShowMessage(
                    "Booking ${saved.bookingCode} saved • Local: ${st.localBackupStatus} • Cloud: ${st.cloudBackupStatus}"
                )
            )
            onDone(saved)
        }
    }

    fun updateBookingStatus(bookingId: String, newStatus: String, note: String = "") {
        viewModelScope.launch {
            repo.updateBookingStatus(bookingId, newStatus, note)
            refreshAllBackupLists()
            _uiEvents.emit(UiEvent.ShowMessage("Status updated to $newStatus & dual backups triggered"))
        }
    }

    fun deleteBooking(bookingId: String) {
        viewModelScope.launch {
            repo.deleteBooking(bookingId)
            refreshAllBackupLists()
            _uiEvents.emit(UiEvent.ShowMessage("Booking deleted & synced"))
        }
    }

    fun addPayment(bookingId: String, amount: Double, type: String, method: String, notes: String) {
        viewModelScope.launch {
            repo.addPayment(prefsState.value.accountId, bookingId, amount, type, method, notes)
            refreshAllBackupLists()
            _uiEvents.emit(UiEvent.ShowMessage("Recorded ${DateTimeUtils.formatInr(amount)} ($method)"))
        }
    }

    fun saveDriver(driver: DriverEntity) {
        viewModelScope.launch {
            repo.saveDriver(driver.copy(accountId = prefsState.value.accountId))
            _uiEvents.emit(UiEvent.ShowMessage("Driver ${driver.name} saved"))
        }
    }

    fun archiveDriver(driver: DriverEntity) {
        viewModelScope.launch {
            repo.saveDriver(driver.copy(isArchived = !driver.isArchived))
            _uiEvents.emit(UiEvent.ShowMessage(if (driver.isArchived) "Driver restored" else "Driver archived"))
        }
    }

    fun saveVehicle(vehicle: VehicleEntity) {
        viewModelScope.launch {
            repo.saveVehicle(vehicle.copy(accountId = prefsState.value.accountId))
            _uiEvents.emit(UiEvent.ShowMessage("Vehicle ${vehicle.name} saved"))
        }
    }

    fun archiveVehicle(vehicle: VehicleEntity) {
        viewModelScope.launch {
            repo.saveVehicle(vehicle.copy(isArchived = !vehicle.isArchived))
            _uiEvents.emit(UiEvent.ShowMessage(if (vehicle.isArchived) "Vehicle restored" else "Vehicle archived"))
        }
    }

    // ==================== WHATSAPP, PDF, EXCEL REPORTS ====================

    fun sendWhatsAppToCustomer(booking: BookingEntity, type: String) {
        val lang = currentLanguage()
        val msg = when (type) {
            "PAYMENT_REMINDER" -> WhatsAppHelper.buildPaymentReminderMessage(booking, lang)
            else -> WhatsAppHelper.buildCustomerConfirmationMessage(booking, lang)
        }
        val targetPhone = booking.customerWhatsApp.ifBlank { booking.customerMobile }
        val opened = WhatsAppHelper.openWhatsAppChat(app, targetPhone, msg)
        viewModelScope.launch {
            repo.logWhatsApp(
                prefsState.value.accountId, booking.id, "CUSTOMER",
                booking.customerName, targetPhone, type, msg
            )
            if (!opened) _uiEvents.emit(UiEvent.ShowMessage("Could not open WhatsApp app or link.", true))
        }
    }

    fun sendWhatsAppToDriver(booking: BookingEntity) {
        val lang = currentLanguage()
        val msg = WhatsAppHelper.buildDriverAssignmentMessage(booking, lang)
        val opened = WhatsAppHelper.openWhatsAppChat(app, booking.driverPhone, msg)
        viewModelScope.launch {
            repo.logWhatsApp(
                prefsState.value.accountId, booking.id, "DRIVER",
                booking.driverName, booking.driverPhone, "DRIVER_ASSIGNMENT", msg
            )
            if (!opened) _uiEvents.emit(UiEvent.ShowMessage("Could not open WhatsApp app or link.", true))
        }
    }

    fun generateAndPreviewReceipt(booking: BookingEntity, uploadToAppwrite: Boolean = true) {
        viewModelScope.launch {
            val (file, remoteId) = repo.generateAndUploadReceipt(booking, uploadToAppwrite)
            if (remoteId != null) {
                _uiEvents.emit(UiEvent.ShowMessage("PDF receipt ready & uploaded to Appwrite Storage"))
            } else {
                _uiEvents.emit(UiEvent.ShowMessage("PDF receipt ready: ${file.name}"))
            }
            _uiEvents.emit(UiEvent.PreviewPdf(file, booking.bookingCode))
        }
    }

    fun shareGeneratedFile(file: File, mimeType: String, title: String) {
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.ShareFile(file, mimeType, title))
        }
    }

    fun getFileProviderUri(file: File): Uri =
        FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)

    fun generateExcelReport(
        periodType: String,
        periodKey: String,
        customStartDate: String = "",
        customEndDate: String = "",
        saveToPhone: Boolean = true,
        uploadToAppwrite: Boolean = true
    ) {
        viewModelScope.launch {
            val rep = repo.generateReportForPeriod(
                accountId = prefsState.value.accountId,
                periodType = periodType,
                periodKey = periodKey,
                customStartDate = customStartDate,
                customEndDate = customEndDate,
                saveToPhoneDocuments = saveToPhone,
                uploadToAppwrite = uploadToAppwrite
            )
            refreshAllBackupLists()
            _uiEvents.emit(UiEvent.ShowMessage("Generated ${rep.fileName} (${rep.bookingCount} bookings)"))
        }
    }

    fun exportAnalyticsExcel(
        preset: AnalyticsDatePreset,
        customStart: String,
        customEnd: String
    ) {
        val acc = prefsState.value.accountId
        if (acc.isBlank()) return
        viewModelScope.launch {
            val today = DateTimeUtils.todayDateString()
            val (startD, endD) = AnalyticsEngine.dateBoundsForPreset(preset, customStart, customEnd)
            val rep = if (startD != null && endD != null) {
                repo.generateReportForPeriod(
                    accountId = acc,
                    periodType = "CUSTOM_RANGE",
                    periodKey = preset.name,
                    customStartDate = DateTimeUtils.formatDate(startD.time),
                    customEndDate = DateTimeUtils.formatDate(endD.time),
                    saveToPhoneDocuments = true,
                    uploadToAppwrite = true
                )
            } else {
                repo.generateReportForPeriod(
                    accountId = acc,
                    periodType = "ANALYTICS",
                    periodKey = today,
                    saveToPhoneDocuments = true,
                    uploadToAppwrite = true
                )
            }
            refreshAllBackupLists()
            _uiEvents.emit(UiEvent.ShowMessage("Analytics Excel saved to Phone & Appwrite (${rep.fileName})"))
        }
    }

    // ==================== MAPS (NOMINATIM & OSRM) ====================

    suspend fun searchAddress(query: String): Result<List<GeoSearchResult>> =
        repo.osm.searchAddress(query, prefsState.value.nominatimBaseUrl)

    suspend fun reverseGeocode(lat: Double, lng: Double): Result<String> =
        repo.osm.reverseGeocode(lat, lng, prefsState.value.nominatimBaseUrl)

    suspend fun calculateRoadRoute(waypoints: List<RoutePoint>): Result<RoadRouteResult> =
        repo.osm.calculateRoadRoute(waypoints, prefsState.value.osrmBaseUrl)

    // ==================== APPWRITE SYNC & DUAL BACKUP ====================

    fun syncNow() {
        viewModelScope.launch {
            repo.syncAll().fold(
                onSuccess = { _uiEvents.emit(UiEvent.ShowMessage(it)) },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Sync failed", true)) }
            )
        }
    }

    fun resolveConflict(conflict: SyncConflict, keepServer: Boolean) {
        viewModelScope.launch {
            repo.resolveConflict(conflict, keepServer)
            _uiEvents.emit(UiEvent.ShowMessage("Conflict resolved"))
        }
    }

    fun setBackupToggles(autoLocal: Boolean, autoCloud: Boolean) {
        viewModelScope.launch {
            repo.prefs.setBackupToggles(autoLocal, autoCloud)
        }
    }

    fun setSafBackupTreeUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            repo.prefs.setSafBackupTreeUri(uri.toString())
            refreshAllBackupLists()
            _uiEvents.emit(UiEvent.ShowMessage("Selected custom backup folder for Documents/MG TRAVELS/Backups/"))
        }
    }

    fun backupNowDual() {
        val acc = prefsState.value.accountId
        if (acc.isBlank()) return
        viewModelScope.launch {
            val res = repo.backupAllDatesNow(acc)
            refreshAllBackupLists()
            val isErr = res.localStatus == "FAILED" && res.cloudStatus == "FAILED"
            _uiEvents.emit(
                UiEvent.ShowMessage(
                    "Local: ${res.localStatus} • Cloud: ${res.cloudStatus} (${res.cloudMessage})",
                    isError = isErr
                )
            )
        }
    }

    fun retryCloudBackupsNow() {
        val acc = prefsState.value.accountId
        if (acc.isBlank()) return
        viewModelScope.launch {
            val res = repo.retryCloudBackups(acc)
            refreshAllBackupLists()
            _uiEvents.emit(
                UiEvent.ShowMessage(
                    "Cloud Backup: ${res.cloudStatus} • ${res.cloudMessage}",
                    isError = res.cloudStatus == "FAILED"
                )
            )
        }
    }

    fun refreshAllBackupLists(showFeedbackOnError: Boolean = false) {
        viewModelScope.launch {
            _localPhoneBackups.value = repo.listLocalPhoneBackups()
            val previousFiles = _appwriteStorageBackups.value
            _cloudBackupListState.value = CloudBackupListState.Loading
            repo.listAppwriteStorageBackups().fold(
                onSuccess = { files ->
                    _appwriteStorageBackups.value = files
                    _cloudBackupListState.value = CloudBackupListState.Success(files)
                },
                onFailure = { err ->
                    val msg = err.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to list Appwrite Storage Excel backups."
                    _cloudBackupListState.value = CloudBackupListState.Error(
                        message = msg,
                        cachedFiles = previousFiles
                    )
                    if (showFeedbackOnError) {
                        _uiEvents.emit(UiEvent.ShowMessage("Appwrite listing failed: $msg", isError = true))
                    }
                }
            )
        }
    }

    fun downloadAppwriteFileToPhone(file: AppwriteStorageFile) {
        viewModelScope.launch {
            repo.downloadRemoteBackupToPhone(file).fold(
                onSuccess = { saved ->
                    refreshAllBackupLists()
                    _uiEvents.emit(UiEvent.ShowMessage("Saved ${saved.savedFileName} to ${saved.relativeFolder}/"))
                },
                onFailure = { err ->
                    _uiEvents.emit(UiEvent.ShowMessage(err.message ?: "Download failed", true))
                }
            )
        }
    }

    fun previewRestoreFromAppwrite(file: AppwriteStorageFile) {
        viewModelScope.launch {
            repo.previewRestoreFromAppwriteFile(file).fold(
                onSuccess = { _xlsxRestorePreview.value = it },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Restore preview failed", true)) }
            )
        }
    }

    fun previewRestoreFromLocal(item: LocalBackupFileItem) {
        viewModelScope.launch {
            repo.previewRestoreFromLocalItem(item).fold(
                onSuccess = { _xlsxRestorePreview.value = it },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Unable to read Excel backup", true)) }
            )
        }
    }

    fun previewRestoreFromUri(uri: Uri, displayName: String) {
        viewModelScope.launch {
            repo.previewRestoreFromUri(uri, displayName).fold(
                onSuccess = { _xlsxRestorePreview.value = it },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Invalid Excel workbook", true)) }
            )
        }
    }

    fun dismissRestorePreview() {
        _xlsxRestorePreview.value = null
    }

    fun confirmRestoreXlsx() {
        val preview = _xlsxRestorePreview.value ?: return
        viewModelScope.launch {
            repo.confirmRestoreXlsx(preview).fold(
                onSuccess = { msg ->
                    _xlsxRestorePreview.value = null
                    refreshAllBackupLists()
                    _uiEvents.emit(UiEvent.ShowMessage(msg))
                },
                onFailure = { err ->
                    _uiEvents.emit(UiEvent.ShowMessage(err.message ?: "Restore failed", true))
                }
            )
        }
    }

    // ==================== NOTIFICATIONS & SETTINGS ====================

    fun runReminderScanNow() {
        viewModelScope.launch {
            val st = prefsState.value
            ReminderAndSyncWorker.scanAndGenerateReminders(
                context = app,
                db = app.database,
                accountId = st.accountId,
                reminderHoursBefore = st.reminderHoursBefore,
                expiryThresholdDays = st.expiryReminderDays,
                includeSummary = st.dailySummaryNotifications
            )
            _uiEvents.emit(UiEvent.ShowMessage("Checked upcoming bookings, payments & document expiries"))
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch { app.database.notificationDao().markRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { app.database.notificationDao().markAllRead(prefsState.value.accountId) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { repo.prefs.setThemeMode(mode) }
    }

    fun setLanguage(code: String) {
        viewModelScope.launch { repo.prefs.setLanguageCode(code) }
    }

    fun setMapProviders(nominatim: String, osrm: String) {
        viewModelScope.launch {
            repo.prefs.setMapProviders(nominatim, osrm)
            _uiEvents.emit(UiEvent.ShowMessage("Map provider endpoints updated"))
        }
    }

    fun setDailySummaryNotifications(enabled: Boolean) {
        viewModelScope.launch {
            val st = prefsState.value
            repo.prefs.setReminderSettings(enabled, st.reminderHoursBefore, st.expiryReminderDays)
        }
    }

    fun setReminderSettings(dailySummary: Boolean, hoursBefore: Int, expiryDays: Int) {
        viewModelScope.launch {
            repo.prefs.setReminderSettings(dailySummary, hoursBefore, expiryDays)
            _uiEvents.emit(UiEvent.ShowMessage("Reminder timing updated ($hoursBefore hrs lead time)"))
        }
    }
}
