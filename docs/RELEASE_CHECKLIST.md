# UBOS Release Checklist — v1.0.0-rc1 (internal evaluation)

Date: 20 December 2026 · Author: Prashant Sabale

> **Updated 22 December 2026 (Phase 1):** v1.1.0 was verified and released on 21 December
> 2026 (signed APK, v1+v2 schemes, SHA-256 published). Phase 1 stabilization work afterwards
> is uncommitted/unreleased and is documented in `docs/PHASE1_TECHNICAL_REPORT.md`,
> `docs/RELEASE_READINESS.md` and `docs/PAYROLL_OPERATING_GUIDE.md`. The quality gates below
> reflect the latest executed evidence; items marked BLOCKED require a device.

## Requirement → implementation map

| Requirement (from specifications) | Implementation | Status |
|---|---|---|
| Package com.ubos.hr, app name UBOS, minSdk 21 | `app/build.gradle.kts`, `AndroidManifest.xml` | Done (target 36 / compile 37: phone SDK requirement; original prompt's 33 is overridden by the installed toolchain) |
| RecyclerView employees, FAB "Add Employee", dialog with name/position/salary/date, Toolbar "UBOS – Employee Hub" | `MainActivity.kt`, `PeopleFragment.kt`, `AddEmployeeDialogFragment.kt`, 3 layouts | Done |
| UbosDbHelper: addEmployee / getAllEmployees / updateEmployee / deleteEmployee / getEmployee(MatrixCursor) | `data/UbosDbHelper.kt` | Done, exact contract tested by instrumented test |
| EmployeeRepository + LiveData ViewModel, validation and refresh | `data/Repositories.kt`, `MainViewModel.kt` | Done |
| Scoped RBAC matrix | `domain/RbacPolicy.kt`, `ui/RoleFragment.kt`, `docs/RBAC_MATRIX.md` | Done (behaviour); exact captured permission names TO VERIFY |
| Full-time & attendance parity (first/last in, late, early, half/full day, WOFF/holiday, duplicate/missing/out-of-order, OT cap) | `domain/ShiftEngine.kt`, `ui/AttendanceFragment.kt` | Done; biometric import contract open |
| 1,000-head statutory payroll engine | `domain/PayrollEngine.kt`, `PayrollRepository.kt` | Done (BigDecimal, versioned, deterministic; 1,000-row test) |
| 19-point Smart Audit | `domain/SmartAudit.kt`, `ui/PayrollFragment.kt`, `docs/SMART_AUDIT_19.md` | Done; finalization gate on CRITICAL findings |
| Multi-store retail audit checklists | `data/UbosDbHelper.kt` (20 items), `ui/PanelFragments.kt` | Done |
| No-code Master Studio | `MasterStudioRepository.kt`, `ui/PanelFragments.kt` | Done (dynamic fields, records, RBAC gate) |
| Local SQLite | `UbosDbHelper.kt` | Done |
| Enterprise Postgres persistence | REST gateway adapter + `docs/database/postgres_schema.sql` | Contract + schema Done; gateway deployment is a manual task (mobile apps must not connect directly to Postgres) |
| Offline-first punch queuing via Capacitor | Native SQLite outbox + idempotency/retry/conflict resolution | Equivalent native implementation Done; Capacitor is not used because this is a native Kotlin app, not a web wrapper |
| Automated Gradle build scripts + signing keys | `app/build.gradle.kts`, `scripts/build-release.sh`, CI workflow | Scripts/config committed; keystore already generated locally |
| Automated tests (stability + conflict resolution) | `app/src/test` (6 tests), `app/src/androidTest` (SQLite contract) | Tests written; execution pending build verification |
| Release candidate Git tag | `v1.0.0-rc1` | Tag created at commit; final validation still pending |
| Operational handbook, migrations, DR | `docs/OPERATIONAL_HANDBOOK.md`, `docs/database/` | Done |
| Production CI/CD deployment pipeline | `.github/workflows/ci.yml` | Config committed; actual deployment requires GitHub secrets + a server |
| Signed installable ubos.apk | `app/build/outputs/apk/release/app-release.apk` | Pending successful build/signing; link provided once verified |

## Open manual tasks before final deployment

1. Configure CI secrets (`UBOS_KEYSTORE_B64`, `UBOS_STORE_PASSWORD`, `UBOS_KEY_ALIAS`, `UBOS_KEY_PASSWORD`, gateway deploy credentials).
2. Deploy the Postgres gateway and run migrations in a staging environment; verify backup/restore.
3. Verify statutory rule packs against official sources; record approver and effective dates.
4. Reconcile the exact permission names/counts with a live HRMS export.
5. Confirm Ascent, Smart Office and Padma interfaces in read-only discovery before any write.
6. Load-test 50,000 employees / 100 concurrent users; capture query plans and tune indexes.
7. Owner sign-off on Smart Audit exceptions for the first live payroll run.
8. Device installation test on the target phone and backup of the device queue before updates.

## Quality gates

Latest executed evidence (22 Dec 2026, Phase 1): `./gradlew test assembleDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL, exit 0; 18/18 JVM tests passed.

- [x] `assembleDebug` succeeds, zero compilation errors
- [x] `testDebugUnitTest` passes (18/18)
- [x] `assembleRelease` produces a signed APK (signature verified in v1.1.0; new APK not republished)
- [x] No hardcoded secrets in source; signing material gitignored
- [x] Destructive DB operations absent from application code
- [ ] Instrumented/UI tests executed on a device (BLOCKED: no adb device; Robolectric unsupported on aarch64)
- [ ] Owner legal/finance approval of statutory rules (manual; PT/LWF values illustrative)
- [ ] Owner decision on no-attendance payroll policy and mid-month exit handling
- [ ] Production gateway deployment and DR drill (manual)
