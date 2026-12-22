# UBOS Phase 1 — Corrective Verification Report

Date: 22 December 2026 · Repository: https://github.com/Prashantsabale/ubos-hrms · Branch: `main`
Phase 1 status: **PARTIALLY COMPLETE** (owner decision) · Phase 2: **NOT APPROVED**

## 1. Executive summary

The Phase 1 implementation was re-verified against the actual source. The two owner-approved payroll policies were implemented: (a) missing attendance now creates a blocking, auditable payroll exception that requires authorized attendance approval and recalculation; (b) salary is prorated through an employee's last working date, using the existing calendar-day convention. One additional fail-secure defect was found and corrected: repositories authorized from a persisted role that survived logout, so an explicit authenticated-session guard was added.

**30 of 30 JVM tests pass**; debug, release and test APKs build. **All 11 instrumented tests are BLOCKED** (no device/emulator), so database-backed payroll, RBAC and session behaviours remain NOT EXECUTED. No release, tag or APK was published.

## 2. Verified repository and commit baseline

| Check | Result |
|---|---|
| Remote | `Prashantsabale/ubos-hrms` (correct repository) |
| Branch | `main` |
| Reported commit `0ab9cf8` | Exists: `0ab9cf8ec9ba14fee09202dae26cfe091306c4ec` |
| Working tree before this cycle | Clean; no newer commits or owner modifications |
| Tags | `v1.0.0-rc1`, `v1.1.0` (unchanged; no new tag created) |

## 3. Changes since the previous Phase 1 report

- Owner-approved no-attendance policy: `payroll_exceptions` table, classification, finalization block, authorized resolution and recalculation.
- Owner-approved mid-month exit policy: `exit_date` employee field, eligible-window calendar, payable-roster filter, proration through the last working date.
- Additive schema upgrade from version 1 to 2 (ALTER TABLE + CREATE TABLE IF NOT EXISTS only; no data dropped).
- Authenticated-session guard in every repository and sync service.
- 12 new JVM tests (30 total) and 4 new instrumented tests (11 total).
- Documentation updated; the compromised credential was removed from all documentation.

## 4. Payroll database lifecycle test results

`app/src/androidTest/java/com/ubos/hr/PayrollLifecycleTest.kt` now contains 10 tests covering: run persistence (headcount, net total, lossless breakdown), maker cannot approve own run, finalize requires APPROVED + distinct checker, clean-run Smart Audit (AUD-14/15/17), duplicate active run, unauthorized role, unauthenticated access, mid-month exit, no-attendance blocking with resolution, and zero-paid versus missing attendance. `UbosDbHelperTest` covers the employee DB contract.

**Execution: NOT EXECUTED.** `./gradlew connectedDebugAndroidTest` failed with `com.android.builder.testing.api.DeviceException: No connected devices!` (exit 1). Expected/actual values for each assertion are encoded in the tests; they cannot be reported as results until a device runs them.

## 5. No-attendance policy implementation and verification

Implemented (owner-approved: *manual attendance verification and approval required*):
1. Missing attendance is detected from the absence of evaluated attendance rows (distinct from rows summing to zero paid days).
2. An OPEN `MISSING_ATTENDANCE` exception is persisted per employee/run.
3. `finalize()` refuses while any exception is open, including via direct repository calls.
4. Resolution requires `APPROVE_ATTENDANCE`, verifies attendance now exists, is audited, recalculates the employee payroll and reconciles run totals.
5. Exception state survives restart because it is stored in SQLite.

Verified by JVM tests (executed, passing): `PayrollPolicyTest.missing_attendance_is_classified_separately_from_zero_paid_days`, `warnings_distinguish_missing_attendance_from_zero_paid_days`, `open_exceptions_block_finalization_and_require_approval_permission`, `a_partial_attendance_month_is_still_present_data`.
Database-backed cases (4 instrumented tests) are BLOCKED. No attendance data is invented.

## 6. Mid-month exit proration implementation and verification

Implemented (owner-approved: *prorated through the last working date*): optional last working date on the employee master; eligible window = intersection of hire date, last working date and period; employees outside the window are excluded; attendance paid days are capped to the window; the existing calendar-day proration (`component ÷ daysInMonth × paidDaysExact`) applies consistently.

