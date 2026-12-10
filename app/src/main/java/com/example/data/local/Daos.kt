package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE LOWER(username) = LOWER(:identifier) OR LOWER(email) = LOWER(:identifier) LIMIT 1")
    suspend fun findByIdentifier(identifier: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)
}

@Dao
interface SessionDeviceDao {
    @Query("SELECT * FROM auth_sessions WHERE accountId = :accountId AND isRevoked = 0 ORDER BY createdAt DESC")
    fun observeSessions(accountId: String): Flow<List<AuthSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: AuthSessionEntity)

    @Query("UPDATE auth_sessions SET isRevoked = 1 WHERE id = :sessionId")
    suspend fun revokeSession(sessionId: String)

    @Query("UPDATE auth_sessions SET isRevoked = 1 WHERE accountId = :accountId")
    suspend fun revokeAllForAccount(accountId: String)

    @Query("SELECT * FROM devices WHERE accountId = :accountId ORDER BY lastActiveAt DESC")
    fun observeDevices(accountId: String): Flow<List<DeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: DeviceEntity)
}

@Dao
interface DriverDao {
    @Query("SELECT * FROM drivers WHERE accountId = :accountId ORDER BY isArchived ASC, name ASC")
    fun observeAll(accountId: String): Flow<List<DriverEntity>>

    @Query("SELECT * FROM drivers WHERE accountId = :accountId")
    suspend fun getAllOnce(accountId: String): List<DriverEntity>

    @Query("SELECT * FROM drivers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DriverEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(driver: DriverEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(drivers: List<DriverEntity>)
}

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles WHERE accountId = :accountId ORDER BY isArchived ASC, name ASC")
    fun observeAll(accountId: String): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles WHERE accountId = :accountId")
    suspend fun getAllOnce(accountId: String): List<VehicleEntity>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VehicleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(vehicle: VehicleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(vehicles: List<VehicleEntity>)
}

@Dao
interface BookingDao {
    @Query("SELECT * FROM bookings WHERE accountId = :accountId AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun observeAll(accountId: String): Flow<List<BookingEntity>>

    @Query("SELECT * FROM bookings WHERE accountId = :accountId AND isDeleted = 0")
    suspend fun getAllOnce(accountId: String): List<BookingEntity>

    @Query("SELECT * FROM bookings WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): BookingEntity?

    @Query("SELECT * FROM bookings WHERE accountId = :accountId AND bookingCode = :code LIMIT 1")
    suspend fun getByCode(accountId: String, code: String): BookingEntity?

    @Query("SELECT COUNT(*) FROM bookings WHERE accountId = :accountId")
    suspend fun countAll(accountId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(booking: BookingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookings: List<BookingEntity>)
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM booking_payments WHERE accountId = :accountId ORDER BY createdAt DESC")
    fun observeAll(accountId: String): Flow<List<BookingPaymentEntity>>

    @Query("SELECT * FROM booking_payments WHERE bookingId = :bookingId ORDER BY createdAt DESC")
    fun observeForBooking(bookingId: String): Flow<List<BookingPaymentEntity>>

    @Query("SELECT * FROM booking_payments WHERE bookingId = :bookingId ORDER BY createdAt ASC")
    suspend fun getForBookingOnce(bookingId: String): List<BookingPaymentEntity>

    @Query("SELECT * FROM booking_payments WHERE accountId = :accountId")
    suspend fun getAllOnce(accountId: String): List<BookingPaymentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(payment: BookingPaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(payments: List<BookingPaymentEntity>)
}

@Dao
interface StatusHistoryDao {
    @Query("SELECT * FROM booking_status_history WHERE accountId = :accountId ORDER BY changedAt DESC")
    fun observeAll(accountId: String): Flow<List<BookingStatusHistoryEntity>>

    @Query("SELECT * FROM booking_status_history WHERE bookingId = :bookingId ORDER BY changedAt DESC")
    fun observeForBooking(bookingId: String): Flow<List<BookingStatusHistoryEntity>>

    @Query("SELECT * FROM booking_status_history WHERE accountId = :accountId")
    suspend fun getAllOnce(accountId: String): List<BookingStatusHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: BookingStatusHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<BookingStatusHistoryEntity>)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE accountId = :accountId ORDER BY createdAt DESC")
    fun observeAll(accountId: String): Flow<List<NotificationEntity>>

    @Query("SELECT * FROM notifications WHERE accountId = :accountId")
    suspend fun getAllOnce(accountId: String): List<NotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(notification: NotificationEntity)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: String)

    @Query("UPDATE notifications SET isRead = 1 WHERE accountId = :accountId")
    suspend fun markAllRead(accountId: String)
}

@Dao
interface BackupReportHistoryDao {
    @Query("SELECT * FROM backup_history WHERE accountId = :accountId ORDER BY createdAt DESC")
    fun observeBackups(accountId: String): Flow<List<BackupHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBackup(backup: BackupHistoryEntity)

    @Query("SELECT * FROM report_history WHERE accountId = :accountId ORDER BY generatedAt DESC")
    fun observeReports(accountId: String): Flow<List<ReportHistoryEntity>>

    @Query("SELECT * FROM report_history WHERE accountId = :accountId AND periodType = :periodType AND periodKey = :periodKey LIMIT 1")
    suspend fun findReport(accountId: String, periodType: String, periodKey: String): ReportHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: ReportHistoryEntity)
}

@Dao
interface WhatsAppSettingsSyncDao {
    @Query("SELECT * FROM whatsapp_message_history WHERE accountId = :accountId ORDER BY sentAt DESC")
    fun observeWhatsAppHistory(accountId: String): Flow<List<WhatsAppMessageHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWhatsAppLog(entry: WhatsAppMessageHistoryEntity)

