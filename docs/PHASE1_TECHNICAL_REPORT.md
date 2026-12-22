# UBOS Phase 1 — Core Stabilization · Technical Implementation Report

Date: 22 December 2026 · Repository: https://github.com/Prashantsabale/ubos-hrms · Branch: `main`
Baseline commit: `eaa0974` (v1.1.0) · Scope: owner-approved Phase 1 only (no new business domains, no release).

## 1. Baseline verified before changes

| Check | Result |
|---|---|
| Repository | `Prashantsabale/ubos-hrms` (not the older UBOS repo) |
| Branch / HEAD | `main` / `eaa0974` |
| Working tree at audit | Contained preserved uncommitted Phase 1 work (19 modified files, 4 new files) |
| Build environment | Gradle 9.9.0, AGP 9.5.1, Kotlin 2.4.21, JDK 17, Android SDK 36/37 |
| Device | None (`adb devices` empty) → instrumented/UI testing BLOCKED |
| Latest published release | v1.1.0 (APK asset, signed, SHA-256 verified earlier) |

The uncommitted work was preserved and extended; nothing was discarded.

## 2. Verified defects and root causes

| ID | Module | Defect | Root cause | Risk | Correction |
|---|---|---|---|---|---|
| P-01 | Payroll | Finalization impossible (AUD-15) | Checker stored only after `findings()` ran, so AUD-15 always saw a blank checker | Financial control blocked | Approval is a separate persisted step; finalize validates APPROVED + distinct checker |
| P-02 | Payroll | Finalization impossible (AUD-17) | `payroll_runs.net_total`/`bank_advice_total`/`headcount` never written | Wrong bank advice; false blocking | Totals persisted in the same transaction as results |
| P-03 | Payroll | Breakdown lost after reload | `results()` reconstructed rows with `basicProrated = gross` and zeros | Wrong payslips; audit checks trivially pass | Full result serialized to `payload_json` and restored losslessly |
| P-04 | Payroll | Half days truncated | `paidDays.toInt()` | Underpayment | Exact paid days (`paidDaysExact`) preserved through proration |
| P-05 | Payroll | Duplicate active runs | No period guard | Double payment | Active DRAFT/APPROVED/FINALIZED run per period rejected |
| P-06 | Payroll | Run ignored organizational scope | `allEmployees()` used | Cross-scope payroll | Run builds from scoped employees; reads/approvals verify run scope |
| P-07 | Attendance | No employee scope check | Permission-only checks | Cross-branch attendance access | `requireEmployeeScope` on punch, read, evaluate and history |
| P-08 | RBAC | Repositories unprotected (attendance, retail, masters, audit, sync settings) | Authorization only in UI | Privilege bypass via direct calls | Permission checks added inside every repository and `SyncEngine` |
| P-09 | Auth | Hardcoded plaintext credential | Demo bootstrap | Account compromise | Removed; PBKDF2-HMAC-SHA256 hash with per-credential salt; first-run setup |
| P-10 | Auth | No lockout, expiry, or secure backup settings | Missing controls | Brute force / stale session | 5-attempt 60s lockout, 12h session expiry, `allowBackup=false`, no cleartext traffic |
| P-11 | Tests | Instrumented suite did not compile | Missing import, never compiled | No device test capability | Fixed; instrumented APK now builds |
| P-12 | Attendance | `OUT_OF_ORDER` flag unreachable; half-day truncation | Sorted list checked for ordering | Wrong flags | **Not fixed** (low risk, listed as remaining defect) |

## 3. Work performed per workstream

### A. Payroll integrity
- Transactional run creation; totals and headcount persisted; full breakdown persisted.
- Payroll lifecycle DRAFT → APPROVED → FINALIZED with REJECTED branch, maker≠checker enforcement, immutable finalized runs, audited approve/reject/finalize.
- Period calendar (leap year, month length), mid-month joining cap, exact half-day proration.
- Duplicate active run prevention; scope-limited run.
- UI: Approve/Reject buttons, active run selection, accurate run totals.

### B. Repository-level RBAC
- Permission checks in `EmployeeRepository`, `AttendanceRepository`, `PayrollRepository`, `RetailAuditRepository`, `MasterStudioRepository`, `AuditLogger.recent`, `SyncEngine.configure/syncOnce/queue`.
- Organizational scope checks for employees, attendance records and payroll runs.
- Least-privilege default role (`Employee (System)`) instead of an administrative default.
- Fail-secure: unknown roles resolve to a zero-permission role; denials throw `SecurityException`.

