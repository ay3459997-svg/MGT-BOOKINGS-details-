package com.example.domain

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.core.DateTimeUtils
import com.example.core.SecurePreferences
import com.example.data.local.BookingEntity
import com.example.data.local.DriverEntity
import com.example.data.local.MgTravelsDatabase
import com.example.data.local.NotificationEntity
import com.example.data.local.VehicleEntity
import com.example.data.remote.AppwriteClient
import com.example.data.remote.OsmMapsService
import com.example.data.repository.MgTravelsRepository
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

object NotificationHelper {
    const val CHANNEL_JOURNEYS = "mg_travels_journeys"
    const val CHANNEL_EXPIRIES = "mg_travels_expiries"
    const val CHANNEL_SUMMARY = "mg_travels_summary"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_JOURNEYS, "Upcoming Bookings & Payment Due", NotificationManager.IMPORTANCE_HIGH)
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_EXPIRIES, "Driver & Vehicle Document Expiries", NotificationManager.IMPORTANCE_DEFAULT)
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_SUMMARY, "Daily Summary & Sync", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    fun showSystemNotification(context: Context, channelId: String, notifId: Int, title: String, message: String) {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }
}

/**
 * Pure Kotlin reminder evaluator (zero AI) with deterministic notification IDs to prevent duplicates.
 */
object ReminderEvaluator {

    fun evaluateReminders(
        accountId: String,
        bookings: List<BookingEntity>,
        drivers: List<DriverEntity>,
        vehicles: List<VehicleEntity>,
        existingNotificationIds: Set<String>,
        reminderHoursBefore: Int = 2,
        expiryThresholdDays: Int = 15,
        includeSummary: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NotificationEntity> {
        val out = mutableListOf<NotificationEntity>()
        val seen = existingNotificationIds.toMutableSet()
        val today = DateTimeUtils.formatDate(nowMillis)
        val leadWindowMillis = reminderHoursBefore.coerceIn(1, 72) * 60L * 60L * 1000L

        bookings.filter { !it.isDeleted && it.bookingStatus != "Cancelled" }.forEach { b ->
            // 1. Exact booking date & pickup time lead reminder (within configurable reminderHoursBefore)
            if (b.bookingStatus == "Confirmed" || b.bookingStatus == "Ongoing") {
                val millisUntilPickup = DateTimeUtils.millisUntilDateTime(b.journeyDate, b.pickupTime, nowMillis)
                if (millisUntilPickup != null && millisUntilPickup in 0L..leadWindowMillis) {
                    val nid = "NOTIF-TIME-${b.id}-${b.journeyDate}-${b.pickupTime.replace(" ", "")}"
                    if (nid !in seen) {
                        seen += nid
                        val mins = (millisUntilPickup / 60_000L).coerceAtLeast(1L)
                        val timeText = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
                        val title = "Pickup Soon ($timeText): ${b.bookingCode}"
                        val msg = "${b.customerName} • ${b.journeyDate} at ${b.pickupTime} • ${b.pickupAddress} → ${b.destinationAddress}"
                        out += NotificationEntity(nid, accountId, title, msg, "JOURNEY", b.id, createdAt = nowMillis)
                    }
                } else {
                    // Upcoming date reminder (today or tomorrow)
                    val days = DateTimeUtils.daysUntil(b.journeyDate, nowMillis)
                    if (days != null && days in 0..1) {
                        val nid = "NOTIF-JRN-${b.id}-${b.journeyDate}"
                        if (nid !in seen) {
                            seen += nid
                            val dayTag = if (days == 0) "Today" else "Tomorrow"
                            val title = "Upcoming Booking ($dayTag): ${b.bookingCode}"
                            val msg = "${b.customerName} • ${b.journeyDate} ${b.pickupTime} • ${b.pickupAddress} → ${b.destinationAddress}"
                            out += NotificationEntity(nid, accountId, title, msg, "JOURNEY", b.id, createdAt = nowMillis)
                        }
                    }
                }
            }

            // 2. Payment due reminder (only on/after journey date or partially paid & due today/past)
            if (b.remainingAmount > 0.01) {
                val days = DateTimeUtils.daysUntil(b.journeyDate, nowMillis)
                if (days == null || days <= 0) {
                    val nid = "NOTIF-PAY-${b.id}-$today"
                    if (nid !in seen) {
                        seen += nid
                        val title = "Payment Due: ${b.bookingCode}"
                        val msg = "${b.customerName} owes ${DateTimeUtils.formatInr(b.remainingAmount)} (${b.paymentStatus})"
                        out += NotificationEntity(nid, accountId, title, msg, "PAYMENT", b.id, createdAt = nowMillis)
                    }
                }
            }
        }

        // 3. Driver licence expiry
        drivers.filter { !it.isArchived }.forEach { d ->
            val days = DateTimeUtils.daysUntil(d.licenceExpiryDate, nowMillis)
            if (days != null && days <= expiryThresholdDays) {
                val nid = "NOTIF-DL-${d.id}-${d.licenceExpiryDate}"
                if (nid !in seen) {
                    seen += nid
                    val title = if (days < 0) "Driver Licence EXPIRED: ${d.name}" else "Driver Licence Expiring in $days days"
                    val msg = "${d.name} (${d.licenceNumber}) expires on ${d.licenceExpiryDate}"
                    out += NotificationEntity(nid, accountId, title, msg, "LICENCE_EXPIRY", d.id, createdAt = nowMillis)
                }
            }
        }

        // 4. Vehicle insurance, fitness, permit expiry
        vehicles.filter { !it.isArchived }.forEach { v ->
            listOf(
                "Insurance" to v.insuranceExpiryDate,
                "Fitness" to v.fitnessExpiryDate,
                "Permit" to v.permitExpiryDate
            ).forEach { (docType, dateStr) ->
                val days = DateTimeUtils.daysUntil(dateStr, nowMillis)
                if (days != null && days <= expiryThresholdDays) {
                    val nid = "NOTIF-VEH-${v.id}-$docType-$dateStr"
                    if (nid !in seen) {
                        seen += nid
                        val title = if (days < 0) "${v.name} $docType EXPIRED" else "${v.name} $docType Expiring in $days days"
                        val msg = "${v.registrationNumber}: $docType due on $dateStr"
                        out += NotificationEntity(nid, accountId, title, msg, "VEHICLE_EXPIRY", v.id, createdAt = nowMillis)
                    }
                }
            }
        }

        // 5. Daily business summary notification
        if (includeSummary) {
            val sumId = "NOTIF-SUM-$today"
            if (sumId !in seen) {
                seen += sumId
                val activeToday = bookings.filter { !it.isDeleted && it.bookingStatus != "Cancelled" }
                val todayCount = activeToday.count { it.journeyDate == today }
                val pendingAmt = activeToday.sumOf { it.remainingAmount }
                val title = "MG TRAVELS Daily Summary ($today)"
                val msg = "$todayCount booking(s) today • Pending payments: ${DateTimeUtils.formatInr(pendingAmt)}"
                out += NotificationEntity(sumId, accountId, title, msg, "SUMMARY", createdAt = nowMillis)
            }
        }

        return out
    }
}

/**
 * WorkManager background worker handling:
 * 1. Non-AI booking date/time, payment due, and driver/vehicle expiry reminders
 * 2. Automatic two-way Appwrite Cloud Database sync
 * 3. Flushing queued Appwrite Cloud Storage .xlsx backups
 */
class ReminderAndSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SecurePreferences(applicationContext)
        val state = prefs.stateFlow.first()
        if (!state.isLoggedIn || state.accountId.isBlank()) return Result.success()

