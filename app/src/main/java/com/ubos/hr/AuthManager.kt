package com.ubos.hr

import android.content.Context
import com.ubos.hr.domain.LoginThrottle
import com.ubos.hr.domain.PasswordHasher
import com.ubos.hr.domain.ThrottleState

data class UserSession(
    val username: String,
    val displayName: String,
    val roleName: String,
)

/**
 * Local authentication for the Android application.
 *
 * Only a salted PBKDF2 hash is stored; the plaintext password never touches disk,
 * logs or preferences. The first launch requires the owner to create the superuser
 * password (there is no shipped default password). The session holds identity and
 * role only, with an expiry; production deployments should replace this with the
 * enterprise SSO/OAuth2 gateway.
 *
 * Residual risk (documented, owner-approvable migration): the session blob lives in
 * ordinary SharedPreferences. It contains no secret, but a rooted device could
 * tamper with the stored role. Keystore-backed storage is a follow-up migration.
 */
object AuthManager {
    const val SUPERUSER_USERNAME = "prashant"
    const val SUPERUSER_ROLE = "SUPERUSER"
    const val SUPERUSER_NAME = "Prashant Sabale"
    const val SESSION_TTL_MS = 12 * 60 * 60 * 1000L

    private const val PREFS = "ubos_auth"
    private const val KEY_CREDENTIAL = "credential_hash"
    private const val KEY_USER = "username"
    private const val KEY_NAME = "display_name"
    private const val KEY_ROLE = "role"
    private const val KEY_LOGGED_IN = "logged_in"
    private const val KEY_LOGIN_AT = "login_at"
    private const val KEY_FAILED = "failed_attempts"
    private const val KEY_LOCKED_UNTIL = "locked_until"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasCredential(context: Context): Boolean =
        PasswordHasher.isWellFormed(prefs(context).getString(KEY_CREDENTIAL, null))

    /** First-run or password-rotation entry point. Validates policy and stores only a hash. */
    fun setCredential(context: Context, password: CharArray, confirm: CharArray? = null) {
        val error = PasswordHasher.policyError(password, confirm)
        require(error == null) { error ?: "" }
        prefs(context).edit()
            .putString(KEY_CREDENTIAL, PasswordHasher.hash(password))
            .apply()
    }

    fun changeCredential(context: Context, current: CharArray, next: CharArray, confirm: CharArray): Boolean {
        if (!verify(context, SUPERUSER_USERNAME, current)) return false
        setCredential(context, next, confirm)
        logout(context)
        return true
    }

    fun authenticate(context: Context, username: String, password: CharArray): UserSession? =
        if (verify(context, username, password)) {
            UserSession(SUPERUSER_USERNAME, SUPERUSER_NAME, SUPERUSER_ROLE)
        } else null

    private fun verify(context: Context, username: String, password: CharArray): Boolean {
        if (!username.trim().equals(SUPERUSER_USERNAME, ignoreCase = true)) return false
        return PasswordHasher.verify(password, prefs(context).getString(KEY_CREDENTIAL, null))
    }

    fun isSuperuser(roleName: String): Boolean = roleName == SUPERUSER_ROLE

    fun saveSession(context: Context, session: UserSession) {
        prefs(context).edit()
            .putString(KEY_USER, session.username)
            .putString(KEY_NAME, session.displayName)
            .putString(KEY_ROLE, session.roleName)
            .putBoolean(KEY_LOGGED_IN, true)
            .putLong(KEY_LOGIN_AT, System.currentTimeMillis())
            .apply()
    }

    fun current(context: Context, now: Long = System.currentTimeMillis()): UserSession? {
        val p = prefs(context)
        if (!p.getBoolean(KEY_LOGGED_IN, false)) return null
        val started = p.getLong(KEY_LOGIN_AT, 0L)
        if (started <= 0L || now - started > SESSION_TTL_MS) {
            logout(context)
            return null
        }
        val user = p.getString(KEY_USER, "") ?: ""
        if (user.isBlank()) return null
        return UserSession(
            username = user,
            displayName = p.getString(KEY_NAME, SUPERUSER_NAME) ?: SUPERUSER_NAME,
            roleName = p.getString(KEY_ROLE, SUPERUSER_ROLE) ?: SUPERUSER_ROLE,
        )
    }

    fun logout(context: Context) {
        prefs(context).edit()
            .remove(KEY_USER).remove(KEY_NAME).remove(KEY_ROLE)
            .remove(KEY_LOGGED_IN).remove(KEY_LOGIN_AT)
            .apply()
    }

    // ---- Failed-login throttling ----------------------------------------------------------

    fun throttleState(context: Context): ThrottleState {
        val p = prefs(context)
        return ThrottleState(p.getInt(KEY_FAILED, 0), p.getLong(KEY_LOCKED_UNTIL, 0L))
    }

    fun recordFailure(context: Context, now: Long = System.currentTimeMillis()): ThrottleState {
        val next = LoginThrottle.afterFailure(throttleState(context), now)
        prefs(context).edit()
            .putInt(KEY_FAILED, next.failedAttempts)
            .putLong(KEY_LOCKED_UNTIL, next.lockedUntil)
            .apply()
        return next
    }

    fun recordSuccess(context: Context) {
        prefs(context).edit()
            .putInt(KEY_FAILED, 0)
            .putLong(KEY_LOCKED_UNTIL, 0L)
            .apply()
    }
}
