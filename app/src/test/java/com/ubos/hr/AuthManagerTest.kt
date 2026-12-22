package com.ubos.hr

import com.ubos.hr.domain.ActorContext
import com.ubos.hr.domain.LoginThrottle
import com.ubos.hr.domain.PasswordHasher
import com.ubos.hr.domain.Permission
import com.ubos.hr.domain.RbacPolicy
import com.ubos.hr.domain.ScopedTarget
import com.ubos.hr.domain.ThrottleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Security tests for the pure credential, throttling and superuser policy.
 * Context-bound storage tests require an Android runtime and are marked BLOCKED
 * in the Phase 1 report (no device/emulator on this host).
 */
class AuthManagerTest {

    @Test
    fun password_hashing_roundtrip_is_salted_and_verifiable() {
        val password = "Test-Passw0rd!".toCharArray()
        val first = PasswordHasher.hash(password)
        val second = PasswordHasher.hash(password)
        assertNotEquals("Each hash must use a unique salt", first, second)
        assertTrue(PasswordHasher.isWellFormed(first))
        assertTrue(PasswordHasher.verify(password, first))
        assertTrue(PasswordHasher.verify(password, second))
    }

    @Test
    fun wrong_or_malformed_password_is_rejected() {
        val stored = PasswordHasher.hash("Test-Passw0rd!".toCharArray())
        assertFalse(PasswordHasher.verify("Wrong-Passw0rd!".toCharArray(), stored))
        assertFalse(PasswordHasher.verify("Test-Passw0rd!".toCharArray(), null))
        assertFalse(PasswordHasher.verify("Test-Passw0rd!".toCharArray(), "plaintext"))
        assertFalse(PasswordHasher.verify("Test-Passw0rd!".toCharArray(), "pbkdf2_sha256\$120000\$zz\$zz"))
        assertFalse(PasswordHasher.verify("Test-Passw0rd!".toCharArray(), "md5\$1\$aa\$bb"))
    }

    @Test
    fun password_policy_enforces_length_complexity_and_confirmation() {
        assertTrue(PasswordHasher.policyError("short".toCharArray()) != null)
        assertTrue(PasswordHasher.policyError("onlyletters".toCharArray()) != null)
        assertTrue(PasswordHasher.policyError("12345678".toCharArray()) != null)
        assertTrue(PasswordHasher.policyError("GoodPass1".toCharArray(), "GoodPass2".toCharArray()) != null)
        assertEquals(null, PasswordHasher.policyError("GoodPass1".toCharArray(), "GoodPass1".toCharArray()))
    }

    @Test
    fun throttle_locks_after_five_failures_and_expires() {
        val now = 1_000_000L
        var state = ThrottleState()
        repeat(4) {
            state = LoginThrottle.afterFailure(state, now)
            assertFalse(LoginThrottle.isLocked(state, now))
        }
        state = LoginThrottle.afterFailure(state, now)
        assertTrue(LoginThrottle.isLocked(state, now))
        assertEquals(60L, LoginThrottle.remainingSeconds(state, now))
        assertFalse(LoginThrottle.isLocked(state, now + LoginThrottle.LOCKOUT_MS + 1))
        assertEquals(ThrottleState(), LoginThrottle.afterSuccess())
    }

    @Test
    fun superuser_role_is_unrestricted_and_cannot_be_granted_by_lower_roles() {
        assertTrue(RbacPolicy.can(RbacPolicy.SUPERUSER, Permission.EDIT_STATUTORY))
        assertTrue(RbacPolicy.canAssign(RbacPolicy.SUPERUSER, "Super Admin"))
        assertFalse(RbacPolicy.canAssign("Branch Manager (System)", RbacPolicy.SUPERUSER))
        assertTrue(RbacPolicy.can(RbacPolicy.SUPERUSER, Permission.VIEW_POSH_CASES))

        val target = object : ScopedTarget {
            override val employeeId = 9L
            override val branchId = "B2"
            override val departmentId = "SALES"
        }
        assertTrue(RbacPolicy.inScope(RbacPolicy.SUPERUSER, ActorContext(1, "B1", "ADMIN"), target))
    }
}
