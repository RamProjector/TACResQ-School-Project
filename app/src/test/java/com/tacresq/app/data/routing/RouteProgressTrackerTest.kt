package com.tacresq.app.data.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteProgressTrackerTest {
    private val route = RouteResult(
        geometry = listOf(
            RouteCoordinate(11.0, 125.0),
            RouteCoordinate(11.0, 125.01),
            RouteCoordinate(11.0, 125.02),
        ),
        distanceMeters = 2_000.0,
        durationSeconds = 240.0,
        instructions = listOf(
            RouteInstruction("Continue straight", 1_000.0, 120.0),
            RouteInstruction("Turn right", 1_000.0, 120.0),
        ),
        generatedAtEpochMillis = 10_000L,
    )

    @Test
    fun reportsAlongRouteAndRemainingDistance() {
        val tracker = RouteProgressTracker(route)
        val progress = tracker.update(RouteCoordinate(11.0, 125.01), 5f, 11_000L)

        assertTrue(progress != null)
        assertFalse(progress!!.isOffRoute)
        assertEquals(11_000L, progress.updatedAtEpochMillis)
        assertEquals(0.5, progress.progressFraction, 0.03)
        assertEquals(1_000.0, progress.distanceRemainingMeters, 20.0)
        assertEquals("Turn right", progress.nextInstruction?.text)
        assertEquals(1_000.0, progress.distanceToNextInstructionMeters!!, 20.0)
    }

    @Test
    fun doesNotAdvanceProgressWhenFixIsOffRoute() {
        val tracker = RouteProgressTracker(route)
        val first = tracker.update(RouteCoordinate(11.0, 125.005), 5f, 11_000L)!!
        val offRoute = tracker.update(RouteCoordinate(11.003, 125.015), 5f, 12_000L)!!

        assertTrue(offRoute.isOffRoute)
        assertTrue(offRoute.distanceFromRouteMeters > 75.0)
        assertEquals(first.distanceAlongRouteMeters, offRoute.distanceAlongRouteMeters, 0.001)
    }

    @Test
    fun progressNeverMovesBackwardFromGpsJitter() {
        val tracker = RouteProgressTracker(route)
        val later = tracker.update(RouteCoordinate(11.0, 125.015), 5f, 11_000L)!!
        val earlier = tracker.update(RouteCoordinate(11.0, 125.009), 5f, 12_000L)!!

        assertEquals(later.distanceAlongRouteMeters, earlier.distanceAlongRouteMeters, 0.001)
    }

    @Test
    fun rejectsMissingPoorAndStaleFixes() {
        val tracker = RouteProgressTracker(route)

        assertNull(tracker.update(RouteCoordinate(11.0, 125.005), null, 11_000L))
        assertNull(tracker.update(RouteCoordinate(11.0, 125.005), 100f, 11_000L))
        assertNull(tracker.update(RouteCoordinate(11.0, 125.005), 5f, 200_001L))
    }

    @Test
    fun clampsProgressAtRouteEnd() {
        val tracker = RouteProgressTracker(route)
        val progress = tracker.update(RouteCoordinate(11.0, 125.02), 5f, 11_000L)!!

        assertEquals(1.0, progress.progressFraction, 0.001)
        assertEquals(0.0, progress.distanceRemainingMeters, 0.001)
        assertNull(progress.nextInstruction)
    }
}
