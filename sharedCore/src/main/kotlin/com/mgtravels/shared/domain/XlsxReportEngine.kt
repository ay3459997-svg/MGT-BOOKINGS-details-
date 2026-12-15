package com.mgtravels.shared.domain

import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.model.BookingRecord
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

data class GeneratedExcelReport(
    val file: File,
    val fileName: String,
    val periodType: String,
    val periodKey: String,
    val bookingCount: Int,
    val totalRevenue: Double,
    val totalReceived: Double,
    val totalPending: Double
)

object XlsxReportEngine {

    private val COLUMNS = listOf(
        "Booking ID", "Booking Date", "Customer Name", "Customer Mobile",
        "Pickup Location", "Destination", "Journey Date", "Journey Time",
        "Trip Type", "Vehicle Name", "Vehicle Number", "Driver Name",
        "Driver Phone", "Total Kilometres", "Per KM Rate", "Base Charges",
        "Toll Charges", "Driver Charges", "Night Charges", "Parking Charges",
        "Extra Charges", "Discount", "Total Amount", "Advance Payment",
        "Remaining Amount", "Payment Status", "Booking Status"
    )

    private val COL_WIDTHS = listOf(
        14, 14, 22, 16, 26, 26, 14, 13,
        15, 18, 16, 18, 15, 15, 14, 15,
        14, 15, 14, 15, 14, 13, 16, 16,
        17, 17, 16
    )

    fun filterBookingsForPeriod(
        allBookings: List<BookingRecord>,
        periodType: String,
        periodKey: String,
        customStartDate: String = "",
        customEndDate: String = ""
    ): List<BookingRecord> {
        val active = allBookings.filter { !it.isDeleted }
        return when (periodType) {
            "DAILY" -> active.filter { it.journeyDate == periodKey }
            "WEEKLY" -> {
                val (start, end) = DateTimeUtils.weekRangeBounds(periodKey)
                active.filter {
                    val d = DateTimeUtils.parseDateOrNull(it.journeyDate)
                    d != null && !d.before(start) && !d.after(end)
                }
            }
            "MONTHLY" -> active.filter { DateTimeUtils.monthYearKey(it.journeyDate) == periodKey }
            "YEARLY" -> active.filter { DateTimeUtils.yearKey(it.journeyDate) == periodKey }
            "CUSTOM_RANGE" -> {
                val s = DateTimeUtils.parseDateOrNull(customStartDate)
                val e = DateTimeUtils.parseDateOrNull(customEndDate)
                active.filter {
                    val d = DateTimeUtils.parseDateOrNull(it.journeyDate)
                    d != null && s != null && e != null && !d.before(s) && !d.after(e)
                }
            }
            "INCOME" -> active.filter { it.bookingStatus != "Cancelled" && (it.advancePayment > 0 || it.bookingStatus == "Completed") }
            "PENDING_PAYMENT" -> active.filter { it.bookingStatus != "Cancelled" && it.remainingAmount > 0.01 }
            "ANALYTICS" -> active
            else -> active.filter { it.journeyDate == periodKey }
        }
    }

    fun generateReportToDir(
        reportsDir: File,
        periodType: String,
        periodKey: String,
        bookings: List<BookingRecord>
    ): GeneratedExcelReport {
        reportsDir.mkdirs()
        val safeKey = periodKey.replace("/", "-").replace(" ", "_")
        val fileName = when (periodType) {
            "DAILY_BACKUP" -> "$safeKey.xlsx"
            "DAILY" -> "MG_TRAVELS_${safeKey}.xlsx"
            "WEEKLY" -> "MG_TRAVELS_WEEK_${safeKey}.xlsx"
            "MONTHLY" -> "MG_TRAVELS_MONTH_${safeKey}.xlsx"
            "YEARLY" -> "MG_TRAVELS_YEAR_${safeKey}.xlsx"
            "CUSTOM_RANGE" -> "MG_TRAVELS_RANGE_${safeKey}.xlsx"
            "INCOME" -> "MG_TRAVELS_INCOME_${safeKey}.xlsx"
            "PENDING_PAYMENT" -> "MG_TRAVELS_PENDING_${safeKey}.xlsx"
            "ANALYTICS" -> "MG_TRAVELS_ANALYTICS_${safeKey}.xlsx"
            else -> "MG_TRAVELS_${safeKey}.xlsx"
        }
        val outFile = File(reportsDir, fileName)
        val sorted = bookings.sortedWith(compareBy<BookingRecord> { it.bookingCode }.thenBy { it.id })
        val activeForSummary = sorted.filter { it.bookingStatus != "Cancelled" }
        val totalRevenue = activeForSummary.sumOf { it.totalAmount }
        val totalReceived = sorted.sumOf { it.advancePayment }
        val totalPending = activeForSummary.sumOf { it.remainingAmount }

        val bytes = generateXlsxBytes(periodType, periodKey, sorted)
        FileOutputStream(outFile).use { it.write(bytes) }

        return GeneratedExcelReport(
            file = outFile,
            fileName = fileName,
            periodType = periodType,
            periodKey = periodKey,
            bookingCount = sorted.size,
            totalRevenue = totalRevenue,
            totalReceived = totalReceived,
            totalPending = totalPending
        )
    }

