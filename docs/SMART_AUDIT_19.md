# 19-point Smart Audit (pre-finalization)

Implemented in `domain/SmartAudit.kt`. Every check produces PASS/FAIL, a severity and a detail line; CRITICAL failures block finalization.

| # | Code | Check | Severity |
|---|---|---|---|
| 1 | AUD-01 | Duplicate employee IDs | CRITICAL |
| 2 | AUD-02 | Employee code present | HIGH |
| 3 | AUD-03 | Bank mandate present | CRITICAL |
| 4 | AUD-04 | PF wage ceiling | HIGH |
| 5 | AUD-05 | ESI wage eligibility | HIGH |
| 6 | AUD-06 | Professional tax slab | MEDIUM |
| 7 | AUD-07 | TDS rule configured | MEDIUM |
| 8 | AUD-08 | Positive net pay | CRITICAL |
| 9 | AUD-09 | Gross reconciliation | CRITICAL |
| 10 | AUD-10 | Paid days valid | HIGH |
| 11 | AUD-11 | LWP days valid | HIGH |
| 12 | AUD-12 | Overtime approval | HIGH |
| 13 | AUD-13 | Arrears approval | HIGH |
| 14 | AUD-14 | Rule pack verified | CRITICAL |
| 15 | AUD-15 | Maker-checker separation | CRITICAL |
| 16 | AUD-16 | Headcount variance | HIGH |
| 17 | AUD-17 | Bank advice total | CRITICAL |
| 18 | AUD-18 | Finalized run immutable | CRITICAL |
| 19 | AUD-19 | Audit trail completeness | HIGH |

The exact 19-point list came from the owner's specification (not enumerated in the six uploaded files); this table is the implemented interpretation of the Payroll Control Center pre-payroll validation pattern described in the implementation prompt.
