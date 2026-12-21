package com.ubos.hr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthManagerTest {
    @Test
    fun superuser_credentials_are_exact_and_unrestricted() {
        val session = AuthManager.authenticate("prashant", "admin@1234")
        assertEquals(AuthManager.SUPERUSER_USERNAME, session?.username)
        assertEquals(AuthManager.SUPERUSER_NAME, session?.displayName)
        assertEquals(AuthManager.SUPERUSER_ROLE, session?.roleName)
        assertTrue(AuthManager.isSuperuser(session!!.roleName))
        assertTrue(com.ubos.hr.domain.RbacPolicy.can(session.roleName,
            com.ubos.hr.domain.Permission.EDIT_STATUTORY))
        assertTrue(com.ubos.hr.domain.RbacPolicy.canAssign(session.roleName, "Super Admin"))
    }

    @Test
    fun invalid_credentials_are_rejected() {
        assertNull(AuthManager.authenticate("prashant", "wrong"))
        assertNull(AuthManager.authenticate("unknown", "admin@1234"))
        assertNull(AuthManager.authenticate("", ""))
        assertEquals(AuthManager.SUPERUSER_USERNAME,
            AuthManager.authenticate("  PRASHANT  ", "admin@1234")?.username)
    }
}
