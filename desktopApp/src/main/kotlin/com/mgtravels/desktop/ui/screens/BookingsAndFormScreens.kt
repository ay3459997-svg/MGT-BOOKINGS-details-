package com.mgtravels.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mgtravels.desktop.platform.DesktopPlatformServices
import com.mgtravels.desktop.ui.components.StatusBadge
import com.mgtravels.desktop.ui.components.statusColorFor
import com.mgtravels.desktop.ui.theme.*
import com.mgtravels.shared.core.AppLanguage
import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.core.bi
import com.mgtravels.shared.domain.WhatsAppMessageBuilder
import com.mgtravels.shared.model.BookingRecord
import com.mgtravels.shared.model.DriverRecord
import com.mgtravels.shared.model.VehicleRecord
import com.mgtravels.shared.remote.GeoSearchResult
import com.mgtravels.shared.remote.RoadRouteResult
import com.mgtravels.shared.remote.RoutePoint
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun DesktopBookingsScreen(
    bookings: List<BookingRecord>,
    lang: AppLanguage,
    onAddBooking: () -> Unit,
    onEditBooking: (BookingRecord) -> Unit,
    onUpdateStatus: (BookingRecord, String) -> Unit,
    onGeneratePdf: (BookingRecord) -> Unit,
    onDeleteBooking: (BookingRecord) -> Unit,
    onWhatsAppSent: (BookingRecord, String, String, String, String, String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<BookingRecord?>(null) }

    val filtered = remember(bookings, search, statusFilter) {
        val q = search.trim().lowercase()
        bookings.filter { !it.isDeleted }.filter { b ->
            val matchStatus = statusFilter == "ALL" || b.bookingStatus == statusFilter || b.paymentStatus == statusFilter
            val matchQ = q.isBlank() ||
                b.bookingCode.lowercase().contains(q) ||
                b.customerName.lowercase().contains(q) ||
                b.customerMobile.lowercase().contains(q) ||
                b.pickupAddress.lowercase().contains(q) ||
                b.destinationAddress.lowercase().contains(q) ||
                b.vehicleNumber.lowercase().contains(q)
            matchStatus && matchQ
        }
    }
    val selected = remember(filtered, selectedId) {
        filtered.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull()
    }

    Row(modifier = Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // Left Master List
        Column(modifier = Modifier.weight(1.1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text(bi(lang, "Search booking ID, customer, mobile, route...", "बुकिंग खोजें...")) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onAddBooking) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(bi(lang, "New Booking", "नई बुकिंग"))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ALL", "Confirmed", "Ongoing", "Completed", "Cancelled", "Pending").forEach { st ->
                    FilterChip(
                        selected = statusFilter == st,
                        onClick = { statusFilter = st },
                        label = { Text(st) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(bi(lang, "No matching bookings found.", "कोई बुकिंग नहीं मिली।"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { b ->
                        val isSelected = selected?.id == b.id
                        Card(
                            onClick = { selectedId = b.id },
                            shape = MgShapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surface
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) RoyalCobalt else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(b.bookingCode, style = MaterialTheme.typography.labelLarge, color = RoyalCobalt)
                                        Text(b.customerName, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("${b.journeyDate} • ${b.pickupTime} • ${b.pickupAddress} → ${b.destinationAddress}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Mobile: ${b.customerMobile} • Vehicle: ${b.vehicleNumber.ifBlank { "-" }}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(DateTimeUtils.formatInr(b.totalAmount), fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        StatusBadge(b.bookingStatus, statusColorFor(b.bookingStatus))
                                        StatusBadge(b.paymentStatus, statusColorFor(b.paymentStatus))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Right Detail & Actions Pane
        Card(
            modifier = Modifier.weight(0.9f).fillMaxHeight(),
            shape = MgShapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            if (selected == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Select a booking to inspect details, print PDF receipt, or send WhatsApp updates.")
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("${selected.bookingCode} • ${selected.customerName}", style = MaterialTheme.typography.headlineSmall)
                            Text("${selected.customerMobile} • Booked ${selected.bookingDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(onClick = { onEditBooking(selected) }) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
                            IconButton(onClick = { confirmDelete = selected }) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StatusCancelled) }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Confirmed", "Ongoing", "Completed", "Cancelled").forEach { st ->
                            FilterChip(
                                selected = selected.bookingStatus == st,
                                onClick = { if (selected.bookingStatus != st) onUpdateStatus(selected, st) },
                                label = { Text(st) }
                            )
                        }
                    }

                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), shape = MgShapes.medium) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Journey: ${selected.journeyDate} at ${selected.pickupTime} (${selected.tripType})", fontWeight = FontWeight.SemiBold)
                            Text("Pickup: ${selected.pickupAddress}")
                            Text("Destination: ${selected.destinationAddress}")
                            Text("Distance: ${selected.totalKilometres} KM • Vehicle: ${selected.vehicleName.ifBlank { "-" }} (${selected.vehicleNumber.ifBlank { "-" }})")
                            Text("Driver: ${selected.driverName.ifBlank { "Unassigned" }} (${selected.driverPhone.ifBlank { "-" }})")
                        }
                    }

                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), shape = MgShapes.medium) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Fare Breakdown", style = MaterialTheme.typography.titleSmall)
                            Text("Base: ${DateTimeUtils.formatInr(selected.baseCharges)} | Toll: ${DateTimeUtils.formatInr(selected.tollCharges)} | Driver: ${DateTimeUtils.formatInr(selected.driverCharges)}")
                            Text("Night: ${DateTimeUtils.formatInr(selected.nightCharges)} | Parking: ${DateTimeUtils.formatInr(selected.parkingCharges)} | Extra: ${DateTimeUtils.formatInr(selected.extraCharges)} | Discount: -${DateTimeUtils.formatInr(selected.discount)}")
                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Total: ${DateTimeUtils.formatInr(selected.totalAmount)}", fontWeight = FontWeight.Bold)
                                Text("Paid: ${DateTimeUtils.formatInr(selected.advancePayment)}", color = StatusConfirmed, fontWeight = FontWeight.Bold)
                                Text("Balance: ${DateTimeUtils.formatInr(selected.remainingAmount)}", color = StatusPending, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onGeneratePdf(selected) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(bi(lang, "Receipt & Print", "रसीद / प्रिंट"))
                        }
                        Button(
                            onClick = {
                                val msg = WhatsAppMessageBuilder.buildCustomerConfirmationMessage(selected, lang)
                                DesktopPlatformServices.copyToClipboard(msg)
                                DesktopPlatformServices.openWhatsApp(selected.customerWhatsApp.ifBlank { selected.customerMobile }, msg)
                                onWhatsAppSent(selected, "CUSTOMER", selected.customerName, selected.customerMobile, "BOOKING_CONFIRMATION", msg)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("WhatsApp Customer")
                        }
                    }
                    if (selected.driverPhone.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val msg = WhatsAppMessageBuilder.buildDriverAssignmentMessage(selected, lang)
                                DesktopPlatformServices.copyToClipboard(msg)
                                DesktopPlatformServices.openWhatsApp(selected.driverPhone, msg)
                                onWhatsAppSent(selected, "DRIVER", selected.driverName, selected.driverPhone, "DRIVER_ASSIGNMENT", msg)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Badge, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Send Duty Details to Driver on WhatsApp")
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete Booking ${b.bookingCode}?") },
            text = { Text("This marks ${b.customerName}'s booking as deleted and syncs to Appwrite Cloud.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCancelled),
                    onClick = {
                        onDeleteBooking(b)
                        confirmDelete = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun DesktopAddEditBookingScreen(
    existing: BookingRecord?,
    drivers: List<DriverRecord>,
    vehicles: List<VehicleRecord>,
    lang: AppLanguage,
    onSearchAddress: suspend (String) -> Result<List<GeoSearchResult>>,
    onCalculateRoute: suspend (List<RoutePoint>) -> Result<RoadRouteResult>,
    onCheckConflicts: suspend (String, String, String, String?) -> Pair<BookingRecord?, BookingRecord?>,
    onSave: (BookingRecord) -> Unit,
    onCancel: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var bookingDate by remember { mutableStateOf(existing?.bookingDate ?: DateTimeUtils.todayDateString()) }
    var journeyDate by remember { mutableStateOf(existing?.journeyDate ?: DateTimeUtils.todayDateString()) }
    var pickupTime by remember { mutableStateOf(existing?.pickupTime ?: "09:00 AM") }
    var tripType by remember { mutableStateOf(existing?.tripType ?: "One-way") }
    var bookingStatus by remember { mutableStateOf(existing?.bookingStatus ?: "Confirmed") }

    var customerName by remember { mutableStateOf(existing?.customerName.orEmpty()) }
    var customerMobile by remember { mutableStateOf(existing?.customerMobile.orEmpty()) }
    var customerWhatsApp by remember { mutableStateOf(existing?.customerWhatsApp.orEmpty()) }
    var pickupAddress by remember { mutableStateOf(existing?.pickupAddress.orEmpty()) }
    var destinationAddress by remember { mutableStateOf(existing?.destinationAddress.orEmpty()) }
    var specialInstructions by remember { mutableStateOf(existing?.specialInstructions.orEmpty()) }

    var pickupPt by remember {
        val lat = existing?.pickupLat
        val lng = existing?.pickupLng
        mutableStateOf(if (lat != null && lng != null) RoutePoint(lat, lng) else null)
    }
    var dropPt by remember {
        val lat = existing?.destinationLat
        val lng = existing?.destinationLng
        mutableStateOf(if (lat != null && lng != null) RoutePoint(lat, lng) else null)
    }
    var geoSuggestions by remember { mutableStateOf<List<GeoSearchResult>>(emptyList()) }
    var geoTargetField by remember { mutableStateOf("PICKUP") }
    var routeInfo by remember { mutableStateOf("") }

    var selectedVehicleId by remember { mutableStateOf(existing?.vehicleId.orEmpty()) }
    var selectedDriverId by remember { mutableStateOf(existing?.driverId.orEmpty()) }
    var conflictWarning by remember { mutableStateOf("") }

    var totalKm by remember { mutableStateOf(if ((existing?.totalKilometres ?: 0.0) > 0) existing!!.totalKilometres.toString() else "0") }
    var perKmRate by remember { mutableStateOf(if ((existing?.perKmRate ?: 0.0) > 0) existing!!.perKmRate.toString() else "14") }
    var baseCharges by remember { mutableStateOf(if ((existing?.baseCharges ?: 0.0) > 0) existing!!.baseCharges.toString() else "0") }
    var tollCharges by remember { mutableStateOf((existing?.tollCharges ?: 0.0).toString()) }
    var driverCharges by remember { mutableStateOf((existing?.driverCharges ?: 0.0).toString()) }
    var nightCharges by remember { mutableStateOf((existing?.nightCharges ?: 0.0).toString()) }
    var parkingCharges by remember { mutableStateOf((existing?.parkingCharges ?: 0.0).toString()) }
    var extraCharges by remember { mutableStateOf((existing?.extraCharges ?: 0.0).toString()) }
    var discount by remember { mutableStateOf((existing?.discount ?: 0.0).toString()) }
    var advancePayment by remember { mutableStateOf((existing?.advancePayment ?: 0.0).toString()) }

    var errorText by remember { mutableStateOf("") }

    val baseVal = baseCharges.toDoubleOrNull() ?: 0.0
    val totalComputed = (baseVal + (tollCharges.toDoubleOrNull() ?: 0.0) + (driverCharges.toDoubleOrNull() ?: 0.0) +
        (nightCharges.toDoubleOrNull() ?: 0.0) + (parkingCharges.toDoubleOrNull() ?: 0.0) +
        (extraCharges.toDoubleOrNull() ?: 0.0) - (discount.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
    val advVal = advancePayment.toDoubleOrNull() ?: 0.0
    val remainingComputed = (totalComputed - advVal).coerceAtLeast(0.0)

    LaunchedEffect(journeyDate, selectedDriverId, selectedVehicleId) {
        val (dConf, vConf) = onCheckConflicts(journeyDate, selectedDriverId, selectedVehicleId, existing?.id)
        conflictWarning = buildString {
            if (dConf != null) append("Driver already assigned to ${dConf.bookingCode} on $journeyDate. ")
            if (vConf != null) append("Vehicle already assigned to ${vConf.bookingCode} on $journeyDate.")
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (existing == null) bi(lang, "New Car Booking", "नई कार बुकिंग")
                else bi(lang, "Edit Booking ${existing.bookingCode}", "बुकिंग संपादित करें ${existing.bookingCode}"),
                style = MaterialTheme.typography.headlineMedium
            )
            OutlinedButton(onClick = onCancel) { Text(bi(lang, "Cancel (Esc)", "रद्द करें")) }
        }

        if (conflictWarning.isNotBlank()) {
            Surface(color = SoftAmberBg, shape = MgShapes.small, modifier = Modifier.fillMaxWidth()) {
                Text(conflictWarning, color = StatusPending, modifier = Modifier.padding(10.dp), fontWeight = FontWeight.SemiBold)
            }
        }
        if (errorText.isNotBlank()) {
            Surface(color = SoftRoseBg, shape = MgShapes.small, modifier = Modifier.fillMaxWidth()) {
                Text(errorText, color = StatusCancelled, modifier = Modifier.padding(10.dp))
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Column 1: Customer, Trip & Route
            Card(modifier = Modifier.weight(1f), shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(bi(lang, "Temporary Customer & Journey Details", "ग्राहक और यात्रा विवरण"), style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(customerName, { customerName = it }, label = { Text("Customer Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(customerMobile, { customerMobile = it }, label = { Text("Mobile *") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(customerWhatsApp, { customerWhatsApp = it }, label = { Text("WhatsApp (optional)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(journeyDate, { journeyDate = it }, label = { Text("Journey Date (dd-MM-yyyy) *") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(pickupTime, { pickupTime = it }, label = { Text("Pickup Time (hh:mm AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("One-way", "Round-trip", "Multiple stops").forEach { tt ->
                            FilterChip(selected = tripType == tt, onClick = { tripType = tt }, label = { Text(tt) })
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(pickupAddress, { pickupAddress = it }, label = { Text("Pickup Address *") }, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            geoTargetField = "PICKUP"
                            scope.launch { geoSuggestions = onSearchAddress(pickupAddress).getOrDefault(emptyList()) }
                        }) { Icon(Icons.Default.Search, contentDescription = "Search pickup") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(destinationAddress, { destinationAddress = it }, label = { Text("Destination Address *") }, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            geoTargetField = "DROP"
                            scope.launch { geoSuggestions = onSearchAddress(destinationAddress).getOrDefault(emptyList()) }
                        }) { Icon(Icons.Default.Search, contentDescription = "Search drop") }
                    }

                    if (geoSuggestions.isNotEmpty()) {
                        Surface(color = SoftBlueBg, shape = MgShapes.small) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Select $geoTargetField suggestion:", style = MaterialTheme.typography.labelMedium, color = RoyalCobalt)
                                geoSuggestions.take(4).forEach { s ->
                                    TextButton(onClick = {
                                        if (geoTargetField == "PICKUP") {
                                            pickupAddress = s.shortName
                                            pickupPt = RoutePoint(s.lat, s.lng)
                                        } else {
                                            destinationAddress = s.shortName
                                            dropPt = RoutePoint(s.lat, s.lng)
                                        }
                                        geoSuggestions = emptyList()
                                    }) { Text(s.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }

                    if (pickupPt != null && dropPt != null) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                onCalculateRoute(listOf(pickupPt!!, dropPt!!)).fold(
                                    onSuccess = { res ->
                                        val km = if (tripType == "Round-trip") res.distanceKm * 2 else res.distanceKm
                                        totalKm = km.toString()
                                        val rate = perKmRate.toDoubleOrNull() ?: 14.0
                                        baseCharges = kotlin.math.round(km * rate).toString()
                                        routeInfo = "OSRM Route: ${res.distanceKm} km (~${res.durationMinutes} min)"
                                    },
                                    onFailure = { routeInfo = it.message ?: "Route unavailable" }
                                )
                            }
                        }) {
                            Icon(Icons.Default.Route, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Calculate Road KM via OSRM")
                        }
                        if (routeInfo.isNotBlank()) Text(routeInfo, style = MaterialTheme.typography.bodySmall, color = RoyalCobalt)
                    }

                    OutlinedTextField(specialInstructions, { specialInstructions = it }, label = { Text("Notes / Instructions") }, modifier = Modifier.fillMaxWidth())
                }
            }

            // Column 2: Fleet & Fare Calculator
            Card(modifier = Modifier.weight(1f), shape = MgShapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(bi(lang, "Fleet, Driver & Charges (INR ₹)", "वाहन, ड्राइवर और किराया"), style = MaterialTheme.typography.titleMedium)

                    Text("Assign Vehicle:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(selected = selectedVehicleId.isBlank(), onClick = { selectedVehicleId = "" }, label = { Text("None") })
                        vehicles.take(4).forEach { v ->
                            FilterChip(
                                selected = selectedVehicleId == v.id,
                                onClick = {
                                    selectedVehicleId = v.id
                                    perKmRate = v.defaultPerKmRate.toString()
                                },
                                label = { Text("${v.name} (${v.registrationNumber})") }
                            )
                        }
                    }

                    Text("Assign Driver:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(selected = selectedDriverId.isBlank(), onClick = { selectedDriverId = "" }, label = { Text("None") })
                        drivers.take(4).forEach { d ->
                            FilterChip(selected = selectedDriverId == d.id, onClick = { selectedDriverId = d.id }, label = { Text(d.name) })
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(totalKm, {
                            totalKm = it
                            val k = it.toDoubleOrNull() ?: 0.0
                            val r = perKmRate.toDoubleOrNull() ?: 0.0
                            if (k > 0 && r > 0) baseCharges = (k * r).toString()
                        }, label = { Text("Total KM") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(perKmRate, {
                            perKmRate = it
                            val k = totalKm.toDoubleOrNull() ?: 0.0
                            val r = it.toDoubleOrNull() ?: 0.0
                            if (k > 0 && r > 0) baseCharges = (k * r).toString()
                        }, label = { Text("Rate / KM") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(baseCharges, { baseCharges = it }, label = { Text("Base Charges") }, singleLine = true, modifier = Modifier.weight(1f))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(tollCharges, { tollCharges = it }, label = { Text("Toll") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(driverCharges, { driverCharges = it }, label = { Text("Driver Allow.") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(nightCharges, { nightCharges = it }, label = { Text("Night") }, singleLine = true, modifier = Modifier.weight(1f))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(parkingCharges, { parkingCharges = it }, label = { Text("Parking") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(extraCharges, { extraCharges = it }, label = { Text("Extra") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(discount, { discount = it }, label = { Text("Discount") }, singleLine = true, modifier = Modifier.weight(1f))
                    }

                    OutlinedTextField(advancePayment, { advancePayment = it }, label = { Text("Advance / Received Payment (₹)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Confirmed", "Ongoing", "Completed", "Cancelled").forEach { st ->
                            FilterChip(selected = bookingStatus == st, onClick = { bookingStatus = st }, label = { Text(st) })
                        }
                    }

                    Surface(color = SoftBlueBg, shape = MgShapes.small, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Total: ${DateTimeUtils.formatInr(totalComputed)}", fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                            Text("Balance: ${DateTimeUtils.formatInr(remainingComputed)}", fontWeight = FontWeight.Bold, color = RoyalCobalt)
                        }
                    }

                    Button(
                        onClick = {
                            if (customerName.isBlank() || customerMobile.isBlank() || pickupAddress.isBlank() || destinationAddress.isBlank()) {
                                errorText = "Customer name, mobile, pickup and destination are required."
                                return@Button
                            }
                            if (!DateTimeUtils.isValidDate(journeyDate)) {
                                errorText = "Enter journey date in dd-MM-yyyy format."
                                return@Button
                            }
                            val v = vehicles.firstOrNull { it.id == selectedVehicleId }
                            val d = drivers.firstOrNull { it.id == selectedDriverId }
                            onSave(
                                BookingRecord(
                                    id = existing?.id ?: "BKID-${UUID.randomUUID().toString().take(10)}",
                                    accountId = existing?.accountId.orEmpty(),
                                    bookingCode = existing?.bookingCode.orEmpty(),
                                    bookingDate = bookingDate,
                                    journeyDate = journeyDate,
                                    pickupTime = pickupTime,
                                    customerName = customerName.trim(),
                                    customerMobile = customerMobile.trim(),
                                    customerWhatsApp = customerWhatsApp.trim().ifBlank { customerMobile.trim() },
                                    pickupAddress = pickupAddress.trim(),
                                    destinationAddress = destinationAddress.trim(),
                                    specialInstructions = specialInstructions.trim(),
                                    pickupLat = pickupPt?.lat,
                                    pickupLng = pickupPt?.lng,
                                    destinationLat = dropPt?.lat,
                                    destinationLng = dropPt?.lng,
                                    totalKilometres = totalKm.toDoubleOrNull() ?: 0.0,
                                    tripType = tripType,
                                    vehicleId = v?.id.orEmpty(),
                                    vehicleName = v?.name.orEmpty(),
                                    vehicleNumber = v?.registrationNumber.orEmpty(),
                                    driverId = d?.id.orEmpty(),
                                    driverName = d?.name.orEmpty(),
                                    driverPhone = d?.mobile.orEmpty(),
                                    perKmRate = perKmRate.toDoubleOrNull() ?: 0.0,
                                    baseCharges = baseVal,
                                    tollCharges = tollCharges.toDoubleOrNull() ?: 0.0,
                                    driverCharges = driverCharges.toDoubleOrNull() ?: 0.0,
                                    nightCharges = nightCharges.toDoubleOrNull() ?: 0.0,
                                    parkingCharges = parkingCharges.toDoubleOrNull() ?: 0.0,
                                    extraCharges = extraCharges.toDoubleOrNull() ?: 0.0,
                                    discount = discount.toDoubleOrNull() ?: 0.0,
                                    advancePayment = advVal,
                                    bookingStatus = bookingStatus,
                                    createdAt = existing?.createdAt ?: System.currentTimeMillis()
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(bi(lang, "Save Booking & Backup", "बुकिंग सहेजें और बैकअप लें"))
                    }
                }
            }
        }
    }
}
