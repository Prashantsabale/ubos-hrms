package com.ubos.hr.data

import com.ubos.hr.domain.Money
import com.ubos.hr.domain.PtSlab
import com.ubos.hr.domain.RulePack
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

internal fun rulePackToJson(rule: RulePack): String {
    val slabs = JSONArray()
    rule.ptSlabs.forEach {
        slabs.put(JSONObject().put("from", it.from.toPlainString())
            .put("to", it.to?.toPlainString())
            .put("amount", it.amount.toPlainString()))
    }
    return JSONObject()
        .put("id", rule.id).put("jurisdiction", rule.jurisdiction).put("version", rule.version)
        .put("effectiveFrom", rule.effectiveFrom).put("effectiveTo", rule.effectiveTo)
        .put("pfApplicable", rule.pfApplicable).put("pfRate", rule.pfRate.toPlainString())
        .put("pfWageCeiling", rule.pfWageCeiling.toPlainString())
        .put("esiApplicable", rule.esiApplicable).put("esiWageCeiling", rule.esiWageCeiling.toPlainString())
        .put("esiEmployeeRate", rule.esiEmployeeRate.toPlainString())
        .put("esiEmployerRate", rule.esiEmployerRate.toPlainString())
        .put("ptSlabs", slabs).put("lwfAnnual", rule.lwfAnnual.toPlainString())
        .put("tdsRate", rule.tdsRate.toPlainString())
        .put("otHourlyMultiplier", rule.otHourlyMultiplier.toPlainString())
        .put("otHourCap", rule.otHourCap)
        .put("arrearsRequiresApproval", rule.arrearsRequiresApproval)
        .put("sourceRef", rule.sourceRef).put("verified", rule.verified)
        .put("verifiedOn", rule.verifiedOn).put("approvedBy", rule.approvedBy).toString()
}

internal fun jsonToRulePack(json: String): RulePack {
    val o = JSONObject(json)
    val slabs = mutableListOf<PtSlab>()
    val arr = o.optJSONArray("ptSlabs") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val s = arr.getJSONObject(i)
        slabs.add(PtSlab(
            BigDecimal(s.optString("from", "0")),
            if (s.isNull("to")) null else BigDecimal(s.getString("to")),
            BigDecimal(s.optString("amount", "0")),
        ))
    }
    return RulePack(
        id = o.optString("id", "unknown"), jurisdiction = o.optString("jurisdiction", "MH"),
        version = o.optString("version", "1"), effectiveFrom = o.optString("effectiveFrom", "2026-01-01"),
        effectiveTo = if (o.isNull("effectiveTo")) null else o.getString("effectiveTo"),
        pfApplicable = o.optBoolean("pfApplicable", true),
        pfRate = Money.of(o.optString("pfRate", "0.12")),
        pfWageCeiling = Money.of(o.optString("pfWageCeiling", "15000")),
        esiApplicable = o.optBoolean("esiApplicable", true),
        esiWageCeiling = Money.of(o.optString("esiWageCeiling", "21000")),
        esiEmployeeRate = Money.of(o.optString("esiEmployeeRate", "0.0075")),
        esiEmployerRate = Money.of(o.optString("esiEmployerRate", "0.0325")),
        ptSlabs = slabs, lwfAnnual = Money.of(o.optString("lwfAnnual", "0")),
        tdsRate = Money.of(o.optString("tdsRate", "0")),
        otHourlyMultiplier = Money.of(o.optString("otHourlyMultiplier", "1")),
        otHourCap = o.optInt("otHourCap", 40),
        arrearsRequiresApproval = o.optBoolean("arrearsRequiresApproval", true),
        sourceRef = o.optString("sourceRef", "UNVERIFIED"),
        verified = o.optBoolean("verified", false),
        verifiedOn = o.optString("verifiedOn", ""), approvedBy = o.optString("approvedBy", ""),
    )
}

internal fun payrollResultToJson(r: com.ubos.hr.domain.PayrollResult): String {
    val warnings = JSONArray(); r.warnings.forEach(warnings::put)
    return JSONObject()
        .put("employeeId", r.employeeId).put("employeeCode", r.employeeCode)
        .put("basicProrated", r.basicProrated.toPlainString())
        .put("hraProrated", r.hraProrated.toPlainString())
        .put("conveyanceProrated", r.conveyanceProrated.toPlainString())
        .put("specialProrated", r.specialProrated.toPlainString())
        .put("incentive", r.incentive.toPlainString()).put("arrears", r.arrears.toPlainString())
        .put("gross", r.gross.toPlainString()).put("lwpDeduction", r.lwpDeduction.toPlainString())
        .put("otAmount", r.otAmount.toPlainString())
        .put("pfEmployee", r.pfEmployee.toPlainString()).put("pfEmployer", r.pfEmployer.toPlainString())
        .put("esiEmployee", r.esiEmployee.toPlainString()).put("esiEmployer", r.esiEmployer.toPlainString())
        .put("professionalTax", r.professionalTax.toPlainString()).put("lwf", r.lwf.toPlainString())
        .put("tds", r.tds.toPlainString()).put("loanRecovery", r.loanRecovery.toPlainString())
        .put("totalDeductions", r.totalDeductions.toPlainString()).put("net", r.net.toPlainString())
        .put("employerCost", r.employerCost.toPlainString())
        .put("warnings", warnings).put("formulaVersion", r.formulaVersion).toString()
}

internal fun jsonToPayrollResult(json: String): com.ubos.hr.domain.PayrollResult {
    val o = JSONObject(json)
    fun m(key: String) = Money.of(o.optString(key, "0"))
    val warnArr = o.optJSONArray("warnings") ?: JSONArray()
    return com.ubos.hr.domain.PayrollResult(
        employeeId = o.optLong("employeeId", 0),
        employeeCode = o.optString("employeeCode", ""),
        basicProrated = m("basicProrated"), hraProrated = m("hraProrated"),
        conveyanceProrated = m("conveyanceProrated"), specialProrated = m("specialProrated"),
        incentive = m("incentive"), arrears = m("arrears"), gross = m("gross"),
        lwpDeduction = m("lwpDeduction"), otAmount = m("otAmount"),
        pfEmployee = m("pfEmployee"), pfEmployer = m("pfEmployer"),
        esiEmployee = m("esiEmployee"), esiEmployer = m("esiEmployer"),
        professionalTax = m("professionalTax"), lwf = m("lwf"), tds = m("tds"),
        loanRecovery = m("loanRecovery"), totalDeductions = m("totalDeductions"),
        net = m("net"), employerCost = m("employerCost"),
        warnings = (0 until warnArr.length()).map { warnArr.getString(it) },
        formulaVersion = o.optString("formulaVersion", "1.0"),
    )
}

internal fun fieldsToJson(fields: List<MasterField>): String {
    val arr = JSONArray()
    fields.forEach {
        val opts = JSONArray(); it.options.forEach(opts::put)
        arr.put(JSONObject().put("name", it.name).put("type", it.type)
            .put("required", it.required).put("options", opts))
    }
    return arr.toString()
}

internal fun jsonToFields(json: String): List<MasterField> {
    val arr = JSONArray(json)
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val opts = o.optJSONArray("options") ?: JSONArray()
        MasterField(o.getString("name"), o.getString("type"), o.optBoolean("required", false),
            (0 until opts.length()).map { opts.getString(it) })
    }
}
