package com.ubos.hr.domain

import com.ubos.hr.data.jsonToPayrollResult
import com.ubos.hr.data.payrollResultToJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * Executed JVM tests for the payroll defects corrected in Phase 1:
 * half-day proration, period/joining calendar, approval lifecycle policy and
 * lossless result persistence. Database-backed run/finalize tests are
 * instrumentation tests (BLOCKED on this host: no device/emulator).
 */
class PayrollIntegrityTest {

    private fun rule(verified: Boolean = true) = RulePack(
        id = "TEST", jurisdiction = "MH", version = "1", effectiveFrom = "2026-01-01",
        pfRate = BigDecimal("0.12"), pfWageCeiling = BigDecimal("15000"),
        esiEmployeeRate = BigDecimal("0.0075"), esiEmployerRate = BigDecimal("0.0325"),
        ptSlabs = listOf(PtSlab(Money.ZERO, BigDecimal("10000"), Money.ZERO),
            PtSlab(BigDecimal("10000"), null, BigDecimal("200"))),
        lwfAnnual = BigDecimal("72"), tdsRate = BigDecimal("0.05"),
        verified = verified, approvedBy = "legal-reviewer", sourceRef = "official notification",
    )

    @Test
    fun half_day_paid_days_are_preserved_in_proration() {
        val input = PayrollInput(employeeId = 1, employeeCode = "E1", basic = BigDecimal("31000"),
            paidDays = 15, paidDaysExact = BigDecimal("15.5"), denominatorDays = 31, rule = rule())
        val result = PayrollEngine.calculate(input)
        // 31000 / 31 * 15.5 = 15500.00 exactly
        assertEquals(BigDecimal("15500.00"), result.basicProrated)
    }

    @Test
    fun integer_paid_days_remain_backward_compatible() {
        val input = PayrollInput(employeeId = 1, employeeCode = "E1", basic = BigDecimal("31000"),
            paidDays = 15, denominatorDays = 31, rule = rule())
        assertEquals(BigDecimal("15000.00"), PayrollEngine.calculate(input).basicProrated)
    }

    @Test
    fun payroll_calendar_handles_leap_year_and_mid_month_joining() {
        assertEquals(29, PayrollCalendar.daysInMonth("2024-02"))
        assertEquals(31, PayrollCalendar.daysInMonth("2026-12"))
        val joined = PayrollCalendar.of("2026-12", "2026-12-15")
        assertEquals(17, joined.eligibleDays)
        assertTrue(joined.joinedMidMonth)
        val future = PayrollCalendar.of("2026-12", "2027-01-05")
        assertEquals(0, future.eligibleDays)
        val full = PayrollCalendar.of("2026-12", "2024-01-15")
        assertEquals(31, full.eligibleDays)
        assertFalse(full.joinedMidMonth)
    }

    @Test
    fun resolve_paid_days_caps_to_eligible_and_keeps_half_days() {
        val calendar = PeriodCalendar("2026-12", 31, 17, joinedMidMonth = true)
        val capped = PayrollCalendar.resolvePaidDays(BigDecimal("20.5"), calendar)
        assertEquals(BigDecimal("17.00"), capped.exactDays)
        assertEquals(17, capped.wholeDays)
        assertTrue("PAID_DAYS_CAPPED_TO_ELIGIBLE" in capped.warnings)
        assertTrue("JOINED_MID_PERIOD" in capped.warnings)

        val half = PayrollCalendar.resolvePaidDays(BigDecimal("0.5"), calendar)
        assertEquals(BigDecimal("0.50"), half.exactDays)
        assertEquals(0, half.wholeDays)

        val negative = PayrollCalendar.resolvePaidDays(BigDecimal("-2"), calendar)
        assertEquals(BigDecimal("0.00"), negative.exactDays)
        assertTrue("NEGATIVE_PAID_DAYS" in negative.warnings)
    }

    @Test
    fun approval_requires_distinct_maker_and_checker() {
        assertFalse(PayrollApproval.canApprove("Prashant Sabale", "Prashant Sabale"))
        assertFalse(PayrollApproval.canApprove("", "Finance"))
        assertTrue(PayrollApproval.canApprove("Prashant Sabale", "Finance Controller"))
        assertFalse(PayrollApproval.canFinalize(PayrollApproval.DRAFT, "A", "B"))
        assertFalse(PayrollApproval.canFinalize(PayrollApproval.APPROVED, "A", ""))
        assertFalse(PayrollApproval.canFinalize(PayrollApproval.APPROVED, "A", "A"))
        assertTrue(PayrollApproval.canFinalize(PayrollApproval.APPROVED, "A", "B"))
        assertTrue(PayrollApproval.isImmutable(PayrollApproval.FINALIZED))
        assertFalse(PayrollApproval.isImmutable(PayrollApproval.APPROVED))
    }

    @Test
    fun smart_audit_uses_persisted_checker_and_bank_advice_total() {
        val input = PayrollInput(employeeId = 1, employeeCode = "E1", basic = BigDecimal("30000"),
            paidDays = 31, denominatorDays = 31, bankAccount = "ACCT-1", rule = rule())
        val result = PayrollEngine.calculate(input)
        val base = BatchContext(results = listOf(result),
            employees = listOf(EmployeeAuditRef(1, "E1", "ACCT-1", "B1", "MH", true)),
            rulePack = rule(), approvedRosterSize = 1, maker = "maker", checker = "checker",
            bankAdviceTotal = result.net, auditLogCount = 3)

        val passed = SmartAudit.run(base).associateBy { it.check.code }
        assertTrue(passed.getValue("AUD-15").passed)
        assertTrue(passed.getValue("AUD-17").passed)

        val noChecker = SmartAudit.run(base.copy(checker = "")).associateBy { it.check.code }
        assertFalse(noChecker.getValue("AUD-15").passed)

        val wrongAdvice = SmartAudit.run(base.copy(bankAdviceTotal = Money.ZERO)).associateBy { it.check.code }
        assertFalse(wrongAdvice.getValue("AUD-17").passed)

        val unverified = SmartAudit.run(base.copy(rulePack = rule(verified = false))).associateBy { it.check.code }
        assertFalse(unverified.getValue("AUD-14").passed)
    }

    @Test
    fun payroll_result_json_roundtrip_preserves_full_breakdown() {
        val original = PayrollResult(
            employeeId = 7, employeeCode = "E7",
            basicProrated = BigDecimal("100.00"), hraProrated = BigDecimal("20.00"),
            conveyanceProrated = BigDecimal("5.00"), specialProrated = BigDecimal("3.00"),
            incentive = BigDecimal("2.00"), arrears = BigDecimal("1.00"),
            gross = BigDecimal("131.00"), lwpDeduction = BigDecimal("4.00"),
            otAmount = BigDecimal("6.00"), pfEmployee = BigDecimal("12.00"),
            pfEmployer = BigDecimal("12.00"), esiEmployee = BigDecimal("1.00"),
            esiEmployer = BigDecimal("2.00"), professionalTax = BigDecimal("200.00"),
            lwf = BigDecimal("6.00"), tds = BigDecimal("7.00"), loanRecovery = BigDecimal("8.00"),
            totalDeductions = BigDecimal("238.00"), net = BigDecimal("-107.00"),
            employerCost = BigDecimal("145.00"), warnings = listOf("RULE_PACK_UNVERIFIED", "NO_ATTENDANCE"),
            formulaVersion = "1.0")
        val restored = jsonToPayrollResult(payrollResultToJson(original))
        assertEquals(original, restored)
    }
}
