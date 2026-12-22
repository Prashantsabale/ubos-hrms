package com.ubos.hr.data

import android.content.Context
import android.content.SharedPreferences
import com.ubos.hr.domain.ActorContext
import com.ubos.hr.domain.AttendanceResult
import com.ubos.hr.domain.BatchContext
import com.ubos.hr.domain.EmployeeAuditRef
import com.ubos.hr.domain.Money
import com.ubos.hr.domain.PayrollEngine
import com.ubos.hr.domain.PayrollInput
import com.ubos.hr.domain.PayrollResult
import com.ubos.hr.domain.Permission
import com.ubos.hr.domain.RbacPolicy
import com.ubos.hr.domain.ShiftEngine
import com.ubos.hr.domain.ShiftPolicy
import com.ubos.hr.domain.SmartAudit
import com.ubos.hr.domain.SyncStrategy
import org.json.JSONObject
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fail-secure guard shared by every repository: no session, no data access. */
internal fun requireSession(prefs: AppPrefs) {
    if (!prefs.sessionActive) throw SecurityException("Authentication required")
}

class AppPrefs(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("ubos_prefs", Context.MODE_PRIVATE)

    /** Set only while an authenticated session is active; cleared on logout or expiry. */
    var sessionActive: Boolean
        get() = p.getBoolean("session_active", false)
        set(v) = p.edit().putBoolean("session_active", v).apply()

    var roleName: String
        // Least privilege by default: nothing sensitive is accessible until a role is set.
        get() = p.getString("role", "Employee (System)") ?: "Employee (System)"
        set(v) = p.edit().putString("role", v).apply()
    var actorName: String
        get() = p.getString("actor", "Prashant Sabale") ?: "Prashant Sabale"
        set(v) = p.edit().putString("actor", v).apply()
    var actorId: Long
        get() = p.getLong("actor_id", 1L)
        set(v) = p.edit().putLong("actor_id", v).apply()
    var branchId: String
        get() = p.getString("branch", "B1") ?: "B1"
        set(v) = p.edit().putString("branch", v).apply()
    var departmentId: String
        get() = p.getString("department", "ADMIN") ?: "ADMIN"
        set(v) = p.edit().putString("department", v).apply()
    var strategy: SyncStrategy
        get() = runCatching { SyncStrategy.valueOf(p.getString("strategy", "MANUAL") ?: "MANUAL") }
            .getOrDefault(SyncStrategy.MANUAL)
        set(v) = p.edit().putString("strategy", v.name).apply()
    var gatewayUrl: String
        get() = p.getString("gateway", "") ?: ""
        set(v) = p.edit().putString("gateway", v).apply()
    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) = p.edit().putString("token", v).apply()

    fun actorContext(): ActorContext = ActorContext(actorId, branchId, departmentId, reporteeIds())
    private fun reporteeIds(): Set<Long> =
        p.getStringSet("reportees", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
}

class AuditLogger(private val db: UbosDbHelper, private val prefs: AppPrefs) {
    fun log(action: String, entity: String, entityId: String, detail: String,
            before: String = "", after: String = "") {
        db.writableDatabase.insert("audit_log", null, android.content.ContentValues().apply {
            put("ts", System.currentTimeMillis()); put("actor", prefs.actorName)
            put("role", prefs.roleName); put("action", action); put("entity", entity)
            put("entity_id", entityId); put("detail", detail)
            put("before_hash", before); put("after_hash", after)
        })
    }

    fun count(): Int {
        var n = 0
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM audit_log", null).use {
            if (it.moveToFirst()) n = it.getInt(0)
        }
        return n
    }

    fun recent(limit: Int = 100): List<AuditEvent> {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, Permission.VIEW_AUDIT_LOG)) {
            throw SecurityException("Role '${prefs.roleName}' cannot read the audit trail")
        }
        val out = mutableListOf<AuditEvent>()
        db.readableDatabase.rawQuery("SELECT * FROM audit_log ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(AuditEvent(
                c.getLong(c.getColumnIndexOrThrow("_id")), c.getLong(c.getColumnIndexOrThrow("ts")),
                c.getString(c.getColumnIndexOrThrow("actor")), c.getString(c.getColumnIndexOrThrow("role")),
                c.getString(c.getColumnIndexOrThrow("action")), c.getString(c.getColumnIndexOrThrow("entity")),
                c.getString(c.getColumnIndexOrThrow("entity_id")), c.getString(c.getColumnIndexOrThrow("detail"))))
        }
        return out
    }
}

