package com.mgtravels.desktop.platform

import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.model.BookingRecord
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.printing.PDFPageable
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.Color
import java.awt.image.BufferedImage
import java.awt.print.PrinterJob
import java.io.File

object DesktopPdfReceiptGenerator {

    fun generateReceiptPdf(
        booking: BookingRecord,
        outputDir: File = WindowsPaths.receiptsDir()
    ): File {
        outputDir.mkdirs()
        val outFile = File(outputDir, "${booking.bookingCode}_Receipt.pdf")

        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4) // 595 x 842 pt
            doc.addPage(page)

            val (regularFont, boldFont, supportsRupee) = loadFonts(doc)

            PDPageContentStream(doc, page).use { cs ->
                val pageW = 595f
                val pageH = 842f

                fun py(topY: Float): Float = pageH - topY

                fun safe(text: String): String {
                    val cleaned = text.replace("\n", " ").replace("\r", " ")
                    return if (supportsRupee) cleaned else cleaned.replace("₹", "Rs.")
                }

                fun fmtMoney(amount: Double): String {
                    val s = DateTimeUtils.formatInrExact(amount)
                    return if (supportsRupee) s else s.replace("₹", "Rs.")
                }

                fun drawText(text: String, x: Float, topY: Float, font: PDFont, size: Float, color: Color) {
                    cs.beginText()
                    cs.setFont(font, size)
                    cs.setNonStrokingColor(color)
                    cs.newLineAtOffset(x, py(topY))
                    cs.showText(safe(text))
                    cs.endText()
                }

                fun drawRightText(text: String, rightX: Float, topY: Float, font: PDFont, size: Float, color: Color) {
                    val s = safe(text)
                    val w = font.getStringWidth(s) / 1000f * size
                    drawText(s, rightX - w, topY, font, size, color)
                }

                fun fillRect(x: Float, topY: Float, w: Float, h: Float, color: Color) {
                    cs.setNonStrokingColor(color)
                    cs.addRect(x, pageH - topY - h, w, h)
                    cs.fill()
                }

                fun strokeRect(x: Float, topY: Float, w: Float, h: Float, color: Color, lineWidth: Float = 1f) {
                    cs.setStrokingColor(color)
                    cs.setLineWidth(lineWidth)
                    cs.addRect(x, pageH - topY - h, w, h)
                    cs.stroke()
                }

                val navy = Color(0x0E, 0x22, 0x39)
                val royalBlue = Color(0x1D, 0x63, 0xDC)
                val lightBox = Color(0xF4, 0xF7, 0xFB)
                val border = Color(0xCB, 0xD5, 0xE1)
                val slate = Color(0x47, 0x55, 0x69)
                val slateLight = Color(0xCB, 0xD5, 0xE1)
                val darkText = Color(0x0F, 0x17, 0x2A)

                // Header banner
                fillRect(0f, 0f, pageW, 108f, navy)
                runCatching {
                    val logoBytes = DesktopPdfReceiptGenerator::class.java
                        .getResourceAsStream("/images/mg_travels_logo.png")?.use { it.readBytes() }
                    if (logoBytes != null) {
                        val img = PDImageXObject.createFromByteArray(doc, logoBytes, "mg_travels_logo")
                        cs.drawImage(img, 28f, pageH - 88f, 68f, 68f)
                    }
                }
                drawText("MG TRAVELS", 112f, 44f, boldFont, 20f, Color.WHITE)
                drawText("Maa Gayatri Tour's & Travel — Official Booking Receipt", 112f, 64f, regularFont, 11f, slateLight)
                drawText("Receipt #: ${booking.bookingCode}   |   Date: ${booking.bookingDate}", 112f, 84f, regularFont, 11f, slateLight)

                // Status badge
                val badgeColor = when (booking.paymentStatus) {
                    "Fully Received" -> Color(0x16, 0xA3, 0x4A)
                    "Partially Paid" -> Color(0xD9, 0x77, 0x06)
                    else -> Color(0xDC, 0x26, 0x26)
                }
                fillRect(435f, 34f, 132f, 28f, badgeColor)
                val statusUpper = booking.paymentStatus.uppercase()
                val sw = boldFont.getStringWidth(statusUpper) / 1000f * 10f
                drawText(statusUpper, 435f + (132f - sw) / 2f, 52f, boldFont, 10f, Color.WHITE)

                var y = 128f

                // Customer & Journey Details
                fillRect(28f, y, 539f, 152f, lightBox)
                strokeRect(28f, y, 539f, 152f, border)
                drawText("CUSTOMER & JOURNEY DETAILS", 44f, y + 24f, boldFont, 12.5f, navy)

                drawText("Customer Name: ${booking.customerName}", 44f, y + 48f, boldFont, 10.5f, darkText)
                drawText("Mobile: ${booking.customerMobile}", 316f, y + 48f, boldFont, 10.5f, darkText)
                drawText("Journey Date: ${booking.journeyDate} at ${booking.pickupTime}", 44f, y + 72f, regularFont, 10.5f, darkText)
                drawText("Trip Type: ${booking.tripType}", 316f, y + 72f, regularFont, 10.5f, darkText)
                drawText("Pickup: ${booking.pickupAddress.take(62)}", 44f, y + 96f, regularFont, 10.5f, darkText)
                drawText("Destination: ${booking.destinationAddress.take(60)}", 44f, y + 118f, regularFont, 10.5f, darkText)
                drawText("Distance: ${booking.totalKilometres} KM", 44f, y + 140f, regularFont, 10.5f, slate)

                y += 172f

                // Assigned Vehicle & Driver
                fillRect(28f, y, 539f, 84f, lightBox)
                strokeRect(28f, y, 539f, 84f, border)
                drawText("ASSIGNED VEHICLE & DRIVER", 44f, y + 24f, boldFont, 12.5f, navy)
                drawText(
                    "Vehicle: ${booking.vehicleName.ifBlank { "Pending" }} (${booking.vehicleNumber.ifBlank { "-" }})",
                    44f, y + 48f, boldFont, 10.5f, darkText
                )
                drawText(
                    "Driver: ${booking.driverName.ifBlank { "Pending" }}   |   Phone: ${booking.driverPhone.ifBlank { "-" }}",
                    44f, y + 70f, regularFont, 10.5f, darkText
                )

                y += 108f

                // Fare & Payment Summary
                drawText("FARE & PAYMENT SUMMARY (INR)", 28f, y, boldFont, 13f, navy)
                y += 12f
                fillRect(28f, y, 539f, 26f, royalBlue)
                drawText("Charge Component", 44f, y + 17f, boldFont, 11f, Color.WHITE)
                drawRightText("Amount", 552f, y + 17f, boldFont, 11f, Color.WHITE)
                y += 26f

                val rateStr = if (supportsRupee) DateTimeUtils.formatInr(booking.perKmRate) else DateTimeUtils.formatInr(booking.perKmRate).replace("₹", "Rs.")
                val rows = listOf(
                    "Base Charges (${booking.totalKilometres} km x $rateStr/km)" to booking.baseCharges,
                    "Toll Charges" to booking.tollCharges,
                    "Driver Allowance" to booking.driverCharges,
                    "Night Charges" to booking.nightCharges,
                    "Parking Charges" to booking.parkingCharges,
                    "Additional Charges" to booking.extraCharges,
                    "Discount (-)" to -booking.discount
                )
                rows.forEachIndexed { idx, (label, amt) ->
                    if (idx % 2 == 0) {
                        fillRect(28f, y, 539f, 24f, lightBox)
                    }
                    drawText(label, 44f, y + 16f, regularFont, 10.5f, slate)
                    drawRightText(fmtMoney(amt), 552f, y + 16f, boldFont, 10.5f, darkText)
                    y += 24f
                }

                cs.setStrokingColor(border)
                cs.moveTo(28f, py(y + 6f))
                cs.lineTo(567f, py(y + 6f))
                cs.stroke()
                y += 26f

                drawText("TOTAL AMOUNT", 44f, y, boldFont, 12.5f, navy)
                drawRightText(fmtMoney(booking.totalAmount), 552f, y, boldFont, 12.5f, darkText)
                y += 22f

                drawText("ADVANCE / RECEIVED PAYMENT", 44f, y, regularFont, 10.5f, slate)
                drawRightText(fmtMoney(booking.advancePayment), 552f, y, boldFont, 11f, Color(0x16, 0xA3, 0x4A))
                y += 22f

                fillRect(28f, y, 539f, 30f, lightBox)
                strokeRect(28f, y, 539f, 30f, border)
                drawText("REMAINING BALANCE", 44f, y + 19f, boldFont, 12.5f, navy)
                drawRightText(fmtMoney(booking.remainingAmount), 552f, y + 19f, boldFont, 12f, darkText)

                // Footer
                drawText(
                    "Thank you for travelling with MG TRAVELS! Status: ${booking.bookingStatus}",
                    28f, 804f, regularFont, 10.5f, slate
                )
                drawRightText("Generated on Windows Desktop", 567f, 804f, regularFont, 9.5f, slate)
            }

