package com.tacresq.app.notifications

import com.tacresq.app.data.model.UserNotification
import kotlinx.coroutines.CancellationException

internal const val NOTIFICATION_RECONCILIATION_PAGE_SIZE = 100

/**
 * Scans every unread notification page with a stable (created_at, id) keyset.
 *
 * The cursor is intentionally local to one sweep. A later sweep starts from the
 * newest row again so transactions that commit out of order cannot be skipped
 * permanently. The caller owns notification-ID deduplication across sweeps.
 */
internal suspend fun reconcileUnreadNotificationPages(
    loadPage: suspend (
        limit: Int,
        beforeCreatedAt: String?,
        beforeId: Long?,
    ) -> Result<List<UserNotification>>,
    processPage: suspend (List<UserNotification>) -> Unit,
    pageSize: Int = NOTIFICATION_RECONCILIATION_PAGE_SIZE,
): Boolean {
    require(pageSize in 1..NOTIFICATION_RECONCILIATION_PAGE_SIZE)

    var beforeCreatedAt: String? = null
    var beforeId: Long? = null

    while (true) {
        val result = try {
            loadPage(pageSize, beforeCreatedAt, beforeId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }

        val page = result.getOrNull() ?: return false
        if (page.size > pageSize) return false
        if (page.isEmpty()) return true

        try {
            processPage(page)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }

        if (page.size < pageSize) return true

        val last = page.last()
        val nextCreatedAt = last.createdAt?.takeIf { it.isNotBlank() } ?: return false
        val nextId = last.id.takeIf { it > 0 } ?: return false
        if (beforeCreatedAt == nextCreatedAt && beforeId == nextId) return false

        beforeCreatedAt = nextCreatedAt
        beforeId = nextId
    }
}