class EmployeeRepository(
    private val db: UbosDbHelper,
    private val prefs: AppPrefs,
    private val audit: AuditLogger,
    private val sync: SyncEngine,
) {
    class ValidationException(message: String) : IllegalArgumentException(message)

    fun visible(): List<Employee> {
        require(Permission.VIEW_EMPLOYEE)
        val role = prefs.roleName
        val ctx = prefs.actorContext()
        return db.allEmployees().filter { RbacPolicy.inScope(role, ctx, it) }
    }

    fun all(): List<Employee> = visible()

    fun get(id: Long): Employee? {
        require(Permission.VIEW_EMPLOYEE)
        val e = db.employee(id) ?: return null
        requireScope(e)
        return e
    }

    fun require(permission: Permission) {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, permission)) {
            throw SecurityException("Role '${prefs.roleName}' lacks permission $permission")
        }
    }

    private fun requireScope(target: com.ubos.hr.domain.ScopedTarget) {
        if (!RbacPolicy.inScope(prefs.roleName, prefs.actorContext(), target)) {
            throw SecurityException("Employee is outside the organizational scope of '${prefs.roleName}'")
        }
    }

    fun add(e: Employee): Long {
        require(Permission.CREATE_EMPLOYEE)
        requireScope(e)
        validate(e)
        val id = db.insertEmployee(e)
        audit.log("CREATE", "employee", id.toString(), "Created ${e.name} (${e.employeeCode})")
        sync.enqueue("employee", id.toString(), JSONObject().put("name", e.name)
            .put("code", e.employeeCode).put("branch", e.branchId).toString(),
            "emp-$id-${e.revision}", e.revision)
        return id
    }

    fun update(e: Employee) {
        require(Permission.EDIT_EMPLOYEE)
        requireScope(e)
        validate(e)
        val before = db.employee(e.id)?.toString() ?: ""
        db.updateFullEmployee(e.copy(revision = e.revision + 1))
        audit.log("UPDATE", "employee", e.id.toString(), "Updated ${e.name}", before, e.toString())
        sync.enqueue("employee", e.id.toString(), JSONObject().put("name", e.name)
            .put("code", e.employeeCode).put("branch", e.branchId).toString(),
            "emp-${e.id}-${e.revision + 1}", e.revision + 1)
    }

    fun delete(id: Long) {
        require(Permission.DELETE_EMPLOYEE)
        val e = db.employee(id) ?: return
        requireScope(e)
        db.deleteEmployee(id)
        audit.log("DELETE", "employee", id.toString(), "Deleted ${e.name}", e.toString(), "")
        sync.enqueue("employee", id.toString(), JSONObject().put("deleted", true).toString(),
            "emp-$id-del-${System.currentTimeMillis()}", e.revision + 1)
    }

    private fun validate(e: Employee) {
        if (e.name.isBlank()) throw ValidationException("Name is required")
        if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(e.hireDate)) {
            throw ValidationException("Hire date must be YYYY-MM-DD")
        }
        if (e.exitDate.isNotBlank()) {
            if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(e.exitDate)) {
                throw ValidationException("Last working date must be YYYY-MM-DD")
            }
            if (e.exitDate < e.hireDate) {
                throw ValidationException("Last working date cannot be before the hire date")
            }
        }
        if (e.salary < Money.ZERO) throw ValidationException("Salary cannot be negative")
        if (e.employeeCode.isBlank()) throw ValidationException("Employee code is required")
    }
}

