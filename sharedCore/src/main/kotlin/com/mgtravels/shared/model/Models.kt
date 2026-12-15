package com.mgtravels.shared.model

import com.mgtravels.shared.core.DateTimeUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AccountRecord(
    val id: String,
    val username: String,
    val email: String,
    val displayName: String,
    val passwordHash: String = "",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1
)

data class AuthSessionRecord(
    val id: String,
    val accountId: String,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "Windows",
    val ipAddress: String = "",
    val isCurrent: Boolean = false,
    val isRevoked: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000
)

data class DeviceRecord(
    val id: String,
    val accountId: String,
    val deviceName: String,
    val osType: String = "Windows",
    val osVersion: String = "",
    val lastActiveAt: Long = System.currentTimeMillis(),
    val isCurrentDevice: Boolean = true,
    val isTrusted: Boolean = true
)

data class DriverRecord(
    val id: String,
    val accountId: String,
    val name: String,
    val mobile: String,
    val whatsappNumber: String,
    val address: String = "",
    val licenceNumber: String,
    val licenceExpiryDate: String,
    val availabilityStatus: String = "Available",
    val assignedVehicleId: String = "",
    val notes: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

data class VehicleRecord(
    val id: String,
    val accountId: String,
    val name: String,
    val registrationNumber: String,
    val model: String = "",
    val vehicleType: String = "Sedan",
    val seatingCapacity: Int = 4,
    val insuranceExpiryDate: String,
    val fitnessExpiryDate: String,
    val permitExpiryDate: String,
    val availabilityStatus: String = "Available",
    val defaultPerKmRate: Double = 14.0,
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

data class BookingRecord(
    val id: String,
    val accountId: String,
    val bookingCode: String,
    val bookingDate: String,
    val journeyDate: String,
    val pickupTime: String,
    val customerName: String,
    val customerMobile: String,
    val customerWhatsApp: String,
    val pickupAddress: String,
    val destinationAddress: String,
    val specialInstructions: String = "",
    val pickupLat: Double? = null,
    val pickupLng: Double? = null,
    val destinationLat: Double? = null,
    val destinationLng: Double? = null,
    val stopsJson: String = "[]",
    val totalKilometres: Double = 0.0,
    val tripType: String = "One-way",
    val vehicleId: String = "",
    val vehicleName: String = "",
    val vehicleNumber: String = "",
    val driverId: String = "",
    val driverName: String = "",
    val driverPhone: String = "",
    val bookingNotes: String = "",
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
    val paymentStatus: String = "Pending",
    val bookingStatus: String = "Confirmed",
    val isDeleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

data class BookingPaymentRecord(
    val id: String,
    val accountId: String,
    val bookingId: String,
    val bookingCode: String,
    val amount: Double,
    val paymentType: String = "Advance",
    val paymentDate: String,
    val paymentTime: String,
    val paymentMethod: String = "UPI",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

data class BookingStatusHistoryRecord(
    val id: String,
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

data class NotificationRecord(
    val id: String,
    val accountId: String,
    val title: String,
    val message: String,
    val category: String,
    val relatedRecordId: String = "",
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

data class BackupHistoryRecord(
    val id: String,
    val accountId: String,
    val fileName: String,
    val remoteFileId: String = "",
    val storageLocation: String = "APPWRITE_STORAGE",
    val backupType: String = "XLSX_BACKUP",
    val sha256Checksum: String,
    val sizeBytes: Long,
    val recordCount: Int,
    val status: String,
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class ReportHistoryRecord(
    val id: String,
    val accountId: String,
    val fileName: String,
    val periodType: String,
    val periodKey: String,
    val localFilePath: String,
    val remoteFileId: String = "",
    val storageLocation: String = "LOCAL_DESKTOP",
    val bookingCount: Int,
    val totalRevenue: Double,
    val totalReceived: Double,
    val totalPending: Double,
    val uploadStatus: String = "LOCAL_ONLY",
    val generatedAt: Long = System.currentTimeMillis(),
    val version: Int = 1
)

data class WhatsAppMessageRecord(
    val id: String,
    val accountId: String,
    val bookingId: String,
    val recipientRole: String,
    val recipientName: String,
    val recipientPhone: String,
    val messageType: String,
    val messagePreview: String,
    val status: String = "OPENED_IN_WHATSAPP",
    val sentAt: Long = System.currentTimeMillis(),
    val version: Int = 1,
    val syncStatus: String = "PENDING_UPLOAD"
)

data class AppSettingsRecord(
    val accountId: String,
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

data class SyncHistoryRecord(
    val id: String,
    val accountId: String,
    val direction: String,
    val status: String,
    val uploadedCount: Int = 0,
    val downloadedCount: Int = 0,
    val conflictCount: Int = 0,
    val message: String = "",
    val syncedAt: Long = System.currentTimeMillis()
)

data class PendingSyncOpRecord(
    val id: String,
    val accountId: String,
    val collectionName: String,
    val recordId: String,
    val operation: String,
    val payloadJson: String,
    val localVersion: Int,
    val queuedAt: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
    val lastError: String = ""
)

data class BackupQueueRecord(
    val id: String,
    val accountId: String,
    val periodKey: String,
    val remoteFileName: String,
    val displayFileName: String,
    val localFilePath: String,
    val sha256Checksum: String,
    val bookingCount: Int,
    val status: String = "PENDING",
    val remoteFileId: String = "",
    val retryCount: Int = 0,
    val lastError: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

data class StopPoint(
    val name: String,
    val lat: Double? = null,
    val lng: Double? = null
)

data class FullBackupBundle(
    val formatVersion: Int = 1,
    val accountId: String,
    val accountEmail: String,
    val exportedAt: Long,
    val drivers: List<DriverRecord>,
    val vehicles: List<VehicleRecord>,
    val bookings: List<BookingRecord>,
    val payments: List<BookingPaymentRecord>,
    val statusHistory: List<BookingStatusHistoryRecord>,
    val settings: AppSettingsRecord?
)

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
    val sourceLabel: String,
    val fileName: String,
    val remoteFileId: String = "",
    val bookings: List<BookingRecord>,
    val totalRevenue: Double
)

data class LocalBackupWriteResult(
    val savedFileName: String,
    val relativeFolder: String,
    val uriOrPath: String,
    val sizeBytes: Long
)

data class LocalBackupFileItem(
    val id: String,
    val fileName: String,
    val folderPath: String,
    val uriOrPath: String,
    val sizeBytes: Long,
    val modifiedAtMillis: Long
)

interface LocalBackupStorage {
    suspend fun saveXlsxBackup(
        dateKey: String,
        preferredFileName: String,
        bytes: ByteArray,
        customRootDir: String = ""
    ): Result<LocalBackupWriteResult>

    suspend fun listBackups(customRootDir: String = ""): List<LocalBackupFileItem>

    suspend fun readBackupBytes(item: LocalBackupFileItem): Result<ByteArray>
}

object LocalBackupNaming {
    fun relativeFolderForDate(dateKey: String): String {
        val (year, month) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
        return "Documents/MG TRAVELS/Backups/$year/$month"
    }

    fun resolveNonOverwritingFileName(
        desiredName: String,
        existingNames: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val cleanDesired = desiredName.ifBlank { "backup.xlsx" }
        val normalizedExisting = existingNames.map { it.lowercase(Locale.ENGLISH) }.toSet()
        if (cleanDesired.lowercase(Locale.ENGLISH) !in normalizedExisting) {
            return cleanDesired
        }
        val base = cleanDesired.substringBeforeLast('.', cleanDesired)
        val ext = cleanDesired.substringAfterLast('.', "xlsx")
        val stamp = SimpleDateFormat("HHmmss", Locale.ENGLISH).format(Date(nowMillis))
        val candidate = "${base}_$stamp.$ext"
        if (candidate.lowercase(Locale.ENGLISH) !in normalizedExisting) {
            return candidate
        }
        var seq = 2
        while (true) {
            val numbered = "${base}_${stamp}_$seq.$ext"
            if (numbered.lowercase(Locale.ENGLISH) !in normalizedExisting) {
                return numbered
            }
            seq++
        }
    }
}