    fun generateXlsxBytes(
        periodType: String,
        periodKey: String,
        bookings: List<BookingRecord>
    ): ByteArray {
        val sorted = bookings.sortedWith(compareBy<BookingRecord> { it.bookingCode }.thenBy { it.id })
        val sheetXml = buildSheetXml(periodType, periodKey, sorted)
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            writeEntry(zip, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeEntry(zip, "_rels/.rels", ROOT_RELS_XML)
            writeEntry(zip, "xl/workbook.xml", WORKBOOK_XML)
            writeEntry(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
            writeEntry(zip, "xl/styles.xml", STYLES_XML)
            writeEntry(zip, "xl/worksheets/sheet1.xml", sheetXml)
        }
        return baos.toByteArray()
    }

    fun parseBookingsFromXlsx(bytes: ByteArray, accountId: String): Result<List<BookingRecord>> = runCatching {
        var sheetXml: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "xl/worksheets/sheet1.xml" || entry.name.endsWith("sheet1.xml")) {
                    sheetXml = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zis.nextEntry
            }
        }
        val xml = sheetXml ?: throw IllegalArgumentException("Invalid Excel backup: missing sheet1.xml")
        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

        val rows = doc.getElementsByTagName("row")
        val restored = mutableListOf<BookingRecord>()
        val now = System.currentTimeMillis()

