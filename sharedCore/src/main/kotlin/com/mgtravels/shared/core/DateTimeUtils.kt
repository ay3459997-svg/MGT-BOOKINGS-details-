package com.mgtravels.shared.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateTimeUtils {
    private fun dateFormat() = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).apply { isLenient = false }
    private fun time12Format() = SimpleDateFormat("hh:mm a", Locale.ENGLISH)
    private fun dateTime12Format() = SimpleDateFormat("dd-MM-yyyy hh:mm a", Locale.ENGLISH).apply { isLenient = false }
    private fun isoFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ENGLISH)

    fun todayDateString(): String = dateFormat().format(Date())

    fun tomorrowDateString(): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return dateFormat().format(cal.time)
    }

    fun currentTime12String(): String = time12Format().format(Date()).uppercase(Locale.ENGLISH)

    fun formatDate(millis: Long): String = dateFormat().format(Date(millis))

    fun formatTime12(millis: Long): String = time12Format().format(Date(millis)).uppercase(Locale.ENGLISH)

    fun formatDateTime12(millis: Long): String =
        if (millis <= 0L) "Never" else dateTime12Format().format(Date(millis)).uppercase(Locale.ENGLISH)

    fun formatIso(millis: Long): String = isoFormat().format(Date(millis))

    fun parseDateOrNull(ddMmYyyy: String): Date? = runCatching {
        dateFormat().parse(ddMmYyyy.trim())
    }.getOrNull()

    fun parseDateTime12OrNull(ddMmYyyy: String, hhMmAmPm: String): Date? {
        val d = ddMmYyyy.trim()
        val t = hhMmAmPm.trim().ifBlank { "09:00 AM" }
        return runCatching {
            dateTime12Format().parse("$d $t")
        }.getOrNull() ?: parseDateOrNull(d)
    }

    fun isValidDate(ddMmYyyy: String): Boolean = parseDateOrNull(ddMmYyyy) != null

    fun daysUntil(ddMmYyyy: String, nowMillis: Long = System.currentTimeMillis()): Int? {
        val target = parseDateOrNull(ddMmYyyy) ?: return null
        val today = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val diff = target.time - today
        return kotlin.math.floor(diff / (1000.0 * 60.0 * 60.0 * 24.0)).toInt()
    }

    fun millisUntilDateTime(
        ddMmYyyy: String,
        hhMmAmPm: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        val target = parseDateTime12OrNull(ddMmYyyy, hhMmAmPm) ?: return null
        return target.time - nowMillis
    }

    fun yearAndMonthFolderParts(ddMmYyyy: String): Pair<String, String> {
        val d = parseDateOrNull(ddMmYyyy) ?: Date()
        val year = SimpleDateFormat("yyyy", Locale.ENGLISH).format(d)
        val monthName = SimpleDateFormat("MMMM", Locale.ENGLISH).format(d)
        return year to monthName
    }

    fun weekRangeBounds(referenceDateStr: String): Pair<Date, Date> {
        val ref = parseDateOrNull(referenceDateStr) ?: Date()
        val cal = Calendar.getInstance().apply {
            time = ref
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.time
        cal.add(Calendar.DAY_OF_YEAR, 6)
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        val end = cal.time
        return start to end
    }

    fun monthYearKey(ddMmYyyy: String): String {
        val d = parseDateOrNull(ddMmYyyy) ?: Date()
        return SimpleDateFormat("MM-yyyy", Locale.ENGLISH).format(d)
    }

    fun yearKey(ddMmYyyy: String): String {
        val d = parseDateOrNull(ddMmYyyy) ?: Date()
        return SimpleDateFormat("yyyy", Locale.ENGLISH).format(d)
    }

    fun formatInr(amount: Double): String {
        val isNeg = amount < 0
        val absVal = kotlin.math.abs(amount)
        val formatted = if (absVal % 1.0 == 0.0) {
            formatIndianInteger(absVal.toLong())
        } else {
            val rounded = kotlin.math.round(absVal * 100.0).toLong()
            val intPart = rounded / 100
            val decPart = (rounded % 100).toString().padStart(2, '0').trimEnd('0')
            if (decPart.isEmpty()) formatIndianInteger(intPart) else "${formatIndianInteger(intPart)}.$decPart"
        }
        return if (isNeg) "-₹$formatted" else "₹$formatted"
    }

    fun formatInrExact(amount: Double): String {
        val isNeg = amount < 0
        val absVal = kotlin.math.abs(amount)
        val rounded = kotlin.math.round(absVal * 100.0).toLong()
        val intPart = rounded / 100
        val decPart = (rounded % 100).toString().padStart(2, '0')
        val formatted = "${formatIndianInteger(intPart)}.$decPart"
        return if (isNeg) "-₹$formatted" else "₹$formatted"
    }

    private fun formatIndianInteger(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val lastThree = s.takeLast(3)
        val rest = s.dropLast(3)
        val sb = StringBuilder()
        var i = rest.length
        while (i > 0) {
            val start = (i - 2).coerceAtLeast(0)
            if (sb.isNotEmpty()) sb.insert(0, ',')
            sb.insert(0, rest.substring(start, i))
            i = start
        }
        return "$sb,$lastThree"
    }
}
