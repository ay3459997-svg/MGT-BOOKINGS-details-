package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.*
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun DashboardScreen(
    prefs: AppPreferencesState,
    bookings: List<BookingEntity>,
    drivers: List<DriverEntity>,
    vehicles: List<VehicleEntity>,
    syncHistory: List<SyncHistoryEntity>,
    syncState: String,
    lang: AppLanguage,
    isWideScreen: Boolean,
    onNavigate: (String) -> Unit,
    onOpenBookingDetail: (BookingEntity) -> Unit,
    onSyncNow: () -> Unit
) {
    val today = DateTimeUtils.todayDateString()
    val todaysCount = bookings.count { it.journeyDate == today }
    val upcomingList = bookings.filter {
        (it.bookingStatus == "Confirmed" || it.bookingStatus == "Ongoing") &&
            (DateTimeUtils.daysUntil(it.journeyDate) ?: -1) >= 0
    }.sortedBy { DateTimeUtils.parseDateOrNull(it.journeyDate)?.time ?: Long.MAX_VALUE }
    val completedCount = bookings.count { it.bookingStatus == "Completed" }
    val activeBookings = bookings.filter { it.bookingStatus != "Cancelled" }
    val totalRevenue = activeBookings.sumOf { it.totalAmount }
    val receivedPayments = activeBookings.sumOf { it.advancePayment }
    val pendingPayments = activeBookings.sumOf { it.remainingAmount }
    val availableDrivers = drivers.count { !it.isArchived && it.availabilityStatus == "Available" }
    val availableVehicles = vehicles.count { !it.isArchived && it.availabilityStatus == "Available" }

    var chartPeriod by remember { mutableStateOf("WEEK") }

    val (chartLabels, chartValues) = remember(bookings, chartPeriod) {
        val cal = Calendar.getInstance()
        val sdf = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
        val dayFmt = SimpleDateFormat("EEE", Locale.ENGLISH)
        if (chartPeriod == "WEEK") {
            val labels = mutableListOf<String>()
            val vals = mutableListOf<Double>()
            for (i in 6 downTo 0) {
                val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -i) }
                val key = sdf.format(c.time)
                labels.add(dayFmt.format(c.time))
                vals.add(bookings.filter { it.bookingStatus != "Cancelled" && it.journeyDate == key }.sumOf { it.totalAmount })
            }
            labels to vals
        } else {
            val monthFmt = SimpleDateFormat("MMM", Locale.ENGLISH)
            val mKeyFmt = SimpleDateFormat("MM-yyyy", Locale.ENGLISH)
            val labels = mutableListOf<String>()
            val vals = mutableListOf<Double>()
            for (i in 5 downTo 0) {
                val c = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -i) }
                val key = mKeyFmt.format(c.time)
                labels.add(monthFmt.format(c.time))
                vals.add(bookings.filter { it.bookingStatus != "Cancelled" && DateTimeUtils.monthYearKey(it.journeyDate) == key }.sumOf { it.totalAmount })
            }
            labels to vals
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Brand Header Card with Sync & Drive Status Pills
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.mg_travels_logo),
                        contentDescription = "MG TRAVELS",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).clip(CircleShape)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("MG TRAVELS", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "${bi(lang, "Welcome", "स्वागत")}, ${prefs.displayName.ifBlank { prefs.username }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onSyncNow,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("dashboard_sync_button")
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = "Sync", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (syncState.startsWith("Synced")) bi(lang, "Synced", "सिंक") else bi(lang, "Sync", "सिंक"),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // Hero KPI Cards (Royal Blue & Bright Azure — matching mockup!)
        item {
            if (isWideScreen) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HeroBlueKpiCard(
                        title = bi(lang, "Total Bookings", "कुल बुकिंग"),
                        value = bookings.size.toString(),
                        subtitle = "$today",
                        icon = Icons.Default.DirectionsCar,
                        gradientColors = listOf(DeepNavyCard, RoyalCobalt),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("bookings") }
                    )
                    HeroBlueKpiCard(
                        title = bi(lang, "Total Revenue", "कुल राजस्व"),
                        value = DateTimeUtils.formatInr(totalRevenue),
                        subtitle = bi(lang, "Received: ${DateTimeUtils.formatInr(receivedPayments)}", "प्राप्त: ${DateTimeUtils.formatInr(receivedPayments)}"),
                        icon = Icons.Default.CurrencyRupee,
                        gradientColors = listOf(RoyalCobalt, BrightAzure),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("analytics") }
                    )
                    HeroBlueKpiCard(
                        title = bi(lang, "Pending Payments", "बकाया भुगतान"),
                        value = DateTimeUtils.formatInr(pendingPayments),
                        subtitle = bi(lang, "Collectible", "वसूली योग्य"),
                        icon = Icons.Default.AccountBalanceWallet,
                        gradientColors = listOf(Color(0xFF0F766E), OceanTeal),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("payments") }
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HeroBlueKpiCard(
                        title = bi(lang, "Total Bookings", "कुल बुकिंग"),
                        value = bookings.size.toString(),
                        subtitle = bi(lang, "$todaysCount Today", "$todaysCount आज"),
                        icon = Icons.Default.DirectionsCar,
                        gradientColors = listOf(DeepNavyCard, RoyalCobalt),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("bookings") }
                    )
                    HeroBlueKpiCard(
                        title = bi(lang, "Total Revenue", "कुल राजस्व"),
                        value = DateTimeUtils.formatInr(totalRevenue),
                        subtitle = bi(lang, "Pend: ${DateTimeUtils.formatInr(pendingPayments)}", "शेष: ${DateTimeUtils.formatInr(pendingPayments)}"),
                        icon = Icons.Default.CurrencyRupee,
                        gradientColors = listOf(RoyalCobalt, BrightAzure),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("payments") }
                    )
                }
            }
        }

        // Secondary Metric Grid (Today, Upcoming, Completed, Available Drivers, Available Vehicles, Received)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricMiniCard(
                        title = bi(lang, "Today's Trips", "आज की यात्रा"),
                        value = todaysCount.toString(),
                        icon = Icons.Default.Today,
                        accentColor = RoyalCobalt,
                        tintBg = SoftBlueBg,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("bookings") }
                    )
                    MetricMiniCard(
                        title = bi(lang, "Upcoming", "आगामी"),
                        value = upcomingList.size.toString(),
                        icon = Icons.Default.Schedule,
                        accentColor = WarmGold,
                        tintBg = SoftAmberBg,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("bookings") }
                    )
                    MetricMiniCard(
                        title = bi(lang, "Completed", "पूर्ण"),
                        value = completedCount.toString(),
                        icon = Icons.Default.CheckCircle,
                        accentColor = WhatsAppGreen,
                        tintBg = SoftEmeraldBg,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("bookings") }
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricMiniCard(
                        title = bi(lang, "Received", "प्राप्त"),
                        value = DateTimeUtils.formatInr(receivedPayments),
                        icon = Icons.Default.Payments,
                        accentColor = OceanTeal,
                        tintBg = SoftTealBg,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("payments") }
                    )
                    MetricMiniCard(
                        title = bi(lang, "Avail. Drivers", "उपलब्ध ड्राइवर"),
                        value = "$availableDrivers/${drivers.count { !it.isArchived }}",
                        icon = Icons.Default.PersonPin,
                        accentColor = Color(0xFF7C3AED),
                        tintBg = SoftPurpleBg,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("drivers") }
                    )
                    MetricMiniCard(
                        title = bi(lang, "Avail. Vehicles", "उपलब्ध वाहन"),
                        value = "$availableVehicles/${vehicles.count { !it.isArchived }}",
                        icon = Icons.Default.LocalTaxi,
                        accentColor = StatusCancelled,
                        tintBg = SoftRoseBg,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate("vehicles") }
                    )
                }
            }
        }

        // Earnings Overview Chart Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(bi(lang, "Earnings Overview", "आय का विवरण"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                DateTimeUtils.formatInr(totalRevenue),
                                style = MaterialTheme.typography.titleLarge,
                                color = RoyalCobalt
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = chartPeriod == "WEEK",
                                onClick = { chartPeriod = "WEEK" },
                                label = { Text(bi(lang, "7 Days", "7 दिन")) }
                            )
                            FilterChip(
                                selected = chartPeriod == "MONTH",
                                onClick = { chartPeriod = "MONTH" },
                                label = { Text(bi(lang, "6 Months", "6 माह")) }
                            )
                        }
                    }
                    LineTrendChart(
                        labels = chartLabels,
                        values = chartValues,
                        lineColor = RoyalCobalt
                    )
                }
            }
        }

        // Quick Actions Colored Grid (matching mockup)
        item {
            Text(bi(lang, "Quick Actions", "त्वरित कार्य"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val actions = listOf(
                Triple(bi(lang, "Add Booking", "नई बुकिंग"), Icons.Default.AddCircle, Triple(RoyalCobalt, SoftBlueBg, "add_booking")),
                Triple(bi(lang, "View Bookings", "बुकिंग देखें"), Icons.Default.ListAlt, Triple(OceanTeal, SoftTealBg, "bookings")),
                Triple(bi(lang, "Add Driver", "ड्राइवर जोड़ें"), Icons.Default.PersonAdd, Triple(Color(0xFF7C3AED), SoftPurpleBg, "drivers")),
                Triple(bi(lang, "Add Vehicle", "वाहन जोड़ें"), Icons.Default.DirectionsCarFilled, Triple(WarmGold, SoftAmberBg, "vehicles")),
                Triple(bi(lang, "Excel Reports", "Excel रिपोर्ट"), Icons.Default.TableChart, Triple(WhatsAppGreen, SoftEmeraldBg, "excel_reports")),
                Triple(bi(lang, "Receipt PDF", "PDF रसीद"), Icons.Default.ReceiptLong, Triple(StatusCancelled, SoftRoseBg, "bookings")),
                Triple(bi(lang, "Open Maps", "मैप्स खोलें"), Icons.Default.Map, Triple(RoyalCobalt, SoftBlueBg, "maps")),
                Triple(bi(lang, "Ask AKKU", "AKKU से पूछें"), Icons.Default.AutoAwesome, Triple(Color(0xFF7C3AED), SoftPurpleBg, "akku")),
                Triple(bi(lang, "Drive Backup", "Drive बैकअप"), Icons.Default.CloudUpload, Triple(WhatsAppGreen, SoftEmeraldBg, "drive_backup"))
            )
            val cols = if (isWideScreen) 5 else 3
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                actions.chunked(cols).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { (label, icon, meta) ->
                            QuickActionTile(
                                label = label,
                                icon = icon,
                                iconTint = meta.first,
                                bgTint = meta.second,
                                testTag = "qa_${meta.third}",
                                modifier = Modifier.weight(1f),
                                onClick = { onNavigate(meta.third) }
                            )
                        }
                        repeat(cols - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Cloud Sync & Google Drive Backup Live Status Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ElevatedCard(
                    onClick = { onNavigate("sync_status") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.CloudSync, contentDescription = null, tint = RoyalCobalt, modifier = Modifier.size(18.dp))
                            Text(bi(lang, "Cloud Sync", "क्लाउड सिंक"), style = MaterialTheme.typography.titleSmall)
                        }
                        Text(syncState, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${bi(lang, "Last", "अंतिम")}: ${DateTimeUtils.formatDateTime12(prefs.lastSyncTimeMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ElevatedCard(
                    onClick = { onNavigate("drive_backup") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.AddToDrive, contentDescription = null, tint = WhatsAppGreen, modifier = Modifier.size(18.dp))
                            Text(bi(lang, "Drive Backup", "Drive बैकअप"), style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            if (prefs.driveConnectedEmail.isBlank()) bi(lang, "Not Connected", "कनेक्ट नहीं")
                            else prefs.driveConnectedEmail,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${bi(lang, "Last", "अंतिम")}: ${DateTimeUtils.formatDateTime12(prefs.lastBackupTimeMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Upcoming Journeys & Recent Bookings
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(bi(lang, "Upcoming & Recent Bookings", "आगामी और हाल की बुकिंग"), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onNavigate("bookings") }) {
                    Text(bi(lang, "View All", "सभी देखें"))
                }
            }
            if (bookings.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Default.DirectionsCar,
                    title = bi(lang, "No Bookings Yet", "अभी कोई बुकिंग नहीं"),
                    subtitle = bi(lang, "Create your first car booking with route calculation, driver assignment, and instant PDF receipt.", "रूट कैलकुलेशन और PDF रसीद के साथ अपनी पहली बुकिंग बनाएं।"),
                    actionLabel = bi(lang, "New Booking", "नई बुकिंग"),
                    onAction = { onNavigate("add_booking") }
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    bookings.take(5).forEach { b ->
                        ElevatedCard(
                            onClick = { onOpenBookingDetail(b) },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(b.bookingCode, style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                                        StatusPill(b.bookingStatus)
                                        StatusPill(b.paymentStatus)
                                    }
                                    Text("${b.customerName} • ${b.customerMobile}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${b.pickupAddress} → ${b.destinationAddress}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${b.journeyDate} • ${b.pickupTime} • ${b.vehicleName.ifBlank { "No Vehicle" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(DateTimeUtils.formatInr(b.totalAmount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Bal: ${DateTimeUtils.formatInr(b.remainingAmount)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (b.remainingAmount > 0) StatusCancelled else WhatsAppGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recent Sync / Activity Feed
        if (syncHistory.isNotEmpty()) {
            item {
                Text(bi(lang, "Recent Cloud Activities", "हाल की क्लाउड गतिविधियां"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        syncHistory.take(3).forEach { log ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(log.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                StatusPill(log.status)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}