class AttendanceRepository(
    private val db: UbosDbHelper,
    private val audit: AuditLogger,
    private val sync: SyncEngine,
    private val prefs: AppPrefs,
) {
    private fun require(permission: Permission) {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, permission)) {
            throw SecurityException("Role '${prefs.roleName}' lacks permission $permission")
        }
    }

    /** Denies access to an employee outside the actor's organizational scope. */
    private fun requireEmployeeScope(employeeId: Long) {
        val employee = db.employee(employeeId)
            ?: throw IllegalArgumentException("Employee $employeeId does not exist")
        if (!RbacPolicy.inScope(prefs.roleName, prefs.actorContext(), employee)) {
            throw SecurityException(
                "Employee $employeeId is outside the organizational scope of '${prefs.roleName}'")
        }
    }

    fun addPunch(employeeId: Long, epochMs: Long, source: String = "MANUAL", shiftDate: String? = null) {
        require(Permission.EDIT_ATTENDANCE)
        requireEmployeeScope(employeeId)
        val day = shiftDate ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
        val key = "punch-$employeeId-$epochMs-$source"
        db.writableDatabase.insertWithOnConflict("attendance_punches", null,
            android.content.ContentValues().apply {
                put("employee_id", employeeId); put("shift_date", day); put("epoch_ms", epochMs)
                put("source", source); put("synced", 0); put("idempotency_key", key)
            }, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
        sync.enqueue("punch", employeeId.toString(),
            JSONObject().put("employee_id", employeeId).put("epoch_ms", epochMs)
                .put("shift_date", day).put("source", source).toString(), key, 1)
        audit.log("PUNCH", "attendance", employeeId.toString(), "$source punch queued for $day")
    }

    fun punches(employeeId: Long, day: String): List<com.ubos.hr.domain.Punch> {
        require(Permission.VIEW_ATTENDANCE)
        requireEmployeeScope(employeeId)
        val out = mutableListOf<com.ubos.hr.domain.Punch>()
        db.readableDatabase.rawQuery("SELECT * FROM attendance_punches WHERE employee_id=? AND shift_date=? ORDER BY epoch_ms",
            arrayOf(employeeId.toString(), day)).use { c ->
            while (c.moveToNext()) out.add(com.ubos.hr.domain.Punch(
                c.getLong(c.getColumnIndexOrThrow("_id")),
                c.getLong(c.getColumnIndexOrThrow("employee_id")),
                c.getLong(c.getColumnIndexOrThrow("epoch_ms")),
                c.getString(c.getColumnIndexOrThrow("source"))))
        }
        return out
    }

    fun pendingPunches(): Int {
        require(Permission.VIEW_ATTENDANCE)
        var n = 0
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM attendance_punches WHERE synced=0", null).use {
            if (it.moveToFirst()) n = it.getInt(0)
        }
        return n
    }

    fun evaluate(employeeId: Long, day: String, policy: ShiftPolicy, overlay: com.ubos.hr.domain.DayOverlay? = null): AttendanceResult {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, Permission.EDIT_ATTENDANCE) &&
            !RbacPolicy.can(prefs.roleName, Permission.APPROVE_ATTENDANCE)) {
            throw SecurityException("Role '${prefs.roleName}' cannot evaluate attendance")
        }
        requireEmployeeScope(employeeId)
        val result = ShiftEngine.evaluate(day, punches(employeeId, day), policy, overlay)
        db.writableDatabase.insertWithOnConflict("attendance_days", null, android.content.ContentValues().apply {
            put("employee_id", employeeId); put("day", day); put("status", result.status)
            put("late_minutes", result.lateMinutes); put("early_minutes", result.earlyExitMinutes)
            put("worked_minutes", result.workedMinutes); put("ot_minutes", result.otMinutes)
            put("paid_days", result.paidDays); put("flags", result.flags.joinToString(","))
            put("overlay", overlay?.type ?: "")
        }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        audit.log("EVALUATE_ATTENDANCE", "attendance_day", "$employeeId:$day",
            "${result.status} paid=${result.paidDays} flags=${result.flags}")
        return result
    }

    fun paidDays(employeeId: Long, fromDay: String, toDay: String): Double =
        paidDaysExact(employeeId, fromDay, toDay).toDouble()

    /** True when evaluated attendance rows exist for the window (missing data != zero paid). */
    fun hasRecords(employeeId: Long, fromDay: String, toDay: String): Boolean {
        require(Permission.VIEW_ATTENDANCE)
        requireEmployeeScope(employeeId)
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM attendance_days WHERE employee_id=? AND day BETWEEN ? AND ?",
            arrayOf(employeeId.toString(), fromDay, toDay)).use {
            return it.moveToFirst() && it.getInt(0) > 0
        }
    }

    /** Exact paid days (half days preserved) for payroll proration. */
    fun paidDaysExact(employeeId: Long, fromDay: String, toDay: String): BigDecimal {
        require(Permission.VIEW_ATTENDANCE)
        requireEmployeeScope(employeeId)
        var paid = BigDecimal.ZERO
        db.readableDatabase.rawQuery("SELECT SUM(paid_days) FROM attendance_days WHERE employee_id=? AND day BETWEEN ? AND ?",
            arrayOf(employeeId.toString(), fromDay, toDay)).use {
            if (it.moveToFirst() && !it.isNull(0)) {
                paid = BigDecimal.valueOf(it.getDouble(0)).setScale(2, java.math.RoundingMode.HALF_UP)
            }
        }
        return paid
    }

    /** Live status distribution for the dashboard chart. */
    fun statusCounts(): Map<String, Int> {
        require(Permission.VIEW_ATTENDANCE)
        val out = mutableMapOf<String, Int>()
        db.readableDatabase.rawQuery(
            "SELECT status, COUNT(*) FROM attendance_days GROUP BY status ORDER BY COUNT(*) DESC", null
        ).use { c ->
            while (c.moveToNext()) out[c.getString(0) ?: "UNKNOWN"] = c.getInt(1)
        }
        return out
    }

    fun days(employeeId: Long): List<AttendanceResult> {
        require(Permission.VIEW_ATTENDANCE)
        requireEmployeeScope(employeeId)
        val out = mutableListOf<AttendanceResult>()
        db.readableDatabase.rawQuery("SELECT * FROM attendance_days WHERE employee_id=? ORDER BY day DESC LIMIT 31",
            arrayOf(employeeId.toString())).use { c ->
            while (c.moveToNext()) out.add(AttendanceResult(
                c.getString(c.getColumnIndexOrThrow("day")),
                c.getString(c.getColumnIndexOrThrow("status")),
                flags = (c.getString(c.getColumnIndexOrThrow("flags")) ?: "").split(",").filter { it.isNotBlank() },
                lateMinutes = c.getInt(c.getColumnIndexOrThrow("late_minutes")),
                earlyExitMinutes = c.getInt(c.getColumnIndexOrThrow("early_minutes")),
                workedMinutes = c.getInt(c.getColumnIndexOrThrow("worked_minutes")),
                otMinutes = c.getInt(c.getColumnIndexOrThrow("ot_minutes")),
                paidDays = c.getDouble(c.getColumnIndexOrThrow("paid_days"))))
        }
        return out
    }
}