### C. Authentication and session security
- PBKDF2-HMAC-SHA256, 120,000 iterations, 256-bit key, random 16-byte salt, constant-time compare.
- No shipped default password: first launch requires superuser password creation (min 8 chars, letter + digit).
- Password change from the drawer; all sessions invalidated afterwards.
- Failed-login throttling; 12-hour session expiry; logout; backup and cleartext traffic disabled.

### D. Automated verification
- JVM suite: `DomainTest` (6), `AuthManagerTest` (5), `PayrollIntegrityTest` (7) = **18 tests, 18 passed**.
- Debug, release and androidTest APKs build.
- Instrumented tests written (`UbosDbHelperTest`, `PayrollLifecycleTest`) but **not executed**: no device/emulator.

### E. Documentation
This report plus `PAYROLL_OPERATING_GUIDE.md`, `USER_ADMIN_GUIDE.md`, `RELEASE_READINESS.md`, and updated status/checklist documents.

## 4. Files created, modified, deleted

Modified: `app/build.gradle.kts`, `AndroidManifest.xml`, `AppContainer.kt`, `AuthActivity.kt`, `AuthManager.kt`, `MainActivity.kt`, `MainViewModel.kt`, `data/Json.kt`, `data/Repositories.kt`, `data/SyncEngine.kt`, `domain/PayrollEngine.kt`, `ui/AttendanceFragment.kt`, `ui/PanelFragments.kt`, `ui/PayrollFragment.kt`, `res/layout/activity_login.xml`, `res/layout/fragment_payroll.xml`, `res/menu/drawer_menu.xml`, `res/values/strings.xml`, `test/AuthManagerTest.kt`, `androidTest/UbosDbHelperTest.kt`.

Created: `domain/LoginThrottle.kt`, `domain/PasswordHasher.kt`, `domain/PayrollApproval.kt`, `test/domain/PayrollIntegrityTest.kt`, `androidTest/PayrollLifecycleTest.kt`, and the Phase 1 documents.

Deleted: none.

## 5. Database schema and migration

No schema version change (`DB_VERSION` remains 1) and no destructive migration. Phase 1 uses columns that already existed (`payload_json`, `bank_advice_total`, `headcount`, `net_total`, `checker`, `finalized_at`). Existing installations remain compatible; no user data is rewritten. The Postgres documentation schema is unchanged.

## 6. Security improvements and residual risks

Implemented: salted password hashing, no default credential, lockout, session expiry, password rotation, backup disabled, cleartext traffic disabled, repository authorization, audit events for approvals.

Residual risks (documented, not silently accepted):
1. Session metadata is stored in ordinary SharedPreferences (no secret is stored, but a rooted device could tamper with the role). Keystore-backed storage is a follow-up.
2. The SQLite database is not encrypted at rest. SQLCipher-style encryption is a significant migration requiring owner approval.
3. Authentication is local (single superuser). Enterprise SSO/OAuth2 is a future integration.
4. Statutory PT/LWF values remain illustrative and unverified.

## 7. Tests executed

| Command | Environment | Executed | Passed | Failed | Skipped | Blocked |
|---|---|---|---|---|---|---|
| `./gradlew testDebugUnitTest` | aarch64 Linux, JDK 17 | 18 | 18 | 0 | 0 | 0 |
| `./gradlew assembleDebug` | same | build | yes | – | – | – |
| `./gradlew assembleRelease` | same | build | yes | – | – | – |
| `./gradlew assembleDebugAndroidTest` | same | compile | yes | – | – | – |
| Instrumented `connectedDebugAndroidTest` | requires device | 0 | 0 | 0 | 0 | 6 tests (no adb device) |

Evidence: `~/ubos-phase1-verify2.log` → `BUILD SUCCESSFUL in 1m 47s`; JUnit XML under `app/build/test-results/testDebugUnitTest/`.

## 8. Remaining defects and limitations

- Instrumented/UI tests not executed (BLOCKED: no device/emulator; Robolectric unsupported on aarch64).
- No-attendance payroll policy is undefined by the owner: employees with no attendance get zero paid days and can trip AUD-08. The app fails closed rather than silently inventing a rule; owner decision requested.
- Mid-month exit is not modelled (no exit date field); joining is handled.
- TDS is a flat configured rate, not a slab engine.
- `OUT_OF_ORDER` attendance flag remains unreachable.
- Windows EXE, US payroll, localization and new domains are out of Phase 1 scope.

## 9. Compatibility

Existing databases open unchanged; existing features (employees, attendance, retail, masters, sync, audit, roles) remain. The first launch after this upgrade requires the owner to create the superuser password because the previous credential is treated as compromised.
