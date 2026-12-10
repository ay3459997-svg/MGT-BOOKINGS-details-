package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.squareup.moshi.JsonClass

/**
 * 1. Accounts (local operational mirror of authenticated Appwrite account or offline vault)
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val username: String,
    val email: String,
    val displayName: String,
    val passwordHash: String = "", // Salted SHA-256 hash for offline verification only; never plain-text
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1
)

/**
 * 2. Authentication sessions
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "auth_sessions", indices = [Index("accountId")])
data class AuthSessionEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "Android",
    val ipAddress: String = "",
    val isCurrent: Boolean = false,
    val isRevoked: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000
)

/**
 * 3. Devices
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "devices", indices = [Index("accountId")])
data class DeviceEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val deviceName: String,
    val osType: String = "Android",
    val osVersion: String = "",
    val lastActiveAt: Long = System.currentTimeMillis(),
    val isCurrentDevice: Boolean = true,
    val isTrusted: Boolean = true
)

/**
 * 4. Drivers
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "drivers", indices = [Index("accountId")])
data class DriverEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val name: String,
    val mobile: String,
    val whatsappNumber: String,
    val address: String = "",
    val licenceNumber: String,
    val licenceExpiryDate: String, // DD-MM-YYYY
    val availabilityStatus: String = "Available", // Available, On Trip, Off Duty
    val assignedVehicleId: String = "",
    val notes: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 5. Vehicles
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "vehicles", indices = [Index("accountId")])
data class VehicleEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val name: String,
    val registrationNumber: String,
    val model: String = "",
    val vehicleType: String = "Sedan", // Sedan, SUV, Hatchback, Tempo Traveller, Luxury
    val seatingCapacity: Int = 4,
    val insuranceExpiryDate: String, // DD-MM-YYYY
    val fitnessExpiryDate: String,   // DD-MM-YYYY
    val permitExpiryDate: String,    // DD-MM-YYYY
    val availabilityStatus: String = "Available", // Available, On Trip, Maintenance
    val defaultPerKmRate: Double = 14.0,
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 6. Bookings (Customer details exist ONLY inside booking records — zero separate customer table)
 */
@JsonClass(generateAdapter = true)
@Entity(
    tableName = "bookings",
    indices = [Index("accountId"), Index("journeyDate"), Index("driverId"), Index("vehicleId")]
)
data class BookingEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val bookingCode: String, // e.g., BK-1001
    val bookingDate: String, // DD-MM-YYYY
    val journeyDate: String, // DD-MM-YYYY
    val pickupTime: String,  // hh:mm AM/PM
    // Temporary Customer Fields (strictly scoped to this booking)
    val customerName: String,
    val customerMobile: String,
    val customerWhatsApp: String,
    val pickupAddress: String,
    val destinationAddress: String,
    val specialInstructions: String = "",
    // Location & Route Coordinates
    val pickupLat: Double? = null,
    val pickupLng: Double? = null,
    val destinationLat: Double? = null,
    val destinationLng: Double? = null,
    val stopsJson: String = "[]", // JSON list of StopPoint(name, lat, lng)
    val totalKilometres: Double = 0.0,
    val tripType: String = "One-way", // One-way, Round-trip, Multiple stops
    // Assigned Fleet & Driver
    val vehicleId: String = "",
    val vehicleName: String = "",
    val vehicleNumber: String = "",
    val driverId: String = "",
    val driverName: String = "",
    val driverPhone: String = "",
    val bookingNotes: String = "",
    // Charges & Payment Totals (INR ₹)
    val perKmRate: Double = 0.0,
    val baseCharges: Double = 0.0,
    val tollCharges: Double = 0.0,
    val driverCharges: Double = 0.0,
    val nightCharges: Double = 0.0,
    val parkingCharges: Double = 0.0,
    val extraCharges: Double = 0.0,
    val discount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val advancePayment: Double = 0.0,
    val remainingAmount: Double = 0.0,
    val paymentStatus: String = "Pending", // Pending, Partially Paid, Fully Received
    val bookingStatus: String = "Confirmed", // Confirmed, Ongoing, Completed, Cancelled
    val isDeleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 7. Booking payments
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "booking_payments", indices = [Index("accountId"), Index("bookingId")])
data class BookingPaymentEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val bookingId: String,
    val bookingCode: String,
    val amount: Double,
    val paymentType: String = "Advance", // Advance, Partial, Full
    val paymentDate: String, // DD-MM-YYYY
    val paymentTime: String, // hh:mm AM/PM
    val paymentMethod: String = "UPI", // Cash, UPI, Bank Transfer, Card, Cheque
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 8. Booking status history
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "booking_status_history", indices = [Index("accountId"), Index("bookingId")])
data class BookingStatusHistoryEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val bookingId: String,
    val oldStatus: String,
    val newStatus: String,
    val note: String = "",
    val changedAt: Long = System.currentTimeMillis(),
    val changedByDevice: String = "",
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 9. Notifications
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "notifications", indices = [Index("accountId")])
data class NotificationEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val title: String,
    val message: String,
    val category: String, // JOURNEY, PAYMENT, LICENCE_EXPIRY, VEHICLE_EXPIRY, SYSTEM, SUMMARY
    val relatedRecordId: String = "",
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 10. Dual Backup history (Local Phone Storage + Appwrite Cloud Storage)
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "backup_history", indices = [Index("accountId")])
data class BackupHistoryEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val fileName: String,
    val remoteFileId: String = "",
    val storageLocation: String = "APPWRITE_STORAGE", // APPWRITE_STORAGE, LOCAL_PHONE
    val backupType: String = "XLSX_BACKUP", // XLSX_BACKUP, XLSX_LOCAL, RESTORE, REPORT
    val sha256Checksum: String,
    val sizeBytes: Long,
    val recordCount: Int,
    val status: String, // UPLOADED, SAVED_LOCAL, PENDING, FAILED, RESTORED
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 11. Report history
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "report_history", indices = [Index("accountId")])
data class ReportHistoryEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val fileName: String,
    val periodType: String, // DAILY, WEEKLY, MONTHLY, YEARLY, CUSTOM_RANGE, INCOME, PENDING_PAYMENT, ANALYTICS
    val periodKey: String,  // DD-MM-YYYY or MM-YYYY or YYYY or range
    val localFilePath: String,
    val remoteFileId: String = "",
    val storageLocation: String = "LOCAL_PHONE", // LOCAL_PHONE, APPWRITE_AND_LOCAL
    val bookingCount: Int,
    val totalRevenue: Double,
    val totalReceived: Double,
    val totalPending: Double,
    val uploadStatus: String = "LOCAL_ONLY", // UPLOADED, PENDING_RETRY, LOCAL_ONLY
    val generatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1
)

