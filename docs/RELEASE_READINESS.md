# UBOS Phase 1 — Release Readiness Report

Date: 22 December 2026 · Version in tree: 1.1.0 (versionCode 2) · No release published.

## Build verification

| Item | Result | Evidence |
|---|---|---|
| JVM tests + debug + release + androidTest compile | PASS | `./gradlew test assembleDebug assembleRelease assembleDebugAndroidTest` → `BUILD SUCCESSFUL in 1m 47s`, exit 0 |
| Release APK | Built and signed with the existing local keystore | `app/build/outputs/apk/release/app-release.apk` (4.9 MB) |
| Debug APK | Built | `app/build/outputs/apk/debug/app-debug.apk` (6.1 MB) |
| Instrumented APK | Built | `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` (659 KB) |

## Test verification

- JVM: 18 executed, 18 passed, 0 failed (`DomainTest` 6, `AuthManagerTest` 5, `PayrollIntegrityTest` 7).
- Instrumented: 6 tests exist (1 database contract + 5 payroll lifecycle/RBAC); **0 executed** because there is no adb device or emulator, and Robolectric cannot run on this aarch64 host. Status: BLOCKED.
- UI workflow tests: BLOCKED for the same reason.

## Security verification

Implemented: PBKDF2 password hashing, no default password, lockout, session expiry, password change, backup disabled, cleartext traffic disabled, repository-side authorization with scope checks, audited approvals.

Residual: session metadata in plain SharedPreferences, unencrypted SQLite, local single-user auth, illustrative statutory rates. None of these is claimed as solved.

## Database compatibility

`DB_VERSION` unchanged (1); no migration is required. New code uses existing columns. Existing databases remain readable and no data is rewritten.

## Installation verification

**Not performed.** No device or emulator is attached, so the APK has not been installed or launched in this phase. Do not treat the successful build as proof of runtime behaviour.

## Known blockers

1. No Android device/emulator → instrumented and UI verification BLOCKED.
2. No Windows packaging environment → desktop app out of scope.
3. Owner policy decisions pending: no-attendance payroll rule, mid-month exit field.

## Release recommendation

**Do not publish a public release yet.** The Phase 1 code is an internal-evaluation candidate: JVM tests and builds pass, but device-level acceptance tests have not executed. Recommended smallest next action: run `connectedDebugAndroidTest` on a physical device (or an x86 emulator in CI), then decide. Publishing any APK or GitHub release requires explicit owner approval.
