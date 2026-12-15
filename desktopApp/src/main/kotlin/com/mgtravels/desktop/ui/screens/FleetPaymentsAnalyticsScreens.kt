package com.mgtravels.desktop.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mgtravels.desktop.platform.DesktopPlatformServices
import com.mgtravels.desktop.ui.components.KpiCard
import com.mgtravels.desktop.ui.components.StatusBadge
import com.mgtravels.desktop.ui.components.statusColorFor
import com.mgtravels.desktop.ui.theme.*
import com.mgtravels.shared.core.AppLanguage
import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.core.bi
import com.mgtravels.shared.domain.AnalyticsDatePreset
import com.mgtravels.shared.domain.AnalyticsSnapshot
import com.mgtravels.shared.domain.WhatsAppMessageBuilder
import com.mgtravels.shared.model.BookingPaymentRecord
import com.mgtravels.shared.model.BookingRecord
import com.mgtravels.shared.model.DriverRecord
import com.mgtravels.shared.model.VehicleRecord
import java.util.UUID

@Composable
fun DesktopDriversScreen(
    drivers: List<DriverRecord>,
    lang: AppLanguage,
    onSaveDriver: (DriverRecord) -> Unit,
    onArchiveDriver: (DriverRecord) -> Unit
) {
    var showForm by remember { mutableStateOf<DriverRecord?>(null) }
    var isNew by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(bi(lang, "Drivers Directory (${drivers.size})", "ड्राइवर सूची (${drivers.size})"), style = MaterialTheme.typography.headlineMedium)
            Button(onClick = {
                isNew = true
                showForm = DriverRecord(
                    id = "DRV-${UUID.randomUUID().toString().take(10)}",
                    accountId = "",
                    name = "",
                    mobile = "",
                    whatsappNumber = "",
                    licenceNumber = "",
                    licenceExpiryDate = DateTimeUtils.todayDateString()
                )
            }) {
                Icon(Icons.Default.PersonAdd, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(bi(lang, "Add Driver", "ड्राइवर जोड़ें"))
            }
        }

        if (drivers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No drivers added yet.")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(drivers, key = { it.id }) { d ->
                    val dlDays = DateTimeUtils.daysUntil(d.licenceExpiryDate)
                    Card(shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                StatusBadge(d.availabilityStatus, statusColorFor(d.availabilityStatus))
                            }
                            Text("Mobile: ${d.mobile} • WhatsApp: ${d.whatsappNumber}", style = MaterialTheme.typography.bodySmall)
                            Text("DL #: ${d.licenceNumber} • Expiry: ${d.licenceExpiryDate}", style = MaterialTheme.typography.bodySmall)
                            if (dlDays != null && dlDays <= 15) {
                                StatusBadge(if (dlDays < 0) "DL EXPIRED" else "DL due in $dlDays d", StatusCancelled)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { isNew = false; showForm = d }, modifier = Modifier.weight(1f)) { Text("Edit") }
                                OutlinedButton(onClick = { onArchiveDriver(d) }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Archive") }
                            }
                        }
                    }
                }
            }
        }
    }

    showForm?.let { edit ->
        var name by remember { mutableStateOf(edit.name) }
        var mobile by remember { mutableStateOf(edit.mobile) }
        var whatsapp by remember { mutableStateOf(edit.whatsappNumber) }
        var dl by remember { mutableStateOf(edit.licenceNumber) }
        var expiry by remember { mutableStateOf(edit.licenceExpiryDate) }
        var status by remember { mutableStateOf(edit.availabilityStatus) }

        AlertDialog(
            onDismissRequest = { showForm = null },
            title = { Text(if (isNew) "Add Driver" else "Edit Driver") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.width(400.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Driver Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(mobile, { mobile = it }, label = { Text("Mobile *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(whatsapp, { whatsapp = it }, label = { Text("WhatsApp Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(dl, { dl = it }, label = { Text("Licence Number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(expiry, { expiry = it }, label = { Text("DL Expiry (dd-MM-yyyy) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Available", "On Trip", "Off Duty").forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank() && mobile.isNotBlank() && dl.isNotBlank(),
                    onClick = {
                        onSaveDriver(
                            edit.copy(
                                name = name.trim(),
                                mobile = mobile.trim(),
                                whatsappNumber = whatsapp.trim().ifBlank { mobile.trim() },
                                licenceNumber = dl.trim(),
                                licenceExpiryDate = expiry.trim(),
                                availabilityStatus = status
                            )
                        )
                        showForm = null
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showForm = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun DesktopVehiclesScreen(
    vehicles: List<VehicleRecord>,
    lang: AppLanguage,
    onSaveVehicle: (VehicleRecord) -> Unit,
    onArchiveVehicle: (VehicleRecord) -> Unit
) {
    var showForm by remember { mutableStateOf<VehicleRecord?>(null) }
    var isNew by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(bi(lang, "Fleet & Vehicles (${vehicles.size})", "वाहन बेड़ा (${vehicles.size})"), style = MaterialTheme.typography.headlineMedium)
            Button(onClick = {
                isNew = true
                val today = DateTimeUtils.todayDateString()
                showForm = VehicleRecord(
                    id = "VEH-${UUID.randomUUID().toString().take(10)}",
                    accountId = "",
                    name = "",
                    registrationNumber = "",
                    insuranceExpiryDate = today,
                    fitnessExpiryDate = today,
                    permitExpiryDate = today
                )
            }) {
                Icon(Icons.Default.LocalTaxi, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(bi(lang, "Add Vehicle", "वाहन जोड़ें"))
            }
        }

        if (vehicles.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No vehicles added yet.")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(340.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(vehicles, key = { it.id }) { v ->
                    Card(shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${v.name} (${v.registrationNumber})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                StatusBadge(v.availabilityStatus, statusColorFor(v.availabilityStatus))
                            }
                            Text("${v.vehicleType} • ${v.seatingCapacity} Seats • ${DateTimeUtils.formatInr(v.defaultPerKmRate)}/km", style = MaterialTheme.typography.bodySmall)
                            Text("Insurance: ${v.insuranceExpiryDate} | Fitness: ${v.fitnessExpiryDate} | Permit: ${v.permitExpiryDate}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { isNew = false; showForm = v }, modifier = Modifier.weight(1f)) { Text("Edit") }
                                OutlinedButton(onClick = { onArchiveVehicle(v) }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Archive") }
                            }
                        }
                    }
                }
            }
        }
    }

    showForm?.let { edit ->
        var name by remember { mutableStateOf(edit.name) }
        var reg by remember { mutableStateOf(edit.registrationNumber) }
        var type by remember { mutableStateOf(edit.vehicleType) }
        var rate by remember { mutableStateOf(edit.defaultPerKmRate.toString()) }
        var ins by remember { mutableStateOf(edit.insuranceExpiryDate) }
        var fit by remember { mutableStateOf(edit.fitnessExpiryDate) }
        var per by remember { mutableStateOf(edit.permitExpiryDate) }
        var status by remember { mutableStateOf(edit.availabilityStatus) }

        AlertDialog(
            onDismissRequest = { showForm = null },
            title = { Text(if (isNew) "Add Vehicle" else "Edit Vehicle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.width(420.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Vehicle Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(reg, { reg = it }, label = { Text("Registration Number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(type, { type = it }, label = { Text("Type (Sedan/SUV)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(rate, { rate = it }, label = { Text("Default ₹/KM") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(ins, { ins = it }, label = { Text("Insurance Expiry (dd-MM-yyyy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(fit, { fit = it }, label = { Text("Fitness Expiry (dd-MM-yyyy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(per, { per = it }, label = { Text("Permit Expiry (dd-MM-yyyy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Available", "On Trip", "Maintenance").forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank() && reg.isNotBlank(),
                    onClick = {
                        onSaveVehicle(
                            edit.copy(
                                name = name.trim(),
                                registrationNumber = reg.trim().uppercase(),
                                vehicleType = type.trim().ifBlank { "Sedan" },
                                defaultPerKmRate = rate.toDoubleOrNull() ?: 14.0,
                                insuranceExpiryDate = ins.trim(),
                                fitnessExpiryDate = fit.trim(),
                                permitExpiryDate = per.trim(),
                                availabilityStatus = status
                            )
                        )
                        showForm = null
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showForm = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun DesktopPaymentsScreen(
    bookings: List<BookingRecord>,
    payments: List<BookingPaymentRecord>,
    lang: AppLanguage,
    onAddPayment: (BookingRecord, Double, String, String, String) -> Unit
) {
    var payModalBooking by remember { mutableStateOf<BookingRecord?>(null) }
    val pendingBookings = remember(bookings) {
        bookings.filter { !it.isDeleted && it.bookingStatus != "Cancelled" && it.remainingAmount > 0.01 }
    }
    val totalCollected = remember(bookings) { bookings.filter { !it.isDeleted }.sumOf { it.advancePayment } }
    val totalPending = remember(pendingBookings) { pendingBookings.sumOf { it.remainingAmount } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(bi(lang, "Payments & Outstanding Receivables", "भुगतान और बकाया राशि"), style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiCard("Total Collected", DateTimeUtils.formatInr(totalCollected), "${payments.size} ledger entries", StatusConfirmed, Icons.Default.CheckCircle, Modifier.weight(1f))
                KpiCard("Pending Balances", DateTimeUtils.formatInr(totalPending), "${pendingBookings.size} bookings due", StatusPending, Icons.Default.PendingActions, Modifier.weight(1f))
            }
        }
        item {
            Text("Pending Collections (${pendingBookings.size})", style = MaterialTheme.typography.titleMedium)
        }
        items(pendingBookings, key = { it.id }) { b ->
            Card(shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${b.bookingCode} • ${b.customerName} (${b.customerMobile})", fontWeight = FontWeight.Bold)
                        Text("Journey: ${b.journeyDate} • Total: ${DateTimeUtils.formatInr(b.totalAmount)} • Paid: ${DateTimeUtils.formatInr(b.advancePayment)}", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusBadge("Due ${DateTimeUtils.formatInr(b.remainingAmount)}", StatusPending)
                        OutlinedButton(onClick = {
                            val msg = WhatsAppMessageBuilder.buildPaymentReminderMessage(b, lang)
                            DesktopPlatformServices.copyToClipboard(msg)
                            DesktopPlatformServices.openWhatsApp(b.customerWhatsApp.ifBlank { b.customerMobile }, msg)
                        }) { Text("Remind") }
                        Button(onClick = { payModalBooking = b }) { Text("Record Payment") }
                    }
                }
            }
        }
        item {
            Text("Recent Payment Ledger (${payments.size})", style = MaterialTheme.typography.titleMedium)
        }
        items(payments.take(25), key = { it.id }) { p ->
            Surface(color = MaterialTheme.colorScheme.surface, shape = MgShapes.small) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${p.bookingCode} • ${p.paymentType} (${p.paymentMethod}) • ${p.paymentDate} ${p.paymentTime}")
                    Text(DateTimeUtils.formatInr(p.amount), fontWeight = FontWeight.Bold, color = StatusConfirmed)
                }
            }
        }
    }

    payModalBooking?.let { b ->
        var amount by remember { mutableStateOf(b.remainingAmount.toString()) }
        var method by remember { mutableStateOf("UPI") }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { payModalBooking = null },
            title = { Text("Record Payment — ${b.bookingCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Remaining Balance: ${DateTimeUtils.formatInr(b.remainingAmount)}")
                    OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₹)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("UPI", "Cash", "Bank Transfer", "Card").forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m) })
                        }
                    }
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amount.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        val type = if (amt >= b.remainingAmount - 0.01) "Full" else "Partial"
                        onAddPayment(b, amt, type, method, notes)
                        payModalBooking = null
                    }
                }) { Text("Save Payment") }
            },
            dismissButton = { TextButton(onClick = { payModalBooking = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun DesktopAnalyticsScreen(
    snapshot: AnalyticsSnapshot,
    selectedPreset: AnalyticsDatePreset,
    selectedStatus: String,
    lang: AppLanguage,
    onSelectFilter: (AnalyticsDatePreset, String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(bi(lang, "Business Analytics & Insights", "व्यापार विश्लेषण"), style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    AnalyticsDatePreset.ALL,
                    AnalyticsDatePreset.TODAY,
                    AnalyticsDatePreset.LAST_7_DAYS,
                    AnalyticsDatePreset.THIS_MONTH,
                    AnalyticsDatePreset.THIS_YEAR
                ).forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = { onSelectFilter(preset, selectedStatus) },
                        label = { Text(if (lang == AppLanguage.HI) preset.labelHi else preset.labelEn) }
                    )
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiCard("Daily Revenue", DateTimeUtils.formatInr(snapshot.dailyRevenue), "${snapshot.todaysBookings} bookings", RoyalCobalt, Icons.Default.Today, Modifier.weight(1f))
                KpiCard("Weekly Revenue", DateTimeUtils.formatInr(snapshot.weeklyRevenue), "Mon–Sun", OceanTeal, Icons.Default.DateRange, Modifier.weight(1f))
                KpiCard("Monthly Revenue", DateTimeUtils.formatInr(snapshot.monthlyRevenue), "${snapshot.thisMonthBookings} bookings", StatusConfirmed, Icons.Default.CalendarMonth, Modifier.weight(1f))
                KpiCard("Yearly Revenue", DateTimeUtils.formatInr(snapshot.yearlyRevenue), "Completed: ${snapshot.completedBookings}", WarmGold, Icons.AutoMirrored.Filled.TrendingUp, Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // 7-Day Bar Chart
                Card(modifier = Modifier.weight(1f), shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Last 7 Days Booking Volume", style = MaterialTheme.typography.titleMedium)
                        val maxVal = (snapshot.dailyBookingSeries.maxOfOrNull { it.value } ?: 1.0).coerceAtLeast(1.0)
                        Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
                            val barW = size.width / (snapshot.dailyBookingSeries.size.coerceAtLeast(1) * 1.6f)
                            val step = size.width / snapshot.dailyBookingSeries.size.coerceAtLeast(1)
                            snapshot.dailyBookingSeries.forEachIndexed { i, pt ->
                                val h = ((pt.value / maxVal) * (size.height - 20f)).toFloat()
                                val x = i * step + (step - barW) / 2f
                                drawRect(
                                    color = RoyalCobalt,
                                    topLeft = Offset(x, size.height - h),
                                    size = Size(barW, h)
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            snapshot.dailyBookingSeries.forEach { pt ->
                                Text("${pt.label}\n(${pt.value.toInt()})", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // 6-Month Revenue Line Chart
                Card(modifier = Modifier.weight(1f), shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("6-Month Revenue Trend", style = MaterialTheme.typography.titleMedium)
                        val maxRev = (snapshot.monthlyRevenueSeries.maxOfOrNull { it.value } ?: 1.0).coerceAtLeast(1.0)
                        Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
                            val pts = snapshot.monthlyRevenueSeries
                            if (pts.size >= 2) {
                                val step = size.width / (pts.size - 1)
                                val path = Path()
                                pts.forEachIndexed { idx, p ->
                                    val x = idx * step
                                    val y = size.height - ((p.value / maxRev) * (size.height - 24f)).toFloat() - 10f
                                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    drawCircle(OceanTeal, radius = 5f, center = Offset(x, y))
                                }
                                drawPath(path, color = OceanTeal, style = Stroke(width = 3.5f))
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            snapshot.monthlyRevenueSeries.forEach { pt ->
                                Text(pt.label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Card(modifier = Modifier.weight(1f), shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Top Vehicles", style = MaterialTheme.typography.titleMedium)
                        snapshot.topVehicles.forEach { m ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${m.label} (${m.bookingCount} trips)")
                                Text(DateTimeUtils.formatInr(m.revenue), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Card(modifier = Modifier.weight(1f), shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Top Destinations", style = MaterialTheme.typography.titleMedium)
                        snapshot.topDestinations.forEach { m ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${m.label} (${m.bookingCount} trips)")
                                Text(DateTimeUtils.formatInr(m.revenue), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