            doc.save(outFile)
        }

        return outFile
    }

    private fun loadFonts(doc: PDDocument): Triple<PDFont, PDFont, Boolean> {
        val loadedRegular = runCatching {
            DesktopPdfReceiptGenerator::class.java.getResourceAsStream("/fonts/plus_jakarta_sans.ttf")?.use {
                PDType0Font.load(doc, it)
            }
        }.getOrNull()
        if (loadedRegular != null) {
            val loadedBold = runCatching {
                DesktopPdfReceiptGenerator::class.java.getResourceAsStream("/fonts/space_grotesk.ttf")?.use {
                    PDType0Font.load(doc, it)
                }
            }.getOrNull() ?: loadedRegular
            val supportsRupee = runCatching {
                loadedRegular.getStringWidth("₹")
                loadedBold.getStringWidth("₹")
                true
            }.getOrDefault(false)
            return Triple(loadedRegular, loadedBold, supportsRupee)
        }
        return Triple(
            PDType1Font(Standard14Fonts.FontName.HELVETICA),
            PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD),
            false
        )
    }

    fun renderPreviewImage(file: File): BufferedImage? = runCatching {
        Loader.loadPDF(file).use { doc ->
            if (doc.numberOfPages <= 0) return null
            PDFRenderer(doc).renderImageWithDPI(0, 144f)
        }
    }.getOrNull()

    fun printPdf(file: File): Result<Unit> = runCatching {
        Loader.loadPDF(file).use { doc ->
            val job = PrinterJob.getPrinterJob()
            job.jobName = file.nameWithoutExtension
            job.setPageable(PDFPageable(doc))
            if (job.printDialog()) {
                job.print()
            }
        }
    }
}
