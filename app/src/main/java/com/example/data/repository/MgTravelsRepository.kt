package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.core.KeystoreCryptoManager
import com.example.core.SecurePreferences
import com.example.data.local.*
import com.example.data.remote.*
import com.example.domain.GeneratedExcelReport
import com.example.domain.PdfReceiptGenerator
import com.example.domain.XlsxReportGenerator
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SyncConflict(
    val id: String,
    val collection: String,
    val recordId: String,
    val title: String,
    val localSummary: String,
    val remoteSummary: String,
    val localVersion: Int,
    val remoteVersion: Int,
    val remoteJson: JSONObject
)

data class BackupPreview(
    val driveFileId: String,
    val fileName: String,
    val exportedAt: Long,
    val sha256Verified: Boolean,
    val driverCount: Int,
    val vehicleCount: Int,
    val bookingCount: Int,
    val paymentCount: Int,
    val bundle: FullBackupBundle
)

class MgTravelsRepository(
    private val context: Context,
    private val db: MgTravelsDatabase,
    val prefs: SecurePreferences,
    val appwrite: AppwriteClient,
    val drive: GoogleDriveService,
    val osm: OsmMapsService
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val backupAdapter = moshi.adapter(FullBackupBundle::class.java)
    private val driverAdapter = moshi.adapter(DriverEntity::class.java)
    private val vehicleAdapter = moshi.adapter(VehicleEntity::class.java)
    private val bookingAdapter = moshi.adapter(BookingEntity::class.java)
    private val paymentAdapter = moshi.adapter(BookingPaymentEntity::class.java)

    private val _syncState = MutableStateFlow("Idle")
    val syncState: StateFlow<String> = _syncState.asStateFlow()

    private val _conflicts = MutableStateFlow<List<SyncConflict>>(emptyList())
    val conflicts: StateFlow<List<SyncConflict>> = _conflicts.asStateFlow()

    private val _driveProgress = MutableStateFlow<Float?>(null)
    val driveProgress: StateFlow<Float?> = _driveProgress.asStateFlow()

    val prefsFlow: Flow<AppPreferencesState> = prefs.stateFlow

    fun observeBookings(accountId: String) = db.bookingDao().observeAll(accountId)
    fun observeDrivers(accountId: String) = db.driverDao().observeAll(accountId)
    fun observeVehicles(accountId: String) = db.vehicleDao().observeAll(accountId)
    fun observePayments(accountId: String) = db.paymentDao().observeAll(accountId)
    fun observeStatusHistory(accountId: String) = db.statusHistoryDao().observeAll(accountId)
    fun observeNotifications(accountId: String) = db.notificationDao().observeAll(accountId)
    fun observeBackups(accountId: String) = db.backupReportHistoryDao().observeBackups(accountId)
    fun observeReports(accountId: String) = db.backupReportHistoryDao().observeReports(accountId)
    fun observeWhatsAppHistory(accountId: String) = db.whatsAppSettingsSyncDao().observeWhatsAppHistory(accountId)
    fun observeSettings(accountId: String) = db.whatsAppSettingsSyncDao().observeSettings(accountId)
    fun observeSyncHistory(accountId: String) = db.whatsAppSettingsSyncDao().observeSyncHistory(accountId)
    fun observePendingOps(accountId: String) = db.whatsAppSettingsSyncDao().observePendingOps(accountId)
    fun observeSessions(accountId: String) = db.sessionDeviceDao().observeSessions(accountId)
    fun observeDevices(accountId: String) = db.sessionDeviceDao().observeDevices(accountId)

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ==================== AUTHENTICATION & SESSIONS ====================

    suspend fun signUp(
        username: String,
        email: String,
        password: String,
        displayName: String,
        useOfflineVaultIfNoProject: Boolean = true
    ): Result<String> {
        val state = prefs.stateFlow.first()
        val deviceId = prefs.getOrCreateDeviceId()
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        if (state.appwriteProjectId.isNotBlank() && isNetworkAvailable()) {
            val res = appwrite.createAccountAndLogin(
                endpoint = state.appwriteEndpoint,
                projectId = state.appwriteProjectId,
                email = email,
                password = password,
                name = displayName.ifBlank { username }
            )
            return res.map { auth ->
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
            return Result.failure(IllegalStateException("Appwrite Project ID is not configured."))
        }

        val existing = db.accountDao().findByIdentifier(email.ifBlank { username })
        if (existing != null) {
            return Result.failure(IllegalStateException("An account with that username or email already exists on this device."))
        }

        val accId = "ACC-${UUID.randomUUID().toString().take(12)}"
        val sessionId = "SES-${UUID.randomUUID().toString().take(10)}"
        val hash = KeystoreCryptoManager.sha256Hex("MG_SALT::$username::$password")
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
        return Result.success("Account created in local encrypted vault. Configure Appwrite Project ID in Settings to enable multi-device cloud sync.")
    }

    suspend fun login(identifier: String, password: String): Result<String> {
        val state = prefs.stateFlow.first()
        val deviceId = prefs.getOrCreateDeviceId()
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        if (state.appwriteProjectId.isNotBlank() && isNetworkAvailable()) {
            val emailToUse = if (identifier.contains("@")) {
                identifier
            } else {
                db.accountDao().findByIdentifier(identifier)?.email ?: identifier
            }
            val res = appwrite.loginWithEmail(
                endpoint = state.appwriteEndpoint,
                projectId = state.appwriteProjectId,
                email = emailToUse,
                password = password
            )
            return res.map { auth ->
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

        // Check encrypted local vault if offline or Appwrite not configured
        val localAcc = db.accountDao().findByIdentifier(identifier.trim())
            ?: return Result.failure(
                IllegalStateException(
                    if (state.appwriteProjectId.isBlank()) {
                        "No local account found. Tap Create Account or configure Appwrite Server first."
                    } else {
                        "Network unavailable and no cached account matches '$identifier'."
                    }
                )
            )
        val expectedHash = KeystoreCryptoManager.sha256Hex("MG_SALT::${localAcc.username}::$password")
        val altHash = KeystoreCryptoManager.sha256Hex("MG_SALT::${localAcc.email}::$password")
        if (localAcc.passwordHash.isNotBlank() && localAcc.passwordHash != expectedHash && localAcc.passwordHash != altHash) {
            return Result.failure(IllegalStateException("Invalid username or password."))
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
        return Result.success("Signed in with persistent device session")
    }

    private suspend fun persistLocalAuth(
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
        db.accountDao().upsert(
            AccountEntity(
                id = accountId,
                username = username,
                email = email,
                displayName = displayName,
                passwordHash = passwordHash
            )
        )
        db.sessionDeviceDao().upsertDevice(
            DeviceEntity(
                id = deviceId,
                accountId = accountId,
                deviceName = deviceName,
                osType = "Android",
                osVersion = "Android ${Build.VERSION.RELEASE}",
                lastActiveAt = System.currentTimeMillis(),
                isCurrentDevice = true
            )
        )
        db.sessionDeviceDao().upsertSession(
            AuthSessionEntity(
                id = sessionId,
                accountId = accountId,
                deviceId = deviceId,
                deviceName = deviceName,
                platform = "Android ${Build.VERSION.RELEASE}",
                isCurrent = true
            )
        )
        if (db.whatsAppSettingsSyncDao().getSettingsOnce(accountId) == null) {
            db.whatsAppSettingsSyncDao().upsertSettings(AppSettingsEntity(accountId = accountId))
        }
        prefs.saveSession(accountId, username, email, displayName, sessionId, sessionSecret, authMode)
    }

    suspend fun requestPasswordRecovery(email: String): Result<String> {
        val state = prefs.stateFlow.first()
        if (state.appwriteProjectId.isBlank()) {
            return Result.failure(IllegalStateException("Configure Appwrite Project ID to send cloud password recovery emails."))
        }
        return appwrite.sendPasswordRecovery(state.appwriteEndpoint, state.appwriteProjectId, email)
            .map { "Password recovery link sent to $email via Appwrite." }
    }

    suspend fun logoutCurrentDevice() {
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank() && state.currentSessionId.isNotBlank()) {
            runCatching {
                appwrite.deleteSession(state.appwriteEndpoint, state.appwriteProjectId, token, state.currentSessionId)
            }
        }
        if (state.currentSessionId.isNotBlank()) {
            db.sessionDeviceDao().revokeSession(state.currentSessionId)
        }
        prefs.clearSession()
    }

    suspend fun refreshActiveSessions(): Result<List<AuthSessionEntity>> {
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank() && isNetworkAvailable()) {
            val res = appwrite.listSessions(state.appwriteEndpoint, state.appwriteProjectId, token)
            res.getOrNull()?.let { remoteSessions ->
                remoteSessions.forEach { rs ->
                    db.sessionDeviceDao().upsertSession(
                        AuthSessionEntity(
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
        }
        return Result.success(db.sessionDeviceDao().observeSessions(state.accountId).first())
    }

    suspend fun revokeSession(sessionId: String): Result<Unit> {
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank()) {
            appwrite.deleteSession(state.appwriteEndpoint, state.appwriteProjectId, token, sessionId)
        }
        db.sessionDeviceDao().revokeSession(sessionId)
        if (sessionId == state.currentSessionId) {
            prefs.clearSession()
        }
        return Result.success(Unit)
    }

    suspend fun revokeAllSessions(): Result<Unit> {
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && token.isNotBlank()) {
            appwrite.deleteAllSessions(state.appwriteEndpoint, state.appwriteProjectId, token)
        }
        db.sessionDeviceDao().revokeAllForAccount(state.accountId)
        prefs.clearSession()
        return Result.success(Unit)
    }

    // ==================== BOOKING, DRIVER, VEHICLE, PAYMENT CRUD ====================

    suspend fun findScheduleConflicts(
        accountId: String,
        journeyDate: String,
        driverId: String,
        vehicleId: String,
        excludeBookingId: String? = null
    ): Pair<BookingEntity?, BookingEntity?> {
        val activeOnDate = db.bookingDao().getAllOnce(accountId).filter {
            it.id != excludeBookingId &&
                it.journeyDate == journeyDate &&
                (it.bookingStatus == "Confirmed" || it.bookingStatus == "Ongoing")
        }
        val driverConflict = if (driverId.isNotBlank()) activeOnDate.firstOrNull { it.driverId == driverId } else null
        val vehicleConflict = if (vehicleId.isNotBlank()) activeOnDate.firstOrNull { it.vehicleId == vehicleId } else null
        return driverConflict to vehicleConflict
    }

    suspend fun saveBooking(booking: BookingEntity, statusNote: String = ""): BookingEntity {
        val existing = db.bookingDao().getById(booking.id)
        val nextVersion = (existing?.version ?: 0) + 1
        val now = System.currentTimeMillis()

        val code = booking.bookingCode.ifBlank {
            val count = db.bookingDao().countAll(booking.accountId)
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
        db.bookingDao().upsert(toSave)

        // If new booking and advance payment > 0, record initial payment ledger entry
        if (existing == null && toSave.advancePayment > 0) {
            val p = BookingPaymentEntity(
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
            db.paymentDao().upsert(p)
            queueOp(toSave.accountId, "booking_payments", p.id, "UPSERT", paymentAdapter.toJson(p), p.version)
        }

        // Status history timeline
        if (existing == null || existing.bookingStatus != toSave.bookingStatus) {
            val hist = BookingStatusHistoryEntity(
                id = "ST-${UUID.randomUUID().toString().take(10)}",
                accountId = toSave.accountId,
                bookingId = toSave.id,
                oldStatus = existing?.bookingStatus ?: "New",
                newStatus = toSave.bookingStatus,
                note = statusNote.ifBlank { if (existing == null) "Booking created" else "Status updated" },
                changedAt = now,
                changedByDevice = prefs.getOrCreateDeviceId()
            )
            db.statusHistoryDao().upsert(hist)
        }

        queueOp(toSave.accountId, "bookings", toSave.id, "UPSERT", bookingAdapter.toJson(toSave), toSave.version)

        // Auto-regenerate reports for journey date (and old journey date if moved)
        if (existing != null && existing.journeyDate != toSave.journeyDate) {
            regenerateReportsForDate(toSave.accountId, existing.journeyDate, autoUpload = true)
        }
        regenerateReportsForDate(toSave.accountId, toSave.journeyDate, autoUpload = true)
        tryBackgroundSync()
        return toSave
    }

    suspend fun updateBookingStatus(bookingId: String, newStatus: String, note: String = "") {
        val existing = db.bookingDao().getById(bookingId) ?: return
        saveBooking(existing.copy(bookingStatus = newStatus), statusNote = note)
    }

    suspend fun deleteBooking(bookingId: String) {
        val existing = db.bookingDao().getById(bookingId) ?: return
        val deleted = existing.copy(
            isDeleted = true,
            updatedAt = System.currentTimeMillis(),
            version = existing.version + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.bookingDao().upsert(deleted)
        queueOp(deleted.accountId, "bookings", deleted.id, "UPSERT", bookingAdapter.toJson(deleted), deleted.version)
        regenerateReportsForDate(deleted.accountId, deleted.journeyDate, autoUpload = true)
        tryBackgroundSync()
    }

    suspend fun addPayment(
        accountId: String,
        bookingId: String,
        amount: Double,
        paymentType: String,
        method: String,
        notes: String
    ): BookingEntity? {
        val booking = db.bookingDao().getById(bookingId) ?: return null
        val payment = BookingPaymentEntity(
            id = "PAY-${UUID.randomUUID().toString().take(10)}",
            accountId = accountId,
            bookingId = bookingId,
            bookingCode = booking.bookingCode,
            amount = amount,
            paymentType = paymentType,
            paymentDate = DateTimeUtils.todayDateString(),
            paymentTime = DateTimeUtils.currentTime12String(),
            paymentMethod = method,
            notes = notes
        )
        db.paymentDao().upsert(payment)
        queueOp(accountId, "booking_payments", payment.id, "UPSERT", paymentAdapter.toJson(payment), payment.version)

        val newPaid = booking.advancePayment + amount
        return saveBooking(booking.copy(advancePayment = newPaid), statusNote = "Payment received: ${DateTimeUtils.formatInr(amount)} ($method)")
    }

    suspend fun saveDriver(driver: DriverEntity) {
        val existing = db.driverDao().getById(driver.id)
        val toSave = driver.copy(
            updatedAt = System.currentTimeMillis(),
            version = (existing?.version ?: 0) + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.driverDao().upsert(toSave)
        queueOp(toSave.accountId, "drivers", toSave.id, "UPSERT", driverAdapter.toJson(toSave), toSave.version)
        tryBackgroundSync()
    }

    suspend fun saveVehicle(vehicle: VehicleEntity) {
        val existing = db.vehicleDao().getById(vehicle.id)
        val toSave = vehicle.copy(
            updatedAt = System.currentTimeMillis(),
            version = (existing?.version ?: 0) + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.vehicleDao().upsert(toSave)
        queueOp(toSave.accountId, "vehicles", toSave.id, "UPSERT", vehicleAdapter.toJson(toSave), toSave.version)
        tryBackgroundSync()
    }

    suspend fun logWhatsApp(
        accountId: String,
        bookingId: String,
        recipientRole: String,
        recipientName: String,
        recipientPhone: String,
        messageType: String,
        preview: String
    ) {
        db.whatsAppSettingsSyncDao().insertWhatsAppLog(
            WhatsAppMessageHistoryEntity(
                id = "WA-${UUID.randomUUID().toString().take(10)}",
                accountId = accountId,
                bookingId = bookingId,
                recipientRole = recipientRole,
                recipientName = recipientName,
                recipientPhone = recipientPhone,
                messageType = messageType,
                messagePreview = preview.take(240),
                status = "OPENED_IN_WHATSAPP"
            )
        )
    }

    suspend fun saveAppSettings(settings: AppSettingsEntity) {
        val updated = settings.copy(
            updatedAt = System.currentTimeMillis(),
            version = settings.version + 1,
            syncStatus = "PENDING_UPLOAD"
        )
        db.whatsAppSettingsSyncDao().upsertSettings(updated)
    }

    private suspend fun queueOp(
        accountId: String,
        collection: String,
        recordId: String,
        operation: String,
        payloadJson: String,
        localVersion: Int
    ) {
        db.whatsAppSettingsSyncDao().upsertPendingOp(
            PendingSyncOpEntity(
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
        val state = prefs.stateFlow.first()
        if (state.isLoggedIn && state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank() && isNetworkAvailable()) {
            syncAll()
        }
    }

    // ==================== TWO-WAY APPWRITE CLOUD SYNC ====================

    suspend fun syncAll(): Result<String> {
        val state = prefs.stateFlow.first()
        if (!state.isLoggedIn || state.accountId.isBlank()) {
            return Result.failure(IllegalStateException("Not logged in"))
        }
        if (state.appwriteProjectId.isBlank()) {
            _syncState.value = "Local SQLite Cache (Appwrite Project ID not set)"
            return Result.success("Operating locally in SQLite. Add Appwrite Project ID in Settings to sync across devices.")
        }
        if (!isNetworkAvailable()) {
            _syncState.value = "Offline — Changes queued"
            db.whatsAppSettingsSyncDao().insertSyncLog(
                SyncHistoryEntity(
                    id = "SYNC-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    direction = "TWO_WAY",
                    status = "OFFLINE",
                    message = "Device offline; changes saved in SQLite queue."
                )
            )
            return Result.failure(IllegalStateException("Internet unavailable. Changes queued locally."))
        }

        val token = prefs.getDecryptedSessionToken()
        if (token.isBlank()) {
            _syncState.value = "Session token missing"
            return Result.failure(IllegalStateException("Session expired. Please sign in again."))
        }

        _syncState.value = "Syncing..."
        var uploaded = 0
        var downloaded = 0
        val detectedConflicts = mutableListOf<SyncConflict>()

        return runCatching {
            // 1. Push pending local operations
            val pending = db.whatsAppSettingsSyncDao().getPendingOpsOnce(state.accountId)
            for (op in pending) {
                val json = JSONObject(op.payloadJson)
                val res = appwrite.upsertDocument(
                    endpoint = state.appwriteEndpoint,
                    projectId = state.appwriteProjectId,
                    databaseId = state.appwriteDatabaseId,
                    collectionId = op.collectionName,
                    documentId = op.recordId,
                    accountId = state.accountId,
                    data = json,
                    sessionSecret = token
                )
                if (res.isSuccess) {
                    db.whatsAppSettingsSyncDao().deletePendingOp(op.id)
                    uploaded++
                }
            }

            // 2. Pull remote collections and check for version conflicts
            val pendingIds = db.whatsAppSettingsSyncDao().getPendingOpsOnce(state.accountId)
                .map { "${it.collectionName}_${it.recordId}" }.toSet()

            // Bookings pull
            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "bookings", token)
                .getOrNull()?.forEach { doc ->
                    val remote = bookingAdapter.fromJson(doc.data.toString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.bookingDao().getById(remote.id)
                        if (local == null) {
                            db.bookingDao().upsert(remote.copy(syncStatus = "SYNCED"))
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
                                    remoteJson = doc.data
                                )
                            )
                        } else if (remote.version > local.version || remote.updatedAt > local.updatedAt) {
                            db.bookingDao().upsert(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            // Drivers pull
            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "drivers", token)
                .getOrNull()?.forEach { doc ->
                    val remote = driverAdapter.fromJson(doc.data.toString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.driverDao().getById(remote.id)
                        if (local == null || remote.version > local.version) {
                            db.driverDao().upsert(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            // Vehicles pull
            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "vehicles", token)
                .getOrNull()?.forEach { doc ->
                    val remote = vehicleAdapter.fromJson(doc.data.toString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.vehicleDao().getById(remote.id)
                        if (local == null || remote.version > local.version) {
                            db.vehicleDao().upsert(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            // Payments pull
            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "booking_payments", token)
                .getOrNull()?.forEach { doc ->
                    val remote = paymentAdapter.fromJson(doc.data.toString())
                    if (remote != null && remote.accountId == state.accountId) {
                        db.paymentDao().upsert(remote.copy(syncStatus = "SYNCED"))
                        downloaded++
                    }
                }

            _conflicts.value = detectedConflicts
            val now = System.currentTimeMillis()
            prefs.updateLastSyncTime(now)
            val statusStr = if (detectedConflicts.isEmpty()) "SUCCESS" else "CONFLICT"
            _syncState.value = if (detectedConflicts.isEmpty()) "Synced" else "${detectedConflicts.size} conflict(s) detected"

            db.whatsAppSettingsSyncDao().insertSyncLog(
                SyncHistoryEntity(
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
            db.whatsAppSettingsSyncDao().insertSyncLog(
                SyncHistoryEntity(
                    id = "SYNC-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    direction = "TWO_WAY",
                    status = "ERROR",
                    message = err.message ?: "Unknown sync error"
                )
            )
        }
    }

    suspend fun resolveConflict(conflict: SyncConflict, keepServerVersion: Boolean) {
        val state = prefs.stateFlow.first()
        if (keepServerVersion) {
            if (conflict.collection == "bookings") {
                bookingAdapter.fromJson(conflict.remoteJson.toString())?.let { remote ->
                    db.bookingDao().upsert(remote.copy(syncStatus = "SYNCED"))
                }
            }
            db.whatsAppSettingsSyncDao().deletePendingOp("${conflict.collection}_${conflict.recordId}")
        } else {
            // Bump local version above remote and re-upload
            if (conflict.collection == "bookings") {
                db.bookingDao().getById(conflict.recordId)?.let { local ->
                    val bumped = local.copy(version = conflict.remoteVersion + 1, updatedAt = System.currentTimeMillis())
                    db.bookingDao().upsert(bumped)
                    queueOp(state.accountId, "bookings", bumped.id, "UPSERT", bookingAdapter.toJson(bumped), bumped.version)
                }
            }
        }
        _conflicts.value = _conflicts.value.filterNot { it.id == conflict.id }
    }

    // ==================== EXCEL REPORTS & PDF RECEIPTS ====================

    suspend fun generateReportForPeriod(
        accountId: String,
        periodType: String,
        periodKey: String,
        autoUpload: Boolean
    ): GeneratedExcelReport {
        val all = db.bookingDao().getAllOnce(accountId)
        val filtered = when (periodType) {
            "DAILY" -> all.filter { it.journeyDate == periodKey }
            "WEEKLY" -> {
                val (start, end) = DateTimeUtils.weekRangeBounds(periodKey)
                all.filter {
                    val d = DateTimeUtils.parseDateOrNull(it.journeyDate)
                    d != null && !d.before(start) && !d.after(end)
                }
            }
            "MONTHLY" -> all.filter { DateTimeUtils.monthYearKey(it.journeyDate) == periodKey }
            else -> all.filter { DateTimeUtils.yearKey(it.journeyDate) == periodKey }
        }

        val generated = XlsxReportGenerator.generateReport(context, periodType, periodKey, filtered)
        val existing = db.backupReportHistoryDao().findReport(accountId, periodType, periodKey)
        var uploadStatus = "LOCAL_ONLY"
        var driveId = existing?.driveFileId.orEmpty()

        val state = prefs.stateFlow.first()
        val driveToken = prefs.getDecryptedDriveToken()
        if (autoUpload && state.driveAutoUploadReports && driveToken.isNotBlank() && isNetworkAvailable()) {
            val folder = when (periodType) {
                "DAILY" -> DriveFolderStructure.DAILY_REPORTS
                "WEEKLY" -> DriveFolderStructure.WEEKLY_REPORTS
                "MONTHLY" -> DriveFolderStructure.MONTHLY_REPORTS
                else -> DriveFolderStructure.YEARLY_REPORTS
            }
            val uploadRes = drive.uploadLocalFile(
                accessToken = driveToken,
                folderName = folder,
                file = generated.file,
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                overwriteExistingByName = true
            )
            if (uploadRes.isSuccess) {
                uploadStatus = "UPLOADED"
                driveId = uploadRes.getOrNull()?.id.orEmpty()
            } else {
                uploadStatus = "PENDING_RETRY"
            }
        }

        db.backupReportHistoryDao().upsertReport(
            ReportHistoryEntity(
                id = existing?.id ?: "REP-${periodType}_$periodKey",
                accountId = accountId,
                fileName = generated.fileName,
                periodType = periodType,
                periodKey = periodKey,
                localFilePath = generated.file.absolutePath,
                driveFileId = driveId,
                bookingCount = generated.bookingCount,
                totalRevenue = generated.totalRevenue,
                totalReceived = generated.totalReceived,
                totalPending = generated.totalPending,
                uploadStatus = uploadStatus,
                generatedAt = System.currentTimeMillis(),
                version = (existing?.version ?: 0) + 1
            )
        )
        return generated
    }

    private suspend fun regenerateReportsForDate(accountId: String, journeyDate: String, autoUpload: Boolean) {
        generateReportForPeriod(accountId, "DAILY", journeyDate, autoUpload)
        generateReportForPeriod(accountId, "MONTHLY", DateTimeUtils.monthYearKey(journeyDate), autoUpload)
        generateReportForPeriod(accountId, "YEARLY", DateTimeUtils.yearKey(journeyDate), autoUpload)
    }

    suspend fun generateAndUploadReceipt(booking: BookingEntity, uploadToDrive: Boolean): Pair<File, String?> {
        val pdfFile = PdfReceiptGenerator.generateReceiptPdf(context, booking)
        var driveFileId: String? = null
        val driveToken = prefs.getDecryptedDriveToken()
        if (uploadToDrive && driveToken.isNotBlank() && isNetworkAvailable()) {
            val res = drive.uploadLocalFile(
                accessToken = driveToken,
                folderName = DriveFolderStructure.BOOKING_RECEIPTS,
                file = pdfFile,
                mimeType = "application/pdf",
                overwriteExistingByName = true
            )
            driveFileId = res.getOrNull()?.id
        }
        return pdfFile to driveFileId
    }

    // ==================== GOOGLE DRIVE ENCRYPTED BACKUP & RESTORE ====================

    suspend fun performDriveFullBackup(): Result<BackupHistoryEntity> {
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedDriveToken()
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("Google Drive is not connected. Authorize Google Drive first."))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Internet unavailable. Backup will retry automatically when online."))
        }

        val bundle = FullBackupBundle(
            accountId = state.accountId,
            accountEmail = state.email,
            exportedAt = System.currentTimeMillis(),
            drivers = db.driverDao().getAllOnce(state.accountId),
            vehicles = db.vehicleDao().getAllOnce(state.accountId),
            bookings = db.bookingDao().getAllOnce(state.accountId),
            payments = db.paymentDao().getAllOnce(state.accountId),
            statusHistory = db.statusHistoryDao().getAllOnce(state.accountId),
            settings = db.whatsAppSettingsSyncDao().getSettingsOnce(state.accountId)
        )

        val plainJson = backupAdapter.toJson(bundle)
        val sha256 = KeystoreCryptoManager.sha256Hex(plainJson)
        val encrypted = KeystoreCryptoManager.encryptBackupPayload(state.accountId, plainJson)

        val envelope = JSONObject().apply {
            put("format", "MG_TRAVELS_ENC_V1")
            put("accountId", state.accountId)
            put("sha256", sha256)
            put("exportedAt", bundle.exportedAt)
            put("recordCount", bundle.bookings.size + bundle.drivers.size + bundle.vehicles.size + bundle.payments.size)
            put("payload", encrypted)
        }.toString()

        val stamp = "${DateTimeUtils.todayDateString()}_${System.currentTimeMillis() / 1000}"
        val fileName = "MG_TRAVELS_BACKUP_$stamp.mgbackup"
        val bytes = envelope.toByteArray(Charsets.UTF_8)

        _driveProgress.value = 0.05f
        val uploadRes = drive.uploadFile(
            accessToken = token,
            folderName = DriveFolderStructure.COMPLETE_BACKUPS,
            fileName = fileName,
            mimeType = "application/json",
            bytes = bytes,
            overwriteExistingByName = false, // Versioned: preserve previous backup versions!
            description = "SHA256:$sha256 | Bookings:${bundle.bookings.size}",
            onProgress = { _driveProgress.value = it }
        )
        _driveProgress.value = null

        return uploadRes.map { item ->
            val now = System.currentTimeMillis()
            prefs.updateLastBackupTime(now)
            val entry = BackupHistoryEntity(
                id = "BKP-${UUID.randomUUID().toString().take(8)}",
                accountId = state.accountId,
                fileName = item.name,
                driveFileId = item.id,
                backupType = "COMPLETE",
                sha256Checksum = sha256,
                sizeBytes = bytes.size.toLong(),
                recordCount = bundle.bookings.size + bundle.drivers.size + bundle.vehicles.size + bundle.payments.size,
                status = "UPLOADED",
                createdAt = now
            )
            db.backupReportHistoryDao().upsertBackup(entry)
            entry
        }.onFailure { err ->
            db.backupReportHistoryDao().upsertBackup(
                BackupHistoryEntity(
                    id = "BKP-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    fileName = fileName,
                    backupType = "COMPLETE",
                    sha256Checksum = sha256,
                    sizeBytes = bytes.size.toLong(),
                    recordCount = bundle.bookings.size,
                    status = "PENDING_RETRY",
                    errorMessage = err.message ?: "Upload failed"
                )
            )
        }
    }

    suspend fun listDriveBackups(): Result<List<DriveFileItem>> {
        val token = prefs.getDecryptedDriveToken()
        if (token.isBlank()) return Result.failure(IllegalStateException("Google Drive is not connected."))
        return drive.listFilesInFolder(token, DriveFolderStructure.COMPLETE_BACKUPS)
    }

    suspend fun downloadAndVerifyBackup(fileItem: DriveFileItem): Result<BackupPreview> {
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedDriveToken()
        if (token.isBlank()) return Result.failure(IllegalStateException("Google Drive is not connected."))

        return runCatching {
            val raw = drive.downloadFileContent(token, fileItem.id).getOrThrow()
            val envelope = JSONObject(raw)
            val expectedHash = envelope.getString("sha256")
            val ownerAccountId = envelope.optString("accountId", state.accountId)
            val encryptedPayload = envelope.getString("payload")

            val decrypted = KeystoreCryptoManager.decryptBackupPayload(ownerAccountId, encryptedPayload)
                ?: KeystoreCryptoManager.decryptBackupPayload(state.accountId, encryptedPayload)
                ?: throw IllegalStateException("Decryption failed: backup does not match this account.")

            val actualHash = KeystoreCryptoManager.sha256Hex(decrypted)
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                throw IllegalStateException("Integrity verification failed (SHA-256 mismatch). Restoration aborted.")
            }

            val bundle = backupAdapter.fromJson(decrypted)
                ?: throw IllegalStateException("Invalid backup schema.")

            BackupPreview(
                driveFileId = fileItem.id,
                fileName = fileItem.name,
                exportedAt = bundle.exportedAt,
                sha256Verified = true,
                driverCount = bundle.drivers.size,
                vehicleCount = bundle.vehicles.size,
                bookingCount = bundle.bookings.size,
                paymentCount = bundle.payments.size,
                bundle = bundle
            )
        }
    }

    suspend fun confirmAndRestoreBackup(preview: BackupPreview): Result<String> {
        val state = prefs.stateFlow.first()
        val targetAcc = state.accountId
        val bundle = preview.bundle

        db.driverDao().upsertAll(bundle.drivers.map { it.copy(accountId = targetAcc, syncStatus = "PENDING_UPLOAD") })
        db.vehicleDao().upsertAll(bundle.vehicles.map { it.copy(accountId = targetAcc, syncStatus = "PENDING_UPLOAD") })
        db.bookingDao().upsertAll(bundle.bookings.map { it.copy(accountId = targetAcc, syncStatus = "PENDING_UPLOAD") })
        db.paymentDao().upsertAll(bundle.payments.map { it.copy(accountId = targetAcc, syncStatus = "PENDING_UPLOAD") })
        db.statusHistoryDao().upsertAll(bundle.statusHistory.map { it.copy(accountId = targetAcc) })
        bundle.settings?.let { db.whatsAppSettingsSyncDao().upsertSettings(it.copy(accountId = targetAcc)) }

        // Rebuild today's and unique journey date reports
        bundle.bookings.map { it.journeyDate }.distinct().take(10).forEach { date ->
            generateReportForPeriod(targetAcc, "DAILY", date, autoUpload = false)
        }

        db.backupReportHistoryDao().upsertBackup(
            BackupHistoryEntity(
                id = "RST-${UUID.randomUUID().toString().take(8)}",
                accountId = targetAcc,
                fileName = preview.fileName,
                driveFileId = preview.driveFileId,
                backupType = "RESTORE",
                sha256Checksum = "VERIFIED",
                sizeBytes = 0L,
                recordCount = preview.bookingCount + preview.driverCount + preview.vehicleCount,
                status = "RESTORED"
            )
        )
        return Result.success("Restored ${preview.bookingCount} bookings, ${preview.driverCount} drivers, ${preview.vehicleCount} vehicles.")
    }
}
