# RBAC Matrix (source-derived)

From `HRMS_System_Administration_Consolidated_Report.docx` (19 Dec 2026):

| Role | Permissions (captured) | Default scope | Users (captured) | Status |
|---|---|---|---|---|
| Auditor (System) | 48 | Whole company | 0 | Allowed |
| Branch Manager (System) | 34 | Own branch | 19 | Allowed |
| Department Manager (System) | 27 | Own department | 1 | Allowed |
| Employee (System) | 0 | Not set | 1,493 | Allowed |
| External Learner (System) | 0 | Whole company | 0 | Allowed |

Additional reviewed roles: Super Admin, System Administrator, Admin, Operation Administrator, IT, HR Administrator, HR Executive, Payroll Administrator, L&D Manager, L&D Executive, Newsletter Editor, Senior Management, Zonal Head, Sales Head, Assistant Branch Incharge, Supervisor, Reporting Manager, Vendor Coordinator. (Historical transcript misread "Doctor Coordinator" was corrected to "Vendor Coordinator".)

**Safeguards implemented**
- A user cannot assign a role containing a permission they do not hold (`RbacPolicy.canAssign`).
- Row scope: company, branch, department, reporting tree, own, not-set (`RbacPolicy.inScope`).
- Privileged role assignment and payroll finalization require maker-checker separation.
- Auditor is read-only; Employee has no administrative permissions.

**TO VERIFY:** the source did not capture the individual permission names for the five roles with exact counts. The app implements the documented behaviours with 48 permission codes; reconcile against an HRMS permission export before production.
