package com.mgtravels.shared

import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.domain.*
import com.mgtravels.shared.model.*
import com.mgtravels.shared.remote.AppwriteClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SharedCoreTests {

    private fun sampleBooking(
        id: String = "BK-1",
        code: String = "MG-2026-001",
        total: Double = 4500.0,
        advance: Double = 1500.0,
        bookingStatus: String = "Confirmed",
        paymentStatus: String = "Partially Paid",
        journeyDate: String = DateTimeUtils.todayDateString()
    ) = BookingRecord(
        id = id,
        accountId = "acc_1",
        bookingCode = code,
        bookingDate = DateTimeUtils.todayDateString(),
        journeyDate = journeyDate,
        pickupTime = "10:00 AM",
        customerName = "Ramesh Sharma",
        customerMobile = "9876543210",
        customerWhatsApp = "9876543210",
        pickupAddress = "Jaipur Airport",
        destinationAddress = "Udaipur City Palace",
        totalKilometres = 395.0,
        tripType = "One-way",
        vehicleId = "VEH-1",
        vehicleName = "Innova Crysta",
        vehicleNumber = "RJ14TA1234",
        driverId = "DRV-1",
        driverName = "Suresh Singh",
        driverPhone = "9123456789",
        perKmRate = 18.0,
        baseCharges = 4000.0,
        tollCharges = 500.0,
        totalAmount = total,
        advancePayment = advance,
        remainingAmount = (total - advance).coerceAtLeast(0.0),
        paymentStatus = paymentStatus,
        bookingStatus = bookingStatus
    )

    @Test
    fun xlsxReportEngineRoundTripsAllBookingsCleanly() {
        val tempDir = Files.createTempDirectory("mg_xlsx_test").toFile()
        try {
            val b1 = sampleBooking()
            val b2 = sampleBooking(
                id = "BK-2",
                code = "MG-2026-002",
                total = 2200.0,
                advance = 2200.0,
                bookingStatus = "Completed",
                paymentStatus = "Fully Received"
            )
            val generated = XlsxReportEngine.generateReportToDir(
                reportsDir = tempDir,
                periodType = "DAILY",
                periodKey = b1.journeyDate,
                bookings = listOf(b1, b2)
            )
            assertTrue(generated.file.exists())
            assertTrue(generated.file.length() > 500L)
            assertEquals(2, generated.bookingCount)
            assertEquals(6700.0, generated.totalRevenue, 0.01)

            val parsed = XlsxReportEngine.parseBookingsFromXlsx(generated.file.readBytes(), "acc_1").getOrThrow()
            assertEquals(2, parsed.size)
            assertEquals("MG-2026-001", parsed[0].bookingCode)
            assertEquals("Ramesh Sharma", parsed[0].customerName)
            assertEquals(4500.0, parsed[0].totalAmount, 0.01)
            assertEquals(3000.0, parsed[0].remainingAmount, 0.01)
            assertEquals("Fully Received", parsed[1].paymentStatus)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun analyticsEngineExcludesCancelledFromRevenueAndTracksPending() {
        val active = sampleBooking(id = "B1", code = "MG-1", total = 5000.0, advance = 2000.0, bookingStatus = "Confirmed")
        val cancelled = sampleBooking(id = "B2", code = "MG-2", total = 8000.0, advance = 500.0, bookingStatus = "Cancelled")
        val snap = AnalyticsEngine.computeSnapshot(
            filteredBookings = listOf(active, cancelled),
            allAccountBookings = listOf(active, cancelled),
            payments = emptyList()
        )
        assertEquals(2, snap.totalBookings)
        assertEquals(1, snap.cancelledBookings)
        assertEquals(5000.0, snap.totalBookingRevenue, 0.01)
        assertEquals(2500.0, snap.totalAdvanceCollected, 0.01)
        assertEquals(500.0, snap.cancelledCollectedAmount, 0.01)
        assertEquals(3000.0, snap.pendingPayments, 0.01)
    }

    @Test
    fun reminderEvaluatorEmitsWithoutDuplicates() {
        val now = System.currentTimeMillis()
        val today = DateTimeUtils.formatDate(now)
        val booking = sampleBooking(journeyDate = today, advance = 1000.0, total = 4500.0)
        val driver = DriverRecord(
            id = "DRV-1",
            accountId = "acc_1",
            name = "Vikram",
            mobile = "9999988888",
            whatsappNumber = "9999988888",
            licenceNumber = "RJ14-2020-99",
            licenceExpiryDate = today
        )
        val first = ReminderEvaluator.evaluateReminders(
            accountId = "acc_1",
            bookings = listOf(booking),
            drivers = listOf(driver),
            vehicles = emptyList(),
            existingNotificationIds = emptySet(),
            nowMillis = now
        )
        assertTrue(first.any { it.category == "PAYMENT" })
        assertTrue(first.any { it.category == "LICENCE_EXPIRY" })
        assertTrue(first.any { it.category == "SUMMARY" })

        val second = ReminderEvaluator.evaluateReminders(
            accountId = "acc_1",
            bookings = listOf(booking),
            drivers = listOf(driver),
            vehicles = emptyList(),
            existingNotificationIds = first.map { it.id }.toSet(),
            nowMillis = now
        )
        assertTrue(second.isEmpty())
    }

    @Test
    fun appwriteUserPermissionsNeverIncludeCreateScopeAndListsAndUploadsWork() = runTest {
        val perms = AppwriteClient.userPermissions("user_abc")
        assertEquals(listOf("read(\"user:user_abc\")", "update(\"user:user_abc\")", "delete(\"user:user_abc\")"), perms)
        assertFalse(perms.any { it.contains("create(") })

        val server = MockWebServer()
        server.start()
        try {
            val client = AppwriteClient()
            val baseUrl = server.url("/v1").toString()

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"${'$'}id":"file_123","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/14-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":1234,"${'$'}createdAt":"2026-12-14T10:00:00.000+00:00","${'$'}updatedAt":"2026-12-14T10:00:00.000+00:00"}""")
            )
            val uploaded = client.uploadStorageFile(
                endpoint = baseUrl,
                projectId = "proj_1",
                bucketId = "mg_travels_excel_backups",
                fileId = "unique()",
                fileName = "MG-TRAVELS-EXCEL/2026/December/14-12-2026.xlsx",
                bytes = byteArrayOf(1, 2, 3, 4),
                accountId = "user_abc",
                sessionSecret = "valid_session_secret"
            ).getOrThrow()
            assertEquals("file_123", uploaded.id)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"files":[{"${'$'}id":"file_123","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/14-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":1234,"${'$'}createdAt":"2026-12-14T10:00:00.000+00:00","${'$'}updatedAt":"2026-12-14T10:00:00.000+00:00"}]}""")
            )
            val listed = client.listStorageFiles(
                endpoint = baseUrl,
                projectId = "proj_1",
                bucketId = "mg_travels_excel_backups",
                sessionSecret = "valid_session_secret"
            ).getOrThrow()
            assertEquals(1, listed.size)
            assertEquals("14-12-2026.xlsx", AppwriteClient.shortFileName(listed.first()))
            assertEquals("2026 / December", AppwriteClient.yearMonthFolderLabel(listed.first()))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun dualBackupCoordinatorRunsLocalOfflineAndCloudSeparately() = runTest {
        val tempRoot = Files.createTempDirectory("mg_dual_backup_test").toFile()
        val staging = File(tempRoot, "staging").apply { mkdirs() }
        val localOut = File(tempRoot, "docs")
        try {
            val storage = object : LocalBackupStorage {
                override suspend fun saveXlsxBackup(dateKey: String, preferredFileName: String, bytes: ByteArray, customRootDir: String): Result<LocalBackupWriteResult> {
                    val (y, m) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
                    val dir = File(File(localOut, y), m).apply { mkdirs() }
                    val f = File(dir, LocalBackupNaming.resolveNonOverwritingFileName(preferredFileName, dir.list()?.toSet().orEmpty()))
                    f.writeBytes(bytes)
                    return Result.success(LocalBackupWriteResult(f.name, "$y/$m", f.absolutePath, f.length()))
                }
                override suspend fun listBackups(customRootDir: String) = emptyList<LocalBackupFileItem>()
                override suspend fun readBackupBytes(item: LocalBackupFileItem) = Result.success(ByteArray(0))
            }

            val queue = linkedMapOf<String, BackupQueueRecord>()
            val store = object : DualBackupStore {
                var localSt = ""
                var cloudSt = ""
                private val cloudHashes = mutableMapOf<String, String>()
                private val localHashes = mutableMapOf<String, String>()
                override suspend fun getQueueItem(id: String) = queue[id]
                override suspend fun getPendingQueue(accountId: String) = queue.values.filter { it.accountId == accountId && it.status != "UPLOADED" }
                override suspend fun upsertQueueItem(item: BackupQueueRecord) { queue[item.id] = item }
                override suspend fun resetRetryableErrors(accountId: String) {}
                override suspend fun getCloudUploadedHash(periodKey: String) = cloudHashes[periodKey].orEmpty()
                override suspend fun recordCloudUploadedHash(periodKey: String, sha256: String) { cloudHashes[periodKey] = sha256 }
                override suspend fun getLocalSavedHash(periodKey: String) = localHashes[periodKey].orEmpty()
                override suspend fun recordLocalSavedHash(periodKey: String, sha256: String) { localHashes[periodKey] = sha256 }
                override suspend fun setLocalBackupStatus(status: String, message: String, timeMillis: Long?) { localSt = status }
                override suspend fun setCloudBackupStatus(status: String, message: String, timeMillis: Long?) { cloudSt = status }
                override suspend fun insertBackupHistory(entry: BackupHistoryRecord) {}
                override suspend fun markReportUploaded(accountId: String, periodKey: String, remoteFileId: String) {}
            }

            val coordinator = DualBackupCoordinator(staging, storage, AppwriteClient(), store)
            val booking = sampleBooking(journeyDate = "14-12-2026")
            val offlineResult = coordinator.runDualBackupForDates(
                accountId = "acc_1",
                dateKeys = listOf("14-12-2026"),
                allAccountBookings = listOf(booking),
                autoLocalEnabled = true,
                autoCloudEnabled = true,
                appwriteEndpoint = "https://cloud.appwrite.io/v1",
                appwriteProjectId = "proj_1",
                appwriteBucketId = "mg_travels_excel_backups",
                sessionSecret = "valid_secret",
                isOnline = false
            )
            assertEquals("SUCCESSFUL", offlineResult.localStatus)
            assertEquals("PENDING", offlineResult.cloudStatus)
            assertTrue(offlineResult.needsRetry)
            assertTrue(File(localOut, "2026/December/14-12-2026.xlsx").exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