Verified by 8 executed JVM tests in `PayrollPolicyTest` (first day, mid-month, last day, leap February, join+exit same period, exited before period, not yet joined, salary proration 31000/31×10 = 10000.00), all passing. The device test `mid_month_exit_prorates_salary_through_last_working_date` is BLOCKED.

Remaining ambiguity: partial-day exit (e.g., noon) is not defined; the last working date counts as a full eligible day. Owner clarification requested.

## 7. RBAC coverage matrix and test results

| Repository operation | Permission | Scope | Enforced in source | Executed test |
|---|---|---|---|---|
| Employee read/list | VIEW_EMPLOYEE | employee | Yes | Policy JVM only; repository test BLOCKED |
| Employee create/update/delete | CREATE/EDIT/DELETE_EMPLOYEE | employee | Yes | BLOCKED |
| Attendance punch/evaluate | EDIT_ATTENDANCE (+APPROVE for evaluate) | employee | Yes | BLOCKED |
| Attendance read/history/paid days | VIEW_ATTENDANCE | employee | Yes | BLOCKED |
| Attendance pending counts / status chart | VIEW_ATTENDANCE | aggregate (not scope-filtered) | Permission only | BLOCKED |
| Payroll read (runs/results/findings) | VIEW_PAYROLL | run scope | Yes | BLOCKED |
| Payroll run | CREATE_PAYROLL | run scope | Yes | BLOCKED |
| Payroll approve/reject | APPROVE_PAYROLL | run scope | Yes | BLOCKED |
| Payroll finalize | FINALIZE_PAYROLL | run scope + lifecycle + exceptions | Yes | BLOCKED |
| Attendance exception resolve | APPROVE_ATTENDANCE | run scope | Yes | BLOCKED |
| Statutory read / attest | VIEW_STATUTORY / EDIT_STATUTORY | – | Yes | BLOCKED |
| Retail read / save | VIEW/EDIT_RETAIL_AUDIT | – | Yes | BLOCKED |
| Master Studio read / write | MANAGE_MASTERS / MANAGE_MASTER_STUDIO | – | Yes | BLOCKED |
| Audit trail read | VIEW_AUDIT_LOG | – | Yes | BLOCKED |
| Sync configure/trigger/queue | MANAGE_SYNC / VIEW_INTEGRATIONS | – | Yes | BLOCKED |
| Any operation without a session | – | – | Yes (`requireSession`) | BLOCKED |

Pure RBAC policy tests execute and pass in `AuthManagerTest` (superuser unrestricted; lower role cannot grant superuser; branch scope respected).

**Not fully covered:** aggregate counts are not scope-filtered; in-process `AppPrefs` setters remain callable (UI guard is the control); all repository positive/negative tests are BLOCKED on a device.

## 8. Authentication and session security test results

Executed JVM tests (5, passing): PBKDF2 salted round-trip and uniqueness, wrong/malformed hash rejection, password policy, lockout after 5 failures and expiry, superuser policy.

Confirmed by source inspection: no default credential is shipped; only `PasswordHasher.hash(password)` is persisted; constant-time compare; password change logs out; 12-hour session expiry; logout clears session; `allowBackup=false`; cleartext traffic disabled.

**BLOCKED (device-only):** first-run setup UI, login/logout, session expiry, password change invalidation and repository access with an expired session.

## 9. Android instrumentation test results

| Item | Result |
|---|---|
| Command | `./gradlew connectedDebugAndroidTest` |
| Exit code | 1 |
| Reason | `DeviceException: No connected devices!` |
| Tests compiled | 11 (`PayrollLifecycleTest` 10, `UbosDbHelperTest` 1) |
| Executed / passed / failed | 0 / 0 / 0 |
| Blocked | 11 |

## 10. Android UI / end-to-end results

**BLOCKED.** No adb device or emulator; the host is Linux aarch64 where Robolectric's native runtime is unsupported. No screenshots or UI interactions are claimed. The owner-approved Windows 11 PC was not accessed in this session, and installing an emulator/SDK would be a material environment change requiring owner approval.

## 11. Build and regression results