    @Query("SELECT * FROM app_settings WHERE accountId = :accountId LIMIT 1")
    fun observeSettings(accountId: String): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE accountId = :accountId LIMIT 1")
    suspend fun getSettingsOnce(accountId: String): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Query("SELECT * FROM sync_history WHERE accountId = :accountId ORDER BY syncedAt DESC LIMIT 50")
    fun observeSyncHistory(accountId: String): Flow<List<SyncHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncLog(entry: SyncHistoryEntity)

    @Query("SELECT * FROM pending_sync_ops WHERE accountId = :accountId ORDER BY queuedAt ASC")
    fun observePendingOps(accountId: String): Flow<List<PendingSyncOpEntity>>

    @Query("SELECT * FROM pending_sync_ops WHERE accountId = :accountId ORDER BY queuedAt ASC")
    suspend fun getPendingOpsOnce(accountId: String): List<PendingSyncOpEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingOp(op: PendingSyncOpEntity)

    @Query("DELETE FROM pending_sync_ops WHERE id = :id")
    suspend fun deletePendingOp(id: String)
}

@Dao
interface DriveBackupQueueDao {
    @Query("SELECT * FROM drive_backup_queue WHERE accountId = :accountId ORDER BY updatedAt DESC")
    fun observeAll(accountId: String): Flow<List<DriveBackupQueueEntity>>

    @Query("SELECT * FROM drive_backup_queue WHERE accountId = :accountId AND status != 'UPLOADED' ORDER BY updatedAt ASC")
    suspend fun getPendingOnce(accountId: String): List<DriveBackupQueueEntity>

    @Query("SELECT * FROM drive_backup_queue WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DriveBackupQueueEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DriveBackupQueueEntity)

    @Query("UPDATE drive_backup_queue SET status = 'NEEDS_RECONNECT', lastError = :error, updatedAt = :now WHERE accountId = :accountId AND status != 'UPLOADED'")
    suspend fun markAllPendingAsNeedsReconnect(accountId: String, error: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE drive_backup_queue SET status = 'QUEUED', lastError = '', updatedAt = :now WHERE accountId = :accountId AND status IN ('FAILED_RETRY', 'NEEDS_RECONNECT')")
    suspend fun resetRetryableErrors(accountId: String, now: Long = System.currentTimeMillis())
}
