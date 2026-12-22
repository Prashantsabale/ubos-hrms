package com.ubos.hr.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

/**
 * Payroll lifecycle policy. A run is created as DRAFT by a maker, approved by a
 * different checker, and only an APPROVED run may be finalized. Finalized runs
 * are immutable; reversal requires a separate controlled process.
 */
object PayrollApproval {
    const val DRAFT = "DRAFT"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
    const val FINALIZED = "FINALIZED"

    fun canApprove(maker: String, actor: String): Boolean =
        maker.isNotBlank() && actor.isNotBlank() && maker != actor

    fun canFinalize(status: String, maker: String, checker: String): Boolean =
        status == APPROVED && checker.isNotBlank() && maker.isNotBlank() && maker != checker

    fun isImmutable(status: String): Boolean = status == FINALIZED
}

data class PeriodCalendar(
    val period: String,
    val daysInMonth: Int,
    val eligibleDays: Int,
    val joinedMidMonth: Boolean,
    val exitedMidMonth: Boolean = false,
)

data class ResolvedPaidDays(
    val exactDays: BigDecimal,
    val wholeDays: Int,
    val warnings: List<String>,
)

/**
 * Calendar and paid-day resolution for a payroll period.
 *
 * Joining and last working date both cap payable days to the eligible window
 * inside the period. Owner-approved policy: salary is prorated through the
 * employee's last working date using the calendar-day convention already used
 * by the payroll engine (denominator = days in month).
 */
object PayrollCalendar {
    private val PERIOD = Regex("\\d{4}-\\d{2}")

    fun daysInMonth(period: String): Int {
        require(PERIOD.matches(period)) { "Period must be YYYY-MM" }
        val year = period.substring(0, 4).toInt()
        val month = period.substring(5, 7).toInt()
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, 1)
        return c.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

    /**
     * Eligible calendar days for [period], bounded by the joining date and the
     * owner-approved last working date. Both bounds are inclusive.
     */
    fun of(period: String, hireDate: String? = null, exitDate: String? = null): PeriodCalendar {
        val days = daysInMonth(period)
        val pYear = period.substring(0, 4).toInt()
        val pMonth = period.substring(5, 7).toInt()

        fun parse(date: String?): Triple<Int, Int, Int>? =
            date?.takeIf { DATE.matches(it) }?.let {
                Triple(it.substring(0, 4).toInt(), it.substring(5, 7).toInt(), it.substring(8, 10).toInt())
            }

        val hire = parse(hireDate)
        val exit = parse(exitDate)
        val startDay = when {
            hire == null -> 1
            hire.first > pYear || (hire.first == pYear && hire.second > pMonth) -> 0
            hire.first == pYear && hire.second == pMonth -> hire.third
            else -> 1
        }
        val endDay = when {
            exit == null -> days
            exit.first < pYear || (exit.first == pYear && exit.second < pMonth) -> 0
            exit.first == pYear && exit.second == pMonth -> exit.third.coerceAtMost(days)
            else -> days
        }
        val eligible = if (startDay == 0 || endDay == 0 || endDay < startDay) 0
                       else endDay - startDay + 1
        return PeriodCalendar(
            period = period,
            daysInMonth = days,
            eligibleDays = eligible,
            joinedMidMonth = startDay > 1,
            exitedMidMonth = exit != null && endDay in 1 until days,
        )
    }

    fun resolvePaidDays(paidDays: BigDecimal, calendar: PeriodCalendar): ResolvedPaidDays {
        val warnings = mutableListOf<String>()
        var exact = paidDays.setScale(2, RoundingMode.HALF_UP)
        if (exact < BigDecimal.ZERO) {
            warnings.add("NEGATIVE_PAID_DAYS")
            exact = BigDecimal.ZERO
        }
        if (exact > BigDecimal(calendar.eligibleDays)) {
            warnings.add("PAID_DAYS_CAPPED_TO_ELIGIBLE")
            exact = BigDecimal(calendar.eligibleDays)
        }
        if (exact.compareTo(BigDecimal(calendar.daysInMonth)) > 0) {
            warnings.add("PAID_DAYS_EXCEED_DENOMINATOR")
        }
        if (calendar.joinedMidMonth) warnings.add("JOINED_MID_PERIOD")
        if (calendar.exitedMidMonth) warnings.add("EXITED_MID_PERIOD")
        // Normalise the scale so equal amounts compare equal regardless of the branch taken.
        exact = exact.setScale(2, RoundingMode.HALF_UP)
        return ResolvedPaidDays(exact, exact.toInt(), warnings)
    }
}
