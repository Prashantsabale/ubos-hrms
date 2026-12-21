package com.ubos.hr.domain

/**
 * Behavioural RBAC model reconstructed from the live HRMS administration walkthrough.
 * The source documented exact captured counts (Auditor 48 / Whole company / 0 users,
 * Branch Manager 34 / Own branch / 19, Department Manager 27 / Own department / 1,
 * Employee 0 / Not set / 1,493, External Learner 0 / Whole company / 0) but did not
 * capture the individual permission names. The codes below implement the documented
 * behaviours; the captured counts are recorded verbatim in docs/rbac_matrix.md and are
 * explicitly marked TO VERIFY against an HRMS permission export.
 */

enum class Permission {
    VIEW_EMPLOYEE, CREATE_EMPLOYEE, EDIT_EMPLOYEE, DELETE_EMPLOYEE,
    VIEW_ORG, EDIT_ORG, VIEW_ATTENDANCE, EDIT_ATTENDANCE,
    APPROVE_ATTENDANCE, APPROVE_OD, APPROVE_LEAVE, VIEW_LEAVE, EDIT_LEAVE,
    VIEW_PAYROLL, CREATE_PAYROLL, EDIT_PAYROLL, APPROVE_PAYROLL, FINALIZE_PAYROLL,
    VIEW_PAYSLIP, VIEW_STATUTORY, EDIT_STATUTORY, EXPORT_STATUTORY,
    VIEW_REPORTS, EXPORT_REPORTS, VIEW_AUDIT_LOG, EXPORT_AUDIT_LOG,
    MANAGE_ROLES, ASSIGN_ROLES, MANAGE_SETTINGS, MANAGE_MASTERS,
    MANAGE_MASTER_STUDIO, VIEW_RETAIL_AUDIT, EDIT_RETAIL_AUDIT, APPROVE_RETAIL_AUDIT,
    VIEW_INVENTORY, EDIT_INVENTORY, VIEW_FINANCE, POST_JOURNAL, APPROVE_PAYMENT,
    MANAGE_SYNC, VIEW_INTEGRATIONS, EDIT_INTEGRATIONS, MANAGE_USERS,
    VIEW_LEARNING, EDIT_LEARNING, VIEW_POSH_CASES, MANAGE_DOCUMENTS, OVERRIDE_SYSTEM
}

enum class DataScope { ALL, COMPANY, BRANCH, DEPARTMENT, REPORTING_TREE, OWN, NOT_SET }

data class RoleDefinition(
    val name: String,
    val permissions: Set<Permission>,
    val scope: DataScope,
    val description: String,
    val capturedPermissionCount: Int? = null,
    val capturedUserCount: Int? = null,
)

data class ActorContext(
    val employeeId: Long = -1,
    val branchId: String = "",
    val departmentId: String = "",
    val reporteeIds: Set<Long> = emptySet(),
)

interface ScopedTarget {
    val employeeId: Long
    val branchId: String
    val departmentId: String
}

object RbacPolicy {
    private val readAll: Set<Permission> = setOf(
        Permission.VIEW_EMPLOYEE, Permission.VIEW_ORG, Permission.VIEW_ATTENDANCE,
        Permission.VIEW_LEAVE, Permission.VIEW_PAYROLL, Permission.VIEW_PAYSLIP,
        Permission.VIEW_STATUTORY, Permission.VIEW_REPORTS, Permission.EXPORT_REPORTS,
        Permission.VIEW_AUDIT_LOG, Permission.EXPORT_AUDIT_LOG, Permission.VIEW_RETAIL_AUDIT,
        Permission.VIEW_INVENTORY, Permission.VIEW_FINANCE, Permission.VIEW_INTEGRATIONS,
        Permission.VIEW_LEARNING, Permission.VIEW_POSH_CASES, Permission.EXPORT_STATUTORY,
    )

    const val SUPERUSER = "SUPERUSER"

