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

class AppPrefs(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("ubos_prefs", Context.MODE_PRIVATE)
    var roleName: String
        get() = p.getString("role", "HR Administrator") ?: "HR Administrator"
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
        val role = prefs.roleName
        val ctx = prefs.actorContext()
        return db.allEmployees().filter { RbacPolicy.inScope(role, ctx, it) }
    }

    fun all(): List<Employee> = db.allEmployees()

    fun get(id: Long): Employee? = db.employee(id)

    fun require(permission: Permission) {
        if (!RbacPolicy.can(prefs.roleName, permission)) {
            throw SecurityException("Role '${prefs.roleName}' lacks permission $permission")
        }
    }

    fun add(e: Employee): Long {
        require(Permission.CREATE_EMPLOYEE)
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
        if (e.salary < Money.ZERO) throw ValidationException("Salary cannot be negative")
        if (e.employeeCode.isBlank()) throw ValidationException("Employee code is required")
    }
}

class AttendanceRepository(
    private val db: UbosDbHelper,
    private val audit: AuditLogger,
    private val sync: SyncEngine,
) {
    fun addPunch(employeeId: Long, epochMs: Long, source: String = "MANUAL", shiftDate: String? = null) {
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
        var n = 0
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM attendance_punches WHERE synced=0", null).use {
            if (it.moveToFirst()) n = it.getInt(0)
        }
        return n
    }

    fun evaluate(employeeId: Long, day: String, policy: ShiftPolicy, overlay: com.ubos.hr.domain.DayOverlay? = null): AttendanceResult {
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

    fun paidDays(employeeId: Long, fromDay: String, toDay: String): Double {
        var paid = 0.0
        db.readableDatabase.rawQuery("SELECT SUM(paid_days) FROM attendance_days WHERE employee_id=? AND day BETWEEN ? AND ?",
            arrayOf(employeeId.toString(), fromDay, toDay)).use {
            if (it.moveToFirst() && !it.isNull(0)) paid = it.getDouble(0)
        }
        return paid
    }

    /** Live status distribution for the dashboard chart. */
    fun statusCounts(): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        db.readableDatabase.rawQuery(
            "SELECT status, COUNT(*) FROM attendance_days GROUP BY status ORDER BY COUNT(*) DESC", null
        ).use { c ->
            while (c.moveToNext()) out[c.getString(0) ?: "UNKNOWN"] = c.getInt(1)
        }
        return out
    }

    fun days(employeeId: Long): List<AttendanceResult> {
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
    fun rulePack() = db.rulePack()

    fun saveRulePack(pack: com.ubos.hr.domain.RulePack) {
        if (!RbacPolicy.can(prefs.roleName, Permission.EDIT_STATUTORY)) {
            throw SecurityException("Only Payroll Administrator may change statutory rules")
        }
        db.saveRulePack(pack)
        audit.log("UPDATE_RULE_PACK", "statutory_rules", pack.id,
            "verified=${pack.verified} source=${pack.sourceRef}")
    }

    fun calculate(input: PayrollInput): PayrollResult = PayrollEngine.calculate(input)

    /** Superuser-only statutory unlock. A real source reference is mandatory. */
    fun attestRulePack(source: String): com.ubos.hr.domain.RulePack {
        if (!RbacPolicy.can(prefs.roleName, Permission.EDIT_STATUTORY)) {
            throw SecurityException("Only an authorized superuser/payroll administrator may attest statutory rules")
        }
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
        if (!RbacPolicy.can(prefs.roleName, Permission.CREATE_PAYROLL)) {
            throw SecurityException("Role ${prefs.roleName} cannot create payroll")
        }
        val from = "$period-01"; val to = "$period-31"
        val pack = db.rulePack()
        val runId = db.writableDatabase.insert("payroll_runs", null, android.content.ContentValues().apply {
            put("period", period); put("status", "DRAFT"); put("maker", maker)
            put("checker", ""); put("created_at", System.currentTimeMillis())
            put("rule_pack_json", com.ubos.hr.data.rulePackToJson(pack))
        })
        val dbw = db.writableDatabase
        db.allEmployees().filter { it.active }.forEach { e ->
            val paid = attendance.paidDays(e.id, from, to)
            val otMinutes = attendance.days(e.id).filter { it.day.startsWith(period) }.sumOf { it.otMinutes }
            val input = PayrollInput(
                employeeId = e.id, employeeCode = e.employeeCode,
                basic = e.basic, hra = e.hra, conveyance = e.conveyance,
                specialAllowance = e.specialAllowance, incentive = e.incentive,
                paidDays = paid.toInt().coerceAtMost(31), denominatorDays = 31,
                otHours = BigDecimal.valueOf(otMinutes.toLong()).divide(BigDecimal("60"), 2, java.math.RoundingMode.HALF_UP),
                bankAccount = e.bankAccount, stateCode = e.stateCode,
                pfApplicable = e.pfApplicable, esiApplicable = e.esiApplicable, rule = pack)
            val r = PayrollEngine.calculate(input)
            dbw.insert("payroll_results", null, android.content.ContentValues().apply {
                put("run_id", runId); put("employee_id", e.id); put("employee_code", e.employeeCode)
                put("gross", r.gross.toPlainString()); put("net", r.net.toPlainString())
                put("deductions", r.totalDeductions.toPlainString())
                put("employer_cost", r.employerCost.toPlainString())
                put("formula_version", r.formulaVersion); put("warnings", r.warnings.joinToString(","))
            })
        }
        audit.log("CREATE_PAYROLL_RUN", "payroll_runs", runId.toString(), "Draft run for $period by $maker")
        return runId
    }

    fun findings(runId: Long): List<com.ubos.hr.domain.AuditFinding> {
        var packJson = ""; var maker = ""; var checker = ""; var personCount = 0
        db.readableDatabase.rawQuery("SELECT rule_pack_json, maker, checker FROM payroll_runs WHERE _id=?",
            arrayOf(runId.toString())).use {
            if (it.moveToFirst()) { packJson = it.getString(0); maker = it.getString(1); checker = it.getString(2) }
        }
        val results = results(runId)
        val employees = db.allEmployees()
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM payroll_results WHERE run_id=?",
            arrayOf(runId.toString())).use { if (it.moveToFirst()) personCount = it.getInt(0) }
        var netTotal = Money.ZERO
        db.readableDatabase.rawQuery("SELECT net_total FROM payroll_runs WHERE _id=?", arrayOf(runId.toString())).use {
            if (it.moveToFirst()) netTotal = Money.of(it.getString(0))
        }
        return SmartAudit.run(BatchContext(
            results = results,
            employees = employees.map {
                EmployeeAuditRef(it.id, it.employeeCode, it.bankAccount, it.branchId, it.stateCode, it.active)
            },
            rulePack = if (packJson.isBlank()) db.rulePack() else jsonToRulePack(packJson),
            approvedRosterSize = personCount, maker = maker, checker = checker,
            bankAdviceTotal = netTotal, auditLogCount = audit.count()))
    }

    fun results(runId: Long): List<PayrollResult> {
        val out = mutableListOf<PayrollResult>()
        db.readableDatabase.rawQuery("SELECT * FROM payroll_results WHERE run_id=?", arrayOf(runId.toString())).use { c ->
            while (c.moveToNext()) out.add(PayrollResult(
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
                warnings = (c.getString(c.getColumnIndexOrThrow("warnings")) ?: "").split(",").filter { it.isNotBlank() },
                formulaVersion = c.getString(c.getColumnIndexOrThrow("formula_version"))))
        }
        return out
    }

    fun finalize(runId: Long, checker: String) {
        if (!RbacPolicy.can(prefs.roleName, Permission.FINALIZE_PAYROLL)) {
            throw SecurityException("Role ${prefs.roleName} cannot finalize payroll")
        }
        val issues = findings(runId).filter { !it.passed }
        if (issues.any { it.check.severity == "CRITICAL" }) {
            throw IllegalStateException("Cannot finalize: critical Smart Audit findings: " +
                issues.filter { it.check.severity == "CRITICAL" }.joinToString { it.check.code })
        }
        db.writableDatabase.update("payroll_runs", android.content.ContentValues().apply {
            put("status", "FINALIZED"); put("checker", checker); put("finalized_at", System.currentTimeMillis())
        }, "_id=? AND status='DRAFT'", arrayOf(runId.toString()))
        audit.log("FINALIZE_PAYROLL", "payroll_runs", runId.toString(),
            "Finalized by $checker after 19-point audit")
    }

    fun runs(): List<PayrollRunRow> {
        val out = mutableListOf<PayrollRunRow>()
        db.readableDatabase.rawQuery("SELECT * FROM payroll_runs ORDER BY created_at DESC LIMIT 30", null).use { c ->
            while (c.moveToNext()) out.add(PayrollRunRow(
                c.getLong(c.getColumnIndexOrThrow("_id")), c.getString(c.getColumnIndexOrThrow("period")),
                c.getString(c.getColumnIndexOrThrow("status")), c.getString(c.getColumnIndexOrThrow("maker")),
                c.getString(c.getColumnIndexOrThrow("checker")), c.getLong(c.getColumnIndexOrThrow("created_at")),
                if (c.isNull(c.getColumnIndexOrThrow("finalized_at"))) null else c.getLong(c.getColumnIndexOrThrow("finalized_at")),
                c.getInt(c.getColumnIndexOrThrow("headcount")),
                Money.of(c.getString(c.getColumnIndexOrThrow("net_total")))))
        }
        return out
    }
}

