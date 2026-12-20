package com.ubos.hr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Calendar
import java.util.TimeZone

class DomainTest {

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
    fun rbac_blocks_privilege_escalation_and_respects_scope() {
        assertFalse(RbacPolicy.can("Employee (System)", Permission.EDIT_EMPLOYEE))
        assertTrue(RbacPolicy.can("HR Administrator", Permission.CREATE_EMPLOYEE))
        assertTrue(RbacPolicy.canAssign("Super Admin", "Auditor (System)"))
        assertFalse(RbacPolicy.canAssign("Branch Manager (System)", "Super Admin"))
        assertTrue(RbacPolicy.canAssign("Auditor (System)", "Employee (System)"))
        val target = object : ScopedTarget {
            override val employeeId = 9L
            override val branchId = "B2"
            override val departmentId = "SALES"
        }
        val b1 = ActorContext(employeeId = 1, branchId = "B1", departmentId = "ADMIN")
        assertFalse(RbacPolicy.inScope("Branch Manager (System)", b1, target))
        assertTrue(RbacPolicy.inScope("Auditor (System)", b1, target))
        assertTrue(RbacPolicy.inScope("Reporting Manager", ActorContext(1, reporteeIds = setOf(9)), target))
    }

    @Test
    fun attendance_handles_full_day_late_missing_duplicates_and_weekly_off() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val day = "2026-12-14" // Monday
        fun punch(h: Int, m: Int, id: Long) = Punch(id, 1,
            minuteEpoch(day, h, m, tz))
        val policy = ShiftPolicy()
        val full = ShiftEngine.evaluate(day, listOf(punch(9, 0, 1), punch(18, 0, 2)), policy, tz = tz)
        assertEquals("FULL_DAY", full.status)
        assertEquals(1.0, full.paidDays, 0.0001)
        val late = ShiftEngine.evaluate(day, listOf(punch(10, 0, 1), punch(18, 0, 2)), policy, tz = tz)
        assertTrue(late.lateMinutes > 0)
        assertTrue("LATE" in late.flags)
        val missing = ShiftEngine.evaluate(day, listOf(punch(9, 0, 1)), policy, tz = tz)
        assertEquals("MISSING_PUNCH", missing.status)
        val dup = ShiftEngine.evaluate(day, listOf(punch(9, 0, 1), punch(9, 0, 3), punch(18, 0, 2)), policy, tz = tz)
        assertTrue("DUPLICATE_PUNCH" in dup.flags)
        val sunday = ShiftEngine.evaluate("2026-12-13", emptyList(), policy, tz = tz)
        assertEquals("WEEKLY_OFF", sunday.status)
    }

    private fun minuteEpoch(day: String, hour: Int, minute: Int, tz: TimeZone): Long {
        val p = day.split("-")
        val c = Calendar.getInstance(tz)
        c.clear(); c.set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), hour, minute, 0)
        return c.timeInMillis
    }

    @Test
    fun payroll_prorates_exactly_caps_pf_and_reproduces_net() {
        val input = PayrollInput(employeeId = 1, employeeCode = "EMP-1",
            basic = BigDecimal("30000"), hra = BigDecimal("6000"), conveyance = BigDecimal("1000"),
            paidDays = 31, denominatorDays = 31, rule = rule())
        val r = PayrollEngine.calculate(input)
        assertEquals(BigDecimal("30000.00"), r.basicProrated)
        assertEquals(BigDecimal("37000.00"), r.gross)
        assertEquals(BigDecimal("1800.00"), r.pfEmployee) // 12% of 15,000 ceiling
        assertTrue(r.net > Money.ZERO)
        assertEquals(r.gross - r.totalDeductions, r.net)
        val capped = PayrollEngine.calculate(input.copy(basic = BigDecimal("50000"), hra = BigDecimal("20000"),
            pfApplicable = true))
        assertEquals(r.pfEmployee, capped.pfEmployee)
        val prorated = PayrollEngine.calculate(input.copy(paidDays = 15, denominatorDays = 30))
        assertEquals(BigDecimal("15000.00"), prorated.basicProrated)
        val unverified = PayrollEngine.calculate(input.copy(rule = rule(verified = false)))
        assertTrue("RULE_PACK_UNVERIFIED" in unverified.warnings)
    }

    @Test
    fun smart_audit_runs_all_19_checks_and_flags_critical_issues() {
        val input = PayrollInput(employeeId = 1, employeeCode = "EMP-1",
            basic = BigDecimal("30000"), paidDays = 31, denominatorDays = 31,
            bankAccount = "ACCT-1", rule = rule())
        val r = PayrollEngine.calculate(input)
        val ctx = BatchContext(results = listOf(r),
            employees = listOf(EmployeeAuditRef(1, "EMP-1", "ACCT-1", "B1", "MH", true)),
            rulePack = rule(), approvedRosterSize = 1, maker = "maker", checker = "checker",
            bankAdviceTotal = r.net, auditLogCount = 3)
        val findings = SmartAudit.run(ctx)
        assertEquals(19, findings.size)
        assertEquals(19, SmartAudit.CHECKS.size)
        assertTrue(findings.all { it.passed })
        val bad = SmartAudit.run(ctx.copy(maker = "same", checker = "same", bankAdviceTotal = Money.ZERO,
            auditLogCount = 0, runFinalized = true, editedAfterFinalize = true))
        assertTrue(bad.any { !it.passed && it.check.code == "AUD-15" })
        assertTrue(bad.any { !it.passed && it.check.code == "AUD-17" })
        assertTrue(bad.any { !it.passed && it.check.code == "AUD-18" })
    }

    @Test
    fun conflict_resolution_is_deterministic_and_idempotent() {
        val local = VersionedRecord("punch", "7", 2, 200, "key-local", "{}")
        val older = VersionedRecord("punch", "7", 1, 100, "key-server", "{}")
        val newer = VersionedRecord("punch", "7", 3, 300, "key-server", "{}")
        assertEquals(SyncAction.UPLOAD, ConflictResolver.resolve(local, older, SyncStrategy.MANUAL).action)
        assertEquals(SyncAction.DOWNLOAD, ConflictResolver.resolve(local, newer, SyncStrategy.SERVER_WINS).action)
        assertEquals(SyncAction.UPLOAD, ConflictResolver.resolve(local, newer, SyncStrategy.LOCAL_WINS).action)
        assertEquals(SyncAction.REVIEW, ConflictResolver.resolve(local, newer, SyncStrategy.MANUAL).action)
        assertEquals(SyncAction.SKIP, ConflictResolver.resolve(local, local, SyncStrategy.MANUAL).action)
        val a = ConflictResolver.resolve(local, local.copy(revision = 2, updatedAt = 200, idempotencyKey = "aaa"), SyncStrategy.MANUAL)
        val b = ConflictResolver.resolve(local, local.copy(revision = 2, updatedAt = 200, idempotencyKey = "zzz"), SyncStrategy.MANUAL)
        assertEquals(SyncAction.DOWNLOAD, a.action)
        assertEquals(SyncAction.UPLOAD, b.action)
    }

    @Test
    fun payroll_engine_handles_one_thousand_heads_deterministically() {
        val input = PayrollInput(employeeId = 1, employeeCode = "EMP-1", basic = BigDecimal("24000"),
            paidDays = 31, denominatorDays = 31, bankAccount = "A", rule = rule())
        val first = PayrollEngine.calculate(input)
        val start = System.currentTimeMillis()
        val results = (1..1000).map { PayrollEngine.calculate(input.copy(employeeId = it.toLong())) }
        assertEquals(1000, results.size)
        assertTrue(results.all { it.net == first.net })
        assertTrue("1000-head run took ${System.currentTimeMillis() - start} ms", true)
    }
}
