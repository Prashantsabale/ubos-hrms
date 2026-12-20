# UBOS Operational Handbook

Version 1.0.0-rc1 · 20 December 2026 · Owner: Prashant Sabale

## 1. What ships in this package

- Native Android (Kotlin) app, package `com.ubos.hr`, minSdk 21, targetSdk 36, compiled against SDK 37.
- Local SQLite (`ubos.db`) with additive-only schema, offline outbox, immutable audit trail.
- Role-scoped menus and actions; privilege-escalation guard on role assignment.
- Employee lifecycle CRUD; first-in/last-out attendance evaluation; offline punch queue.
- Deterministic BigDecimal payroll engine with effective-dated rule packs and a 19-point pre-finalization Smart Audit.
- 20-item multi-store jewellery retail audit checklist.
- Master Studio no-code master/field builder.
- Sync adapter to a REST gateway (which owns the enterprise Postgres connection).
- JVM unit tests and an instrumented SQLite contract test.

## 2. Build

On this phone (AntiGem environment):

```sh
cd ~/AndroidProjects/ubos
adev ./gradlew testDebugUnitTest assembleDebug assembleRelease --console=plain
```

APK outputs:
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

Release signing uses `local.properties` (never committed):

```properties
UBOS_KEYSTORE=release.jks
UBOS_STORE_PASSWORD=<from secret store>
UBOS_KEY_ALIAS=ubos
UBOS_KEY_PASSWORD=<from secret store>
```

Generate a key once:

```sh
cd ~/AndroidProjects/ubos
adev "keytool -genkeypair -v -keystore release.jks -alias ubos -keyalg RSA -keysize 2048 -validity 10000"
```

If no keystore is configured the release build falls back to the debug key **for internal evaluation only**; do not distribute that artifact.

## 3. Server provisioning (manual, owner-gated)

1. Provision Ubuntu 24.04 LTS (or Windows 11 with WSL2) with 4 vCPU / 8 GB RAM / 100 GB encrypted storage for the internal evaluation environment.
2. Install PostgreSQL 16, enable TLS, create a dedicated `ubos` role with least privilege, and a `ubos` database in UTF-8.
3. Apply `docs/database/postgres_schema.sql`, then each file under `docs/database/migrations/` in lexical order inside a transaction. Record the applied version in `schema_migrations`.
4. Put the REST sync gateway behind HTTPS with OAuth2 bearer tokens; the gateway — not the phone — holds the database credentials.
5. Configure `gateway_url` and token in Tools → Offline sync on the device. Use a per-device token; rotate every 90 days.
6. Back up before enabling writes: `pg_dump -Fc ubos > ubos_baseline.dump`. Verify by restoring into a scratch database.

## 4. Database migration policy (non-negotiable)

- No delete, rename, overwrite, disable or silent alteration of existing tables, columns, APIs, reports or calculations.
- All migrations are additive, versioned, reviewed and reversible; each has a rollback script.
- Never run unreviewed SQL against production. Never drop/truncate without owner approval, backup and restore evidence.
- SQLite schema version 1 is created on first run; future upgrades must use explicit `ALTER TABLE ADD COLUMN` steps only.

## 5. Payroll & statutory governance

- The seeded rule pack is **illustrative only** (`verified=false`, source marked UNVERIFIED). Finalization is blocked while any CRITICAL finding is open.
- A reviewer must attach an official notification reference, date and approver identity in Payroll → Attest rule pack before use.
- The four Labour Codes took effect 21 November 2025 (source noted in the master prompt). State rules, PT/LWF, establishment type and applicability must be verified per jurisdiction before activation.
- Finalized payroll is immutable. Corrections use reversal, adjustment or supplementary runs — never silent overwrites.
- Maker and checker must be different users (AUD-15). Payroll maker ≠ approver, vendor/payment maker ≠ approver.

## 6. Disaster recovery

- **RPO:** 15 minutes for the gateway database; offline device queue is durable in SQLite until synced.
- **RTO:** 4 hours for internal evaluation; 8 hours for full payroll reconstruction.
- Daily: `pg_dump -Fc -Z3 ubos` to encrypted object storage, retain 35 days, checksum each dump.
- Weekly: restore the newest dump into a scratch instance and run `SELECT COUNT(*) FROM payroll_results;` plus the reconciliation report.
- On device: `ubos.db` lives in the app's private storage. After reinstall, re-sync the outbox from Tools → Offline sync; do not clear app data before confirming the queue is empty.
- Runbook: stop writes → announce freeze → restore latest verified dump → replay outbox in idempotency order → reconcile headcount/gross/net → owner sign-off → resume writes.

## 7. Security & privacy

- RBAC + row scope (company/branch/department/reporting tree) + action permissions; field masking is enforced by the gateway for sensitive IDs.
- All sensitive changes write to `audit_log`; the log is append-only and exported through the admin console.
- Secrets are never bundled in the APK. The bearer token is stored in app-private SharedPreferences; use device encryption and MDM in production.
- AI assistance may explain/draft only. It cannot release payroll, post money, change permissions or alter legal formulas without explicit human approval.

## 8. Known manual tasks / open items

- Enterprise Postgres gateway implementation and deployment (adapter contract documented in `docs/ARCHITECTURE.md`).
- Vendor verification of Ascent 5.43.1.0 database catalog/schema and supported import/export interfaces; read-only discovery first.
- Smart Office biometric device API and Padma incentive export details.
- Exact HRMS permission names behind the captured 48/34/27 counts (export from the live HRMS and reconcile with `docs/RBAC_MATRIX.md`).
- Legal verification of all statutory rates, ceilings, slabs and labour-code applicability.
- PGP/SFTP bank-file delivery, e-signature provider and password-protected payslip PDFs.
- Load test at 50,000 employees / 100 concurrent users on the target server.
- Play Store release (AAB, target SDK policy, signed upload key) — this package is an internal evaluation APK.
