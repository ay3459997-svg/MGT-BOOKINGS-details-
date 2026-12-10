package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.*
import com.example.data.remote.GeoSearchResult
import com.example.data.remote.RoadRouteResult
import com.example.data.remote.RoutePoint
import com.example.ui.components.DatePickerField
import com.example.ui.components.OsmMapContainer
import com.example.ui.components.TimePicker12Field
import android.content.Context
import android.location.LocationManager
import com.example.ui.theme.RoyalCobalt
import com.example.ui.theme.SoftAmberBg
import com.example.ui.theme.StatusPending
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditBookingScreen(
    existingBooking: BookingEntity?,
    drivers: List<DriverEntity>,
    vehicles: List<VehicleEntity>,
    lang: AppLanguage,
    isWideScreen: Boolean,
    onSearchAddress: suspend (String) -> Result<List<GeoSearchResult>>,
    onReverseGeocode: suspend (Double, Double) -> Result<String>,
    onCalculateRoute: suspend (List<RoutePoint>) -> Result<RoadRouteResult>,
    onCheckConflicts: suspend (String, String, String, String?) -> Pair<BookingEntity?, BookingEntity?>,
    onSaveBooking: (BookingEntity) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val moshi = remember { Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build() }
    val stopListType = remember { Types.newParameterizedType(List::class.java, StopPoint::class.java) }
    val stopAdapter = remember { moshi.adapter<List<StopPoint>>(stopListType) }

    // Temporary Customer Fields (strictly stored inside booking)
    var customerName by remember(existingBooking) { mutableStateOf(existingBooking?.customerName ?: "") }
    var customerMobile by remember(existingBooking) { mutableStateOf(existingBooking?.customerMobile ?: "") }
    var customerWhatsApp by remember(existingBooking) { mutableStateOf(existingBooking?.customerWhatsApp ?: "") }
    var specialInstructions by remember(existingBooking) { mutableStateOf(existingBooking?.specialInstructions ?: "") }

    // Journey & Route
    var journeyDate by remember(existingBooking) { mutableStateOf(existingBooking?.journeyDate ?: DateTimeUtils.todayDateString()) }
    var pickupTime by remember(existingBooking) { mutableStateOf(existingBooking?.pickupTime ?: DateTimeUtils.currentTime12String()) }
    var tripType by remember(existingBooking) { mutableStateOf(existingBooking?.tripType ?: "One-way") }
    var pickupAddress by remember(existingBooking) { mutableStateOf(existingBooking?.pickupAddress ?: "") }
    var destinationAddress by remember(existingBooking) { mutableStateOf(existingBooking?.destinationAddress ?: "") }
    var pickupPoint by remember(existingBooking) {
        mutableStateOf(
            if (existingBooking?.pickupLat != null && existingBooking.pickupLng != null)
                RoutePoint(existingBooking.pickupLat, existingBooking.pickupLng) else null
        )
    }
    var destPoint by remember(existingBooking) {
        mutableStateOf(
            if (existingBooking?.destinationLat != null && existingBooking.destinationLng != null)
                RoutePoint(existingBooking.destinationLat, existingBooking.destinationLng) else null
        )
    }
    var stops by remember(existingBooking) {
        mutableStateOf(
            existingBooking?.stopsJson?.let { runCatching { stopAdapter.fromJson(it) }.getOrNull() } ?: emptyList()
        )
    }
    var totalKmStr by remember(existingBooking) { mutableStateOf(existingBooking?.totalKilometres?.let { if (it > 0) it.toString() else "" } ?: "") }

    // Map UI State
    var showMapSelector by remember { mutableStateOf(false) }
    var activePinMode by remember { mutableStateOf("PICKUP") } // PICKUP, DROP, STOP
    var mapSearchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<GeoSearchResult>>(emptyList()) }
    var routePolyline by remember { mutableStateOf<List<RoutePoint>>(emptyList()) }
    var mapStatusMsg by remember { mutableStateOf<String?>(null) }
    var mapCenter by remember { mutableStateOf(RoutePoint(28.6139, 77.2090)) } // Default New Delhi, India

    // Fleet & Driver
    var selectedVehicleId by remember(existingBooking) { mutableStateOf(existingBooking?.vehicleId ?: "") }
    var selectedDriverId by remember(existingBooking) { mutableStateOf(existingBooking?.driverId ?: "") }
    var bookingNotes by remember(existingBooking) { mutableStateOf(existingBooking?.bookingNotes ?: "") }

    // Charges
    var perKmStr by remember(existingBooking) { mutableStateOf(existingBooking?.perKmRate?.toString() ?: "14") }
    var baseChargesStr by remember(existingBooking) { mutableStateOf(existingBooking?.baseCharges?.toString() ?: "0") }
    var tollStr by remember(existingBooking) { mutableStateOf(existingBooking?.tollCharges?.toString() ?: "0") }
    var driverChgStr by remember(existingBooking) { mutableStateOf(existingBooking?.driverCharges?.toString() ?: "0") }
    var nightChgStr by remember(existingBooking) { mutableStateOf(existingBooking?.nightCharges?.toString() ?: "0") }
    var parkingChgStr by remember(existingBooking) { mutableStateOf(existingBooking?.parkingCharges?.toString() ?: "0") }
    var extraChgStr by remember(existingBooking) { mutableStateOf(existingBooking?.extraCharges?.toString() ?: "0") }
    var discountStr by remember(existingBooking) { mutableStateOf(existingBooking?.discount?.toString() ?: "0") }
    var advanceStr by remember(existingBooking) { mutableStateOf(existingBooking?.advancePayment?.toString() ?: "0") }
    var baseManuallyEdited by remember { mutableStateOf(existingBooking != null) }

    // Conflict warning dialog
    var conflictDialogMsg by remember { mutableStateOf<String?>(null) }
    var pendingBookingToSave by remember { mutableStateOf<BookingEntity?>(null) }

    // Auto-calc Base Charges from Total KM * Per KM
    LaunchedEffect(totalKmStr, perKmStr, tripType) {
        if (!baseManuallyEdited) {
            val km = totalKmStr.toDoubleOrNull() ?: 0.0
            val rate = perKmStr.toDoubleOrNull() ?: 0.0
            val mult = if (tripType == "Round-trip") 2.0 else 1.0
            baseChargesStr = ((km * mult * rate).toInt()).toString()
        }
    }

    val baseVal = baseChargesStr.toDoubleOrNull() ?: 0.0
    val tollVal = tollStr.toDoubleOrNull() ?: 0.0
    val driverVal = driverChgStr.toDoubleOrNull() ?: 0.0
    val nightVal = nightChgStr.toDoubleOrNull() ?: 0.0
    val parkingVal = parkingChgStr.toDoubleOrNull() ?: 0.0
    val extraVal = extraChgStr.toDoubleOrNull() ?: 0.0
    val discountVal = discountStr.toDoubleOrNull() ?: 0.0
    val advanceVal = advanceStr.toDoubleOrNull() ?: 0.0
    val totalAmount = (baseVal + tollVal + driverVal + nightVal + parkingVal + extraVal - discountVal).coerceAtLeast(0.0)
    val remainingAmount = (totalAmount - advanceVal).coerceAtLeast(0.0)

    fun recalculateRouteIfReady() {
        val p = pickupPoint ?: return
        val d = destPoint ?: return
        val wps = buildList {
            add(p)
            stops.forEach { s -> if (s.lat != null && s.lng != null) add(RoutePoint(s.lat, s.lng)) }
            add(d)
        }
        scope.launch {
            onCalculateRoute(wps).fold(
                onSuccess = { res ->
                    routePolyline = res.polylinePoints
                    totalKmStr = res.distanceKm.toString()
                    baseManuallyEdited = false
                    mapStatusMsg = "Road distance: ${res.distanceKm} KM (~${res.durationMinutes} min via OSRM)"
                },
                onFailure = { err ->
                    mapStatusMsg = err.message ?: "OSRM routing unavailable; enter total KM manually."
                }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun useCurrentGpsLocation() {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val loc = listOfNotNull(
            lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER),
            lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
            lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
        ).maxByOrNull { it.time }
        if (loc != null) {
            val pt = RoutePoint(loc.latitude, loc.longitude)
            pickupPoint = pt
            mapCenter = pt
            scope.launch {
                val addr = onReverseGeocode(loc.latitude, loc.longitude).getOrElse { "%.5f, %.5f".format(loc.latitude, loc.longitude) }
                pickupAddress = addr
            }
            recalculateRouteIfReady()
        } else {
            mapStatusMsg = "Unable to acquire last GPS fix. Tap the map or search address."
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) useCurrentGpsLocation() else mapStatusMsg = "Location permission denied. Enter pickup manually."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (existingBooking == null) bi(lang, "New Car Booking", "नई कार बुकिंग")
                else bi(lang, "Edit ${existingBooking.bookingCode}", "संपादित करें ${existingBooking.bookingCode}"),
                style = MaterialTheme.typography.headlineSmall
            )
            TextButton(onClick = onCancel) { Text(bi(lang, "Cancel", "रद्द करें")) }
        }

        // 1. Temporary Customer Details (Strictly scoped inside booking)
        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(bi(lang, "Customer Details (Booking Only)", "ग्राहक विवरण (केवल बुकिंग हेतु)"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                OutlinedTextField(
                    value = customerName,
                    onValueChange = { customerName = it },
                    label = { Text(bi(lang, "Customer Name *", "ग्राहक का नाम *")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("booking_customer_name")
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customerMobile,
                        onValueChange = {
                            customerMobile = it
                            if (customerWhatsApp.isBlank() || customerWhatsApp == customerMobile.dropLast(1)) {
                                customerWhatsApp = it
                            }
                        },
                        label = { Text(bi(lang, "Mobile *", "मोबाइल *")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("booking_customer_mobile")
                    )
                    OutlinedTextField(
                        value = customerWhatsApp,
                        onValueChange = { customerWhatsApp = it },
                        label = { Text("WhatsApp") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = specialInstructions,
                    onValueChange = { specialInstructions = it },
                    label = { Text(bi(lang, "Special Instructions", "विशेष निर्देश")) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 2. Journey, OpenStreetMap Selector, Stops & Road Distance
        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(bi(lang, "Route & Schedule", "यात्रा और रूट"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                    FilledTonalButton(onClick = { showMapSelector = !showMapSelector }) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showMapSelector) bi(lang, "Hide Map", "मैप छुपाएं") else bi(lang, "Map Selector", "मैप से चुनें"))
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerField(bi(lang, "Journey Date", "यात्रा तिथि"), journeyDate, { journeyDate = it }, Modifier.weight(1f))
                    TimePicker12Field(bi(lang, "Pickup Time", "पिकअप समय"), pickupTime, { pickupTime = it }, Modifier.weight(1f))
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("One-way", "Round-trip", "Multiple stops").forEach { tt ->
                        FilterChip(selected = tripType == tt, onClick = { tripType = tt }, label = { Text(tt) })
                    }
                }

                OutlinedTextField(
                    value = pickupAddress,
                    onValueChange = { pickupAddress = it },
                    label = { Text(bi(lang, "Pickup Address *", "पिकअप पता *")) },
                    trailingIcon = {
                        IconButton(onClick = {
                            val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (fine || coarse) useCurrentGpsLocation()
                            else locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                        }) {
                            Icon(Icons.Default.MyLocation, contentDescription = "Use Current Location")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("booking_pickup_input")
                )

                OutlinedTextField(
                    value = destinationAddress,
                    onValueChange = { destinationAddress = it },
                    label = { Text(bi(lang, "Destination Address *", "गंतव्य पता *")) },
                    modifier = Modifier.fillMaxWidth().testTag("booking_dest_input")
                )

                // Additional Stops list
                if (stops.isNotEmpty()) {
                    stops.forEachIndexed { idx, s ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Stop ${idx + 1}: ${s.name}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                stops = stops.toMutableList().apply { removeAt(idx) }
                                recalculateRouteIfReady()
                            }) { Icon(Icons.Default.Close, contentDescription = "Remove stop") }
                        }
                    }
                }

                if (showMapSelector) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = activePinMode == "PICKUP", onClick = { activePinMode = "PICKUP" }, label = { Text("Set Pickup") })
                        FilterChip(selected = activePinMode == "DROP", onClick = { activePinMode = "DROP" }, label = { Text("Set Drop") })
                        FilterChip(selected = activePinMode == "STOP", onClick = { activePinMode = "STOP" }, label = { Text("+ Add Stop") })
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = mapSearchQuery,
                            onValueChange = { mapSearchQuery = it },
                            placeholder = { Text("Search address (Nominatim)...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            scope.launch {
                                onSearchAddress(mapSearchQuery).fold(
                                    onSuccess = { searchResults = it },
                                    onFailure = { mapStatusMsg = it.message }
                                )
                            }
                        }) { Icon(Icons.Default.Search, contentDescription = "Search") }
                    }

                    searchResults.forEach { res ->
                        TextButton(
                            onClick = {
                                val pt = RoutePoint(res.lat, res.lng)
                                mapCenter = pt
                                when (activePinMode) {
                                    "PICKUP" -> { pickupPoint = pt; pickupAddress = res.shortName }
                                    "DROP" -> { destPoint = pt; destinationAddress = res.shortName }
                                    else -> stops = stops + StopPoint(res.shortName, res.lat, res.lng)
                                }
                                searchResults = emptyList()
                                recalculateRouteIfReady()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📍 ${res.displayName}", maxLines = 2, modifier = Modifier.fillMaxWidth())
                        }
                    }

                    OsmMapContainer(
                        pickup = pickupPoint,
                        destination = destPoint,
                        stops = stops.mapNotNull { if (it.lat != null && it.lng != null) RoutePoint(it.lat, it.lng) else null },
                        routePolyline = routePolyline,
                        centerPoint = mapCenter,
                        modifier = Modifier.fillMaxWidth().height(250.dp),
                        onMapTap = { lat, lng ->
                            val pt = RoutePoint(lat, lng)
                            mapCenter = pt
                            scope.launch {
                                val label = onReverseGeocode(lat, lng).getOrElse { "%.4f, %.4f".format(lat, lng) }
                                when (activePinMode) {
                                    "PICKUP" -> { pickupPoint = pt; pickupAddress = label }
                                    "DROP" -> { destPoint = pt; destinationAddress = label }
                                    else -> stops = stops + StopPoint(label, lat, lng)
                                }
                                recalculateRouteIfReady()
                            }
                        }
                    )

                    mapStatusMsg?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = RoyalCobalt)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = totalKmStr,
                        onValueChange = { totalKmStr = it; baseManuallyEdited = false },
                        label = { Text(bi(lang, "Total KM", "कुल किमी")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("booking_km_input")
                    )
                    OutlinedTextField(
                        value = perKmStr,
                        onValueChange = { perKmStr = it; baseManuallyEdited = false },
                        label = { Text(bi(lang, "Per KM (₹)", "प्रति किमी (₹)")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. Driver & Vehicle Selection
        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(bi(lang, "Assign Vehicle & Driver", "वाहन और ड्राइवर चुनें"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)

                var vehMenu by remember { mutableStateOf(false) }
                val selVeh = vehicles.firstOrNull { it.id == selectedVehicleId }
                ExposedDropdownMenuBox(expanded = vehMenu, onExpandedChange = { vehMenu = it }) {
                    OutlinedTextField(
                        value = selVeh?.let { "${it.name} (${it.registrationNumber})" } ?: bi(lang, "Select Vehicle", "वाहन चुनें"),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(bi(lang, "Vehicle", "वाहन")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vehMenu) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = vehMenu, onDismissRequest = { vehMenu = false }) {
                        vehicles.filter { !it.isArchived }.forEach { v ->
                            DropdownMenuItem(
                                text = { Text("${v.name} [${v.registrationNumber}] • ${v.availabilityStatus}") },
                                onClick = {
                                    selectedVehicleId = v.id
                                    perKmStr = v.defaultPerKmRate.toInt().toString()
                                    vehMenu = false
                                }
                            )
                        }
                    }
                }

                var drvMenu by remember { mutableStateOf(false) }
                val selDrv = drivers.firstOrNull { it.id == selectedDriverId }
                ExposedDropdownMenuBox(expanded = drvMenu, onExpandedChange = { drvMenu = it }) {
                    OutlinedTextField(
                        value = selDrv?.let { "${it.name} (${it.mobile})" } ?: bi(lang, "Select Driver", "ड्राइवर चुनें"),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(bi(lang, "Driver", "ड्राइवर")) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = drvMenu) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = drvMenu, onDismissRequest = { drvMenu = false }) {
                        drivers.filter { !it.isArchived }.forEach { d ->
                            DropdownMenuItem(
                                text = { Text("${d.name} (${d.mobile}) • ${d.availabilityStatus}") },
                                onClick = {
                                    selectedDriverId = d.id
                                    drvMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // 4. Fare Calculation Breakdown (INR ₹)
        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(bi(lang, "Fare Breakdown (INR ₹)", "किराया विवरण (₹)"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = baseChargesStr,
                        onValueChange = { baseChargesStr = it; baseManuallyEdited = true },
                        label = { Text("Base (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tollStr,
                        onValueChange = { tollStr = it },
                        label = { Text("Toll (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = driverChgStr,
                        onValueChange = { driverChgStr = it },
                        label = { Text("Driver (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = nightChgStr,
                        onValueChange = { nightChgStr = it },
                        label = { Text("Night (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = parkingChgStr,
                        onValueChange = { parkingChgStr = it },
                        label = { Text("Parking (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = extraChgStr,
                        onValueChange = { extraChgStr = it },
                        label = { Text("Extra (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = discountStr,
                        onValueChange = { discountStr = it },
                        label = { Text("Discount (-₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = advanceStr,
                        onValueChange = { advanceStr = it },
                        label = { Text("Advance Paid (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(bi(lang, "Total Amount", "कुल राशि"), fontWeight = FontWeight.Bold)
                    Text(DateTimeUtils.formatInrExact(totalAmount), style = MaterialTheme.typography.titleMedium, color = RoyalCobalt, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(bi(lang, "Remaining Balance", "शेष राशि"))
                    Text(DateTimeUtils.formatInrExact(remainingAmount), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        OutlinedTextField(
            value = bookingNotes,
            onValueChange = { bookingNotes = it },
            label = { Text(bi(lang, "Booking Notes", "बुकिंग नोट्स")) },
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                val veh = vehicles.firstOrNull { it.id == selectedVehicleId }
                val drv = drivers.firstOrNull { it.id == selectedDriverId }
                val entity = BookingEntity(
                    id = existingBooking?.id ?: "BKID-${UUID.randomUUID().toString().take(10)}",
                    accountId = existingBooking?.accountId ?: "",
                    bookingCode = existingBooking?.bookingCode ?: "",
                    bookingDate = existingBooking?.bookingDate ?: DateTimeUtils.todayDateString(),
                    journeyDate = journeyDate.trim(),
                    pickupTime = pickupTime.trim(),
                    customerName = customerName.trim(),
                    customerMobile = customerMobile.trim(),
                    customerWhatsApp = customerWhatsApp.trim().ifBlank { customerMobile.trim() },
                    pickupAddress = pickupAddress.trim(),
                    destinationAddress = destinationAddress.trim(),
                    specialInstructions = specialInstructions.trim(),
                    pickupLat = pickupPoint?.lat,
                    pickupLng = pickupPoint?.lng,
                    destinationLat = destPoint?.lat,
                    destinationLng = destPoint?.lng,
                    stopsJson = stopAdapter.toJson(stops),
                    totalKilometres = totalKmStr.toDoubleOrNull() ?: 0.0,
                    tripType = tripType,
                    vehicleId = veh?.id ?: "",
                    vehicleName = veh?.name ?: "",
                    vehicleNumber = veh?.registrationNumber ?: "",
                    driverId = drv?.id ?: "",
                    driverName = drv?.name ?: "",
                    driverPhone = drv?.mobile ?: "",
                    bookingNotes = bookingNotes.trim(),
                    perKmRate = perKmStr.toDoubleOrNull() ?: 0.0,
                    baseCharges = baseVal,
                    tollCharges = tollVal,
                    driverCharges = driverVal,
                    nightCharges = nightVal,
                    parkingCharges = parkingVal,
                    extraCharges = extraVal,
                    discount = discountVal,
                    totalAmount = totalAmount,
                    advancePayment = advanceVal,
                    remainingAmount = remainingAmount,
                    bookingStatus = existingBooking?.bookingStatus ?: "Confirmed"
                )
                scope.launch {
                    val (drvConf, vehConf) = onCheckConflicts(entity.journeyDate, entity.driverId, entity.vehicleId, existingBooking?.id)
                    if (drvConf != null || vehConf != null) {
                        val msgs = buildList {
                            if (drvConf != null) add("Driver ${entity.driverName} is already assigned to ${drvConf.bookingCode} on ${entity.journeyDate}.")
                            if (vehConf != null) add("Vehicle ${entity.vehicleName} is already assigned to ${vehConf.bookingCode} on ${entity.journeyDate}.")
                        }
                        pendingBookingToSave = entity
                        conflictDialogMsg = msgs.joinToString("\n")
                    } else {
                        onSaveBooking(entity)
                    }
                }
            },
            enabled = customerName.isNotBlank() && customerMobile.isNotBlank() && pickupAddress.isNotBlank() && destinationAddress.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("save_booking_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Save, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(bi(lang, "Save Booking & Update Reports", "बुकिंग सहेजें और रिपोर्ट अपडेट करें"))
        }

        Spacer(Modifier.height(72.dp))
    }

    conflictDialogMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { conflictDialogMsg = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = StatusPending) },
            title = { Text("Schedule Overlap Detected") },
            text = {
                Surface(color = SoftAmberBg, shape = RoundedCornerShape(10.dp)) {
                    Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val b = pendingBookingToSave
                    conflictDialogMsg = null
                    pendingBookingToSave = null
                    if (b != null) onSaveBooking(b)
                }) { Text("Assign Anyway") }
            },
            dismissButton = {
                TextButton(onClick = { conflictDialogMsg = null; pendingBookingToSave = null }) { Text("Change Assignment") }
            }
        )
    }
}
