package com.ubos.hr.domain

import java.math.BigDecimal

data class PayrollInput(
    val employeeId: Long,
    val employeeCode: String,
    val basic: BigDecimal,
    val hra: BigDecimal = Money.ZERO,
    val conveyance: BigDecimal = Money.ZERO,
    val specialAllowance: BigDecimal = Money.ZERO,
    val incentive: BigDecimal = Money.ZERO,
    val arrears: BigDecimal = Money.ZERO,
    val paidDays: Int,
    val denominatorDays: Int,
    val lwpDays: Int = 0,
    val otHours: BigDecimal = Money.ZERO,
    val loanRecovery: BigDecimal = Money.ZERO,
    val bankAccount: String = "",
    val stateCode: String = "MH",
    val pfApplicable: Boolean = true,
    val esiApplicable: Boolean = true,
    val rule: RulePack,
    val formulaVersion: String = "1.0",
)

data class PayrollResult(
    val employeeId: Long,
    val employeeCode: String,
    val basicProrated: BigDecimal,
    val hraProrated: BigDecimal,
    val conveyanceProrated: BigDecimal,
    val specialProrated: BigDecimal,
    val incentive: BigDecimal,
    val arrears: BigDecimal,
    val gross: BigDecimal,
    val lwpDeduction: BigDecimal,
    val otAmount: BigDecimal,
    val pfEmployee: BigDecimal,
    val pfEmployer: BigDecimal,
    val esiEmployee: BigDecimal,
    val esiEmployer: BigDecimal,
    val professionalTax: BigDecimal,
    val lwf: BigDecimal,
    val tds: BigDecimal,
    val loanRecovery: BigDecimal,
    val totalDeductions: BigDecimal,
    val net: BigDecimal,
    val employerCost: BigDecimal,
    val warnings: List<String>,
    val formulaVersion: String,
)

/** Deterministic, versioned gross-to-net engine using exact decimals. */
object PayrollEngine {
    fun calculate(input: PayrollInput): PayrollResult {
        val warnings = mutableListOf<String>()
        if (!input.rule.verified) warnings.add("RULE_PACK_UNVERIFIED")
        val denom = if (input.denominatorDays <= 0) 30 else input.denominatorDays
        val paid = input.paidDays.coerceIn(0, denom)
        if (input.paidDays > denom) warnings.add("PAID_DAYS_EXCEED_DENOMINATOR")
        if (input.lwpDays > denom) warnings.add("LWP_EXCEED_DENOMINATOR")

        val basic = Money.divide(input.basic, denom) * BigDecimal(paid)
        val hra = Money.divide(input.hra, denom) * BigDecimal(paid)
        val conveyance = Money.divide(input.conveyance, denom) * BigDecimal(paid)
        val special = Money.divide(input.specialAllowance, denom) * BigDecimal(paid)
        val gross = Money.sum(listOf(basic, hra, conveyance, special, input.incentive, input.arrears))

        val fixedWage = Money.sum(listOf(basic, hra, conveyance, special))
        val lwp = if (input.lwpDays > 0 && denom > 0) Money.divide(fixedWage, denom) * BigDecimal(input.lwpDays)
                  else Money.ZERO
        val cappedOtHours = minOf(input.otHours, BigDecimal(input.rule.otHourCap))
        if (input.otHours > BigDecimal(input.rule.otHourCap)) warnings.add("OT_CAPPED")
        val otAmount = Money.multiply(cappedOtHours * (basic / BigDecimal(denom)), input.rule.otHourlyMultiplier)

        val pfWage = minOf(fixedWage, input.rule.pfWageCeiling)
        val pfEmployee = if (input.pfApplicable && input.rule.pfApplicable) Money.multiply(pfWage, input.rule.pfRate) else Money.ZERO
        val pfEmployer = pfEmployee
        val esiWage = minOf(fixedWage, input.rule.esiWageCeiling)
        val esiApplicable = input.esiApplicable && input.rule.esiApplicable && fixedWage <= input.rule.esiWageCeiling
        val esiEmployee = if (esiApplicable) Money.multiply(esiWage, input.rule.esiEmployeeRate) else Money.ZERO
        val esiEmployer = if (esiApplicable) Money.multiply(esiWage, input.rule.esiEmployerRate) else Money.ZERO

        val pt = input.rule.ptSlabs.firstOrNull { slab ->
            fixedWage >= slab.from && (slab.to == null || fixedWage <= slab.to)
        }?.amount ?: Money.ZERO
        if (input.rule.ptSlabs.isEmpty()) warnings.add("PT_SLAB_MISSING")
        val lwf = Money.divide(input.rule.lwfAnnual, 12)
        val taxable = gross - pfEmployee - esiEmployee - pt - lwf
        val tds = if (taxable > Money.ZERO) Money.multiply(taxable, input.rule.tdsRate) else Money.ZERO
        if (input.bankAccount.isBlank()) warnings.add("BANK_ACCOUNT_MISSING")
        if (input.employeeCode.isBlank()) warnings.add("EMPLOYEE_CODE_MISSING")
        if (input.arrears > Money.ZERO && input.rule.arrearsRequiresApproval) warnings.add("ARREARS_APPROVAL_REQUIRED")

        val deductions = Money.sum(listOf(lwp, pfEmployee, esiEmployee, pt, lwf, tds, input.loanRecovery))
        val net = gross - deductions
        if (net <= Money.ZERO) warnings.add("NON_POSITIVE_NET")
        val employerCost = Money.sum(listOf(gross, pfEmployer, esiEmployer, lwf))
        return PayrollResult(input.employeeId, input.employeeCode,
            Money.round(basic), Money.round(hra), Money.round(conveyance), Money.round(special),
            Money.round(input.incentive), Money.round(input.arrears), Money.round(gross), Money.round(lwp),
            Money.round(otAmount), pfEmployee, pfEmployer, esiEmployee, esiEmployer, pt, lwf, tds,
            Money.round(input.loanRecovery), Money.round(deductions), Money.round(net), employerCost,
            warnings.distinct(), input.formulaVersion)
    }
}
