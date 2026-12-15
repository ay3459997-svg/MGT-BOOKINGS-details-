package com.mgtravels.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mgtravels.desktop.platform.DesktopPlatformServices
import com.mgtravels.desktop.ui.components.*
import com.mgtravels.desktop.ui.screens.*
import com.mgtravels.desktop.ui.theme.*
import com.mgtravels.desktop.ui.viewmodel.DesktopUiEvent
import com.mgtravels.desktop.ui.viewmodel.DesktopViewModel
import com.mgtravels.shared.core.AppLanguage
import com.mgtravels.shared.core.bi
import com.mgtravels.shared.model.BookingRecord
import java.io.File

object DesktopRoutes {
    const val DASHBOARD = "dashboard"
    const val BOOKINGS = "bookings"
    const val ADD_BOOKING = "add_booking"
    const val DRIVERS = "drivers"
    const val VEHICLES = "vehicles"
    const val PAYMENTS = "payments"
    const val ANALYTICS = "analytics"
    const val EXCEL_REPORTS = "excel_reports"
    const val NOTIFICATIONS = "notifications"
    const val MAPS = "maps"
    const val BACKUP_CENTER = "backup_center"
    const val SYNC_STATUS = "sync_status"
    const val SETTINGS = "settings"
}

private data class NavEntry(
    val route: String,
    val labelEn: String,
    val labelHi: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

@Composable
fun DesktopAppRoot(
    vm: DesktopViewModel,
    currentRoute: String,
    onNavigateRoute: (String) -> Unit
) {
    val prefs by vm.prefsState.collectAsState()
    val bookings by vm.bookings.collectAsState()
    val drivers by vm.drivers.collectAsState()
    val vehicles by vm.vehicles.collectAsState()
    val payments by vm.payments.collectAsState()
    val notifications by vm.notifications.collectAsState()
    val backupHistory by vm.backupHistory.collectAsState()
    val reportHistory by vm.reportHistory.collectAsState()
    val syncHistory by vm.syncHistory.collectAsState()
    val pendingOps by vm.pendingOps.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val syncState by vm.syncState.collectAsState()
    val conflicts by vm.conflicts.collectAsState()
    val backupBusy by vm.backupBusy.collectAsState()
    val authBusy by vm.authBusy.collectAsState()
    val authError by vm.authError.collectAsState()
    val localBackups by vm.localBackups.collectAsState()
    val cloudBackups by vm.cloudBackups.collectAsState()
    val cloudLoading by vm.cloudBackupsLoading.collectAsState()
    val cloudError by vm.cloudBackupsError.collectAsState()
    val restorePreview by vm.restorePreview.collectAsState()
    val analyticsPreset by vm.analyticsPreset.collectAsState()
    val analyticsStatus by vm.analyticsStatus.collectAsState()
    val analyticsSnapshot by vm.analyticsSnapshot.collectAsState()

    val lang = remember(prefs.languageCode) {
        if (prefs.languageCode == "hi") AppLanguage.HI else AppLanguage.EN
    }

    var sidebarCollapsed by remember { mutableStateOf(false) }
    var editingBooking by remember { mutableStateOf<BookingRecord?>(null) }
    var pdfPreviewState by remember { mutableStateOf<Pair<File, String>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(vm) {
        vm.uiEvents.collect { evt ->
            when (evt) {
                is DesktopUiEvent.ShowMessage -> snackbarHostState.showSnackbar(evt.text)
                is DesktopUiEvent.OpenPdfPreview -> pdfPreviewState = evt.file to evt.bookingCode
            }
        }
    }

    CompositionLocalProvider(LocalDesktopLanguage provides lang) {
        if (!prefs.isLoggedIn || prefs.accountId.isBlank()) {
            DesktopAuthScreen(
                prefs = prefs,
                authBusy = authBusy,
                authError = authError,
                lang = lang,
                onLogin = vm::login,
                onSignUp = vm::signUp,
                onForgotPassword = vm::requestPasswordReset,
                onSaveAppwriteConfig = vm::saveAppwriteConfig,
                onClearError = vm::clearAuthError,
                onToggleLanguage = vm::setLanguage
            )
            return@CompositionLocalProvider
        }

        val unreadNotifs = remember(notifications) { notifications.count { !it.isRead } }
        val navItems = remember(unreadNotifs, pendingOps.size) {
            listOf(
                NavEntry(DesktopRoutes.DASHBOARD, "Dashboard", "डैशबोर्ड", Icons.Default.Dashboard),
                NavEntry(DesktopRoutes.BOOKINGS, "Bookings", "बुकिंग्स", Icons.Default.DirectionsCar),
                NavEntry(DesktopRoutes.ADD_BOOKING, "New Booking", "नई बुकिंग", Icons.Default.AddCircleOutline),
                NavEntry(DesktopRoutes.DRIVERS, "Drivers", "ड्राइवर", Icons.Default.Badge),
                NavEntry(DesktopRoutes.VEHICLES, "Vehicles", "वाहन", Icons.Default.LocalTaxi),
                NavEntry(DesktopRoutes.PAYMENTS, "Payments", "भुगतान", Icons.Default.AccountBalanceWallet),
                NavEntry(DesktopRoutes.ANALYTICS, "Analytics", "विश्लेषण", Icons.Default.BarChart),
                NavEntry(DesktopRoutes.EXCEL_REPORTS, "Excel Reports", "Excel रिपोर्ट", Icons.Default.TableChart),
                NavEntry(DesktopRoutes.NOTIFICATIONS, "Reminders", "रिमाइंडर", Icons.Default.Notifications, unreadNotifs),
                NavEntry(DesktopRoutes.MAPS, "Maps & Route", "मैप और रूट", Icons.Default.Map),
                NavEntry(DesktopRoutes.BACKUP_CENTER, "Backups", "बैकअप", Icons.Default.Backup),
                NavEntry(DesktopRoutes.SYNC_STATUS, "Cloud Sync", "क्लाउड सिंक", Icons.Default.CloudSync, pendingOps.size),
                NavEntry(DesktopRoutes.SETTINGS, "Settings", "सेटिंग्स", Icons.Default.Settings)
            )
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Persistent Left Desktop Navigation Rail / Sidebar
                Surface(
                    color = DeepNavySidebar,
                    contentColor = Color.White,
                    modifier = Modifier
                        .width(if (sidebarCollapsed) 76.dp else 242.dp)
                        .fillMaxHeight()
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            MgLogoImage(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
                            if (!sidebarCollapsed) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("MG TRAVELS", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    Text("Windows Desktop", color = Color(0xFF93C5FD), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            IconButton(
                                onClick = { sidebarCollapsed = !sidebarCollapsed },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (sidebarCollapsed) Icons.Default.ChevronRight else Icons.Default.ChevronLeft,
                                    contentDescription = "Toggle Sidebar",
                                    tint = Color(0xFFCBD5E1)
                                )
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 8.dp))

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                Surface(
                                    color = if (selected) BrightAzure else Color.Transparent,
                                    shape = MgShapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MgShapes.small)
                                        .clickable {
                                            if (item.route == DesktopRoutes.ADD_BOOKING) {
                                                editingBooking = null
                                            }
                                            onNavigateRoute(item.route)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            item.icon,
                                            contentDescription = item.labelEn,
                                            tint = if (selected) Color.White else Color(0xFFCBD5E1),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        if (!sidebarCollapsed) {
                                            Text(
                                                text = if (lang == AppLanguage.HI) item.labelHi else item.labelEn,
                                                color = if (selected) Color.White else Color(0xFFE2E8F0),
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (item.badgeCount > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(WarmGold)
                                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                                ) {
                                                    Text("${item.badgeCount}", color = Color(0xFF1F1600), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 8.dp))

                        if (!sidebarCollapsed) {
                            Surface(color = DeepNavyCard, shape = MgShapes.small, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.AccountCircle, contentDescription = null, tint = Color(0xFF93C5FD))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            prefs.displayName.ifBlank { prefs.username },
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            prefs.email.ifBlank { prefs.authMode },
                                            color = Color(0xFF94A3B8),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = vm::logout, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = Color(0xFFFCA5A5), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        } else {
                            IconButton(onClick = vm::logout, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = Color(0xFFFCA5A5))
                            }
                        }
                    }
                }

                // Main Content Workspace
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Top Desktop Utility Bar
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val activeTitle = navItems.firstOrNull { it.route == currentRoute }?.let {
                                if (lang == AppLanguage.HI) it.labelHi else it.labelEn
                            } ?: "MG TRAVELS"
                            Text(activeTitle, style = MaterialTheme.typography.titleLarge)

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StatusBadge(
                                    label = "Cloud: $syncState",
                                    color = if (syncState.contains("ERROR", true)) StatusCancelled else if (pendingOps.isNotEmpty()) StatusPending else StatusConfirmed
                                )
                                TextButton(onClick = { vm.setLanguage(if (lang == AppLanguage.EN) "hi" else "en") }) {
                                    Text(if (lang == AppLanguage.EN) "हिन्दी" else "English")
                                }
                                IconButton(onClick = { vm.setThemeMode(if (prefs.themeMode == "DARK") "LIGHT" else "DARK") }) {
                                    Icon(
                                        if (prefs.themeMode == "DARK") Icons.Default.LightMode else Icons.Default.DarkMode,
                                        contentDescription = "Toggle Theme"
                                    )
                                }
                            }
                        }
                    }

                    // Active Screen Container
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (currentRoute) {
                            DesktopRoutes.DASHBOARD -> DesktopDashboardScreen(
                                prefs = prefs,
                                snapshot = analyticsSnapshot,
                                bookings = bookings,
                                drivers = drivers,
                                vehicles = vehicles,
                                notifications = notifications,
                                lang = lang,
                                onNavigate = { route ->
                                    if (route == DesktopRoutes.ADD_BOOKING) editingBooking = null
                                    onNavigateRoute(route)
                                },
                                onSyncNow = vm::syncNow,
                                onBackupNow = vm::backupAllNow
                            )

                            DesktopRoutes.BOOKINGS -> DesktopBookingsScreen(
                                bookings = bookings,
                                lang = lang,
                                onAddBooking = {
                                    editingBooking = null
                                    onNavigateRoute(DesktopRoutes.ADD_BOOKING)
                                },
                                onEditBooking = { b ->
                                    editingBooking = b
                                    onNavigateRoute(DesktopRoutes.ADD_BOOKING)
                                },
                                onUpdateStatus = { b, newSt ->
                                    vm.saveBooking(b.copy(bookingStatus = newSt), "Status changed to $newSt")
                                },
                                onGeneratePdf = { b -> vm.generateReceiptPdf(b, uploadToCloud = true) },
                                onDeleteBooking = vm::deleteBooking,
                                onWhatsAppSent = vm::recordWhatsAppLog
                            )

                            DesktopRoutes.ADD_BOOKING -> DesktopAddEditBookingScreen(
                                existing = editingBooking,
                                drivers = drivers,
                                vehicles = vehicles,
                                lang = lang,
                                onSearchAddress = vm::searchAddress,
                                onCalculateRoute = vm::calculateRoadRoute,
                                onCheckConflicts = vm::checkConflicts,
                                onSave = { record ->
                                    vm.saveBooking(record) {
                                        editingBooking = null
                                        onNavigateRoute(DesktopRoutes.BOOKINGS)
                                    }
                                },
                                onCancel = {
                                    editingBooking = null
                                    onNavigateRoute(DesktopRoutes.BOOKINGS)
                                }
                            )

                            DesktopRoutes.DRIVERS -> DesktopDriversScreen(
                                drivers = drivers,
                                lang = lang,
                                onSaveDriver = vm::saveDriver,
                                onArchiveDriver = vm::archiveDriver
                            )

                            DesktopRoutes.VEHICLES -> DesktopVehiclesScreen(
                                vehicles = vehicles,
                                lang = lang,
                                onSaveVehicle = vm::saveVehicle,
                                onArchiveVehicle = vm::archiveVehicle
                            )

                            DesktopRoutes.PAYMENTS -> DesktopPaymentsScreen(
                                bookings = bookings,
                                payments = payments,
                                lang = lang,
                                onAddPayment = vm::addPayment
                            )

                            DesktopRoutes.ANALYTICS -> DesktopAnalyticsScreen(
                                snapshot = analyticsSnapshot,
                                selectedPreset = analyticsPreset,
                                selectedStatus = analyticsStatus,
                                lang = lang,
                                onSelectFilter = { p, st -> vm.setAnalyticsFilter(p, st) }
                            )

                            DesktopRoutes.EXCEL_REPORTS -> DesktopReportsScreen(
                                reportHistory = reportHistory,
                                lang = lang,
                                onGenerateReport = vm::generateExcelReport
                            )

                            DesktopRoutes.NOTIFICATIONS -> DesktopNotificationsScreen(
                                notifications = notifications,
                                prefs = prefs,
                                lang = lang,
                                onMarkAllRead = vm::markAllNotificationsRead,
                                onScanNow = vm::runReminderScan,
                                onSaveTiming = vm::setReminderSettings
                            )

                            DesktopRoutes.MAPS -> DesktopMapsScreen(
                                lang = lang,
                                onSearchAddress = vm::searchAddress,
                                onReverseGeocode = vm::reverseGeocode,
                                onCalculateRoute = vm::calculateRoadRoute
                            )

                            DesktopRoutes.BACKUP_CENTER -> DesktopBackupCenterScreen(
                                prefs = prefs,
                                backupBusy = backupBusy,
                                localBackups = localBackups,
                                cloudBackups = cloudBackups,
                                cloudLoading = cloudLoading,
                                cloudError = cloudError,
                                backupHistory = backupHistory,
                                lang = lang,
                                onRefresh = vm::refreshBackupsList,
                                onBackupAllNow = vm::backupAllNow,
                                onRetryCloud = vm::retryCloudBackups,
                                onRestoreCloud = vm::previewRestoreCloud,
                                onDownloadCloud = vm::downloadCloudToDesktop,
                                onRestoreLocal = vm::previewRestoreLocal,
                                onPickXlsxRestore = {
                                    DesktopPlatformServices.pickXlsxFile()?.let(vm::previewRestoreChosenFile)
                                }
                            )

                            DesktopRoutes.SYNC_STATUS -> DesktopSyncStatusScreen(
                                syncState = syncState,
                                pendingOps = pendingOps,
                                syncHistory = syncHistory,
                                conflicts = conflicts,
                                onSyncNow = vm::syncNow,
                                onResolveConflict = vm::resolveConflict
                            )

                            DesktopRoutes.SETTINGS -> DesktopSettingsScreen(
                                prefs = prefs,
                                sessions = sessions,
                                lang = lang,
                                onSaveAppwriteConfig = vm::saveAppwriteConfig,
                                onSetBackupToggles = vm::setBackupToggles,
                                onPickBackupDir = {
                                    DesktopPlatformServices.pickDirectory(prefs.customBackupDir)?.let { dir ->
                                        vm.setCustomBackupDir(dir.absolutePath)
                                    }
                                },
                                onSetTheme = vm::setThemeMode,
                                onSetLanguage = vm::setLanguage,
                                onRefreshSessions = vm::refreshSessions,
                                onRevokeSession = vm::revokeSession,
                                onLogout = vm::logout
                            )
                        }
                    }
                }
            }
        }

        // Modals: PDF Receipt Preview, Restore Preview, Sync Conflict Resolver
        pdfPreviewState?.let { (file, code) ->
            PdfPreviewDialog(
                file = file,
                bookingCode = code,
                onDismiss = { pdfPreviewState = null }
            )
        }

        restorePreview?.let { prev ->
            RestorePreviewDialog(
                preview = prev,
                onConfirm = vm::confirmRestore,
                onDismiss = vm::dismissRestorePreview
            )
        }

        conflicts.firstOrNull()?.let { conflict ->
            ConflictResolverDialog(
                conflict = conflict,
                onKeepLocal = { vm.resolveConflict(conflict, keepServer = false) },
                onKeepServer = { vm.resolveConflict(conflict, keepServer = true) }
            )
        }
    }
}