| Command | OS / arch | JDK / Gradle | Exit | Duration | Tests | Passed | Failed | Skipped | Blocked |
|---|---|---|---|---|---|---|---|---|---|
| `./gradlew testDebugUnitTest` | Linux aarch64 | 17 / 9.9.0 | 0 | 2m59s | 30 | 30 | 0 | 0 | 0 |
| `./gradlew assembleDebug assembleRelease assembleDebugAndroidTest` | Linux aarch64 | 17 / 9.9.0 | 0 | 5m7s | builds | – | – | – | – |
| `./gradlew testDebugUnitTest assembleDebug assembleRelease assembleDebugAndroidTest` (final after session guard) | Linux aarch64 | 17 / 9.9.0 | 0 | 6m58s | 30 | 30 | 0 | 0 | 0 |
| `./gradlew connectedDebugAndroidTest` | Linux aarch64 | 17 / 9.9.0 | 1 | 1m21s | 0 | 0 | 0 | 0 | 11 |

Suites: `DomainTest` 6, `AuthManagerTest` 5, `PayrollIntegrityTest` 7, `PayrollPolicyTest` 12. No baseline test regressed.

## 12. Files modified, created and deleted

Modified: `AuthActivity.kt`, `MainActivity.kt`, `data/Entities.kt`, `data/Repositories.kt`, `data/SyncEngine.kt`, `data/UbosDbHelper.kt`, `domain/PayrollApproval.kt`, `ui/AddEmployeeDialogFragment.kt`, `ui/PayrollFragment.kt`, `androidTest/PayrollLifecycleTest.kt`, `res/layout/add_employee_dialog.xml`, `res/layout/fragment_payroll.xml`, `docs/PAYROLL_OPERATING_GUIDE.md`, `docs/USER_ADMIN_GUIDE.md`, `docs/STATUS_v1.1.0.md`.

Created: `domain/AttendanceException.kt`, `test/domain/PayrollPolicyTest.kt`, this report.

Deleted: none.

## 13. Remaining defects

- Instrumented/UI tests unexecuted (environment).
- Partial-day exit semantics undefined (owner question).
- Aggregate attendance counts are not scope-filtered.
- No runtime verification of the schema v1→v2 upgrade on a device.
- TDS remains a flat configured rate; payslip/bank-file exports absent.

## 14. Deferred security risks (not solved, not misrepresented)

Session metadata in plain SharedPreferences (no Keystore-backed storage); SQLite unencrypted at rest; local single-user authentication instead of SSO. Per the owner's directive, no SQLCipher/Keystore migration was attempted.

## 15. Environment limitations

Linux aarch64 host; no adb device or emulator; Robolectric unsupported; no Windows packaging or execution environment; network-dependent services not deployed. The instrumented APK compiles, which proves test code validity but not test success.

## 16. Updated Phase 1 acceptance matrix

| Workstream | Status | Evidence |
|---|---|---|
| A. Payroll Integrity | **PARTIALLY COMPLETE** | 8+ JVM payroll/audit/policy tests pass; DB lifecycle tests written but BLOCKED |
| B. Repository RBAC | **PARTIALLY COMPLETE** | Enforcement in every repository incl. session and scope guards; policy tests pass; repository positive/negative tests BLOCKED |
| C. Authentication | **PARTIALLY COMPLETE** | Hashing/lockout/expiry/rotation implemented and unit-tested; device session tests BLOCKED; Keystore/DB encryption deferred |
| D. Automated Verification | **PARTIALLY COMPLETE** | JVM 30/30 and all builds verified; instrumentation/UI BLOCKED |
| E. Documentation | **VERIFIED COMPLETE** | This report plus updated payroll/user guides and corrected status documents |

## 17. Final recommendation

**PARTIALLY ACCEPT.** The implemented and JVM-verified work meets the approved scope to the extent this host allows, but Phase 1 cannot be marked fully accepted because no device-backed acceptance test has executed. Smallest corrective action: run `connectedDebugAndroidTest` on a physical device or x86 emulator (owner-approved Windows 11 PC or CI), then review the results.

Owner decision requested. No Phase 2 planning, release publication or APK distribution has been started.
