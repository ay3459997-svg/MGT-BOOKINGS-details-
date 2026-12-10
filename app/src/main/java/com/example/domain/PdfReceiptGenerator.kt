package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.example.R
import com.example.core.DateTimeUtils
import com.example.data.local.BookingEntity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object PdfReceiptGenerator {

    fun generateReceiptPdf(context: Context, booking: BookingEntity): File {
        val receiptsDir = File(context.filesDir, "receipts").apply { mkdirs() }
        val outFile = File(receiptsDir, "${booking.bookingCode}_Receipt.pdf")

        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 portrait @ 72dpi
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val navyPaint = Paint().apply { color = Color.parseColor("#0E2239") }
        val bluePaint = Paint().apply { color = Color.parseColor("#1D63DC") }
        val lightBoxPaint = Paint().apply { color = Color.parseColor("#F4F7FB") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 11f
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0E2239")
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 10.5f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightValuePaint = Paint(valuePaint).apply { textAlign = Paint.Align.RIGHT }

        // Header banner
        canvas.drawRect(0f, 0f, 595f, 108f, navyPaint)
        runCatching {
            val logoBmp = BitmapFactory.decodeResource(context.resources, R.drawable.mg_travels_logo)
            if (logoBmp != null) {
                val dest = RectF(28f, 18f, 96f, 86f)
                canvas.drawBitmap(logoBmp, null, dest, null)
            }
        }
        canvas.drawText("MG TRAVELS", 112f, 44f, titlePaint)
        canvas.drawText("Maa Gayatri Tour's & Travel — Official Booking Receipt", 112f, 64f, subWhitePaint)
        canvas.drawText("Receipt #: ${booking.bookingCode}   |   Date: ${booking.bookingDate}", 112f, 84f, subWhitePaint)

        // Status pill
        val statusColor = when (booking.paymentStatus) {
            "Fully Received" -> Color.parseColor("#16A34A")
            "Partially Paid" -> Color.parseColor("#D97706")
            else -> Color.parseColor("#DC2626")
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = statusColor }
        canvas.drawRoundRect(RectF(435f, 34f, 565f, 64f), 14f, 14f, pillPaint)
        val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(booking.paymentStatus.uppercase(), 500f, 53f, pillText)

        var y = 132f

        // Customer & Trip Info Box
        canvas.drawRoundRect(RectF(28f, y, 567f, y + 148f), 10f, 10f, lightBoxPaint)
        canvas.drawRoundRect(RectF(28f, y, 567f, y + 148f), 10f, 10f, borderPaint)
        canvas.drawText("CUSTOMER & JOURNEY DETAILS", 44f, y + 24f, headingPaint)

        drawPair(canvas, 44f, y + 46f, "Customer Name:", booking.customerName, labelPaint, valuePaint)
        drawPair(canvas, 310f, y + 46f, "Mobile:", booking.customerMobile, labelPaint, valuePaint)
        drawPair(canvas, 44f, y + 70f, "Journey Date:", "${booking.journeyDate} at ${booking.pickupTime}", labelPaint, valuePaint)
        drawPair(canvas, 310f, y + 70f, "Trip Type:", booking.tripType, labelPaint, valuePaint)
        drawPair(canvas, 44f, y + 94f, "Pickup:", booking.pickupAddress.take(46), labelPaint, valuePaint)
        drawPair(canvas, 44f, y + 116f, "Destination:", booking.destinationAddress.take(46), labelPaint, valuePaint)
        drawPair(canvas, 44f, y + 138f, "Distance:", "${booking.totalKilometres} KM", labelPaint, valuePaint)

        y += 168f

        // Vehicle & Driver Box
        canvas.drawRoundRect(RectF(28f, y, 567f, y + 84f), 10f, 10f, lightBoxPaint)
        canvas.drawRoundRect(RectF(28f, y, 567f, y + 84f), 10f, 10f, borderPaint)
        canvas.drawText("ASSIGNED VEHICLE & DRIVER", 44f, y + 24f, headingPaint)
        drawPair(canvas, 44f, y + 48f, "Vehicle:", "${booking.vehicleName.ifBlank { "Pending" }} (${booking.vehicleNumber.ifBlank { "-" }})", labelPaint, valuePaint)
        drawPair(canvas, 44f, y + 70f, "Driver:", "${booking.driverName.ifBlank { "Pending" }}  |  Ph: ${booking.driverPhone.ifBlank { "-" }}", labelPaint, valuePaint)

        y += 104f

        // Fare Breakdown Table
        canvas.drawText("FARE & PAYMENT SUMMARY (INR ₹)", 28f, y, headingPaint)
        y += 12f
        canvas.drawRect(28f, y, 567f, y + 26f, bluePaint)
        val thPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("Charge Component", 44f, y + 17f, thPaint)
        canvas.drawText("Amount", 520f, y + 17f, thPaint)
        y += 26f

        val rows = listOf(
            "Base Charges (${booking.totalKilometres} km × ${DateTimeUtils.formatInr(booking.perKmRate)}/km)" to booking.baseCharges,
            "Toll Charges" to booking.tollCharges,
            "Driver Allowance" to booking.driverCharges,
            "Night Charges" to booking.nightCharges,
            "Parking Charges" to booking.parkingCharges,
            "Additional Charges" to booking.extraCharges,
            "Discount (-)" to -booking.discount
        )
        rows.forEachIndexed { idx, (label, amt) ->
            if (idx % 2 == 0) canvas.drawRect(28f, y, 567f, y + 24f, lightBoxPaint)
            canvas.drawText(label, 44f, y + 16f, labelPaint)
            canvas.drawText(DateTimeUtils.formatInrExact(amt), 550f, y + 16f, rightValuePaint)
            y += 24f
        }

        // Totals
        canvas.drawLine(28f, y + 6f, 567f, y + 6f, borderPaint)
        y += 26f
        canvas.drawText("TOTAL AMOUNT", 44f, y, headingPaint)
        canvas.drawText(DateTimeUtils.formatInrExact(booking.totalAmount), 550f, y, rightValuePaint)
        y += 22f
        canvas.drawText("ADVANCE / RECEIVED PAYMENT", 44f, y, labelPaint)
        canvas.drawText(DateTimeUtils.formatInrExact(booking.advancePayment), 550f, y, rightValuePaint)
        y += 24f
        canvas.drawRoundRect(RectF(28f, y - 16f, 567f, y + 14f), 8f, 8f, lightBoxPaint)
        canvas.drawText("REMAINING BALANCE", 44f, y + 4f, headingPaint)
        canvas.drawText(DateTimeUtils.formatInrExact(booking.remainingAmount), 550f, y + 4f, rightValuePaint)

        // Footer
        canvas.drawText(
            "Thank you for travelling with MG TRAVELS! Status: ${booking.bookingStatus}",
            28f,
            804f,
            labelPaint
        )

        doc.finishPage(page)
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    private fun drawPair(
        canvas: Canvas,
        x: Float,
        y: Float,
        label: String,
        value: String,
        labelPaint: Paint,
        valuePaint: Paint
    ) {
        canvas.drawText(label, x, y, labelPaint)
        val w = labelPaint.measureText(label) + 8f
        canvas.drawText(value, x + w, y, valuePaint)
    }

    fun renderPdfPreviewBitmap(file: File): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount == 0) return null
                renderer.openPage(0).use { page ->
                    val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    c.drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }.getOrNull()

    fun printPdf(context: Context, file: File, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(file.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                try {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination?.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, null)
    }
}
