package com.tacresq.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityNavigationEngineTest {
    private val home = ActivityNavigationEngine.encode(ActivityRoute(AppDestination.PRIMARY))

    @Test
    fun nestedRoutesReturnToExactPreviousDestinationAndContext() {
        val reviewOrigin = ActivityRoute(AppDestination.PRIMARY, selectedIncidentId = 41L)
        val chat = ActivityRoute(AppDestination.CHAT, selectedChatIncidentId = 41L)
        val stack = ActivityNavigationEngine.push(
            ActivityNavigationEngine.push(listOf(home), reviewOrigin),
            chat,
        )

        val afterChatBack = ActivityNavigationEngine.back(stack).orEmpty()
        assertEquals(reviewOrigin, ActivityNavigationEngine.decode(afterChatBack.last()))
        val afterReviewBack = ActivityNavigationEngine.back(afterChatBack).orEmpty()
        assertEquals(AppDestination.PRIMARY, ActivityNavigationEngine.decode(afterReviewBack.last())?.destination)
    }

    @Test
    fun mapReturnRestoresTheReviewOriginAndIncidentContext() {
        val review = ActivityRoute(AppDestination.SECONDARY, selectedIncidentId = 72L)
        val stack = ActivityNavigationEngine.push(
            listOf(home),
            review,
        )
        val withMap = ActivityNavigationEngine.push(
            stack,
            ActivityRoute(AppDestination.MAP, selectedIncidentId = 72L),
        )

        val restored = ActivityNavigationEngine.back(withMap).orEmpty()
        assertEquals(review, ActivityNavigationEngine.decode(restored.last()))
    }

    @Test
    fun topLevelTabSelectionDoesNotBuildAnUnboundedBackStack() {
        val selected = ActivityNavigationEngine.selectTopLevel(AppDestination.PROFILE)
        assertEquals(1, selected.size)
        assertEquals(AppDestination.PROFILE, ActivityNavigationEngine.decode(selected.single())?.destination)
        assertEquals(AppDestination.PRIMARY, ActivityNavigationEngine.decode(ActivityNavigationEngine.back(selected)?.single())?.destination)
    }

    @Test
    fun primaryDestinationAllowsAndroidToFinishTheActivity() {
        assertFalse(ActivityNavigationEngine.canGoBack(listOf(home)))
        assertNull(ActivityNavigationEngine.back(listOf(home)))
        assertTrue(ActivityNavigationEngine.canGoBack(ActivityNavigationEngine.selectTopLevel(AppDestination.CHAT)))
    }

    @Test
    fun notificationToIncidentToMapBackUnwindsInTheExpectedOrder() {
        val notifications = ActivityRoute(AppDestination.ALERTS)
        val incident = ActivityRoute(AppDestination.SECONDARY, selectedIncidentId = 84L)
        val map = ActivityRoute(AppDestination.MAP, selectedIncidentId = 84L)
        val stack = listOf(home)
            .let { ActivityNavigationEngine.push(it, notifications) }
            .let { ActivityNavigationEngine.push(it, incident) }
            .let { ActivityNavigationEngine.push(it, map) }

        val afterMap = ActivityNavigationEngine.back(stack).orEmpty()
        assertEquals(incident, ActivityNavigationEngine.decode(afterMap.last()))
        val afterIncident = ActivityNavigationEngine.back(afterMap).orEmpty()
        assertEquals(notifications, ActivityNavigationEngine.decode(afterIncident.last()))
        val afterNotifications = ActivityNavigationEngine.back(afterIncident).orEmpty()
        assertEquals(AppDestination.PRIMARY, ActivityNavigationEngine.decode(afterNotifications.last())?.destination)
    }

    @Test
    fun consumingDeepLinkIncidentIdKeepsTheHistoryRouteAndPreviousDestination() {
        val history = ActivityRoute(AppDestination.SECONDARY, selectedIncidentId = 73L)
        val stack = ActivityNavigationEngine.push(listOf(home), history)

        val consumed = ActivityNavigationEngine.consumeIncidentSelection(stack)

        assertEquals(2, consumed.size)
        assertEquals(AppDestination.SECONDARY, ActivityNavigationEngine.decode(consumed.last())?.destination)
        assertNull(ActivityNavigationEngine.decode(consumed.last())?.selectedIncidentId)
        assertEquals(history, ActivityNavigationEngine.decode(stack.last()))
        assertEquals(AppDestination.PRIMARY, ActivityNavigationEngine.decode(ActivityNavigationEngine.back(consumed)?.last())?.destination)
    }

    @Test
    fun repeatedNavigationToTheSameRouteIsSingleTop() {
        val route = ActivityRoute(AppDestination.CHAT, selectedChatIncidentId = 9L)
        val once = ActivityNavigationEngine.push(listOf(home), route)
        assertEquals(once, ActivityNavigationEngine.push(once, route))
    }

    @Test
    fun malformedSavedRoutesFailClosedToTheCallerFallback() {
        assertNull(ActivityNavigationEngine.decode("not-a-route"))
        assertNull(ActivityNavigationEngine.decode("UNKNOWN||"))
        assertNull(ActivityNavigationEngine.decode("PRIMARY|not-a-number|"))
        assertNull(ActivityNavigationEngine.decode("CHAT||0"))
    }
}
