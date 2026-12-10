package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.core.KeystoreCryptoManager
import com.example.core.SecurePreferences
import com.example.data.local.*
import com.example.data.remote.*
import com.example.domain.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
    val remoteJsonString: String
)

data class XlsxRestorePreview(
    val sourceLabel: String, // Appwrite Cloud Storage / Local Phone Storage / Imported File
    val fileName: String,
    val remoteFileId: String = "",
    val bookings: List<BookingEntity>,
    val totalRevenue: Double
)

class MgTravelsRepository(
    private val context: Context,
    private val db: MgTravelsDatabase,
    val prefs: SecurePreferences,
    val appwrite: AppwriteClient,
    val osm: OsmMapsService
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val driverAdapter = moshi.adapter(DriverEntity::class.java)
    private val vehicleAdapter = moshi.adapter(VehicleEntity::class.java)
    private val bookingAdapter = moshi.adapter(BookingEntity::class.java)
    private val paymentAdapter = moshi.adapter(BookingPaymentEntity::class.java)

    val localBackupStorage = AndroidLocalBackupStorage(context)

    private val dualBackupCoordinator by lazy {
        DualBackupCoordinator(
            stagingReportsDir = File(context.filesDir, "reports"),
            localBackupStorage = localBackupStorage,
            appwrite = appwrite,
            store = RoomDualBackupStore(db, prefs)
        )
    }

    private val _syncState = MutableStateFlow("Idle")
    val syncState: StateFlow<String> = _syncState.asStateFlow()

    private val _conflicts = MutableStateFlow<List<SyncConflict>>(emptyList())
    val conflicts: StateFlow<List<SyncConflict>> = _conflicts.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    val prefsFlow: Flow<AppPreferencesState> = prefs.stateFlow

    fun observeBookings(accountId: String) = db.bookingDao().observeAll(accountId)
    fun observeDrivers(accountId: String) = db.driverDao().observeAll(accountId)
    fun observeVehicles(accountId: String) = db.vehicleDao().observeAll(accountId)
    fun observePayments(accountId: String) = db.paymentDao().observeAll(accountId)
    fun observeStatusHistory(accountId: String) = db.statusHistoryDao().observeAll(accountId)
    fun observeNotifications(accountId: String) = db.notificationDao().observeAll(accountId)
    fun observeBackups(accountId: String) = db.backupReportHistoryDao().observeBackups(accountId)
    fun observeReports(accountId: String) = db.backupReportHistoryDao().observeReports(accountId)
    fun observeCloudBackupQueue(accountId: String) = db.backupQueueDao().observeAll(accountId)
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
        return Result.success("Account created locally. Configure Appwrite Project ID in Settings to sync across Android devices.")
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

        val affectedDates = buildList {
            if (existing != null && existing.journeyDate != toSave.journeyDate) add(existing.journeyDate)
            add(toSave.journeyDate)
        }.distinct()

        affectedDates.forEach { d ->
            regenerateReportsForDate(toSave.accountId, d)
        }
        triggerDualBackupForDates(toSave.accountId, affectedDates, forceSave = false)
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
        regenerateReportsForDate(deleted.accountId, deleted.journeyDate)
        triggerDualBackupForDates(deleted.accountId, listOf(deleted.journeyDate), forceSave = false)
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
        return saveBooking(
            booking.copy(advancePayment = newPaid),
            statusNote = "Payment received: ${DateTimeUtils.formatInr(amount)} ($method)"
        )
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
        if (state.isLoggedIn && state.authMode == "APPWRITE" && state.appwriteProjectId.isNotBlank()) {
            if (isNetworkAvailable()) {
                syncAll()
            } else {
                AppwriteBackupWorker.enqueue(context)
            }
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
            return Result.success("Operating locally in SQLite. Configure Appwrite Project ID in Settings to sync across devices.")
        }
        if (!isNetworkAvailable()) {
            _syncState.value = "Offline — Changes queued"
            db.whatsAppSettingsSyncDao().insertSyncLog(
                SyncHistoryEntity(
                    id = "SYNC-${UUID.randomUUID().toString().take(8)}",
                    accountId = state.accountId,
                    direction = "TWO_WAY",
                    status = "OFFLINE",
                    message = "Device offline; changes saved in SQLite queue and will sync when internet returns."
                )
            )
            AppwriteBackupWorker.enqueue(context)
            return Result.failure(IllegalStateException("Internet unavailable. Changes queued locally."))
        }

        val token = prefs.getDecryptedSessionToken()
        if (state.authMode != "APPWRITE" || token.isBlank() || token.startsWith("SES-")) {
            _syncState.value = "Appwrite sign-in required"
            return Result.failure(IllegalStateException("Appwrite session expired or offline-only. Please sign out and sign in with your Appwrite account."))
        }

        _syncState.value = "Syncing..."
        var uploaded = 0
        var downloaded = 0
        val detectedConflicts = mutableListOf<SyncConflict>()

        return runCatching {
            // 1. Push pending local operations
            val pending = db.whatsAppSettingsSyncDao().getPendingOpsOnce(state.accountId)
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
                    db.whatsAppSettingsSyncDao().deletePendingOp(op.id)
                    uploaded++
                }
            }

            // 2. Pull remote collections and check for version conflicts
            val pendingIds = db.whatsAppSettingsSyncDao().getPendingOpsOnce(state.accountId)
                .map { "${it.collectionName}_${it.recordId}" }.toSet()

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "bookings", token)
                .getOrNull()?.forEach { doc ->
                    val remoteJson = doc.toJsonString()
                    val remote = bookingAdapter.fromJson(remoteJson)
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
                                    remoteJsonString = remoteJson
                                )
                            )
                        } else if (remote.version > local.version || remote.updatedAt > local.updatedAt) {
                            db.bookingDao().upsert(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "drivers", token)
                .getOrNull()?.forEach { doc ->
                    val remote = driverAdapter.fromJson(doc.toJsonString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.driverDao().getById(remote.id)
                        if (local == null || remote.version > local.version) {
                            db.driverDao().upsert(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "vehicles", token)
                .getOrNull()?.forEach { doc ->
                    val remote = vehicleAdapter.fromJson(doc.toJsonString())
                    if (remote != null && remote.accountId == state.accountId) {
                        val local = db.vehicleDao().getById(remote.id)
                        if (local == null || remote.version > local.version) {
                            db.vehicleDao().upsert(remote.copy(syncStatus = "SYNCED"))
                            downloaded++
                        }
                    }
                }

            appwrite.listDocuments(state.appwriteEndpoint, state.appwriteProjectId, state.appwriteDatabaseId, "booking_payments", token)
                .getOrNull()?.forEach { doc ->
                    val remote = paymentAdapter.fromJson(doc.toJsonString())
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
                bookingAdapter.fromJson(conflict.remoteJsonString)?.let { remote ->
                    db.bookingDao().upsert(remote.copy(syncStatus = "SYNCED"))
                }
            }
            db.whatsAppSettingsSyncDao().deletePendingOp("${conflict.collection}_${conflict.recordId}")
        } else {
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
        customStartDate: String = "",
        customEndDate: String = "",
        saveToPhoneDocuments: Boolean = true,
        uploadToAppwrite: Boolean = true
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
            "YEARLY" -> all.filter { DateTimeUtils.yearKey(it.journeyDate) == periodKey }
            "CUSTOM_RANGE" -> {
                val s = DateTimeUtils.parseDateOrNull(customStartDate)
                val e = DateTimeUtils.parseDateOrNull(customEndDate)
                all.filter {
                    val d = DateTimeUtils.parseDateOrNull(it.journeyDate)
                    d != null && s != null && e != null && !d.before(s) && !d.after(e)
                }
            }
            "INCOME" -> all.filter { it.bookingStatus != "Cancelled" && (it.advancePayment > 0 || it.bookingStatus == "Completed") }
            "PENDING_PAYMENT" -> all.filter { it.bookingStatus != "Cancelled" && it.remainingAmount > 0.01 }
            "ANALYTICS" -> all
            else -> all.filter { it.journeyDate == periodKey }
        }

        val effectiveKey = if (periodType == "CUSTOM_RANGE" && customStartDate.isNotBlank() && customEndDate.isNotBlank()) {
            "${customStartDate}_to_${customEndDate}"
        } else {
            periodKey
        }
        val generated = XlsxReportGenerator.generateReport(context, periodType, effectiveKey, filtered)
        val existing = db.backupReportHistoryDao().findReport(accountId, periodType, effectiveKey)
        var uploadStatus = "LOCAL_ONLY"
        var remoteFileId = existing?.remoteFileId.orEmpty()
        var storageLocation = "LOCAL_PHONE"

        val state = prefs.stateFlow.first()
        val bytes = generated.file.readBytes()

        if (saveToPhoneDocuments) {
            val dateRef = customStartDate.ifBlank {
                if (periodKey.length == 10) periodKey else DateTimeUtils.todayDateString()
            }
            localBackupStorage.saveXlsxBackup(
                dateKey = dateRef,
                preferredFileName = generated.fileName,
                bytes = bytes,
                safTreeUri = state.safBackupTreeUri
            )
        }

        val token = prefs.getDecryptedSessionToken()
        if (uploadToAppwrite &&
            state.authMode == "APPWRITE" &&
            state.appwriteProjectId.isNotBlank() &&
            token.isNotBlank() &&
            !token.startsWith("SES-") &&
            isNetworkAvailable()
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

        db.backupReportHistoryDao().upsertReport(
            ReportHistoryEntity(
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
        return generated
    }

    private suspend fun regenerateReportsForDate(accountId: String, journeyDate: String) {
        generateReportForPeriod(accountId, "DAILY", journeyDate, saveToPhoneDocuments = false, uploadToAppwrite = false)
        generateReportForPeriod(accountId, "MONTHLY", DateTimeUtils.monthYearKey(journeyDate), saveToPhoneDocuments = false, uploadToAppwrite = false)
        generateReportForPeriod(accountId, "YEARLY", DateTimeUtils.yearKey(journeyDate), saveToPhoneDocuments = false, uploadToAppwrite = false)
    }

    suspend fun generateAndUploadReceipt(booking: BookingEntity, uploadToAppwrite: Boolean): Pair<File, String?> {
        val pdfFile = PdfReceiptGenerator.generateReceiptPdf(context, booking)
        var remoteFileId: String? = null
        val state = prefs.stateFlow.first()
        val token = prefs.getDecryptedSessionToken()
        if (uploadToAppwrite &&
            state.authMode == "APPWRITE" &&
            state.appwriteProjectId.isNotBlank() &&
            token.isNotBlank() &&
            !token.startsWith("SES-") &&
            isNetworkAvailable()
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
        return pdfFile to remoteFileId
    }

    // ==================== DUAL BACKUP (LOCAL PHONE + APPWRITE STORAGE) ====================

    suspend fun triggerDualBackupForDates(
        accountId: String,
        dateKeys: List<String>,
        forceSave: Boolean = false
    ): DualBackupResult = withContext(Dispatchers.IO) {
        _backupBusy.value = true
        try {
            val state = prefs.stateFlow.first()
            val allBookings = db.bookingDao().getAllOnce(accountId)
            val token = prefs.getDecryptedSessionToken()
            val result = dualBackupCoordinator.runDualBackupForDates(
                accountId = accountId,
                dateKeys = dateKeys,
                allAccountBookings = allBookings,
                autoLocalEnabled = state.autoLocalBackup,
                autoCloudEnabled = state.autoCloudBackup,
                appwriteEndpoint = state.appwriteEndpoint,
                appwriteProjectId = state.appwriteProjectId,
                appwriteBucketId = state.appwriteBucketId,
                sessionSecret = token,
                isOnline = isNetworkAvailable(),
                safTreeUri = state.safBackupTreeUri,
                forceSave = forceSave,
                authMode = state.authMode
            )
            if (result.needsRetry) {
                AppwriteBackupWorker.enqueue(context)
            }
            result
        } finally {
            _backupBusy.value = false
        }
    }

    suspend fun backupAllDatesNow(accountId: String): DualBackupResult = withContext(Dispatchers.IO) {
        val allBookings = db.bookingDao().getAllOnce(accountId)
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
            val state = prefs.stateFlow.first()
            val token = prefs.getDecryptedSessionToken()
            db.backupQueueDao().resetRetryableErrors(accountId)
            val result = dualBackupCoordinator.processPendingCloudQueue(
                accountId = accountId,
                appwriteEndpoint = state.appwriteEndpoint,
                appwriteProjectId = state.appwriteProjectId,
                appwriteBucketId = state.appwriteBucketId,
                sessionSecret = token,
                isOnline = isNetworkAvailable(),
                authMode = state.authMode
            )
            if (result.needsRetry) {
                AppwriteBackupWorker.enqueue(context)
            }
            result
        } finally {
            _backupBusy.value = false
        }
    }

    suspend fun listLocalPhoneBackups(): List<LocalBackupFileItem> {
        val state = prefs.stateFlow.first()
        return localBackupStorage.listBackups(state.safBackupTreeUri)
    }

    suspend fun listAppwriteStorageBackups(): Result<List<AppwriteStorageFile>> {
        val state = prefs.stateFlow.first()
        if (state.appwriteProjectId.isBlank()) {
            return Result.failure(
                IllegalStateException("Appwrite Project ID is not configured. Configure Appwrite Server in Settings to list cloud backups.")
            )
        }
        val token = prefs.getDecryptedSessionToken()
        if (state.authMode != "APPWRITE" || token.isBlank() || token.startsWith("SES-")) {
            return Result.failure(
                IllegalStateException("Appwrite Cloud login session required. Sign in with your Appwrite account to list cloud Excel backups.")
            )
        }
        if (!isNetworkAvailable()) {
            return Result.failure(
                IllegalStateException("Internet connection unavailable. Reconnect and tap Refresh to load Appwrite Cloud backups.")
            )
        }
        val bucketId = state.appwriteBucketId.trim().ifBlank { AppwriteClient.DEFAULT_BUCKET_ID }
        return appwrite.listStorageFiles(
            endpoint = state.appwriteEndpoint,
            projectId = state.appwriteProjectId,
            bucketId = bucketId,
            sessionSecret = token
        ).map { allFiles ->
            allFiles.filter { AppwriteClient.isExcelBackupFile(it) }
        }
    }

    suspend fun previewRestoreFromAppwriteFile(remoteFile: AppwriteStorageFile): Result<XlsxRestorePreview> {
        val state = prefs.stateFlow.first()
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
            val parsed = XlsxReportGenerator.parseBookingsFromXlsx(bytes, state.accountId).getOrThrow()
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
        val state = prefs.stateFlow.first()
        return localBackupStorage.readBackupBytes(item).mapCatching { bytes ->
            val parsed = XlsxReportGenerator.parseBookingsFromXlsx(bytes, state.accountId).getOrThrow()
            XlsxRestorePreview(
                sourceLabel = "Phone Storage (${item.folderPath})",
                fileName = item.fileName,
                bookings = parsed,
                totalRevenue = parsed.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
            )
        }
    }

    suspend fun previewRestoreFromUri(uri: Uri, displayName: String): Result<XlsxRestorePreview> = withContext(Dispatchers.IO) {
        val state = prefs.stateFlow.first()
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Unable to read selected Excel file.")
            val parsed = XlsxReportGenerator.parseBookingsFromXlsx(bytes, state.accountId).getOrThrow()
            XlsxRestorePreview(
                sourceLabel = "Selected Device File",
                fileName = displayName,
                bookings = parsed,
                totalRevenue = parsed.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
            )
        }
    }

    suspend fun downloadRemoteBackupToPhone(remoteFile: AppwriteStorageFile): Result<LocalBackupWriteResult> {
        val state = prefs.stateFlow.first()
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
                safTreeUri = state.safBackupTreeUri
            ).getOrThrow()
        }
    }

    suspend fun confirmRestoreXlsx(preview: XlsxRestorePreview): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val state = prefs.stateFlow.first()
            val targetAcc = state.accountId
            var insertedOrUpdated = 0
            for (b in preview.bookings) {
                val existingByCode = db.bookingDao().getByCode(targetAcc, b.bookingCode)
                val finalEntity = if (existingByCode != null) {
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
                db.bookingDao().upsert(finalEntity)
                queueOp(targetAcc, "bookings", finalEntity.id, "UPSERT", bookingAdapter.toJson(finalEntity), finalEntity.version)
                insertedOrUpdated++
            }

            db.backupReportHistoryDao().upsertBackup(
                BackupHistoryEntity(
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
