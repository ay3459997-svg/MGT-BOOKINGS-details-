package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.AppLanguage
import com.example.core.AppPreferencesState
import com.example.core.DateTimeUtils
import com.example.core.bi
import com.example.data.local.NotificationEntity
import com.example.data.local.ReportHistoryEntity
import com.example.ui.components.DatePickerField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.*
import java.io.File

@Composable
fun ExcelReportsScreen(
    reports: List<ReportHistoryEntity>,
    lang: AppLanguage,
    onGenerateReport: (String, String, String, String, Boolean, Boolean) -> Unit,
    onShareFile: (File, String, String) -> Unit
) {
    val today = DateTimeUtils.todayDateString()
    var selectedPeriod by remember { mutableStateOf("DAILY") }
    var refDate by remember { mutableStateOf(today) }
    var customStart by remember { mutableStateOf(today) }
    var customEnd by remember { mutableStateOf(today) }
    var saveToPhone by remember { mutableStateOf(true) }
    var uploadToAppwrite by remember { mutableStateOf(true) }

    val periodTypes = listOf(
        "DAILY" to bi(lang, "Daily", "दैनिक"),
        "WEEKLY" to bi(lang, "Weekly", "साप्ताहिक"),
        "MONTHLY" to bi(lang, "Monthly", "मासिक"),
        "YEARLY" to bi(lang, "Yearly", "वार्षिक"),
        "CUSTOM_RANGE" to bi(lang, "Custom Range", "कस्टम अवधि"),
        "INCOME" to bi(lang, "Income Report", "आय रिपोर्ट"),
        "PENDING_PAYMENT" to bi(lang, "Pending Payments", "बकाया रिपोर्ट")
    )

    val computedKey = remember(selectedPeriod, refDate, customStart, customEnd) {
        when (selectedPeriod) {
            "DAILY", "WEEKLY" -> refDate
            "MONTHLY" -> DateTimeUtils.monthYearKey(refDate)
            "YEARLY" -> DateTimeUtils.yearKey(refDate)
            "CUSTOM_RANGE" -> "${customStart}_to_${customEnd}"
            "INCOME", "PENDING_PAYMENT" -> DateTimeUtils.monthYearKey(refDate)
            else -> refDate
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(bi(lang, "Excel (.xlsx) Report Generator", "Excel (.xlsx) रिपोर्ट जनरेटर"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        bi(
                            lang,
                            "Generates .xlsx workbooks with customer phone, vehicle, route, journey date/time, revenue, advance, remaining balance & status. Saves to Phone Documents and Appwrite Storage.",
                            "ग्राहक फ़ोन, वाहन, रूट, यात्रा दिनांक/समय, आय, अग्रिम, बकाया और स्थिति के साथ Excel (.xlsx) रिपोर्ट बनाता है।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        periodTypes.forEach { (key, label) ->
                            FilterChip(
                                selected = selectedPeriod == key,
                                onClick = { selectedPeriod = key },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (selectedPeriod == "CUSTOM_RANGE") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DatePickerField(bi(lang, "From Date", "प्रारंभ तिथि"), customStart, { customStart = it }, Modifier.weight(1f))
                            DatePickerField(bi(lang, "To Date", "अंतिम तिथि"), customEnd, { customEnd = it }, Modifier.weight(1f))
                        }
                    } else if (selectedPeriod != "INCOME" && selectedPeriod != "PENDING_PAYMENT") {
                        DatePickerField(bi(lang, "Reference Journey Date", "यात्रा तिथि चुनें"), refDate, { refDate = it }, Modifier.fillMaxWidth())
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Save to Phone (Documents/MG TRAVELS/Backups/)", "फ़ोन स्टोरेज में सहेजें"), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = saveToPhone, onCheckedChange = { saveToPhone = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Upload to Appwrite Cloud Storage", "Appwrite क्लाउड पर अपलोड करें"), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = uploadToAppwrite, onCheckedChange = { uploadToAppwrite = it })
                    }

                    Button(
                        onClick = {
                            onGenerateReport(
                                selectedPeriod,
                                computedKey,
                                if (selectedPeriod == "CUSTOM_RANGE") customStart else "",
                                if (selectedPeriod == "CUSTOM_RANGE") customEnd else "",
                                saveToPhone,
                                uploadToAppwrite
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("generate_excel_report_button")
                    ) {
                        Icon(Icons.Default.TableChart, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Generate $selectedPeriod Excel ($computedKey)")
                    }
                }
            }
        }

        item {
            Text(bi(lang, "Generated Reports History", "तैयार की गई रिपोर्ट्स"), style = MaterialTheme.typography.titleMedium)
        }

        if (reports.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.TableChart,
                    title = bi(lang, "No Excel Reports Yet", "अभी कोई Excel रिपोर्ट नहीं"),
                    subtitle = bi(lang, "Tap Generate above or save any booking to auto-create daily/monthly/yearly reports.", "रिपोर्ट बनाने के लिए ऊपर क्लिक करें या बुकिंग सहेजें।")
                )
            }
        } else {
            items(reports, key = { it.id }) { rep ->
                val f = File(rep.localFilePath)
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(rep.fileName, fontWeight = FontWeight.Bold, color = RoyalCobalt, modifier = Modifier.weight(1f))
                            StatusPill(rep.uploadStatus)
                        }
                        Text(
                            "${rep.periodType} (${rep.periodKey}) • ${rep.bookingCount} bookings • ${rep.storageLocation}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Rev: ${DateTimeUtils.formatInr(rep.totalRevenue)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text("Rec: ${DateTimeUtils.formatInr(rep.totalReceived)}", style = MaterialTheme.typography.bodySmall, color = WhatsAppGreen)
                            Text("Pend: ${DateTimeUtils.formatInr(rep.totalPending)}", style = MaterialTheme.typography.bodySmall, color = StatusCancelled)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onShareFile(
                                        f,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "Share ${rep.fileName}"
                                    )
                                },
                                enabled = f.exists()
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share / Export")
                            }
                            TextButton(
                                onClick = {
                                    onGenerateReport(rep.periodType, rep.periodKey, "", "", true, true)
                                }
                            ) {
                                Text("Regenerate & Upload")
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
fun NotificationsScreen(
    prefs: AppPreferencesState,
    notifications: List<NotificationEntity>,
    lang: AppLanguage,
    onRunScanNow: () -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onUpdateReminderSettings: (Boolean, Int, Int) -> Unit
) {
    val context = LocalContext.current
    var hasNotifPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPermission = granted
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(bi(lang, "Reminders & Alerts", "अनुस्मारक और अलर्ट"), style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onRunScanNow) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(bi(lang, "Scan Now", "जांचें"))
                    }
                    TextButton(onClick = onMarkAllRead) { Text(bi(lang, "Mark Read", "सभी पढ़ें")) }
                }
            }
        }

        if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.NotificationsOff, contentDescription = null, tint = StatusPending)
                        Column(Modifier.weight(1f)) {
                            Text("Enable Android System Notifications", fontWeight = FontWeight.SemiBold)
                            Text("Allow notifications for upcoming pickup time, payment due & document expiry alerts.", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Allow")
                        }
                    }
                }
            }
        }

        // Configurable Reminder Timing Card (100% deterministic local rules, zero AI)
        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bi(lang, "Reminder Timing Configuration", "रिमाइंडर समय सेटिंग्स"), style = MaterialTheme.typography.titleSmall, color = RoyalCobalt)
                    Text(bi(lang, "Booking Date & Pickup Time Lead Window", "यात्रा समय से पहले सूचना अवधि"), style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 6, 12, 24, 48).forEach { hrs ->
                            FilterChip(
                                selected = prefs.reminderHoursBefore == hrs,
                                onClick = { onUpdateReminderSettings(prefs.dailySummaryNotifications, hrs, prefs.expiryReminderDays) },
                                label = { Text("${hrs}h before") }
                            )
                        }
                    }
                    Text(bi(lang, "Licence / Vehicle Expiry Alert Window", "दस्तावेज़ समाप्ति चेतावनी अवधि"), style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(7, 15, 30).forEach { days ->
                            FilterChip(
                                selected = prefs.expiryReminderDays == days,
                                onClick = { onUpdateReminderSettings(prefs.dailySummaryNotifications, prefs.reminderHoursBefore, days) },
                                label = { Text("$days days") }
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bi(lang, "Daily Business Summary Notification", "दैनिक सारांश अलर्ट"), style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = prefs.dailySummaryNotifications,
                            onCheckedChange = { onUpdateReminderSettings(it, prefs.reminderHoursBefore, prefs.expiryReminderDays) }
                        )
                    }
                }
            }
        }

        if (notifications.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.NotificationsNone,
                    title = bi(lang, "All Clear!", "कोई लंबित अलर्ट नहीं!"),
                    subtitle = bi(lang, "Automatic reminders appear here for upcoming bookings (date & pickup time), payment dues, and expiring driver/vehicle documents.", "आगामी यात्रा, बकाया भुगतान और दस्तावेज़ समाप्ति के अलर्ट यहाँ दिखेंगे।")
                )
            }
        } else {
            items(notifications, key = { it.id }) { n ->
                ElevatedCard(
                    onClick = { onMarkRead(n.id) },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (n.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(n.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusPill(n.category)
                        }
                        Text(n.message, style = MaterialTheme.typography.bodySmall)
                        Text(DateTimeUtils.formatDateTime12(n.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}
