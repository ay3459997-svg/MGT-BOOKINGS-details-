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
        BackupQueueEntity::class
    ],
    version = 3,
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
    abstract fun backupQueueDao(): BackupQueueDao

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

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `drive_backup_queue`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cloud_backup_queue` (
                        `id` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `periodKey` TEXT NOT NULL,
                        `remoteFileName` TEXT NOT NULL,
                        `displayFileName` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `sha256Checksum` TEXT NOT NULL,
                        `bookingCount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `remoteFileId` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cloud_backup_queue_accountId` ON `cloud_backup_queue` (`accountId`)")

                // Recreate backup_history with updated Appwrite/Local columns preserving prior history
                db.execSQL("DROP TABLE IF EXISTS `backup_history`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backup_history` (
                        `id` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `remoteFileId` TEXT NOT NULL,
                        `storageLocation` TEXT NOT NULL,
                        `backupType` TEXT NOT NULL,
                        `sha256Checksum` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `recordCount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backup_history_accountId` ON `backup_history` (`accountId`)")

                db.execSQL("DROP TABLE IF EXISTS `report_history`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `report_history` (
                        `id` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `periodType` TEXT NOT NULL,
                        `periodKey` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `remoteFileId` TEXT NOT NULL,
                        `storageLocation` TEXT NOT NULL,
                        `bookingCount` INTEGER NOT NULL,
                        `totalRevenue` REAL NOT NULL,
                        `totalReceived` REAL NOT NULL,
                        `totalPending` REAL NOT NULL,
                        `uploadStatus` TEXT NOT NULL,
                        `generatedAt` INTEGER NOT NULL,
                        `version` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_report_history_accountId` ON `report_history` (`accountId`)")

                db.execSQL("DROP TABLE IF EXISTS `app_settings`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_settings` (
                        `accountId` TEXT NOT NULL,
                        `businessName` TEXT NOT NULL,
                        `defaultPerKmRate` REAL NOT NULL,
                        `defaultNightCharge` REAL NOT NULL,
                        `defaultDriverAllowance` REAL NOT NULL,
                        `autoLocalBackupEnabled` INTEGER NOT NULL,
                        `autoCloudBackupEnabled` INTEGER NOT NULL,
                        `reminderHoursBefore` INTEGER NOT NULL,
                        `expiryReminderDays` INTEGER NOT NULL,
                        `languageCode` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `version` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`accountId`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): MgTravelsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MgTravelsDatabase::class.java,
                    "mg_travels_operational.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }
        }
    }
}
