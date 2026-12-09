package com.tacresq.app

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.User
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import com.tacresq.app.data.model.UserNotification
import com.tacresq.app.data.local.SessionStore
import com.tacresq.app.data.remote.FakeTacApi
import com.tacresq.app.data.repo.TacRepository
import com.tacresq.app.data.repo.TokenHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import com.tacresq.app.data.repo.NotificationRepository
import com.tacresq.app.ui.RoleSectionScreen
import com.tacresq.app.ui.notifications.NotificationsViewModel
import com.tacresq.app.ui.AppDestination
import com.tacresq.app.ui.RoleShell
import com.tacresq.app.ui.common.ScreenHeader
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Navigation regression tests for the five-destination role shell.
 * The map body is represented by a marker text, so this test does not need GPS,
 * network tiles, or a live incident backend.
 */
@RunWith(AndroidJUnit4::class)
class NavigationInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun centeredGpsMapDestinationOpensMapAndReturnsToHome() {
        composeRule.setContent {
            var selected by remember { mutableStateOf(AppDestination.PRIMARY) }
            MaterialTheme {
                RoleShell(
                    role = Role.REQUESTER,
                    selected = selected,
                    onDestinationSelected = { selected = it },
                    content = { Text("Home destination content") },
                    mapContent = {
                        ColumnForMapBack(onBack = { selected = AppDestination.PRIMARY })
                    },
                )
            }
        }

