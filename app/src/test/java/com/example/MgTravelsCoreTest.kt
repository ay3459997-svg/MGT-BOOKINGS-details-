package com.example

import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.core.KeystoreCryptoManager
import com.example.data.local.BookingEntity
import com.example.domain.WhatsAppHelper
import com.example.domain.XlsxReportGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class MgTravelsCoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun backupEncryptionAndSha256RoundTrip() {
        val accountId = "ACC-TEST-99"
        val json = """{"bookings":[{"code":"BK-1001","amount":8000}]}"""
        val hash = KeystoreCryptoManager.sha256Hex(json)
        val encrypted = KeystoreCryptoManager.encryptBackupPayload(accountId, json)
        val decrypted = KeystoreCryptoManager.decryptBackupPayload(accountId, encrypted)
        assertEquals(json, decrypted)
        assertEquals(hash, KeystoreCryptoManager.sha256Hex(decrypted!!))
    }

    @Test
    fun xlsxGeneratorProducesValidOoxmlWithAll27ColumnsAndFormulas() {
        val outDir = tempFolder.newFolder("reports")
        val booking = BookingEntity(
            id = "BKID-1",
            accountId = "ACC-1",
            bookingCode = "BK-1001",
            bookingDate = "09-12-2026",
            journeyDate = "10-12-2026",
            pickupTime = "09:30 AM",
            customerName = "Priya Sharma",
            customerMobile = "9876543210",
            customerWhatsApp = "9876543210",
            pickupAddress = "Connaught Place, Delhi",
            destinationAddress = "Indira Gandhi Airport",
            totalKilometres = 35.0,
            tripType = "One-way",
            vehicleName = "Toyota Innova",
            vehicleNumber = "UP16AB1234",
            driverName = "Rohit Verma",
            driverPhone = "9876543200",
            perKmRate = 18.0,
            baseCharges = 630.0,
            tollCharges = 120.0,
            totalAmount = 750.0,
            advancePayment = 300.0,
            remainingAmount = 450.0,
            paymentStatus = "Partially Paid",
            bookingStatus = "Confirmed"
        )
        val report = XlsxReportGenerator.generateReportToDir(outDir, "DAILY", "10-12-2026", listOf(booking))
        assertEquals("MG_TRAVELS_10-12-2026.xlsx", report.fileName)
        assertTrue(report.file.exists())
        assertEquals(750.0, report.totalRevenue, 0.01)

        ZipFile(report.file).use { zip ->
            val sheet = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText()
            assertTrue(sheet.contains("MG TRAVELS"))
            assertTrue(sheet.contains("Booking ID"))
            assertTrue(sheet.contains("Booking Status"))
            assertTrue(sheet.contains("BK-1001"))
            assertTrue(sheet.contains("SUM(W5:W5)"))
            assertTrue(sheet.contains("autoFilter"))
        }
    }

    @Test
    fun inrFormattingAndWhatsAppFormatting() {
        assertEquals("₹1,42,000", DateTimeUtils.formatInr(142000.0))
        assertEquals("919876543210", WhatsAppHelper.formatIndianPhone("9876543210"))
        val msg = WhatsAppHelper.buildCustomerConfirmationMessage(
            BookingEntity(
                id = "1", accountId = "1", bookingCode = "BK-1047",
                bookingDate = "09-12-2026", journeyDate = "10-12-2026", pickupTime = "10:00 AM",
                customerName = "Amit", customerMobile = "9876543210", customerWhatsApp = "9876543210",
                pickupAddress = "Noida", destinationAddress = "Agra",
                totalAmount = 5000.0, advancePayment = 2000.0, remainingAmount = 3000.0
            ),
            AppLanguage.EN
        )
        assertTrue(msg.contains("BK-1047"))
        assertTrue(msg.contains("₹5,000"))
    }
}
