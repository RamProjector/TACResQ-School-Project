package com.tacresq.app.notifications

/**
 * Tracks independent emergency alert IDs for the foreground alarm.
 *
 * The sound is active while at least one server-confirmed, unacknowledged alert
 * remains. Removing one ID must never silence another incident's alert.
 */
internal class EmergencyAlarmTracker {
    private var activeIds: Set<Long> = emptySet()

    fun replaceActive(notificationIds: Iterable<Long>) {
        activeIds = notificationIds.filter { it > 0 }.toSet()
    }

    fun observe(notificationIds: Iterable<Long>) {
        activeIds = activeIds + notificationIds.filter { it > 0 }
    }

    fun remove(notificationId: Long): Boolean {
        if (notificationId !in activeIds) return false
        activeIds = activeIds - notificationId
        return true
    }

    fun hasActiveAlerts(): Boolean = activeIds.isNotEmpty()

    fun activeNotificationIds(): Set<Long> = activeIds
}
