package com.mgtravels.desktop.data

import com.mgtravels.desktop.platform.DesktopPdfReceiptGenerator
import com.mgtravels.desktop.platform.DesktopPlatformServices
import com.mgtravels.desktop.platform.WindowsLocalBackupStorage
import com.mgtravels.desktop.platform.WindowsPaths
import com.mgtravels.desktop.platform.WindowsSecurePrefs
import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.core.HashUtils
import com.mgtravels.shared.domain.DualBackupCoordinator
import com.mgtravels.shared.domain.DualBackupResult
import com.mgtravels.shared.domain.DualBackupStore
import com.mgtravels.shared.domain.GeneratedExcelReport
import com.mgtravels.shared.domain.ReminderEvaluator
import com.mgtravels.shared.domain.XlsxReportEngine
import com.mgtravels.shared.model.*
import com.mgtravels.shared.remote.AppwriteClient
import com.mgtravels.shared.remote.AppwriteStorageFile
import com.mgtravels.shared.remote.OsmMapsService
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DesktopDualBackupStore(
    private val db: DesktopDatabase,
    private val prefs: WindowsSecurePrefs
) : DualBackupStore {
    override suspend fun getQueueItem(id: String) = db.getBackupQueueItem(id)
    override suspend fun getPendingQueue(accountId: String) = db.getPendingBackupQueueOnce(accountId)
    override suspend fun upsertQueueItem(item: BackupQueueRecord) = db.upsertBackupQueue(item)
    override suspend fun resetRetryableErrors(accountId: String) = db.resetRetryableBackupErrors(accountId)
    override suspend fun getCloudUploadedHash(periodKey: String) = prefs.getCloudUploadedHash(periodKey)
    override suspend fun recordCloudUploadedHash(periodKey: String, sha256: String) = prefs.recordCloudUploadedHash(periodKey, sha256)
    override suspend fun getLocalSavedHash(periodKey: String) = prefs.getLocalSavedHash(periodKey)
    override suspend fun recordLocalSavedHash(periodKey: String, sha256: String) = prefs.recordLocalSavedHash(periodKey, sha256)
    override suspend fun setLocalBackupStatus(status: String, message: String, timeMillis: Long?) =
        prefs.setLocalBackupStatus(status, message, timeMillis)
    override suspend fun setCloudBackupStatus(status: String, message: String, timeMillis: Long?) =
        prefs.setCloudBackupStatus(status, message, timeMillis)
    override suspend fun insertBackupHistory(entry: BackupHistoryRecord) = db.upsertBackupHistory(entry)
    override suspend fun markReportUploaded(accountId: String, periodKey: String, remoteFileId: String) {
        val existing = db.findReport(accountId, "DAILY", periodKey) ?: return
        db.upsertReportHistory(
            existing.copy(
                uploadStatus = "UPLOADED",
                remoteFileId = remoteFileId,
                storageLocation = "APPWRITE_AND_LOCAL"
            )
        )
    }
}

