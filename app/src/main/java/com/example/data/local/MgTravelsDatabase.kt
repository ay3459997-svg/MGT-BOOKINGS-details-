package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        PendingSyncOpEntity::class
    ],
    version = 1,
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

    companion object {
        @Volatile
        private var INSTANCE: MgTravelsDatabase? = null

        fun getInstance(context: Context): MgTravelsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MgTravelsDatabase::class.java,
                    "mg_travels_operational.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