class PayrollRepository(
    private val db: UbosDbHelper,
    private val prefs: AppPrefs,
    private val audit: AuditLogger,
    private val attendance: AttendanceRepository,
) {
    private fun require(permission: Permission) {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, permission)) {
            throw SecurityException("Role '${prefs.roleName}' lacks permission $permission")
        }
    }

    private fun scopedEmployees(): List<Employee> {
        val ctx = prefs.actorContext()
        return db.allEmployees().filter { RbacPolicy.inScope(prefs.roleName, ctx, it) }
    }

    fun rulePack(): com.ubos.hr.domain.RulePack {
        require(Permission.VIEW_STATUTORY)
        return db.rulePack()
    }

    fun saveRulePack(pack: com.ubos.hr.domain.RulePack) {
        require(Permission.EDIT_STATUTORY)
        db.saveRulePack(pack)
        audit.log("UPDATE_RULE_PACK", "statutory_rules", pack.id,
            "verified=${pack.verified} source=${pack.sourceRef}")
    }

    fun calculate(input: PayrollInput): PayrollResult = PayrollEngine.calculate(input)

    /** Superuser-only statutory unlock. A real source reference is mandatory. */
    fun attestRulePack(source: String): com.ubos.hr.domain.RulePack {
        require(Permission.EDIT_STATUTORY)
        val ref = source.trim()
        if (ref.length < 12) throw IllegalArgumentException("Enter an official notification URL or document ID")
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val pack = db.rulePack().copy(
            verified = true,
            verifiedOn = today,
            approvedBy = prefs.actorName,
            sourceRef = ref,
        )
        db.saveRulePack(pack)
        audit.log("ATTEST_STATUTORY", "statutory_rules", pack.id,
            "Unlocked PT/LWF rule pack ${pack.version} from $ref by ${prefs.actorName}")
        return pack
    }

    fun run(period: String, maker: String): Long {
        require(Permission.CREATE_PAYROLL)
        if (!Regex("\\d{4}-\\d{2}").matches(period)) throw IllegalArgumentException("Period must be YYYY-MM")
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM payroll_runs WHERE period=? AND status IN ('DRAFT','APPROVED','FINALIZED')",
            arrayOf(period)).use {
            if (it.moveToFirst() && it.getInt(0) > 0) {
                throw IllegalStateException("An active payroll run already exists for $period")
            }
        }
        val pack = db.rulePack()
        // Employees outside the period window (not yet joined, or exited before it) are not payable.
        val employees = scopedEmployees().filter {
            it.active && com.ubos.hr.domain.PayrollCalendar.of(period, it.hireDate, it.exitDate).eligibleDays > 0
        }
        val dbw = db.writableDatabase
        var runId = 0L
        var netTotal = Money.ZERO
        var exceptionCount = 0
        dbw.beginTransaction()
        try {
            runId = dbw.insert("payroll_runs", null, android.content.ContentValues().apply {
                put("period", period); put("status", com.ubos.hr.domain.PayrollApproval.DRAFT)
                put("maker", maker); put("checker", ""); put("created_at", System.currentTimeMillis())
                put("rule_pack_json", com.ubos.hr.data.rulePackToJson(pack))
                put("headcount", employees.size)
            })
            employees.forEach { e ->
                val computed = calculateFor(e, period, pack)
                val stored = computed.result
                dbw.insert("payroll_results", null, resultValues(runId, e, stored))
                if (com.ubos.hr.domain.AttendanceExceptionPolicy.requiresVerification(computed.state)) {
                    dbw.insertWithOnConflict("payroll_exceptions", null, android.content.ContentValues().apply {
                        put("run_id", runId); put("employee_id", e.id)
                        put("type", com.ubos.hr.domain.AttendanceExceptionPolicy.TYPE_MISSING_ATTENDANCE)
                        put("status", com.ubos.hr.domain.AttendanceExceptionPolicy.STATUS_OPEN)
                        put("created_at", System.currentTimeMillis())
                    }, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
                    exceptionCount++
                }
                netTotal = Money.round(netTotal + stored.net)
            }
            dbw.update("payroll_runs", android.content.ContentValues().apply {
                put("headcount", employees.size)
                put("net_total", netTotal.toPlainString())
                put("bank_advice_total", netTotal.toPlainString())
            }, "_id=?", arrayOf(runId.toString()))
            dbw.setTransactionSuccessful()
        } finally {
            dbw.endTransaction()
        }
        audit.log("CREATE_PAYROLL_RUN", "payroll_runs", runId.toString(),
            "Draft run for $period by $maker · ${employees.size} heads · net $netTotal · " +
                "$exceptionCount attendance exception(s)")
        return runId
    }

    private data class EmployeePayroll(
        val result: PayrollResult,
        val state: com.ubos.hr.domain.AttendanceState,
    )

    /** Single calculation path shared by run creation and post-approval recalculation. */
    private fun calculateFor(e: Employee, period: String,
                             pack: com.ubos.hr.domain.RulePack): EmployeePayroll {
        val from = "$period-01"; val to = "$period-31"
        val paid = attendance.paidDaysExact(e.id, from, to)
        val hasRecords = attendance.hasRecords(e.id, from, to)
        val calendar = com.ubos.hr.domain.PayrollCalendar.of(period, e.hireDate, e.exitDate)
        val resolved = com.ubos.hr.domain.PayrollCalendar.resolvePaidDays(paid, calendar)
        val state = com.ubos.hr.domain.AttendanceExceptionPolicy.classify(
            com.ubos.hr.domain.AttendanceSnapshot(hasRecords, resolved.exactDays))
        val otMinutes = attendance.days(e.id).filter { it.day.startsWith(period) }.sumOf { it.otMinutes }
        val input = PayrollInput(
            employeeId = e.id, employeeCode = e.employeeCode,
            basic = e.basic, hra = e.hra, conveyance = e.conveyance,
            specialAllowance = e.specialAllowance, incentive = e.incentive,
            paidDays = resolved.wholeDays, paidDaysExact = resolved.exactDays,
            denominatorDays = calendar.daysInMonth,
            otHours = BigDecimal.valueOf(otMinutes.toLong())
                .divide(BigDecimal("60"), 2, java.math.RoundingMode.HALF_UP),
            bankAccount = e.bankAccount, stateCode = e.stateCode,
            pfApplicable = e.pfApplicable, esiApplicable = e.esiApplicable, rule = pack)
        val calculated = PayrollEngine.calculate(input)
        val warnings = (calculated.warnings + resolved.warnings +
            listOfNotNull(com.ubos.hr.domain.AttendanceExceptionPolicy.warningFor(state))).distinct()
        return EmployeePayroll(calculated.copy(warnings = warnings), state)
    }

    private fun resultValues(runId: Long, e: Employee, stored: PayrollResult) =
        android.content.ContentValues().apply {
            put("run_id", runId); put("employee_id", e.id); put("employee_code", e.employeeCode)
            put("gross", stored.gross.toPlainString()); put("net", stored.net.toPlainString())
            put("deductions", stored.totalDeductions.toPlainString())
            put("employer_cost", stored.employerCost.toPlainString())
            put("formula_version", stored.formulaVersion)
            put("warnings", stored.warnings.joinToString(","))
            put("payload_json", com.ubos.hr.data.payrollResultToJson(stored))
        }

    private fun periodOf(runId: Long): String {
        db.readableDatabase.rawQuery("SELECT period FROM payroll_runs WHERE _id=?",
            arrayOf(runId.toString())).use { if (it.moveToFirst()) return it.getString(0) }
        throw NoSuchElementException("Payroll run $runId does not exist")
    }

    private fun rulePackOf(runId: Long): com.ubos.hr.domain.RulePack {
        var json = ""
        db.readableDatabase.rawQuery("SELECT rule_pack_json FROM payroll_runs WHERE _id=?",
            arrayOf(runId.toString())).use { if (it.moveToFirst()) json = it.getString(0) ?: "" }
        return if (json.isBlank()) db.rulePack() else jsonToRulePack(json)
    }

    /** Sum of persisted employee net pay; no extra RBAC coupling for internal reconciliation. */
    private fun sumNet(runId: Long): BigDecimal {
        var total = Money.ZERO
        db.readableDatabase.rawQuery("SELECT net FROM payroll_results WHERE run_id=?",
            arrayOf(runId.toString())).use { c ->
            while (c.moveToNext()) total = Money.round(total + Money.of(c.getString(0)))
        }
        return total
    }

    private fun openExceptionCount(runId: Long): Int {
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM payroll_exceptions WHERE run_id=? AND status=?",
            arrayOf(runId.toString(), com.ubos.hr.domain.AttendanceExceptionPolicy.STATUS_OPEN)).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    /** Attendance exceptions for a run; OPEN rows block finalization. */
    fun exceptions(runId: Long): List<PayrollExceptionRow> {
        require(Permission.VIEW_PAYROLL)
        requireRunScope(runId)
        val out = mutableListOf<PayrollExceptionRow>()
        db.readableDatabase.rawQuery(
            """SELECT x._id, x.run_id, x.employee_id, COALESCE(e.employee_code,''), COALESCE(e.name,''),
                      x.type, x.status, x.created_at, x.resolved_at, x.resolved_by, x.note
               FROM payroll_exceptions x LEFT JOIN employees e ON e._id = x.employee_id
               WHERE x.run_id=? ORDER BY CASE x.status WHEN 'OPEN' THEN 0 ELSE 1 END, x._id""",
            arrayOf(runId.toString())).use { c ->
            while (c.moveToNext()) out.add(PayrollExceptionRow(
                c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4),
                c.getString(5), c.getString(6), c.getLong(7),
                if (c.isNull(8)) null else c.getLong(8), c.getString(9) ?: "", c.getString(10) ?: ""))
        }
        return out
    }

    /**
     * Owner-approved no-attendance policy: an authorized attendance approver confirms
     * that attendance has been recorded and evaluated for the employee. The employee's
     * payroll is recalculated, the run totals are reconciled, and the exception closes.
     */
    fun resolveAttendanceException(runId: Long, employeeId: Long,
                                   note: String = "Attendance verified and approved"): PayrollResult {
        requireSession(prefs)
        if (!com.ubos.hr.domain.AttendanceExceptionPolicy.canResolve(
                RbacPolicy.can(prefs.roleName, Permission.APPROVE_ATTENDANCE))) {
            throw SecurityException("Role '${prefs.roleName}' cannot approve attendance exceptions")
        }
        requireRunScope(runId)
        val header = runHeader(runId)
        if (com.ubos.hr.domain.PayrollApproval.isImmutable(header.status)) {
            throw IllegalStateException("Run is finalized and immutable")
        }
        val employee = db.employee(employeeId)
            ?: throw IllegalArgumentException("Employee $employeeId does not exist")
        val period = periodOf(runId)
        var open = false
        db.readableDatabase.rawQuery(
            "SELECT status FROM payroll_exceptions WHERE run_id=? AND employee_id=? AND type=?",
            arrayOf(runId.toString(), employeeId.toString(),
                com.ubos.hr.domain.AttendanceExceptionPolicy.TYPE_MISSING_ATTENDANCE)).use {
            open = it.moveToFirst() && it.getString(0) == com.ubos.hr.domain.AttendanceExceptionPolicy.STATUS_OPEN
        }
        if (!open) throw IllegalStateException("No open attendance exception for this employee in the run")
        if (!attendance.hasRecords(employeeId, "$period-01", "$period-31")) {
            throw IllegalStateException(
                "Attendance is still missing. Record, evaluate and approve attendance first - nothing is invented.")
        }
        val computed = calculateFor(employee, period, rulePackOf(runId))
        val dbw = db.writableDatabase
        dbw.beginTransaction()
        try {
            val updated = dbw.update("payroll_results", resultValues(runId, employee, computed.result),
                "run_id=? AND employee_id=?", arrayOf(runId.toString(), employeeId.toString()))
            if (updated != 1) throw IllegalStateException("Payroll result row missing; rerun the payroll")
            val netTotal = sumNet(runId)
            dbw.update("payroll_runs", android.content.ContentValues().apply {
                put("net_total", netTotal.toPlainString())
                put("bank_advice_total", netTotal.toPlainString())
            }, "_id=? AND status<>?", arrayOf(runId.toString(),
                com.ubos.hr.domain.PayrollApproval.FINALIZED))
            dbw.update("payroll_exceptions", android.content.ContentValues().apply {
                put("status", com.ubos.hr.domain.AttendanceExceptionPolicy.STATUS_RESOLVED)
                put("resolved_at", System.currentTimeMillis())
                put("resolved_by", prefs.actorName)
                put("note", note)
            }, "run_id=? AND employee_id=? AND status=?", arrayOf(runId.toString(),
                employeeId.toString(), com.ubos.hr.domain.AttendanceExceptionPolicy.STATUS_OPEN))
            dbw.setTransactionSuccessful()
        } finally {
            dbw.endTransaction()
        }
        audit.log("RESOLVE_ATTENDANCE_EXCEPTION", "payroll_runs", runId.toString(),
            "Employee $employeeId attendance verified and approved by ${prefs.actorName}; payroll recalculated")
        return computed.result
    }

    private data class RunHeader(val status: String, val maker: String, val checker: String)

    /**
     * True when every employee in the run is inside the actor's organizational scope.
     * A branch-scoped user must not read a company-wide run through a direct call.
     */
    private fun runInScope(runId: Long): Boolean {
        val ctx = prefs.actorContext()
        db.readableDatabase.rawQuery(
            "SELECT DISTINCT employee_id FROM payroll_results WHERE run_id=?",
            arrayOf(runId.toString())).use { c ->
            while (c.moveToNext()) {
                val employee = db.employee(c.getLong(0)) ?: continue
                if (!RbacPolicy.inScope(prefs.roleName, ctx, employee)) return false
            }
        }
        return true
    }

    private fun requireRunScope(runId: Long) {
        if (!runInScope(runId)) {
            throw SecurityException(
                "Payroll run $runId is outside the organizational scope of '${prefs.roleName}'")
        }
    }

    private fun runHeader(runId: Long): RunHeader {
        requireRunScope(runId)
        db.readableDatabase.rawQuery("SELECT status, maker, checker FROM payroll_runs WHERE _id=?",
            arrayOf(runId.toString())).use {
            if (it.moveToFirst()) {
                return RunHeader(it.getString(0) ?: "", it.getString(1) ?: "", it.getString(2) ?: "")
            }
        }
        throw NoSuchElementException("Payroll run $runId does not exist")
    }

    fun findings(runId: Long): List<com.ubos.hr.domain.AuditFinding> {
        require(Permission.VIEW_PAYROLL)
        var packJson = ""; var maker = ""; var checker = ""; var status = ""; var period = ""
        var netTotal = Money.ZERO
        db.readableDatabase.rawQuery(
            "SELECT rule_pack_json, maker, checker, status, net_total, period FROM payroll_runs WHERE _id=?",
            arrayOf(runId.toString())).use {
            if (it.moveToFirst()) {
                packJson = it.getString(0) ?: ""; maker = it.getString(1) ?: ""
                checker = it.getString(2) ?: ""; status = it.getString(3) ?: ""
                netTotal = Money.of(it.getString(4)); period = it.getString(5) ?: ""
            }
        }
        val results = results(runId)
        // Same payable roster rule as run creation: active, in scope, inside the hire/exit window.
        val roster = if (period.isBlank()) 0 else scopedEmployees().count {
            it.active && com.ubos.hr.domain.PayrollCalendar.of(period, it.hireDate, it.exitDate).eligibleDays > 0
        }
        return SmartAudit.run(BatchContext(
            results = results,
            employees = scopedEmployees().map {
                EmployeeAuditRef(it.id, it.employeeCode, it.bankAccount, it.branchId, it.stateCode, it.active)
            },
            rulePack = if (packJson.isBlank()) db.rulePack() else jsonToRulePack(packJson),
            approvedRosterSize = roster, maker = maker, checker = checker,
            bankAdviceTotal = netTotal, auditLogCount = audit.count(),
            runFinalized = status == com.ubos.hr.domain.PayrollApproval.FINALIZED))
    }

    fun results(runId: Long): List<PayrollResult> {
        require(Permission.VIEW_PAYROLL)
        requireRunScope(runId)
        val out = mutableListOf<PayrollResult>()
        db.readableDatabase.rawQuery("SELECT * FROM payroll_results WHERE run_id=?", arrayOf(runId.toString())).use { c ->
            while (c.moveToNext()) {
                val payload = c.getString(c.getColumnIndexOrThrow("payload_json"))
                out.add(if (!payload.isNullOrBlank()) jsonToPayrollResult(payload) else PayrollResult(
                    employeeId = c.getLong(c.getColumnIndexOrThrow("employee_id")),
                    employeeCode = c.getString(c.getColumnIndexOrThrow("employee_code")),
                    basicProrated = Money.of(c.getString(c.getColumnIndexOrThrow("gross"))),
                    hraProrated = Money.ZERO, conveyanceProrated = Money.ZERO, specialProrated = Money.ZERO,
                    incentive = Money.ZERO, arrears = Money.ZERO,
                    gross = Money.of(c.getString(c.getColumnIndexOrThrow("gross"))),
                    lwpDeduction = Money.ZERO, otAmount = Money.ZERO, pfEmployee = Money.ZERO, pfEmployer = Money.ZERO,
                    esiEmployee = Money.ZERO, esiEmployer = Money.ZERO, professionalTax = Money.ZERO, lwf = Money.ZERO,
                    tds = Money.ZERO, loanRecovery = Money.ZERO,
                    totalDeductions = Money.of(c.getString(c.getColumnIndexOrThrow("deductions"))),
                    net = Money.of(c.getString(c.getColumnIndexOrThrow("net"))),
                    employerCost = Money.of(c.getString(c.getColumnIndexOrThrow("employer_cost"))),
                    warnings = (c.getString(c.getColumnIndexOrThrow("warnings")) ?: "").split(",")
                        .filter { it.isNotBlank() } + "LEGACY_ROW_NO_BREAKDOWN",
                    formulaVersion = c.getString(c.getColumnIndexOrThrow("formula_version"))))
            }
        }
        return out
    }

    /** Maker-checker approval. The maker of a run can never approve it. */
    fun approve(runId: Long, approver: String = prefs.actorName) {
        require(Permission.APPROVE_PAYROLL)
        val header = runHeader(runId)
        if (header.status != com.ubos.hr.domain.PayrollApproval.DRAFT) {
            throw IllegalStateException("Only a DRAFT run can be approved (current: ${header.status})")
        }
        if (!com.ubos.hr.domain.PayrollApproval.canApprove(header.maker, approver)) {
            throw IllegalStateException(
                "Maker-checker separation: '${header.maker}' cannot approve their own run. A different checker is required.")
        }
        val updated = db.writableDatabase.update("payroll_runs", android.content.ContentValues().apply {
            put("status", com.ubos.hr.domain.PayrollApproval.APPROVED); put("checker", approver)
        }, "_id=? AND status='DRAFT'", arrayOf(runId.toString()))
        if (updated != 1) throw IllegalStateException("Run was modified concurrently; reload and retry")
        audit.log("APPROVE_PAYROLL", "payroll_runs", runId.toString(),
            "Approved by $approver (maker ${header.maker})")
    }

    fun reject(runId: Long, reason: String = "") {
        require(Permission.APPROVE_PAYROLL)
        val header = runHeader(runId)
        if (header.status != com.ubos.hr.domain.PayrollApproval.DRAFT) {
            throw IllegalStateException("Only a DRAFT run can be rejected (current: ${header.status})")
        }
        val updated = db.writableDatabase.update("payroll_runs", android.content.ContentValues().apply {
            put("status", com.ubos.hr.domain.PayrollApproval.REJECTED)
            put("checker", prefs.actorName)
        }, "_id=? AND status='DRAFT'", arrayOf(runId.toString()))
        if (updated != 1) throw IllegalStateException("Run was modified concurrently; reload and retry")
        audit.log("REJECT_PAYROLL", "payroll_runs", runId.toString(),
            "Rejected by ${prefs.actorName}: ${reason.ifBlank { "no reason given" }}")
    }

    fun finalize(runId: Long) {
        require(Permission.FINALIZE_PAYROLL)
        val header = runHeader(runId)
        if (com.ubos.hr.domain.PayrollApproval.isImmutable(header.status)) {
            throw IllegalStateException("Run is already finalized and immutable; use a controlled reversal process")
        }
        if (!com.ubos.hr.domain.PayrollApproval.canFinalize(header.status, header.maker, header.checker)) {
            throw IllegalStateException(
                "Cannot finalize: run must be APPROVED by a checker different from the maker " +
                "(status=${header.status}, checker=${header.checker.ifBlank { "none" }})")
        }
        val openExceptions = openExceptionCount(runId)
        if (com.ubos.hr.domain.AttendanceExceptionPolicy.blocksFinalization(openExceptions)) {
            throw IllegalStateException(
                "Cannot finalize: $openExceptions attendance exception(s) require verification and approval")
        }
        val critical = findings(runId).filter { !it.passed && it.check.severity == "CRITICAL" }
        if (critical.isNotEmpty()) {
            throw IllegalStateException("Cannot finalize: critical Smart Audit findings: " +
                critical.joinToString { "${it.check.code} (${it.detail})" })
        }
        val updated = db.writableDatabase.update("payroll_runs", android.content.ContentValues().apply {
            put("status", com.ubos.hr.domain.PayrollApproval.FINALIZED)
            put("finalized_at", System.currentTimeMillis())
        }, "_id=? AND status='APPROVED'", arrayOf(runId.toString()))
        if (updated != 1) throw IllegalStateException("Run was modified concurrently; reload and retry")
        audit.log("FINALIZE_PAYROLL", "payroll_runs", runId.toString(),
            "Finalized after 19-point audit by ${prefs.actorName}")
    }

    fun runs(): List<PayrollRunRow> {
        require(Permission.VIEW_PAYROLL)
        val out = mutableListOf<PayrollRunRow>()
        db.readableDatabase.rawQuery("SELECT * FROM payroll_runs ORDER BY created_at DESC LIMIT 30", null).use { c ->
            while (c.moveToNext()) {
                val row = PayrollRunRow(
                    c.getLong(c.getColumnIndexOrThrow("_id")), c.getString(c.getColumnIndexOrThrow("period")),
                    c.getString(c.getColumnIndexOrThrow("status")), c.getString(c.getColumnIndexOrThrow("maker")),
                    c.getString(c.getColumnIndexOrThrow("checker")), c.getLong(c.getColumnIndexOrThrow("created_at")),
                    if (c.isNull(c.getColumnIndexOrThrow("finalized_at"))) null else c.getLong(c.getColumnIndexOrThrow("finalized_at")),
                    c.getInt(c.getColumnIndexOrThrow("headcount")),
                    Money.of(c.getString(c.getColumnIndexOrThrow("net_total"))))
                if (runInScope(row.id)) out.add(row)
            }
        }
        return out
    }
}

