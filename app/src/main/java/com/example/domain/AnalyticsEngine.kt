package com.example.domain

import com.example.core.DateTimeUtils
import com.example.data.local.BookingEntity
import com.example.data.local.BookingPaymentEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class AnalyticsDatePreset(val labelEn: String, val labelHi: String) {
    ALL("All Time", "सभी समय"),
    TODAY("Today", "आज"),
    YESTERDAY("Yesterday", "कल (बीता)"),
    LAST_7_DAYS("Last 7 Days", "पिछले 7 दिन"),
    LAST_30_DAYS("Last 30 Days", "पिछले 30 दिन"),
    THIS_MONTH("This Month", "इस माह"),
    PREVIOUS_MONTH("Previous Month", "पिछला माह"),
    THIS_YEAR("This Year", "इस वर्ष"),
    CUSTOM("Custom Range", "कस्टम अवधि")
}

data class ChartPoint(
    val label: String,
    val value: Double,
    val secondaryValue: Double = 0.0
)

data class RankedMetric(
    val label: String,
    val bookingCount: Int,
    val revenue: Double
)

data class BookingEarningItem(
    val bookingId: String,
    val bookingCode: String,
    val customerName: String,
    val journeyDate: String,
    val totalAmount: Double,
    val collectedAmount: Double,
    val remainingAmount: Double,
    val paymentStatus: String,
    val bookingStatus: String
)

data class AnalyticsSnapshot(
    val totalBookings: Int,
    val todaysBookings: Int,
    val thisMonthBookings: Int,
    val completedBookings: Int,
    val cancelledBookings: Int,
    val upcomingBookings: Int,
    val ongoingBookings: Int,
    // Financials (accurately separating booking value vs collected money, excluding cancelled from booking revenue)
    val totalBookingRevenue: Double,
    val totalAdvanceCollected: Double,
    val cancelledCollectedAmount: Double,
    val pendingPayments: Double,
    val outstandingBalances: Double,
    val dailyRevenue: Double,
    val weeklyRevenue: Double,
    val monthlyRevenue: Double,
    val yearlyRevenue: Double,
    // Breakdown & Charts
    val dailyBookingSeries: List<ChartPoint>,
    val monthlyRevenueSeries: List<ChartPoint>,
    val vehicleComparisonSeries: List<RankedMetric>,
    val topVehicles: List<RankedMetric>,
    val topPickupLocations: List<RankedMetric>,
    val topDestinations: List<RankedMetric>,
    val bookingWiseEarnings: List<BookingEarningItem>,
    val paymentStatusCounts: Map<String, Int>,
    val bookingStatusCounts: Map<String, Int>
)

/**
 * Pure Kotlin business intelligence & analytics calculator for MG TRAVELS.
 * Operates completely offline on local Room records with zero external AI/analytics SDKs.
 */
object AnalyticsEngine {

    fun filterBookings(
        bookings: List<BookingEntity>,
        preset: AnalyticsDatePreset,
        customStartDdMmYyyy: String = "",
        customEndDdMmYyyy: String = "",
        statusFilter: String = "ALL",
        nowMillis: Long = System.currentTimeMillis()
    ): List<BookingEntity> {
        val activeNonDeleted = bookings.filter { !it.isDeleted }
        val (startDate, endDate) = dateBoundsForPreset(preset, customStartDdMmYyyy, customEndDdMmYyyy, nowMillis)

        return activeNonDeleted.filter { b ->
            val matchesDate = if (startDate == null || endDate == null) {
                true
            } else {
                val parsed = DateTimeUtils.parseDateOrNull(b.journeyDate)
                    ?: DateTimeUtils.parseDateOrNull(b.bookingDate)
                parsed != null && !parsed.before(startDate) && !parsed.after(endDate)
            }
            val matchesStatus = when (statusFilter) {
                "ALL" -> true
                "Confirmed", "Ongoing", "Completed", "Cancelled" -> b.bookingStatus == statusFilter
                "Pending", "Partially Paid", "Fully Received" -> b.paymentStatus == statusFilter
                else -> true
            }
            matchesDate && matchesStatus
        }
    }