    val ROLES: Map<String, RoleDefinition> = listOf(
        RoleDefinition(SUPERUSER, Permission.entries.toSet(), DataScope.ALL,
            "Prashant Sabale - unrestricted superuser: full CRUD, any role, statutory attestation and module customization.",
            capturedPermissionCount = Permission.entries.size, capturedUserCount = 1),
        RoleDefinition("Super Admin", Permission.entries.toSet(), DataScope.ALL,
            "Highest administrative control, including overrides and role assignment."),
        RoleDefinition("System Administrator",
            (Permission.entries.toSet() - setOf(Permission.FINALIZE_PAYROLL, Permission.APPROVE_PAYROLL,
                Permission.APPROVE_PAYMENT, Permission.POST_JOURNAL, Permission.VIEW_POSH_CASES)),
            DataScope.ALL, "Platform settings, role definitions and technical administration."),
        RoleDefinition("HR Administrator",
            readAll + setOf(Permission.CREATE_EMPLOYEE, Permission.EDIT_EMPLOYEE, Permission.EDIT_ORG,
                Permission.EDIT_ATTENDANCE, Permission.EDIT_LEAVE, Permission.MANAGE_MASTERS,
                Permission.MANAGE_USERS, Permission.MANAGE_DOCUMENTS, Permission.MANAGE_MASTER_STUDIO),
            DataScope.COMPANY, "HR master data, policies and workflows."),
        RoleDefinition("HR Executive",
            readAll + setOf(Permission.CREATE_EMPLOYEE, Permission.EDIT_EMPLOYEE,
                Permission.EDIT_LEAVE, Permission.MANAGE_DOCUMENTS),
            DataScope.COMPANY, "Onboarding, employee queries and record maintenance."),
        RoleDefinition("Payroll Administrator",
            readAll + setOf(Permission.CREATE_PAYROLL, Permission.EDIT_PAYROLL, Permission.EDIT_STATUTORY,
                Permission.EXPORT_STATUTORY, Permission.MANAGE_SYNC),
            DataScope.COMPANY, "Payroll processing, salary structures and statutory compliance."),
        RoleDefinition("Finance",
            readAll + setOf(Permission.POST_JOURNAL, Permission.APPROVE_PAYMENT, Permission.APPROVE_PAYROLL),
            DataScope.COMPANY, "Posting, payments and financial approvals."),
        RoleDefinition("Auditor (System)", readAll, DataScope.COMPANY,
            "Read-only access across the organization for audit and compliance review.",
            capturedPermissionCount = 48, capturedUserCount = 0),
        RoleDefinition("Branch Manager (System)",
            setOf(Permission.VIEW_EMPLOYEE, Permission.VIEW_ORG, Permission.VIEW_ATTENDANCE,
                Permission.APPROVE_ATTENDANCE, Permission.APPROVE_OD, Permission.APPROVE_LEAVE,
                Permission.VIEW_LEAVE, Permission.VIEW_REPORTS, Permission.VIEW_RETAIL_AUDIT,
                Permission.EDIT_RETAIL_AUDIT, Permission.VIEW_PAYROLL, Permission.VIEW_INVENTORY),
            DataScope.BRANCH, "Branch org view and attendance/leave/OD approvals.",
            capturedPermissionCount = 34, capturedUserCount = 19),
        RoleDefinition("Department Manager (System)",
            setOf(Permission.VIEW_EMPLOYEE, Permission.VIEW_ORG, Permission.VIEW_ATTENDANCE,
                Permission.APPROVE_ATTENDANCE, Permission.APPROVE_OD, Permission.APPROVE_LEAVE,
                Permission.VIEW_LEAVE, Permission.VIEW_REPORTS),
            DataScope.DEPARTMENT, "Department org view and approvals.",
            capturedPermissionCount = 27, capturedUserCount = 1),
        RoleDefinition("Reporting Manager",
            setOf(Permission.VIEW_EMPLOYEE, Permission.VIEW_ATTENDANCE, Permission.APPROVE_ATTENDANCE,
                Permission.APPROVE_OD, Permission.APPROVE_LEAVE, Permission.VIEW_LEAVE, Permission.VIEW_PAYSLIP),
            DataScope.REPORTING_TREE, "Direct-report team approvals through the hierarchy."),
        RoleDefinition("Supervisor",
            setOf(Permission.VIEW_EMPLOYEE, Permission.VIEW_ATTENDANCE, Permission.EDIT_ATTENDANCE,
                Permission.VIEW_REPORTS, Permission.VIEW_RETAIL_AUDIT, Permission.EDIT_RETAIL_AUDIT),
            DataScope.BRANCH, "Frontline supervision and routine approvals."),
        RoleDefinition("L&D Manager",
            readAll + setOf(Permission.EDIT_LEARNING), DataScope.COMPANY, "Learning programmes and reporting."),
        RoleDefinition("Sales Head",
            readAll + setOf(Permission.APPROVE_RETAIL_AUDIT), DataScope.COMPANY, "Sales organisation oversight."),
        RoleDefinition("Employee (System)", emptySet(), DataScope.NOT_SET,
            "Standard employee access with no administrative privileges.",
            capturedPermissionCount = 0, capturedUserCount = 1493),
        RoleDefinition("External Learner (System)", setOf(Permission.VIEW_LEARNING), DataScope.COMPANY,
            "Vendor-supplied consultant or temporary staff limited to Learning.",
            capturedPermissionCount = 0, capturedUserCount = 0),
    ).associateBy { it.name }

    fun role(name: String): RoleDefinition =
        ROLES[name] ?: ROLES.getValue("Employee (System)")

    fun can(roleName: String, permission: Permission): Boolean =
        roleName == SUPERUSER || role(roleName).permissions.contains(permission)

    /**
     * Privilege-escalation safeguard from the source report: a user cannot assign a role
     * containing permissions they do not themselves possess.
     */
    fun canAssign(actorRole: String, targetRole: String): Boolean {
        if (actorRole == SUPERUSER) return true
        val actor = role(actorRole).permissions
        val target = role(targetRole).permissions
        return target.all { it in actor }
    }

    fun inScope(roleName: String, actor: ActorContext, target: ScopedTarget): Boolean {
        if (roleName == SUPERUSER || roleName == "Super Admin") return true
        return when (role(roleName).scope) {
            DataScope.ALL, DataScope.COMPANY -> true
            DataScope.BRANCH -> actor.branchId.isNotBlank() && actor.branchId == target.branchId
            DataScope.DEPARTMENT -> actor.departmentId.isNotBlank() && actor.departmentId == target.departmentId
            DataScope.REPORTING_TREE -> actor.employeeId == target.employeeId || actor.reporteeIds.contains(target.employeeId)
            DataScope.OWN -> actor.employeeId == target.employeeId
            DataScope.NOT_SET -> actor.employeeId == target.employeeId
        }
    }
}