/**
 * 12. WhatsApp message history
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "whatsapp_message_history", indices = [Index("accountId"), Index("bookingId")])
data class WhatsAppMessageHistoryEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val bookingId: String,
    val recipientRole: String, // CUSTOMER, DRIVER
    val recipientName: String,
    val recipientPhone: String,
    val messageType: String, // BOOKING_CONFIRMATION, DRIVER_ASSIGNMENT, PAYMENT_REMINDER, TRIP_REMINDER, RECEIPT
    val messagePreview: String,
    val status: String = "OPENED_IN_WHATSAPP", // Never claim delivered via click-to-chat
    val sentAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 13. Application settings (cloud-synced user preferences)
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val accountId: String,
    val businessName: String = "MG TRAVELS",
    val defaultPerKmRate: Double = 14.0,
    val defaultNightCharge: Double = 300.0,
    val defaultDriverAllowance: Double = 400.0,
    val autoLocalBackupEnabled: Boolean = true,
    val autoCloudBackupEnabled: Boolean = true,
    val reminderHoursBefore: Int = 2,
    val expiryReminderDays: Int = 15,
    val languageCode: String = "en",
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

/**
 * 14. Synchronization history
 */
@JsonClass(generateAdapter = true)
@Entity(tableName = "sync_history", indices = [Index("accountId")])
data class SyncHistoryEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val direction: String, // TWO_WAY, UPLOAD, DOWNLOAD
    val status: String,    // SUCCESS, OFFLINE, CONFLICT, ERROR
    val uploadedCount: Int = 0,
    val downloadedCount: Int = 0,
    val conflictCount: Int = 0,
    val message: String = "",
    val syncedAt: Long = System.currentTimeMillis()
)

/**
 * Offline sync outbox queue in Room SQLite
 */
@Entity(tableName = "pending_sync_ops", indices = [Index("accountId")])
data class PendingSyncOpEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val collectionName: String,
    val recordId: String,
    val operation: String, // UPSERT, DELETE
    val payloadJson: String,
    val localVersion: Int,
    val queuedAt: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
    val lastError: String = ""
)

/**
 * Durable Appwrite Cloud Storage .xlsx backup queue (MG-TRAVELS-EXCEL/<Year>/<Month>/<dd-MM-yyyy>.xlsx)
 */
@Entity(tableName = "cloud_backup_queue", indices = [Index("accountId")])
data class BackupQueueEntity(
    @PrimaryKey val id: String, // XLSX_<accountId>_<periodKey>
    val accountId: String,
    val periodKey: String, // dd-MM-yyyy
    val remoteFileName: String, // MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx
    val displayFileName: String, // 10-12-2026.xlsx
    val localFilePath: String,
    val sha256Checksum: String,
    val bookingCount: Int,
    val status: String = "PENDING", // PENDING, UPLOADING, FAILED_RETRY, UPLOADED
    val remoteFileId: String = "",
    val retryCount: Int = 0,
    val lastError: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class StopPoint(
    val name: String,
    val lat: Double? = null,
    val lng: Double? = null
)

@JsonClass(generateAdapter = true)
data class FullBackupBundle(
    val formatVersion: Int = 1,
    val accountId: String,
    val accountEmail: String,
    val exportedAt: Long,
    val drivers: List<DriverEntity>,
    val vehicles: List<VehicleEntity>,
    val bookings: List<BookingEntity>,
    val payments: List<BookingPaymentEntity>,
    val statusHistory: List<BookingStatusHistoryEntity>,
    val settings: AppSettingsEntity?
)
