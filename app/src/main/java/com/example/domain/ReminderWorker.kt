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
import com.example.data.local.MgTravelsDatabase
import com.example.data.local.NotificationEntity
import com.example.data.remote.AppwriteClient
import com.example.data.remote.GoogleDriveService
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
                NotificationChannel(CHANNEL_JOURNEYS, "Upcoming Journeys & Payments", NotificationManager.IMPORTANCE_HIGH)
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
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }
}

/**
 * WorkManager background worker handling:
 * 1. Upcoming journey, pending payment, driver licence expiry, and vehicle insurance/fitness/permit expiry reminders
 * 2. Automatic two-way Appwrite sync when internet is available
 * 3. Automatic scheduled Google Drive encrypted backup when enabled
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
            applicationContext, db, prefs, AppwriteClient(), GoogleDriveService(), OsmMapsService()
        )

        scanAndGenerateReminders(applicationContext, db, state.accountId, state.expiryReminderDays, state.dailySummaryNotifications)

        // Two-way Appwrite background sync
        if (repo.isNetworkAvailable() && state.appwriteProjectId.isNotBlank()) {
            repo.syncAll()
        }

        // Scheduled daily Google Drive backup (if > 20 hours since last backup)
        val elapsedSinceBackup = System.currentTimeMillis() - state.lastBackupTimeMillis
        if (state.driveAutoBackup && state.driveConnectedEmail.isNotBlank() &&
            repo.isNetworkAvailable() && elapsedSinceBackup > 20L * 60 * 60 * 1000
        ) {
            repo.performDriveFullBackup()
        }

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mg_travels_periodic_sync_reminders"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<ReminderAndSyncWorker>(6, TimeUnit.HOURS).build()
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
            expiryThresholdDays: Int = 15,
            includeSummary: Boolean = true
        ) {
            val existingIds = db.notificationDao().getAllOnce(accountId).map { it.id }.toSet()
            val bookings = db.bookingDao().getAllOnce(accountId)
            val drivers = db.driverDao().getAllOnce(accountId)
            val vehicles = db.vehicleDao().getAllOnce(accountId)
            val today = DateTimeUtils.todayDateString()

            // Upcoming journeys (today or tomorrow)
            bookings.filter { it.bookingStatus == "Confirmed" }.forEach { b ->
                val days = DateTimeUtils.daysUntil(b.journeyDate)
                if (days != null && days in 0..1) {
                    val nid = "NOTIF-JRN-${b.id}-$today"
                    if (nid !in existingIds) {
                        val title = "Upcoming Journey: ${b.bookingCode}"
                        val msg = "${b.customerName} • ${b.journeyDate} ${b.pickupTime} • ${b.pickupAddress} → ${b.destinationAddress}"
                        db.notificationDao().upsert(NotificationEntity(nid, accountId, title, msg, "JOURNEY", b.id))
                        NotificationHelper.showSystemNotification(context, NotificationHelper.CHANNEL_JOURNEYS, nid.hashCode(), title, msg)
                    }
                }
                if (b.remainingAmount > 0 && b.bookingStatus != "Cancelled") {
                    val nid = "NOTIF-PAY-${b.id}-$today"
                    if (nid !in existingIds && (days == null || days <= 0)) {
                        val title = "Pending Payment: ${b.bookingCode}"
                        val msg = "${b.customerName} owes ${DateTimeUtils.formatInr(b.remainingAmount)} (${b.paymentStatus})"
                        db.notificationDao().upsert(NotificationEntity(nid, accountId, title, msg, "PAYMENT", b.id))
                    }
                }
            }

            // Driver licence expiry
            drivers.filter { !it.isArchived }.forEach { d ->
                val days = DateTimeUtils.daysUntil(d.licenceExpiryDate)
                if (days != null && days <= expiryThresholdDays) {
                    val nid = "NOTIF-DL-${d.id}-${d.licenceExpiryDate}"
                    if (nid !in existingIds) {
                        val title = if (days < 0) "Driver Licence EXPIRED: ${d.name}" else "Driver Licence Expiring in $days days"
                        val msg = "${d.name} (${d.licenceNumber}) expires on ${d.licenceExpiryDate}"
                        db.notificationDao().upsert(NotificationEntity(nid, accountId, title, msg, "LICENCE_EXPIRY", d.id))
                        NotificationHelper.showSystemNotification(context, NotificationHelper.CHANNEL_EXPIRIES, nid.hashCode(), title, msg)
                    }
                }
            }

            // Vehicle insurance, fitness, permit expiry
            vehicles.filter { !it.isArchived }.forEach { v ->
                listOf(
                    "Insurance" to v.insuranceExpiryDate,
                    "Fitness" to v.fitnessExpiryDate,
                    "Permit" to v.permitExpiryDate
                ).forEach { (docType, dateStr) ->
                    val days = DateTimeUtils.daysUntil(dateStr)
                    if (days != null && days <= expiryThresholdDays) {
                        val nid = "NOTIF-VEH-${v.id}-$docType-$dateStr"
                        if (nid !in existingIds) {
                            val title = if (days < 0) "${v.name} $docType EXPIRED" else "${v.name} $docType Expiring in $days days"
                            val msg = "${v.registrationNumber}: $docType due on $dateStr"
                            db.notificationDao().upsert(NotificationEntity(nid, accountId, title, msg, "VEHICLE_EXPIRY", v.id))
                            NotificationHelper.showSystemNotification(context, NotificationHelper.CHANNEL_EXPIRIES, nid.hashCode(), title, msg)
                        }
                    }
                }
            }

            // Daily summary notification
            if (includeSummary) {
                val sumId = "NOTIF-SUM-$today"
                if (sumId !in existingIds) {
                    val todayCount = bookings.count { it.journeyDate == today }
                    val pendingAmt = bookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingAmount }
                    val title = "MG TRAVELS Daily Summary ($today)"
                    val msg = "$todayCount journey(s) today • Pending collections: ${DateTimeUtils.formatInr(pendingAmt)}"
                    db.notificationDao().upsert(NotificationEntity(sumId, accountId, title, msg, "SUMMARY"))
                    NotificationHelper.showSystemNotification(context, NotificationHelper.CHANNEL_SUMMARY, sumId.hashCode(), title, msg)
                }
            }
        }
    }
}
