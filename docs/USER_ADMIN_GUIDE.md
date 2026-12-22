# UBOS HRMS — User & Administrator Guide (beginner friendly)

## 1. Installation

1. Download `ubos-hrms-v1.1.0.apk` from the GitHub release page (Phase 1 fixes are not yet released).
2. On the phone, allow installation from this source when prompted.
3. Open **UBOS HRMS**. Requires Android 5.0 (API 21) or newer.

## 2. First-time setup

On first launch the app asks you to **create the superuser password** for the account `prashant`.

- Minimum 8 characters, at least one letter and one digit.
- Choose a strong password and store it in a password manager. It cannot be recovered; only reset by clearing app data (which deletes local records).
- The password is stored as a salted PBKDF2 hash, never as plaintext.

If you already had an old installation, the previous credential is treated as compromised and you must create a new password.

## 3. Login and logout

- Enter username `prashant` and your password. Five wrong attempts lock login for 60 seconds.
- Sessions expire after 12 hours, and on every app restart check.
- Drawer → Sign out ends the session.
- Drawer → Change password rotates the password and signs you out.

## 4. Roles

The top **VIEWING AS** selector lets the superuser inspect the app as another role. The lower role cannot escalate back within the session; restart to return to SUPERUSER. Roles include HR Administrator, Payroll Administrator, Finance, Auditor, Branch Manager, Department Manager, Supervisor, Employee and others.

## 5. Employees

Bottom tab **Employees**:
- Search by name, position or code; filter by branch or active status.
- **+** adds an employee; tap a card to edit; **Delete** removes it (audited, with an outbox tombstone).
- **Last working date** (optional, `YYYY-MM-DD`) prorates payroll through that date when the employee exits mid-month.

## 6. Attendance

Bottom tab **Attendance**:
- Choose an employee and a shift date.
- **PUNCH IN / PUNCH OUT** save locally and queue for sync (works offline).
- **Evaluate day** computes status, late/early minutes, OT and paid days.
- The queue panel shows unsynced punches and recent evaluated days.

## 7. Payroll

See `docs/PAYROLL_OPERATING_GUIDE.md` for the full procedure, maker–checker lifecycle and the 19-point audit.

## 8. Audit logs

Drawer → Audit log shows the most recent 200 events (immutable by convention; no edit/delete UI exists).

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| "Invalid credentials" | Wrong password; after 5 attempts wait 60 s |
| "Access denied for role …" | The inspected role lacks permission; switch back to SUPERUSER |
| "Statutory rules unverified" | Attest the PT/LWF rule pack with an official source |
| "Cannot finalize: critical Smart Audit findings" | Read the listed AUD codes and fix the data |
| "Cannot finalize: N attendance exception(s)" | Record and evaluate attendance, then Payroll → Resolve attendance exception (needs approval permission) |
| "An active payroll run already exists" | Reject or finish the existing run for that period |
| App data lost after reinstall | Expected: uninstall clears the local database |

## 10. Backup and recovery

- Local data lives in the app-private SQLite database `ubos.db`. `allowBackup` is disabled for security; Android cloud backup will not copy it.
- There is **no export/backup UI yet**. A device-level backup via adb (debug builds) or the enterprise Postgres gateway is the current path.
- Recovery from the gateway depends on the server-side PostgreSQL backup and disaster-recovery procedure (`docs/database/DISASTER_RECOVERY.md`).

## 11. Known limitations

- One local superuser; no multi-user directory or SSO.
- English UI only.
- Device/emulator UI tests could not be executed on this host.
- Windows desktop app and additional business domains are not part of this build.
