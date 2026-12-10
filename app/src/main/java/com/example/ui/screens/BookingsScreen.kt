package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.BookingEntity
import com.example.data.local.BookingPaymentEntity
import com.example.data.local.BookingStatusHistoryEntity
import com.example.domain.WhatsAppHelper
import com.example.ui.components.DatePickerField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.*

@Composable
fun BookingsScreen(
    bookings: List<BookingEntity>,
    payments: List<BookingPaymentEntity>,
    statusHistory: List<BookingStatusHistoryEntity>,
    lang: AppLanguage,
    isWideScreen: Boolean,
    onAddBooking: () -> Unit,
    onEditBooking: (BookingEntity) -> Unit,
    onUpdateStatus: (String, String, String) -> Unit,
    onDeleteBooking: (String) -> Unit,
    onAddPayment: (String, Double, String, String, String) -> Unit,
    onGenerateReceipt: (BookingEntity) -> Unit,
    onSendWhatsAppCustomer: (BookingEntity, String) -> Unit,
    onSendWhatsAppDriver: (BookingEntity) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var dateFilter by remember { mutableStateOf("ALL") } // ALL, TODAY, TOMORROW, WEEK, MONTH, RANGE
    var statusFilter by remember { mutableStateOf("ALL") } // ALL, Confirmed, Ongoing, Completed, Cancelled, Pending, Partially Paid, Fully Received
    var customStartDate by remember { mutableStateOf(DateTimeUtils.todayDateString()) }
    var customEndDate by remember { mutableStateOf(DateTimeUtils.todayDateString()) }
    var selectedBooking by remember { mutableStateOf<BookingEntity?>(null) }

    val today = DateTimeUtils.todayDateString()
    val tomorrow = DateTimeUtils.tomorrowDateString()
    val thisMonth = DateTimeUtils.monthYearKey(today)
    val (weekStart, weekEnd) = DateTimeUtils.weekRangeBounds(today)

    val filtered = remember(bookings, searchQuery, dateFilter, statusFilter, customStartDate, customEndDate) {
        bookings.filter { b ->
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isBlank() || listOf(
                b.bookingCode, b.customerName, b.customerMobile, b.driverName,
                b.vehicleNumber, b.vehicleName, b.journeyDate, b.destinationAddress, b.pickupAddress
            ).any { it.lowercase().contains(q) }

            val matchesDate = when (dateFilter) {
                "TODAY" -> b.journeyDate == today
                "TOMORROW" -> b.journeyDate == tomorrow
                "WEEK" -> DateTimeUtils.parseDateOrNull(b.journeyDate)?.let { !it.before(weekStart) && !it.after(weekEnd) } ?: false
                "MONTH" -> DateTimeUtils.monthYearKey(b.journeyDate) == thisMonth
                "RANGE" -> {
                    val d = DateTimeUtils.parseDateOrNull(b.journeyDate)
                    val s = DateTimeUtils.parseDateOrNull(customStartDate)
                    val e = DateTimeUtils.parseDateOrNull(customEndDate)
                    d != null && s != null && e != null && !d.before(s) && !d.after(e)
                }
                else -> true
            }

            val matchesStatus = when (statusFilter) {
                "Confirmed", "Ongoing", "Completed", "Cancelled" -> b.bookingStatus == statusFilter
                "Pending", "Partially Paid", "Fully Received" -> b.paymentStatus == statusFilter
                else -> true
            }

            matchesQuery && matchesDate && matchesStatus
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(bi(lang, "Search ID, customer, mobile, driver, vehicle, location...", "ID, ग्राहक, मोबाइल, ड्राइवर, वाहन खोजें...")) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("bookings_search_input")
        )

        Spacer(Modifier.height(10.dp))

        // Date Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "ALL" to bi(lang, "All Dates", "सभी तिथियां"),
                "TODAY" to bi(lang, "Today", "आज"),
                "TOMORROW" to bi(lang, "Tomorrow", "कल"),
                "WEEK" to bi(lang, "This Week", "इस सप्ताह"),
                "MONTH" to bi(lang, "This Month", "इस माह"),
                "RANGE" to bi(lang, "Custom Range", "कस्टम अवधि")
            ).forEach { (key, lbl) ->
                FilterChip(selected = dateFilter == key, onClick = { dateFilter = key }, label = { Text(lbl) })
            }
        }

        if (dateFilter == "RANGE") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DatePickerField("From", customStartDate, { customStartDate = it }, Modifier.weight(1f))
                DatePickerField("To", customEndDate, { customEndDate = it }, Modifier.weight(1f))
            }
        }

        // Status & Payment Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("ALL", "Confirmed", "Ongoing", "Completed", "Cancelled", "Pending", "Partially Paid", "Fully Received").forEach { st ->
                FilterChip(
                    selected = statusFilter == st,
                    onClick = { statusFilter = st },
                    label = { Text(if (st == "ALL") bi(lang, "All Statuses", "सभी स्थिति") else st) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Default.DirectionsCar,
                title = bi(lang, "No Matching Bookings", "कोई बुकिंग नहीं मिली"),
                subtitle = bi(lang, "Try clearing filters or create a new booking.", "फ़िल्टर साफ़ करें या नई बुकिंग जोड़ें।"),
                actionLabel = bi(lang, "Add Booking", "नई बुकिंग"),
                onAction = onAddBooking
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 84.dp)
            ) {
                if (isWideScreen) {
                    // Wide Table Header for Tablets / Desktops
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("ID", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.8f))
                                Text("Customer", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1.4f))
                                Text("Route", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(2f))
                                Text("Journey", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1.2f))
                                Text("Vehicle / Driver", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1.5f))
                                Text("Amount", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Text("Status", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1.1f))
                            }
                        }
                    }
                }
                items(filtered, key = { it.id }) { booking ->
                    if (isWideScreen) {
                        ElevatedCard(onClick = { selectedBooking = booking }, shape = RoundedCornerShape(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(booking.bookingCode, style = MaterialTheme.typography.titleSmall, color = RoyalCobalt, modifier = Modifier.weight(0.8f))
                                Column(Modifier.weight(1.4f)) {
                                    Text(booking.customerName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(booking.customerMobile, style = MaterialTheme.typography.bodySmall)
                                }
                                Text("${booking.pickupAddress} → ${booking.destinationAddress}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(2f))
                                Column(Modifier.weight(1.2f)) {
                                    Text(booking.journeyDate, style = MaterialTheme.typography.bodySmall)
                                    Text(booking.pickupTime, style = MaterialTheme.typography.labelSmall)
                                }
                                Column(Modifier.weight(1.5f)) {
                                    Text(booking.vehicleName.ifBlank { "-" }, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                    Text(booking.driverName.ifBlank { "-" }, style = MaterialTheme.typography.labelSmall)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(DateTimeUtils.formatInr(booking.totalAmount), fontWeight = FontWeight.Bold)
                                    Text("Bal: ${DateTimeUtils.formatInr(booking.remainingAmount)}", style = MaterialTheme.typography.labelSmall, color = if (booking.remainingAmount > 0) StatusCancelled else WhatsAppGreen)
                                }
                                Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    StatusPill(booking.bookingStatus)
                                    StatusPill(booking.paymentStatus)
                                }
                            }
                        }
                    } else {
                        ElevatedCard(
                            onClick = { selectedBooking = booking },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().testTag("booking_card_${booking.bookingCode}")
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(booking.bookingCode, style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                                        StatusPill(booking.bookingStatus)
                                    }
                                    Text(DateTimeUtils.formatInr(booking.totalAmount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                                Text("${booking.customerName} • ${booking.customerMobile}", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${booking.pickupAddress} → ${booking.destinationAddress}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${booking.journeyDate} • ${booking.pickupTime}", style = MaterialTheme.typography.labelSmall)
                                    StatusPill(booking.paymentStatus)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedBooking?.let { current ->
        val fresh = bookings.firstOrNull { it.id == current.id } ?: current
        BookingDetailDialog(
            booking = fresh,
            payments = payments.filter { it.bookingId == fresh.id },
            history = statusHistory.filter { it.bookingId == fresh.id },
            lang = lang,
            onDismiss = { selectedBooking = null },
            onEdit = {
                selectedBooking = null
                onEditBooking(fresh)
            },
            onUpdateStatus = { st -> onUpdateStatus(fresh.id, st, "Updated from Booking Detail") },
            onDelete = {
                selectedBooking = null
                onDeleteBooking(fresh.id)
            },
            onAddPayment = { amt, type, method, note -> onAddPayment(fresh.id, amt, type, method, note) },
            onGenerateReceipt = { onGenerateReceipt(fresh) },
            onWhatsAppCustomer = { type -> onSendWhatsAppCustomer(fresh, type) },
            onWhatsAppDriver = { onSendWhatsAppDriver(fresh) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingDetailDialog(
    booking: BookingEntity,
    payments: List<BookingPaymentEntity>,
    history: List<BookingStatusHistoryEntity>,
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onUpdateStatus: (String) -> Unit,
    onDelete: () -> Unit,
    onAddPayment: (Double, String, String, String) -> Unit,
    onGenerateReceipt: () -> Unit,
    onWhatsAppCustomer: (String) -> Unit,
    onWhatsAppDriver: () -> Unit
) {
    val context = LocalContext.current
    var showPayModal by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(booking.bookingCode, style = MaterialTheme.typography.headlineSmall, color = RoyalCobalt)
                    Text("${booking.journeyDate} • ${booking.pickupTime}", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit Booking") }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Booking", tint = StatusCancelled)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(booking.bookingStatus)
                StatusPill(booking.paymentStatus)
                StatusPill(booking.tripType)
            }

            // Customer & Driver Details Card (matching mockup)
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(bi(lang, "Customer", "ग्राहक"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(booking.customerName, fontWeight = FontWeight.Bold)
                            Text(booking.customerMobile, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { WhatsAppHelper.openDialer(context, booking.customerMobile) }) {
                            Icon(Icons.Default.Call, contentDescription = "Call Customer", tint = RoyalCobalt)
                        }
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(bi(lang, "Driver & Vehicle", "ड्राइवर और वाहन"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${booking.driverName.ifBlank { "Unassigned" }} (${booking.driverPhone.ifBlank { "-" }})", fontWeight = FontWeight.Medium)
                            Text("${booking.vehicleName.ifBlank { "Unassigned" }} • ${booking.vehicleNumber}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (booking.driverPhone.isNotBlank()) {
                            IconButton(onClick = { WhatsAppHelper.openDialer(context, booking.driverPhone) }) {
                                Icon(Icons.Default.Call, contentDescription = "Call Driver", tint = RoyalCobalt)
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("📍 ${bi(lang, "Pickup", "पिकअप")}: ${booking.pickupAddress}", style = MaterialTheme.typography.bodySmall)
                    Text("🏁 ${bi(lang, "Destination", "गंतव्य")}: ${booking.destinationAddress}", style = MaterialTheme.typography.bodySmall)
                    Text("📏 ${booking.totalKilometres} KM • ${DateTimeUtils.formatInr(booking.perKmRate)}/km", style = MaterialTheme.typography.labelSmall)
                }
            }

            // Financials Card
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(bi(lang, "Total Amount", "कुल राशि"))
                        Text(DateTimeUtils.formatInrExact(booking.totalAmount), fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(bi(lang, "Paid / Advance", "जमा राशि"))
                        Text(DateTimeUtils.formatInrExact(booking.advancePayment), color = WhatsAppGreen, fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(bi(lang, "Remaining Balance", "शेष राशि"), fontWeight = FontWeight.Bold)
                        Text(
                            DateTimeUtils.formatInrExact(booking.remainingAmount),
                            color = if (booking.remainingAmount > 0) StatusCancelled else WhatsAppGreen,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showPayModal = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(bi(lang, "Add Payment", "भुगतान जोड़ें"))
                        }
                        Button(onClick = onGenerateReceipt, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(bi(lang, "PDF Receipt", "PDF रसीद"))
                        }
                    }
                }
            }

            // WhatsApp Integration Buttons (matching mockup's twin green WhatsApp buttons!)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onWhatsAppDriver,
                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen, contentColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(bi(lang, "Send to Driver", "ड्राइवर को भेजें"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { onWhatsAppCustomer("BOOKING_CONFIRMATION") },
                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen, contentColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(bi(lang, "Send to Customer", "ग्राहक को भेजें"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (booking.remainingAmount > 0) {
                OutlinedButton(
                    onClick = { onWhatsAppCustomer("PAYMENT_REMINDER") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(bi(lang, "Send Payment Reminder via WhatsApp", "WhatsApp भुगतान अनुस्मारक भेजें"))
                }
            }

            // Booking Status Quick Transitions
            Text(bi(lang, "Update Booking Status", "बुकिंग स्थिति बदलें"), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Confirmed", "Ongoing", "Completed", "Cancelled").forEach { st ->
                    FilterChip(
                        selected = booking.bookingStatus == st,
                        onClick = { onUpdateStatus(st) },
                        label = { Text(st) }
                    )
                }
            }

            // Payment History & Status Timeline
            if (payments.isNotEmpty()) {
                Text(bi(lang, "Payment History", "भुगतान इतिहास"), style = MaterialTheme.typography.titleSmall)
                payments.forEach { p ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${p.paymentDate} • ${p.paymentMethod} (${p.paymentType})", style = MaterialTheme.typography.bodySmall)
                        Text(DateTimeUtils.formatInr(p.amount), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (history.isNotEmpty()) {
                Text(bi(lang, "Status Timeline", "स्थिति इतिहास"), style = MaterialTheme.typography.titleSmall)
                history.take(5).forEach { h ->
                    Text(
                        "• ${h.oldStatus} → ${h.newStatus} (${DateTimeUtils.formatDateTime12(h.changedAt)}) ${h.note}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPayModal) {
        RecordPaymentDialog(
            maxRemaining = booking.remainingAmount,
            onDismiss = { showPayModal = false },
            onSave = { amt, type, method, note ->
                onAddPayment(amt, type, method, note)
                showPayModal = false
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete ${booking.bookingCode}?") },
            text = { Text("This will remove the booking and recalculate reports.") },
            confirmButton = {
                Button(
                    onClick = { showDeleteConfirm = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCancelled)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun RecordPaymentDialog(
    maxRemaining: Double,
    onDismiss: () -> Unit,
    onSave: (Double, String, String, String) -> Unit
) {
    var amountStr by remember { mutableStateOf(if (maxRemaining > 0) maxRemaining.toInt().toString() else "") }
    var paymentType by remember { mutableStateOf(if (maxRemaining > 0) "Full" else "Partial") }
    var method by remember { mutableStateOf("UPI") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Payment (₹)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Amount (INR ₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Advance", "Partial", "Full").forEach { t ->
                        FilterChip(selected = paymentType == t, onClick = { paymentType = t }, label = { Text(t) })
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("UPI", "Cash", "Bank Transfer", "Card").forEach { m ->
                        FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m) })
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountStr.toDoubleOrNull() ?: 0.0
                    if (amt > 0) onSave(amt, paymentType, method, notes)
                },
                enabled = (amountStr.toDoubleOrNull() ?: 0.0) > 0.0
            ) { Text("Save Payment") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
