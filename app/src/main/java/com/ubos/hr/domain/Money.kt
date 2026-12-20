package com.ubos.hr.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** Exact decimal money helpers. Never use binary floating point for payroll amounts. */
object Money {
    val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2)

    fun of(value: String?): BigDecimal =
        if (value.isNullOrBlank()) ZERO else BigDecimal(value.trim()).setScale(2, RoundingMode.HALF_UP)

    fun of(value: Number?): BigDecimal =
        if (value == null) ZERO else BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP)

    fun round(value: BigDecimal): BigDecimal = value.setScale(2, RoundingMode.HALF_UP)

    fun sum(values: Iterable<BigDecimal>): BigDecimal =
        values.fold(ZERO) { acc, v -> round(acc + v) }

    fun multiply(value: BigDecimal, factor: BigDecimal): BigDecimal = round(value * factor)

    fun divide(value: BigDecimal, divisor: Int): BigDecimal =
        if (divisor <= 0) ZERO else round(value.divide(BigDecimal(divisor), 6, RoundingMode.HALF_UP))
}
