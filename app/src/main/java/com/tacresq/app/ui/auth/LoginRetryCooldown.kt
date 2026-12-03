package com.tacresq.app.ui.auth

/**
 * A local user-experience cooldown that mirrors the trusted Render/Laravel
 * Supabase password-login proxy's Retry-After response. Server-side rate
 * limiting is authoritative; this helper only disables repeated UI retries.
 */
internal class LoginRetryCooldown(
    private val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
) {
    private var blockedUntilElapsedMillis = 0L

    init {
        require(cooldownMillis > 0) { "Cooldown must be positive." }
    }

    fun start(nowElapsedMillis: Long, durationMillis: Long = cooldownMillis) {
        require(nowElapsedMillis >= 0) { "Elapsed time cannot be negative." }
        require(durationMillis > 0) { "Cooldown must be positive." }
        blockedUntilElapsedMillis = maxOf(blockedUntilElapsedMillis, nowElapsedMillis + durationMillis)
    }

    fun remainingMillis(nowElapsedMillis: Long): Long {
        require(nowElapsedMillis >= 0) { "Elapsed time cannot be negative." }
        return (blockedUntilElapsedMillis - nowElapsedMillis).coerceAtLeast(0L)
    }

    fun remainingSeconds(nowElapsedMillis: Long): Int {
        val remaining = remainingMillis(nowElapsedMillis)
        return ((remaining + 999L) / 1_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private companion object {
        const val DEFAULT_COOLDOWN_MILLIS = 60_000L
    }
}
