package com.mgtravels.desktop

import com.mgtravels.desktop.data.DesktopDatabase
import com.mgtravels.desktop.data.DesktopRepository
import com.mgtravels.desktop.platform.DesktopPdfReceiptGenerator
import com.mgtravels.desktop.platform.WindowsLocalBackupStorage
import com.mgtravels.desktop.platform.WindowsSecurePrefs
import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.model.BookingRecord
import com.mgtravels.shared.model.DriverRecord
import com.mgtravels.shared.model.PendingSyncOpRecord
import com.mgtravels.shared.model.VehicleRecord
import com.mgtravels.shared.remote.AppwriteClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopAppTests {

    @Test
    fun sqliteDatabasePersistsBookingsDriversVehiclesAndPendingSyncOps() {
        val dir = Files.createTempDirectory("mg_db_test").toFile()
        try {
            val db = DesktopDatabase(File(dir, "test_mg.db"))
            val today = DateTimeUtils.todayDateString()

            val driver = DriverRecord(
                id = "DRV-1",
                accountId = "acc_1",
                name = "Mahesh",
                mobile = "9876543210",
                whatsappNumber = "9876543210",
                licenceNumber = "DL-12345",
                licenceExpiryDate = today
            )
            db.upsertDriver(driver)
            assertEquals(1, db.getDriversOnce("acc_1").size)

            val vehicle = VehicleRecord(
                id = "VEH-1",
                accountId = "acc_1",
                name = "Swift Dzire",
                registrationNumber = "RJ14AB1111",
                insuranceExpiryDate = today,
                fitnessExpiryDate = today,
                permitExpiryDate = today
            )
            db.upsertVehicle(vehicle)
            assertEquals(1, db.getVehiclesOnce("acc_1").size)

            val booking = BookingRecord(
                id = "BK-100",
                accountId = "acc_1",
                bookingCode = "MG-2026-100",
                bookingDate = today,
                journeyDate = today,
                pickupTime = "08:30 AM",
                customerName = "Anita Verma",
                customerMobile = "9001122334",
                customerWhatsApp = "9001122334",
                pickupAddress = "Delhi",
                destinationAddress = "Agra",
                totalAmount = 3800.0,
                advancePayment = 1000.0,
                remainingAmount = 2800.0,
                paymentStatus = "Partially Paid",
                bookingStatus = "Confirmed"
            )
            db.upsertBooking(booking)
            val loaded = db.getBookingsOnce("acc_1")
            assertEquals(1, loaded.size)
            assertEquals("Anita Verma", loaded[0].customerName)

            db.upsertPendingOp(
                PendingSyncOpRecord(
                    id = "OP-1",
                    accountId = "acc_1",
                    collectionName = "bookings",
                    recordId = "BK-100",
                    operation = "UPSERT",
                    payloadJson = "{}",
                    localVersion = 1,
                    queuedAt = System.currentTimeMillis()
                )
            )
            assertEquals(1, db.getPendingOpsOnce("acc_1").size)
            db.deletePendingOp("OP-1")
            assertEquals(0, db.getPendingOpsOnce("acc_1").size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsSecurePrefsEncryptsAndReloadsSessionAcrossRestarts() {
        val dir = Files.createTempDirectory("mg_prefs_test").toFile()
        try {
            val prefs1 = WindowsSecurePrefs(dir)
            assertEquals("https://sgp.cloud.appwrite.io/v1", prefs1.currentState().appwriteEndpoint)
            assertEquals("6b1a8689001d0d790c48", prefs1.currentState().appwriteProjectId)
            assertEquals("6b1aa182000c75d53cd8", prefs1.currentState().appwriteDatabaseId)
            assertEquals("mg_travels_excel_backups", prefs1.currentState().appwriteBucketId)
            prefs1.saveAppwriteConfig("https://cloud.appwrite.io/v1", "my_proj", "mg_travels_db", "mg_travels_excel_backups")
            prefs1.saveSession(
                accountId = "user_1",
                username = "mgowner",
                email = "owner@mgtravels.in",
                displayName = "MG Owner",
                sessionId = "sess_1",
                sessionSecret = "super_secret_cookie_token",
                authMode = "APPWRITE"
            )

            // Re-open from disk simulating Windows desktop app restart
            val prefs2 = WindowsSecurePrefs(dir)
            assertTrue(prefs2.currentState().isLoggedIn)
            assertEquals("my_proj", prefs2.currentState().appwriteProjectId)
            assertEquals("super_secret_cookie_token", prefs2.getDecryptedSessionToken())

            prefs2.clearSession()
            assertFalse(prefs2.currentState().isLoggedIn)
            assertEquals("", prefs2.getDecryptedSessionToken())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsLocalBackupStorageOrganizesFoldersAndPreventsOverwriting() = runTest {
        val dir = Files.createTempDirectory("mg_local_backup_test").toFile()
        try {
            val storage = WindowsLocalBackupStorage()
            val first = storage.saveXlsxBackup("14-12-2026", "14-12-2026.xlsx", byteArrayOf(1, 2, 3), dir.absolutePath).getOrThrow()
            val second = storage.saveXlsxBackup("14-12-2026", "14-12-2026.xlsx", byteArrayOf(4, 5, 6), dir.absolutePath).getOrThrow()

            assertEquals("14-12-2026.xlsx", first.savedFileName)
            assertNotEquals(first.savedFileName, second.savedFileName)
            assertTrue(second.savedFileName.startsWith("14-12-2026_"))
            assertTrue(second.savedFileName.endsWith(".xlsx"))
            val firstFile = File(dir, "2026/December/14-12-2026.xlsx")
            val secondFile = File(dir, "2026/December/${second.savedFileName}")
            assertTrue(firstFile.exists())
            assertTrue(secondFile.exists())
            assertArrayEquals(byteArrayOf(1, 2, 3), firstFile.readBytes())
            assertArrayEquals(byteArrayOf(4, 5, 6), secondFile.readBytes())

            val listed = storage.listBackups(dir.absolutePath)
            assertEquals(2, listed.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pdfReceiptGeneratorProducesValidA4PdfFile() {
        val dir = Files.createTempDirectory("mg_pdf_test").toFile()
        try {
            val booking = BookingRecord(
                id = "BK-PDF",
                accountId = "acc_1",
                bookingCode = "MG-2026-777",
                bookingDate = "14-12-2026",
                journeyDate = "15-12-2026",
                pickupTime = "07:00 AM",
                customerName = "Rajesh Kumar",
                customerMobile = "9811122233",
                customerWhatsApp = "9811122233",
                pickupAddress = "Jaipur Junction",
                destinationAddress = "Ajmer Dargah",
                totalKilometres = 135.0,
                tripType = "Round-trip",
                vehicleName = "Toyota Ertiga",
                vehicleNumber = "RJ14CC9090",
                driverName = "Mohan",
                driverPhone = "9822233344",
                perKmRate = 14.0,
                baseCharges = 3500.0,
                tollCharges = 250.0,
                totalAmount = 3750.0,
                advancePayment = 1000.0,
                remainingAmount = 2750.0,
                paymentStatus = "Partially Paid",
                bookingStatus = "Confirmed"
            )
            val pdf = DesktopPdfReceiptGenerator.generateReceiptPdf(booking, dir)
            assertTrue(pdf.exists())
            assertTrue(pdf.length() > 1000L)
            val header = pdf.inputStream().use { inp ->
                val buf = ByteArray(5)
                inp.read(buf)
                String(buf, Charsets.US_ASCII)
            }
            assertEquals("%PDF-", header)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun appwriteSharedSyncDownloadsAndroidRecordsAndUploadsDesktopRecords() = runTest {
        val tempDir = Files.createTempDirectory("mg_appwrite_sync_test").toFile()
        val server = MockWebServer()
        val uploadedDocBodies = mutableListOf<String>()
        val androidBookingJson = """
            {
              "${'$'}id":"BK-AND-1",
              "${'$'}updatedAt":"2026-12-14T10:00:00.000+00:00",
              "id":"BK-AND-1",
              "accountId":"user_shared_1",
              "bookingCode":"BK-9001",
              "bookingDate":"14-12-2026",
              "journeyDate":"16-12-2026",
              "pickupTime":"09:00 AM",
              "customerName":"Android Customer",
              "customerMobile":"9876500001",
              "customerWhatsApp":"9876500001",
              "pickupAddress":"Jaipur",
              "destinationAddress":"Jodhpur",
              "totalKilometres":335.0,
              "tripType":"One-way",
              "baseCharges":4700.0,
              "totalAmount":4700.0,
              "advancePayment":1000.0,
              "remainingAmount":3700.0,
              "paymentStatus":"Partially Paid",
              "bookingStatus":"Confirmed",
              "isDeleted":false,
              "version":2,
              "syncStatus":"SYNCED"
            }
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/account/sessions/email") && request.method == "POST" ->
                        MockResponse().setResponseCode(201).setBody(
                            """{"${'$'}id":"sess_win_1","userId":"user_shared_1","secret":"tok_shared_secret"}"""
                        )
                    path.endsWith("/account") && request.method == "GET" ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"${'$'}id":"user_shared_1","email":"owner@mgtravels.in","name":"MG Owner"}"""
                        )
                    path.contains("/databases/mg_travels_db/collections/bookings/documents") && request.method == "GET" ->
                        MockResponse().setResponseCode(200).setBody("""{"documents":[$androidBookingJson]}""")
                    path.contains("/databases/mg_travels_db/collections/") && request.method == "GET" ->
                        MockResponse().setResponseCode(200).setBody("""{"documents":[]}""")
                    path.contains("/databases/mg_travels_db/collections/") && request.method == "PATCH" ->
                        MockResponse().setResponseCode(404).setBody("""{"message":"Not found"}""")
                    path.contains("/databases/mg_travels_db/collections/") && request.method == "POST" -> {
                        uploadedDocBodies += request.body.readUtf8()
                        MockResponse().setResponseCode(201).setBody("""{"${'$'}id":"BK-WIN-1","${'$'}updatedAt":"2026-12-14T11:00:00.000+00:00"}""")
                    }
                    path.contains("/storage/buckets/mg_travels_excel_backups/files") && request.method == "GET" ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"files":[{"${'$'}id":"f_1","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/14-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":2048,"${'$'}createdAt":"2026-12-14T10:00:00.000+00:00","${'$'}updatedAt":"2026-12-14T10:00:00.000+00:00"}]}"""
                        )
                    path.contains("/storage/buckets/mg_travels_excel_backups/files") && request.method == "POST" ->
                        MockResponse().setResponseCode(201).setBody(
                            """{"${'$'}id":"f_up_1","bucketId":"mg_travels_excel_backups","name":"MG-TRAVELS-EXCEL/2026/December/14-12-2026.xlsx","mimeType":"${AppwriteClient.XLSX_MIME}","sizeOriginal":2048,"${'$'}createdAt":"2026-12-14T10:00:00.000+00:00","${'$'}updatedAt":"2026-12-14T10:00:00.000+00:00"}"""
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        try {
            val db = DesktopDatabase(File(tempDir, "sync.db"))
            val prefs = WindowsSecurePrefs(File(tempDir, "prefs"))
            prefs.saveAppwriteConfig(
                endpoint = server.url("/v1").toString(),
                projectId = "mg_proj_live",
                databaseId = "mg_travels_db",
                bucketId = "mg_travels_excel_backups"
            )
            val repo = DesktopRepository(
                db = db,
                prefs = prefs,
                localBackupStorage = WindowsLocalBackupStorage(),
                networkCheck = { true },
                stagingReportsDir = File(tempDir, "staging"),
                receiptsDir = File(tempDir, "receipts")
            )

            val loginMsg = repo.login("owner@mgtravels.in", "Password123").getOrThrow()
            assertTrue(loginMsg.contains("Appwrite"))
            assertEquals("user_shared_1", prefs.currentState().accountId)

            // Verify Android booking synced down to Windows SQLite database
            val syncedBookings = db.getBookingsOnce("user_shared_1")
            assertEquals(1, syncedBookings.size)
            assertEquals("Android Customer", syncedBookings[0].customerName)
            assertEquals("BK-9001", syncedBookings[0].bookingCode)

            // Verify cloud Excel listing works with shared bucket ID
            val cloudFiles = repo.listAppwriteStorageBackups().getOrThrow()
            assertEquals(1, cloudFiles.size)
            assertEquals("14-12-2026.xlsx", AppwriteClient.shortFileName(cloudFiles[0]))

            // Create booking on Windows and verify it pushes to Appwrite bookings collection
            repo.saveBooking(
                BookingRecord(
                    id = "BK-WIN-1",
                    accountId = "user_shared_1",
                    bookingCode = "BK-9002",
                    bookingDate = "14-12-2026",
                    journeyDate = "17-12-2026",
                    pickupTime = "11:00 AM",
                    customerName = "Windows Customer",
                    customerMobile = "9876500002",
                    customerWhatsApp = "9876500002",
                    pickupAddress = "Udaipur",
                    destinationAddress = "Mount Abu",
                    baseCharges = 3200.0
                )
            )
            assertTrue(uploadedDocBodies.any { it.contains("BK-WIN-1") && it.contains("Windows Customer") })
        } finally {
            server.shutdown()
            tempDir.deleteRecursively()
        }
    }
}
