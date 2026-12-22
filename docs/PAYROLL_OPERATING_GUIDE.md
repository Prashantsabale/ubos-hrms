# UBOS Payroll Operating Guide

This guide describes what is implemented today in the Android app. It distinguishes tested behaviour from device-dependent behaviour.

## 1. Access

Drawer → Payroll, or the Payroll bottom tab. You need a role with `VIEW_PAYROLL` to read and `CREATE_PAYROLL`, `APPROVE_PAYROLL` or `FINALIZE_PAYROLL` to act. The superuser has all permissions.

## 2. How a run is calculated

1. Select the period as `YYYY-MM`.
2. Press **Run payroll**. The app creates a DRAFT run for active employees inside your organizational scope.
3. For each employee:
   - Paid days come from evaluated attendance (`attendance_days.paid_days`, half days preserved).
   - The period calendar supplies the denominator (28–31 days), and mid-month joining caps eligible days.
   - Earnings are prorated exactly: `component ÷ daysInMonth × paidDaysExact`, rounded only at the final amount (BigDecimal, 2 decimal places).
   - PF (12% capped at the wage ceiling), ESI (eligibility ceiling), professional tax slabs, LWF (annual ÷ 12) and TDS (configured rate) are deducted.
   - Net = gross − deductions.
4. The run stores the headcount, net total, bank advice total and each employee's full breakdown in one transaction.

## 3. Reviewing results

Recent runs show `#id period STATUS heads net`. Open results via the audit output. Every run writes audit events.

## 4. Maker–checker approval

- **Approve** requires `APPROVE_PAYROLL` and a checker different from the maker. A maker can never approve their own run.
- **Reject** requires `APPROVE_PAYROLL` and a reason; the reason is audited.
- **Finalize** requires `FINALIZE_PAYROLL`, an APPROVED run, a persisted checker different from the maker, and zero CRITICAL Smart Audit findings.
- FINALIZED runs are immutable. Reversal requires a separate controlled process (not implemented).

Suggested procedure: Payroll Administrator runs and submits → Finance/CHRO approves → Payroll/Finance finalizes.

## 5. The 19-point Smart Audit

Each run is checked for duplicates, codes, bank mandate, PF/ESI/PT/TDS configuration, positive net pay, gross reconciliation, paid/LWP days, OT/arrears approval, verified rule pack, maker–checker separation, headcount variance, bank advice reconciliation, finalized-run immutability and audit-trail completeness. CRITICAL failures block finalization. See `docs/SMART_AUDIT_19.md`.

## 6. Handling a rejected or failed run

1. Read the blocking finding detail shown in the status line.
2. Correct the cause: attest statutory rules, evaluate attendance, fix bank accounts, or use a different checker.
3. Re-run only after rejecting/clearing the active run for that period (one active run per period is enforced).

## 7. Statutory rules

Drawer → Payroll → **Verify & unlock Maharashtra PT/LWF rules**, or the Dashboard card. A source reference (official notification URL or document ID) is mandatory. The current rates are illustrative and must be confirmed against official notifications before real payroll.

## 8. Permissions summary

| Action | Permission |
|---|---|
| View runs/results/findings | `VIEW_PAYROLL` |
| Create a run | `CREATE_PAYROLL` |
| Approve / reject | `APPROVE_PAYROLL` |
| Finalize | `FINALIZE_PAYROLL` |
| Attest rule pack | `EDIT_STATUTORY` |
| Punch/evaluate attendance | `EDIT_ATTENDANCE` / `APPROVE_ATTENDANCE` |

## 9. Implemented vs future

Implemented: exact proration, half days, joining cap, run totals and breakdown persistence, maker–checker, rejection, finalization gates, duplicate-run guard, scope checks, audit trail.

Future / owner decisions required: no-attendance policy, mid-month exits, TDS slab engine, payslip PDF, bank file export, US payroll.

## 10. Owner-approved policies (22 December 2026)

1. **No-attendance policy: manual attendance verification and approval required.**
   - An employee with no evaluated attendance for the period gets an OPEN `MISSING_ATTENDANCE` payroll exception (a genuine zero-paid-day result is a different state and does not create this exception).
   - Finalization is blocked while any exception is open.
   - A holder of `APPROVE_ATTENDANCE` resolves it only after attendance has been recorded and evaluated; the resolution is audited, the employee payroll is recalculated and run totals are reconciled.
2. **Mid-month exit policy: salary is prorated through the last working date.**
   - Set the optional **Last working date** on the employee record.
   - The eligible window is the intersection of the hire date, last working date and payroll period, using the existing calendar-day convention (denominator = days in month).
   - Employees who exited before the period or have not joined are excluded from the run.
   - The exit date is stored in the employee record and included in the run's calculation details.

Remaining owner question: how to treat a **partial-day exit** (for example, exit at noon) is not defined; the current convention counts the last working date as a full eligible day.
