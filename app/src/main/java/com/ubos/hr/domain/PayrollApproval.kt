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
)

data class ResolvedPaidDays(
    val exactDays: BigDecimal,
    val wholeDays: Int,
    val warnings: List<String>,
)

/**
 * Calendar and paid-day resolution for a payroll period.
 *
 * Joining mid-month caps payable days at the eligible days. An exit date is not
 * modelled by the current employee master, so mid-month exits are an OPEN
 * AMBIGUITY that needs an owner-defined policy; nothing is silently assumed.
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

    fun of(period: String, hireDate: String? = null): PeriodCalendar {
        val days = daysInMonth(period)
        if (hireDate.isNullOrBlank() || !Regex("\\d{4}-\\d{2}-\\d{2}").matches(hireDate)) {
            return PeriodCalendar(period, days, days, false)
        }
        val hireYear = hireDate.substring(0, 4).toInt()
        val hireMonth = hireDate.substring(5, 7).toInt()
        val hireDay = hireDate.substring(8, 10).toInt()
        val pYear = period.substring(0, 4).toInt()
        val pMonth = period.substring(5, 7).toInt()
        val eligible = when {
            hireYear > pYear || (hireYear == pYear && hireMonth > pMonth) -> 0
            hireYear == pYear && hireMonth == pMonth -> (days - hireDay + 1).coerceAtLeast(0)
            else -> days
        }
        return PeriodCalendar(period, days, eligible, eligible in 1 until days)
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
        // Normalise the scale so equal amounts compare equal regardless of the branch taken.
        exact = exact.setScale(2, RoundingMode.HALF_UP)
        return ResolvedPaidDays(exact, exact.toInt(), warnings)
    }
}
