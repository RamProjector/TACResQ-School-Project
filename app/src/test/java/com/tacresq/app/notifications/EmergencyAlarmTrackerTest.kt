package com.tacresq.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyAlarmTrackerTest {
    @Test
    fun acknowledgingOneIncidentLeavesOtherEmergencyAlarmsActive() {
        val tracker = EmergencyAlarmTracker()
        tracker.replaceActive(listOf(101L, 202L))

        assertTrue(tracker.hasActiveAlerts())
        assertTrue(tracker.remove(101L))
        assertEquals(setOf(202L), tracker.activeNotificationIds())
        assertTrue(tracker.hasActiveAlerts())

        assertTrue(tracker.remove(202L))
        assertFalse(tracker.hasActiveAlerts())
    }

    @Test
    fun completedReconciliationReplacesOldActiveAlerts() {
        val tracker = EmergencyAlarmTracker()
        tracker.replaceActive(listOf(101L, 202L))
        tracker.observe(listOf(303L))

        assertEquals(setOf(101L, 202L, 303L), tracker.activeNotificationIds())

        tracker.replaceActive(listOf(202L, 303L))

        assertEquals(setOf(202L, 303L), tracker.activeNotificationIds())
        assertTrue(tracker.hasActiveAlerts())
    }

    @Test
    fun incompleteReconciliationCanOnlyAddObservedAlerts() {
        val tracker = EmergencyAlarmTracker()
        tracker.replaceActive(listOf(101L))

        tracker.observe(listOf(202L))

        assertEquals(setOf(101L, 202L), tracker.activeNotificationIds())
        assertTrue(tracker.hasActiveAlerts())
    }
}
