package com.ubos.hr.data

import com.ubos.hr.domain.Money
import com.ubos.hr.domain.ScopedTarget
import java.math.BigDecimal

data class Employee(
    val id: Long = 0,
    val name: String,
    val position: String = "",
    val salary: BigDecimal = Money.ZERO,
    val hireDate: String,
    /** Optional last working date (YYYY-MM-DD). Payroll prorates through this date. */
    val exitDate: String = "",
    val employeeCode: String = "",
    override val branchId: String = "",
    override val departmentId: String = "",
    val designation: String = "",
    val roleName: String = "Employee (System)",
    val active: Boolean = true,
    val bankAccount: String = "",
    val stateCode: String = "MH",
    val pfApplicable: Boolean = true,
    val esiApplicable: Boolean = true,
    val basic: BigDecimal = salary,
    val hra: BigDecimal = Money.ZERO,
    val conveyance: BigDecimal = Money.ZERO,
    val specialAllowance: BigDecimal = Money.ZERO,
    val incentive: BigDecimal = Money.ZERO,
    val revision: Long = 1,
) : ScopedTarget {
    override val employeeId: Long get() = id
}

data class RetailItem(
    val id: Long,
    val templateId: Long,
    val seq: Int,
    val category: String,
    val title: String,
    val severity: String,
    val description: String,
)

data class MasterField(val name: String, val type: String, val required: Boolean = false, val options: List<String> = emptyList())

data class MasterDefinition(val id: Long, val name: String, val fields: List<MasterField>, val active: Boolean = true)

data class AuditEvent(
    val id: Long,
    val ts: Long,
    val actor: String,
    val role: String,
    val action: String,
    val entity: String,
    val entityId: String,
    val detail: String,
)

data class PayrollExceptionRow(
    val id: Long,
    val runId: Long,
    val employeeId: Long,
    val employeeCode: String,
    val employeeName: String,
    val type: String,
    val status: String,
    val createdAt: Long,
    val resolvedAt: Long?,
    val resolvedBy: String,
    val note: String,
)

data class PayrollRunRow(
    val id: Long,
    val period: String,
    val status: String,
    val maker: String,
    val checker: String,
    val createdAt: Long,
    val finalizedAt: Long?,
    val headcount: Int,
    val netTotal: BigDecimal,
)