    fun dateBoundsForPreset(
        preset: AnalyticsDatePreset,
        customStart: String,
        customEnd: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Date?, Date?> {
        if (preset == AnalyticsDatePreset.ALL) return null to null

        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        fun startOfDay(c: Calendar): Date {
            c.set(Calendar.HOUR_OF_DAY, 0)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c.time
        }
        fun endOfDay(c: Calendar): Date {
            c.set(Calendar.HOUR_OF_DAY, 23)
            c.set(Calendar.MINUTE, 59)
            c.set(Calendar.SECOND, 59)
            c.set(Calendar.MILLISECOND, 999)
            return c.time
        }

        return when (preset) {
            AnalyticsDatePreset.ALL -> null to null
            AnalyticsDatePreset.TODAY -> {
                val s = startOfDay(cal.clone() as Calendar)
                val e = endOfDay(cal.clone() as Calendar)
                s to e
            }
            AnalyticsDatePreset.YESTERDAY -> {
                val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
                startOfDay(c.clone() as Calendar) to endOfDay(c.clone() as Calendar)
            }
            AnalyticsDatePreset.LAST_7_DAYS -> {
                val sCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
                startOfDay(sCal) to endOfDay(cal.clone() as Calendar)
            }
            AnalyticsDatePreset.LAST_30_DAYS -> {
                val sCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -29) }
                startOfDay(sCal) to endOfDay(cal.clone() as Calendar)
            }
            AnalyticsDatePreset.THIS_MONTH -> {
                val sCal = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                val eCal = (cal.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                }
                startOfDay(sCal) to endOfDay(eCal)
            }
            AnalyticsDatePreset.PREVIOUS_MONTH -> {
                val prev = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
                val sCal = (prev.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                val eCal = (prev.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                }
                startOfDay(sCal) to endOfDay(eCal)
            }
            AnalyticsDatePreset.THIS_YEAR -> {
                val sCal = (cal.clone() as Calendar).apply {
                    set(Calendar.MONTH, Calendar.JANUARY)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                val eCal = (cal.clone() as Calendar).apply {
                    set(Calendar.MONTH, Calendar.DECEMBER)
                    set(Calendar.DAY_OF_MONTH, 31)
                }
                startOfDay(sCal) to endOfDay(eCal)
            }
            AnalyticsDatePreset.CUSTOM -> {
                val s = DateTimeUtils.parseDateOrNull(customStart)
                val eRaw = DateTimeUtils.parseDateOrNull(customEnd)
                val e = eRaw?.let {
                    val ec = Calendar.getInstance().apply { time = it }
                    endOfDay(ec)
                }
                s to e
            }
        }
    }

    fun computeSnapshot(
        filteredBookings: List<BookingEntity>,
        allAccountBookings: List<BookingEntity>,
        payments: List<BookingPaymentEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): AnalyticsSnapshot {
        val visible = filteredBookings.filter { !it.isDeleted }
        val nonCancelled = visible.filter { it.bookingStatus != "Cancelled" }
        val cancelled = visible.filter { it.bookingStatus == "Cancelled" }

        val paymentsByBooking = payments.groupBy { it.bookingId }

        fun collectedForBooking(b: BookingEntity): Double {
            val ledgerSum = paymentsByBooking[b.id]?.sumOf { it.amount } ?: 0.0
            // booking.advancePayment tracks cumulative recorded payments; avoid double counting ledger + advance
            return if (b.advancePayment > 0.0) b.advancePayment else ledgerSum
        }

        val todayStr = DateTimeUtils.formatDate(nowMillis)
        val thisMonthKey = DateTimeUtils.monthYearKey(todayStr)
        val thisYearKey = DateTimeUtils.yearKey(todayStr)
        val (weekStart, weekEnd) = DateTimeUtils.weekRangeBounds(todayStr)

        val todaysBookings = visible.count { it.journeyDate == todayStr }
        val thisMonthBookings = visible.count { DateTimeUtils.monthYearKey(it.journeyDate) == thisMonthKey }
        val completedCount = visible.count { it.bookingStatus == "Completed" }
        val cancelledCount = cancelled.size
        val ongoingCount = visible.count { it.bookingStatus == "Ongoing" }
        val upcomingCount = visible.count {
            (it.bookingStatus == "Confirmed" || it.bookingStatus == "Ongoing") &&
                (DateTimeUtils.daysUntil(it.journeyDate, nowMillis) ?: -1) >= 0
        }

        // Cancelled bookings are strictly excluded from booking revenue and pending/outstanding receivables
        val totalBookingRevenue = nonCancelled.sumOf { it.totalAmount }
        val collectedActive = nonCancelled.sumOf { collectedForBooking(it) }
        val cancelledCollected = cancelled.sumOf { collectedForBooking(it) }
        val totalCollected = collectedActive + cancelledCollected
        val outstanding = nonCancelled.sumOf { (it.totalAmount - collectedForBooking(it)).coerceAtLeast(0.0) }

        val allNonCancelled = allAccountBookings.filter { !it.isDeleted && it.bookingStatus != "Cancelled" }
        val dailyRevenue = nonCancelled.filter { it.journeyDate == todayStr }.sumOf { it.totalAmount }
        val weeklyRevenue = nonCancelled.filter {
            val d = DateTimeUtils.parseDateOrNull(it.journeyDate)
            d != null && !d.before(weekStart) && !d.after(weekEnd)
        }.sumOf { it.totalAmount }
        val monthlyRevenue = nonCancelled.filter { DateTimeUtils.monthYearKey(it.journeyDate) == thisMonthKey }.sumOf { it.totalAmount }
        val yearlyRevenue = nonCancelled.filter { DateTimeUtils.yearKey(it.journeyDate) == thisYearKey }.sumOf { it.totalAmount }

        // 7-day booking bar series
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val fullDateFmt = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
        val dayShortFmt = SimpleDateFormat("dd/MM", Locale.ENGLISH)
        val dailySeries = (6 downTo 0).map { offset ->
            val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val key = fullDateFmt.format(c.time)
            val dayBookings = visible.filter { it.journeyDate == key }
            val dayRev = dayBookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
            ChartPoint(
                label = dayShortFmt.format(c.time),
                value = dayBookings.size.toDouble(),
                secondaryValue = dayRev
            )
        }

        // 6-month revenue line series (using non-cancelled bookings)
        val monthKeyFmt = SimpleDateFormat("MM-yyyy", Locale.ENGLISH)
        val monthShortFmt = SimpleDateFormat("MMM", Locale.ENGLISH)
        val monthlySeries = (5 downTo 0).map { offset ->
            val c = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -offset) }
            val mKey = monthKeyFmt.format(c.time)
            val rev = (if (visible.isEmpty() && allNonCancelled.isNotEmpty()) emptyList() else nonCancelled)
                .filter { DateTimeUtils.monthYearKey(it.journeyDate) == mKey }
                .sumOf { it.totalAmount }
            ChartPoint(label = monthShortFmt.format(c.time), value = rev)
        }