        for (i in 0 until rows.length) {
            val rowEl = rows.item(i) as? Element ?: continue
            val rowIdx = rowEl.getAttribute("r").toIntOrNull() ?: continue
            if (rowIdx < 5) continue

            val cells = rowEl.getElementsByTagName("c")
            val byCol = mutableMapOf<String, String>()
            for (cIdx in 0 until cells.length) {
                val cEl = cells.item(cIdx) as? Element ?: continue
                val ref = cEl.getAttribute("r")
                val colKey = ref.takeWhile { it.isLetter() }
                if (colKey.isBlank()) continue
                byCol[colKey] = extractCellText(cEl)
            }

            val bookingCode = byCol["A"]?.trim().orEmpty()
            if (bookingCode.isBlank() || bookingCode == "TOTALS") continue

            val customerName = byCol["C"]?.trim().orEmpty()
            val customerMobile = byCol["D"]?.trim().orEmpty()
            if (customerName.isBlank() && customerMobile.isBlank()) continue

            val totalAmt = byCol["W"]?.toDoubleOrNull() ?: 0.0
            val advanceAmt = byCol["X"]?.toDoubleOrNull() ?: 0.0
            val remainingAmt = byCol["Y"]?.toDoubleOrNull() ?: (totalAmt - advanceAmt).coerceAtLeast(0.0)
            val vehicleName = byCol["J"]?.trim().orEmpty().let { if (it == "-") "" else it }
            val vehicleNum = byCol["K"]?.trim().orEmpty().let { if (it == "-") "" else it }
            val driverName = byCol["L"]?.trim().orEmpty().let { if (it == "-") "" else it }
            val driverPhone = byCol["M"]?.trim().orEmpty().let { if (it == "-") "" else it }

            restored += BookingRecord(
                id = "BKID-RST-${bookingCode}-${UUID.nameUUIDFromBytes("$accountId:$bookingCode".toByteArray()).toString().take(8)}",
                accountId = accountId,
                bookingCode = bookingCode,
                bookingDate = byCol["B"]?.trim().orEmpty().ifBlank { DateTimeUtils.todayDateString() },
                customerName = customerName,
                customerMobile = customerMobile,
                customerWhatsApp = customerMobile,
                pickupAddress = byCol["E"]?.trim().orEmpty(),
                destinationAddress = byCol["F"]?.trim().orEmpty(),
                journeyDate = byCol["G"]?.trim().orEmpty().ifBlank { DateTimeUtils.todayDateString() },
                pickupTime = byCol["H"]?.trim().orEmpty().ifBlank { "09:00 AM" },
                tripType = byCol["I"]?.trim().orEmpty().ifBlank { "One-way" },
                vehicleName = vehicleName,
                vehicleNumber = vehicleNum,
                driverName = driverName,
                driverPhone = driverPhone,
                totalKilometres = byCol["N"]?.toDoubleOrNull() ?: 0.0,
                perKmRate = byCol["O"]?.toDoubleOrNull() ?: 0.0,
                baseCharges = byCol["P"]?.toDoubleOrNull() ?: 0.0,
                tollCharges = byCol["Q"]?.toDoubleOrNull() ?: 0.0,
                driverCharges = byCol["R"]?.toDoubleOrNull() ?: 0.0,
                nightCharges = byCol["S"]?.toDoubleOrNull() ?: 0.0,
                parkingCharges = byCol["T"]?.toDoubleOrNull() ?: 0.0,
                extraCharges = byCol["U"]?.toDoubleOrNull() ?: 0.0,
                discount = byCol["V"]?.toDoubleOrNull() ?: 0.0,
                totalAmount = totalAmt,
                advancePayment = advanceAmt,
                remainingAmount = remainingAmt,
                paymentStatus = byCol["Z"]?.trim().orEmpty().ifBlank { "Pending" },
                bookingStatus = byCol["AA"]?.trim().orEmpty().ifBlank { "Confirmed" },
                createdAt = now,
                updatedAt = now,
                version = 1,
                syncStatus = "PENDING_UPLOAD"
            )
        }
        restored
    }

    private fun extractCellText(cEl: Element): String {
        val tNodes = cEl.getElementsByTagName("t")
        if (tNodes.length > 0) return tNodes.item(0).textContent ?: ""
        val vNodes = cEl.getElementsByTagName("v")
        if (vNodes.length > 0) return vNodes.item(0).textContent ?: ""
        return ""
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        val entry = ZipEntry(name).apply { time = 0L }
        zip.putNextEntry(entry)
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun colLetter(indexZeroBased: Int): String {
        var n = indexZeroBased + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun esc(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    private fun strCell(ref: String, value: String, styleId: Int): String =
        """<c r="$ref" t="inlineStr" s="$styleId"><is><t>${esc(value)}</t></is></c>"""

    private fun numCell(ref: String, value: Double, styleId: Int): String =
        """<c r="$ref" s="$styleId"><v>$value</v></c>"""

    private fun formulaCell(ref: String, formula: String, styleId: Int): String =
        """<c r="$ref" s="$styleId"><f>$formula</f></c>"""

    private fun buildSheetXml(
        periodType: String,
        periodKey: String,
        bookings: List<BookingRecord>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<cols>""")
        COL_WIDTHS.forEachIndexed { idx, w ->
            sb.append("""<col min="${idx + 1}" max="${idx + 1}" width="$w" customWidth="1"/>""")
        }
        sb.append("""</cols>""")
        sb.append("""<sheetData>""")

        sb.append("""<row r="1" ht="28" customHeight="1">""")
        sb.append(strCell("A1", "MG TRAVELS — $periodType BOOKING REPORT ($periodKey)", 1))
        sb.append("""</row>""")

        val latestUpdated = bookings.maxOfOrNull { it.updatedAt } ?: 0L
        val subtitle = if (latestUpdated > 0L) {
            "Period: $periodKey | Last Updated: ${DateTimeUtils.formatDateTime12(latestUpdated)} | Currency: INR (₹)"
        } else {
            "Period: $periodKey | Currency: INR (₹)"
        }
        sb.append("""<row r="2" ht="20" customHeight="1">""")
        sb.append(strCell("A2", subtitle, 2))
        sb.append("""</row>""")

        val headerRow = 4
        sb.append("""<row r="$headerRow" ht="24" customHeight="1">""")
        COLUMNS.forEachIndexed { idx, title ->
            sb.append(strCell("${colLetter(idx)}$headerRow", title, 3))
        }
        sb.append("""</row>""")

        val firstDataRow = 5
        val lastDataRow = firstDataRow + bookings.size - 1

        bookings.forEachIndexed { i, b ->
            val r = firstDataRow + i
            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            sb.append(strCell("A$r", b.bookingCode, 4))
            sb.append(strCell("B$r", b.bookingDate, 4))
            sb.append(strCell("C$r", b.customerName, 4))
            sb.append(strCell("D$r", b.customerMobile, 4))
            sb.append(strCell("E$r", b.pickupAddress, 4))
            sb.append(strCell("F$r", b.destinationAddress, 4))
            sb.append(strCell("G$r", b.journeyDate, 4))
            sb.append(strCell("H$r", b.pickupTime, 4))
            sb.append(strCell("I$r", b.tripType, 4))
            sb.append(strCell("J$r", b.vehicleName.ifBlank { "-" }, 4))
            sb.append(strCell("K$r", b.vehicleNumber.ifBlank { "-" }, 4))
            sb.append(strCell("L$r", b.driverName.ifBlank { "-" }, 4))
            sb.append(strCell("M$r", b.driverPhone.ifBlank { "-" }, 4))
            sb.append(numCell("N$r", b.totalKilometres, 4))
            sb.append(numCell("O$r", b.perKmRate, 5))
            sb.append(numCell("P$r", b.baseCharges, 5))
            sb.append(numCell("Q$r", b.tollCharges, 5))
            sb.append(numCell("R$r", b.driverCharges, 5))
            sb.append(numCell("S$r", b.nightCharges, 5))
            sb.append(numCell("T$r", b.parkingCharges, 5))
            sb.append(numCell("U$r", b.extraCharges, 5))
            sb.append(numCell("V$r", b.discount, 5))
            sb.append(numCell("W$r", b.totalAmount, 5))
            sb.append(numCell("X$r", b.advancePayment, 5))
            sb.append(numCell("Y$r", b.remainingAmount, 5))

            val payStyle = when (b.paymentStatus) {
                "Fully Received" -> 6
                "Partially Paid" -> 7
                else -> 8
            }
            val bookStyle = when (b.bookingStatus) {
                "Completed", "Confirmed" -> 6
                "Ongoing" -> 7
                "Cancelled" -> 8
                else -> 4
            }
            sb.append(strCell("Z$r", b.paymentStatus, payStyle))
            sb.append(strCell("AA$r", b.bookingStatus, bookStyle))
            sb.append("""</row>""")
        }

        val totalsRow = if (bookings.isEmpty()) firstDataRow + 1 else lastDataRow + 2
        sb.append("""<row r="$totalsRow" ht="24" customHeight="1">""")
        sb.append(strCell("A$totalsRow", "TOTALS", 9))
        if (bookings.isNotEmpty()) {
            sb.append(formulaCell("B$totalsRow", "COUNTA(A$firstDataRow:A$lastDataRow)", 9))
            sb.append(strCell("C$totalsRow", "Bookings Count", 9))
            sb.append(formulaCell("W$totalsRow", "SUM(W$firstDataRow:W$lastDataRow)", 10))
            sb.append(formulaCell("X$totalsRow", "SUM(X$firstDataRow:X$lastDataRow)", 10))
            sb.append(formulaCell("Y$totalsRow", "SUM(Y$firstDataRow:Y$lastDataRow)", 10))
        } else {
            sb.append(numCell("B$totalsRow", 0.0, 9))
            sb.append(numCell("W$totalsRow", 0.0, 10))
            sb.append(numCell("X$totalsRow", 0.0, 10))
            sb.append(numCell("Y$totalsRow", 0.0, 10))
        }
        sb.append("""</row>""")

        sb.append("""</sheetData>""")
        val filterEnd = if (bookings.isEmpty()) headerRow else lastDataRow
        sb.append("""<autoFilter ref="A$headerRow:AA$filterEnd"/>""")
        sb.append("""</worksheet>""")
        return sb.toString()
    }

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private const val WORKBOOK_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="MG TRAVELS Report" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

    private const val WORKBOOK_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="1">
    <numFmt numFmtId="164" formatCode="[$₹-4009]#,##0.00"/>
  </numFmts>
  <fonts count="5">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="15"/><color rgb="FF0E2E47"/><name val="Calibri"/></font>
    <font><sz val="10"/><color rgb="FF475569"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
  </fonts>
  <fills count="6">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1D63DC"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFD1FAE5"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEF3C7"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEE2E2"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="11">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="3" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"/>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>
    <xf numFmtId="0" fontId="4" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
    <xf numFmtId="0" fontId="4" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
    <xf numFmtId="0" fontId="4" fillId="5" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
    <xf numFmtId="0" fontId="4" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
    <xf numFmtId="164" fontId="4" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1"/>
  </cellXfs>
</styleSheet>"""
}
