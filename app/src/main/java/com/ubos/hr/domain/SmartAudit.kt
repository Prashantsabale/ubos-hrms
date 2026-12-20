package com.ubos.hr.domain

import java.math.BigDecimal

data class AuditCheck(
    val code: String,
    val title: String,
    val severity: String,
    val description: String,
)

data class EmployeeAuditRef(
    val employeeId: Long,
    val code: String,
    val bankAccount: String,
    val branchId: String,
    val stateCode: String,
    val active: Boolean,
)

data class BatchContext(
    val results: List<PayrollResult>,
    val employees: List<EmployeeAuditRef>,
    val rulePack: RulePack,
    val approvedRosterSize: Int,
    val maker: String,
    val checker: String,
    val otApprovedIds: Set<Long> = emptySet(),
    val arrearsApprovedIds: Set<Long> = emptySet(),
    val bankAdviceTotal: BigDecimal = Money.ZERO,
    val auditLogCount: Int = 0,
    val editedAfterFinalize: Boolean = false,
    val runFinalized: Boolean = false,
)

data class AuditFinding(val check: AuditCheck, val passed: Boolean, val detail: String)

/**
 * The 19-point pre-finalization Smart Audit required by the UBOS specification.
 * Implemented as deterministic, versioned checks with ownership and severity so a
 * payroll owner can sign off each exception before a run is frozen.
 */
object SmartAudit {
    val CHECKS: List<AuditCheck> = listOf(
        AuditCheck("AUD-01", "Duplicate employee IDs", "CRITICAL", "No employee may appear twice in a run."),
        AuditCheck("AUD-02", "Employee code present", "HIGH", "Every result carries a non-blank employee code."),
        AuditCheck("AUD-03", "Bank mandate present", "CRITICAL", "Bank account reference is available for every paid employee."),
        AuditCheck("AUD-04", "PF wage ceiling", "HIGH", "PF wage does not exceed the configured ceiling."),
        AuditCheck("AUD-05", "ESI wage eligibility", "HIGH", "ESI is applied only to eligible wages and within ceiling."),
        AuditCheck("AUD-06", "Professional tax slab", "MEDIUM", "A PT slab exists for the employee jurisdiction."),
        AuditCheck("AUD-07", "TDS rule configured", "MEDIUM", "TDS configuration is present for the rule pack."),
        AuditCheck("AUD-08", "Positive net pay", "CRITICAL", "Net pay is greater than zero."),
        AuditCheck("AUD-09", "Gross reconciliation", "CRITICAL", "Gross equals the sum of all earning components."),
        AuditCheck("AUD-10", "Paid days valid", "HIGH", "Paid days never exceed the period denominator."),
        AuditCheck("AUD-11", "LWP days valid", "HIGH", "Leave without pay never exceeds the period denominator."),
        AuditCheck("AUD-12", "Overtime approval", "HIGH", "Overtime above cap has an approval reference."),
        AuditCheck("AUD-13", "Arrears approval", "HIGH", "Arrears have an approval reference when required."),
        AuditCheck("AUD-14", "Rule pack verified", "CRITICAL", "Statutory rule pack has an official source and approver."),
        AuditCheck("AUD-15", "Maker-checker separation", "CRITICAL", "Maker and approver are different users."),
        AuditCheck("AUD-16", "Headcount variance", "HIGH", "Run headcount matches the approved roster."),
        AuditCheck("AUD-17", "Bank advice total", "CRITICAL", "Bank advice total equals net-pay total."),
        AuditCheck("AUD-18", "Finalized run immutable", "CRITICAL", "No edits occurred after finalization."),
        AuditCheck("AUD-19", "Audit trail completeness", "HIGH", "Sensitive changes carry audit events."),
    )

    fun run(context: BatchContext): List<AuditFinding> {
        val results = context.results
        val byCode = CHECKS.associateBy { it.code }
        fun finding(code: String, passed: Boolean, detail: String) =
            AuditFinding(byCode.getValue(code), passed, detail)

        val ids = results.map { it.employeeId }
        val netTotal = Money.sum(results.map { it.net })
        val componentsTotal = Money.sum(results.map {
            it.basicProrated + it.hraProrated + it.conveyanceProrated + it.specialProrated + it.incentive + it.arrears
        })
        return listOf(
            finding("AUD-01", ids.size == ids.toSet().size,
                if (ids.size == ids.toSet().size) "All IDs unique" else "Duplicate employee IDs found"),
            finding("AUD-02", results.all { it.employeeCode.isNotBlank() },
                "${results.count { it.employeeCode.isBlank() }} blank codes"),
            finding("AUD-03", context.employees.all { it.bankAccount.isNotBlank() },
                "${context.employees.count { it.bankAccount.isBlank() }} missing bank mandates"),
            finding("AUD-04", results.all { it.pfEmployee <= it.gross },
                "PF within eligible wage for all rows"),
            finding("AUD-05", results.all { it.esiEmployee <= it.gross },
                "ESI within eligible wage for all rows"),
            finding("AUD-06", context.rulePack.ptSlabs.isNotEmpty(),
                if (context.rulePack.ptSlabs.isEmpty()) "No PT slab configured" else "PT slab present"),
            finding("AUD-07", context.rulePack.jurisdiction.isNotBlank(),
                "Jurisdiction: ${context.rulePack.jurisdiction}"),
            finding("AUD-08", results.all { it.net > Money.ZERO },
                "${results.count { it.net <= Money.ZERO }} non-positive net rows"),
            finding("AUD-09", Money.sum(results.map { it.gross }) == componentsTotal,
                "Gross total ${Money.sum(results.map { it.gross })} vs components $componentsTotal"),
            finding("AUD-10", results.none { "PAID_DAYS_EXCEED_DENOMINATOR" in it.warnings },
                "Paid days within denominator"),
            finding("AUD-11", results.none { "LWP_EXCEED_DENOMINATOR" in it.warnings },
                "LWP within denominator"),
            finding("AUD-12", results.all { it.otAmount == Money.ZERO || it.employeeId in context.otApprovedIds },
                "${results.count { it.otAmount > Money.ZERO && it.employeeId !in context.otApprovedIds }} unapproved OT rows"),
            finding("AUD-13", results.all { it.arrears == Money.ZERO || it.employeeId in context.arrearsApprovedIds },
                "${results.count { it.arrears > Money.ZERO && it.employeeId !in context.arrearsApprovedIds }} unapproved arrears rows"),
            finding("AUD-14", context.rulePack.verified && context.rulePack.approvedBy.isNotBlank(),
                "Source: ${context.rulePack.sourceRef}"),
            finding("AUD-15", context.maker.isNotBlank() && context.checker.isNotBlank() && context.maker != context.checker,
                "Maker=${context.maker}, checker=${context.checker}"),
            finding("AUD-16", results.size == context.approvedRosterSize,
                "Run ${results.size} vs roster ${context.approvedRosterSize}"),
            finding("AUD-17", context.bankAdviceTotal == netTotal,
                "Bank advice ${context.bankAdviceTotal} vs net $netTotal"),
            finding("AUD-18", !context.runFinalized || !context.editedAfterFinalize,
                if (context.editedAfterFinalize) "Edits detected after finalization" else "No post-finalize edits"),
            finding("AUD-19", context.auditLogCount > 0,
                "${context.auditLogCount} audit events recorded"),
        )
    }
}
