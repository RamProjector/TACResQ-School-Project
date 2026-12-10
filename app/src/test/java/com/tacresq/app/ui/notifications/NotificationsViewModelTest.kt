package com.tacresq.app.ui.notifications

import com.tacresq.app.data.model.UserNotification
import com.tacresq.app.data.repo.NotificationRepository
import com.tacresq.app.data.realtime.NotificationRealtime
import com.tacresq.app.data.realtime.RealtimeConnectionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class NotificationsViewModelTest {
    @Test
    fun notificationDateGroupsUseTodayYesterdayAndEarlier() {
        val today = LocalDate.of(2026, 12, 5)
        fun timestamp(date: LocalDate): String =
            date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toString()

        assertEquals("Today", notificationDateGroup(timestamp(today), today))
        assertEquals("Yesterday", notificationDateGroup(timestamp(today.minusDays(1)), today))
        assertEquals("Earlier", notificationDateGroup(timestamp(today.minusDays(2)), today))
        assertEquals("Earlier", notificationDateGroup("not-a-timestamp", today))
    }

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun focusedNotificationAlreadyInInboxMovesToTopWithoutDuplicate() {
        val page = (1L..50L).map { id ->
            unreadNotification.copy(id = id, title = "Notification $id")
        }
        val focused = page.last()

        val displayed = prioritizeFocusedNotification(page, focused)

        assertEquals(50, displayed.size)
        assertEquals(focused.id, displayed.first().id)
        assertEquals(1, displayed.count { it.id == focused.id })
    }

    @Test
    fun focusedNotificationOutsideInboxPageIsPrepended() {
        val focused = unreadNotification.copy(id = 999L, title = "Older notification")

        val displayed = prioritizeFocusedNotification(listOf(unreadNotification), focused)

        assertEquals(listOf(999L, unreadNotification.id), displayed.map { it.id })
    }

    @Test
    fun realtimeStartupFailureDoesNotCrashInboxOrBlockServerRefresh() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(unreadNotification)) },
        )
        val realtime = FakeNotificationRealtime(
            startFailure = IllegalStateException("invalid realtime endpoint"),
        )
        val viewModel = NotificationsViewModel(repository, realtime)

        viewModel.startRealtime()
        viewModel.refresh()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.realtimeStartError)
        assertEquals(listOf(unreadNotification), viewModel.state.value.items)
        assertFalse(viewModel.state.value.loading)
        assertFalse(viewModel.state.value.refreshing)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun pushTapLoadsExactNotificationAndRefreshesTheInbox() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(unreadNotification)) },
            lookup = { Result.success(unreadNotification) },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(unreadNotification.id)
        advanceUntilIdle()

        assertEquals(50, repository.lastRequestedLimit)
        assertEquals(unreadNotification.id, repository.lastLookupId)
        assertEquals(unreadNotification.id, viewModel.state.value.focusedNotificationId)
        assertEquals(unreadNotification, viewModel.state.value.focusedNotification)
        assertEquals(listOf(unreadNotification), viewModel.state.value.items)
        assertFalse(viewModel.state.value.focusLookupLoading)
        assertFalse(viewModel.state.value.loading)
        assertFalse(viewModel.state.value.refreshing)
    }

    @Test
    fun pushTapFindsOlderOwnedNotificationOutsideTheNewestInboxPage() = runTest {
        val recent = unreadNotification.copy(id = 900L, title = "Recent notification")
        val older = unreadNotification.copy(id = 42L, title = "Older notification")
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(recent)) },
            lookup = { requestedId -> if (requestedId == older.id) Result.success(older) else Result.success(null) },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(older.id)
        advanceUntilIdle()

        assertEquals(listOf(recent), viewModel.state.value.items)
        assertEquals(older, viewModel.state.value.focusedNotification)
        assertEquals(older.id, viewModel.state.value.focusedNotificationId)
        assertFalse(viewModel.state.value.focusedNotificationMissing)
    }

    @Test
    fun lookupForRemovedOrUnownedNotificationReturnsSafeNotFoundState() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(unreadNotification)) },
            lookup = { Result.success(null) },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(987654L)
        advanceUntilIdle()

        assertNull(viewModel.state.value.focusedNotification)
        assertTrue(viewModel.state.value.focusedNotificationMissing)
        assertNull(viewModel.state.value.focusLookupError)
    }

    @Test
    fun lookupExceptionUsesGenericMessageWithoutBackendDetails() = runTest {
        val repository = FakeNotificationRepository(
            lookup = { throw IllegalStateException("sensitive backend detail") },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(unreadNotification.id)
        advanceUntilIdle()

        assertEquals(
            "Could not verify this alert. Refresh your inbox and try again.",
            viewModel.state.value.focusLookupError,
        )
        assertFalse(viewModel.state.value.focusLookupError!!.contains("sensitive backend detail"))
        assertFalse(viewModel.state.value.focusLookupLoading)
    }

    @Test
    fun invalidPushTapDoesNotStartAnInboxRequest() = runTest {
        val repository = FakeNotificationRepository()
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(0L)
        advanceUntilIdle()

        assertEquals(0, repository.lastRequestedLimit)
        assertNull(repository.lastLookupId)
        assertNull(viewModel.state.value.focusedNotificationId)
    }

    @Test
    fun refreshThrownExceptionUsesGenericErrorAndClearsProgress() = runTest {
        val repository = FakeNotificationRepository(
            load = {
                throw IllegalStateException("sensitive backend detail")
            },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.refresh()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.loading)
        assertFalse(viewModel.state.value.refreshing)
        assertEquals("Could not load notifications. Try again.", viewModel.state.value.error)
        assertFalse(viewModel.state.value.error!!.contains("sensitive backend detail"))
    }

    @Test
    fun refreshResultFailurePreservesRepositoryMessageAndClearsProgress() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.failure(IllegalStateException("Service temporarily unavailable")) },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.refresh()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.loading)
        assertFalse(viewModel.state.value.refreshing)
        assertEquals("Service temporarily unavailable", viewModel.state.value.error)
    }

    @Test
    fun refreshCancellationPropagatesWithoutShowingErrorAndClearsProgress() = runTest {
        val repository = FakeNotificationRepository(
            load = { throw CancellationException("cancel refresh") },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.refresh()
        advanceUntilIdle()

        assertTrue(repository.lastLoadJob?.isCancelled == true)
        assertFalse(viewModel.state.value.loading)
        assertFalse(viewModel.state.value.refreshing)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun acknowledgeEmergencyAlertDoesNotMarkItRead() = runTest {
        val emergency = unreadNotification.copy(eventType = "incident_request_created")
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(emergency)) },
            acknowledge = { requestedId -> Result.success(requestedId == emergency.id) },
        )
        val viewModel = NotificationsViewModel(repository)
        viewModel.refresh()
        advanceUntilIdle()

        viewModel.acknowledgeEmergencyAlert(emergency)
        advanceUntilIdle()

        val updated = viewModel.state.value.items.single()
        assertNull(updated.readAt)
        assertTrue(!updated.acknowledgedAt.isNullOrBlank())
        assertEquals(emergency.id, repository.lastAcknowledgeId)
        assertEquals(emergency.id, viewModel.state.value.lastAcknowledgedNotificationId)
        assertTrue(viewModel.state.value.busyIds.isEmpty())
    }

    @Test
    fun markingEmergencyAlertReadDoesNotAcknowledgeIt() = runTest {
        val emergency = unreadNotification.copy(eventType = "incident_request_created")
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(emergency)) },
            markRead = { Result.success(true) },
        )
        val viewModel = NotificationsViewModel(repository)
        viewModel.refresh()
        advanceUntilIdle()

        viewModel.markRead(emergency)
        advanceUntilIdle()

        val updated = viewModel.state.value.items.single()
        assertTrue(!updated.readAt.isNullOrBlank())
        assertNull(updated.acknowledgedAt)
    }

    @Test
    fun notificationActionAcknowledgesOnlyWhenTheExplicitActionFlagIsSet() = runTest {
        val emergency = unreadNotification.copy(eventType = "incident_request_created")
        val repository = FakeNotificationRepository(
            lookup = { Result.success(emergency) },
            acknowledge = { requestedId -> Result.success(requestedId == emergency.id) },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(emergency.id, acknowledge = true)
        advanceUntilIdle()

        assertNull(viewModel.state.value.focusedNotification?.readAt)
        assertTrue(!viewModel.state.value.focusedNotification?.acknowledgedAt.isNullOrBlank())
        assertEquals(emergency.id, repository.lastAcknowledgeId)
    }

    @Test
    fun markLoadedAsReadUsesScopedReadActionForOnlyUnreadRows() = runTest {
        val alreadyRead = unreadNotification.copy(id = 3L, readAt = "2026-12-01T10:00:00Z")
        val secondUnread = unreadNotification.copy(id = 99L)
        val markedIds = mutableListOf<Long>()
        val repository = FakeNotificationRepository(
            markRead = { id ->
                markedIds += id
                Result.success(true)
            },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.markLoadedAsRead(listOf(unreadNotification, alreadyRead, secondUnread))
        advanceUntilIdle()

        assertEquals(setOf(unreadNotification.id, secondUnread.id), markedIds.toSet())
        assertEquals(2, markedIds.size)
        assertTrue(viewModel.state.value.busyIds.isEmpty())
        assertNull(viewModel.state.value.actionError)
    }

    @Test
    fun markReadUpdatesFocusedNotificationOutsideInboxPage() = runTest {
        val recent = unreadNotification.copy(id = 900L, title = "Recent notification")
        val older = unreadNotification.copy(id = 42L, title = "Older notification")
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(recent)) },
            lookup = { Result.success(older) },
        )
        val viewModel = NotificationsViewModel(repository)

        viewModel.focusNotification(older.id)
        advanceUntilIdle()

        assertEquals(listOf(recent), viewModel.state.value.items)
        assertNull(viewModel.state.value.focusedNotification?.readAt)

        viewModel.markRead(older)
        advanceUntilIdle()

        assertEquals(older.id, viewModel.state.value.focusedNotification?.id)
        assertTrue(!viewModel.state.value.focusedNotification?.readAt.isNullOrBlank())
        assertEquals(listOf(recent), viewModel.state.value.items)
        assertTrue(viewModel.state.value.busyIds.isEmpty())
    }

    @Test
    fun markReadThrownExceptionUsesGenericErrorAndClearsBusyId() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(unreadNotification)) },
            markRead = { throw IllegalStateException("sensitive backend detail") },
        )
        val viewModel = NotificationsViewModel(repository)
        viewModel.refresh()
        advanceUntilIdle()

        viewModel.markRead(unreadNotification)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.busyIds.isEmpty())
        assertEquals("Could not mark this notification as read.", viewModel.state.value.actionError)
        assertFalse(viewModel.state.value.actionError!!.contains("sensitive backend detail"))
    }

    @Test
    fun markReadResultFailurePreservesRepositoryMessageAndClearsBusyId() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(unreadNotification)) },
            markRead = { Result.failure(IllegalStateException("Read update rejected")) },
        )
        val viewModel = NotificationsViewModel(repository)
        viewModel.refresh()
        advanceUntilIdle()

        viewModel.markRead(unreadNotification)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.busyIds.isEmpty())
        assertEquals("Read update rejected", viewModel.state.value.actionError)
    }

    @Test
    fun markReadCancellationPropagatesWithoutShowingErrorAndClearsBusyId() = runTest {
        val repository = FakeNotificationRepository(
            load = { Result.success(listOf(unreadNotification)) },
            markRead = { throw CancellationException("cancel mark read") },
        )
        val viewModel = NotificationsViewModel(repository)
        viewModel.refresh()
        advanceUntilIdle()

        viewModel.markRead(unreadNotification)
        advanceUntilIdle()

        assertTrue(repository.lastMarkReadJob?.isCancelled == true)
        assertTrue(viewModel.state.value.busyIds.isEmpty())
        assertNull(viewModel.state.value.actionError)
    }

    @Test
    fun duplicateAndOutOfOrderHintsAreReconciledByTheAuthoritativeRead() = runTest {
        var reads = 0
        val repository = FakeNotificationRepository(
            load = {
                reads += 1
                Result.success(listOf(unreadNotification))
            },
        )
        val realtime = FakeNotificationRealtime()
        val viewModel = NotificationsViewModel(repository, realtime)

        viewModel.refresh()
        advanceUntilIdle()
        realtime.emitHint()
        realtime.emitHint()
        realtime.emitHint()
        advanceUntilIdle()

        assertEquals(unreadNotification.id, viewModel.state.value.items.single().id)
        assertEquals(4, reads)
    }

    @Test
    fun authoritativeReadRemovesNotificationAfterMembershipRevocation() = runTest {
        var revoked = false
        val repository = FakeNotificationRepository(
            load = {
                Result.success(if (revoked) emptyList() else listOf(unreadNotification))
            },
        )
        val realtime = FakeNotificationRealtime()
        val viewModel = NotificationsViewModel(repository, realtime)

        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(listOf(unreadNotification), viewModel.state.value.items)

        revoked = true
        realtime.emitHint()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.items.isEmpty())
        assertNull(viewModel.state.value.error)
    }

    private class FakeNotificationRepository(
        private val load: suspend (Int) -> Result<List<UserNotification>> = {
            Result.success(emptyList())
        },
        private val markRead: suspend (Long) -> Result<Boolean> = { Result.success(true) },
        private val lookup: suspend (Long) -> Result<UserNotification?> = { Result.success(null) },
        private val acknowledge: suspend (Long) -> Result<Boolean> = { Result.success(true) },
        private val unacknowledgedPage: suspend (Int, String?, Long?) -> Result<List<UserNotification>> = {
                _, _, _ -> Result.success(emptyList())
            },
    ) : NotificationRepository {
        var lastLoadJob: Job? = null
        var lastMarkReadJob: Job? = null
        var lastLookupJob: Job? = null
        var lastLookupId: Long? = null
        var lastAcknowledgeId: Long? = null
        var lastAcknowledgeJob: Job? = null
        var lastRequestedLimit: Int = 0

        override suspend fun myNotifications(limit: Int): Result<List<UserNotification>> {
            lastRequestedLimit = limit
            lastLoadJob = currentCoroutineContext()[Job]
            return load(limit)
        }

        override suspend fun myNotification(notificationId: Long): Result<UserNotification?> {
            lastLookupId = notificationId
            lastLookupJob = currentCoroutineContext()[Job]
            return lookup(notificationId)
        }

        override suspend fun markNotificationRead(notificationId: Long): Result<Boolean> {
            lastMarkReadJob = currentCoroutineContext()[Job]
            return markRead(notificationId)
        }

        override suspend fun acknowledgeEmergencyNotification(notificationId: Long): Result<Boolean> {
            lastAcknowledgeId = notificationId
            lastAcknowledgeJob = currentCoroutineContext()[Job]
            return acknowledge(notificationId)
        }

        override suspend fun myUnacknowledgedEmergencyAlertsPage(
            limit: Int,
            beforeCreatedAt: String?,
            beforeId: Long?,
        ): Result<List<UserNotification>> = unacknowledgedPage(limit, beforeCreatedAt, beforeId)
    }

    private class FakeNotificationRealtime(
        private val startFailure: Exception? = null,
    ) : NotificationRealtime {
        private val mutableState = MutableStateFlow(RealtimeConnectionState.CONNECTED)
        private val mutableHints = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
        private val mutableLocationHints = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

        override val state: StateFlow<RealtimeConnectionState> = mutableState
        override val notificationHints: SharedFlow<Unit> = mutableHints
        override val responderLocationHints: SharedFlow<Unit> = mutableLocationHints

        override fun start() {
            startFailure?.let { throw it }
        }
        override fun stop() = Unit
        fun emitHint() {
            mutableHints.tryEmit(Unit)
        }
    }

    private companion object {
        val unreadNotification = UserNotification(
            id = 42L,
            incidentId = 7L,
            eventType = "status_changed",
            title = "Incident update",
            body = "An incident status changed.",
            createdAt = "2026-10-28T00:00:00Z",
            readAt = null,
        )
    }
}
