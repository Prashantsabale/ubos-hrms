package com.ubos.hr.domain

import java.math.BigDecimal

data class PtSlab(val from: BigDecimal, val to: BigDecimal?, val amount: BigDecimal)

/**
 * Effective-dated rule pack. Every rate shipped in the app is ILLUSTRATIVE and has
 * verified=false until a legal/finance reviewer attaches an official source. The UI
 * blocks finalization of an unverified pack. No statutory value is presented as law.
 */
data class RulePack(
    val id: String,
    val jurisdiction: String,
    val version: String,
    val effectiveFrom: String,
    val effectiveTo: String? = null,
    val pfApplicable: Boolean = true,
    val pfRate: BigDecimal = BigDecimal("0.12"),
    val pfWageCeiling: BigDecimal = BigDecimal("15000"),
    val esiApplicable: Boolean = true,
    val esiWageCeiling: BigDecimal = BigDecimal("21000"),
    val esiEmployeeRate: BigDecimal = BigDecimal("0.0075"),
    val esiEmployerRate: BigDecimal = BigDecimal("0.0325"),
    val ptSlabs: List<PtSlab> = emptyList(),
    val lwfAnnual: BigDecimal = BigDecimal.ZERO,
    val tdsRate: BigDecimal = BigDecimal.ZERO,
    val otHourlyMultiplier: BigDecimal = BigDecimal.ONE,
    val otHourCap: Int = 40,
    val arrearsRequiresApproval: Boolean = true,
    val sourceRef: String = "UNVERIFIED - attach official notification",
    val verified: Boolean = false,
    val verifiedOn: String = "",
    val approvedBy: String = "",
)

object StatutoryRules {
    /** Seeds a clearly-labelled, non-authoritative rule pack so calculations are demonstrable. */
    fun illustrativePack(jurisdiction: String = "MH"): RulePack = RulePack(
        id = "ILLUSTRATIVE-$jurisdiction",
        jurisdiction = jurisdiction,
        version = "seed-1",
        effectiveFrom = "2026-01-01",
        pfApplicable = true,
        esiApplicable = true,
        ptSlabs = listOf(
            PtSlab(Money.ZERO, BigDecimal("10000"), Money.ZERO),
            PtSlab(BigDecimal("10000"), null, BigDecimal("200")),
        ),
        lwfAnnual = BigDecimal("72"),
        tdsRate = BigDecimal.ZERO,
        verified = false,
        sourceRef = "ILLUSTRATIVE ONLY - not a legal rate; obtain official Maharashtra PT/LWF and labour-code notifications",
    )
}
