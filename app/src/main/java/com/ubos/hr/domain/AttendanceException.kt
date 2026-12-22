package com.ubos.hr.domain

import java.math.BigDecimal

/** Distinguishes "no attendance was ever recorded" from "attendance says zero paid days". */
enum class AttendanceState { PRESENT, ZERO_PAID, MISSING }

data class AttendanceSnapshot(val hasRecords: Boolean, val paidDays: BigDecimal)

/**
 * Owner-approved no-attendance policy: an employee without attendance records must
 * be flagged for manual attendance verification and approval before payroll can be
 * finalized. A legitimate zero-paid-day result is a different state and is never
 * silently treated as missing data.
 */
object AttendanceExceptionPolicy {
    const val TYPE_MISSING_ATTENDANCE = "MISSING_ATTENDANCE"
    const val STATUS_OPEN = "OPEN"
    const val STATUS_RESOLVED = "RESOLVED"
    const val WARN_MISSING = "ATTENDANCE_VERIFICATION_REQUIRED"
    const val WARN_ZERO_PAID = "ZERO_PAID_DAYS"

    fun classify(snapshot: AttendanceSnapshot): AttendanceState = when {
        !snapshot.hasRecords -> AttendanceState.MISSING
        snapshot.paidDays <= BigDecimal.ZERO -> AttendanceState.ZERO_PAID
        else -> AttendanceState.PRESENT
    }

    fun requiresVerification(state: AttendanceState): Boolean = state == AttendanceState.MISSING

    /** Only a holder of the attendance-approval permission may resolve an exception. */
    fun canResolve(hasApprovalPermission: Boolean): Boolean = hasApprovalPermission

    fun blocksFinalization(openExceptions: Int): Boolean = openExceptions > 0

    fun warningFor(state: AttendanceState): String? = when (state) {
        AttendanceState.MISSING -> WARN_MISSING
        AttendanceState.ZERO_PAID -> WARN_ZERO_PAID
        AttendanceState.PRESENT -> null
    }
}
