package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.AppLanguage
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
    onGenerateReport: (String, String, Boolean) -> Unit,
    onShareFile: (File, String, String) -> Unit
) {
    val today = DateTimeUtils.todayDateString()
    var selectedPeriod by remember { mutableStateOf("DAILY") }
    var refDate by remember { mutableStateOf(today) }

    val computedKey = remember(selectedPeriod, refDate) {
        when (selectedPeriod) {
            "DAILY" -> refDate
            "WEEKLY" -> refDate
            "MONTHLY" -> DateTimeUtils.monthYearKey(refDate)
            else -> DateTimeUtils.yearKey(refDate)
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
                            "Generates Excel-compatible .xlsx workbooks with all 27 required columns, INR formatting, live SUM formulas, auto-filters, and status highlights.",
                            "सभी 27 कॉलम, ₹ करेंसी फॉर्मेट, लाइव फॉर्मूला और स्टेटस हाइलाइट के साथ Excel (.xlsx) रिपोर्ट बनाता है।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY").forEach { p ->
                            FilterChip(selected = selectedPeriod == p, onClick = { selectedPeriod = p }, label = { Text(p) })
                        }
                    }
                    DatePickerField(bi(lang, "Reference Journey Date", "यात्रा तिथि चुनें"), refDate, { refDate = it }, Modifier.fillMaxWidth())

                    Button(
                        onClick = { onGenerateReport(selectedPeriod, computedKey, true) },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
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
                            "${rep.periodType} (${rep.periodKey}) • ${rep.bookingCount} bookings",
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
                            TextButton(onClick = { onGenerateReport(rep.periodType, rep.periodKey, true) }) {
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
    notifications: List<NotificationEntity>,
    lang: AppLanguage,
    onRunScanNow: () -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit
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
                            Text("Allow notifications for upcoming journeys & document expiry alerts.", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Allow")
                        }
                    }
                }
            }
        }

        if (notifications.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.NotificationsNone,
                    title = bi(lang, "All Clear!", "कोई लंबित अलर्ट नहीं!"),
                    subtitle = bi(lang, "Automatic reminders appear here for upcoming journeys, pending payments, and expiring driver/vehicle documents.", "आगामी यात्राओं, बकाया भुगतान और दस्तावेज़ समाप्ति के अलर्ट यहाँ दिखेंगे।")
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
