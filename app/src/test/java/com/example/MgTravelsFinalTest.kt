package com.example

import com.example.core.DateTimeUtils
import com.example.core.KeystoreCryptoManager
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.BackupQueueEntity
import com.example.data.local.BookingEntity
import com.example.data.local.BookingPaymentEntity
import com.example.data.local.DriverEntity
import com.example.data.local.VehicleEntity
import com.example.data.remote.AppwriteClient
import com.example.domain.AnalyticsDatePreset
import com.example.domain.AnalyticsEngine
import com.example.domain.DirectoryLocalBackupStorage
import com.example.domain.DualBackupCoordinator
import com.example.domain.DualBackupStore
import com.example.domain.LocalBackupNaming
import com.example.domain.ReminderEvaluator
import com.example.domain.XlsxReportGenerator
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.Date

private class InMemoryDualBackupStore : DualBackupStore {
    val queue = linkedMapOf<String, BackupQueueEntity>()
    val cloudHashes = mutableMapOf<String, String>()
    val localHashes = mutableMapOf<String, String>()
    val history = mutableListOf<BackupHistoryEntity>()
    var localStatus = "IDLE"
    var localMessage = ""
    var localTime: Long? = null
    var cloudStatus = "IDLE"
    var cloudMessage = ""
    var cloudTime: Long? = null

    override suspend fun getQueueItem(id: String): BackupQueueEntity? = queue[id]
    override suspend fun getPendingQueue(accountId: String): List<BackupQueueEntity> =
        queue.values.filter { it.accountId == accountId && it.status != "UPLOADED" }

    override suspend fun upsertQueueItem(item: BackupQueueEntity) {
        queue[item.id] = item
    }

    override suspend fun resetRetryableErrors(accountId: String) {
        queue.values.filter { it.accountId == accountId && it.status == "FAILED_RETRY" }.forEach {
            queue[it.id] = it.copy(status = "PENDING")
        }
    }

    override suspend fun getCloudUploadedHash(periodKey: String): String = cloudHashes[periodKey].orEmpty()
    override suspend fun recordCloudUploadedHash(periodKey: String, sha256: String) {
        cloudHashes[periodKey] = sha256
    }

    override suspend fun getLocalSavedHash(periodKey: String): String = localHashes[periodKey].orEmpty()
    override suspend fun recordLocalSavedHash(periodKey: String, sha256: String) {
        localHashes[periodKey] = sha256
    }

    override suspend fun setLocalBackupStatus(status: String, message: String, timeMillis: Long?) {
        localStatus = status
        localMessage = message
        if (timeMillis != null && status == "SUCCESSFUL") localTime = timeMillis
    }

    override suspend fun setCloudBackupStatus(status: String, message: String, timeMillis: Long?) {
        cloudStatus = status
        cloudMessage = message
        if (timeMillis != null && status == "SUCCESSFUL") cloudTime = timeMillis
    }

    override suspend fun insertBackupHistory(entry: BackupHistoryEntity) {
        history.add(entry)
    }

    override suspend fun markReportUploaded(accountId: String, periodKey: String, remoteFileId: String) = Unit
}

class MgTravelsFinalTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleBooking(
        id: String = "BK-1",
        code: String = "BK-1001",
        journeyDate: String = "10-12-2026",
        pickupTime: String = "02:00 PM",
        customerName: String = "Rajesh Kumar",
        totalAmount: Double = 5000.0,
        advancePayment: Double = 2000.0,
        bookingStatus: String = "Confirmed",
        vehicleName: String = "Toyota Innova",
        vehicleNumber: String = "UP16AB1234",
        pickup: String = "Noida Sector 18",
        drop: String = "IGI Airport T3"
    ): BookingEntity {
        val rem = (totalAmount - advancePayment).coerceAtLeast(0.0)
        val payStatus = when {
            totalAmount > 0 && rem <= 0.01 -> "Fully Received"
            advancePayment > 0 -> "Partially Paid"
            else -> "Pending"
        }
        return BookingEntity(
            id = id,
            accountId = "ACC-1",
            bookingCode = code,
            bookingDate = journeyDate,
            journeyDate = journeyDate,
            pickupTime = pickupTime,
            customerName = customerName,
            customerMobile = "9876543210",
            customerWhatsApp = "9876543210",
            pickupAddress = pickup,
            destinationAddress = drop,
            totalKilometres = 42.0,
            tripType = "One-way",
            vehicleName = vehicleName,
            vehicleNumber = vehicleNumber,
            driverName = "Suresh Yadav",
            driverPhone = "9811122233",
            perKmRate = 20.0,
            baseCharges = totalAmount,
            totalAmount = totalAmount,
            advancePayment = advancePayment,
            remainingAmount = rem,
            paymentStatus = payStatus,
            bookingStatus = bookingStatus
        )
    }

    @Test
    fun appwriteAuthDocumentSyncAndStorageOperations() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/v1").toString()
            val client = AppwriteClient()

            // 1. Login + Account
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"${'$'}id":"SES-DEV1","userId":"USER-42","secret":"tok-abc"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"${'$'}id":"USER-42","email":"owner@mgtravels.in","name":"MG Owner"}"""))
            val loginRes = client.loginWithEmail(baseUrl, "PROJ-1", "owner@mgtravels.in", "secret123")
            assertTrue(loginRes.isSuccess)
            val auth = loginRes.getOrThrow()
            assertEquals("USER-42", auth.userId)
            assertEquals("tok-abc", auth.sessionSecret)

            val loginReq = server.takeRequest()
            assertEquals("PROJ-1", loginReq.getHeader("X-Appwrite-Project"))
            server.takeRequest()

            // 2. Document upsert with user-scoped permissions
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not found"}"""))
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"${'$'}id":"BK-1","${'$'}updatedAt":"2026-12-10T10:00:00Z","bookingCode":"BK-1001"}"""))
            val docRes = client.upsertDocument(
                endpoint = baseUrl,
                projectId = "PROJ-1",
                databaseId = "mg_travels_db",
                collectionId = "bookings",
                documentId = "BK-1",
                accountId = "USER-42",
                dataJson = """{"bookingCode":"BK-1001"}""",
                sessionSecret = "tok-abc"
            )
            assertTrue(docRes.isSuccess)
            server.takeRequest() // PATCH 404
            val createDocReq = server.takeRequest()
            val bodyStr = createDocReq.body.readUtf8()
            assertTrue(bodyStr.contains("""read(\"user:USER-42\")"""))
            assertTrue(bodyStr.contains("""delete(\"user:USER-42\")"""))

            // 3. Storage upload + list + download
            val sampleBytes = byteArrayOf(80, 75, 3, 4, 1, 2)
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    """{"${'$'}id":"FILE-99","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx","signature":"sig","mimeType":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","sizeOriginal":6,"${'$'}createdAt":"2026-12-10T10:05:00Z","${'$'}updatedAt":"2026-12-10T10:05:00Z"}"""
                )
            )
            val uploadRes = client.uploadStorageFile(
                endpoint = baseUrl,
                projectId = "PROJ-1",
                bucketId = "mg_travels_excel_backups",
                fileName = "MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx",
                bytes = sampleBytes,
                accountId = "USER-42",
                sessionSecret = "tok-abc"
            )
            assertTrue(uploadRes.isSuccess)
            assertEquals("FILE-99", uploadRes.getOrNull()?.id)
            val uploadReq = server.takeRequest()
            val uploadRaw = uploadReq.body.readUtf8()
            assertTrue(uploadRaw.contains("MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun localPhoneBackupSavesByYearMonthNeverOverwritesOrDeletes() = runTest {
        val baseDir = tempFolder.newFolder("phone_docs")
        val storage = DirectoryLocalBackupStorage(baseDir)

        val b1 = sampleBooking(code = "BK-1001", journeyDate = "10-12-2026", customerName = "First Customer")
        val bytes1 = XlsxReportGenerator.generateReportToDir(tempFolder.newFolder("s1"), "DAILY", "10-12-2026", listOf(b1)).file.readBytes()

        val r1 = storage.saveXlsxBackup("10-12-2026", "10-12-2026.xlsx", bytes1).getOrThrow()
        assertEquals("10-12-2026.xlsx", r1.savedFileName)
        assertEquals("Documents/MG TRAVELS/Backups/2026/December", r1.relativeFolder)

        val b2 = sampleBooking(code = "BK-1002", journeyDate = "10-12-2026", customerName = "Second Customer")
        val bytes2 = XlsxReportGenerator.generateReportToDir(tempFolder.newFolder("s2"), "DAILY", "10-12-2026", listOf(b1, b2)).file.readBytes()

        val r2 = storage.saveXlsxBackup("10-12-2026", "10-12-2026.xlsx", bytes2).getOrThrow()
        assertNotEquals("Must not overwrite existing 10-12-2026.xlsx", "10-12-2026.xlsx", r2.savedFileName)
        assertTrue(r2.savedFileName.startsWith("10-12-2026_"))

        val listed = storage.listBackups()
        assertEquals(2, listed.size)
        assertTrue(File(r1.uriOrPath).exists())
        assertTrue(File(r2.uriOrPath).exists())
        assertEquals(bytes1.size.toLong(), File(r1.uriOrPath).length())
    }

    @Test
    fun dualBackupCoordinatorOfflineRetryAndHonestStatus() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/v1").toString()
            val store = InMemoryDualBackupStore()
            val localStorage = DirectoryLocalBackupStorage(tempFolder.newFolder("dual_phone"))
            val stagingDir = tempFolder.newFolder("staging")
            val coordinator = DualBackupCoordinator(stagingDir, localStorage, AppwriteClient(), store)
            val booking = sampleBooking(journeyDate = "10-12-2026")

            // 1. Offline: Local succeeds cleanly while Cloud reports PENDING + needsRetry=true
            val offlineRes = coordinator.runDualBackupForDates(
                accountId = "ACC-1",
                dateKeys = listOf("10-12-2026"),
                allAccountBookings = listOf(booking),
                autoLocalEnabled = true,
                autoCloudEnabled = true,
                appwriteEndpoint = baseUrl,
                appwriteProjectId = "PROJ-1",
                appwriteBucketId = "mg_travels_excel_backups",
                sessionSecret = "tok-1",
                isOnline = false
            )
            assertEquals("SUCCESSFUL", offlineRes.localStatus)
            assertEquals("PENDING", offlineRes.cloudStatus)
            assertTrue(offlineRes.needsRetry)
            assertEquals(1, localStorage.listBackups().size)

            // 2. Cloud 503 failure: must honestly report FAILED, never SUCCESSFUL
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"Storage temporarily unavailable"}"""))
            val failRes = coordinator.processPendingCloudQueue(
                accountId = "ACC-1",
                appwriteEndpoint = baseUrl,
                appwriteProjectId = "PROJ-1",
                appwriteBucketId = "mg_travels_excel_backups",
                sessionSecret = "tok-1",
                isOnline = true
            )
            assertEquals("FAILED", failRes.cloudStatus)
            assertEquals(1, failRes.failedCount)
            assertTrue(failRes.needsRetry)
            assertEquals("FAILED", store.cloudStatus)

            // 3. Retry succeeds when internet/Appwrite recovers
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    """{"${'$'}id":"FILE-RECOVERED","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/10-12-2026_retry.xlsx","mimeType":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","sizeOriginal":4096}"""
                )
            )
            store.resetRetryableErrors("ACC-1")
            val recoverRes = coordinator.processPendingCloudQueue(
                accountId = "ACC-1",
                appwriteEndpoint = baseUrl,
                appwriteProjectId = "PROJ-1",
                appwriteBucketId = "mg_travels_excel_backups",
                sessionSecret = "tok-1",
                isOnline = true
            )
            assertEquals("SUCCESSFUL", recoverRes.cloudStatus)
            assertEquals(1, recoverRes.uploadedCount)
            assertFalse(recoverRes.needsRetry)
            assertEquals("SUCCESSFUL", store.cloudStatus)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun xlsxRoundTripRestoreParsesAllBookingsCleanly() {
        val bookings = listOf(
            sampleBooking(id = "B1", code = "BK-2001", totalAmount = 4200.0, advancePayment = 1200.0),
            sampleBooking(id = "B2", code = "BK-2002", customerName = "Ananya Verma", totalAmount = 3100.0, advancePayment = 3100.0, bookingStatus = "Completed")
        )
        val report = XlsxReportGenerator.generateReportToDir(
            reportsDir = tempFolder.newFolder("xlsx_rt"),
            periodType = "CUSTOM_RANGE",
            periodKey = "01-12-2026_to_10-12-2026",
            bookings = bookings
        )
        val restored = XlsxReportGenerator.parseBookingsFromXlsx(report.file.readBytes(), "ACC-RESTORE").getOrThrow()
        assertEquals(2, restored.size)
        assertEquals("BK-2001", restored[0].bookingCode)
        assertEquals("Rajesh Kumar", restored[0].customerName)
        assertEquals(4200.0, restored[0].totalAmount, 0.01)
        assertEquals(3000.0, restored[0].remainingAmount, 0.01)
        assertEquals("Completed", restored[1].bookingStatus)
    }

    @Test
    fun reminderEvaluatorExactDateTimeWindowAndNoDuplicates() {
        // Fixed reference time: 10-12-2026 at 10:00 AM
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 10, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMillis = cal.timeInMillis
        val dateStr = DateTimeUtils.formatDate(nowMillis) // "10-12-2026"

        val bSoon = sampleBooking(id = "BK-SOON", code = "BK-3001", journeyDate = dateStr, pickupTime = "11:30 AM", totalAmount = 2500.0, advancePayment = 500.0)
        val bFar = sampleBooking(id = "BK-FAR", code = "BK-3002", journeyDate = dateStr, pickupTime = "06:00 PM", totalAmount = 2000.0, advancePayment = 2000.0)
        val driver = DriverEntity(
            id = "DR-1",
            accountId = "ACC-1",
            name = "Mohan",
            mobile = "9999999999",
            whatsappNumber = "9999999999",
            licenceNumber = "DL01-12345",
            licenceExpiryDate = "15-12-2026"
        )
        val vehicle = VehicleEntity(
            id = "VH-1",
            accountId = "ACC-1",
            name = "Dzire",
            registrationNumber = "DL01AA1111",
            insuranceExpiryDate = "12-12-2026",
            fitnessExpiryDate = "31-12-2027",
            permitExpiryDate = "31-12-2027"
        )

        val firstPass = ReminderEvaluator.evaluateReminders(
            accountId = "ACC-1",
            bookings = listOf(bSoon, bFar),
            drivers = listOf(driver),
            vehicles = listOf(vehicle),
            existingNotificationIds = emptySet(),
            reminderHoursBefore = 2,
            expiryThresholdDays = 15,
            includeSummary = true,
            nowMillis = nowMillis
        )

        assertTrue(firstPass.any { it.id.startsWith("NOTIF-TIME-BK-SOON") && it.title.contains("Pickup Soon") })
        assertTrue(firstPass.any { it.id.startsWith("NOTIF-JRN-BK-FAR") })
        assertTrue(firstPass.any { it.id.startsWith("NOTIF-PAY-BK-SOON") })
        assertTrue(firstPass.any { it.id.startsWith("NOTIF-DL-DR-1") })
        assertTrue(firstPass.any { it.id.startsWith("NOTIF-VEH-VH-1") })

        // Re-running with existingNotificationIds produces zero duplicates!
        val secondPass = ReminderEvaluator.evaluateReminders(
            accountId = "ACC-1",
            bookings = listOf(bSoon, bFar),
            drivers = listOf(driver),
            vehicles = listOf(vehicle),
            existingNotificationIds = firstPass.map { it.id }.toSet(),
            reminderHoursBefore = 2,
            expiryThresholdDays = 15,
            includeSummary = true,
            nowMillis = nowMillis
        )
        assertTrue(secondPass.isEmpty())
    }

    @Test
    fun analyticsEngineSeparatesRevenueCollectedPendingAndPresets() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 10, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMillis = cal.timeInMillis

        val todayBooking = sampleBooking(
            id = "A1", code = "BK-1", journeyDate = "10-12-2026",
            totalAmount = 5000.0, advancePayment = 2000.0, bookingStatus = "Completed",
            vehicleName = "Innova", vehicleNumber = "UP16AA0001", pickup = "Noida", drop = "Airport"
        )
        val yesterdayBooking = sampleBooking(
            id = "A2", code = "BK-2", journeyDate = "09-12-2026",
            totalAmount = 3000.0, advancePayment = 3000.0, bookingStatus = "Confirmed",
            vehicleName = "Innova", vehicleNumber = "UP16AA0001", pickup = "Noida", drop = "Agra"
        )
        val cancelledWithAdvance = sampleBooking(
            id = "A3", code = "BK-3", journeyDate = "10-12-2026",
            totalAmount = 10000.0, advancePayment = 500.0, bookingStatus = "Cancelled"
        )
        val deletedBooking = sampleBooking(
            id = "A4", code = "BK-4", journeyDate = "10-12-2026",
            totalAmount = 9999.0, advancePayment = 9999.0
        ).copy(isDeleted = true)

        val payments = listOf(
            BookingPaymentEntity("P1", "ACC-1", "A1", "BK-1", 2000.0, "Advance", "10-12-2026", "09:00 AM", "UPI"),
            BookingPaymentEntity("P2", "ACC-1", "A2", "BK-2", 3000.0, "Full", "09-12-2026", "10:00 AM", "Cash")
        )
        val all = listOf(todayBooking, yesterdayBooking, cancelledWithAdvance, deletedBooking)

        val filteredAll = AnalyticsEngine.filterBookings(all, AnalyticsDatePreset.ALL, nowMillis = nowMillis)
        assertEquals(3, filteredAll.size) // deleted excluded

        val snap = AnalyticsEngine.computeSnapshot(filteredAll, all, payments, nowMillis)
        assertEquals(3, snap.totalBookings)
        assertEquals(2, snap.todaysBookings)
        assertEquals(1, snap.completedBookings)
        assertEquals(1, snap.cancelledBookings)
        // Cancelled ₹10,000 must be excluded from booking revenue! 5000 + 3000 = 8000
        assertEquals(8000.0, snap.totalBookingRevenue, 0.01)
        // No double count of ledger + advance: 2000 + 3000 + 500 (cancelled collected) = 5500
        assertEquals(5500.0, snap.totalAdvanceCollected, 0.01)
        assertEquals(500.0, snap.cancelledCollectedAmount, 0.01)
        // Pending only counts non-cancelled: 3000
        assertEquals(3000.0, snap.pendingPayments, 0.01)
        assertEquals("Innova (UP16AA0001)", snap.topVehicles.first().label)
        assertEquals("Noida", snap.topPickupLocations.first().label)

        val todayOnly = AnalyticsEngine.filterBookings(all, AnalyticsDatePreset.TODAY, nowMillis = nowMillis)
        assertEquals(2, todayOnly.size)

        val yesterdayOnly = AnalyticsEngine.filterBookings(all, AnalyticsDatePreset.YESTERDAY, nowMillis = nowMillis)
        assertEquals(1, yesterdayOnly.size)
        assertEquals("BK-2", yesterdayOnly.first().bookingCode)

        val customEmpty = AnalyticsEngine.filterBookings(
            all, AnalyticsDatePreset.CUSTOM,
            customStartDdMmYyyy = "01-01-2025",
            customEndDdMmYyyy = "05-01-2025",
            nowMillis = nowMillis
        )
        assertTrue(customEmpty.isEmpty())
    }

    @Test
    fun appwriteStorageListFilesSupportsPaginationCursorFallbackAndMetadata() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/v1").toString()
            val client = AppwriteClient()

            // Page 1: 100 items to trigger cursorAfter pagination
            val page1Items = (1..100).joinToString(",") { idx ->
                val day = ((idx - 1) % 28) + 1
                val dd = day.toString().padStart(2, '0')
                """{"${'$'}id":"F-$idx","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/$dd-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":${1024 + idx},"${'$'}createdAt":"2026-12-10T08:00:00Z","${'$'}updatedAt":"2026-12-10T08:00:00Z"}"""
            }
            val page2Items = """{"${'$'}id":"F-101","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/November/30-11-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":4096,"${'$'}createdAt":"2026-11-30T14:30:00Z","${'$'}updatedAt":"2026-11-30T14:30:00Z"},{"${'$'}id":"F-PDF","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-RECEIPTS/BK-1001.pdf","mimeType":"application/pdf","sizeOriginal":2048,"${'$'}createdAt":"2026-12-10T09:00:00Z","${'$'}updatedAt":"2026-12-10T09:00:00Z"}"""

            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"total":102,"files":[$page1Items]}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"total":102,"files":[$page2Items]}"""))

            val listRes = client.listStorageFiles(
                endpoint = baseUrl,
                projectId = "PROJ-1",
                bucketId = "mg_travels_excel_backups",
                sessionSecret = "tok-abc"
            )
            assertTrue(listRes.isSuccess)
            val allFiles = listRes.getOrThrow()
            assertEquals(102, allFiles.size)
            val excelOnly = allFiles.filter { AppwriteClient.isExcelBackupFile(it) }
            assertEquals(101, excelOnly.size)
            assertFalse(excelOnly.any { it.id == "F-PDF" })

            val req1 = server.takeRequest()
            val req2 = server.takeRequest()
            assertTrue(req1.path!!.startsWith("/v1/storage/buckets/mg_travels_excel_backups/files"))
            assertTrue(req2.path!!.contains("cursorAfter"))
            assertTrue(req2.path!!.contains("F-100"))

            // Metadata helpers
            val novFile = excelOnly.first { it.id == "F-101" }
            assertEquals("30-11-2026.xlsx", AppwriteClient.shortFileName(novFile))
            assertEquals("2026 / November", AppwriteClient.yearMonthFolderLabel(novFile))
            assertEquals("4.0 KB", AppwriteClient.formatFileSize(novFile.sizeOriginal))
            assertTrue(AppwriteClient.formatUploadDateTime(novFile).contains("2026"))

            // HTTP 400 query syntax fallback: JSON_CURSOR(400) -> LEGACY_OFFSET(400) -> PLAIN(200)
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"message":"Invalid query"}"""))
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"message":"Invalid query syntax"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"total":1,"files":[{"${'$'}id":"F-PLAIN","bucketId":"mg_travels_excel_backups","name":"10-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":2048,"${'$'}createdAt":"2026-12-10T10:00:00Z","${'$'}updatedAt":"2026-12-10T10:00:00Z"}]}"""))
            val fallbackRes = client.listStorageFiles(baseUrl, "PROJ-1", "mg_travels_excel_backups", "tok-abc")
            assertTrue(fallbackRes.isSuccess)
            assertEquals("F-PLAIN", fallbackRes.getOrThrow().single().id)
            assertEquals("2026 / December", AppwriteClient.yearMonthFolderLabel(fallbackRes.getOrThrow().single()))
            server.takeRequest()
            server.takeRequest()
            val plainReq = server.takeRequest()
            assertEquals("/v1/storage/buckets/mg_travels_excel_backups/files", plainReq.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun appwriteStorageListFilesPropagatesApiErrorInsteadOfEmptyList() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/v1").toString()
            val client = AppwriteClient()

            server.enqueue(
                MockResponse().setResponseCode(401).setBody(
                    """{"message":"User (role: guests) missing scope (files.read)","code":401,"type":"user_unauthorized"}"""
                )
            )
            val err401 = client.listStorageFiles(baseUrl, "PROJ-1", "mg_travels_excel_backups", "bad-tok")
            assertTrue(err401.isFailure)
            assertTrue(err401.exceptionOrNull()!!.message!!.contains("missing scope (files.read)"))

            server.enqueue(
                MockResponse().setResponseCode(404).setBody(
                    """{"message":"Storage bucket with the requested ID could not be found.","code":404}"""
                )
            )
            val err404 = client.listStorageFiles(baseUrl, "PROJ-1", "mg_travels_excel_backups", "tok-ok")
            assertTrue(err404.isFailure)
            assertTrue(err404.exceptionOrNull()!!.message!!.contains("Storage bucket with the requested ID could not be found"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun appwriteLoginExtractsSessionSecretFromSetCookieBase64() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/v1").toString()
            val client = AppwriteClient()
            // Base64 of {"id":"SES-C1","secret":"cookie-sec-999"}
            val encodedCookie = "eyJpZCI6IlNFUy1DMSIsInNlY3JldCI6ImNvb2tpZS1zZWMtOTk5In0="

            // Case 1: Modern Appwrite Cloud accepts the canonical base64 cookie payload in X-Appwrite-Session
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
                    .addHeader("Set-Cookie", "a_session_PROJ1=$encodedCookie; Path=/; HttpOnly")
                    .setBody("""{"${'$'}id":"SES-C1","userId":"USER-COOKIE"}""")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"${'$'}id":"USER-COOKIE","email":"mg@travels.in","name":"MG Admin"}""")
            )

            val res1 = client.loginWithEmail(baseUrl, "PROJ1", "mg@travels.in", "pass1234")
            assertTrue(res1.isSuccess)
            assertEquals(encodedCookie, res1.getOrThrow().sessionSecret)
            server.takeRequest()
            val acctReq1 = server.takeRequest()
            assertEquals(encodedCookie, acctReq1.getHeader("X-Appwrite-Session"))

            // Case 2: Older/custom server rejects encodedCookie (401) and accepts decoded inner secret (200)
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
                    .addHeader("Set-Cookie", "a_session_PROJ1=$encodedCookie; Path=/; HttpOnly")
                    .setBody("""{"${'$'}id":"SES-C1","userId":"USER-COOKIE"}""")
            )
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Unauthorized"}"""))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"${'$'}id":"USER-COOKIE","email":"mg@travels.in","name":"MG Admin"}""")
            )

            val res2 = client.loginWithEmail(baseUrl, "PROJ1", "mg@travels.in", "pass1234")
            assertTrue(res2.isSuccess)
            assertEquals("cookie-sec-999", res2.getOrThrow().sessionSecret)
            server.takeRequest()
            server.takeRequest()
            val acctReq2 = server.takeRequest()
            assertEquals("cookie-sec-999", acctReq2.getHeader("X-Appwrite-Session"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun appwriteStorageUploadNeverSendsCreateFilePermissionAndHandlesEndToEndExcelRestore() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/v1").toString()
            val client = AppwriteClient()

            // Verify userPermissions contains only read/update/delete for the user, NEVER create(...)
            val perms = AppwriteClient.userPermissions("USER-88")
            assertEquals(3, perms.size)
            assertTrue(perms.contains("""read("user:USER-88")"""))
            assertTrue(perms.contains("""update("user:USER-88")"""))
            assertTrue(perms.contains("""delete("user:USER-88")"""))
            assertFalse(perms.any { it.startsWith("create(") })

            // Offline SES- token must fail cleanly without hitting Appwrite as guests
            val offlineUpload = client.uploadStorageFile(
                endpoint = baseUrl,
                projectId = "PROJ-1",
                bucketId = "mg_travels_excel_backups",
                fileName = "MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx",
                bytes = byteArrayOf(1, 2, 3),
                accountId = "USER-88",
                sessionSecret = "SES-offline123"
            )
            assertTrue(offlineUpload.isFailure)
            assertEquals(0, server.requestCount)

            // Generate real XLSX backup bytes
            val booking = sampleBooking(id = "B-RT", code = "BK-777", totalAmount = 6500.0, advancePayment = 2500.0)
            val xlsxBytes = XlsxReportGenerator.generateReportToDir(
                tempFolder.newFolder("e2e"),
                "DAILY_BACKUP",
                "10-12-2026",
                listOf(booking)
            ).file.readBytes()

            // 1. Upload XLSX
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    """{"${'$'}id":"FILE-777","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":${xlsxBytes.size},"${'$'}createdAt":"2026-12-10T11:00:00Z","${'$'}updatedAt":"2026-12-10T11:00:00Z"}"""
                )
            )
            val uploadRes = client.uploadStorageFile(
                endpoint = baseUrl,
                projectId = "PROJ-1",
                bucketId = "mg_travels_excel_backups",
                fileName = "MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx",
                bytes = xlsxBytes,
                accountId = "USER-88",
                sessionSecret = "valid-session-tok"
            )
            assertTrue(uploadRes.isSuccess)
            val uploadReq = server.takeRequest()
            val uploadBody = uploadReq.body.readUtf8()
            assertTrue(uploadBody.contains("""read("user:USER-88")"""))
            assertTrue(uploadBody.contains("""update("user:USER-88")"""))
            assertTrue(uploadBody.contains("""delete("user:USER-88")"""))
            assertFalse("Must never pass create() permission in createFile", uploadBody.contains("create(\"users\")"))
            assertFalse("Must never pass create() permission in createFile", uploadBody.contains("create(\"user:"))

            // 2. List XLSX
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"total":1,"files":[{"${'$'}id":"FILE-777","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":${xlsxBytes.size},"${'$'}createdAt":"2026-12-10T11:00:00Z","${'$'}updatedAt":"2026-12-10T11:00:00Z"}]}"""
                )
            )
            val listed = client.listStorageFiles(baseUrl, "PROJ-1", "mg_travels_excel_backups", "valid-session-tok").getOrThrow()
            assertEquals(1, listed.size)
            assertEquals("FILE-777", listed.single().id)
            server.takeRequest()

            // 3. Download & Restore XLSX
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(okio.Buffer().write(xlsxBytes))
            )
            val downloaded = client.downloadStorageFile(baseUrl, "PROJ-1", "mg_travels_excel_backups", "FILE-777", "valid-session-tok").getOrThrow()
            val restored = XlsxReportGenerator.parseBookingsFromXlsx(downloaded, "USER-88").getOrThrow()
            assertEquals(1, restored.size)
            assertEquals("BK-777", restored.single().bookingCode)
            assertEquals(6500.0, restored.single().totalAmount, 0.01)

            // 4. Guest permission error surfaces meaningful message instead of silent success
            server.enqueue(
                MockResponse().setResponseCode(401).setBody(
                    """{"message":"Missing \"create\" permission for role \"users\". Only [\"any\",\"guests\"] scopes are allowed and [\"users\"] was given.","code":401}"""
                )
            )
            val permErr = client.uploadStorageFile(
                endpoint = baseUrl,
                projectId = "PROJ-1",
                bucketId = "mg_travels_excel_backups",
                fileName = "MG-TRAVELS-EXCEL/2026/December/10-12-2026.xlsx",
                bytes = xlsxBytes,
                accountId = "USER-88",
                sessionSecret = "stale-tok"
            )
            assertTrue(permErr.isFailure)
            val msg = permErr.exceptionOrNull()!!.message!!
            assertTrue(msg.contains("Missing \"create\" permission"))
            assertTrue(msg.contains("mg_travels_excel_backups"))
        } finally {
            server.shutdown()
        }
    }
}


