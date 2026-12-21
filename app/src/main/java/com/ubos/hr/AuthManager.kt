package com.ubos.hr

import android.content.Context

data class UserSession(
    val username: String,
    val displayName: String,
    val roleName: String,
)

/**
 * Local authentication for the internal-evaluation build.
 *
 * The superuser credential is provisioned as requested. Production deployments must
 * replace this with the enterprise SSO/OAuth2 gateway; the session contract stays the same.
 */
object AuthManager {
    const val SUPERUSER_USERNAME = "prashant"
    const val SUPERUSER_PASSWORD = "admin@1234"
    const val SUPERUSER_ROLE = "SUPERUSER"
    const val SUPERUSER_NAME = "Prashant Sabale"

    private const val PREFS = "ubos_auth"
    private const val KEY_USER = "username"
    private const val KEY_NAME = "display_name"
    private const val KEY_ROLE = "role"
    private const val KEY_LOGGED_IN = "logged_in"

    /** Pure credential check so it can be unit-tested without Android. */
    fun authenticate(username: String, password: String): UserSession? =
        if (username.trim().lowercase() == SUPERUSER_USERNAME && password == SUPERUSER_PASSWORD) {
            UserSession(SUPERUSER_USERNAME, SUPERUSER_NAME, SUPERUSER_ROLE)
        } else {
            null
        }

    fun isSuperuser(roleName: String): Boolean = roleName == SUPERUSER_ROLE

    fun saveSession(context: Context, session: UserSession) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_USER, session.username)
            .putString(KEY_NAME, session.displayName)
            .putString(KEY_ROLE, session.roleName)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()
    }

    fun current(context: Context): UserSession? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.getBoolean(KEY_LOGGED_IN, false)) return null
        val user = p.getString(KEY_USER, "") ?: ""
        if (user.isBlank()) return null
        return UserSession(
            username = user,
            displayName = p.getString(KEY_NAME, SUPERUSER_NAME) ?: SUPERUSER_NAME,
            roleName = p.getString(KEY_ROLE, SUPERUSER_ROLE) ?: SUPERUSER_ROLE,
        )
    }

    fun logout(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
