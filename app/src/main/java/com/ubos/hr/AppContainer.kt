package com.ubos.hr

import android.content.Context
import com.ubos.hr.data.AppPrefs
import com.ubos.hr.data.AttendanceRepository
import com.ubos.hr.data.AuditLogger
import com.ubos.hr.data.EmployeeRepository
import com.ubos.hr.data.MasterStudioRepository
import com.ubos.hr.data.PayrollRepository
import com.ubos.hr.data.RetailAuditRepository
import com.ubos.hr.data.SyncEngine
import com.ubos.hr.data.UbosDbHelper

object AppContainer {
    @Volatile private var initialized = false
    lateinit var db: UbosDbHelper private set
    lateinit var prefs: AppPrefs private set
    lateinit var audit: AuditLogger private set
    lateinit var sync: SyncEngine private set
    lateinit var employees: EmployeeRepository private set
    lateinit var attendance: AttendanceRepository private set
    lateinit var payroll: PayrollRepository private set
    lateinit var retail: RetailAuditRepository private set
    lateinit var masters: MasterStudioRepository private set

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        db = UbosDbHelper(app)
        prefs = AppPrefs(app)
        audit = AuditLogger(db, prefs)
        sync = SyncEngine(db, prefs)
        employees = EmployeeRepository(db, prefs, audit, sync)
        attendance = AttendanceRepository(db, audit, sync, prefs)
        payroll = PayrollRepository(db, prefs, audit, attendance)
        retail = RetailAuditRepository(db, audit, prefs)
        masters = MasterStudioRepository(db, audit, prefs)
        initialized = true
    }
}