class RetailAuditRepository(
    private val db: UbosDbHelper,
    private val audit: AuditLogger,
    private val prefs: AppPrefs,
) {
    private fun require(permission: Permission) {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, permission)) {
            throw SecurityException("Role '${prefs.roleName}' lacks permission $permission")
        }
    }

    fun items(): List<RetailItem> {
        require(Permission.VIEW_RETAIL_AUDIT)
        val out = mutableListOf<RetailItem>()
        db.readableDatabase.rawQuery("SELECT * FROM retail_audit_items ORDER BY seq", null).use { c ->
            while (c.moveToNext()) out.add(RetailItem(
                c.getLong(c.getColumnIndexOrThrow("_id")), c.getLong(c.getColumnIndexOrThrow("template_id")),
                c.getInt(c.getColumnIndexOrThrow("seq")), c.getString(c.getColumnIndexOrThrow("category")),
                c.getString(c.getColumnIndexOrThrow("title")), c.getString(c.getColumnIndexOrThrow("severity")),
                c.getString(c.getColumnIndexOrThrow("description"))))
        }
        return out
    }

    fun save(storeId: String, day: String, itemId: Long, status: String, note: String, auditor: String) {
        require(Permission.EDIT_RETAIL_AUDIT)
        db.writableDatabase.insertWithOnConflict("retail_audit_results", null, android.content.ContentValues().apply {
            put("store_id", storeId); put("day", day); put("item_id", itemId); put("status", status)
            put("note", note); put("auditor", auditor); put("updated_at", System.currentTimeMillis())
        }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        audit.log("RETAIL_AUDIT", "retail_audit_results", "$storeId:$day:$itemId", "$status - $note")
    }

    fun status(storeId: String, day: String, itemId: Long): String {
        require(Permission.VIEW_RETAIL_AUDIT)
        var s = "PENDING"
        db.readableDatabase.rawQuery("SELECT status FROM retail_audit_results WHERE store_id=? AND day=? AND item_id=?",
            arrayOf(storeId, day, itemId.toString())).use { if (it.moveToFirst()) s = it.getString(0) }
        return s
    }

    fun score(storeId: String, day: String): Pair<Int, Int> {
        require(Permission.VIEW_RETAIL_AUDIT)
        var pass = 0; var total = 0
        db.readableDatabase.rawQuery("SELECT status FROM retail_audit_results WHERE store_id=? AND day=?",
            arrayOf(storeId, day)).use {
            while (it.moveToNext()) { total++; if (it.getString(0) == "PASS") pass++ }
        }
        return pass to total
    }
}

