package com.tacresq.app.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginRetryCooldownTest {
    @Test
    fun cooldownStartsAtSixtySecondsAndCountsDownUsingElapsedTime() {
        val cooldown = LoginRetryCooldown()

        assertEquals(0, cooldown.remainingSeconds(10_000L))
        cooldown.start(10_000L)

        assertEquals(60, cooldown.remainingSeconds(10_000L))
        assertEquals(45, cooldown.remainingSeconds(25_001L))
        assertEquals(1, cooldown.remainingSeconds(69_001L))
        assertEquals(0, cooldown.remainingSeconds(70_000L))
    }

    @Test
    fun repeatedRateLimitExtendsCooldownWithoutShorteningIt() {
        val cooldown = LoginRetryCooldown(cooldownMillis = 30_000L)

        cooldown.start(10_000L)
        cooldown.start(20_000L)

        assertEquals(30, cooldown.remainingSeconds(20_000L))
        assertEquals(0, cooldown.remainingSeconds(50_000L))
    }

    @Test
    fun cooldownExpiresExactlyAtItsDeadline() {
        val cooldown = LoginRetryCooldown(cooldownMillis = 5_000L)

        cooldown.start(100L)

        assertEquals(1, cooldown.remainingSeconds(4_100L))
        assertEquals(0, cooldown.remainingSeconds(5_100L))
    }
}
