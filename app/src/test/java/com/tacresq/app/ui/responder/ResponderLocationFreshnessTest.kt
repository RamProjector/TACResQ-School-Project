package com.tacresq.app.ui.responder

import org.junit.Assert.assertEquals
import org.junit.Test

class ResponderLocationFreshnessTest {
    @Test
    fun noConfirmedSendIsWaitingRatherThanCurrent() {
        assertEquals(
            ResponderLocationDeliveryFreshness.WAITING,
            responderLocationDeliveryFreshness(null, 100_000L),
        )
    }

    @Test
    fun recentSendRemainsCurrentThroughFiveNominalIntervals() {
        assertEquals(
            ResponderLocationDeliveryFreshness.CURRENT,
            responderLocationDeliveryFreshness(40_000L, 100_000L),
        )
        assertEquals(
            ResponderLocationDeliveryFreshness.CURRENT,
            responderLocationDeliveryFreshness(40_001L, 100_000L),
        )
    }

    @Test
    fun sendOlderThanSixtySecondsIsDelayed() {
        assertEquals(
            ResponderLocationDeliveryFreshness.DELAYED,
            responderLocationDeliveryFreshness(39_999L, 100_000L),
        )
    }

    @Test
    fun futureTimestampAndInvalidThresholdAreNeverReportedCurrent() {
        assertEquals(
            ResponderLocationDeliveryFreshness.INVALID_TIMESTAMP,
            responderLocationDeliveryFreshness(100_001L, 100_000L),
        )
        assertEquals(
            ResponderLocationDeliveryFreshness.INVALID_TIMESTAMP,
            responderLocationDeliveryFreshness(90_000L, 100_000L, staleAfterMillis = -1L),
        )
        assertEquals(
            ResponderLocationDeliveryFreshness.INVALID_TIMESTAMP,
            responderLocationDeliveryFreshness(-1L, 100_000L),
        )
    }
}