        val topVehicles = nonCancelled
            .filter { it.vehicleName.isNotBlank() || it.vehicleNumber.isNotBlank() }
            .groupBy {
                val n = it.vehicleName.ifBlank { "Vehicle" }
                if (it.vehicleNumber.isNotBlank()) "$n (${it.vehicleNumber})" else n
            }
            .map { (label, list) ->
                RankedMetric(label, list.size, list.sumOf { it.totalAmount })
            }
            .sortedWith(compareByDescending<RankedMetric> { it.bookingCount }.thenByDescending { it.revenue })

        val topPickups = nonCancelled
            .filter { it.pickupAddress.isNotBlank() }
            .groupBy { it.pickupAddress.trim() }
            .map { (label, list) -> RankedMetric(label, list.size, list.sumOf { it.totalAmount }) }
            .sortedWith(compareByDescending<RankedMetric> { it.bookingCount }.thenByDescending { it.revenue })
            .take(5)

        val topDrops = nonCancelled
            .filter { it.destinationAddress.isNotBlank() }
            .groupBy { it.destinationAddress.trim() }
            .map { (label, list) -> RankedMetric(label, list.size, list.sumOf { it.totalAmount }) }
            .sortedWith(compareByDescending<RankedMetric> { it.bookingCount }.thenByDescending { it.revenue })
            .take(5)

        val bookingWiseEarnings = nonCancelled
            .sortedByDescending { DateTimeUtils.parseDateOrNull(it.journeyDate)?.time ?: it.updatedAt }
            .map { b ->
                val col = collectedForBooking(b)
                BookingEarningItem(
                    bookingId = b.id,
                    bookingCode = b.bookingCode,
                    customerName = b.customerName,
                    journeyDate = b.journeyDate,
                    totalAmount = b.totalAmount,
                    collectedAmount = col,
                    remainingAmount = (b.totalAmount - col).coerceAtLeast(0.0),
                    paymentStatus = b.paymentStatus,
                    bookingStatus = b.bookingStatus
                )
            }

        val paymentCounts = mapOf(
            "Fully Received" to nonCancelled.count { it.paymentStatus == "Fully Received" },
            "Partially Paid" to nonCancelled.count { it.paymentStatus == "Partially Paid" },
            "Pending" to nonCancelled.count { it.paymentStatus == "Pending" }
        )

        val bookingCounts = mapOf(
            "Confirmed" to visible.count { it.bookingStatus == "Confirmed" },
            "Ongoing" to ongoingCount,
            "Completed" to completedCount,
            "Cancelled" to cancelledCount
        )

        return AnalyticsSnapshot(
            totalBookings = visible.size,
            todaysBookings = todaysBookings,
            thisMonthBookings = thisMonthBookings,
            completedBookings = completedCount,
            cancelledBookings = cancelledCount,
            upcomingBookings = upcomingCount,
            ongoingBookings = ongoingCount,
            totalBookingRevenue = totalBookingRevenue,
            totalAdvanceCollected = totalCollected,
            cancelledCollectedAmount = cancelledCollected,
            pendingPayments = outstanding,
            outstandingBalances = outstanding,
            dailyRevenue = dailyRevenue,
            weeklyRevenue = weeklyRevenue,
            monthlyRevenue = monthlyRevenue,
            yearlyRevenue = yearlyRevenue,
            dailyBookingSeries = dailySeries,
            monthlyRevenueSeries = monthlySeries,
            vehicleComparisonSeries = topVehicles.take(6),
            topVehicles = topVehicles.take(5),
            topPickupLocations = topPickups,
            topDestinations = topDrops,
            bookingWiseEarnings = bookingWiseEarnings,
            paymentStatusCounts = paymentCounts,
            bookingStatusCounts = bookingCounts
        )
    }
}
