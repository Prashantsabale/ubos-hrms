package com.ubos.hr.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ubos.hr.domain.Money
import com.ubos.hr.domain.StatutoryRules
import java.math.BigDecimal

class UbosDbHelper(context: Context) : SQLiteOpenHelper(context, "ubos.db", null, DB_VERSION) {

    companion object {
        const val DB_VERSION = 2

        // The first five columns preserve the authoritative employee schema from the specification.
        private const val CREATE_EMPLOYEES = """
            CREATE TABLE employees (
              _id INTEGER PRIMARY KEY AUTOINCREMENT,
              name TEXT NOT NULL,
              position TEXT,
              salary REAL DEFAULT 0,
              hire_date TEXT NOT NULL,
              exit_date TEXT DEFAULT '',
              employee_code TEXT UNIQUE,
              branch_id TEXT DEFAULT 'B1',
              department_id TEXT DEFAULT 'RETAIL',
              designation TEXT DEFAULT '',
              role_name TEXT DEFAULT 'Employee (System)',
              active INTEGER DEFAULT 1,
              bank_account TEXT DEFAULT '',
              state_code TEXT DEFAULT 'MH',
              pf_applicable INTEGER DEFAULT 1,
              esi_applicable INTEGER DEFAULT 1,
              basic TEXT DEFAULT '0',
              hra TEXT DEFAULT '0',
              conveyance TEXT DEFAULT '0',
              special_allowance TEXT DEFAULT '0',
              incentive TEXT DEFAULT '0',
              revision INTEGER DEFAULT 1,
              updated_at INTEGER DEFAULT 0
            )"""

        // Open attendance exceptions block payroll finalization until an authorized approval.
        private const val CREATE_PAYROLL_EXCEPTIONS = """CREATE TABLE IF NOT EXISTS payroll_exceptions (
            _id INTEGER PRIMARY KEY AUTOINCREMENT,
            run_id INTEGER NOT NULL,
            employee_id INTEGER NOT NULL,
            type TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'OPEN',
            created_at INTEGER,
            resolved_at INTEGER,
            resolved_by TEXT DEFAULT '',
            note TEXT DEFAULT '',
            UNIQUE(run_id, employee_id, type))"""

        private val OTHER_TABLES = listOf(
            CREATE_PAYROLL_EXCEPTIONS,
            """CREATE TABLE users (_id INTEGER PRIMARY KEY AUTOINCREMENT, employee_id INTEGER,
                name TEXT, role_name TEXT, branch_id TEXT, department_id TEXT, active INTEGER DEFAULT 1)""",
            """CREATE TABLE attendance_punches (_id INTEGER PRIMARY KEY AUTOINCREMENT, employee_id INTEGER NOT NULL,
                shift_date TEXT NOT NULL, epoch_ms INTEGER NOT NULL, source TEXT DEFAULT 'MANUAL',
                synced INTEGER DEFAULT 0, idempotency_key TEXT, UNIQUE(employee_id, epoch_ms, source))""",
            """CREATE TABLE attendance_days (_id INTEGER PRIMARY KEY AUTOINCREMENT, employee_id INTEGER NOT NULL,
                day TEXT NOT NULL, status TEXT, late_minutes INTEGER DEFAULT 0, early_minutes INTEGER DEFAULT 0,
                worked_minutes INTEGER DEFAULT 0, ot_minutes INTEGER DEFAULT 0, paid_days REAL DEFAULT 0,
                flags TEXT DEFAULT '', overlay TEXT DEFAULT '', UNIQUE(employee_id, day))""",
            """CREATE TABLE payroll_runs (_id INTEGER PRIMARY KEY AUTOINCREMENT, period TEXT NOT NULL,
                status TEXT NOT NULL, maker TEXT, checker TEXT, created_at INTEGER, finalized_at INTEGER,
                rule_pack_json TEXT, bank_advice_total TEXT DEFAULT '0', headcount INTEGER DEFAULT 0,
                net_total TEXT DEFAULT '0')""",
            """CREATE TABLE payroll_results (_id INTEGER PRIMARY KEY AUTOINCREMENT, run_id INTEGER NOT NULL,
                employee_id INTEGER NOT NULL, employee_code TEXT, gross TEXT, net TEXT, deductions TEXT,
                employer_cost TEXT, formula_version TEXT, warnings TEXT, payload_json TEXT,
                UNIQUE(run_id, employee_id))""",
            """CREATE TABLE statutory_rules (id TEXT PRIMARY KEY, jurisdiction TEXT, version TEXT,
                effective_from TEXT, effective_to TEXT, verified INTEGER DEFAULT 0, json TEXT NOT NULL,
                approved_by TEXT DEFAULT '')""",
            """CREATE TABLE retail_audit_templates (_id INTEGER PRIMARY KEY AUTOINCREMENT, store_type TEXT,
                title TEXT, version TEXT, active INTEGER DEFAULT 1)""",
            """CREATE TABLE retail_audit_items (_id INTEGER PRIMARY KEY AUTOINCREMENT, template_id INTEGER,
                seq INTEGER, category TEXT, title TEXT, severity TEXT, description TEXT)""",
            """CREATE TABLE retail_audit_results (_id INTEGER PRIMARY KEY AUTOINCREMENT, store_id TEXT,
                day TEXT, item_id INTEGER, status TEXT, note TEXT, auditor TEXT, updated_at INTEGER,
                UNIQUE(store_id, day, item_id))""",
            """CREATE TABLE master_definitions (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE,
                fields_json TEXT, active INTEGER DEFAULT 1)""",
            """CREATE TABLE master_records (_id INTEGER PRIMARY KEY AUTOINCREMENT, definition_id INTEGER,
                values_json TEXT, revision INTEGER DEFAULT 1, updated_at INTEGER)""",
            """CREATE TABLE outbox (_id INTEGER PRIMARY KEY AUTOINCREMENT, entity TEXT, entity_id TEXT,
                operation TEXT, payload TEXT, idempotency_key TEXT UNIQUE, revision INTEGER DEFAULT 1,
                attempts INTEGER DEFAULT 0, next_retry_at INTEGER DEFAULT 0, status TEXT DEFAULT 'PENDING',
                last_error TEXT DEFAULT '', created_at INTEGER)""",
            """CREATE TABLE audit_log (_id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, actor TEXT,
                role TEXT, action TEXT, entity TEXT, entity_id TEXT, detail TEXT,
                before_hash TEXT DEFAULT '', after_hash TEXT DEFAULT '')""",
            """CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT)""",
        )

        private val RETAIL_ITEMS = listOf(
            "Cash float counted and tallied|Cash|HIGH",
            "Previous-day cash closure signed|CLOSE|MEDIUM",
            "POS terminals online and time-synced|SYSTEM|MEDIUM",
            "Physical stock count vs system for high-value SKUs|STOCK|CRITICAL",
            "In-transit stock reconciled with transfer notes|STOCK|HIGH",
            "Damaged/repair goods segregated and tagged|STOCK|MEDIUM",
            "Hallmark/HUID references present on jewellery|JEWELLERY|CRITICAL",
            "Karat/purity verification marks legible|JEWELLERY|CRITICAL",
            "Gross and net weights recorded with stone weight|JEWELLERY|HIGH",
            "Making-charge rule matches approved price list|JEWELLERY|HIGH",
            "Barcode/tag matches item master|JEWELLERY|HIGH",
            "Old-gold exchange valuation sheet approved|JEWELLERY|HIGH",
            "Scheme/advance register reconciled|RECORDS|MEDIUM",
            "GST invoices and e-way bills filed|COMPLIANCE|HIGH",
            "Complaint log reviewed with CAPA owners|COMPLIANCE|MEDIUM",
            "Weighing scale calibration certificate valid|COMPLIANCE|HIGH",
            "Fire extinguishers and exits accessible|SAFETY|HIGH",
            "CCTV coverage and retention checked|SAFETY|MEDIUM",
            "Staff attendance and shift roster posted|STAFF|MEDIUM",
            "SoD: counter operator ≠ approver for discounts|STAFF|HIGH",
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_EMPLOYEES)
        OTHER_TABLES.forEach(db::execSQL)
        seed(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Additive-only policy: existing rows and columns are preserved; nothing is dropped.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE employees ADD COLUMN exit_date TEXT DEFAULT ''")
            db.execSQL(CREATE_PAYROLL_EXCEPTIONS)
        }
    }

