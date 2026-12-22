package com.ubos.hr

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ubos.hr.data.AppPrefs
import com.ubos.hr.data.AttendanceRepository
import com.ubos.hr.data.AuditLogger
import com.ubos.hr.data.Employee
import com.ubos.hr.data.EmployeeRepository
import com.ubos.hr.data.MasterStudioRepository
import com.ubos.hr.data.PayrollRepository
import com.ubos.hr.data.RetailAuditRepository
import com.ubos.hr.data.SyncEngine
import com.ubos.hr.data.UbosDbHelper
import com.ubos.hr.domain.Money
import com.ubos.hr.domain.ShiftPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * Device-backed acceptance tests for Phase 1 payroll integrity and repository RBAC.
 *
 * REQUIRES an emulator or physical device. On the current aarch64 host there is no
 * adb device, so these tests are BLOCKED and have not been executed.
 */
@RunWith(AndroidJUnit4::class)
class PayrollLifecycleTest {
    private lateinit var context: Context
    private lateinit var db: UbosDbHelper
    private lateinit var prefs: AppPrefs
    private lateinit var audit: AuditLogger
    private lateinit var sync: SyncEngine
    private lateinit var attendance: AttendanceRepository
    private lateinit var payroll: PayrollRepository
    private lateinit var employees: EmployeeRepository
    private lateinit var retail: RetailAuditRepository
    private lateinit var masters: MasterStudioRepository

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("ubos_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("ubos.db")
        db = UbosDbHelper(context)
        prefs = AppPrefs(context)
        prefs.roleName = "SUPERUSER"
        prefs.actorName = "Prashant Sabale"
        prefs.branchId = "B1"
        prefs.departmentId = "ADMIN"
        audit = AuditLogger(db, prefs)
        sync = SyncEngine(db, prefs)
        attendance = AttendanceRepository(db, audit, sync, prefs)
        payroll = PayrollRepository(db, prefs, audit, attendance)
        employees = EmployeeRepository(db, prefs, audit, sync)
        retail = RetailAuditRepository(db, audit, prefs)
        masters = MasterStudioRepository(db, audit, prefs)
        db.writableDatabase.delete("employees", null, null)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun seedEmployeeWithFullAttendance(): Long {
        val id = employees.add(Employee(name = "Test Employee", position = "Engineer",
            salary = Money.of("30000"), basic = Money.of("30000"), hireDate = "2026-01-01",
            employeeCode = "T-001", bankAccount = "ACCT-T1", pfApplicable = false,
            esiApplicable = false, branchId = "B1", departmentId = "ADMIN"))
        val calendar = Calendar.getInstance()
        for (day in 1..31) {
            calendar.clear()
            calendar.set(2026, Calendar.DECEMBER, day, 9, 0)
            if (calendar.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) continue
            val inTime = calendar.timeInMillis
            calendar.set(2026, Calendar.DECEMBER, day, 18, 0)
            attendance.addPunch(id, inTime, "IN", "2026-12-%02d".format(day))
            attendance.addPunch(id, calendar.timeInMillis, "OUT", "2026-12-%02d".format(day))
            attendance.evaluate(id, "2026-12-%02d".format(day), ShiftPolicy())
        }
        return id
    }

    @Test
    fun run_persists_headcount_net_total_and_lossless_breakdown() {
        seedEmployeeWithFullAttendance()
        val runId = payroll.run("2026-12", "Prashant Sabale")

        val row = payroll.runs().first { it.id == runId }
        assertEquals(1, row.headcount)
        assertTrue(row.netTotal > Money.ZERO)

        val result = payroll.results(runId).single()
        assertEquals(result.gross - result.totalDeductions, result.net)
        assertTrue("PT breakdown must survive reload", result.professionalTax > Money.ZERO)
        assertTrue("LWF breakdown must survive reload", result.lwf > Money.ZERO)
        assertTrue("Saved result must not be a legacy row",
            "LEGACY_ROW_NO_BREAKDOWN" !in result.warnings)
    }

    @Test
    fun maker_cannot_approve_own_run_and_finalize_requires_approved_checker() {
        seedEmployeeWithFullAttendance()
        payroll.attestRulePack("MH-PT-LWF-2026-04-01-GAZETTE")
        val runId = payroll.run("2026-12", "Prashant Sabale")

        assertThrows(IllegalStateException::class.java) {
            payroll.approve(runId, "Prashant Sabale")
        }
        assertThrows(IllegalStateException::class.java) { payroll.finalize(runId) }

        payroll.approve(runId, "Finance Controller")
        val header = payroll.runs().first { it.id == runId }
        assertEquals("APPROVED", header.status)
        assertEquals("Finance Controller", header.checker)

        payroll.finalize(runId)
        assertEquals("FINALIZED", payroll.runs().first { it.id == runId }.status)
    }

    @Test
    fun smart_audit_passes_after_approval_for_a_clean_run() {
        seedEmployeeWithFullAttendance()
        payroll.attestRulePack("MH-PT-LWF-2026-04-01-GAZETTE")
        val runId = payroll.run("2026-12", "Prashant Sabale")
        payroll.approve(runId, "Finance Controller")

        val findings = payroll.findings(runId).associateBy { it.check.code }
        assertEquals(19, findings.size)
        assertTrue("AUD-15 must pass once a distinct checker approved: ${findings.getValue("AUD-15").detail}",
            findings.getValue("AUD-15").passed)
        assertTrue("AUD-17 must reconcile bank advice and net total: ${findings.getValue("AUD-17").detail}",
            findings.getValue("AUD-17").passed)
        assertTrue("AUD-14 rule pack must be verified", findings.getValue("AUD-14").passed)
    }

    @Test
    fun duplicate_active_run_for_period_is_rejected() {
        seedEmployeeWithFullAttendance()
        payroll.run("2026-12", "Prashant Sabale")
        assertThrows(IllegalStateException::class.java) {
            payroll.run("2026-12", "Prashant Sabale")
        }
    }

    @Test
    fun unauthorized_role_cannot_call_repositories_directly() {
        seedEmployeeWithFullAttendance()
        prefs.roleName = "Employee (System)"

        assertThrows(SecurityException::class.java) { employees.visible() }
        assertThrows(SecurityException::class.java) { attendance.days(1L) }
        assertThrows(SecurityException::class.java) { payroll.runs() }
        assertThrows(SecurityException::class.java) { retail.items() }
        assertThrows(SecurityException::class.java) { masters.definitions() }
        assertThrows(SecurityException::class.java) { audit.recent(10) }
    }
}
