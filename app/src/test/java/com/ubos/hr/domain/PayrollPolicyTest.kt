package com.ubos.hr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * Owner-approved Phase 1 policies, tested as pure JVM logic:
 *  - no-attendance payroll requires manual attendance verification and approval;
 *  - mid-month exit prorates salary through the last working date.
 */
class PayrollPolicyTest {

    private fun rule(verified: Boolean = true) = RulePack(
        id = "TEST", jurisdiction = "MH", version = "1", effectiveFrom = "2026-01-01",
        pfRate = BigDecimal("0.12"), pfWageCeiling = BigDecimal("15000"),
        esiEmployeeRate = BigDecimal("0.0075"), esiEmployerRate = BigDecimal("0.0325"),
        ptSlabs = listOf(PtSlab(Money.ZERO, BigDecimal("10000"), Money.ZERO),
            PtSlab(BigDecimal("10000"), null, BigDecimal("200"))),
        lwfAnnual = BigDecimal("72"), tdsRate = BigDecimal("0.05"),
        verified = verified, approvedBy = "legal-reviewer", sourceRef = "official notification",
    )

    // ---- Mid-month exit: owner-approved proration through the last working date ----

    @Test
    fun exit_on_first_day_of_month_keeps_one_eligible_day() {
        val c = PayrollCalendar.of("2026-12", "2024-01-15", "2026-12-01")
        assertEquals(1, c.eligibleDays)
        assertTrue(c.exitedMidMonth)
    }

    @Test
    fun exit_mid_month_caps_eligible_days_through_last_working_date() {
        val c = PayrollCalendar.of("2026-12", "2024-01-15", "2026-12-15")
        assertEquals(15, c.eligibleDays)
        assertTrue(c.exitedMidMonth)
        val resolved = PayrollCalendar.resolvePaidDays(BigDecimal("31"), c)
        assertEquals(BigDecimal("15.00"), resolved.exactDays)
        assertTrue("PAID_DAYS_CAPPED_TO_ELIGIBLE" in resolved.warnings)
        assertTrue("EXITED_MID_PERIOD" in resolved.warnings)
    }

    @Test
    fun exit_on_last_day_is_a_full_month() {
        val c = PayrollCalendar.of("2026-12", "2024-01-15", "2026-12-31")
        assertEquals(31, c.eligibleDays)
        assertFalse(c.exitedMidMonth)
    }

    @Test
    fun exit_during_leap_february_uses_actual_month_length() {
        assertEquals(29, PayrollCalendar.daysInMonth("2024-02"))
        assertEquals(15, PayrollCalendar.of("2024-02", "2024-01-01", "2024-02-15").eligibleDays)
        assertEquals(29, PayrollCalendar.of("2024-02", "2024-01-01", "2024-02-29").eligibleDays)
    }

    @Test
    fun join_and_exit_in_the_same_period_returns_the_exact_window() {
        // 5 Dec through 10 Dec inclusive = 6 days
        val c = PayrollCalendar.of("2026-12", "2026-12-05", "2026-12-10")
        assertEquals(6, c.eligibleDays)
        assertTrue(c.joinedMidMonth)
        assertTrue(c.exitedMidMonth)
    }

    @Test
    fun employee_who_exited_before_the_period_has_no_eligible_days() {
        assertEquals(0, PayrollCalendar.of("2026-12", "2024-01-01", "2026-11-30").eligibleDays)
    }

    @Test
    fun employee_not_yet_joined_has_no_eligible_days() {
        assertEquals(0, PayrollCalendar.of("2026-12", "2027-01-01").eligibleDays)
    }

    @Test
    fun salary_prorates_consistently_through_the_last_working_date() {
        val c = PayrollCalendar.of("2026-12", "2024-01-01", "2026-12-10")
        val resolved = PayrollCalendar.resolvePaidDays(BigDecimal("31"), c)
        val result = PayrollEngine.calculate(PayrollInput(
            employeeId = 1, employeeCode = "E1", basic = BigDecimal("31000"),
            paidDays = resolved.wholeDays, paidDaysExact = resolved.exactDays,
            denominatorDays = c.daysInMonth, rule = rule()))
        // 31000 / 31 * 10 = 10000.00
        assertEquals(BigDecimal("10000.00"), result.basicProrated)
    }

    // ---- No-attendance policy: missing data must be distinguishable from zero paid days ----

    @Test
    fun missing_attendance_is_classified_separately_from_zero_paid_days() {
        val missing = AttendanceExceptionPolicy.classify(
            AttendanceSnapshot(hasRecords = false, paidDays = BigDecimal("0")))
        val zero = AttendanceExceptionPolicy.classify(
            AttendanceSnapshot(hasRecords = true, paidDays = BigDecimal("0")))
        val present = AttendanceExceptionPolicy.classify(
            AttendanceSnapshot(hasRecords = true, paidDays = BigDecimal("21.5")))

        assertEquals(AttendanceState.MISSING, missing)
        assertEquals(AttendanceState.ZERO_PAID, zero)
        assertEquals(AttendanceState.PRESENT, present)
        assertTrue(AttendanceExceptionPolicy.requiresVerification(missing))
        assertFalse(AttendanceExceptionPolicy.requiresVerification(zero))
        assertFalse(AttendanceExceptionPolicy.requiresVerification(present))
    }

    @Test
    fun warnings_distinguish_missing_attendance_from_zero_paid_days() {
        assertEquals(AttendanceExceptionPolicy.WARN_MISSING,
            AttendanceExceptionPolicy.warningFor(AttendanceState.MISSING))
        assertEquals(AttendanceExceptionPolicy.WARN_ZERO_PAID,
            AttendanceExceptionPolicy.warningFor(AttendanceState.ZERO_PAID))
        assertNull(AttendanceExceptionPolicy.warningFor(AttendanceState.PRESENT))
    }

    @Test
    fun open_exceptions_block_finalization_and_require_approval_permission() {
        assertTrue(AttendanceExceptionPolicy.blocksFinalization(1))
        assertFalse(AttendanceExceptionPolicy.blocksFinalization(0))
        assertTrue(AttendanceExceptionPolicy.canResolve(hasApprovalPermission = true))
        assertFalse(AttendanceExceptionPolicy.canResolve(hasApprovalPermission = false))
    }

    @Test
    fun a_partial_attendance_month_is_still_present_data() {
        val state = AttendanceExceptionPolicy.classify(
            AttendanceSnapshot(hasRecords = true, paidDays = BigDecimal("3.5")))
        assertEquals(AttendanceState.PRESENT, state)
    }
}