    private fun seed(db: SQLiteDatabase) {
        val rule = StatutoryRules.illustrativePack()
        db.insert("statutory_rules", null, ContentValues().apply {
            put("id", rule.id); put("jurisdiction", rule.jurisdiction); put("version", rule.version)
            put("effective_from", rule.effectiveFrom); put("effective_to", rule.effectiveTo)
            put("verified", 0); put("json", rulePackToJson(rule)); put("approved_by", "")
        })
        db.insert("retail_audit_templates", null, ContentValues().apply {
            put("store_type", "JEWELLERY_RETAIL"); put("title", "Multi-store retail audit checklist")
            put("version", "1.0"); put("active", 1)
        })
        RETAIL_ITEMS.forEachIndexed { index, spec ->
            val parts = spec.split("|")
            db.insert("retail_audit_items", null, ContentValues().apply {
                put("template_id", 1); put("seq", index + 1); put("category", parts[1])
                put("title", parts[0]); put("severity", parts[2]); put("description", parts[0])
            })
        }
        listOf(
            MasterDefinition(0, "Branches", listOf(
                MasterField("code", "TEXT", true), MasterField("name", "TEXT", true),
                MasterField("state", "SELECT", true, listOf("MH", "KA", "DL")))),
            MasterDefinition(0, "Shifts", listOf(
                MasterField("code", "TEXT", true), MasterField("start", "TIME", true),
                MasterField("end", "TIME", true), MasterField("grace_minutes", "NUMBER"))),
            MasterDefinition(0, "Pay Components", listOf(
                MasterField("name", "TEXT", true), MasterField("type", "SELECT", true, listOf("EARNING", "DEDUCTION")),
                MasterField("taxable", "BOOLEAN"))),
        ).forEach { def ->
            db.insert("master_definitions", null, ContentValues().apply {
                put("name", def.name); put("fields_json", fieldsToJson(def.fields)); put("active", 1)
            })
        }
        val demo = listOf(
            "Prashant Sabale|HR Manager|85000|2024-01-15|B1|ADMIN|EMP-001",
            "Anita Deshmukh|Branch Manager|62000|2023-06-01|B1|RETAIL|EMP-002",
            "Rohan Kulkarni|Sales Executive|34000|2025-02-10|B1|SALES|EMP-003",
            "Meera Iyer|Accountant|45000|2024-09-05|B2|FINANCE|EMP-004",
            "Suresh Patil|Store Keeper|28000|2025-04-21|B2|RETAIL|EMP-005",
            "Kavita Rao|HR Executive|38000|2025-07-11|B1|ADMIN|EMP-006",
            "Vikram Shetty|Auditor|55000|2023-11-30|B2|AUDIT|EMP-007",
            "Neha Sharma|Cashier|26000|2026-01-05|B2|RETAIL|EMP-008",
        )
        demo.forEach { row ->
            val p = row.split("|")
            db.insert("employees", null, employeeValues(
                Employee(name = p[0], position = p[1], salary = Money.of(p[2]), hireDate = p[3],
                    branchId = p[4], departmentId = p[5], employeeCode = p[6],
                    bankAccount = "ACCT-${p[6].takeLast(3)}", stateCode = "MH")))
        }
        db.insert("settings", null, ContentValues().apply { put("key", "sync_strategy"); put("value", "MANUAL") })
        db.insert("settings", null, ContentValues().apply { put("key", "gateway_url"); put("value", "") })
    }

