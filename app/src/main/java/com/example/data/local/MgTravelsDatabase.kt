package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        AuthSessionEntity::class,
        DeviceEntity::class,
        DriverEntity::class,
        VehicleEntity::class,
        BookingEntity::class,
        BookingPaymentEntity::class,
        BookingStatusHistoryEntity::class,
        NotificationEntity::class,
        BackupHistoryEntity::class,
        ReportHistoryEntity::class,
        WhatsAppMessageHistoryEntity::class,
        AppSettingsEntity::class,
        SyncHistoryEntity::class,
        PendingSyncOpEntity::class,
        DriveBackupQueueEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class MgTravelsDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun sessionDeviceDao(): SessionDeviceDao
    abstract fun driverDao(): DriverDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun bookingDao(): BookingDao
    abstract fun paymentDao(): PaymentDao
    abstract fun statusHistoryDao(): StatusHistoryDao
    abstract fun notificationDao(): NotificationDao
    abstract fun backupReportHistoryDao(): BackupReportHistoryDao
    abstract fun whatsAppSettingsSyncDao(): WhatsAppSettingsSyncDao
    abstract fun driveBackupQueueDao(): DriveBackupQueueDao

    companion object {
        @Volatile
        private var INSTANCE: MgTravelsDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `drive_backup_queue` (
                        `id` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `periodKey` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `sha256Checksum` TEXT NOT NULL,
                        `bookingCount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_drive_backup_queue_accountId` ON `drive_backup_queue` (`accountId`)")
            }
        }

        fun getInstance(context: Context): MgTravelsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MgTravelsDatabase::class.java,
                    "mg_travels_operational.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}
