package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.BookingEntity
import com.example.data.local.DriverEntity
import com.example.data.local.VehicleEntity
import com.example.domain.WhatsAppHelper
import com.example.ui.components.DatePickerField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun DriversScreen(
    drivers: List<DriverEntity>,
    vehicles: List<VehicleEntity>,
    bookings: List<BookingEntity>,
    lang: AppLanguage,
    onSaveDriver: (DriverEntity) -> Unit,
    onArchiveDriver: (DriverEntity) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ACTIVE") } // ACTIVE, Available, On Trip, EXPIRING, ARCHIVED
    var editingDriver by remember { mutableStateOf<DriverEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var viewingBookingsFor by remember { mutableStateOf<DriverEntity?>(null) }

    val filtered = remember(drivers, query, filter) {
        drivers.filter { d ->
            val q = query.trim().lowercase()
            val matchQ = q.isBlank() || d.name.lowercase().contains(q) || d.mobile.contains(q) || d.licenceNumber.lowercase().contains(q)
            val matchF = when (filter) {
                "ARCHIVED" -> d.isArchived
                "Available", "On Trip" -> !d.isArchived && d.availabilityStatus == filter
                "EXPIRING" -> !d.isArchived && ((DateTimeUtils.daysUntil(d.licenceExpiryDate) ?: 999) <= 30)
                else -> !d.isArchived
            }
            matchQ && matchF
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(bi(lang, "Search drivers...", "ड्राइवर खोजें...")) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = RoyalCobalt,
                contentColor = Color.White,
                modifier = Modifier.size(50.dp).testTag("add_driver_button")
            ) { Icon(Icons.Default.PersonAdd, contentDescription = "Add Driver") }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ACTIVE" to "Active", "Available" to "Available", "On Trip" to "On Trip", "EXPIRING" to "DL Expiring", "ARCHIVED" to "Archived").forEach { (k, l) ->
                FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
            }
        }
        Spacer(Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Default.Badge,
                title = bi(lang, "No Drivers Found", "कोई ड्राइवर नहीं मिला"),
                subtitle = bi(lang, "Add drivers to assign them to bookings and track licence expiries.", "बुकिंग और लाइसेंस ट्रैक करने के लिए ड्राइवर जोड़ें।"),
                actionLabel = bi(lang, "Add Driver", "ड्राइवर जोड़ें"),
                onAction = { showAddDialog = true }
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 84.dp)) {
                items(filtered, key = { it.id }) { d ->
                    val dlDays = DateTimeUtils.daysUntil(d.licenceExpiryDate)
                    val assignedCount = bookings.count { it.driverId == d.id }
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(46.dp).clip(CircleShape).background(SoftBlueBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(d.name.take(2).uppercase(), color = RoyalCobalt, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(d.name, fontWeight = FontWeight.Bold)
                                    StatusPill(d.availabilityStatus)
                                }
                                Text("${d.mobile} • DL: ${d.licenceNumber}", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "DL Exp: ${d.licenceExpiryDate}" + (if (dlDays != null && dlDays <= 30) " ⚠️ ($dlDays d)" else "") + " • $assignedCount trips",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (dlDays != null && dlDays <= 15) StatusCancelled else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                IconButton(onClick = { WhatsAppHelper.openDialer(context, d.mobile) }) {
                                    Icon(Icons.Default.Call, contentDescription = "Call Driver", tint = RoyalCobalt)
                                }
                                IconButton(onClick = {
                                    WhatsAppHelper.openWhatsAppChat(context, d.whatsappNumber.ifBlank { d.mobile }, "Hello ${d.name}, checking in from MG TRAVELS.")
                                }) {
                                    Icon(Icons.Default.Chat, contentDescription = "WhatsApp Driver", tint = WhatsAppGreen)
                                }
                                IconButton(onClick = { viewingBookingsFor = d }) {
                                    Icon(Icons.Default.History, contentDescription = "Assigned Bookings")
                                }
                                IconButton(onClick = { editingDriver = d }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Driver")
                                }
                                IconButton(onClick = { onArchiveDriver(d) }) {
                                    Icon(
                                        if (d.isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                        contentDescription = "Archive Driver"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || editingDriver != null) {
        DriverEditorDialog(
            driver = editingDriver,
            vehicles = vehicles,
            onDismiss = { showAddDialog = false; editingDriver = null },
            onSave = {
                onSaveDriver(it)
                showAddDialog = false
                editingDriver = null
            }
        )
    }

    viewingBookingsFor?.let { drv ->
        val assigned = bookings.filter { it.driverId == drv.id }
        AlertDialog(
            onDismissRequest = { viewingBookingsFor = null },
            title = { Text("${drv.name} — Assigned Bookings (${assigned.size})") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (assigned.isEmpty()) Text("No bookings assigned yet.")
                    assigned.forEach { b ->
                        Text("• ${b.bookingCode} (${b.journeyDate}): ${b.customerName} — ${b.pickupAddress} → ${b.destinationAddress} [${b.bookingStatus}]", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewingBookingsFor = null }) { Text("Close") } }
        )
    }
}

@Composable
fun DriverEditorDialog(
    driver: DriverEntity?,
    vehicles: List<VehicleEntity>,
    onDismiss: () -> Unit,
    onSave: (DriverEntity) -> Unit
) {
    var name by remember { mutableStateOf(driver?.name ?: "") }
    var mobile by remember { mutableStateOf(driver?.mobile ?: "") }
    var whatsapp by remember { mutableStateOf(driver?.whatsappNumber ?: "") }
    var address by remember { mutableStateOf(driver?.address ?: "") }
    var dlNo by remember { mutableStateOf(driver?.licenceNumber ?: "") }
    var dlExp by remember { mutableStateOf(driver?.licenceExpiryDate ?: DateTimeUtils.todayDateString()) }
    var status by remember { mutableStateOf(driver?.availabilityStatus ?: "Available") }
    var notes by remember { mutableStateOf(driver?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (driver == null) "Add Driver" else "Edit Driver") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Driver Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(mobile, { mobile = it; if (whatsapp.isBlank()) whatsapp = it }, label = { Text("Mobile *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(whatsapp, { whatsapp = it }, label = { Text("WhatsApp Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(dlNo, { dlNo = it }, label = { Text("Driving Licence No *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                DatePickerField("Licence Expiry (DD-MM-YYYY)", dlExp, { dlExp = it }, Modifier.fillMaxWidth())
                OutlinedTextField(address, { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Available", "On Trip", "Off Duty").forEach { st ->
                        FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
                    }
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        DriverEntity(
                            id = driver?.id ?: "DRV-${UUID.randomUUID().toString().take(8)}",
                            accountId = driver?.accountId ?: "",
                            name = name.trim(),
                            mobile = mobile.trim(),
                            whatsappNumber = whatsapp.trim().ifBlank { mobile.trim() },
                            address = address.trim(),
                            licenceNumber = dlNo.trim(),
                            licenceExpiryDate = dlExp.trim(),
                            availabilityStatus = status,
                            assignedVehicleId = driver?.assignedVehicleId ?: vehicles.firstOrNull()?.id.orEmpty(),
                            notes = notes.trim(),
                            isArchived = driver?.isArchived ?: false
                        )
                    )
                },
                enabled = name.isNotBlank() && mobile.isNotBlank() && dlNo.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun VehiclesScreen(
    vehicles: List<VehicleEntity>,
    bookings: List<BookingEntity>,
    lang: AppLanguage,
    onSaveVehicle: (VehicleEntity) -> Unit,
    onArchiveVehicle: (VehicleEntity) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ACTIVE") }
    var editingVehicle by remember { mutableStateOf<VehicleEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var calendarVehicle by remember { mutableStateOf<VehicleEntity?>(null) }

    val filtered = remember(vehicles, query, filter) {
        vehicles.filter { v ->
            val q = query.trim().lowercase()
            val matchQ = q.isBlank() || v.name.lowercase().contains(q) || v.registrationNumber.lowercase().contains(q) || v.model.lowercase().contains(q)
            val matchF = when (filter) {
                "ARCHIVED" -> v.isArchived
                "Available", "On Trip", "Maintenance" -> !v.isArchived && v.availabilityStatus == filter
                "EXPIRING" -> !v.isArchived && listOf(v.insuranceExpiryDate, v.fitnessExpiryDate, v.permitExpiryDate)
                    .any { (DateTimeUtils.daysUntil(it) ?: 999) <= 30 }
                else -> !v.isArchived
            }
            matchQ && matchF
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(bi(lang, "Search vehicles or reg no...", "वाहन या नंबर खोजें...")) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = RoyalCobalt,
                contentColor = Color.White,
                modifier = Modifier.size(50.dp).testTag("add_vehicle_button")
            ) { Icon(Icons.Default.Add, contentDescription = "Add Vehicle") }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ACTIVE" to "Active", "Available" to "Available", "On Trip" to "On Trip", "EXPIRING" to "Docs Expiring", "ARCHIVED" to "Archived").forEach { (k, l) ->
                FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
            }
        }
        Spacer(Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Default.DirectionsCar,
                title = bi(lang, "No Vehicles Found", "कोई वाहन नहीं मिला"),
                subtitle = bi(lang, "Add cars, SUVs, or Tempo Travellers to track availability and document expiries.", "उपलब्धता और दस्तावेज़ ट्रैक करने के लिए वाहन जोड़ें।"),
                actionLabel = bi(lang, "Add Vehicle", "वाहन जोड़ें"),
                onAction = { showAddDialog = true }
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 84.dp)) {
                items(filtered, key = { it.id }) { v ->
                    val assignedCount = bookings.count { it.vehicleId == v.id }
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("${v.name} (${v.registrationNumber})", fontWeight = FontWeight.Bold)
                                    Text("${v.vehicleType} • ${v.seatingCapacity} Seats • ${DateTimeUtils.formatInr(v.defaultPerKmRate)}/km", style = MaterialTheme.typography.bodySmall)
                                }
                                StatusPill(v.availabilityStatus)
                            }
                            Text(
                                "Ins: ${v.insuranceExpiryDate} | Fit: ${v.fitnessExpiryDate} | Permit: ${v.permitExpiryDate} • $assignedCount trips",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { calendarVehicle = v }) {
                                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Availability Calendar")
                                }
                                IconButton(onClick = { editingVehicle = v }) { Icon(Icons.Default.Edit, contentDescription = "Edit Vehicle") }
                                IconButton(onClick = { onArchiveVehicle(v) }) {
                                    Icon(if (v.isArchived) Icons.Default.Unarchive else Icons.Default.Archive, contentDescription = "Archive Vehicle")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || editingVehicle != null) {
        VehicleEditorDialog(
            vehicle = editingVehicle,
            onDismiss = { showAddDialog = false; editingVehicle = null },
            onSave = {
                onSaveVehicle(it)
                showAddDialog = false
                editingVehicle = null
            }
        )
    }

    calendarVehicle?.let { veh ->
        VehicleAvailabilityCalendarDialog(
            vehicle = veh,
            bookings = bookings.filter { it.vehicleId == veh.id && it.bookingStatus != "Cancelled" },
            onDismiss = { calendarVehicle = null }
        )
    }
}

@Composable
fun VehicleEditorDialog(
    vehicle: VehicleEntity?,
    onDismiss: () -> Unit,
    onSave: (VehicleEntity) -> Unit
) {
    var name by remember { mutableStateOf(vehicle?.name ?: "") }
    var regNo by remember { mutableStateOf(vehicle?.registrationNumber ?: "") }
    var model by remember { mutableStateOf(vehicle?.model ?: "") }
    var type by remember { mutableStateOf(vehicle?.vehicleType ?: "Sedan") }
    var seatsStr by remember { mutableStateOf(vehicle?.seatingCapacity?.toString() ?: "4") }
    var rateStr by remember { mutableStateOf(vehicle?.defaultPerKmRate?.toInt()?.toString() ?: "14") }
    var insExp by remember { mutableStateOf(vehicle?.insuranceExpiryDate ?: DateTimeUtils.todayDateString()) }
    var fitExp by remember { mutableStateOf(vehicle?.fitnessExpiryDate ?: DateTimeUtils.todayDateString()) }
    var perExp by remember { mutableStateOf(vehicle?.permitExpiryDate ?: DateTimeUtils.todayDateString()) }
    var status by remember { mutableStateOf(vehicle?.availabilityStatus ?: "Available") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (vehicle == null) "Add Vehicle" else "Edit Vehicle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Vehicle Name * (e.g. Toyota Innova)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(regNo, { regNo = it.uppercase() }, label = { Text("Registration No * (e.g. UP16AB1234)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it }, label = { Text("Model / Year") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Sedan", "SUV", "Hatchback", "Tempo Traveller", "Luxury").forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(seatsStr, { seatsStr = it }, label = { Text("Seats") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(rateStr, { rateStr = it }, label = { Text("Rate ₹/km") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                DatePickerField("Insurance Expiry", insExp, { insExp = it }, Modifier.fillMaxWidth())
                DatePickerField("Fitness Expiry", fitExp, { fitExp = it }, Modifier.fillMaxWidth())
                DatePickerField("Permit Expiry", perExp, { perExp = it }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Available", "On Trip", "Maintenance").forEach { st ->
                        FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        VehicleEntity(
                            id = vehicle?.id ?: "VEH-${UUID.randomUUID().toString().take(8)}",
                            accountId = vehicle?.accountId ?: "",
                            name = name.trim(),
                            registrationNumber = regNo.trim(),
                            model = model.trim(),
                            vehicleType = type,
                            seatingCapacity = seatsStr.toIntOrNull() ?: 4,
                            insuranceExpiryDate = insExp.trim(),
                            fitnessExpiryDate = fitExp.trim(),
                            permitExpiryDate = perExp.trim(),
                            availabilityStatus = status,
                            defaultPerKmRate = rateStr.toDoubleOrNull() ?: 14.0,
                            isArchived = vehicle?.isArchived ?: false
                        )
                    )
                },
                enabled = name.isNotBlank() && regNo.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun VehicleAvailabilityCalendarDialog(
    vehicle: VehicleEntity,
    bookings: List<BookingEntity>,
    onDismiss: () -> Unit
) {
    val cal = Calendar.getInstance()
    val fmt = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
    val dayLbl = SimpleDateFormat("dd MMM", Locale.ENGLISH)
    val next14Days = remember {
        (0 until 14).map { offset ->
            val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            fmt.format(c.time) to dayLbl.format(c.time)
        }
    }
    val bookedDates = remember(bookings) { bookings.associateBy { it.journeyDate } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${vehicle.name} — 14-Day Calendar") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                next14Days.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { (dateKey, label) ->
                            val bk = bookedDates[dateKey]
                            Surface(
                                color = if (bk != null) SoftRoseBg else SoftEmeraldBg,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(label, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                                    Text(
                                        if (bk != null) "Booked (${bk.bookingCode})" else "Available",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (bk != null) StatusCancelled else WhatsAppGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
