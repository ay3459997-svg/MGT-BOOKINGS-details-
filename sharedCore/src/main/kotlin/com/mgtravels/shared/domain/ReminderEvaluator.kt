package com.mgtravels.shared.domain

import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.model.BookingRecord
import com.mgtravels.shared.model.DriverRecord
import com.mgtravels.shared.model.NotificationRecord
import com.mgtravels.shared.model.VehicleRecord

object ReminderEvaluator {

    fun evaluateReminders(
        accountId: String,
        bookings: List<BookingRecord>,
        drivers: List<DriverRecord>,
        vehicles: List<VehicleRecord>,
        existingNotificationIds: Set<String>,
        reminderHoursBefore: Int = 2,
        expiryThresholdDays: Int = 15,
        includeSummary: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NotificationRecord> {
        val out = mutableListOf<NotificationRecord>()
        val seen = existingNotificationIds.toMutableSet()
        val today = DateTimeUtils.formatDate(nowMillis)
        val leadWindowMillis = reminderHoursBefore.coerceIn(1, 72) * 60L * 60L * 1000L

        bookings.filter { !it.isDeleted && it.bookingStatus != "Cancelled" }.forEach { b ->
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
                        out += NotificationRecord(nid, accountId, title, msg, "JOURNEY", b.id, createdAt = nowMillis)
                    }
                } else {
                    val days = DateTimeUtils.daysUntil(b.journeyDate, nowMillis)
                    if (days != null && days in 0..1) {
                        val nid = "NOTIF-JRN-${b.id}-${b.journeyDate}"
                        if (nid !in seen) {
                            seen += nid
                            val dayTag = if (days == 0) "Today" else "Tomorrow"
                            val title = "Upcoming Booking ($dayTag): ${b.bookingCode}"
                            val msg = "${b.customerName} • ${b.journeyDate} ${b.pickupTime} • ${b.pickupAddress} → ${b.destinationAddress}"
                            out += NotificationRecord(nid, accountId, title, msg, "JOURNEY", b.id, createdAt = nowMillis)
                        }
                    }
                }
            }

            if (b.remainingAmount > 0.01) {
                val days = DateTimeUtils.daysUntil(b.journeyDate, nowMillis)
                if (days == null || days <= 0) {
                    val nid = "NOTIF-PAY-${b.id}-$today"
                    if (nid !in seen) {
                        seen += nid
                        val title = "Payment Due: ${b.bookingCode}"
                        val msg = "${b.customerName} owes ${DateTimeUtils.formatInr(b.remainingAmount)} (${b.paymentStatus})"
                        out += NotificationRecord(nid, accountId, title, msg, "PAYMENT", b.id, createdAt = nowMillis)
                    }
                }
            }
        }

        drivers.filter { !it.isArchived }.forEach { d ->
            val days = DateTimeUtils.daysUntil(d.licenceExpiryDate, nowMillis)
            if (days != null && days <= expiryThresholdDays) {
                val nid = "NOTIF-DL-${d.id}-${d.licenceExpiryDate}"
                if (nid !in seen) {
                    seen += nid
                    val title = if (days < 0) "Driver Licence EXPIRED: ${d.name}" else "Driver Licence Expiring in $days days"
                    val msg = "${d.name} (${d.licenceNumber}) expires on ${d.licenceExpiryDate}"
                    out += NotificationRecord(nid, accountId, title, msg, "LICENCE_EXPIRY", d.id, createdAt = nowMillis)
                }
            }
        }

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
                        out += NotificationRecord(nid, accountId, title, msg, "VEHICLE_EXPIRY", v.id, createdAt = nowMillis)
                    }
                }
            }
        }

        if (includeSummary) {
            val sumId = "NOTIF-SUM-$today"
            if (sumId !in seen) {
                seen += sumId
                val activeToday = bookings.filter { !it.isDeleted && it.bookingStatus != "Cancelled" }
                val todayCount = activeToday.count { it.journeyDate == today }
                val pendingAmt = activeToday.sumOf { it.remainingAmount }
                val title = "MG TRAVELS Daily Summary ($today)"
                val msg = "$todayCount booking(s) today • Pending payments: ${DateTimeUtils.formatInr(pendingAmt)}"
                out += NotificationRecord(sumId, accountId, title, msg, "SUMMARY", createdAt = nowMillis)
            }
        }

        return out
    }
}
