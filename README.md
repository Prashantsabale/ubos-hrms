# UBOS — Universal Workforce & Business Operations (Android)

Package `com.ubos.hr` · Author Prashant Sabale · v1.0.0-rc1 · 20 Dec 2026

A native Android HR/operations client implementing the authoritative material in the six uploaded source files and the UBOS HR-App prompt: employee master (SQLite contract preserved), scoped RBAC, attendance parity engine, deterministic BigDecimal payroll with 19-point Smart Audit, multi-store retail checklist, no-code Master Studio, immutable audit trail and offline-first sync to an enterprise Postgres gateway.

## Quick start (AntiGem phone)

```sh
cd ~/AndroidProjects/ubos
adev ./gradlew testDebugUnitTest assembleDebug assembleRelease --console=plain
adb install -r app/build/outputs/apk/release/app-release.apk
```

Or use the Run panel commands in `.antigem/run.json`.

## Structure

- `app/src/main/java/com/ubos/hr/domain/` — pure JVM logic (RBAC, shift, payroll, audit, conflict resolution, money)
- `app/src/main/java/com/ubos/hr/data/` — SQLite helper, repositories, outbox sync engine, JSON contracts
- `app/src/main/java/com/ubos/hr/ui/` — role-aware fragments and dialogs
- `app/src/test/` — six JVM test cases, including 1,000-head payroll and conflict resolution
- `app/src/androidTest/` — SQLite contract test
- `docs/` — operational handbook, RBAC matrix, 19-point audit, architecture, release checklist
- `docs/database/` — Postgres baseline schema, additive migration, DR runbook
- `.github/workflows/ci.yml` — build/test/artifact pipeline with gated production deploy

## Important

The seeded statutory rule pack is illustrative and `verified=false`; payroll finalization is blocked until an owner attaches an official source. No secrets are committed. The release keystore and `local.properties` are gitignored. Deployment of the gateway, legal verification and live HRMS/Ascent discovery remain owner tasks documented in `docs/RELEASE_CHECKLIST.md`.
