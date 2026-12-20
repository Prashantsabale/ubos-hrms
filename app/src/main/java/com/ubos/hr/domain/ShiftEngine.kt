package com.ubos.hr.domain

import java.util.Calendar
import java.util.TimeZone

data class Punch(val id: Long, val employeeId: Long, val epochMillis: Long, val source: String = "MANUAL")

data class ShiftPolicy(
    val code: String = "GEN",
    val startMinute: Int = 9 * 60,
    val endMinute: Int = 18 * 60,
    val graceMinutes: Int = 15,
    val halfDayMinutes: Int = 240,
    val fullDayMinutes: Int = 480,
    val otAfterMinutes: Int = 480,
    val weeklyOffDays: Set<Int> = setOf(Calendar.SUNDAY),
    val holidays: Set<String> = emptySet(),
    val crossMidnight: Boolean = false,
    val roundingMinutes: Int = 15,
    val breakMinutes: Int = 0,
    val otCapMinutes: Int = 180,
)

data class DayOverlay(val type: String, val paid: Boolean = true)

data class AttendanceResult(
    val day: String,
    val status: String,
    val firstIn: String = "",
    val lastOut: String = "",
    val lateMinutes: Int = 0,
    val earlyExitMinutes: Int = 0,
    val workedMinutes: Int = 0,
    val otMinutes: Int = 0,
    val paidDays: Double = 0.0,
    val flags: List<String> = emptyList(),
)

/** Deterministic first-in/last-out attendance engine with policy evaluation and audit flags. */
object ShiftEngine {
    private fun minuteOfDay(epochMillis: Long, tz: TimeZone): Int {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = epochMillis
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    private fun dayOfWeek(day: String, tz: TimeZone): Int {
        val parts = day.split("-")
        val c = Calendar.getInstance(tz)
        c.clear()
        c.set(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt())
        return c.get(Calendar.DAY_OF_WEEK)
    }

    private fun hhmm(minute: Int): String {
        val m = ((minute % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    fun evaluate(
        day: String,
        punches: List<Punch>,
        policy: ShiftPolicy,
        overlay: DayOverlay? = null,
        tz: TimeZone = TimeZone.getDefault(),
    ): AttendanceResult {
        val flags = mutableListOf<String>()
        // Duplicate punches (same employee, same millisecond, same source) are ignored and flagged.
        val unique = punches.distinctBy { Triple(it.employeeId, it.epochMillis, it.source) }
        if (unique.size != punches.size) flags.add("DUPLICATE_PUNCH")
        if (unique.isEmpty() && overlay == null) {
            return AttendanceResult(day, "ABSENT", flags = flags + "NO_PUNCH")
        }
        if (overlay?.type == "HOLIDAY") return AttendanceResult(day, "HOLIDAY", paidDays = 1.0, flags = flags)
        if (overlay?.type == "LEAVE") {
            return AttendanceResult(day, "LEAVE", paidDays = if (overlay.paid) 1.0 else 0.0, flags = flags)
        }
        if (overlay?.type == "WFH") return AttendanceResult(day, "WFH", paidDays = 1.0, flags = flags)
        if (overlay?.type == "WOFF") {
            val status = if (unique.size >= 2) "WOFF_WORKED" else "WEEKLY_OFF"
            val worked = if (unique.size >= 2) rawWorked(unique, policy, tz) else 0
            return AttendanceResult(day, status, workedMinutes = worked,
                otMinutes = otMinutes(worked, policy), paidDays = 1.0,
                flags = flags + if (worked > 0) listOf("WOFF_WORKED") else emptyList())
        }
        if (day in policy.holidays) return AttendanceResult(day, "HOLIDAY", paidDays = 1.0, flags = flags + "HOLIDAY")
        if (dayOfWeek(day, tz) in policy.weeklyOffDays) {
            return AttendanceResult(day, "WEEKLY_OFF", paidDays = 1.0, flags = flags + "WEEKLY_OFF")
        }
        if (unique.isEmpty()) return AttendanceResult(day, "MISSING_PUNCH", flags = flags + "NO_PUNCH")
        if (unique.size == 1) return AttendanceResult(day, "MISSING_PUNCH",
            firstIn = hhmm(minuteOfDay(unique.first().epochMillis, tz)), flags = flags + "SINGLE_PUNCH")

        val ordered = unique.sortedBy { it.epochMillis }
        val first = ordered.first().epochMillis
        val last = ordered.last().epochMillis
        for (i in 1 until ordered.size) {
            if (ordered[i].epochMillis < ordered[i - 1].epochMillis) flags.add("OUT_OF_ORDER")
        }
        val firstMinute = minuteOfDay(first, tz)
        val lastMinute = minuteOfDay(last, tz)
        val startMinute = policy.startMinute
        var endMinute = policy.endMinute
        if (policy.crossMidnight && endMinute <= startMinute) endMinute += 1440
        var lastAdjusted = lastMinute
        if (policy.crossMidnight && lastMinute < startMinute) lastAdjusted += 1440

        val late = maxOf(0, firstMinute - (startMinute + policy.graceMinutes))
        val early = maxOf(0, (endMinute - policy.graceMinutes) - lastAdjusted)
        var worked = maxOf(0, lastAdjusted - firstMinute - policy.breakMinutes)
        val rounded = policy.roundingMinutes
        if (rounded > 1) worked = (worked / rounded) * rounded
        val status = when {
            worked >= policy.fullDayMinutes -> "FULL_DAY"
            worked >= policy.halfDayMinutes -> "HALF_DAY"
            else -> "SHORT_HOURS"
        }
        if (late > policy.graceMinutes) flags.add("LATE")
        if (early > policy.graceMinutes) flags.add("EARLY_EXIT")
        if (status != "FULL_DAY") flags.add("SHORT_HOURS")
        val paid = when (status) {
            "FULL_DAY" -> 1.0
            "HALF_DAY" -> 0.5
            else -> 0.0
        }
        return AttendanceResult(day, status, hhmm(firstMinute), hhmm(lastMinute), late, early, worked,
            otMinutes(worked, policy), paid, flags.distinct())
    }

    private fun rawWorked(punches: List<Punch>, policy: ShiftPolicy, tz: TimeZone): Int {
        if (punches.size < 2) return 0
        val s = punches.minBy { it.epochMillis }.epochMillis
        val e = punches.maxBy { it.epochMillis }.epochMillis
        return maxOf(0, ((e - s) / 60000).toInt() - policy.breakMinutes)
    }

    private fun otMinutes(worked: Int, policy: ShiftPolicy): Int =
        minOf(maxOf(0, worked - policy.otAfterMinutes), policy.otCapMinutes)
}