    internal fun employeeValues(e: Employee): ContentValues = ContentValues().apply {
        if (e.id > 0) put("_id", e.id)
        put("name", e.name); put("position", e.position)
        put("salary", e.salary.toDouble()); put("hire_date", e.hireDate)
        put("exit_date", e.exitDate)
        put("employee_code", e.employeeCode); put("branch_id", e.branchId)
        put("department_id", e.departmentId); put("designation", e.designation)
        put("role_name", e.roleName); put("active", if (e.active) 1 else 0)
        put("bank_account", e.bankAccount); put("state_code", e.stateCode)
        put("pf_applicable", if (e.pfApplicable) 1 else 0)
        put("esi_applicable", if (e.esiApplicable) 1 else 0)
        put("basic", e.basic.toPlainString()); put("hra", e.hra.toPlainString())
        put("conveyance", e.conveyance.toPlainString())
        put("special_allowance", e.specialAllowance.toPlainString())
        put("incentive", e.incentive.toPlainString())
        put("revision", e.revision); put("updated_at", System.currentTimeMillis())
    }

    // ---- Required public API from the original UBOS specification -------------------------

    fun addEmployee(name: String, position: String, salary: Double, hireDate: String): Long =
        writableDatabase.insert("employees", null, ContentValues().apply {
            put("name", name); put("position", position); put("salary", salary)
            put("hire_date", hireDate); put("employee_code", "EMP-${System.currentTimeMillis() % 100000}")
            put("updated_at", System.currentTimeMillis())
        })

    fun getAllEmployees(): Cursor = readableDatabase.rawQuery(
        "SELECT _id, name, position, salary, hire_date FROM employees ORDER BY name ASC", null)

    fun updateEmployee(id: Long, name: String, position: String, salary: Double, hireDate: String): Int =
        writableDatabase.update("employees", ContentValues().apply {
            put("name", name); put("position", position); put("salary", salary); put("hire_date", hireDate)
            put("revision", revisionOf(id) + 1); put("updated_at", System.currentTimeMillis())
        }, "_id=?", arrayOf(id.toString()))

    fun deleteEmployee(id: Long): Int =
        writableDatabase.delete("employees", "_id=?", arrayOf(id.toString()))