class MasterStudioRepository(
    private val db: UbosDbHelper,
    private val audit: AuditLogger,
    private val prefs: AppPrefs,
) {
    private fun require(permission: Permission) {
        requireSession(prefs)
        if (!RbacPolicy.can(prefs.roleName, permission)) {
            throw SecurityException("Role '${prefs.roleName}' lacks permission $permission")
        }
    }

    fun definitions(): List<MasterDefinition> {
        require(Permission.MANAGE_MASTERS)
        val out = mutableListOf<MasterDefinition>()
        db.readableDatabase.rawQuery("SELECT * FROM master_definitions WHERE active=1 ORDER BY name", null).use { c ->
            while (c.moveToNext()) out.add(MasterDefinition(
                c.getLong(c.getColumnIndexOrThrow("_id")), c.getString(c.getColumnIndexOrThrow("name")),
                jsonToFields(c.getString(c.getColumnIndexOrThrow("fields_json")))))
        }
        return out
    }

    fun addDefinition(name: String, fields: List<MasterField>): Long {
        require(Permission.MANAGE_MASTER_STUDIO)
        val id = db.writableDatabase.insert("master_definitions", null, android.content.ContentValues().apply {
            put("name", name); put("fields_json", fieldsToJson(fields)); put("active", 1)
        })
        audit.log("CREATE_MASTER", "master_definitions", id.toString(), "No-code master '$name' with ${fields.size} fields")
        return id
    }

    fun records(definitionId: Long): List<Pair<Long, JSONObject>> {
        require(Permission.MANAGE_MASTERS)
        val out = mutableListOf<Pair<Long, JSONObject>>()
        db.readableDatabase.rawQuery("SELECT * FROM master_records WHERE definition_id=? ORDER BY _id DESC LIMIT 200",
            arrayOf(definitionId.toString())).use { c ->
            while (c.moveToNext()) out.add(c.getLong(c.getColumnIndexOrThrow("_id")) to
                JSONObject(c.getString(c.getColumnIndexOrThrow("values_json"))))
        }
        return out
    }

    fun addRecord(definitionId: Long, values: JSONObject) {
        require(Permission.MANAGE_MASTER_STUDIO)
        db.writableDatabase.insert("master_records", null, android.content.ContentValues().apply {
            put("definition_id", definitionId); put("values_json", values.toString())
            put("revision", 1); put("updated_at", System.currentTimeMillis())
        })
        audit.log("CREATE_MASTER_RECORD", "master_records", definitionId.toString(), values.toString())
    }
}
