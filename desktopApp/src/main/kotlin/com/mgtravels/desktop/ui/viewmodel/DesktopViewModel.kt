package com.mgtravels.desktop.ui.viewmodel

import com.mgtravels.desktop.data.DesktopRepository
import com.mgtravels.desktop.platform.DesktopPlatformServices
import com.mgtravels.desktop.platform.DesktopPreferencesState
import com.mgtravels.shared.domain.AnalyticsDatePreset
import com.mgtravels.shared.domain.AnalyticsEngine
import com.mgtravels.shared.domain.AnalyticsSnapshot
import com.mgtravels.shared.domain.GeneratedExcelReport
import com.mgtravels.shared.model.*
import com.mgtravels.shared.remote.AppwriteStorageFile
import com.mgtravels.shared.remote.GeoSearchResult
import com.mgtravels.shared.remote.RoadRouteResult
import com.mgtravels.shared.remote.RoutePoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

sealed interface DesktopUiEvent {
    data class ShowMessage(val text: String) : DesktopUiEvent
    data class OpenPdfPreview(val file: File, val bookingCode: String) : DesktopUiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopViewModel(
    val repo: DesktopRepository = DesktopRepository()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val prefsState: StateFlow<DesktopPreferencesState> = repo.prefsFlow
        .stateIn(scope, SharingStarted.Eagerly, repo.prefs.currentState())

    private val accountIdFlow = prefsState.map { it.accountId }.distinctUntilChanged()

    val bookings: StateFlow<List<BookingRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeBookings(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val drivers: StateFlow<List<DriverRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeDrivers(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val vehicles: StateFlow<List<VehicleRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeVehicles(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val payments: StateFlow<List<BookingPaymentRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observePayments(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val statusHistory: StateFlow<List<BookingStatusHistoryRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeStatusHistory(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val notifications: StateFlow<List<NotificationRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeNotifications(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val backupHistory: StateFlow<List<BackupHistoryRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeBackups(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val reportHistory: StateFlow<List<ReportHistoryRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeReports(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val syncHistory: StateFlow<List<SyncHistoryRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeSyncHistory(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val pendingOps: StateFlow<List<PendingSyncOpRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observePendingOps(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val sessions: StateFlow<List<AuthSessionRecord>> = accountIdFlow.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else repo.observeSessions(id)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val syncState: StateFlow<String> = repo.syncState
    val conflicts: StateFlow<List<SyncConflict>> = repo.conflicts
    val backupBusy: StateFlow<Boolean> = repo.backupBusy

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _localBackups = MutableStateFlow<List<LocalBackupFileItem>>(emptyList())
    val localBackups: StateFlow<List<LocalBackupFileItem>> = _localBackups.asStateFlow()

    private val _cloudBackups = MutableStateFlow<List<AppwriteStorageFile>>(emptyList())
    val cloudBackups: StateFlow<List<AppwriteStorageFile>> = _cloudBackups.asStateFlow()

    private val _cloudBackupsLoading = MutableStateFlow(false)
    val cloudBackupsLoading: StateFlow<Boolean> = _cloudBackupsLoading.asStateFlow()

    private val _cloudBackupsError = MutableStateFlow<String?>(null)
    val cloudBackupsError: StateFlow<String?> = _cloudBackupsError.asStateFlow()

    private val _restorePreview = MutableStateFlow<XlsxRestorePreview?>(null)
    val restorePreview: StateFlow<XlsxRestorePreview?> = _restorePreview.asStateFlow()

    private val _analyticsPreset = MutableStateFlow(AnalyticsDatePreset.ALL)
    val analyticsPreset: StateFlow<AnalyticsDatePreset> = _analyticsPreset.asStateFlow()

    private val _analyticsStatus = MutableStateFlow("ALL")
    val analyticsStatus: StateFlow<String> = _analyticsStatus.asStateFlow()

    private val _analyticsStart = MutableStateFlow("")
    val analyticsStart: StateFlow<String> = _analyticsStart.asStateFlow()

    private val _analyticsEnd = MutableStateFlow("")
    val analyticsEnd: StateFlow<String> = _analyticsEnd.asStateFlow()

    val analyticsSnapshot: StateFlow<AnalyticsSnapshot> = combine(
        bookings, payments, _analyticsPreset, _analyticsStatus, _analyticsStart, _analyticsEnd
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val allB = arr[0] as List<BookingRecord>
        @Suppress("UNCHECKED_CAST")
        val allP = arr[1] as List<BookingPaymentRecord>
        val preset = arr[2] as AnalyticsDatePreset
        val status = arr[3] as String
        val start = arr[4] as String
        val end = arr[5] as String
        val filtered = AnalyticsEngine.filterBookings(allB, preset, start, end, status)
        AnalyticsEngine.computeSnapshot(filtered, allB, allP)
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        AnalyticsEngine.computeSnapshot(emptyList(), emptyList(), emptyList())
    )

    private val _uiEvents = MutableSharedFlow<DesktopUiEvent>()
    val uiEvents: SharedFlow<DesktopUiEvent> = _uiEvents.asSharedFlow()

    init {
        DesktopPlatformServices.ensureSystemTray()
        repo.startBackgroundScheduler()
        scope.launch {
            accountIdFlow.collect { id ->
                if (id.isNotBlank()) {
                    repo.scanRemindersNow(id)
                    refreshBackupsList()
                }
            }
        }
    }

    fun dispose() {
        repo.stopBackgroundScheduler()
        scope.cancel()
    }

    private fun emitMessage(text: String) {
        scope.launch { _uiEvents.emit(DesktopUiEvent.ShowMessage(text)) }
    }

    // ==================== AUTH ====================

    fun login(identifier: String, password: String) {
        scope.launch {
            _authBusy.value = true
            _authError.value = null
            repo.login(identifier, password).fold(
                onSuccess = { msg -> emitMessage(msg) },
                onFailure = { err -> _authError.value = err.message ?: "Login failed" }
            )
            _authBusy.value = false
        }
    }

    fun signUp(username: String, email: String, password: String, displayName: String) {
        scope.launch {
            _authBusy.value = true
            _authError.value = null
            repo.signUp(username, email, password, displayName).fold(
                onSuccess = { msg -> emitMessage(msg) },
                onFailure = { err -> _authError.value = err.message ?: "Signup failed" }
            )
            _authBusy.value = false
        }
    }

    fun requestPasswordReset(email: String) {
        scope.launch {
            _authBusy.value = true
            repo.requestPasswordRecovery(email).fold(
                onSuccess = { msg -> emitMessage(msg) },
                onFailure = { err -> _authError.value = err.message ?: "Recovery failed" }
            )
            _authBusy.value = false
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun logout() {
        scope.launch {
            repo.logoutCurrentDevice()
            emitMessage("Logged out safely.")
        }
    }

    fun refreshSessions() {
        scope.launch { repo.refreshActiveSessions() }
    }

    fun revokeSession(sessionId: String) {
        scope.launch {
            repo.revokeSession(sessionId).onFailure { emitMessage(it.message ?: "Revoke failed") }
        }
    }

    fun revokeAllSessions() {
        scope.launch {
            repo.revokeAllSessions().onFailure { emitMessage(it.message ?: "Revoke all failed") }
        }
    }

    // ==================== BOOKINGS, FLEET & PAYMENTS ====================

    suspend fun checkConflicts(
        journeyDate: String,
        driverId: String,
        vehicleId: String,
        excludeId: String?
    ): Pair<BookingRecord?, BookingRecord?> {
        val acc = prefsState.value.accountId
        if (acc.isBlank()) return null to null
        return repo.findScheduleConflicts(acc, journeyDate, driverId, vehicleId, excludeId)
    }

    fun saveBooking(booking: BookingRecord, statusNote: String = "", onSaved: (BookingRecord) -> Unit = {}) {
        scope.launch {
            val acc = prefsState.value.accountId
            if (acc.isBlank()) return@launch
            val saved = repo.saveBooking(booking.copy(accountId = acc), statusNote)
            repo.scanRemindersNow(acc)
            refreshBackupsList()
            emitMessage("Saved ${saved.bookingCode} & triggered dual backups.")
            onSaved(saved)
        }
    }

    fun deleteBooking(booking: BookingRecord) {
        scope.launch {
            repo.deleteBooking(booking)
            refreshBackupsList()
            emitMessage("Booking ${booking.bookingCode} deleted.")
        }
    }

    fun addPayment(booking: BookingRecord, amount: Double, type: String, method: String, notes: String) {
        scope.launch {
            val saved = repo.addBookingPayment(booking, amount, type, method, notes)
            emitMessage("Payment recorded for ${saved.bookingCode}.")
        }
    }

    fun saveDriver(driver: DriverRecord) {
        scope.launch {
            val acc = prefsState.value.accountId
            if (acc.isBlank()) return@launch
            val saved = repo.saveDriver(driver.copy(accountId = acc))
            repo.scanRemindersNow(acc)
            emitMessage("Driver ${saved.name} saved.")
        }
    }

    fun archiveDriver(driver: DriverRecord) {
        scope.launch {
            repo.archiveDriver(driver)
            emitMessage("Driver ${driver.name} archived.")
        }
    }

    fun saveVehicle(vehicle: VehicleRecord) {
        scope.launch {
            val acc = prefsState.value.accountId
            if (acc.isBlank()) return@launch
            val saved = repo.saveVehicle(vehicle.copy(accountId = acc))
            repo.scanRemindersNow(acc)
            emitMessage("Vehicle ${saved.name} saved.")
        }
    }

    fun archiveVehicle(vehicle: VehicleRecord) {
        scope.launch {
            repo.archiveVehicle(vehicle)
            emitMessage("Vehicle ${vehicle.name} archived.")
        }
    }

    fun recordWhatsAppLog(booking: BookingRecord, role: String, name: String, phone: String, type: String, preview: String) {
        val acc = prefsState.value.accountId
        if (acc.isBlank()) return
        repo.logWhatsAppMessage(
            WhatsAppMessageRecord(
                id = "WA-${java.util.UUID.randomUUID().toString().take(8)}",
                accountId = acc,
                bookingId = booking.id,
                recipientRole = role,
                recipientName = name,
                recipientPhone = phone,
                messageType = type,
                messagePreview = preview
            )
        )
    }

    // ==================== ANALYTICS & NOTIFICATIONS ====================

    fun setAnalyticsFilter(preset: AnalyticsDatePreset, status: String, customStart: String = "", customEnd: String = "") {
        _analyticsPreset.value = preset
        _analyticsStatus.value = status
        _analyticsStart.value = customStart
        _analyticsEnd.value = customEnd
    }

    fun markAllNotificationsRead() {
        val acc = prefsState.value.accountId
        if (acc.isNotBlank()) repo.markAllNotificationsRead(acc)
    }

    fun runReminderScan() {
        val acc = prefsState.value.accountId
        if (acc.isNotBlank()) {
            repo.scanRemindersNow(acc)
            emitMessage("Reminder check completed.")
        }
    }

    // ==================== REPORTS, RECEIPTS & DUAL BACKUPS ====================

    fun generateReceiptPdf(booking: BookingRecord, uploadToCloud: Boolean = true) {
        scope.launch {
            val (file, remoteId) = repo.generateAndUploadReceipt(booking, uploadToCloud)
            if (remoteId != null) {
                emitMessage("PDF receipt generated & uploaded to Appwrite.")
            } else {
                emitMessage("PDF receipt saved to ${file.name}")
            }
            _uiEvents.emit(DesktopUiEvent.OpenPdfPreview(file, booking.bookingCode))
        }
    }

    fun generateExcelReport(
        periodType: String,
        periodKey: String,
        customStart: String = "",
        customEnd: String = "",
        onDone: (GeneratedExcelReport) -> Unit = {}
    ) {
        scope.launch {
            val acc = prefsState.value.accountId
            if (acc.isBlank()) return@launch
            val rep = repo.generateReportForPeriod(acc, periodType, periodKey, customStart, customEnd)
            refreshBackupsList()
            emitMessage("Excel report ${rep.fileName} (${rep.bookingCount} bookings) ready.")
            onDone(rep)
        }
    }

    fun syncNow() {
        scope.launch {
            repo.syncAll().fold(
                onSuccess = { msg -> emitMessage(msg) },
                onFailure = { err -> emitMessage(err.message ?: "Sync failed") }
            )
        }
    }

    fun resolveConflict(conflict: SyncConflict, keepServer: Boolean) {
        scope.launch { repo.resolveConflict(conflict, keepServer) }
    }

    fun backupAllNow() {
        scope.launch {
            val acc = prefsState.value.accountId
            if (acc.isBlank()) return@launch
            val res = repo.backupAllDatesNow(acc)
            refreshBackupsList()
            emitMessage("Local: ${res.localStatus} | Cloud: ${res.cloudStatus}")
        }
    }

    fun retryCloudBackups() {
        scope.launch {
            val acc = prefsState.value.accountId
            if (acc.isBlank()) return@launch
            val res = repo.retryCloudBackups(acc)
            refreshBackupsList()
            emitMessage("Cloud Backup: ${res.cloudStatus} — ${res.cloudMessage}")
        }
    }

    fun refreshBackupsList() {
        scope.launch {
            _localBackups.value = repo.listLocalBackups()
            val state = prefsState.value
            if (state.appwriteProjectId.isBlank()) {
                _cloudBackups.value = emptyList()
                _cloudBackupsError.value = "Appwrite Project ID not configured."
                return@launch
            }
            if (state.authMode != "APPWRITE") {
                _cloudBackups.value = emptyList()
                _cloudBackupsError.value = "Sign in with Appwrite Cloud account to list cloud Excel files."
                return@launch
            }
            _cloudBackupsLoading.value = true
            _cloudBackupsError.value = null
            repo.listAppwriteStorageBackups().fold(
                onSuccess = { files ->
                    _cloudBackups.value = files
                    _cloudBackupsError.value = null
                },
                onFailure = { err ->
                    _cloudBackupsError.value = err.message ?: "Unable to list Appwrite Storage backups."
                }
            )
            _cloudBackupsLoading.value = false
        }
    }

    fun previewRestoreCloud(file: AppwriteStorageFile) {
        scope.launch {
            repo.previewRestoreFromAppwriteFile(file).fold(
                onSuccess = { _restorePreview.value = it },
                onFailure = { emitMessage(it.message ?: "Failed to download cloud Excel file") }
            )
        }
    }

    fun downloadCloudToDesktop(file: AppwriteStorageFile) {
        scope.launch {
            repo.downloadRemoteBackupToDesktop(file).fold(
                onSuccess = { saved ->
                    refreshBackupsList()
                    emitMessage("Saved to ${saved.uriOrPath}")
                },
                onFailure = { emitMessage(it.message ?: "Download failed") }
            )
        }
    }

    fun previewRestoreLocal(item: LocalBackupFileItem) {
        scope.launch {
            repo.previewRestoreFromLocalItem(item).fold(
                onSuccess = { _restorePreview.value = it },
                onFailure = { emitMessage(it.message ?: "Unable to read local Excel backup") }
            )
        }
    }

    fun previewRestoreChosenFile(file: File) {
        scope.launch {
            repo.previewRestoreFromFile(file).fold(
                onSuccess = { _restorePreview.value = it },
                onFailure = { emitMessage(it.message ?: "Invalid MG TRAVELS Excel file") }
            )
        }
    }

    fun confirmRestore() {
        val prev = _restorePreview.value ?: return
        scope.launch {
            repo.confirmRestoreXlsx(prev).fold(
                onSuccess = { msg ->
                    _restorePreview.value = null
                    emitMessage(msg)
                },
                onFailure = { emitMessage(it.message ?: "Restore failed") }
            )
        }
    }

    fun dismissRestorePreview() {
        _restorePreview.value = null
    }

    // ==================== SETTINGS & MAPS ====================

    fun saveAppwriteConfig(endpoint: String, projectId: String, databaseId: String, bucketId: String) {
        repo.prefs.saveAppwriteConfig(endpoint, projectId, databaseId, bucketId)
        emitMessage("Appwrite Cloud configuration saved.")
        refreshBackupsList()
    }

    fun setThemeMode(mode: String) = repo.prefs.setThemeMode(mode)
    fun setLanguage(code: String) = repo.prefs.setLanguage(code)
    fun setBackupToggles(local: Boolean, cloud: Boolean) = repo.prefs.setBackupToggles(local, cloud)
    fun setCustomBackupDir(path: String) {
        repo.prefs.setCustomBackupDir(path)
        refreshBackupsList()
        emitMessage("Local backup folder updated.")
    }

    fun setReminderSettings(hoursBefore: Int, expiryDays: Int, dailySummary: Boolean) {
        repo.prefs.setReminderSettings(hoursBefore, expiryDays, dailySummary)
        emitMessage("Reminder settings saved.")
    }

    suspend fun searchAddress(q: String): Result<List<GeoSearchResult>> =
        repo.osm.searchAddress(q, prefsState.value.nominatimBaseUrl)

    suspend fun reverseGeocode(lat: Double, lng: Double): Result<String> =
        repo.osm.reverseGeocode(lat, lng, prefsState.value.nominatimBaseUrl)

    suspend fun calculateRoadRoute(points: List<RoutePoint>): Result<RoadRouteResult> =
        repo.osm.calculateRoadRoute(points, prefsState.value.osrmBaseUrl)
}
