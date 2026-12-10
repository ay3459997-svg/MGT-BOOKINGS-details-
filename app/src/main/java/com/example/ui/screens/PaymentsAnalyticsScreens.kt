package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.*
import com.example.domain.AnalyticsDatePreset
import com.example.domain.AnalyticsEngine
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun PaymentsScreen(
    bookings: List<BookingEntity>,
    payments: List<BookingPaymentEntity>,
    lang: AppLanguage,
    onAddPayment: (String, Double, String, String, String) -> Unit,
    onSendWhatsAppReminder: (BookingEntity) -> Unit
) {
    var filter by remember { mutableStateOf("ALL") } // ALL, Pending, Partially Paid, Fully Received
    var payTargetBooking by remember { mutableStateOf<BookingEntity?>(null) }

    val active = bookings.filter { it.bookingStatus != "Cancelled" }
    val totalExpected = active.sumOf { it.totalAmount }
    val totalReceived = active.sumOf { it.advancePayment }
    val totalPending = active.sumOf { it.remainingAmount }

    val filteredBookings = remember(active, filter) {
        if (filter == "ALL") active else active.filter { it.paymentStatus == filter }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroBlueKpiCard(
                    title = bi(lang, "Received", "प्राप्त"),
                    value = DateTimeUtils.formatInr(totalReceived),
                    subtitle = "${payments.size} entries",
                    icon = Icons.Default.CheckCircle,
                    gradientColors = listOf(Color(0xFF0F766E), WhatsAppGreen),
                    modifier = Modifier.weight(1f)
                )
                HeroBlueKpiCard(
                    title = bi(lang, "Pending", "बकाया"),
                    value = DateTimeUtils.formatInr(totalPending),
                    subtitle = "of ${DateTimeUtils.formatInr(totalExpected)}",
                    icon = Icons.Default.PendingActions,
                    gradientColors = listOf(Color(0xFFB45309), WarmGold),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "Pending", "Partially Paid", "Fully Received").forEach { st ->
                    FilterChip(selected = filter == st, onClick = { filter = st }, label = { Text(st) })
                }
            }
        }

        if (filteredBookings.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Payments,
                    title = bi(lang, "No Payment Records", "कोई भुगतान रिकॉर्ड नहीं"),
                    subtitle = bi(lang, "Create a booking to record advance, partial, or full payments.", "अग्रिम या पूर्ण भुगतान रिकॉर्ड करने के लिए बुकिंग बनाएं।")
                )
            }
        } else {
            items(filteredBookings, key = { it.id }) { b ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${b.bookingCode} • ${b.customerName}", fontWeight = FontWeight.Bold)
                                Text("${b.journeyDate} • Total: ${DateTimeUtils.formatInr(b.totalAmount)}", style = MaterialTheme.typography.bodySmall)
                            }
                            StatusPill(b.paymentStatus)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Paid: ${DateTimeUtils.formatInr(b.advancePayment)}", color = WhatsAppGreen, fontWeight = FontWeight.SemiBold)
                            Text("Balance: ${DateTimeUtils.formatInr(b.remainingAmount)}", color = if (b.remainingAmount > 0) StatusCancelled else WhatsAppGreen, fontWeight = FontWeight.Bold)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { payTargetBooking = b }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.AddCard, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(bi(lang, "Record Payment", "भुगतान जोड़ें"))
                            }
                            if (b.remainingAmount > 0) {
                                OutlinedButton(onClick = { onSendWhatsAppReminder(b) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(16.dp), tint = WhatsAppGreen)
                                    Spacer(Modifier.width(6.dp))
                                    Text(bi(lang, "Remind", "अनुस्मारक"))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (payments.isNotEmpty()) {
            item {
                Text(bi(lang, "Recent Payment Ledger", "भुगतान लेजर"), style = MaterialTheme.typography.titleMedium)
            }
            items(payments.take(20), key = { it.id }) { p ->
                ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${p.bookingCode} • ${p.paymentMethod} (${p.paymentType})", fontWeight = FontWeight.SemiBold)
                            Text("${p.paymentDate} ${p.paymentTime} ${p.notes}", style = MaterialTheme.typography.labelSmall)
                        }
                        Text(DateTimeUtils.formatInrExact(p.amount), fontWeight = FontWeight.Bold, color = WhatsAppGreen)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    payTargetBooking?.let { bk ->
        RecordPaymentDialog(
            maxRemaining = bk.remainingAmount,
            onDismiss = { payTargetBooking = null },
            onSave = { amt, type, method, note ->
                onAddPayment(bk.id, amt, type, method, note)
                payTargetBooking = null
            }
        )
    }
}

@Composable
fun AnalyticsScreen(
    bookings: List<BookingEntity>,
    payments: List<BookingPaymentEntity>,
    drivers: List<DriverEntity>,
    vehicles: List<VehicleEntity>,
    lang: AppLanguage,
    onExportAnalyticsExcel: (AnalyticsDatePreset, String, String) -> Unit
) {
    val today = DateTimeUtils.todayDateString()
    var preset by remember { mutableStateOf(AnalyticsDatePreset.ALL) }
    var customStart by remember { mutableStateOf(today) }
    var customEnd by remember { mutableStateOf(today) }
    var statusFilter by remember { mutableStateOf("ALL") }

    val filtered = remember(bookings, preset, customStart, customEnd, statusFilter) {
        AnalyticsEngine.filterBookings(
            bookings = bookings,
            preset = preset,
            customStartDdMmYyyy = customStart,
            customEndDdMmYyyy = customEnd,
            statusFilter = statusFilter
        )
    }

    val snapshot = remember(filtered, bookings, payments) {
        AnalyticsEngine.computeSnapshot(
            filteredBookings = filtered,
            allAccountBookings = bookings,
            payments = payments
        )
    }

    val driverStats = remember(filtered, drivers) {
        val nonCancelled = filtered.filter { it.bookingStatus != "Cancelled" }
        drivers.filter { !it.isArchived }.map { d ->
            val trips = nonCancelled.filter { it.driverId == d.id }
            Triple(d.name, trips.size, trips.sumOf { it.totalAmount })
        }.filter { it.second > 0 }.sortedByDescending { it.third }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(bi(lang, "Business Analytics", "व्यापार विश्लेषण"), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        bi(lang, "Offline SQLite + Appwrite Real-Time Totals", "ऑफ़लाइन SQLite + Appwrite सटीक गणना"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { onExportAnalyticsExcel(preset, customStart, customEnd) },
                    modifier = Modifier.testTag("export_analytics_excel_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(bi(lang, "Export .xlsx", "Excel एक्सपोर्ट"))
                }
            }
        }

        // Date Preset Chips
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(bi(lang, "Date Range Preset", "तिथि अवधि"), style = MaterialTheme.typography.labelLarge, color = RoyalCobalt)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsDatePreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = { Text(bi(lang, p.labelEn, p.labelHi)) }
                        )
                    }
                }
                if (preset == AnalyticsDatePreset.CUSTOM) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DatePickerField(bi(lang, "Start Date", "प्रारंभ तिथि"), customStart, { customStart = it }, Modifier.weight(1f))
                        DatePickerField(bi(lang, "End Date", "अंतिम तिथि"), customEnd, { customEnd = it }, Modifier.weight(1f))
                    }
                }
            }
        }

        // Status Filter Chips
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "Confirmed", "Ongoing", "Completed", "Cancelled", "Pending", "Partially Paid", "Fully Received").forEach { st ->
                    FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st) })
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Analytics,
                    title = bi(lang, "No Bookings Match Filter", "चयनित अवधि में कोई बुकिंग नहीं"),
                    subtitle = bi(lang, "Try selecting 'All Time' or a wider custom date range.", "सभी परिणाम देखने के लिए 'All Time' या दूसरी अवधि चुनें।"),
                    actionLabel = bi(lang, "Reset Filters", "फ़िल्टर रीसेट करें"),
                    onAction = {
                        preset = AnalyticsDatePreset.ALL
                        statusFilter = "ALL"
                    }
                )
            }
        } else {
            // Financial Revenue vs Collected vs Pending Cards (cancelled excluded from booking revenue)
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeroBlueKpiCard(
                        title = bi(lang, "Booking Revenue", "कुल बुकिंग आय"),
                        value = DateTimeUtils.formatInr(snapshot.totalBookingRevenue),
                        subtitle = bi(lang, "Excl. cancelled", "रद्द छोड़कर"),
                        icon = Icons.Default.CurrencyRupee,
                        gradientColors = listOf(DeepNavyCard, RoyalCobalt),
                        modifier = Modifier.weight(1f)
                    )
                    HeroBlueKpiCard(
                        title = bi(lang, "Collected", "प्राप्त राशि"),
                        value = DateTimeUtils.formatInr(snapshot.totalAdvanceCollected),
                        subtitle = bi(lang, "Pending: ${DateTimeUtils.formatInr(snapshot.pendingPayments)}", "बकाया: ${DateTimeUtils.formatInr(snapshot.pendingPayments)}"),
                        icon = Icons.Default.AccountBalanceWallet,
                        gradientColors = listOf(Color(0xFF0F766E), WhatsAppGreen),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (snapshot.cancelledCollectedAmount > 0.0) {
                item {
                    Surface(
                        color = SoftAmberBg,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Note: Includes ${DateTimeUtils.formatInr(snapshot.cancelledCollectedAmount)} received on ${snapshot.cancelledBookings} cancelled booking(s); cancelled booking totals are excluded from revenue & receivables.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusPending,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Overview Booking Counts (Total, Today, This Month, Completed, Cancelled, Upcoming)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricMiniCard(bi(lang, "Total Bookings", "कुल बुकिंग"), snapshot.totalBookings.toString(), Icons.Default.DirectionsCar, RoyalCobalt, SoftBlueBg, Modifier.weight(1f))
                        MetricMiniCard(bi(lang, "Today", "आज"), snapshot.todaysBookings.toString(), Icons.Default.Today, OceanTeal, SoftTealBg, Modifier.weight(1f))
                        MetricMiniCard(bi(lang, "This Month", "इस माह"), snapshot.thisMonthBookings.toString(), Icons.Default.CalendarMonth, Color(0xFF7C3AED), SoftPurpleBg, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricMiniCard(bi(lang, "Upcoming", "आगामी"), snapshot.upcomingBookings.toString(), Icons.Default.Schedule, WarmGold, SoftAmberBg, Modifier.weight(1f))
                        MetricMiniCard(bi(lang, "Completed", "पूर्ण"), snapshot.completedBookings.toString(), Icons.Default.CheckCircle, WhatsAppGreen, SoftEmeraldBg, Modifier.weight(1f))
                        MetricMiniCard(bi(lang, "Cancelled", "रद्द"), snapshot.cancelledBookings.toString(), Icons.Default.Cancel, StatusCancelled, SoftRoseBg, Modifier.weight(1f))
                    }
                }
            }

            // Daily / Weekly / Monthly / Yearly Financial Breakdown
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(bi(lang, "Revenue by Period & Outstanding", "अवधि अनुसार राजस्व"), style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MetricMiniCard(bi(lang, "Daily", "दैनिक"), DateTimeUtils.formatInr(snapshot.dailyRevenue), Icons.Default.Today, RoyalCobalt, SoftBlueBg, Modifier.weight(1f))
                            MetricMiniCard(bi(lang, "Weekly", "साप्ताहिक"), DateTimeUtils.formatInr(snapshot.weeklyRevenue), Icons.Default.DateRange, OceanTeal, SoftTealBg, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MetricMiniCard(bi(lang, "Monthly", "मासिक"), DateTimeUtils.formatInr(snapshot.monthlyRevenue), Icons.Default.CalendarMonth, WhatsAppGreen, SoftEmeraldBg, Modifier.weight(1f))
                            MetricMiniCard(bi(lang, "Yearly", "वार्षिक"), DateTimeUtils.formatInr(snapshot.yearlyRevenue), Icons.Default.TrendingUp, Color(0xFF7C3AED), SoftPurpleBg, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(bi(lang, "Outstanding Balance", "कुल बकाया शेष"), fontWeight = FontWeight.Medium)
                            Text(
                                DateTimeUtils.formatInrExact(snapshot.outstandingBalances),
                                color = if (snapshot.outstandingBalances > 0) StatusCancelled else WhatsAppGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Monthly Revenue Line Chart
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(bi(lang, "Monthly Revenue Trend (6 Months)", "मासिक राजस्व ग्राफ (6 माह)"), style = MaterialTheme.typography.titleMedium)
                        LineTrendChart(
                            labels = snapshot.monthlyRevenueSeries.map { it.label },
                            values = snapshot.monthlyRevenueSeries.map { it.value },
                            lineColor = RoyalCobalt
                        )
                    }
                }
            }

            // Daily Bookings Bar Chart
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(bi(lang, "Daily Bookings (Last 7 Days)", "दैनिक बुकिंग (पिछले 7 दिन)"), style = MaterialTheme.typography.titleMedium)
                        BarSummaryChart(
                            labels = snapshot.dailyBookingSeries.map { it.label },
                            values = snapshot.dailyBookingSeries.map { it.value },
                            barColor = OceanTeal
                        )
                    }
                }
            }

            // Vehicle Comparison Bar Chart
            if (snapshot.vehicleComparisonSeries.isNotEmpty()) {
                item {
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(bi(lang, "Vehicle Revenue Comparison", "वाहन आय तुलना"), style = MaterialTheme.typography.titleMedium)
                            BarSummaryChart(
                                labels = snapshot.vehicleComparisonSeries.map { it.label.take(10) },
                                values = snapshot.vehicleComparisonSeries.map { it.revenue },
                                barColor = RoyalCobalt
                            )
                        }
                    }
                }
            }

            // Booking Status Donut Chart
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(bi(lang, "Booking Status Breakdown", "बुकिंग स्थिति वितरण"), style = MaterialTheme.typography.titleMedium)
                        DonutBreakdownChart(
                            slices = listOf(
                                Triple("Confirmed", (snapshot.bookingStatusCounts["Confirmed"] ?: 0).toDouble(), StatusConfirmed),
                                Triple("Ongoing", (snapshot.bookingStatusCounts["Ongoing"] ?: 0).toDouble(), StatusOngoing),
                                Triple("Completed", (snapshot.bookingStatusCounts["Completed"] ?: 0).toDouble(), StatusCompleted),
                                Triple("Cancelled", (snapshot.bookingStatusCounts["Cancelled"] ?: 0).toDouble(), StatusCancelled)
                            )
                        )
                    }
                }
            }

            // Payment Status Donut Chart
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(bi(lang, "Payment Status Breakdown", "भुगतान स्थिति वितरण"), style = MaterialTheme.typography.titleMedium)
                        DonutBreakdownChart(
                            slices = listOf(
                                Triple("Fully Received", (snapshot.paymentStatusCounts["Fully Received"] ?: 0).toDouble(), WhatsAppGreen),
                                Triple("Partially Paid", (snapshot.paymentStatusCounts["Partially Paid"] ?: 0).toDouble(), WarmGold),
                                Triple("Pending", (snapshot.paymentStatusCounts["Pending"] ?: 0).toDouble(), StatusCancelled)
                            )
                        )
                    }
                }
            }

            // Top Vehicles
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(bi(lang, "Most Booked Vehicles", "सर्वाधिक बुक किए गए वाहन"), style = MaterialTheme.typography.titleMedium)
                        if (snapshot.topVehicles.isEmpty()) {
                            Text("No vehicle bookings in selected range.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            snapshot.topVehicles.forEach { m ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${m.label} (${m.bookingCount} trips)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(DateTimeUtils.formatInr(m.revenue), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Top Pickup Locations & Destinations
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(bi(lang, "Top Pickup Locations", "शीर्ष पिकअप स्थान"), style = MaterialTheme.typography.titleMedium)
                        if (snapshot.topPickupLocations.isEmpty()) {
                            Text("No pickup data yet.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            snapshot.topPickupLocations.forEach { m ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${m.label} (${m.bookingCount})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(DateTimeUtils.formatInr(m.revenue), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        HorizontalDivider()
                        Text(bi(lang, "Top Destinations", "शीर्ष गंतव्य स्थान"), style = MaterialTheme.typography.titleMedium)
                        if (snapshot.topDestinations.isEmpty()) {
                            Text("No destination data yet.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            snapshot.topDestinations.forEach { m ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${m.label} (${m.bookingCount})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(DateTimeUtils.formatInr(m.revenue), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            // Driver Performance
            if (driverStats.isNotEmpty()) {
                item {
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(bi(lang, "Driver Performance", "ड्राइवर प्रदर्शन"), style = MaterialTheme.typography.titleMedium)
                            driverStats.forEach { (name, count, rev) ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("$name ($count trips)", style = MaterialTheme.typography.bodySmall)
                                    Text(DateTimeUtils.formatInr(rev), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Booking-wise Earnings Breakdown
            if (snapshot.bookingWiseEarnings.isNotEmpty()) {
                item {
                    Text(bi(lang, "Booking-Wise Earnings", "बुकिंग अनुसार कमाई"), style = MaterialTheme.typography.titleMedium)
                }
                items(snapshot.bookingWiseEarnings.take(25), key = { it.bookingId }) { item ->
                    ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${item.bookingCode} • ${item.customerName}", fontWeight = FontWeight.Bold)
                                StatusPill(item.paymentStatus)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.journeyDate, style = MaterialTheme.typography.labelSmall)
                                Text("Total: ${DateTimeUtils.formatInr(item.totalAmount)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text("Paid: ${DateTimeUtils.formatInr(item.collectedAmount)}", style = MaterialTheme.typography.bodySmall, color = WhatsAppGreen)
                                Text("Bal: ${DateTimeUtils.formatInr(item.remainingAmount)}", style = MaterialTheme.typography.bodySmall, color = if (item.remainingAmount > 0) StatusCancelled else WhatsAppGreen)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}