class RetailAuditRepository(private val db: UbosDbHelper, private val audit: AuditLogger) {
    fun items(): List<RetailItem> {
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
        db.writableDatabase.insertWithOnConflict("retail_audit_results", null, android.content.ContentValues().apply {
            put("store_id", storeId); put("day", day); put("item_id", itemId); put("status", status)
            put("note", note); put("auditor", auditor); put("updated_at", System.currentTimeMillis())
        }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        audit.log("RETAIL_AUDIT", "retail_audit_results", "$storeId:$day:$itemId", "$status - $note")
    }

    fun status(storeId: String, day: String, itemId: Long): String {
        var s = "PENDING"
        db.readableDatabase.rawQuery("SELECT status FROM retail_audit_results WHERE store_id=? AND day=? AND item_id=?",
            arrayOf(storeId, day, itemId.toString())).use { if (it.moveToFirst()) s = it.getString(0) }
        return s
    }

    fun score(storeId: String, day: String): Pair<Int, Int> {
        var pass = 0; var total = 0
        db.readableDatabase.rawQuery("SELECT status FROM retail_audit_results WHERE store_id=? AND day=?",
            arrayOf(storeId, day)).use {
            while (it.moveToNext()) { total++; if (it.getString(0) == "PASS") pass++ }
        }
        return pass to total
    }
}

class MasterStudioRepository(private val db: UbosDbHelper, private val audit: AuditLogger) {
    fun definitions(): List<MasterDefinition> {
        val out = mutableListOf<MasterDefinition>()
        db.readableDatabase.rawQuery("SELECT * FROM master_definitions WHERE active=1 ORDER BY name", null).use { c ->
            while (c.moveToNext()) out.add(MasterDefinition(
                c.getLong(c.getColumnIndexOrThrow("_id")), c.getString(c.getColumnIndexOrThrow("name")),
                jsonToFields(c.getString(c.getColumnIndexOrThrow("fields_json")))))
        }
        return out
    }

