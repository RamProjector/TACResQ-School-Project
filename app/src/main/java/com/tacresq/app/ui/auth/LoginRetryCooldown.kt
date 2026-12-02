package com.tacresq.app.ui.auth

/**
 * A local user-experience cooldown activated only after Supabase Auth rejects
 * a password sign-in with HTTP 429. Supabase remains the authoritative
 * enforcement point; this class only prevents repeated retries from this UI.
 */
internal class LoginRetryCooldown(
    private val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
) {
    private var blockedUntilElapsedMillis = 0L

    init {
        require(cooldownMillis > 0) { "Cooldown must be positive." }
    }

    fun start(nowElapsedMillis: Long) {
        require(nowElapsedMillis >= 0) { "Elapsed time cannot be negative." }
        blockedUntilElapsedMillis = maxOf(blockedUntilElapsedMillis, nowElapsedMillis + cooldownMillis)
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