        val db = MgTravelsDatabase.getInstance(applicationContext)
        val repo = MgTravelsRepository(
            applicationContext, db, prefs, AppwriteClient(), OsmMapsService()
        )

        scanAndGenerateReminders(
            context = applicationContext,
            db = db,
            accountId = state.accountId,
            reminderHoursBefore = state.reminderHoursBefore,
            expiryThresholdDays = state.expiryReminderDays,
            includeSummary = state.dailySummaryNotifications
        )

        if (repo.isNetworkAvailable() && state.appwriteProjectId.isNotBlank()) {
            repo.syncAll()
        }

        if (state.autoCloudBackup && db.backupQueueDao().getPendingOnce(state.accountId).isNotEmpty()) {
            AppwriteBackupWorker.enqueue(applicationContext)
        }

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mg_travels_periodic_sync_reminders"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<ReminderAndSyncWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        suspend fun scanAndGenerateReminders(
            context: Context,
            db: MgTravelsDatabase,
            accountId: String,
            reminderHoursBefore: Int = 2,
            expiryThresholdDays: Int = 15,
            includeSummary: Boolean = true
        ) {
            val existingIds = db.notificationDao().getAllOnce(accountId).map { it.id }.toSet()
            val generated = ReminderEvaluator.evaluateReminders(
                accountId = accountId,
                bookings = db.bookingDao().getAllOnce(accountId),
                drivers = db.driverDao().getAllOnce(accountId),
                vehicles = db.vehicleDao().getAllOnce(accountId),
                existingNotificationIds = existingIds,
                reminderHoursBefore = reminderHoursBefore,
                expiryThresholdDays = expiryThresholdDays,
                includeSummary = includeSummary
            )
            generated.forEach { n ->
                db.notificationDao().upsert(n)
                val channel = when (n.category) {
                    "JOURNEY", "PAYMENT" -> NotificationHelper.CHANNEL_JOURNEYS
                    "LICENCE_EXPIRY", "VEHICLE_EXPIRY" -> NotificationHelper.CHANNEL_EXPIRIES
                    else -> NotificationHelper.CHANNEL_SUMMARY
                }
                NotificationHelper.showSystemNotification(context, channel, n.id.hashCode(), n.title, n.message)
            }
        }
    }
}
