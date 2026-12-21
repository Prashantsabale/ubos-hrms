# UBOS HRMS v1.1.0 — implementation status (honest register)

This release is the **Android application**. It does not yet claim to satisfy the full
"Universal Business Operating System" master prompt. Status codes: DONE, PARTIAL, NOT DONE.

## Delivered in v1.1.0 (Android APK)

| Area | Status | Notes |
|---|---|---|
| Login screen as launcher entry | DONE | `AuthActivity`; session persisted; logout in drawer. |
| Superuser `prashant` / `admin@1234` | DONE | Role `SUPERUSER`, display name Prashant Sabale; unrestricted RBAC bypass + role switching. |
| Adaptive vector launcher icon | DONE | Crimson/gold monogram adaptive icon (`mipmap-anydpi-v26`). |
| Material 3 theme, contrast | DONE | Crimson/gold palette; high-contrast ink/muted text; no grey-on-grey. |
| Bottom navigation with icons/labels | DONE | 5 tabs, visible icons, labeled. |
| Navigation drawer | DONE | 11 entries incl. operations and sign out. |
| Dashboard KPIs + live chart | DONE | DB-backed counts, custom bar chart, statutory progress, quick actions. |
| Employees list/search/filter/add/edit/delete | DONE | Persisted in SQLite with audit + outbox. |
| Attendance punch in/out, evaluate, queue/history | DONE | Offline punch queue, sync status. |
| Payroll run/finalize, calculator, 19-point audit | DONE | Finalization blocked on critical findings and unverified rules. |
| Superuser statutory PT/LWF unlock | DONE (app flow) | Requires official source reference; rule values remain illustrative until legally verified. |
| Retail checklist | DONE | 20 items, PASS/FAIL/NA persisted per store/day. |
| Master Studio | DONE | Dynamic masters + record entry. |
| Sync console | DONE | Gateway URL/token/strategy, outbox view, sync-now. |
| Audit log | DONE | Immutable trail view. |
| Roles & access | DONE | Role inspection/switching with escalation guard. |
| English / Hindi / Marathi | NOT DONE | Strings are centralized but only English resources exist. |
| Windows EXE | NOT DONE | No Windows packaging in this release; cannot be produced or verified on this Android/Linux host. |
| US payroll engine | NOT DONE | Indian-engine architecture only. |
| Full ERP departmental modules | NOT DONE | Retail/Master/Sync/Audit/Roles exist; Finance, Procurement, CRM, IT, Legal etc. not built. |
| Report Builder / Import-Export Studio / AI layer | NOT DONE | Documented as roadmap. |
| Runtime UI automation tests | PARTIAL | Robolectric cannot run on this aarch64 host (no native runtime, no adb device). JVM domain/auth tests run; UI wiring verified by build + code review only. |

## Verified evidence

- `./gradlew test assembleRelease` → BUILD SUCCESSFUL.
- 8 JVM unit tests pass (domain + authentication).
- APK signed with release keystore; `apksigner verify` reports v1 + v2 schemes verified.

## Known limitations

- Statutory PT/LWF rule values are illustrative, not legally verified.
- Demo employee seed records exist for evaluation; they must not be treated as production data.
- The aarch64 host cannot execute Robolectric UI tests or connect to an adb device.