class DesktopRepository(
    private val db: DesktopDatabase = DesktopDatabase(),
    val prefs: WindowsSecurePrefs = WindowsSecurePrefs(),
    val appwrite: AppwriteClient = AppwriteClient(),
    val osm: OsmMapsService = OsmMapsService(),
    private val localBackupStorage: LocalBackupStorage = WindowsLocalBackupStorage(),
    private val networkCheck: () -> Boolean = {
        DesktopPlatformServices.isNetworkAvailable(prefs.currentState().appwriteEndpoint)
    },
    private val stagingReportsDir: File = WindowsPaths.stagingReportsDir(),
    private val receiptsDir: File = WindowsPaths.receiptsDir()
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val driverAdapter = moshi.adapter(DriverRecord::class.java)
    private val vehicleAdapter = moshi.adapter(VehicleRecord::class.java)
    private val bookingAdapter = moshi.adapter(BookingRecord::class.java)
    private val paymentAdapter = moshi.adapter(BookingPaymentRecord::class.java)

    private val dualBackupCoordinator by lazy {
        DualBackupCoordinator(
            stagingReportsDir = stagingReportsDir,
            localBackupStorage = localBackupStorage,
            appwrite = appwrite,
            store = DesktopDualBackupStore(db, prefs)
        )
    }

    private val schedulerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var schedulerJob: Job? = null

    private val _syncState = MutableStateFlow("Idle")
    val syncState: StateFlow<String> = _syncState.asStateFlow()

    private val _conflicts = MutableStateFlow<List<SyncConflict>>(emptyList())
    val conflicts: StateFlow<List<SyncConflict>> = _conflicts.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    val prefsFlow = prefs.stateFlow

    fun observeBookings(accountId: String): Flow<List<BookingRecord>> = db.observeBookings(accountId)
    fun observeDrivers(accountId: String): Flow<List<DriverRecord>> = db.observeDrivers(accountId)
    fun observeVehicles(accountId: String): Flow<List<VehicleRecord>> = db.observeVehicles(accountId)
    fun observePayments(accountId: String): Flow<List<BookingPaymentRecord>> = db.observePayments(accountId)
    fun observeStatusHistory(accountId: String): Flow<List<BookingStatusHistoryRecord>> = db.observeStatusHistory(accountId)
    fun observeNotifications(accountId: String): Flow<List<NotificationRecord>> = db.observeNotifications(accountId)
    fun observeBackups(accountId: String): Flow<List<BackupHistoryRecord>> = db.observeBackups(accountId)
    fun observeReports(accountId: String): Flow<List<ReportHistoryRecord>> = db.observeReports(accountId)
    fun observeSettings(accountId: String): Flow<AppSettingsRecord?> = db.observeSettings(accountId)
    fun observeSyncHistory(accountId: String): Flow<List<SyncHistoryRecord>> = db.observeSyncHistory(accountId)
    fun observePendingOps(accountId: String): Flow<List<PendingSyncOpRecord>> = db.observePendingOps(accountId)
    fun observeSessions(accountId: String): Flow<List<AuthSessionRecord>> = db.observeSessions(accountId)

    fun startBackgroundScheduler() {
        if (schedulerJob?.isActive == true) return
        schedulerJob = schedulerScope.launch {
            while (isActive) {
                runCatching {
                    val state = prefs.currentState()
                    if (state.isLoggedIn && state.accountId.isNotBlank()) {
                        scanRemindersNow(state.accountId)
                        if (networkCheck() && state.appwriteProjectId.isNotBlank() && state.authMode == "APPWRITE") {
                            syncAll()
                            if (state.autoCloudBackup && db.getPendingBackupQueueOnce(state.accountId).isNotEmpty()) {
                                retryCloudBackups(state.accountId)
                            }
                        }
                    }
                }
                delay(5 * 60 * 1000L) // Every 5 minutes on desktop
            }
        }
    }

    fun stopBackgroundScheduler() {
        schedulerJob?.cancel()
        schedulerJob = null
    }

    // ==================== AUTHENTICATION & SESSIONS ====================

    suspend fun signUp(
        username: String,
        email: String,
        password: String,
        displayName: String,
        useOfflineVaultIfNoProject: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        val deviceId = prefs.getOrCreateDeviceId()
        val deviceName = DesktopPlatformServices.deviceName()

        if (state.appwriteProjectId.isNotBlank() && networkCheck()) {
            val res = appwrite.createAccountAndLogin(
                endpoint = state.appwriteEndpoint,
                projectId = state.appwriteProjectId,
                email = email,
                password = password,
                name = displayName.ifBlank { username }
            )
            return@withContext res.map { auth ->
                persistLocalAuth(
                    accountId = auth.userId,
                    username = username.ifBlank { auth.email.substringBefore("@") },
                    email = auth.email,
                    displayName = auth.name,
                    passwordHash = "",
                    sessionId = auth.sessionId,
                    sessionSecret = auth.sessionSecret,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    authMode = "APPWRITE"
                )
                "Signed up & connected to Appwrite Cloud"
            }
        }

        if (!useOfflineVaultIfNoProject) {
            return@withContext Result.failure(IllegalStateException("Appwrite Project ID is not configured."))
        }

        val existing = db.findAccountByIdentifier(email.ifBlank { username })
        if (existing != null) {
            return@withContext Result.failure(IllegalStateException("An account with that username or email already exists on this PC."))
        }

        val accId = "ACC-${UUID.randomUUID().toString().take(12)}"
        val sessionId = "SES-${UUID.randomUUID().toString().take(10)}"
        val hash = HashUtils.sha256Hex("MG_SALT::$username::$password")
        persistLocalAuth(
            accountId = accId,
            username = username.trim(),
            email = email.trim().ifBlank { "$username@offline.mgtravels" },
            displayName = displayName.ifBlank { username },
            passwordHash = hash,
            sessionId = sessionId,
            sessionSecret = sessionId,
            deviceId = deviceId,
            deviceName = deviceName,
            authMode = "OFFLINE_VAULT"
        )
        Result.success("Account created locally. Configure Appwrite Project ID in Settings to sync across Android & Windows.")
    }

    suspend fun login(identifier: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        val deviceId = prefs.getOrCreateDeviceId()
        val deviceName = DesktopPlatformServices.deviceName()

        if (state.appwriteProjectId.isNotBlank() && networkCheck()) {
            val emailToUse = if (identifier.contains("@")) {
                identifier
            } else {
                db.findAccountByIdentifier(identifier)?.email ?: identifier
            }
            val res = appwrite.loginWithEmail(
                endpoint = state.appwriteEndpoint,
                projectId = state.appwriteProjectId,
                email = emailToUse,
                password = password
            )
            return@withContext res.map { auth ->
                persistLocalAuth(
                    accountId = auth.userId,
                    username = identifier.substringBefore("@"),
                    email = auth.email,
                    displayName = auth.name,
                    passwordHash = "",
                    sessionId = auth.sessionId,
                    sessionSecret = auth.sessionSecret,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    authMode = "APPWRITE"
                )
                syncAll()
                "Logged in to Appwrite Cloud"
            }
        }

        val localAcc = db.findAccountByIdentifier(identifier.trim())
            ?: return@withContext Result.failure(
                IllegalStateException(
                    if (state.appwriteProjectId.isBlank()) {
                        "No local account found. Create an account or configure Appwrite Project ID first."
                    } else {
                        "Network unavailable and no cached account matches '$identifier'."
                    }
                )
            )
        val expectedHash = HashUtils.sha256Hex("MG_SALT::${localAcc.username}::$password")
        val altHash = HashUtils.sha256Hex("MG_SALT::${localAcc.email}::$password")
        if (localAcc.passwordHash.isNotBlank() && localAcc.passwordHash != expectedHash && localAcc.passwordHash != altHash) {
            return@withContext Result.failure(IllegalStateException("Invalid username or password."))
        }
        val sessionId = "SES-${UUID.randomUUID().toString().take(10)}"
        persistLocalAuth(
            accountId = localAcc.id,
            username = localAcc.username,
            email = localAcc.email,
            displayName = localAcc.displayName,
            passwordHash = localAcc.passwordHash,
            sessionId = sessionId,
            sessionSecret = sessionId,
            deviceId = deviceId,
            deviceName = deviceName,
            authMode = "OFFLINE_VAULT"
        )
        Result.success("Signed in with persistent Windows session")
    }

    private fun persistLocalAuth(
        accountId: String,
        username: String,
        email: String,
        displayName: String,
        passwordHash: String,
        sessionId: String,
        sessionSecret: String,
        deviceId: String,
        deviceName: String,
        authMode: String
    ) {
        val osDesc = DesktopPlatformServices.osDescription()
        db.upsertAccount(
            AccountRecord(
                id = accountId,
                username = username,
                email = email,
                displayName = displayName,
                passwordHash = passwordHash
            )
        )
        db.upsertDevice(
            DeviceRecord(
                id = deviceId,
                accountId = accountId,
                deviceName = deviceName,
                osType = "Windows",
                osVersion = osDesc,
                lastActiveAt = System.currentTimeMillis(),
                isCurrentDevice = true
            )
        )
        db.upsertSession(
            AuthSessionRecord(
                id = sessionId,
                accountId = accountId,
                deviceId = deviceId,
                deviceName = deviceName,
                platform = osDesc,
                isCurrent = true
            )
        )
        if (db.getSettingsOnce(accountId) == null) {
            db.upsertSettings(AppSettingsRecord(accountId = accountId))
        }
        prefs.saveSession(accountId, username, email, displayName, sessionId, sessionSecret, authMode)
    }

    suspend fun requestPasswordRecovery(email: String): Result<String> {
        val state = prefs.currentState()
        if (state.appwriteProjectId.isBlank()) {
            return Result.failure(IllegalStateException("Configure Appwrite Project ID to send cloud password recovery emails."))
        }
        return appwrite.sendPasswordRecovery(state.appwriteEndpoint, state.appwriteProjectId, email)
            .map { "Password recovery link sent to $email via Appwrite." }
    }

    suspend fun logoutCurrentDevice() = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank() && state.currentSessionId.isNotBlank()) {
            runCatching {
                appwrite.deleteSession(state.appwriteEndpoint, state.appwriteProjectId, token, state.currentSessionId)
            }
        }
        if (state.currentSessionId.isNotBlank()) {
            db.revokeSession(state.currentSessionId)
        }
        prefs.clearSession()
    }

    suspend fun refreshActiveSessions(): Result<List<AuthSessionRecord>> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank() && networkCheck()) {
            val res = appwrite.listSessions(state.appwriteEndpoint, state.appwriteProjectId, token)
            res.getOrNull()?.forEach { rs ->
                db.upsertSession(
                    AuthSessionRecord(
                        id = rs.id,
                        accountId = state.accountId,
                        deviceId = rs.id,
                        deviceName = "${rs.deviceName} (${rs.osName})".trim(),
                        platform = "${rs.osName} ${rs.clientName}".trim(),
                        ipAddress = rs.ip,
                        isCurrent = rs.current
                    )
                )
            }
        }
        Result.success(db.getSessionsOnce(state.accountId))
    }

    suspend fun revokeSession(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank()) {
            appwrite.deleteSession(state.appwriteEndpoint, state.appwriteProjectId, token, sessionId)
        }
        db.revokeSession(sessionId)
        if (sessionId == state.currentSessionId) {
            prefs.clearSession()
        }
        Result.success(Unit)
    }

    suspend fun revokeAllSessions(): Result<Unit> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank()) {
            appwrite.deleteAllSessions(state.appwriteEndpoint, state.appwriteProjectId, token)
        }
        db.revokeAllSessions(state.accountId)
        prefs.clearSession()
        Result.success(Unit)
    }

    // ==================== BOOKING, DRIVER, VEHICLE, PAYMENT CRUD ====================

    suspend fun findScheduleConflicts(
        accountId: String,
        journeyDate: String,
        driverId: String,
        vehicleId: String,
        excludeBookingId: String? = null
    ): Pair<BookingRecord?, BookingRecord?> = withContext(Dispatchers.IO) {
        val activeOnDate = db.getBookingsOnce(accountId).filter {
            it.id != excludeBookingId &&
                it.journeyDate == journeyDate &&
                (it.bookingStatus == "Confirmed" || it.bookingStatus == "Ongoing")
        }
        val driverConflict = if (driverId.isNotBlank()) activeOnDate.firstOrNull { it.driverId == driverId } else null
        val vehicleConflict = if (vehicleId.isNotBlank()) activeOnDate.firstOrNull { it.vehicleId == vehicleId } else null
        driverConflict to vehicleConflict
    }

    suspend fun saveBooking(booking: BookingRecord, statusNote: String = ""): BookingRecord = withContext(Dispatchers.IO) {
        val existing = db.getBookingById(booking.id)
        val nextVersion = (existing?.version ?: 0) + 1
        val now = System.currentTimeMillis()

        val code = booking.bookingCode.ifBlank {
            val count = db.countAllBookings(booking.accountId)
            "BK-${1001 + count}"
        }
        val computedTotal = (booking.baseCharges + booking.tollCharges + booking.driverCharges +
            booking.nightCharges + booking.parkingCharges + booking.extraCharges - booking.discount)
            .coerceAtLeast(0.0)
        val computedRemaining = (computedTotal - booking.advancePayment).coerceAtLeast(0.0)
        val payStatus = when {
            computedTotal > 0 && computedRemaining <= 0.01 -> "Fully Received"
            booking.advancePayment > 0.0 -> "Partially Paid"
            else -> "Pending"
        }

        val toSave = booking.copy(
            bookingCode = code,
            totalAmount = computedTotal,
            remainingAmount = computedRemaining,
            paymentStatus = payStatus,
            updatedAt = now,
            version = nextVersion,
            syncStatus = "PENDING_UPLOAD"
        )
        db.upsertBooking(toSave)

        if (existing == null && toSave.advancePayment > 0) {
            val p = BookingPaymentRecord(
                id = "PAY-${UUID.randomUUID().toString().take(10)}",
                accountId = toSave.accountId,
                bookingId = toSave.id,
                bookingCode = toSave.bookingCode,
                amount = toSave.advancePayment,
                paymentType = if (computedRemaining <= 0.01) "Full" else "Advance",
                paymentDate = toSave.bookingDate,
                paymentTime = DateTimeUtils.currentTime12String(),
                paymentMethod = "UPI",
                notes = "Initial booking payment"
            )
            db.upsertPayment(p)
            queueOp(toSave.accountId, "booking_payments", p.id, "UPSERT", paymentAdapter.toJson(p), p.version)
        }

        if (existing == null || existing.bookingStatus != toSave.bookingStatus) {
            db.insertStatusHistory(
                BookingStatusHistoryRecord(
                    id = "HIS-${UUID.randomUUID().toString().take(10)}",
                    accountId = toSave.accountId,
                    bookingId = toSave.id,
                    oldStatus = existing?.bookingStatus ?: "New",
                    newStatus = toSave.bookingStatus,
                    note = statusNote.ifBlank { "Updated on Windows Desktop" },
                    changedByDevice = DesktopPlatformServices.deviceName()
                )
            )
        }

        queueOp(toSave.accountId, "bookings", toSave.id, "UPSERT", bookingAdapter.toJson(toSave), toSave.version)

        val impactedDates = listOfNotNull(
            toSave.journeyDate.takeIf { it.isNotBlank() },
            existing?.journeyDate?.takeIf { it.isNotBlank() && it != toSave.journeyDate }
        )
        triggerDualBackupForDates(toSave.accountId, impactedDates, forceSave = false)
        regenerateReportsForDate(toSave.accountId, toSave.journeyDate)
        tryBackgroundSync()
        toSave
    }

    suspend fun deleteBooking(booking: BookingRecord) = withContext(Dispatchers.IO) {
        val deleted = booking.copy(
            isDeleted = true,
            updatedAt = System.currentTimeMillis(),
            version = booking.version + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.upsertBooking(deleted)
        queueOp(deleted.accountId, "bookings", deleted.id, "UPSERT", bookingAdapter.toJson(deleted), deleted.version)
        if (deleted.journeyDate.isNotBlank()) {
            triggerDualBackupForDates(deleted.accountId, listOf(deleted.journeyDate), forceSave = false)
        }
        tryBackgroundSync()
    }

    suspend fun addBookingPayment(
        booking: BookingRecord,
        amount: Double,
        paymentType: String,
        paymentMethod: String,
        notes: String
    ): BookingRecord = withContext(Dispatchers.IO) {
        val payment = BookingPaymentRecord(
            id = "PAY-${UUID.randomUUID().toString().take(10)}",
            accountId = booking.accountId,
            bookingId = booking.id,
            bookingCode = booking.bookingCode,
            amount = amount,
            paymentType = paymentType,
            paymentDate = DateTimeUtils.todayDateString(),
            paymentTime = DateTimeUtils.currentTime12String(),
            paymentMethod = paymentMethod,
            notes = notes
        )
        db.upsertPayment(payment)
        queueOp(booking.accountId, "booking_payments", payment.id, "UPSERT", paymentAdapter.toJson(payment), payment.version)

        val newPaid = (booking.advancePayment + amount).coerceAtMost(booking.totalAmount)
        val updated = booking.copy(advancePayment = newPaid)
        saveBooking(updated, statusNote = "Recorded payment ${DateTimeUtils.formatInr(amount)} ($paymentMethod)")
    }

    suspend fun saveDriver(driver: DriverRecord): DriverRecord = withContext(Dispatchers.IO) {
        val existing = db.getDriverById(driver.id)
        val saved = driver.copy(
            updatedAt = System.currentTimeMillis(),
            version = (existing?.version ?: 0) + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.upsertDriver(saved)
        queueOp(saved.accountId, "drivers", saved.id, "UPSERT", driverAdapter.toJson(saved), saved.version)
        tryBackgroundSync()
        saved
    }

    suspend fun archiveDriver(driver: DriverRecord) = withContext(Dispatchers.IO) {
        saveDriver(driver.copy(isArchived = true))
    }

    suspend fun saveVehicle(vehicle: VehicleRecord): VehicleRecord = withContext(Dispatchers.IO) {
        val existing = db.getVehicleById(vehicle.id)
        val saved = vehicle.copy(
            updatedAt = System.currentTimeMillis(),
            version = (existing?.version ?: 0) + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.upsertVehicle(saved)
        queueOp(saved.accountId, "vehicles", saved.id, "UPSERT", vehicleAdapter.toJson(saved), saved.version)
        tryBackgroundSync()
        saved
    }

    suspend fun archiveVehicle(vehicle: VehicleRecord) = withContext(Dispatchers.IO) {
        saveVehicle(vehicle.copy(isArchived = true))
    }

    fun markAllNotificationsRead(accountId: String) = db.markAllNotificationsRead(accountId)

    fun logWhatsAppMessage(entry: WhatsAppMessageRecord) = db.insertWhatsAppLog(entry)

    fun saveSettings(settings: AppSettingsRecord) {
        db.upsertSettings(
            settings.copy(
                updatedAt = System.currentTimeMillis(),
                version = settings.version + 1,
                syncStatus = "PENDING_UPLOAD"
            )
        )
    }

    fun scanRemindersNow(accountId: String) {
        val state = prefs.currentState()
        val existingIds = db.getNotificationsOnce(accountId).map { it.id }.toSet()
        val created = ReminderEvaluator.evaluateReminders(
            accountId = accountId,
            bookings = db.getBookingsOnce(accountId),
            drivers = db.getDriversOnce(accountId),
            vehicles = db.getVehiclesOnce(accountId),
            existingNotificationIds = existingIds,
            reminderHoursBefore = state.reminderHoursBefore,
            expiryThresholdDays = state.expiryReminderDays,
            includeSummary = state.dailySummaryNotifications
        )
        created.forEach { n ->
            db.upsertNotification(n)
            DesktopPlatformServices.showDesktopNotification(n.title, n.message)
        }
    }

    private fun queueOp(
        accountId: String,
        collection: String,
        recordId: String,
        operation: String,
        payloadJson: String,
        localVersion: Int
    ) {
        db.upsertPendingOp(
            PendingSyncOpRecord(
                id = "${collection}_$recordId",
                accountId = accountId,
                collectionName = collection,
                recordId = recordId,
                operation = operation,
                payloadJson = payloadJson,
                localVersion = localVersion
            )
        )
    }

    private suspend fun tryBackgroundSync() {
        val state = prefs.currentState()
        if (state.isLoggedIn && state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && networkCheck()) {
            syncAll()
        }
    }

    // ==================== TWO-WAY APPWRITE CLOUD SYNC ====================

    suspend fun syncAll(): Result<String> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        if (!state.isLoggedIn || state.accountId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Not logged in"))
        }
        if (state.appwriteProjectId.isBlank()) {
            _syncState.value = "Local SQLite Cache (Appwrite Project ID not set)"
            return@withContext Result.success("Operating locally in SQLite. Configure Appwrite Project ID in Settings to sync across Android & Windows.")
        }
        if (!networkCheck()) {
            _syncState.value = "Offline — Changes queued"
            db.insertSyncHistory(
                SyncHistoryRecord(
                    id = "SYNC-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    direction = "TWO_WAY",
                    status = "OFFLINE",
                    message = "Device offline; changes saved in SQLite queue and will sync when internet returns."
                )
            )
            return@withContext Result.failure(IllegalStateException("Internet unavailable. Changes queued locally."))
        }

        val token = prefs.getDecryptedSessionToken()
        if (state.authMode != "APPWRITE" || token.isBlank() || token.startsWith("SES-")) {
            _syncState.value = "Appwrite sign-in required"
            return@withContext Result.failure(IllegalStateException("Appwrite session expired or offline-only. Sign out and sign in with your Appwrite account."))
        }

        _syncState.value = "Syncing..."
        var uploaded = 0
        var downloaded = 0
        val detectedConflicts = mutableListOf<SyncConflict>()

        runCatching {
            val pending = db.getPendingOpsOnce(state.accountId)
            for (op in pending) {
                val res = appwrite.upsertDocument(
                    endpoint = state.appwriteEndpoint,
                    projectId = state.appwriteProjectId,
                    databaseId = state.appwriteDatabaseId,
                    collectionId = op.collectionName,
                    documentId = op.recordId,
                    accountId = state.accountId,
                    dataJson = op.payloadJson,
                    sessionSecret = token
                )
                if (res.isSuccess) {
                    db.deletePendingOp(op.id)
                    uploaded++
                }
            }

            val pendingIds = db.getPendingOpsOnce(state.accountId)
                .map { "${it.collectionName}_${it.recordId}" }.toSet()

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "bookings", token)
                .getOrNull()?.forEach { doc ->
                    val remoteJson = doc.toJsonString()
                    val remote = bookingAdapter.fromJson(remoteJson)
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.getBookingById(remote.id)
                        if (local == null) {
                            db.upsertBooking(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        } else if ("bookings_${remote.id}" in pendingIds && remote.version >= local.version && remote.updatedAt != local.updatedAt) {
                            detectedConflicts.add(
                                SyncConflict(
                                    id = "CONF-bookings-${remote.id}",
                                    collection = "bookings",
                                    recordId = remote.id,
                                    title = "Booking ${remote.bookingCode} (${remote.customerName})",
                                    localSummary = "v${local.version} • ${local.bookingStatus} • ${DateTimeUtils.formatInr(local.totalAmount)}",
                                    remoteSummary = "v${remote.version} • ${remote.bookingStatus} • ${DateTimeUtils.formatInr(remote.totalAmount)}",
                                    localVersion = local.version,
                                    remoteVersion = remote.version,
                                    remoteJsonString = remoteJson
                                )
                            )
                        } else if (remote.version > local.version || remote.updatedAt > local.updatedAt) {
                            db.upsertBooking(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "drivers", token)
                .getOrNull()?.forEach { doc ->
                    val remote = driverAdapter.fromJson(doc.toJsonString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.getDriverById(remote.id)
                        if (local == null || remote.version > local.version) {
                            db.upsertDriver(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "vehicles", token)
                .getOrNull()?.forEach { doc ->
                    val remote = vehicleAdapter.fromJson(doc.toJsonString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.getVehicleById(remote.id)
                        if (local == null || remote.version > local.version) {
                            db.upsertVehicle(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "booking_payments", token)
                .getOrNull()?.forEach { doc ->
                    val remote = paymentAdapter.fromJson(doc.toJsonString())
                    if (remote != null && remote.accountId == state.accountId) {
                        db.upsertPayment(remote.copy(syncStatus = "SYNCED"))
                        downloaded++
                    }
                }

            _conflicts.value = detectedConflicts
            val now = System.currentTimeMillis()
            prefs.updateLastSyncTime(now)
            val statusStr = if (detectedConflicts.isEmpty()) "SUCCESS" else "CONFLICT"
            _syncState.value = if (detectedConflicts.isEmpty()) "Synced" else "${detectedConflicts.size} conflict(s) detected"

            db.insertSyncHistory(
                SyncHistoryRecord(
                    id = "SYNC-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    direction = "TWO_WAY",
                    status = statusStr,
                    uploadedCount = uploaded,
                    downloadedCount = downloaded,
                    conflictCount = detectedConflicts.size,
                    message = "Uploaded $uploaded, downloaded $downloaded records.",
                    syncedAt = now
                )
            )
            "Synced: ↑$uploaded uploaded, ↓$downloaded downloaded"
        }.onFailure { err ->
            _syncState.value = "Sync Error: ${err.message}"
            db.insertSyncHistory(
                SyncHistoryRecord(
                    id = "SYNC-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    direction = "TWO_WAY",
                    status = "ERROR",
                    message = err.message ?: "Unknown sync error"
                )
            )
        }
    }

    suspend fun resolveConflict(conflict: SyncConflict, keepServerVersion: Boolean) = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        if (keepServerVersion) {
            if (conflict.collection == "bookings") {
                bookingAdapter.fromJson(conflict.remoteJsonString)?.let { remote ->
                    db.upsertBooking(remote.copy(syncStatus = "SYNCED"))
                }
            }
            db.deletePendingOp("${conflict.collection}_${conflict.recordId}")
        } else {
            if (conflict.collection == "bookings") {
                db.getBookingById(conflict.recordId)?.let { local ->
                    val bumped = local.copy(version = conflict.remoteVersion + 1, updatedAt = System.currentTimeMillis())
                    db.upsertBooking(bumped)
                    queueOp(state.accountId, "bookings", bumped.id, "UPSERT", bookingAdapter.toJson(bumped), bumped.version)
                }
            }
        }
        _conflicts.value = _conflicts.value.filterNot { it.id == conflict.id }
    }

    // ==================== EXCEL REPORTS, PDF RECEIPTS & DUAL BACKUPS ====================

    suspend fun generateReportForPeriod(
        accountId: String,
        periodType: String,
        periodKey: String,
        customStartDate: String = "",
        customEndDate: String = "",
        saveToLocalDocuments: Boolean = true,
        uploadToAppwrite: Boolean = true
    ): GeneratedExcelReport = withContext(Dispatchers.IO) {
        val all = db.getBookingsOnce(accountId)
        val filtered = XlsxReportEngine.filterBookingsForPeriod(all, periodType, periodKey, customStartDate, customEndDate)
        val effectiveKey = if (periodType == "CUSTOM_RANGE" && customStartDate.isNotBlank() && customEndDate.isNotBlank()) {
            "${customStartDate}_to_${customEndDate}"
        } else {
            periodKey
        }

        val generated = XlsxReportEngine.generateReportToDir(stagingReportsDir, periodType, effectiveKey, filtered)
        val existing = db.findReport(accountId, periodType, effectiveKey)
        var uploadStatus = "LOCAL_ONLY"
        var remoteFileId = existing?.remoteFileId.orEmpty()
        var storageLocation = "LOCAL_DESKTOP"

        val state = prefs.currentState()
        val bytes = generated.file.readBytes()

        if (saveToLocalDocuments) {
            val dateRef = customStartDate.ifBlank {
                if (periodKey.length == 10) periodKey else DateTimeUtils.todayDateString()
            }
            localBackupStorage.saveXlsxBackup(
                dateKey = dateRef,
                preferredFileName = generated.fileName,
                bytes = bytes,
                customRootDir = state.customBackupDir
            )
        }

        val token = prefs.getDecryptedSessionToken()
        if (uploadToAppwrite &&
            state.authMode == "APPWRITE" &&
            state.appwriteProjectId.isNotBlank() &&
            token.isNotBlank() &&
            !token.startsWith("SES-") &&
            networkCheck()
        ) {
            val (year, month) = DateTimeUtils.yearAndMonthFolderParts(
                if (periodKey.length == 10) periodKey else DateTimeUtils.todayDateString()
            )
            val stamp = DateTimeUtils.currentTime12String().replace(":", "").replace(" ", "")
            val remotePath = "${AppwriteClient.APPWRITE_EXCEL_ROOT}/$year/$month/Reports/${generated.fileName.removeSuffix(".xlsx")}_$stamp.xlsx"
            val uploadRes = appwrite.uploadStorageFile(
                endpoint = state.appwriteEndpoint,
                projectId = state.appwriteProjectId,
                bucketId = state.appwriteBucketId.ifBlank { AppwriteClient.DEFAULT_BUCKET_ID },
                fileName = remotePath,
                bytes = bytes,
                accountId = accountId,
                sessionSecret = token,
                mimeType = AppwriteClient.XLSX_MIME
            )
            if (uploadRes.isSuccess) {
                uploadStatus = "UPLOADED"
                remoteFileId = uploadRes.getOrNull()?.id.orEmpty()
                storageLocation = "APPWRITE_AND_LOCAL"
            } else {
                uploadStatus = "PENDING_RETRY"
            }
        }

        db.upsertReportHistory(
            ReportHistoryRecord(
                id = existing?.id ?: "REP-${periodType}_$effectiveKey",
                accountId = accountId,
                fileName = generated.fileName,
                periodType = periodType,
                periodKey = effectiveKey,
                localFilePath = generated.file.absolutePath,
                remoteFileId = remoteFileId,
                storageLocation = storageLocation,
                bookingCount = generated.bookingCount,
                totalRevenue = generated.totalRevenue,
                totalReceived = generated.totalReceived,
                totalPending = generated.totalPending,
                uploadStatus = uploadStatus,
                generatedAt = System.currentTimeMillis(),
                version = (existing?.version ?: 0) + 1
            )
        )
        generated
    }

    private suspend fun regenerateReportsForDate(accountId: String, journeyDate: String) {
        generateReportForPeriod(accountId, "DAILY", journeyDate, saveToLocalDocuments = false, uploadToAppwrite = false)
        generateReportForPeriod(accountId, "MONTHLY", DateTimeUtils.monthYearKey(journeyDate), saveToLocalDocuments = false, uploadToAppwrite = false)
        generateReportForPeriod(accountId, "YEARLY", DateTimeUtils.yearKey(journeyDate), saveToLocalDocuments = false, uploadToAppwrite = false)
    }

    suspend fun generateAndUploadReceipt(booking: BookingRecord, uploadToAppwrite: Boolean): Pair<File, String?> = withContext(Dispatchers.IO) {
        val pdfFile = DesktopPdfReceiptGenerator.generateReceiptPdf(booking, receiptsDir)
        var remoteFileId: String? = null
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (uploadToAppwrite &&
            state.authMode == "APPWRITE" &&
            state.appwriteProjectId.isNotBlank() &&
            token.isNotBlank() &&
            !token.startsWith("SES-") &&
            networkCheck()
        ) {
            val res = appwrite.uploadStorageFile(
                endpoint = state.appwriteEndpoint,
                projectId = state.appwriteProjectId,
                bucketId = state.appwriteBucketId.ifBlank { AppwriteClient.DEFAULT_BUCKET_ID },
                fileName = "MG-TRAVELS-RECEIPTS/${pdfFile.name}",
                bytes = pdfFile.readBytes(),
                accountId = booking.accountId,
                sessionSecret = token,
                mimeType = AppwriteClient.PDF_MIME
            )
            remoteFileId = res.getOrNull()?.id
        }
        pdfFile to remoteFileId
    }

    suspend fun triggerDualBackupForDates(
        accountId: String,
        dateKeys: List<String>,
        forceSave: Boolean = false
    ): DualBackupResult = withContext(Dispatchers.IO) {
        _backupBusy.value = true
        try {
            val state = prefs.currentState()
            val allBookings = db.getBookingsOnce(accountId)
            val token = prefs.getDecryptedSessionToken()
            dualBackupCoordinator.runDualBackupForDates(
                accountId = accountId,
                dateKeys = dateKeys,
                allAccountBookings = allBookings,
                autoLocalEnabled = state.autoLocalBackup,
                autoCloudEnabled = state.autoCloudBackup,
                appwriteEndpoint = state.appwriteEndpoint,
                appwriteProjectId = state.appwriteProjectId,
                appwriteBucketId = state.appwriteBucketId,
                sessionSecret = token,
                isOnline = networkCheck(),
                customRootDir = state.customBackupDir,
                forceSave = forceSave,
                authMode = state.authMode
            )
        } finally {
            _backupBusy.value = false
        }
    }

    suspend fun backupAllDatesNow(accountId: String): DualBackupResult = withContext(Dispatchers.IO) {
        val allBookings = db.getBookingsOnce(accountId)
        val dateKeys = allBookings
            .filter { !it.isDeleted && it.journeyDate.isNotBlank() }
            .map { it.journeyDate }
            .distinct()
            .ifEmpty { listOf(DateTimeUtils.todayDateString()) }
        triggerDualBackupForDates(accountId, dateKeys, forceSave = true)
    }

    suspend fun retryCloudBackups(accountId: String): DualBackupResult = withContext(Dispatchers.IO) {
        _backupBusy.value = true
        try {
            val state = prefs.currentState()
            val token = prefs.getDecryptedSessionToken()
            db.resetRetryableBackupErrors(accountId)
            dualBackupCoordinator.processPendingCloudQueue(
                accountId = accountId,
                appwriteEndpoint = state.appwriteEndpoint,
                appwriteProjectId = state.appwriteProjectId,
                appwriteBucketId = state.appwriteBucketId,
                sessionSecret = token,
                isOnline = networkCheck(),
                authMode = state.authMode
            )
        } finally {
            _backupBusy.value = false
        }
    }

    suspend fun listLocalBackups(): List<LocalBackupFileItem> =
        localBackupStorage.listBackups(prefs.currentState().customBackupDir)

    suspend fun listAppwriteStorageBackups(): Result<List<AppwriteStorageFile>> {
        val state = prefs.currentState()
        if (state.appwriteProjectId.isBlank()) {
            return Result.failure(IllegalStateException("Appwrite Project ID is not configured."))
        }
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode != "APPWRITE" || token.isBlank() || token.startsWith("SES-")) {
            return Result.failure(IllegalStateException("Appwrite Cloud login session required."))
        }
        if (!networkCheck()) {
            return Result.failure(IllegalStateException("Internet unavailable. Reconnect and refresh."))
        }
        val bucketId = state.appwriteBucketId.trim().ifBlank { AppwriteClient.DEFAULT_BUCKET_ID }
        return appwrite.listStorageFiles(
            endpoint = state.appwriteEndpoint,
            projectId = state.appwriteProjectId,
            bucketId = bucketId,
            sessionSecret = token
        ).map { files -> files.filter { AppwriteClient.isExcelBackupFile(it) } }
    }

    suspend fun previewRestoreFromAppwriteFile(remoteFile: AppwriteStorageFile): Result<XlsxRestorePreview> {
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode != "APPWRITE" || state.appwriteProjectId.isBlank() || token.isBlank() || token.startsWith("SES-")) {
            return Result.failure(IllegalStateException("Authenticated Appwrite Cloud session required."))
        }
        return appwrite.downloadStorageFile(
            endpoint = state.appwriteEndpoint,
            projectId = state.appwriteProjectId,
            bucketId = state.appwriteBucketId.ifBlank { AppwriteClient.DEFAULT_BUCKET_ID },
            fileId = remoteFile.id,
            sessionSecret = token
        ).mapCatching { bytes ->
            val parsed = XlsxReportEngine.parseBookingsFromXlsx(bytes, state.accountId).getOrThrow()
            XlsxRestorePreview(
                sourceLabel = "Appwrite Cloud Storage",
                fileName = remoteFile.name,
                remoteFileId = remoteFile.id,
                bookings = parsed,
                totalRevenue = parsed.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
            )
        }
    }

    suspend fun previewRestoreFromLocalItem(item: LocalBackupFileItem): Result<XlsxRestorePreview> {
        val state = prefs.currentState()
        return localBackupStorage.readBackupBytes(item).mapCatching { bytes ->
            val parsed = XlsxReportEngine.parseBookingsFromXlsx(bytes, state.accountId).getOrThrow()
            XlsxRestorePreview(
                sourceLabel = "Windows Documents (${item.folderPath})",
                fileName = item.fileName,
                bookings = parsed,
                totalRevenue = parsed.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
            )
        }
    }

    suspend fun previewRestoreFromFile(file: File): Result<XlsxRestorePreview> = withContext(Dispatchers.IO) {
        val state = prefs.currentState()
        runCatching {
            val parsed = XlsxReportEngine.parseBookingsFromXlsx(file.readBytes(), state.accountId).getOrThrow()
            XlsxRestorePreview(
                sourceLabel = "Selected Windows File",
                fileName = file.name,
                bookings = parsed,
                totalRevenue = parsed.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
            )
        }
    }

    suspend fun downloadRemoteBackupToDesktop(remoteFile: AppwriteStorageFile): Result<LocalBackupWriteResult> {
        val state = prefs.currentState()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode != "APPWRITE" || state.appwriteProjectId.isBlank() || token.isBlank() || token.startsWith("SES-")) {
            return Result.failure(IllegalStateException("Authenticated Appwrite Cloud session required."))
        }
        return appwrite.downloadStorageFile(
            endpoint = state.appwriteEndpoint,
            projectId = state.appwriteProjectId,
            bucketId = state.appwriteBucketId.ifBlank { AppwriteClient.DEFAULT_BUCKET_ID },
            fileId = remoteFile.id,
            sessionSecret = token
        ).mapCatching { bytes ->
            val shortName = remoteFile.name.substringAfterLast('/')
            val dateCandidate = shortName.removeSuffix(".xlsx").take(10)
            localBackupStorage.saveXlsxBackup(
                dateKey = if (DateTimeUtils.isValidDate(dateCandidate)) dateCandidate else DateTimeUtils.todayDateString(),
                preferredFileName = shortName.ifBlank { "restored_backup.xlsx" },
                bytes = bytes,
                customRootDir = state.customBackupDir
            ).getOrThrow()
        }
    }

    suspend fun confirmRestoreXlsx(preview: XlsxRestorePreview): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val state = prefs.currentState()
            val targetAcc = state.accountId
            var insertedOrUpdated = 0
            for (b in preview.bookings) {
                val existingByCode = db.getBookingByCode(targetAcc, b.bookingCode)
                val finalRecord = if (existingByCode != null) {
                    b.copy(
                        id = existingByCode.id,
                        accountId = targetAcc,
                        version = existingByCode.version + 1,
                        updatedAt = System.currentTimeMillis(),
                        syncStatus = "PENDING_UPLOAD"
                    )
                } else {
                    b.copy(accountId = targetAcc, syncStatus = "PENDING_UPLOAD")
                }
                db.upsertBooking(finalRecord)
                queueOp(targetAcc, "bookings", finalRecord.id, "UPSERT", bookingAdapter.toJson(finalRecord), finalRecord.version)
                insertedOrUpdated++
            }

            db.upsertBackupHistory(
                BackupHistoryRecord(
                    id = "RST-${UUID.randomUUID().toString().take(8)}",
                    accountId = targetAcc,
                    fileName = preview.fileName,
                    remoteFileId = preview.remoteFileId,
                    storageLocation = preview.sourceLabel,
                    backupType = "RESTORE",
                    sha256Checksum = "XLSX_RESTORED",
                    sizeBytes = 0L,
                    recordCount = insertedOrUpdated,
                    status = "RESTORED"
                )
            )
            tryBackgroundSync()
            "Restored $insertedOrUpdated booking(s) from ${preview.fileName}"
        }
    }
}
