package com.example.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.core.AppLanguage
import com.example.core.DateTimeUtils
import com.example.data.local.BookingEntity
import java.net.URLEncoder

object WhatsAppHelper {

    fun formatIndianPhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 10 -> "91$digits"
            digits.startsWith("0") && digits.length == 11 -> "91${digits.drop(1)}"
            else -> digits
        }
    }

    fun buildCustomerConfirmationMessage(b: BookingEntity, lang: AppLanguage): String =
        if (lang == AppLanguage.HI) {
            """
            *MG TRAVELS — बुकिंग की पुष्टि* ✅
            बुकिंग आईडी: *${b.bookingCode}*
            यात्री: ${b.customerName}
            यात्रा तिथि: ${b.journeyDate} (${b.pickupTime})
            पिकअप: ${b.pickupAddress}
            गंतव्य: ${b.destinationAddress}
            वाहन: ${b.vehicleName.ifBlank { "जल्द आवंटित" }} (${b.vehicleNumber})
            ड्राइवर: ${b.driverName.ifBlank { "जल्द आवंटित" }} (${b.driverPhone})
            कुल राशि: ${DateTimeUtils.formatInr(b.totalAmount)}
            अग्रिम भुगतान: ${DateTimeUtils.formatInr(b.advancePayment)}
            शेष राशि: ${DateTimeUtils.formatInr(b.remainingAmount)}
            MG TRAVELS चुनने के लिए धन्यवाद!
            """.trimIndent()
        } else {
            """
            *MG TRAVELS — Booking Confirmation* ✅
            Booking ID: *${b.bookingCode}*
            Customer: ${b.customerName}
            Journey: ${b.journeyDate} at ${b.pickupTime} (${b.tripType})
            Pickup: ${b.pickupAddress}
            Destination: ${b.destinationAddress}
            Vehicle: ${b.vehicleName.ifBlank { "Assigning soon" }} (${b.vehicleNumber})
            Driver: ${b.driverName.ifBlank { "Assigning soon" }} (${b.driverPhone})
            Total Fare: ${DateTimeUtils.formatInr(b.totalAmount)}
            Advance Paid: ${DateTimeUtils.formatInr(b.advancePayment)}
            Remaining Balance: ${DateTimeUtils.formatInr(b.remainingAmount)}
            Thank you for choosing MG TRAVELS!
            """.trimIndent()
        }

    fun buildDriverAssignmentMessage(b: BookingEntity, lang: AppLanguage): String =
        if (lang == AppLanguage.HI) {
            """
            *MG TRAVELS — नई यात्रा ड्यूटी* 🚗
            बुकिंग आईडी: *${b.bookingCode}*
            यात्रा तिथि: ${b.journeyDate} (${b.pickupTime})
            ग्राहक का नाम: ${b.customerName}
            ग्राहक मोबाइल: ${b.customerMobile}
            पिकअप पता: ${b.pickupAddress}
            गंतव्य: ${b.destinationAddress}
            वाहन: ${b.vehicleName} (${b.vehicleNumber})
            बाकी भुगतान लेना है: ${DateTimeUtils.formatInr(b.remainingAmount)}
            निर्देश: ${b.specialInstructions.ifBlank { "कोई विशेष निर्देश नहीं" }}
            """.trimIndent()
        } else {
            """
            *MG TRAVELS — Trip Duty Assignment* 🚗
            Booking ID: *${b.bookingCode}*
            Journey: ${b.journeyDate} at ${b.pickupTime} (${b.tripType})
            Customer: ${b.customerName}
            Customer Mobile: ${b.customerMobile}
            Pickup: ${b.pickupAddress}
            Destination: ${b.destinationAddress}
            Vehicle: ${b.vehicleName} (${b.vehicleNumber})
            Balance to Collect: ${DateTimeUtils.formatInr(b.remainingAmount)}
            Notes: ${b.specialInstructions.ifBlank { "None" }}
            """.trimIndent()
        }

    fun buildPaymentReminderMessage(b: BookingEntity, lang: AppLanguage): String =
        if (lang == AppLanguage.HI) {
            """
            *MG TRAVELS — भुगतान अनुस्मारक* 💳
            नमस्ते ${b.customerName} जी,
            बुकिंग *${b.bookingCode}* (${b.journeyDate}) की कुल राशि ${DateTimeUtils.formatInr(b.totalAmount)} में से शेष राशि *${DateTimeUtils.formatInr(b.remainingAmount)}* बकाया है। कृपया भुगतान करें। धन्यवाद!
            """.trimIndent()
        } else {
            """
            *MG TRAVELS — Payment Reminder* 💳
            Dear ${b.customerName},
            For booking *${b.bookingCode}* (${b.journeyDate}: ${b.pickupAddress} → ${b.destinationAddress}), a balance of *${DateTimeUtils.formatInr(b.remainingAmount)}* out of ${DateTimeUtils.formatInr(b.totalAmount)} is pending.
            Kindly arrange payment at your convenience. Thank you!
            """.trimIndent()
        }

    fun openWhatsAppChat(context: Context, rawPhone: String, message: String): Boolean {
        val phone = formatIndianPhone(rawPhone)
        val encoded = URLEncoder.encode(message, "UTF-8")
        val uri = if (phone.isNotBlank()) {
            Uri.parse("https://wa.me/$phone?text=$encoded")
        } else {
            Uri.parse("https://wa.me/?text=$encoded")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openDialer(context: Context, rawPhone: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$rawPhone")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
