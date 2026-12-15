package com.mgtravels.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mgtravels.desktop.platform.DesktopPreferencesState
import com.mgtravels.desktop.ui.components.*
import com.mgtravels.desktop.ui.theme.*
import com.mgtravels.shared.core.AppLanguage
import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.core.bi
import com.mgtravels.shared.domain.AnalyticsSnapshot
import com.mgtravels.shared.model.BookingRecord
import com.mgtravels.shared.model.DriverRecord
import com.mgtravels.shared.model.NotificationRecord
import com.mgtravels.shared.model.VehicleRecord

@Composable
fun DesktopAuthScreen(
    prefs: DesktopPreferencesState,
    authBusy: Boolean,
    authError: String?,
    lang: AppLanguage,
    onLogin: (String, String) -> Unit,
    onSignUp: (String, String, String, String) -> Unit,
    onForgotPassword: (String) -> Unit,
    onSaveAppwriteConfig: (String, String, String, String) -> Unit,
    onClearError: () -> Unit,
    onToggleLanguage: (String) -> Unit
) {
    var mode by remember { mutableStateOf("LOGIN") } // LOGIN, SIGNUP, FORGOT
    var identifier by remember { mutableStateOf(prefs.email.ifBlank { prefs.username }) }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var showServerDialog by remember { mutableStateOf(false) }
    var endpoint by remember(prefs.appwriteEndpoint) { mutableStateOf(prefs.appwriteEndpoint) }
    var projectId by remember(prefs.appwriteProjectId) { mutableStateOf(prefs.appwriteProjectId) }
    var databaseId by remember(prefs.appwriteDatabaseId) { mutableStateOf(prefs.appwriteDatabaseId) }
    var bucketId by remember(prefs.appwriteBucketId) { mutableStateOf(prefs.appwriteBucketId) }

    Row(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Left Brand Panel (Windows 10/11 desktop showcase)
        Box(
            modifier = Modifier
                .weight(0.45f)
                .fillMaxHeight()
                .background(Brush.verticalGradient(listOf(DeepNavySidebar, DeepNavyCard, RoyalCobalt)))
                .padding(40.dp)
        ) {
            Column(
                modifier = Modifier.align(Alignment.CenterStart),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                MgLogoImage(
                    modifier = Modifier.size(92.dp).clip(RoundedCornerShape(22.dp))
                )
                Text(
                    "MG TRAVELS",
                    style = MaterialTheme.typography.displaySmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    bi(lang, "Maa Gayatri Tour's & Travel — Windows Desktop", "माँ गायत्री टूर्स एंड ट्रैवल — विंडोज़ डेस्कटॉप"),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFDBEAFE)
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(
                        Icons.Default.CloudSync to bi(lang, "Shared Appwrite Cloud Sync across Android & Windows", "Android और Windows के बीच लाइव Appwrite क्लाउड सिंक"),
                        Icons.AutoMirrored.Filled.ReceiptLong to bi(lang, "Instant A4 PDF Receipts & Excel (.xlsx) Backups", "तुरंत A4 PDF रसीदें और Excel (.xlsx) बैकअप"),
                        Icons.Default.DirectionsCar to bi(lang, "Fleet, Driver, Payment & Analytics Management", "वाहन, ड्राइवर, भुगतान और विश्लेषण प्रबंधन")
                    ).forEach { (ic, txt) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(ic, contentDescription = null, tint = Color(0xFF93C5FD), modifier = Modifier.size(20.dp))
                            Text(txt, color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Right Auth Form Panel
        Box(
            modifier = Modifier.weight(0.55f).fillMaxHeight().padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                shape = MgShapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(28.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            when (mode) {
                                "SIGNUP" -> bi(lang, "Create Account", "नया खाता बनाएं")
                                "FORGOT" -> bi(lang, "Reset Password", "पासवर्ड रीसेट")
                                else -> bi(lang, "Sign In to MG TRAVELS", "MG TRAVELS में लॉगिन करें")
                            },
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { onToggleLanguage(if (lang == AppLanguage.EN) "hi" else "en") }) {
                                Text(if (lang == AppLanguage.EN) "हिन्दी" else "EN")
                            }
                            IconButton(onClick = { showServerDialog = true }) {
                                Icon(Icons.Default.CloudQueue, contentDescription = "Configure Appwrite")
                            }
                        }
                    }

                    Surface(
                        color = if (prefs.appwriteProjectId.isNotBlank()) SoftBlueBg else SoftAmberBg,
                        shape = MgShapes.small,
                        modifier = Modifier.fillMaxWidth().clickable { showServerDialog = true }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                if (prefs.appwriteProjectId.isNotBlank()) Icons.Default.Verified else Icons.Default.Settings,
                                contentDescription = null,
                                tint = if (prefs.appwriteProjectId.isNotBlank()) RoyalCobalt else StatusPending,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                if (prefs.appwriteProjectId.isNotBlank()) {
                                    "Appwrite Project: ${prefs.appwriteProjectId} (Click to edit)"
                                } else {
                                    "Click here to set Appwrite Project ID for Android + Windows Sync"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF0F172A)
                            )
                        }
                    }

                    if (!authError.isNullOrBlank()) {
                        Surface(color = SoftRoseBg, shape = MgShapes.small, modifier = Modifier.fillMaxWidth()) {
                            Text(authError, color = StatusCancelled, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                        }
                    }

                    when (mode) {
                        "LOGIN" -> {
                            OutlinedTextField(
                                value = identifier,
                                onValueChange = { identifier = it; onClearError() },
                                label = { Text(bi(lang, "Email or Username", "ईमेल या यूज़रनेम")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it; onClearError() },
                                label = { Text(bi(lang, "Password", "पासवर्ड")) },
                                singleLine = true,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Toggle password")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onLogin(identifier.trim(), password) },
                                enabled = !authBusy && identifier.isNotBlank() && password.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                if (authBusy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                else Text(bi(lang, "Sign In", "लॉगिन करें"))
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = { mode = "SIGNUP"; onClearError() }) {
                                    Text(bi(lang, "Create Account", "नया खाता"))
                                }
                                TextButton(onClick = { mode = "FORGOT"; onClearError() }) {
                                    Text(bi(lang, "Forgot Password?", "पासवर्ड भूल गए?"))
                                }
                            }
                        }

                        "SIGNUP" -> {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text(bi(lang, "Full Name / Business Owner", "पूरा नाम")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = { Text(bi(lang, "Username", "यूज़रनेम")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text(bi(lang, "Email Address", "ईमेल पता")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text(bi(lang, "Password (min 8 chars for Appwrite)", "पासवर्ड")) },
                                singleLine = true,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Toggle password")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onSignUp(username.trim(), email.trim(), password, displayName.trim()) },
                                enabled = !authBusy && email.isNotBlank() && password.length >= 6,
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                if (authBusy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                else Text(bi(lang, "Register & Sign In", "खाता बनाएं"))
                            }
                            TextButton(onClick = { mode = "LOGIN"; onClearError() }) {
                                Text(bi(lang, "Back to Sign In", "वापस लॉगिन पर जाएं"))
                            }
                        }

                        "FORGOT" -> {
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text(bi(lang, "Registered Appwrite Email", "पंजीकृत ईमेल")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onForgotPassword(email.trim()) },
                                enabled = !authBusy && email.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text(bi(lang, "Send Recovery Email", "रिकवरी लिंक भेजें"))
                            }
                            TextButton(onClick = { mode = "LOGIN"; onClearError() }) {
                                Text(bi(lang, "Back to Sign In", "वापस लॉगिन पर जाएं"))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("Appwrite Cloud Backend Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.width(420.dp)) {
                    OutlinedTextField(endpoint, { endpoint = it }, label = { Text("Appwrite Endpoint") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(projectId, { projectId = it }, label = { Text("Appwrite Project ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(databaseId, { databaseId = it }, label = { Text("Database ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(bucketId, { bucketId = it }, label = { Text("Excel Backup Bucket ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveAppwriteConfig(endpoint, projectId, databaseId, bucketId)
                    showServerDialog = false
                }) { Text("Save Configuration") }
            },
            dismissButton = {
                TextButton(onClick = { showServerDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun DesktopDashboardScreen(
    prefs: DesktopPreferencesState,
    snapshot: AnalyticsSnapshot,
    bookings: List<BookingRecord>,
    drivers: List<DriverRecord>,
    vehicles: List<VehicleRecord>,
    notifications: List<NotificationRecord>,
    lang: AppLanguage,
    onNavigate: (String) -> Unit,
    onSyncNow: () -> Unit,
    onBackupNow: () -> Unit
) {
    val upcoming = remember(bookings) {
        bookings.filter { !it.isDeleted && (it.bookingStatus == "Confirmed" || it.bookingStatus == "Ongoing") }
            .sortedBy { DateTimeUtils.parseDateOrNull(it.journeyDate)?.time ?: Long.MAX_VALUE }
            .take(6)
    }
    val recentNotifs = remember(notifications) { notifications.take(5) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(bi(lang, "Operations Overview", "व्यापार अवलोकन"), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "${prefs.displayName.ifBlank { prefs.username }} • ${bi(lang, "Last Sync:", "अंतिम सिंक:")} ${DateTimeUtils.formatDateTime12(prefs.lastSyncTimeMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onSyncNow) {
                        Icon(Icons.Default.CloudSync, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(bi(lang, "Sync Cloud", "सिंक करें"))
                    }
                    OutlinedButton(onClick = onBackupNow) {
                        Icon(Icons.Default.Backup, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(bi(lang, "Backup Now", "बैकअप लें"))
                    }
                    Button(onClick = { onNavigate("add_booking") }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(bi(lang, "New Booking", "नई बुकिंग"))
                    }
                }
            }
        }

        item {
            DualBackupStatusRow(prefs = prefs, lang = lang, onOpenBackups = { onNavigate("backup_center") })
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiCard(
                    title = bi(lang, "Total Bookings", "कुल बुकिंग"),
                    value = "${snapshot.totalBookings}",
                    subtitle = "${snapshot.todaysBookings} today • ${snapshot.upcomingBookings} upcoming",
                    accent = RoyalCobalt,
                    icon = Icons.Default.DirectionsCar,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = bi(lang, "Booking Revenue", "कुल बुकिंग आय"),
                    value = DateTimeUtils.formatInr(snapshot.totalBookingRevenue),
                    subtitle = "Month: ${DateTimeUtils.formatInr(snapshot.monthlyRevenue)}",
                    accent = StatusConfirmed,
                    icon = Icons.Default.CurrencyRupee,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = bi(lang, "Pending Balances", "बकाया भुगतान"),
                    value = DateTimeUtils.formatInr(snapshot.pendingPayments),
                    subtitle = "Collected: ${DateTimeUtils.formatInr(snapshot.totalAdvanceCollected)}",
                    accent = StatusPending,
                    icon = Icons.Default.AccountBalanceWallet,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = bi(lang, "Fleet & Drivers", "वाहन और ड्राइवर"),
                    value = "${vehicles.size} / ${drivers.size}",
                    subtitle = "${vehicles.count { it.availabilityStatus == "Available" }} vehicles available",
                    accent = OceanTeal,
                    icon = Icons.Default.LocalTaxi,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Card(
                    modifier = Modifier.weight(1.3f),
                    shape = MgShapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(bi(lang, "Upcoming & Ongoing Journeys", "आगामी यात्राएं"), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { onNavigate("bookings") }) { Text(bi(lang, "View All", "सभी देखें")) }
                        }
                        if (upcoming.isEmpty()) {
                            Text(bi(lang, "No upcoming bookings yet. Click 'New Booking' to create one.", "कोई आगामी बुकिंग नहीं है।"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            upcoming.forEach { b ->
                                Surface(
                                    onClick = { onNavigate("bookings") },
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    shape = MgShapes.small
                                ) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${b.bookingCode} • ${b.customerName}", fontWeight = FontWeight.SemiBold)
                                            Text("${b.journeyDate} ${b.pickupTime} • ${b.pickupAddress} → ${b.destinationAddress}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(DateTimeUtils.formatInr(b.totalAmount), fontWeight = FontWeight.Bold)
                                            StatusBadge(b.bookingStatus, statusColorFor(b.bookingStatus))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.weight(0.9f),
                    shape = MgShapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(bi(lang, "Reminders & Alerts", "अलर्ट और सूचनाएं"), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { onNavigate("notifications") }) { Text(bi(lang, "Open", "खोलें")) }
                        }
                        if (recentNotifs.isEmpty()) {
                            Text(bi(lang, "All clear — no pending alerts.", "कोई लंबित अलर्ट नहीं है।"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            recentNotifs.forEach { n ->
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape = MgShapes.small) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text(n.title, style = MaterialTheme.typography.labelLarge)
                                        Text(n.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
