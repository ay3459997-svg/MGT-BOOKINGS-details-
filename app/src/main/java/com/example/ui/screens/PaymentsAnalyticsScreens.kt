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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.*
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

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
                            Column {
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
                        Column {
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
    drivers: List<DriverEntity>,
    vehicles: List<VehicleEntity>,
    lang: AppLanguage,
    onAskAkkuExplain: (String) -> Unit
) {
    var statusFilter by remember { mutableStateOf("ALL") }
    var driverFilterId by remember { mutableStateOf("") }
    var vehicleFilterId by remember { mutableStateOf("") }

    val filtered = remember(bookings, statusFilter, driverFilterId, vehicleFilterId) {
        bookings.filter { b ->
            (statusFilter == "ALL" || b.bookingStatus == statusFilter || b.paymentStatus == statusFilter) &&
                (driverFilterId.isBlank() || b.driverId == driverFilterId) &&
                (vehicleFilterId.isBlank() || b.vehicleId == vehicleFilterId)
        }
    }

    val today = DateTimeUtils.todayDateString()
    val thisMonth = DateTimeUtils.monthYearKey(today)
    val thisYear = DateTimeUtils.yearKey(today)

    val nonCancelled = filtered.filter { it.bookingStatus != "Cancelled" }
    val totalRevenue = nonCancelled.sumOf { it.totalAmount }
    val received = nonCancelled.sumOf { it.advancePayment }
    val pending = nonCancelled.sumOf { it.remainingAmount }
    val monthlyRevenue = nonCancelled.filter { DateTimeUtils.monthYearKey(it.journeyDate) == thisMonth }.sumOf { it.totalAmount }
    val yearlyRevenue = nonCancelled.filter { DateTimeUtils.yearKey(it.journeyDate) == thisYear }.sumOf { it.totalAmount }

    val cal = Calendar.getInstance()
    val dayFmt = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
    val dayShort = SimpleDateFormat("dd/MM", Locale.ENGLISH)
    val monthFmt = SimpleDateFormat("MM-yyyy", Locale.ENGLISH)
    val monthShort = SimpleDateFormat("MMM", Locale.ENGLISH)

    val dailyLabels = mutableListOf<String>()
    val dailyCounts = mutableListOf<Double>()
    for (i in 6 downTo 0) {
        val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -i) }
        val key = dayFmt.format(c.time)
        dailyLabels.add(dayShort.format(c.time))
        dailyCounts.add(filtered.count { it.journeyDate == key }.toDouble())
    }

    val monthlyLabels = mutableListOf<String>()
    val monthlyTotals = mutableListOf<Double>()
    for (i in 5 downTo 0) {
        val c = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -i) }
        val key = monthFmt.format(c.time)
        monthlyLabels.add(monthShort.format(c.time))
        monthlyTotals.add(nonCancelled.filter { DateTimeUtils.monthYearKey(it.journeyDate) == key }.sumOf { it.totalAmount })
    }

    val driverStats = drivers.filter { !it.isArchived }.map { d ->
        val trips = nonCancelled.filter { it.driverId == d.id }
        Triple(d.name, trips.size, trips.sumOf { it.totalAmount })
    }.sortedByDescending { it.third }

    val vehicleStats = vehicles.filter { !it.isArchived }.map { v ->
        val trips = nonCancelled.filter { it.vehicleId == v.id }
        Triple("${v.name} (${v.registrationNumber})", trips.size, trips.sumOf { it.totalAmount })
    }.sortedByDescending { it.third }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(bi(lang, "Analytics & Performance", "विश्लेषण और प्रदर्शन"), style = MaterialTheme.typography.headlineSmall)
                FilledTonalButton(onClick = {
                    onAskAkkuExplain(
                        "Explain my analytics: ${filtered.size} bookings, total revenue ${DateTimeUtils.formatInr(totalRevenue)}, received ${DateTimeUtils.formatInr(received)}, pending ${DateTimeUtils.formatInr(pending)}, monthly revenue ${DateTimeUtils.formatInr(monthlyRevenue)}, yearly revenue ${DateTimeUtils.formatInr(yearlyRevenue)}."
                    )
                }) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(bi(lang, "Ask AKKU", "AKKU से पूछें"))
                }
            }
        }

        // Filters
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "Confirmed", "Ongoing", "Completed", "Cancelled", "Pending", "Fully Received").forEach { st ->
                    FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st) })
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricMiniCard(bi(lang, "Monthly Rev", "मासिक आय"), DateTimeUtils.formatInr(monthlyRevenue), Icons.Default.CalendarMonth, RoyalCobalt, SoftBlueBg, Modifier.weight(1f))
                MetricMiniCard(bi(lang, "Yearly Rev", "वार्षिक आय"), DateTimeUtils.formatInr(yearlyRevenue), Icons.Default.TrendingUp, WhatsAppGreen, SoftEmeraldBg, Modifier.weight(1f))
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bi(lang, "Revenue Trends (6 Months)", "राजस्व रुझान (6 माह)"), style = MaterialTheme.typography.titleMedium)
                    LineTrendChart(labels = monthlyLabels, values = monthlyTotals, lineColor = RoyalCobalt)
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bi(lang, "Daily Bookings (Last 7 Days)", "दैनिक बुकिंग (7 दिन)"), style = MaterialTheme.typography.titleMedium)
                    BarSummaryChart(labels = dailyLabels, values = dailyCounts, barColor = OceanTeal)
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(bi(lang, "Booking Completion Breakdown", "बुकिंग स्थिति वितरण"), style = MaterialTheme.typography.titleMedium)
                    DonutBreakdownChart(
                        slices = listOf(
                            Triple("Confirmed", filtered.count { it.bookingStatus == "Confirmed" }.toDouble(), StatusConfirmed),
                            Triple("Ongoing", filtered.count { it.bookingStatus == "Ongoing" }.toDouble(), StatusOngoing),
                            Triple("Completed", filtered.count { it.bookingStatus == "Completed" }.toDouble(), StatusCompleted),
                            Triple("Cancelled", filtered.count { it.bookingStatus == "Cancelled" }.toDouble(), StatusCancelled)
                        )
                    )
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(bi(lang, "Payment Status Breakdown", "भुगतान स्थिति वितरण"), style = MaterialTheme.typography.titleMedium)
                    DonutBreakdownChart(
                        slices = listOf(
                            Triple("Fully Received", nonCancelled.count { it.paymentStatus == "Fully Received" }.toDouble(), WhatsAppGreen),
                            Triple("Partially Paid", nonCancelled.count { it.paymentStatus == "Partially Paid" }.toDouble(), WarmGold),
                            Triple("Pending", nonCancelled.count { it.paymentStatus == "Pending" }.toDouble(), StatusCancelled)
                        )
                    )
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bi(lang, "Driver Performance", "ड्राइवर प्रदर्शन"), style = MaterialTheme.typography.titleMedium)
                    if (driverStats.isEmpty()) Text("No driver metrics yet.", style = MaterialTheme.typography.bodySmall)
                    driverStats.forEach { (name, count, rev) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$name ($count trips)", style = MaterialTheme.typography.bodySmall)
                            Text(DateTimeUtils.formatInr(rev), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bi(lang, "Vehicle Usage & Revenue", "वाहन उपयोग और आय"), style = MaterialTheme.typography.titleMedium)
                    if (vehicleStats.isEmpty()) Text("No vehicle metrics yet.", style = MaterialTheme.typography.bodySmall)
                    vehicleStats.forEach { (name, count, rev) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$name ($count trips)", style = MaterialTheme.typography.bodySmall)
                            Text(DateTimeUtils.formatInr(rev), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}