        composeRule.onNodeWithText("Home destination content").assertIsDisplayed()
        composeRule.onNodeWithText("Home").assertIsSelected()
        composeRule.onNodeWithText("GPS Map").performClick()
        composeRule.onNodeWithText("GPS Map destination content").assertIsDisplayed()
        composeRule.onNodeWithText("Back to app").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("GPS Map").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Home").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Home destination content").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithText("Back to app").performClick()
        composeRule.onNodeWithText("Home").assertIsSelected()
        composeRule.onNodeWithText("Home destination content").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("GPS Map destination content").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun reviewStateSurvivesMapReturn() {
        composeRule.setContent {
            var selected by remember { mutableStateOf(AppDestination.PRIMARY) }
            MaterialTheme {
                RoleShell(
                    role = Role.DISPATCHER,
                    selected = selected,
                    onDestinationSelected = { selected = it },
                    content = {
                        var reviewId by rememberSaveable { mutableStateOf(731L) }
                        Column {
                            Text("Review incident #$reviewId")
                            Button(onClick = { selected = AppDestination.MAP }) {
                                Text("Show location")
                            }
                            Button(onClick = { reviewId = 999L }) {
                                Text("Change review")
                            }
                        }
                    },
                    mapContent = {
                        ColumnForMapBack(onBack = { selected = AppDestination.PRIMARY })
                    },
                )
            }
        }

        composeRule.onNodeWithText("Review incident #731").assertIsDisplayed()
        composeRule.onNodeWithText("Show location").performClick()
        composeRule.onNodeWithText("GPS Map destination content").assertIsDisplayed()
        composeRule.onNodeWithText("Back to app").performClick()
        composeRule.onNodeWithText("Review incident #731").assertIsDisplayed()
    }

    @Test
    fun requesterNavigationDestinationsMeetMinimumTouchTargetSize() {
        composeRule.setContent {
            MaterialTheme {
                RoleShell(
                    role = Role.REQUESTER,
                    selected = AppDestination.PRIMARY,
                    onDestinationSelected = {},
                    content = { Text("Home destination content") },
                    mapContent = { Text("GPS Map destination content") },
                )
            }
        }

        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        listOf("Home", "Requests", "GPS Map", "Messages", "Profile").forEach { label ->
            val item = composeRule.onNode(hasText(label) and hasClickAction())
                .fetchSemanticsNode()
            val widthDp = item.boundsInRoot.width / density
            val heightDp = item.boundsInRoot.height / density
            assertTrue(
                "$label navigation target is too narrow: ${widthDp}dp",
                widthDp >= 48f,
            )
            assertTrue(
                "$label navigation target is too short: ${heightDp}dp",
                heightDp >= 48f,
            )
        }
    }

    @Test
    fun screenHeaderNotificationActionIsAccessibleAndInvokesNavigation() {
        var opened = false
        composeRule.setContent {
            MaterialTheme {
                ScreenHeader(
                    title = "Home",
                    onOpenNotifications = { opened = true },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Open notifications").assertIsDisplayed().performClick()
        assertTrue("Notification action should open the notification destination", opened)
    }

    @Test
    fun requesterMessagesWithAnActiveRequestDoesNotCrashAndOpensConversation() {
        val user = User(
            id = 10L,
            name = "Test requester",
            email = "requester@example.test",
            role = Role.REQUESTER,
        )
        val incident = Incident(
            id = 2468L,
            type = IncidentType.MEDICAL,
            status = IncidentStatus.PENDING,
        )
        var openedIncidentId: Long? = null
        val repository = TacRepository(
            api = FakeTacApi(tokenProvider = { null }),
            store = SessionStore(InstrumentationRegistry.getInstrumentation().targetContext, persistSessions = false),
            tokenHolder = TokenHolder(),
            appScope = CoroutineScope(SupervisorJob()),
        )
        val notifications = NotificationsViewModel(object : NotificationRepository {
            override suspend fun myNotifications(limit: Int): Result<List<UserNotification>> =
                Result.success(emptyList())

            override suspend fun myNotification(notificationId: Long): Result<UserNotification?> =
                Result.success(null)

            override suspend fun markNotificationRead(notificationId: Long): Result<Boolean> =
                Result.success(true)

            override suspend fun acknowledgeEmergencyNotification(notificationId: Long): Result<Boolean> =
                Result.success(true)

            override suspend fun myUnacknowledgedEmergencyAlertsPage(
                limit: Int,
                beforeCreatedAt: String?,
                beforeId: Long?,
            ): Result<List<UserNotification>> = Result.success(emptyList())
        })

        composeRule.setContent {
            MaterialTheme {
                RoleSectionScreen(
                    destination = AppDestination.CHAT,
                    user = user,
                    logout = {},
                    incidents = listOf(incident),
                    notificationsVm = notifications,
                    repository = repository,
                    onOpenChat = { openedIncidentId = it },
                )
            }
        }

        // This is the exact state reached after a requester submits an SOS.
        // A LazyColumn nested inside RoleSectionScreen's verticalScroll used to
        // throw an infinite-height measurement exception as soon as this list appeared.
        composeRule.onNodeWithText("Messages").assertIsDisplayed()
        composeRule.onNodeWithText("Incident #2468").assertIsDisplayed()
        composeRule.onNodeWithText("Open conversation").performClick()
        assertEquals(2468L, openedIncidentId)
    }

    @Test
    fun responderDriverAndDispatcherNavigationJourneysRemainRoleScoped() {
        val roleCases = listOf(
            Role.RESPONDER to listOf("Call", "History", "GPS Map", "Messages", "Profile"),
            Role.DRIVER to listOf("Call", "History", "GPS Map", "Messages", "Profile"),
            Role.DISPATCHER to listOf("Queue", "Units", "GPS Map", "Messages", "Profile"),
        )

        roleCases.forEach { (role, expectedLabels) ->
            composeRule.setContent {
                var selected by remember { mutableStateOf(AppDestination.PRIMARY) }
                MaterialTheme {
                    RoleShell(
                        role = role,
                        selected = selected,
                        onDestinationSelected = { selected = it },
                        content = { Text("${role.name} home destination content") },
                        mapContent = {
                            ColumnForMapBack(onBack = { selected = AppDestination.PRIMARY })
                        },
                    )
                }
            }

            expectedLabels.forEach { label ->
                composeRule.onNodeWithText(label).assertIsDisplayed()
            }

            // Verify the full-window map entry and its return path for every
            // operational role, not only the requester shell.
            composeRule.onNodeWithText("GPS Map").performClick()
            composeRule.onNodeWithText("GPS Map destination content").assertIsDisplayed()
            composeRule.onNodeWithText("Back to app").performClick()
            composeRule.onNodeWithText("${role.name} home destination content").assertIsDisplayed()
            composeRule.onNodeWithText(expectedLabels.first()).assertIsDisplayed()
        }
    }

    @Test
    fun allFiveTopLevelDestinationsRemainVisible() {
        composeRule.setContent {
            MaterialTheme {
                RoleShell(
                    role = Role.REQUESTER,
                    selected = AppDestination.PRIMARY,
                    onDestinationSelected = {},
                    content = { Text("Home destination content") },
                    mapContent = { Text("GPS Map destination content") },
                )
            }
        }

        // The current requester shell calls this destination "Messages"; "Safety" was
        // an obsolete label and made the emulator suite fail despite a valid navigation item.
        listOf("Home", "Requests", "GPS Map", "Messages", "Profile").forEach { label ->
            composeRule.onNodeWithText(label).assertIsDisplayed()
        }
    }
}

@androidx.compose.runtime.Composable
private fun ColumnForMapBack(onBack: () -> Unit) {
    Column {
        Text("GPS Map destination content")
        Button(onClick = onBack) { Text("Back to app") }
    }
}