    fun addDefinition(name: String, fields: List<MasterField>): Long {
        val id = db.writableDatabase.insert("master_definitions", null, android.content.ContentValues().apply {
            put("name", name); put("fields_json", fieldsToJson(fields)); put("active", 1)
        })
        audit.log("CREATE_MASTER", "master_definitions", id.toString(), "No-code master '$name' with ${fields.size} fields")
        return id
    }

    fun records(definitionId: Long): List<Pair<Long, JSONObject>> {
        val out = mutableListOf<Pair<Long, JSONObject>>()
        db.readableDatabase.rawQuery("SELECT * FROM master_records WHERE definition_id=? ORDER BY _id DESC LIMIT 200",
            arrayOf(definitionId.toString())).use { c ->
            while (c.moveToNext()) out.add(c.getLong(c.getColumnIndexOrThrow("_id")) to
                JSONObject(c.getString(c.getColumnIndexOrThrow("values_json"))))
        }
        return out
    }

    fun addRecord(definitionId: Long, values: JSONObject) {
        db.writableDatabase.insert("master_records", null, android.content.ContentValues().apply {
            put("definition_id", definitionId); put("values_json", values.toString())
            put("revision", 1); put("updated_at", System.currentTimeMillis())
        })
        audit.log("CREATE_MASTER_RECORD", "master_records", definitionId.toString(), values.toString())
    }
}
