package com.tacresq.app.notifications

import com.tacresq.app.data.model.UserNotification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPageReconcilerTest {

    @Test
    fun scansOlderUnreadPagesUsingCompositeCursor() = runBlocking {
        val calls = mutableListOf<Triple<Int, String?, Long?>>()
        val processed = mutableListOf<Long>()
        val firstPage = listOf(
            notification(10, "2026-12-05T10:00:00Z"),
            notification(9, "2026-12-05T09:00:00Z"),
        )
        val secondPage = listOf(notification(8, "2026-12-05T08:00:00Z"))

        val completed = reconcileUnreadNotificationPages(
            loadPage = { limit, beforeCreatedAt, beforeId ->
                calls += Triple(limit, beforeCreatedAt, beforeId)
                when (calls.size) {
                    1 -> Result.success(firstPage)
                    2 -> Result.success(secondPage)
                    else -> Result.success(emptyList())
                }
            },
            processPage = { page -> processed += page.map { it.id } },
            pageSize = 2,
        )

        assertTrue(completed)
        assertEquals(listOf(10L, 9L, 8L), processed)
        assertEquals(2, calls.size)
        assertEquals(Triple(2, null, null), calls.first())
        assertEquals(Triple(2, "2026-12-05T09:00:00Z", 9L), calls[1])
    }

    @Test
    fun incompletePageScanDoesNotReportBaselineComplete() = runBlocking {
        val processed = mutableListOf<Long>()
        var calls = 0
        val completed = reconcileUnreadNotificationPages(
            loadPage = { _, _, _ ->
                calls += 1
                if (calls == 1) {
                    Result.success(listOf(
                        notification(2, "2026-12-05T10:00:00Z"),
                        notification(1, "2026-12-05T09:00:00Z"),
                    ))
                } else {
                    Result.failure(IllegalStateException("temporary RPC failure"))
                }
            },
            processPage = { page -> processed += page.map { it.id } },
            pageSize = 2,
        )

        assertFalse(completed)
        assertEquals(listOf(2L, 1L), processed)
        assertEquals(2, calls)
    }

    @Test
    fun fullPageWithoutCursorFailsClosedInsteadOfRepeatingForever() = runBlocking {
        var calls = 0
        val completed = reconcileUnreadNotificationPages(
            loadPage = { _, _, _ ->
                calls += 1
                Result.success(listOf(
                    notification(2, "2026-12-05T10:00:00Z"),
                    notification(1, null),
                ))
            },
            processPage = {},
            pageSize = 2,
        )

        assertFalse(completed)
        assertEquals(1, calls)
    }

    @Test
    fun repeatedCompositeCursorFailsClosed() = runBlocking {
        var calls = 0
        val repeatedPage = listOf(
            notification(2, "2026-12-05T10:00:00Z"),
            notification(1, "2026-12-05T09:00:00Z"),
        )
        val completed = reconcileUnreadNotificationPages(
            loadPage = { _, _, _ ->
                calls += 1
                Result.success(repeatedPage)
            },
            processPage = {},
            pageSize = 2,
        )

        assertFalse(completed)
        assertEquals(2, calls)
    }

    private fun notification(id: Long, createdAt: String?) = UserNotification(
        id = id,
        incidentId = 1L,
        eventType = "incident_assigned",
        title = "Assignment",
        body = "Review the assigned incident.",
        createdAt = createdAt,
        readAt = null,
    )
}