    fun getEmployee(id: Long): MatrixCursor {
        val cursor = readableDatabase.rawQuery(
            "SELECT _id, name, position, salary, hire_date FROM employees WHERE _id=?", arrayOf(id.toString()))
        val result = MatrixCursor(arrayOf("_id", "name", "position", "salary", "hire_date"))
        cursor.use {
            if (it.moveToFirst()) {
                result.addRow(arrayOf(it.getLong(0), it.getString(1), it.getString(2),
                    it.getDouble(3), it.getString(4)))
            }
        }
        return result
    }

    // ---- Extended API ---------------------------------------------------------------------

    private fun revisionOf(id: Long): Long {
        val c = readableDatabase.rawQuery("SELECT revision FROM employees WHERE _id=?", arrayOf(id.toString()))
        return c.use { if (it.moveToFirst()) it.getLong(0) else 0L }
    }

    internal fun cursorToEmployee(c: Cursor): Employee = Employee(
        id = c.getLong(c.getColumnIndexOrThrow("_id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        position = c.getString(c.getColumnIndexOrThrow("position")) ?: "",
        salary = Money.of(c.getString(c.getColumnIndexOrThrow("basic"))),
        hireDate = c.getString(c.getColumnIndexOrThrow("hire_date")),
        exitDate = c.getString(c.getColumnIndexOrThrow("exit_date")) ?: "",
        employeeCode = c.getString(c.getColumnIndexOrThrow("employee_code")) ?: "",
        branchId = c.getString(c.getColumnIndexOrThrow("branch_id")) ?: "",
        departmentId = c.getString(c.getColumnIndexOrThrow("department_id")) ?: "",
        designation = c.getString(c.getColumnIndexOrThrow("designation")) ?: "",
        roleName = c.getString(c.getColumnIndexOrThrow("role_name")) ?: "Employee (System)",
        active = c.getInt(c.getColumnIndexOrThrow("active")) == 1,
        bankAccount = c.getString(c.getColumnIndexOrThrow("bank_account")) ?: "",
        stateCode = c.getString(c.getColumnIndexOrThrow("state_code")) ?: "MH",
        pfApplicable = c.getInt(c.getColumnIndexOrThrow("pf_applicable")) == 1,
        esiApplicable = c.getInt(c.getColumnIndexOrThrow("esi_applicable")) == 1,
        basic = Money.of(c.getString(c.getColumnIndexOrThrow("basic"))),
        hra = Money.of(c.getString(c.getColumnIndexOrThrow("hra"))),
        conveyance = Money.of(c.getString(c.getColumnIndexOrThrow("conveyance"))),
        specialAllowance = Money.of(c.getString(c.getColumnIndexOrThrow("special_allowance"))),
        incentive = Money.of(c.getString(c.getColumnIndexOrThrow("incentive"))),
        revision = c.getLong(c.getColumnIndexOrThrow("revision")),
    )

    fun allEmployees(): List<Employee> {
        val list = mutableListOf<Employee>()
        readableDatabase.rawQuery("SELECT * FROM employees ORDER BY name ASC", null).use { c ->
            while (c.moveToNext()) list.add(cursorToEmployee(c))
        }
        return list
    }

    fun employee(id: Long): Employee? {
        var result: Employee? = null
        readableDatabase.rawQuery("SELECT * FROM employees WHERE _id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToNext()) result = cursorToEmployee(c)
        }
        return result
    }

    fun insertEmployee(e: Employee): Long = writableDatabase.insert("employees", null, employeeValues(e))

    fun updateFullEmployee(e: Employee): Int = writableDatabase.update("employees", employeeValues(e),
        "_id=?", arrayOf(e.id.toString()))

    fun setting(key: String, default: String = ""): String {
        var v = default
        readableDatabase.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use {
            if (it.moveToFirst()) v = it.getString(0)
        }
        return v
    }

    fun saveSetting(key: String, value: String) {
        writableDatabase.insertWithOnConflict("settings", null, ContentValues().apply {
            put("key", key); put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun rulePack(): com.ubos.hr.domain.RulePack {
        var json = ""
        readableDatabase.rawQuery("SELECT json FROM statutory_rules LIMIT 1", null).use {
            if (it.moveToFirst()) json = it.getString(0)
        }
        return if (json.isBlank()) StatutoryRules.illustrativePack() else jsonToRulePack(json)
    }

    fun saveRulePack(rule: com.ubos.hr.domain.RulePack) {
        writableDatabase.update("statutory_rules", ContentValues().apply {
            put("jurisdiction", rule.jurisdiction); put("version", rule.version)
            put("json", rulePackToJson(rule)); put("verified", if (rule.verified) 1 else 0)
            put("approved_by", rule.approvedBy); put("effective_from", rule.effectiveFrom)
            put("effective_to", rule.effectiveTo)
        }, "id=?", arrayOf(rule.id))
    }
}
