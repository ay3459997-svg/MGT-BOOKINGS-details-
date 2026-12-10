package com.example.ui.navigation

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.AppLanguage
import com.example.core.LocalAppLanguage
import com.example.core.bi
import com.example.data.local.BookingEntity
import com.example.domain.PdfReceiptGenerator
import com.example.ui.components.ConflictResolverModal
import com.example.ui.components.PdfPreviewModal
import com.example.ui.screens.*
import com.example.ui.theme.BrightAzure
import com.example.ui.theme.DeepNavySidebar
import com.example.ui.theme.RoyalCobalt
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.UiEvent
import kotlinx.coroutines.launch
import java.io.File

data class NavDestination(
    val route: String,
    val labelEn: String,
    val labelHi: String,
    val icon: ImageVector
)

val ALL_DESTINATIONS = listOf(
    NavDestination("dashboard", "Dashboard", "डैशबोर्ड", Icons.Default.Dashboard),
    NavDestination("bookings", "Bookings", "बुकिंग", Icons.Default.DirectionsCar),
    NavDestination("add_booking", "Add Booking", "नई बुकिंग", Icons.Default.AddCircle),
    NavDestination("drivers", "Drivers", "ड्राइवर", Icons.Default.Badge),
    NavDestination("vehicles", "Vehicles", "वाहन", Icons.Default.LocalTaxi),
    NavDestination("payments", "Payments", "भुगतान", Icons.Default.Payments),
    NavDestination("analytics", "Analytics", "विश्लेषण", Icons.Default.Analytics),
    NavDestination("excel_reports", "Excel Reports", "Excel रिपोर्ट", Icons.Default.TableChart),
    NavDestination("notifications", "Notifications", "सूचनाएं", Icons.Default.Notifications),
    NavDestination("akku", "AKKU AI", "AKKU एआई", Icons.Default.AutoAwesome),
    NavDestination("maps", "Maps", "मैप्स", Icons.Default.Map),
    NavDestination("drive_backup", "Drive Backup", "Drive बैकअप", Icons.Default.AddToDrive),
    NavDestination("sync_status", "Sync Status", "सिंक स्थिति", Icons.Default.CloudSync),
    NavDestination("settings", "Settings", "सेटिंग्स", Icons.Default.Settings)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MgTravelsRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val prefs by viewModel.prefsState.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val drivers by viewModel.drivers.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val statusHistory by viewModel.statusHistory.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val backupHistory by viewModel.backupHistory.collectAsStateWithLifecycle()
    val reportHistory by viewModel.reportHistory.collectAsStateWithLifecycle()
    val syncHistory by viewModel.syncHistory.collectAsStateWithLifecycle()
    val pendingOps by viewModel.pendingOps.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val conflicts by viewModel.conflicts.collectAsStateWithLifecycle()
    val driveProgress by viewModel.driveProgress.collectAsStateWithLifecycle()
    val driveBackups by viewModel.driveBackups.collectAsStateWithLifecycle()
    val backupPreview by viewModel.backupPreview.collectAsStateWithLifecycle()
    val akkuMessages by viewModel.akkuMessages.collectAsStateWithLifecycle()
    val akkuLoading by viewModel.akkuLoading.collectAsStateWithLifecycle()
    val akkuVoiceReply by viewModel.akkuVoiceReplyEnabled.collectAsStateWithLifecycle()
    val authBusy by viewModel.authBusy.collectAsStateWithLifecycle()

    val lang = if (prefs.languageCode == "hi") AppLanguage.HI else AppLanguage.EN

    var currentRoute by remember { mutableStateOf("dashboard") }
    var editingBooking by remember { mutableStateOf<BookingEntity?>(null) }
    var detailBookingModal by remember { mutableStateOf<BookingEntity?>(null) }
    var pdfPreviewState by remember { mutableStateOf<Pair<File, String>?>(null) }

    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { evt ->
            when (evt) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(evt.message)
                is UiEvent.Navigate -> {
                    editingBooking = null
                    currentRoute = evt.route
                }
                is UiEvent.PreviewPdf -> pdfPreviewState = evt.file to evt.bookingCode
                is UiEvent.ShareFile -> {
                    val uri = viewModel.getFileProviderUri(evt.file)
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = evt.mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, evt.title))
                }
            }
        }
    }

    CompositionLocalProvider(LocalAppLanguage provides lang) {
        if (!prefs.isLoggedIn) {
            Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { pad ->
                Box(Modifier.padding(pad)) {
                    AuthScreen(
                        prefs = prefs,
                        authBusy = authBusy,
                        lang = lang,
                        onLogin = viewModel::login,
                        onSignUp = viewModel::signUp,
                        onPasswordRecovery = viewModel::sendPasswordRecovery,
                        onSaveAppwriteConfig = viewModel::saveAppwriteConfig,
                        onToggleLanguage = viewModel::setLanguage
                    )
                }
            }
            return@CompositionLocalProvider
        }

        // Back button returns to Dashboard from any secondary screen
        BackHandler(enabled = currentRoute != "dashboard") {
            editingBooking = null
            currentRoute = "dashboard"
        }

        val unreadNotifs = notifications.count { !it.isRead }
        val drawerState = rememberDrawerState(DrawerValue.Closed)

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideScreen = maxWidth >= 820.dp

            fun navigateTo(route: String) {
                if (route != "add_booking") editingBooking = null
                currentRoute = route
            }

            val mainContent: @Composable () -> Unit = {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    contentWindowInsets = WindowInsets.safeDrawing,
                    topBar = {
                        val dest = ALL_DESTINATIONS.firstOrNull { it.route == currentRoute }
                        TopAppBar(
                            navigationIcon = {
                                if (!isWideScreen) {
                                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                        Icon(Icons.Default.Menu, contentDescription = "Open Navigation Menu")
                                    }
                                }
                            },
                            title = {
                                Text(
                                    text = dest?.let { bi(lang, it.labelEn, it.labelHi) } ?: "MG TRAVELS",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            actions = {
                                IconButton(onClick = { navigateTo("sync_status") }) {
                                    Icon(
                                        Icons.Default.CloudDone,
                                        contentDescription = "Sync Status",
                                        tint = if (syncState.startsWith("Synced")) RoyalCobalt else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { navigateTo("notifications") }) {
                                    BadgedBox(
                                        badge = {
                                            if (unreadNotifs > 0) Badge { Text(unreadNotifs.toString()) }
                                        }
                                    ) {
                                        Icon(Icons.Default.Notifications, contentDescription = "Notifications")
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (!isWideScreen) {
                            NavigationBar(windowInsets = WindowInsets.navigationBars) {
                                val bottomItems = listOf("dashboard", "bookings", "drivers", "vehicles")
                                bottomItems.forEach { route ->
                                    val item = ALL_DESTINATIONS.first { it.route == route }
                                    NavigationBarItem(
                                        selected = currentRoute == route,
                                        onClick = { navigateTo(route) },
                                        icon = { Icon(item.icon, contentDescription = item.labelEn) },
                                        label = { Text(bi(lang, item.labelEn, item.labelHi), maxLines = 1) }
                                    )
                                }
                                NavigationBarItem(
                                    selected = currentRoute !in bottomItems,
                                    onClick = { scope.launch { drawerState.open() } },
                                    icon = { Icon(Icons.Default.GridView, contentDescription = "More Sections") },
                                    label = { Text(bi(lang, "More", "अधिक"), maxLines = 1) }
                                )
                            }
                        }
                    },
                    floatingActionButton = {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Persistent Floating AKKU Assistant Button across the app
                            if (currentRoute != "akku") {
                                SmallFloatingActionButton(
                                    onClick = { navigateTo("akku") },
                                    containerColor = DeepNavySidebar,
                                    contentColor = Color.White,
                                    modifier = Modifier.testTag("floating_akku_button")
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = "AKKU AI Assistant", modifier = Modifier.size(18.dp))
                                        Text("AKKU", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            if (currentRoute == "dashboard" || currentRoute == "bookings") {
                                FloatingActionButton(
                                    onClick = {
                                        editingBooking = null
                                        navigateTo("add_booking")
                                    },
                                    containerColor = RoyalCobalt,
                                    contentColor = Color.White,
                                    modifier = Modifier.testTag("fab_add_booking")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Add Booking")
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (currentRoute) {
                            "dashboard" -> DashboardScreen(
                                prefs = prefs,
                                bookings = bookings,
                                drivers = drivers,
                                vehicles = vehicles,
                                syncHistory = syncHistory,
                                syncState = syncState,
                                lang = lang,
                                isWideScreen = isWideScreen,
                                onNavigate = ::navigateTo,
                                onOpenBookingDetail = { detailBookingModal = it },
                                onSyncNow = viewModel::syncNow
                            )
                            "bookings" -> BookingsScreen(
                                bookings = bookings,
                                payments = payments,
                                statusHistory = statusHistory,
                                lang = lang,
                                isWideScreen = isWideScreen,
                                onAddBooking = {
                                    editingBooking = null
                                    navigateTo("add_booking")
                                },
                                onEditBooking = { bk ->
                                    editingBooking = bk
                                    navigateTo("add_booking")
                                },
                                onUpdateStatus = viewModel::updateBookingStatus,
                                onDeleteBooking = viewModel::deleteBooking,
                                onAddPayment = viewModel::addPayment,
                                onGenerateReceipt = { viewModel.generateAndPreviewReceipt(it, true) },
                                onSendWhatsAppCustomer = viewModel::sendWhatsAppToCustomer,
                                onSendWhatsAppDriver = viewModel::sendWhatsAppToDriver
                            )
                            "add_booking" -> AddEditBookingScreen(
                                existingBooking = editingBooking,
                                drivers = drivers,
                                vehicles = vehicles,
                                lang = lang,
                                isWideScreen = isWideScreen,
                                onSearchAddress = viewModel::searchAddress,
                                onReverseGeocode = viewModel::reverseGeocode,
                                onCalculateRoute = viewModel::calculateRoadRoute,
                                onCheckConflicts = viewModel::checkScheduleConflicts,
                                onSaveBooking = { bk ->
                                    viewModel.saveBooking(bk) {
                                        editingBooking = null
                                        navigateTo("bookings")
                                    }
                                },
                                onCancel = {
                                    editingBooking = null
                                    navigateTo("bookings")
                                }
                            )
                            "drivers" -> DriversScreen(
                                drivers = drivers,
                                vehicles = vehicles,
                                bookings = bookings,
                                lang = lang,
                                onSaveDriver = viewModel::saveDriver,
                                onArchiveDriver = viewModel::archiveDriver
                            )
                            "vehicles" -> VehiclesScreen(
                                vehicles = vehicles,
                                bookings = bookings,
                                lang = lang,
                                onSaveVehicle = viewModel::saveVehicle,
                                onArchiveVehicle = viewModel::archiveVehicle
                            )
                            "payments" -> PaymentsScreen(
                                bookings = bookings,
                                payments = payments,
                                lang = lang,
                                onAddPayment = viewModel::addPayment,
                                onSendWhatsAppReminder = { viewModel.sendWhatsAppToCustomer(it, "PAYMENT_REMINDER") }
                            )
                            "analytics" -> AnalyticsScreen(
                                bookings = bookings,
                                drivers = drivers,
                                vehicles = vehicles,
                                lang = lang,
                                onAskAkkuExplain = { prompt ->
                                    navigateTo("akku")
                                    viewModel.askAkku(prompt)
                                }
                            )
                            "excel_reports" -> ExcelReportsScreen(
                                reports = reportHistory,
                                lang = lang,
                                onGenerateReport = viewModel::generateExcelReport,
                                onShareFile = viewModel::shareGeneratedFile
                            )
                            "notifications" -> NotificationsScreen(
                                notifications = notifications,
                                lang = lang,
                                onRunScanNow = viewModel::runReminderScanNow,
                                onMarkRead = viewModel::markNotificationRead,
                                onMarkAllRead = viewModel::markAllNotificationsRead
                            )
                            "akku" -> AkkuChatScreen(
                                messages = akkuMessages,
                                loading = akkuLoading,
                                voiceReplyEnabled = akkuVoiceReply,
                                lang = lang,
                                onSendMessage = viewModel::askAkku,
                                onConfirmAction = viewModel::confirmAkkuAction,
                                onToggleVoiceReply = viewModel::toggleAkkuVoiceReply,
                                onClearChat = viewModel::clearAkkuChat,
                                onNavigate = ::navigateTo
                            )
                            "maps" -> MapsExplorerScreen(
                                lang = lang,
                                onSearchAddress = viewModel::searchAddress,
                                onReverseGeocode = viewModel::reverseGeocode,
                                onCalculateRoute = viewModel::calculateRoadRoute
                            )
                            "drive_backup" -> GoogleDriveBackupScreen(
                                prefs = prefs,
                                driveProgress = driveProgress,
                                driveBackups = driveBackups,
                                backupHistory = backupHistory,
                                backupPreview = backupPreview,
                                lang = lang,
                                onDriveAuthorized = viewModel::saveDriveTokenFromOAuth,
                                onDisconnectDrive = viewModel::disconnectDrive,
                                onBackupNow = viewModel::triggerDriveBackupNow,
                                onRefreshDriveList = viewModel::refreshDriveBackupsList,
                                onPreviewRestore = viewModel::previewDriveBackupForRestore,
                                onDismissPreview = viewModel::dismissBackupPreview,
                                onConfirmRestore = viewModel::confirmRestoreBackup,
                                onSetDriveToggles = viewModel::setDriveToggles
                            )
                            "sync_status" -> SyncStatusScreen(
                                prefs = prefs,
                                syncState = syncState,
                                pendingOps = pendingOps,
                                syncHistory = syncHistory,
                                conflicts = conflicts,
                                lang = lang,
                                onSyncNow = viewModel::syncNow,
                                onResolveConflict = viewModel::resolveConflict
                            )
                            "settings" -> SettingsScreen(
                                prefs = prefs,
                                sessions = sessions,
                                lang = lang,
                                onSetTheme = viewModel::setThemeMode,
                                onSetLanguage = viewModel::setLanguage,
                                onSaveAppwrite = viewModel::saveAppwriteConfig,
                                onSaveMapProviders = viewModel::setMapProviders,
                                onSetDailyNotifs = viewModel::setDailySummaryNotifications,
                                onRefreshSessions = viewModel::refreshSessions,
                                onRevokeSession = viewModel::revokeSession,
                                onRevokeAllSessions = viewModel::revokeAllSessions,
                                onLogout = viewModel::logoutCurrentDevice
                            )
                        }
                    }
                }
            }

            if (isWideScreen) {
                // Dark Navy Desktop/Tablet Sidebar Layout (matching mockup!)
                Row(Modifier.fillMaxSize()) {
                    DarkSidebarNavigation(
                        currentRoute = currentRoute,
                        displayName = prefs.displayName.ifBlank { prefs.username },
                        email = prefs.email,
                        unreadNotifs = unreadNotifs,
                        lang = lang,
                        onSelect = ::navigateTo
                    )
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        mainContent()
                    }
                }
            } else {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(drawerContainerColor = DeepNavySidebar) {
                            DarkSidebarNavigation(
                                currentRoute = currentRoute,
                                displayName = prefs.displayName.ifBlank { prefs.username },
                                email = prefs.email,
                                unreadNotifs = unreadNotifs,
                                lang = lang,
                                onSelect = {
                                    scope.launch { drawerState.close() }
                                    navigateTo(it)
                                }
                            )
                        }
                    }
                ) {
                    mainContent()
                }
            }
        }

        // Global Booking Detail Sheet from Dashboard
        detailBookingModal?.let { bk ->
            val fresh = bookings.firstOrNull { it.id == bk.id } ?: bk
            BookingDetailDialog(
                booking = fresh,
                payments = payments.filter { it.bookingId == fresh.id },
                history = statusHistory.filter { it.bookingId == fresh.id },
                lang = lang,
                onDismiss = { detailBookingModal = null },
                onEdit = {
                    detailBookingModal = null
                    editingBooking = fresh
                    currentRoute = "add_booking"
                },
                onUpdateStatus = { st -> viewModel.updateBookingStatus(fresh.id, st, "Updated from Dashboard") },
                onDelete = {
                    detailBookingModal = null
                    viewModel.deleteBooking(fresh.id)
                },
                onAddPayment = { amt, type, method, note -> viewModel.addPayment(fresh.id, amt, type, method, note) },
                onGenerateReceipt = { viewModel.generateAndPreviewReceipt(fresh, true) },
                onWhatsAppCustomer = { type -> viewModel.sendWhatsAppToCustomer(fresh, type) },
                onWhatsAppDriver = { viewModel.sendWhatsAppToDriver(fresh) }
            )
        }

        // PDF Receipt Preview Modal
        pdfPreviewState?.let { (file, code) ->
            PdfPreviewModal(
                file = file,
                bookingCode = code,
                onDismiss = { pdfPreviewState = null },
                onShare = {
                    viewModel.shareGeneratedFile(file, "application/pdf", "Share $code Receipt")
                },
                onPrint = {
                    PdfReceiptGenerator.printPdf(context, file, "MG_TRAVELS_$code")
                }
            )
        }

        // Active Conflict Modal (if not already on sync_status screen)
        if (conflicts.isNotEmpty() && currentRoute != "sync_status") {
            val c = conflicts.first()
            ConflictResolverModal(
                conflict = c,
                onKeepLocal = { viewModel.resolveConflict(c, false) },
                onKeepServer = { viewModel.resolveConflict(c, true) }
            )
        }
    }
}

@Composable
fun DarkSidebarNavigation(
    currentRoute: String,
    displayName: String,
    email: String,
    unreadNotifs: Int,
    lang: AppLanguage,
    onSelect: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .width(248.dp)
            .fillMaxHeight()
            .background(DeepNavySidebar)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(vertical = 14.dp, horizontal = 12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.mg_travels_logo),
                contentDescription = "MG TRAVELS",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(CircleShape)
            )
            Column {
                Text("MG TRAVELS", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("Car Booking System", color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(ALL_DESTINATIONS, key = { it.route }) { item ->
                val selected = currentRoute == item.route
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) BrightAzure else Color.Transparent)
                        .clickable { onSelect(item.route) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        item.icon,
                        contentDescription = item.labelEn,
                        tint = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = bi(lang, item.labelEn, item.labelHi),
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.route == "notifications" && unreadNotifs > 0) {
                        Badge { Text(unreadNotifs.toString()) }
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(BrightAzure),
                contentAlignment = Alignment.Center
            ) {
                Text(displayName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(displayName, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(email, color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
