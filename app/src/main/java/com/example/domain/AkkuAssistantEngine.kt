package com.example.domain

import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.data.local.*
import com.example.data.remote.GeminiApiService
import com.example.data.repository.MgTravelsRepository
import kotlinx.coroutines.flow.first
import java.util.Locale

data class AkkuPendingAction(
    val id: String,
    val title: String,
    val description: String,
    val actionType: String, // GENERATE_DAILY_EXCEL, GENERATE_RECEIPT, MARK_COMPLETED, CANCEL_BOOKING, TRIGGER_BACKUP
    val targetId: String = ""
)

data class AkkuChatMessage(
    val id: String,
    val sender: String, // USER or AKKU
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val suggestedRoute: String? = null,
    val pendingAction: AkkuPendingAction? = null,
    val isError: Boolean = false
)

/**
 * AKKU AI Assistant Engine:
 * - Accesses ONLY the current authenticated account's Room/Appwrite data
 * - Never fabricates bookings, IDs, or payment amounts
 * - Supports English & Hindi
 * - Requires explicit user confirmation before any mutating or sensitive operation
 */
class AkkuAssistantEngine(
    private val repository: MgTravelsRepository,
    private val gemini: GeminiApiService
) {
    suspend fun processPrompt(
        accountId: String,
        userText: String,
        history: List<AkkuChatMessage>,
        lang: AppLanguage
    ): AkkuChatMessage {
        val prefs = repository.prefsFlow.first()
        val bookings = repository.observeBookings(accountId).first()
        val drivers = repository.observeDrivers(accountId).first()
        val vehicles = repository.observeVehicles(accountId).first()
        val pendingOps = repository.observePendingOps(accountId).first()

        val today = DateTimeUtils.todayDateString()
        val q = userText.trim()
        val qLower = q.lowercase(Locale.ENGLISH)

        // Check for explicit navigation or confirmation-gated action intents first
        var suggestedRoute: String? = null
        var pendingAction: AkkuPendingAction? = null

        val bkRegex = Regex("bk-\\d+", RegexOption.IGNORE_CASE)
        val matchedCode = bkRegex.find(q)?.value?.uppercase(Locale.ENGLISH)
        val matchedBooking = matchedCode?.let { code -> bookings.firstOrNull { it.bookingCode.equals(code, true) } }

        when {
            qLower.contains("excel") || qLower.contains("report") && (qLower.contains("generate") || qLower.contains("बनाओ") || qLower.contains("export")) -> {
                pendingAction = AkkuPendingAction(
                    id = "ACT-${System.currentTimeMillis()}",
                    title = if (lang == AppLanguage.HI) "दैनिक Excel रिपोर्ट तैयार करें" else "Generate Daily Excel Report",
                    description = "MG_TRAVELS_$today.xlsx (${bookings.count { it.journeyDate == today }} bookings for $today)",
                    actionType = "GENERATE_DAILY_EXCEL",
                    targetId = today
                )
            }
            (qLower.contains("receipt") || qLower.contains("pdf") || qLower.contains("रसीद")) && matchedBooking != null -> {
                pendingAction = AkkuPendingAction(
                    id = "ACT-${System.currentTimeMillis()}",
                    title = if (lang == AppLanguage.HI) "${matchedBooking.bookingCode} की PDF रसीद बनाएं" else "Generate PDF Receipt for ${matchedBooking.bookingCode}",
                    description = "${matchedBooking.customerName} • ${DateTimeUtils.formatInr(matchedBooking.totalAmount)}",
                    actionType = "GENERATE_RECEIPT",
                    targetId = matchedBooking.id
                )
            }
            (qLower.contains("cancel") || qLower.contains("रद्द")) && matchedBooking != null -> {
                pendingAction = AkkuPendingAction(
                    id = "ACT-${System.currentTimeMillis()}",
                    title = if (lang == AppLanguage.HI) "${matchedBooking.bookingCode} रद्द करने की पुष्टि करें" else "Confirm Cancel Booking ${matchedBooking.bookingCode}",
                    description = "Customer: ${matchedBooking.customerName} (${matchedBooking.journeyDate}). This modifies the booking status.",
                    actionType = "CANCEL_BOOKING",
                    targetId = matchedBooking.id
                )
            }
            (qLower.contains("complete") || qLower.contains("पूरा")) && matchedBooking != null -> {
                pendingAction = AkkuPendingAction(
                    id = "ACT-${System.currentTimeMillis()}",
                    title = if (lang == AppLanguage.HI) "${matchedBooking.bookingCode} पूर्ण चिह्नित करें" else "Confirm Mark ${matchedBooking.bookingCode} Completed",
                    description = "Customer: ${matchedBooking.customerName}",
                    actionType = "MARK_COMPLETED",
                    targetId = matchedBooking.id
                )
            }
            qLower.contains("open maps") || qLower.contains("मैप खोलो") -> suggestedRoute = "maps"
            qLower.contains("add booking") || qLower.contains("new booking") || qLower.contains("नई बुकिंग") -> suggestedRoute = "add_booking"
            qLower.contains("open drivers") || qLower.contains("ड्राइवर दिखाओ") -> suggestedRoute = "drivers"
            qLower.contains("open vehicles") || qLower.contains("वाहन दिखाओ") -> suggestedRoute = "vehicles"
            qLower.contains("analytics") || qLower.contains("विश्लेषण") -> suggestedRoute = "analytics"
            qLower.contains("backup") && (qLower.contains("now") || qLower.contains("start") || qLower.contains("बैकअप")) -> {
                pendingAction = AkkuPendingAction(
                    id = "ACT-${System.currentTimeMillis()}",
                    title = if (lang == AppLanguage.HI) "Google Drive बैकअप शुरू करें" else "Start Encrypted Google Drive Backup",
                    description = "Encrypts all bookings, drivers, vehicles & payments and uploads to MG TRAVELS/Complete Backups/.",
                    actionType = "TRIGGER_BACKUP"
                )
            }
        }

        // Build strictly verified real data snapshot for Gemini grounding
        val totalRevenue = bookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.totalAmount }
        val totalReceived = bookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.advancePayment }
        val totalPending = bookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingAmount }
        val todaysBookings = bookings.filter { it.journeyDate == today }
        val upcomingBookings = bookings.filter {
            (it.bookingStatus == "Confirmed" || it.bookingStatus == "Ongoing") &&
                (DateTimeUtils.daysUntil(it.journeyDate) ?: -1) >= 0
        }
        val incompleteBookings = bookings.filter { it.bookingStatus != "Completed" && it.bookingStatus != "Cancelled" }
        val availableDrivers = drivers.filter { !it.isArchived && it.availabilityStatus == "Available" }
        val availableVehicles = vehicles.filter { !it.isArchived && it.availabilityStatus == "Available" }

        val contextBlock = buildString {
            appendLine("=== VERIFIED ACCOUNT SNAPSHOT (NEVER INVENT DATA OUTSIDE THIS) ===")
            appendLine("Account: ${prefs.displayName} (${prefs.email})")
            appendLine("Today: $today ${DateTimeUtils.currentTime12String()}")
            appendLine("Sync Status: ${repository.syncState.value} | Last Sync: ${DateTimeUtils.formatDateTime12(prefs.lastSyncTimeMillis)} | Pending Queue: ${pendingOps.size}")
            appendLine("Drive Backup: ${if (prefs.driveConnectedEmail.isBlank()) "Not Connected" else "Connected (${prefs.driveConnectedEmail})"} | Last Backup: ${DateTimeUtils.formatDateTime12(prefs.lastBackupTimeMillis)}")
            appendLine("Counts -> Total Bookings: ${bookings.size}, Today's: ${todaysBookings.size}, Upcoming: ${upcomingBookings.size}, Incomplete: ${incompleteBookings.size}")
            appendLine("Financials -> Revenue: ${DateTimeUtils.formatInr(totalRevenue)}, Received: ${DateTimeUtils.formatInr(totalReceived)}, Pending: ${DateTimeUtils.formatInr(totalPending)}")
            appendLine("Available Drivers (${availableDrivers.size}): ${availableDrivers.take(12).joinToString { "${it.name} (${it.mobile}, DL exp ${it.licenceExpiryDate})" }}")
            appendLine("Available Vehicles (${availableVehicles.size}): ${availableVehicles.take(12).joinToString { "${it.name} [${it.registrationNumber}] (${it.vehicleType}, ${it.seatingCapacity} seats)" }}")
            appendLine("Recent/Matching Bookings (${bookings.size} total, showing up to 20):")
            bookings.take(20).forEach { b ->
                appendLine("- ${b.bookingCode} | ${b.journeyDate} ${b.pickupTime} | ${b.customerName} (${b.customerMobile}) | ${b.pickupAddress} -> ${b.destinationAddress} | ${b.tripType} | Veh: ${b.vehicleName} ${b.vehicleNumber} | Drv: ${b.driverName} | Total: ${DateTimeUtils.formatInr(b.totalAmount)}, Paid: ${DateTimeUtils.formatInr(b.advancePayment)}, Rem: ${DateTimeUtils.formatInr(b.remainingAmount)} | Pay: ${b.paymentStatus} | Status: ${b.bookingStatus}")
            }
        }

        val systemInstruction = """
            You are AKKU, the AI assistant inside MG TRAVELS (Car Booking Management System).
            Respond in ${if (lang == AppLanguage.HI) "Hindi (Devanagari) with clear INR ₹ amounts and DD-MM-YYYY dates" else "clear, concise English with INR ₹ amounts and DD-MM-YYYY dates"}.
            STRICT RULES:
            1. Use ONLY facts from the VERIFIED ACCOUNT SNAPSHOT below. Never invent booking IDs, customer names, drivers, vehicles, or payment amounts.
            2. If a record is not present in the snapshot, say clearly that no matching record exists in the current account.
            3. Never claim a destructive or mutating action (deleting, cancelling, marking completed, generating files, or backing up) has already succeeded—tell the user to tap the Confirm button below if an action card is attached.
            4. Format WhatsApp drafts cleanly if asked.
            
            $contextBlock
        """.trimIndent()

        val geminiHistory = history.map { it.sender to it.text }
        val apiResult = gemini.generateGroundedResponse(systemInstruction, geminiHistory, userText)

        val responseText = apiResult.getOrElse {
            // Deterministic grounded fallback using live database records (never mock/invented data!)
            buildDeterministicGroundedAnswer(
                qLower = qLower,
                lang = lang,
                matchedBooking = matchedBooking,
                bookings = bookings,
                drivers = drivers,
                vehicles = vehicles,
                todaysBookings = todaysBookings,
                upcomingBookings = upcomingBookings,
                incompleteBookings = incompleteBookings,
                availableDrivers = availableDrivers,
                availableVehicles = availableVehicles,
                totalRevenue = totalRevenue,
                totalReceived = totalReceived,
                totalPending = totalPending,
                prefs = prefs,
                pendingOpsCount = pendingOps.size
            )
        }

        return AkkuChatMessage(
            id = "MSG-${System.currentTimeMillis()}",
            sender = "AKKU",
            text = responseText,
            suggestedRoute = suggestedRoute,
            pendingAction = pendingAction
        )
    }

    private fun buildDeterministicGroundedAnswer(
        qLower: String,
        lang: AppLanguage,
        matchedBooking: BookingEntity?,
        bookings: List<BookingEntity>,
        drivers: List<DriverEntity>,
        vehicles: List<VehicleEntity>,
        todaysBookings: List<BookingEntity>,
        upcomingBookings: List<BookingEntity>,
        incompleteBookings: List<BookingEntity>,
        availableDrivers: List<DriverEntity>,
        availableVehicles: List<VehicleEntity>,
        totalRevenue: Double,
        totalReceived: Double,
        totalPending: Double,
        prefs: com.example.core.AppPreferencesState,
        pendingOpsCount: Int
    ): String {
        val hi = lang == AppLanguage.HI
        if (matchedBooking != null) {
            return if (hi) {
                "बुकिंग ${matchedBooking.bookingCode}: ग्राहक ${matchedBooking.customerName} (${matchedBooking.customerMobile}), यात्रा ${matchedBooking.journeyDate} ${matchedBooking.pickupTime}, ${matchedBooking.pickupAddress} → ${matchedBooking.destinationAddress}। कुल ${DateTimeUtils.formatInr(matchedBooking.totalAmount)}, जमा ${DateTimeUtils.formatInr(matchedBooking.advancePayment)}, शेष ${DateTimeUtils.formatInr(matchedBooking.remainingAmount)} (${matchedBooking.paymentStatus}, ${matchedBooking.bookingStatus})।"
            } else {
                "Booking ${matchedBooking.bookingCode}: ${matchedBooking.customerName} (${matchedBooking.customerMobile}) on ${matchedBooking.journeyDate} at ${matchedBooking.pickupTime}. Route: ${matchedBooking.pickupAddress} → ${matchedBooking.destinationAddress}. Driver: ${matchedBooking.driverName.ifBlank { "Unassigned" }}, Vehicle: ${matchedBooking.vehicleName.ifBlank { "Unassigned" }}. Total: ${DateTimeUtils.formatInr(matchedBooking.totalAmount)}, Paid: ${DateTimeUtils.formatInr(matchedBooking.advancePayment)}, Remaining: ${DateTimeUtils.formatInr(matchedBooking.remainingAmount)} (${matchedBooking.paymentStatus}, ${matchedBooking.bookingStatus})."
            }
        }
        return when {
            qLower.contains("revenue") || qLower.contains("pending") || qLower.contains("payment") || qLower.contains("कुल") || qLower.contains("बकाया") -> {
                if (hi) {
                    "कुल राजस्व: ${DateTimeUtils.formatInr(totalRevenue)}\nप्राप्त भुगतान: ${DateTimeUtils.formatInr(totalReceived)}\nबकाया राशि: ${DateTimeUtils.formatInr(totalPending)}\nकुल बुकिंग: ${bookings.size}"
                } else {
                    "Financial Summary:\n• Total Revenue: ${DateTimeUtils.formatInr(totalRevenue)}\n• Received Payments: ${DateTimeUtils.formatInr(totalReceived)}\n• Pending Payments: ${DateTimeUtils.formatInr(totalPending)}\n• Across ${bookings.size} bookings."
                }
            }
            qLower.contains("available driver") || qLower.contains("उपलब्ध ड्राइवर") || qLower.contains("driver") -> {
                val list = availableDrivers.joinToString("\n") { "• ${it.name} (${it.mobile}) — DL exp ${it.licenceExpiryDate}" }
                if (availableDrivers.isEmpty()) "No drivers are currently marked Available (total drivers: ${drivers.size})."
                else "Available Drivers (${availableDrivers.size}):\n$list"
            }
            qLower.contains("available vehicle") || qLower.contains("car") || qLower.contains("vehicle") || qLower.contains("वाहन") -> {
                val list = availableVehicles.joinToString("\n") { "• ${it.name} (${it.registrationNumber}) — ${it.vehicleType}, ${it.seatingCapacity} seats" }
                if (availableVehicles.isEmpty()) "No vehicles are currently marked Available (total vehicles: ${vehicles.size})."
                else "Available Vehicles (${availableVehicles.size}):\n$list"
            }
            qLower.contains("upcoming") || qLower.contains("आगामी") -> {
                if (upcomingBookings.isEmpty()) "No upcoming confirmed or ongoing journeys found."
                else "Upcoming Journeys (${upcomingBookings.size}):\n" + upcomingBookings.take(6).joinToString("\n") {
                    "• ${it.bookingCode}: ${it.journeyDate} ${it.pickupTime} — ${it.customerName} (${it.pickupAddress} → ${it.destinationAddress})"
                }
            }
            qLower.contains("incomplete") || qLower.contains("अधूरी") -> {
                if (incompleteBookings.isEmpty()) "All bookings are either completed or cancelled."
                else "Incomplete Bookings (${incompleteBookings.size}):\n" + incompleteBookings.take(6).joinToString("\n") {
                    "• ${it.bookingCode} (${it.bookingStatus}): ${it.customerName}, Balance ${DateTimeUtils.formatInr(it.remainingAmount)}"
                }
            }
            qLower.contains("sync") || qLower.contains("सिंक") -> {
                "Cloud Sync Status: ${repository.syncState.value}\nLast Sync: ${DateTimeUtils.formatDateTime12(prefs.lastSyncTimeMillis)}\nPending Offline Queue: $pendingOpsCount item(s)."
            }
            qLower.contains("backup") || qLower.contains("drive") || qLower.contains("बैकअप") -> {
                val driveInfo = if (prefs.driveConnectedEmail.isBlank()) "Not connected" else "Connected (${prefs.driveConnectedEmail})"
                "Google Drive Backup: $driveInfo\nLast Successful Backup: ${DateTimeUtils.formatDateTime12(prefs.lastBackupTimeMillis)}\nAuto Backup: ${if (prefs.driveAutoBackup) "Enabled" else "Paused"}"
            }
            qLower.contains("whatsapp") -> {
                val target = upcomingBookings.firstOrNull() ?: bookings.firstOrNull()
                if (target == null) "No bookings found to draft a WhatsApp message."
                else "Here is a WhatsApp draft for ${target.bookingCode}:\n\n${WhatsAppHelper.buildCustomerConfirmationMessage(target, lang)}"
            }
            else -> {
                if (hi) {
                    "आज (${DateTimeUtils.todayDateString()}) की बुकिंग: ${todaysBookings.size} | आगामी: ${upcomingBookings.size} | कुल राजस्व: ${DateTimeUtils.formatInr(totalRevenue)} | बकाया: ${DateTimeUtils.formatInr(totalPending)}। आप किसी बुकिंग आईडी (जैसे BK-1001), ड्राइवर, वाहन, Excel रिपोर्ट या PDF रसीद के बारे में पूछ सकते हैं।"
                } else {
                    "Daily Overview (${DateTimeUtils.todayDateString()}):\n• Today's Bookings: ${todaysBookings.size}\n• Upcoming Journeys: ${upcomingBookings.size}\n• Total Revenue: ${DateTimeUtils.formatInr(totalRevenue)}\n• Pending Payments: ${DateTimeUtils.formatInr(totalPending)}\n• Available Fleet: ${availableDrivers.size} drivers, ${availableVehicles.size} vehicles.\n\nAsk me to search bookings, check a Booking ID (e.g. BK-1001), explain analytics, draft WhatsApp messages, or prepare Excel/PDF reports."
                }
            }
        }
    }

    suspend fun executeConfirmedAction(accountId: String, action: AkkuPendingAction): String {
        return when (action.actionType) {
            "GENERATE_DAILY_EXCEL" -> {
                val rep = repository.generateReportForPeriod(accountId, "DAILY", action.targetId, autoUpload = true)
                "Generated ${rep.fileName} (${rep.bookingCount} bookings, Revenue ${DateTimeUtils.formatInr(rep.totalRevenue)})."
            }
            "GENERATE_RECEIPT" -> {
                val b = repository.observeBookings(accountId).first().firstOrNull { it.id == action.targetId }
                    ?: return "Booking not found."
                val (file, driveId) = repository.generateAndUploadReceipt(b, uploadToDrive = true)
                if (driveId != null) "Generated ${file.name} and uploaded to Google Drive." else "Generated ${file.name} locally."
            }
            "MARK_COMPLETED" -> {
                repository.updateBookingStatus(action.targetId, "Completed", "Marked completed via AKKU confirmation")
                "Booking updated to Completed."
            }
            "CANCEL_BOOKING" -> {
                repository.updateBookingStatus(action.targetId, "Cancelled", "Cancelled via AKKU confirmation")
                "Booking status updated to Cancelled."
            }
            "TRIGGER_BACKUP" -> {
                val res = repository.performDriveFullBackup()
                res.fold(
                    onSuccess = { "Encrypted backup ${it.fileName} uploaded to Google Drive." },
                    onFailure = { "Backup failed: ${it.message}" }
                )
            }
            else -> "Action completed."
        }
    }
}
