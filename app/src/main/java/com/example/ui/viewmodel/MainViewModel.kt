package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MgTravelsApp
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.data.local.*
import com.example.data.remote.DriveFileItem
import com.example.data.remote.GeoSearchResult
import com.example.data.remote.RoadRouteResult
import com.example.data.remote.RoutePoint
import com.example.data.repository.BackupPreview
import com.example.data.repository.SyncConflict
import com.example.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID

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
    private val akku = app.akkuEngine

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
    val driveProgress: StateFlow<Float?> = repo.driveProgress

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val _driveBackups = MutableStateFlow<List<DriveFileItem>>(emptyList())
    val driveBackups: StateFlow<List<DriveFileItem>> = _driveBackups.asStateFlow()

    private val _backupPreview = MutableStateFlow<BackupPreview?>(null)
    val backupPreview: StateFlow<BackupPreview?> = _backupPreview.asStateFlow()

    private val _akkuMessages = MutableStateFlow<List<AkkuChatMessage>>(emptyList())
    val akkuMessages: StateFlow<List<AkkuChatMessage>> = _akkuMessages.asStateFlow()

    private val _akkuLoading = MutableStateFlow(false)
    val akkuLoading: StateFlow<Boolean> = _akkuLoading.asStateFlow()

    private val _akkuVoiceReplyEnabled = MutableStateFlow(false)
    val akkuVoiceReplyEnabled: StateFlow<Boolean> = _akkuVoiceReplyEnabled.asStateFlow()

    private val _uiEvents = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        tts = TextToSpeech(application) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
        }
        // Trigger startup sync & reminder scan if already logged in
        viewModelScope.launch {
            prefsState.filter { it.isLoggedIn && it.accountId.isNotBlank() }.first().let { st ->
                ReminderAndSyncWorker.scanAndGenerateReminders(
                    application, app.database, st.accountId, st.expiryReminderDays, st.dailySummaryNotifications
                )
                if (st.appwriteProjectId.isNotBlank() && repo.isNetworkAvailable()) {
                    repo.syncAll()
                }
            }
        }
    }

    override fun onCleared() {
        tts?.shutdown()
        super.onCleared()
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
                onSuccess = { msg -> _uiEvents.emit(UiEvent.ShowMessage(msg)) },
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
                onSuccess = { msg -> _uiEvents.emit(UiEvent.ShowMessage(msg)) },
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

    fun saveAppwriteConfig(endpoint: String, projectId: String, databaseId: String) {
        viewModelScope.launch {
            repo.prefs.saveAppwriteConfig(endpoint, projectId, databaseId)
            _uiEvents.emit(UiEvent.ShowMessage("Appwrite configuration saved"))
        }
    }

    fun logoutCurrentDevice() {
        viewModelScope.launch {
            repo.logoutCurrentDevice()
            _akkuMessages.value = emptyList()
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
            _uiEvents.emit(UiEvent.ShowMessage("Booking ${saved.bookingCode} saved & reports updated"))
            onDone(saved)
        }
    }

    fun updateBookingStatus(bookingId: String, newStatus: String, note: String = "") {
        viewModelScope.launch {
            repo.updateBookingStatus(bookingId, newStatus, note)
            _uiEvents.emit(UiEvent.ShowMessage("Status updated to $newStatus"))
        }
    }

    fun deleteBooking(bookingId: String) {
        viewModelScope.launch {
            repo.deleteBooking(bookingId)
            _uiEvents.emit(UiEvent.ShowMessage("Booking deleted"))
        }
    }

    fun addPayment(bookingId: String, amount: Double, type: String, method: String, notes: String) {
        viewModelScope.launch {
            repo.addPayment(prefsState.value.accountId, bookingId, amount, type, method, notes)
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

    // ==================== WHATSAPP, PDF, EXCEL ====================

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

    fun generateAndPreviewReceipt(booking: BookingEntity, uploadToDrive: Boolean = true) {
        viewModelScope.launch {
            val (file, driveId) = repo.generateAndUploadReceipt(booking, uploadToDrive)
            if (driveId != null) {
                _uiEvents.emit(UiEvent.ShowMessage("PDF receipt generated & uploaded to Google Drive"))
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

    fun generateExcelReport(periodType: String, periodKey: String, uploadToDrive: Boolean = true) {
        viewModelScope.launch {
            val rep = repo.generateReportForPeriod(prefsState.value.accountId, periodType, periodKey, uploadToDrive)
            _uiEvents.emit(UiEvent.ShowMessage("Generated ${rep.fileName} (${rep.bookingCount} bookings)"))
        }
    }

    // ==================== MAPS (NOMINATIM & OSRM) ====================

    suspend fun searchAddress(query: String): Result<List<GeoSearchResult>> =
        repo.osm.searchAddress(query, prefsState.value.nominatimBaseUrl)

    suspend fun reverseGeocode(lat: Double, lng: Double): Result<String> =
        repo.osm.reverseGeocode(lat, lng, prefsState.value.nominatimBaseUrl)

    suspend fun calculateRoadRoute(waypoints: List<RoutePoint>): Result<RoadRouteResult> =
        repo.osm.calculateRoadRoute(waypoints, prefsState.value.osrmBaseUrl)

    // ==================== SYNC & GOOGLE DRIVE ====================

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

    fun saveDriveTokenFromOAuth(emailHint: String, accessToken: String) {
        viewModelScope.launch {
            val fetchedEmail = repo.drive.fetchUserEmail(accessToken).getOrNull().orEmpty().ifBlank { emailHint }
            repo.prefs.saveDriveToken(fetchedEmail.ifBlank { "Google Drive Connected" }, accessToken)
            repo.drive.ensureFolderHierarchy(accessToken)
            _uiEvents.emit(UiEvent.ShowMessage("Google Drive connected & MG TRAVELS folders ready"))
            refreshDriveBackupsList()
        }
    }

    fun disconnectDrive() {
        viewModelScope.launch {
            repo.prefs.clearDriveAuth()
            _driveBackups.value = emptyList()
            _uiEvents.emit(UiEvent.ShowMessage("Google Drive disconnected"))
        }
    }

    fun triggerDriveBackupNow() {
        viewModelScope.launch {
            repo.performDriveFullBackup().fold(
                onSuccess = {
                    _uiEvents.emit(UiEvent.ShowMessage("Backup uploaded: ${it.fileName}"))
                    refreshDriveBackupsList()
                },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Backup failed", true)) }
            )
        }
    }

    fun refreshDriveBackupsList() {
        viewModelScope.launch {
            repo.listDriveBackups().onSuccess { _driveBackups.value = it }
        }
    }

    fun previewDriveBackupForRestore(file: DriveFileItem) {
        viewModelScope.launch {
            repo.downloadAndVerifyBackup(file).fold(
                onSuccess = { _backupPreview.value = it },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Verification failed", true)) }
            )
        }
    }

    fun dismissBackupPreview() {
        _backupPreview.value = null
    }

    fun confirmRestoreBackup() {
        val preview = _backupPreview.value ?: return
        viewModelScope.launch {
            repo.confirmAndRestoreBackup(preview).fold(
                onSuccess = {
                    _backupPreview.value = null
                    _uiEvents.emit(UiEvent.ShowMessage(it))
                },
                onFailure = { _uiEvents.emit(UiEvent.ShowMessage(it.message ?: "Restore failed", true)) }
            )
        }
    }

    // ==================== NOTIFICATIONS & SETTINGS ====================

    fun runReminderScanNow() {
        viewModelScope.launch {
            val st = prefsState.value
            ReminderAndSyncWorker.scanAndGenerateReminders(
                app, app.database, st.accountId, st.expiryReminderDays, st.dailySummaryNotifications
            )
            _uiEvents.emit(UiEvent.ShowMessage("Checked journeys, payments & document expiries"))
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

    fun setDriveToggles(autoBackup: Boolean, autoReports: Boolean) {
        viewModelScope.launch { repo.prefs.setDriveSettings(autoBackup, autoReports) }
    }

    fun setMapProviders(nominatim: String, osrm: String) {
        viewModelScope.launch {
            repo.prefs.setMapProviders(nominatim, osrm)
            _uiEvents.emit(UiEvent.ShowMessage("Map provider endpoints updated"))
        }
    }

    fun setDailySummaryNotifications(enabled: Boolean) {
        viewModelScope.launch { repo.prefs.setDailySummaryNotifications(enabled) }
    }

    // ==================== AKKU AI ASSISTANT ====================

    fun toggleAkkuVoiceReply() {
        _akkuVoiceReplyEnabled.value = !_akkuVoiceReplyEnabled.value
        if (!_akkuVoiceReplyEnabled.value) tts?.stop()
    }

    fun askAkku(userText: String) {
        val trimmed = userText.trim()
        if (trimmed.isBlank()) return
        val userMsg = AkkuChatMessage(
            id = "USR-${UUID.randomUUID().toString().take(8)}",
            sender = "USER",
            text = trimmed
        )
        _akkuMessages.value = _akkuMessages.value + userMsg
        viewModelScope.launch {
            _akkuLoading.value = true
            val reply = akku.processPrompt(
                accountId = prefsState.value.accountId,
                userText = trimmed,
                history = _akkuMessages.value,
                lang = currentLanguage()
            )
            _akkuLoading.value = false
            _akkuMessages.value = _akkuMessages.value + reply
            if (_akkuVoiceReplyEnabled.value && ttsReady) {
                val locale = if (currentLanguage() == AppLanguage.HI) Locale("hi", "IN") else Locale("en", "IN")
                tts?.language = locale
                tts?.speak(reply.text, TextToSpeech.QUEUE_FLUSH, null, reply.id)
            }
            reply.suggestedRoute?.let { _uiEvents.emit(UiEvent.Navigate(it)) }
        }
    }

    fun confirmAkkuAction(messageId: String, action: AkkuPendingAction) {
        viewModelScope.launch {
            _akkuLoading.value = true
            val result = akku.executeConfirmedAction(prefsState.value.accountId, action)
            _akkuLoading.value = false
            _akkuMessages.value = _akkuMessages.value.map {
                if (it.id == messageId) it.copy(pendingAction = null) else it
            } + AkkuChatMessage(
                id = "ACT-RES-${System.currentTimeMillis()}",
                sender = "AKKU",
                text = result
            )
        }
    }

    fun clearAkkuChat() {
        _akkuMessages.value = emptyList()
    }
}
