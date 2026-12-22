package com.ubos.hr.domain

/** Immutable failed-login state; persisted by the authentication layer. */
data class ThrottleState(
    val failedAttempts: Int = 0,
    val lockedUntil: Long = 0L,
)

/**
 * Deterministic login throttling: five consecutive failures lock the account
 * for 60 seconds. A successful login resets the state.
 */
object LoginThrottle {
    const val MAX_ATTEMPTS = 5
    const val LOCKOUT_MS = 60_000L

    fun isLocked(state: ThrottleState, now: Long): Boolean = state.lockedUntil > now

    fun remainingSeconds(state: ThrottleState, now: Long): Long =
        if (!isLocked(state, now)) 0 else ((state.lockedUntil - now + 999) / 1000)

    fun attemptsLeft(state: ThrottleState, now: Long): Int =
        if (isLocked(state, now)) 0 else (MAX_ATTEMPTS - state.failedAttempts).coerceAtLeast(0)

    fun afterFailure(state: ThrottleState, now: Long): ThrottleState {
        if (isLocked(state, now)) return state
        val attempts = state.failedAttempts + 1
        return if (attempts >= MAX_ATTEMPTS)
            ThrottleState(0, now + LOCKOUT_MS)
        else
            ThrottleState(attempts, 0L)
    }

    fun afterSuccess(): ThrottleState = ThrottleState()

    fun afterExpiry(state: ThrottleState, now: Long): ThrottleState =
        if (state.lockedUntil in 1..now) ThrottleState() else state
}
