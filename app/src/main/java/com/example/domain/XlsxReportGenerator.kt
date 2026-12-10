package com.example.domain

import android.content.Context
import com.example.core.DateTimeUtils
import com.example.data.local.BookingEntity
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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

/**
 * Generates genuine Excel-compatible OOXML (.xlsx) workbooks with:
 * - MG TRAVELS title & summary branding rows
 * - Bold column headers (all 27 mandatory columns)
 * - Auto-filter enabled across columns A..AA
 * - Explicit column widths
 * - INR ₹ currency formatting
 * - Live Excel SUM / COUNTA formulas for Total Bookings, Total Revenue, Received, Pending
 * - Highlighted payment & booking status cell fills
 */
object XlsxReportGenerator {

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

    fun generateReport(
        context: Context,
        periodType: String,
        periodKey: String,
        bookings: List<BookingEntity>
    ): GeneratedExcelReport {
        val reportsDir = File(context.filesDir, "reports").apply { mkdirs() }
        return generateReportToDir(reportsDir, periodType, periodKey, bookings)
    }

    fun generateReportToDir(
        reportsDir: File,
        periodType: String,
        periodKey: String,
        bookings: List<BookingEntity>
    ): GeneratedExcelReport {
        reportsDir.mkdirs()
        val fileName = when (periodType) {
            "DAILY" -> "MG_TRAVELS_${periodKey}.xlsx"
            "WEEKLY" -> "MG_TRAVELS_WEEK_${periodKey}.xlsx"
            "MONTHLY" -> "MG_TRAVELS_MONTH_${periodKey}.xlsx"
            else -> "MG_TRAVELS_YEAR_${periodKey}.xlsx"
        }
        val outFile = File(reportsDir, fileName)

        val sorted = bookings.sortedBy { it.bookingCode }
        val totalRevenue = sorted.sumOf { it.totalAmount }
        val totalReceived = sorted.sumOf { it.advancePayment }
        val totalPending = sorted.sumOf { it.remainingAmount }

        val sheetXml = buildSheetXml(periodType, periodKey, sorted)

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            writeEntry(zip, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeEntry(zip, "_rels/.rels", ROOT_RELS_XML)
            writeEntry(zip, "xl/workbook.xml", WORKBOOK_XML)
            writeEntry(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
            writeEntry(zip, "xl/styles.xml", STYLES_XML)
            writeEntry(zip, "xl/worksheets/sheet1.xml", sheetXml)
        }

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

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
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
        bookings: List<BookingEntity>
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

        // Row 1: Brand Title
        sb.append("""<row r="1" ht="28" customHeight="1">""")
        sb.append(strCell("A1", "MG TRAVELS — $periodType BOOKING REPORT ($periodKey)", 1))
        sb.append("""</row>""")

        // Row 2: Generated timestamp
        sb.append("""<row r="2" ht="20" customHeight="1">""")
        sb.append(strCell("A2", "Generated: ${DateTimeUtils.todayDateString()} ${DateTimeUtils.currentTime12String()} | Currency: INR (₹)", 2))
        sb.append("""</row>""")

        // Row 4: Bold Header Row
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

        // Totals Row with Live Excel Formulas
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
