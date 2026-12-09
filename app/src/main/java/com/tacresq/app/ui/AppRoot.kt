package com.tacresq.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.material3.Card
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tacresq.app.AppContainer
import com.tacresq.app.AppConfig
import com.tacresq.app.data.routing.RoutingProvider
import com.tacresq.app.location.LocationProvider
import com.tacresq.app.location.ResponderLocationTrackingController
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.ResponderLocation
import com.tacresq.app.data.model.SessionState
import com.tacresq.app.data.model.User
import com.tacresq.app.notifications.PushTokenCoordinator
import com.tacresq.app.notifications.EmergencyNotificationService
import com.tacresq.app.notifications.PushNotificationTap
import com.tacresq.app.ui.auth.AuthScreen
import com.tacresq.app.ui.common.ScreenHeader
import com.tacresq.app.ui.common.SectionHeading
import com.tacresq.app.ui.common.StatusPill
import com.tacresq.app.ui.dispatcher.DispatcherScreen
import com.tacresq.app.ui.dispatcher.DispatcherViewModel
import com.tacresq.app.ui.requester.RequesterScreen
import com.tacresq.app.ui.requester.RequesterViewModel
import com.tacresq.app.ui.responder.ResponderScreen
import com.tacresq.app.ui.responder.ResponderViewModel
import com.tacresq.app.ui.notifications.NotificationsViewModel
import com.tacresq.app.ui.notifications.NotificationsAndSafetyScreen
import com.tacresq.app.ui.chat.IncidentChatViewModel
import com.tacresq.app.ui.chat.IncidentChatScreen
import com.tacresq.app.ui.profile.ProfileScreen
import com.tacresq.app.data.repo.TacRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


@Composable
private fun ProfileNavigationCard(
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.Icon(
                imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GuidanceCard(title: String, description: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun openAppNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
}

private const val NOTIFICATION_PERMISSION_PREFERENCES = "tacresq_notification_settings"
private const val NOTIFICATION_PERMISSION_PROMPT_SHOWN = "notification_permission_prompt_shown"

@Composable
fun AppRoot(
    container: AppContainer,
    authReturnMessage: String? = null,
    onAuthReturnMessageDismissed: () -> Unit = {},
    authRecoveryTokenHash: String? = null,
    onAuthRecoveryTokenHashConsumed: () -> Unit = {},
    notificationTap: PushNotificationTap? = null,
    onNotificationTapConsumed: () -> Unit = {},
    themeMode: com.tacresq.app.ui.theme.ThemeMode = com.tacresq.app.ui.theme.ThemeMode.SYSTEM,
    onThemeModeChanged: (com.tacresq.app.ui.theme.ThemeMode) -> Unit = {},
) {
    val factory = remember(container) { VmFactory(container) }
    val sessionState by container.repository.sessionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val notificationPermissionPreferences = remember(context) {
        context.getSharedPreferences(NOTIFICATION_PERMISSION_PREFERENCES, Context.MODE_PRIVATE)
    }
    var showNotificationPermissionRationale by rememberSaveable { mutableStateOf(false) }
    var unsupportedAccountInfo by rememberSaveable { mutableStateOf<String?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val loggedInState = sessionState as? SessionState.LoggedIn
        if (granted && loggedInState != null && loggedInState.session.user.role != Role.ADMIN) {
            scope.launch { container.pushTokenCoordinator.sync(container.repository) }
        }
    }

    val requestNotificationPermission: () -> Unit = {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openAppNotificationSettings(context)
        }
    }
    LaunchedEffect(sessionState) {
        val user = (sessionState as? SessionState.LoggedIn)?.session?.user
        if (
            AppConfig.USE_SUPABASE_API &&
            user != null &&
            (user.role == Role.DISPATCHER ||
                ((user.role == Role.RESPONDER || user.role == Role.DRIVER) &&
                    user.dutyStatus != null &&
                    user.dutyStatus != DutyStatus.OFF_DUTY))
        ) {
            runCatching {
                ContextCompat.startForegroundService(context, EmergencyNotificationService.startIntent(context, user.id))
            }
        } else {
            context.stopService(EmergencyNotificationService.stopIntent(context))
        }
    }
    val logout: () -> Unit = {
        container.responderLocationTracking.stop("Location sharing stopped because you signed out.")
        context.stopService(EmergencyNotificationService.stopIntent(context))
        scope.launch {
            container.pushTokenCoordinator.unregister(container.repository)
            container.repository.logout()
            // Remove alerts rendered for the previous account before another account can sign in.
            NotificationManagerCompat.from(context).cancelAll()
        }
    }

    // Reconcile notification permission and token ownership whenever the app returns
    // from Settings; permission can be revoked without changing the auth session.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val loggedInState = sessionState as? SessionState.LoggedIn
        if (loggedInState != null && loggedInState.session.user.role != Role.ADMIN) {
            scope.launch { container.pushTokenCoordinator.sync(container.repository) }
        }
    }

    LaunchedEffect(sessionState) {
        val loggedInState = sessionState as? SessionState.LoggedIn ?: return@LaunchedEffect
        if (loggedInState.session.user.role == Role.ADMIN) {
            unsupportedAccountInfo = "This account type isn't supported in the mobile app. Sign in with an approved account to continue."
            logout()
            return@LaunchedEffect
        }
        unsupportedAccountInfo = null
        container.pushTokenCoordinator.sync(container.repository)
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PushTokenCoordinator.notificationsAllowed(context) &&
            !notificationPermissionPreferences.getBoolean(NOTIFICATION_PERMISSION_PROMPT_SHOWN, false)
        ) {
            notificationPermissionPreferences.edit()
                .putBoolean(NOTIFICATION_PERMISSION_PROMPT_SHOWN, true)
                .apply()
            showNotificationPermissionRationale = true
        }
    }

    LaunchedEffect(sessionState) {
        val loggedInState = sessionState as? SessionState.LoggedIn ?: return@LaunchedEffect
        val role = loggedInState.session.user.role
        if (role != Role.RESPONDER && role != Role.DRIVER) return@LaunchedEffect

        // Presence is independent of GPS consent and runs only for the signed-in
        // responder/driver account. A missed heartbeat expires server-side in 90s.
        // The repository also refreshes before claim reads/actions to avoid first-load races.
        while (true) {
            container.repository.heartbeatResponderPresence()
            delay(30_000L)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (showNotificationPermissionRationale) {
            AlertDialog(
                onDismissRequest = { showNotificationPermissionRationale = false },
                title = { Text("Stay informed about incident updates") },
                text = {
                    Text(
                        "Notifications can alert you to incident assignments and status changes. " +
                            "Your in-app inbox remains available if you skip.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showNotificationPermissionRationale = false
                            if (
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !PushTokenCoordinator.notificationsAllowed(context)
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    ) {
                        Text("Continue")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showNotificationPermissionRationale = false }) {
                        Text("Not now")
                    }
                },
            )
        }
        LaunchedEffect(authRecoveryTokenHash, sessionState) {
        if (!authRecoveryTokenHash.isNullOrBlank() && sessionState is SessionState.LoggedIn) {
            logout()
        }
    }

    when (val state = sessionState) {
            SessionState.Loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        "TACResQ",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    CircularProgressIndicator()
                    Text(
                        "Restoring your session…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SessionState.RestoreFailed -> Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Card {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "Couldn't verify your saved session",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "TACResQ couldn't verify your saved session's security state. Check your connection and try again. Your session stays blocked until verification succeeds.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        androidx.compose.material3.Button(
                            onClick = { scope.launch { container.repository.retrySessionRestore() } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("Retry")
                        }
                        androidx.compose.material3.TextButton(
                            onClick = logout,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Sign out")
                        }
                    }
                }
            }

            SessionState.LoggedOut -> AuthScreen(
                vm = viewModel(factory = factory),
                infoMessage = unsupportedAccountInfo ?: authReturnMessage,
                onInfoMessageDismissed = {
                    unsupportedAccountInfo = null
                    onAuthReturnMessageDismissed()
                },
                recoveryTokenHash = authRecoveryTokenHash,
                onRecoveryTokenHashConsumed = onAuthRecoveryTokenHashConsumed,
            )

            is SessionState.LoggedIn -> {
                val user = state.session.user
                if (user.role == Role.ADMIN) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                "Signing out…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    val notificationsVm: NotificationsViewModel = viewModel(
                        key = "notifications-${user.id}",
                        factory = factory,
                    )
                    val chatVm: IncidentChatViewModel = viewModel(
                        key = "chat-${user.id}",
                        factory = factory,
                    )
                    val consumePushNotificationTap: () -> Unit = {
                        notificationTap?.notificationId
                            ?.toLongOrNull()
                            ?.takeIf { it > 0L }
                            ?.let { notificationId ->
                                notificationsVm.focusNotification(
                                    notificationId,
                                    acknowledge = notificationTap?.acknowledge == true,
                                )
                            }
                        onNotificationTapConsumed()
                    }
                    when (user.role) {
                        Role.ADMIN -> Unit
                        Role.REQUESTER -> {
                            val vm: RequesterViewModel = viewModel(key = "requester-${user.id}", factory = factory)
                            val vmState by vm.state.collectAsStateWithLifecycle()
                            RoleApp(user.role, vmState.incidents, user, container.locationProvider, logout, routingProvider = container.routingProvider, notificationTap = notificationTap, onNotificationTapConsumed = consumePushNotificationTap) { destination, openIncident, selectedIncidentId, openChat, selectedChatIncidentId, closeChat, openNotifications, openMapIncident, consumeIncidentSelection, openRequesterEdit, requestedEditIncidentId, clearRequesterEdit ->
                                if (selectedChatIncidentId != null && destination == AppDestination.CHAT) {
                                    IncidentChatScreen(chatVm, selectedChatIncidentId, user, onBack = { chatVm.closeConversation(); closeChat() }, onLogout = { chatVm.closeConversation(); logout() }, onOpenNotifications = { chatVm.closeConversation(); openNotifications() }, incidentNumberLabel = vmState.incidents.firstOrNull { it.id == selectedChatIncidentId }?.publicNumberLabel ?: "Incident conversation")
                                } else if (destination == AppDestination.PRIMARY) RequesterScreen(vm, user, logout, onOpenChat = openChat, onOpenNotifications = openNotifications, requestedEditIncidentId = requestedEditIncidentId, onRequesterEditOpened = clearRequesterEdit)
                                else RoleSectionScreen(
                                    destination, user, logout, vmState.incidents,
                                    notificationsVm = notificationsVm,
                                    repository = container.repository,
                                    onOpenIncident = { incidentId -> vm.refresh(); openIncident(incidentId) },
                                    onOpenChat = openChat,
                                    onOpenNotifications = openNotifications,
                                    onIncidentSelectionConsumed = consumeIncidentSelection,
                                    onRefreshIncidents = vm::refresh,
                                    selectedIncidentId = selectedIncidentId,
                                    themeMode = themeMode,
                                    onThemeModeChanged = onThemeModeChanged,
                                    onRequestNotificationPermission = requestNotificationPermission,
                                    historyLoading = vmState.loading && vmState.incidents.isEmpty(),
                                    historyStatusMessage = when {
                                        vmState.isShowingCachedIncidentStatuses ->
                                            "Live request history could not be refreshed. Last-confirmed statuses are shown on Home; refresh before relying on this list."
                                        !vmState.hasCurrentIncidentStatus && !vmState.loading ->
                                            "Current request history could not be confirmed. Reconnect and refresh before relying on an empty list."
                                        else -> null
                                    },
                                    requesterActionsEnabled = vmState.hasCurrentIncidentStatus &&
                                        !vmState.refreshInProgress && !vmState.isShowingCachedIncidentStatuses,
                                    requesterSending = vmState.sending,
                                    onCancelRequesterRequest = vm::cancelPendingIncident,
                                    onEditRequesterRequest = openRequesterEdit,
                                    onOpenMapIncident = openMapIncident,
                                )
                            }
                        }
                        Role.RESPONDER, Role.DRIVER -> {
                            val vm: ResponderViewModel = viewModel(key = "unit-${user.id}", factory = factory)
                            val vmState by vm.state.collectAsStateWithLifecycle()
                            // Stop the responder's foreground location service before ending the session.
                            val responderLogout: () -> Unit = {
                                vm.stopTracking("Location sharing stopped because you signed out.")
                                logout()
                            }
                            RoleApp(user.role, vmState.incidents, user, container.locationProvider, responderLogout, routingProvider = container.routingProvider, trackingController = container.responderLocationTracking, notificationTap = notificationTap, onNotificationTapConsumed = consumePushNotificationTap) { destination, openIncident, selectedIncidentId, openChat, selectedChatIncidentId, closeChat, openNotifications, openMapIncident, consumeIncidentSelection, _, _, _ ->
                                if (selectedChatIncidentId != null) {
                                    IncidentChatScreen(chatVm, selectedChatIncidentId, user, onBack = { chatVm.closeConversation(); closeChat() }, onLogout = { chatVm.closeConversation(); responderLogout() }, onOpenNotifications = { chatVm.closeConversation(); openNotifications() }, incidentNumberLabel = vmState.incidents.firstOrNull { it.id == selectedChatIncidentId }?.publicNumberLabel ?: "Incident conversation")
                                } else if (destination == AppDestination.PRIMARY) ResponderScreen(
                                    vm,
                                    user,
                                    responderLogout,
                                    onOpenNotifications = openNotifications,
                                    onOpenMap = openMapIncident,
                                )
                                else RoleSectionScreen(
                                    destination, user, responderLogout, vmState.incidents,
                                    notificationsVm = notificationsVm,
                                    repository = container.repository,
                                    onOpenIncident = { incidentId -> vm.refresh(); openIncident(incidentId) },
                                    onOpenChat = openChat,
                                    onOpenNotifications = openNotifications,
                                    onIncidentSelectionConsumed = consumeIncidentSelection,
                                    onRefreshIncidents = vm::refresh,
                                    selectedIncidentId = selectedIncidentId,
                                    themeMode = themeMode,
                                    onThemeModeChanged = onThemeModeChanged,
                                    onRequestNotificationPermission = requestNotificationPermission,
                                    historyLoading = vmState.loading && vmState.incidents.isEmpty(),
                                    historyStatusMessage = if (vmState.syncError != null)
                                        "The latest response history could not be confirmed. This list may be out of date; refresh before relying on it."
                                    else null,
                                    onOpenMapIncident = openMapIncident,
                                )
                            }
                        }
                        Role.DISPATCHER -> {
                            val vm: DispatcherViewModel = viewModel(key = "dispatcher-${user.id}", factory = factory)
                            val vmState by vm.state.collectAsStateWithLifecycle()
                            RoleApp(
                                role = user.role,
                                incidents = vmState.incidents,
                                user = user,
                                locationProvider = container.locationProvider,
                                logout = logout,
                                routingProvider = container.routingProvider,
                                responderLocations = vmState.responderLocations,
                                onMapRefresh = vm::refresh,
                                notificationTap = notificationTap,
                                onNotificationTapConsumed = consumePushNotificationTap,
                            ) { destination, openIncident, selectedIncidentId, openChat, selectedChatIncidentId, closeChat, openNotifications, openMapIncident, consumeIncidentSelection, _, _, _ ->
                                if (selectedChatIncidentId != null) {
                                    IncidentChatScreen(chatVm, selectedChatIncidentId, user, onBack = { chatVm.closeConversation(); closeChat() }, onLogout = { chatVm.closeConversation(); logout() }, onOpenNotifications = { chatVm.closeConversation(); openNotifications() }, incidentNumberLabel = vmState.incidents.firstOrNull { it.id == selectedChatIncidentId }?.publicNumberLabel ?: "Incident conversation")
                                } else if (destination == AppDestination.PRIMARY) {
                                    DispatcherScreen(vm, user, logout, focusedIncidentId = selectedIncidentId, onOpenChat = openChat, onOpenNotifications = openNotifications, onShowLocation = openMapIncident)
                                } else RoleSectionScreen(
                                    destination, user, logout, vmState.incidents, vmState.units, notificationsVm,
                                    repository = container.repository,
                                    onOpenIncident = { incidentId -> vm.refresh(); openIncident(incidentId) },
                                    onOpenChat = openChat,
                                    onOpenNotifications = openNotifications,
                                    onIncidentSelectionConsumed = consumeIncidentSelection,
                                    onRefreshIncidents = vm::refresh,
                                    selectedIncidentId = selectedIncidentId,
                                    themeMode = themeMode,
                                    onThemeModeChanged = onThemeModeChanged,
                                    onRequestNotificationPermission = requestNotificationPermission,
                                    historyLoading = vmState.loading && vmState.incidents.isEmpty(),
                                    historyStatusMessage = if (vmState.syncError != null)
                                        "The latest dispatch history could not be confirmed. This list may be out of date; refresh before relying on it."
                                    else null,
                                    onOpenMapIncident = openMapIncident,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleApp(
    role: Role,
    incidents: List<Incident>,
    user: User,
    locationProvider: LocationProvider,
    logout: () -> Unit,
    routingProvider: RoutingProvider? = null,
    trackingController: ResponderLocationTrackingController? = null,
    responderLocations: List<ResponderLocation> = emptyList(),
    onMapRefresh: () -> Unit = {},
    notificationTap: PushNotificationTap? = null,
    onNotificationTapConsumed: () -> Unit = {},
    contentFor: @Composable (AppDestination, (Long) -> Unit, Long?, (Long) -> Unit, Long?, () -> Unit, () -> Unit, (Long) -> Unit, () -> Unit, (Long) -> Unit, Long?, () -> Unit) -> Unit,
) {
    if (role == Role.ADMIN) return
    // Every destination transition is recorded as a route snapshot. Child screens
    // retain their own focused item while the shell owns cross-screen Back behavior.
    var routeStack by rememberSaveable(role, user.id) {
        mutableStateOf(listOf(ActivityNavigationEngine.encode(ActivityRoute(AppDestination.PRIMARY))))
    }
    val currentRoute = remember(routeStack) {
        ActivityNavigationEngine.decode(routeStack.lastOrNull())
            ?: ActivityRoute(AppDestination.PRIMARY)
    }
    val destination = currentRoute.destination
    val selectedIncidentId = currentRoute.selectedIncidentId
    val selectedChatIncidentId = currentRoute.selectedChatIncidentId
    val navigate: (ActivityRoute) -> Unit = { route ->
        routeStack = ActivityNavigationEngine.push(routeStack, route)
    }
    var requestedEditIncidentId by rememberSaveable(role, user.id) { mutableStateOf<Long?>(null) }
    val openRequesterEdit: (Long) -> Unit = { incidentId ->
        requestedEditIncidentId = incidentId
        navigate(ActivityRoute(AppDestination.PRIMARY))
    }
    val clearRequesterEdit: () -> Unit = { requestedEditIncidentId = null }
    val selectTab: (AppDestination) -> Unit = { target ->
        if (target == AppDestination.MAP) {
            navigate(ActivityRoute(AppDestination.MAP))
        } else {
            routeStack = ActivityNavigationEngine.selectTopLevel(target)
        }
    }
    val goBack: () -> Unit = {
        ActivityNavigationEngine.back(routeStack)?.let { routeStack = it }
    }
    BackHandler(enabled = ActivityNavigationEngine.canGoBack(routeStack)) {
        goBack()
    }
    val openIncident: (Long) -> Unit = { incidentId ->
        navigate(
            ActivityRoute(
                destination = if (role == Role.DISPATCHER) AppDestination.PRIMARY else AppDestination.SECONDARY,
                selectedIncidentId = incidentId,
            ),
        )
    }
    val openChat: (Long) -> Unit = { incidentId ->
        navigate(ActivityRoute(AppDestination.CHAT, selectedChatIncidentId = incidentId))
    }
    val closeChat: () -> Unit = {
        if (currentRoute.destination == AppDestination.CHAT) goBack()
    }
    val openNotifications: () -> Unit = {
        navigate(ActivityRoute(AppDestination.ALERTS))
    }
    LaunchedEffect(notificationTap) {
        if (notificationTap != null) {
            // Push payloads only open the caller-scoped inbox; protected RPCs still
            // enforce incident visibility after the user opens an item.
            openNotifications()
            onNotificationTapConsumed()
        }
    }
    val openMapIncident: (Long) -> Unit = { incidentId ->
        navigate(ActivityRoute(AppDestination.MAP, selectedIncidentId = incidentId))
    }
    val consumeIncidentSelection: () -> Unit = {
        routeStack = ActivityNavigationEngine.consumeIncidentSelection(routeStack)
    }
    RoleShell(
        role = role,
        selected = destination,
        contentStateKey = "${user.id}-${destination.name}-${selectedChatIncidentId ?: 0L}",
        onDestinationSelected = selectTab,
        content = { contentFor(destination, openIncident, selectedIncidentId, openChat, selectedChatIncidentId, closeChat, openNotifications, openMapIncident, consumeIncidentSelection, openRequesterEdit, requestedEditIncidentId, clearRequesterEdit) },
        mapContent = {
            GpsMapScreen(
                role = role,
                user = user,
                incidents = incidents,
                locationProvider = locationProvider,
                routingProvider = routingProvider,
                trackingController = trackingController,
                initialSelectedIncidentId = selectedIncidentId,
                responderLocations = responderLocations,
                onRefreshResponderLocations = onMapRefresh,
                onBack = goBack,
            )
        },
    )
}

@Composable
internal fun RoleSectionScreen(
    destination: AppDestination,
    user: User,
    logout: () -> Unit,
    incidents: List<Incident>,
    units: List<User> = emptyList(),
    notificationsVm: NotificationsViewModel,
    repository: TacRepository,
    onOpenIncident: (Long) -> Unit = {},
    onRefreshIncidents: () -> Unit = {},
    onOpenChat: (Long) -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onIncidentSelectionConsumed: () -> Unit = {},
    selectedIncidentId: Long? = null,
    themeMode: com.tacresq.app.ui.theme.ThemeMode = com.tacresq.app.ui.theme.ThemeMode.SYSTEM,
    onThemeModeChanged: (com.tacresq.app.ui.theme.ThemeMode) -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    historyLoading: Boolean = false,
    historyStatusMessage: String? = null,
    requesterActionsEnabled: Boolean = false,
    requesterSending: Boolean = false,
    onCancelRequesterRequest: (Long) -> Unit = {},
    onEditRequesterRequest: (Long) -> Unit = {},
    onOpenMapIncident: (Long) -> Unit = {},
) {
    if (user.role == Role.ADMIN) return
    val context = LocalContext.current
    var notificationsEnabled by remember(user.id) {
        mutableStateOf(PushTokenCoordinator.notificationsAllowed(context))
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsEnabled = PushTokenCoordinator.notificationsAllowed(context)
    }
    if (destination == AppDestination.ALERTS) {
        NotificationsAndSafetyScreen(notificationsVm, user, logout, onOpenIncident, onOpenChat, incidents = incidents)
        return
    }
    val role = user.role
    val isHistory = destination == AppDestination.SECONDARY && role != Role.DISPATCHER && role != Role.ADMIN
    val title = when (destination) {
        AppDestination.SECONDARY -> when (role) {
            Role.REQUESTER -> "My requests"
            Role.RESPONDER, Role.DRIVER -> "Response history"
            Role.DISPATCHER -> "Field units"
            Role.ADMIN -> "TACResQ"
        }
        AppDestination.CHAT -> "Messages"
        AppDestination.ALERTS -> "Notifications"
        AppDestination.PROFILE -> "Profile"
        AppDestination.PRIMARY, AppDestination.MAP -> "TACResQ"
    }
    val activeCount = incidents.count { it.status.isActive }
    val completedCount = incidents.count { !it.status.isActive }
    val sectionScrollState = rememberScrollState()
    val sectionScrollModifier = if (destination == AppDestination.CHAT || destination == AppDestination.PROFILE) {
        // A LazyColumn must not be measured inside a vertically scrolling parent.
        // Keep the conversation list as the single scroll container when requests exist.
        Modifier
    } else {
        Modifier.verticalScroll(sectionScrollState)
    }

    if (isHistory) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScreenHeader(title = "", subtitle = "", onOpenNotifications = onOpenNotifications)
            IncidentHistoryAdaptiveScaffold(
                modifier = Modifier.weight(1f),
                incidents = incidents,
                selectedIncidentId = selectedIncidentId,
                role = role,
                activeCount = activeCount,
                completedCount = completedCount,
                onRefresh = onRefreshIncidents,
                onOpenChat = onOpenChat,
                onIncidentSelectionConsumed = onIncidentSelectionConsumed,
                historyLoading = historyLoading,
                historyStatusMessage = historyStatusMessage,
                requesterActionsEnabled = requesterActionsEnabled,
                requesterSending = requesterSending,
                onCancelRequesterRequest = onCancelRequesterRequest,
                onEditRequesterRequest = onEditRequesterRequest,
                onOpenMapIncident = onOpenMapIncident,
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(sectionScrollModifier)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(title = title, subtitle = "", onOpenNotifications = onOpenNotifications)

        when {
            destination == AppDestination.SECONDARY && role == Role.DISPATCHER -> {
                var unitFilter by rememberSaveable(user.id) { mutableStateOf("all") }
                var showUnitFilter by remember { mutableStateOf(false) }
                val visibleUnits = remember(units, unitFilter) {
                    val filtered = when (unitFilter) {
                        "online" -> units.filter { it.isOnline == true }
                        "offline" -> units.filter { it.isOnline != true }
                        else -> units
                    }
                    filtered.sortedWith(
                        compareByDescending<User> { it.isOnline == true }
                            .thenBy { it.name.lowercase() },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Responder and driver presence", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            when (unitFilter) {
                                "online" -> "${visibleUnits.size} online"
                                "offline" -> "${visibleUnits.size} offline"
                                else -> "${visibleUnits.count { it.isOnline == true }} online · online first"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val filterIconColor = MaterialTheme.colorScheme.onSurface
                    Box {
                        androidx.compose.material3.IconButton(
                            onClick = { showUnitFilter = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
                                val w = size.width
                                val h = size.height
                                val stroke = Stroke(width = 1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                val path = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(w * 0.12f, h * 0.2f)
                                    lineTo(w * 0.88f, h * 0.2f)
                                    lineTo(w * 0.58f, h * 0.53f)
                                    lineTo(w * 0.58f, h * 0.82f)
                                    lineTo(w * 0.42f, h * 0.72f)
                                    lineTo(w * 0.42f, h * 0.53f)
                                    close()
                                }
                                drawPath(path, color = filterIconColor, style = stroke)
                            }
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = showUnitFilter,
                            onDismissRequest = { showUnitFilter = false },
                        ) {
                            listOf("all" to "All units · online first", "online" to "Online only", "offline" to "Offline only").forEach { (value, label) ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        unitFilter = value
                                        showUnitFilter = false
                                    },
                                )
                            }
                        }
                    }
                }
                if (units.isEmpty()) {
                    EmptySectionCard("No field units returned", "Check the connection and refresh the queue before making staffing decisions.")
                } else if (visibleUnits.isEmpty()) {
                    EmptySectionCard(
                        if (unitFilter == "online") "No units online" else "No offline units",
                        if (unitFilter == "online") "No responder or driver currently has a fresh authenticated session." else "All returned field units currently have fresh authenticated sessions.",
                    )
                } else {
                    visibleUnits.forEach { unit ->
                        val unitPresenceColor = if (unit.isOnline == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        val unitDotColor = if (unit.isOnline == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                            elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(unit.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(unit.role.label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    androidx.compose.foundation.Canvas(Modifier.size(8.dp)) {
                                        drawCircle(
                                            color = unitDotColor,
                                        )
                                    }
                                    Text(
                                        if (unit.isOnline == true) "Online" else "Offline",
                                        color = unitPresenceColor,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            destination == AppDestination.CHAT -> {
                val conversations = incidents.filter { it.status.isActive }
                if (conversations.isEmpty()) {
                    EmptySectionCard(
                        "No active conversations",
                        "When an incident is active, its conversation will appear here.",
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(conversations, key = { it.id }) { incident ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenChat(incident.id) },
                                shape = MaterialTheme.shapes.large,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                                elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        incident.publicNumberLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    )
                                    Text(
                                        "${incident.type.label} · ${incident.status.label}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        "Open conversation",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            destination == AppDestination.ALERTS -> Unit

            destination == AppDestination.PROFILE -> {
                ProfileScreen(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    user = user,
                    repository = repository,
                    themeMode = themeMode,
                    onThemeModeChanged = onThemeModeChanged,
                    notificationsEnabled = notificationsEnabled,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onOpenNotificationSettings = { openAppNotificationSettings(context) },
                    onSignOut = logout,
                )
            }
        }
    }
}

/**
 * Keeps the incident collection and selected incident together on large windows,
 * while preserving a navigable single-pane flow on phones and narrow split-screen windows.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun IncidentHistoryAdaptiveScaffold(
    modifier: Modifier = Modifier,
    incidents: List<Incident>,
    selectedIncidentId: Long?,
    role: Role,
    activeCount: Int,
    completedCount: Int,
    onRefresh: () -> Unit,
    onOpenChat: (Long) -> Unit,
    onIncidentSelectionConsumed: () -> Unit = {},
    historyLoading: Boolean = false,
    historyStatusMessage: String? = null,
    requesterActionsEnabled: Boolean = false,
    requesterSending: Boolean = false,
    onCancelRequesterRequest: (Long) -> Unit = {},
    onEditRequesterRequest: (Long) -> Unit = {},
    onOpenMapIncident: (Long) -> Unit = {},
) {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val windowSizeClass = adaptiveInfo.windowSizeClass
    val compactHeight = windowSizeClass.minHeightDp < 480
    val expandedWindow = windowSizeClass.minWidthDp >= 840 && !compactHeight
    val baseDirective = calculatePaneScaffoldDirective(adaptiveInfo)
    // A short landscape/split-screen window cannot comfortably host two vertically
    // constrained panes, even when its width would otherwise qualify as expanded.
    val paneDirective = if (compactHeight) {
        baseDirective.copy(maxHorizontalPartitions = 1)
    } else {
        baseDirective
    }
    val navigator = rememberListDetailPaneScaffoldNavigator<Long>(
        scaffoldDirective = paneDirective,
    )
    val horizontalGutter = when {
        windowSizeClass.minWidthDp >= 1600 -> 32.dp
        windowSizeClass.minWidthDp >= 1200 -> 28.dp
        windowSizeClass.minWidthDp >= 840 -> 22.dp
        windowSizeClass.minWidthDp >= 600 -> 18.dp
        else -> 14.dp
    }
    val verticalGutter = if (compactHeight) 8.dp else 12.dp
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val detailId = navigator.currentDestination?.contentKey
    val detailIncident = detailId?.let { id -> incidents.firstOrNull { it.id == id } }
    var cancelTargetId by rememberSaveable { mutableStateOf<Long?>(null) }
    val sortedIncidents = remember(incidents) {
        incidents.sortedWith(
            compareByDescending<Incident> { it.createdAt.orEmpty() }
                .thenByDescending { it.id },
        )
    }
    var historyQuery by rememberSaveable(role) { mutableStateOf("") }
    var historyFilter by rememberSaveable(role) { mutableStateOf("all") }
    val filteredIncidents = remember(sortedIncidents, historyQuery, historyFilter) {
        val query = historyQuery.trim().lowercase()
        sortedIncidents.filter { incident ->
            val matchesStatus = when (historyFilter) {
                "active" -> incident.status.isActive
                "completed" -> !incident.status.isActive
                else -> true
            }
            val searchable = listOf(
                incident.type.label,
                incident.publicNumberLabel,
                incident.incidentReference.orEmpty(),
                incident.description.orEmpty(),
                incident.locationNotes.orEmpty(),
                com.tacresq.app.ui.common.incidentLocationText(incident),
            ).joinToString(" ").lowercase()
            matchesStatus && (query.isBlank() || searchable.contains(query))
        }
    }

    LaunchedEffect(selectedIncidentId) {
        val incidentId = selectedIncidentId ?: return@LaunchedEffect
        navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, incidentId)
        onIncidentSelectionConsumed()
    }

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        modifier = modifier,
        defaultBackBehavior = BackNavigationBehavior.PopUntilContentChange,
        listPane = {
            AnimatedPane {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.TopCenter,
                ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxSize()
                        .padding(horizontal = horizontalGutter, vertical = verticalGutter),
                    verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp),
                ) {
                    item {
                        AdaptivePaneHeader(
                                        eyebrow = if (role == Role.REQUESTER) "REQUEST HISTORY" else "INCIDENT HISTORY",
                            title = if (role == Role.REQUESTER) "Your requests" else "Your responses",
                            supportingText = when {
                                historyStatusMessage != null -> "Last loaded snapshot · current status unconfirmed"
                                historyLoading -> "Checking latest incident history…"
                                else -> "$activeCount active · $completedCount completed"
                            },
                            count = sortedIncidents.size,
                            countLabel = if (role == Role.REQUESTER) "request" else "incident",
                        )
                    }
                    if (role == Role.REQUESTER) {
                        item {
                            OutlinedTextField(
                                value = historyQuery,
                                onValueChange = { historyQuery = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Search requests") },
                                placeholder = { Text("Type, reference, or location") },
                                textStyle = MaterialTheme.typography.bodyMedium,
                                trailingIcon = {
                                    if (historyQuery.isNotBlank()) {
                                        androidx.compose.material3.IconButton(
                                            onClick = { historyQuery = "" },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            androidx.compose.material3.Icon(
                                                imageVector = androidx.compose.material.icons.Icons.Default.Close,
                                                contentDescription = "Clear request search",
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    "all" to "All (${sortedIncidents.size})",
                                    "active" to "Active ($activeCount)",
                                    "completed" to "Completed ($completedCount)",
                                ).forEach { (value, label) ->
                                    FilterChip(
                                        selected = historyFilter == value,
                                        onClick = { historyFilter = value },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                        if (historyQuery.isNotBlank() || historyFilter != "all") {
                            item {
                                Text(
                                    "Showing ${filteredIncidents.size} of ${sortedIncidents.size} requests",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (historyStatusMessage != null) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                EmptySectionCard(
                                    if (sortedIncidents.isEmpty()) "History unavailable" else "Last loaded history",
                                    historyStatusMessage,
                                )
                                androidx.compose.material3.OutlinedButton(
                                    onClick = onRefresh,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) { Text("Refresh history") }
                            }
                        }
                    } else if (historyLoading && sortedIncidents.isEmpty()) {
                        item {
                            EmptySectionCard(
                                "Loading incident history",
                                "Checking the latest role-scoped incident records.",
                            )
                        }
                    } else if (sortedIncidents.isEmpty()) {
                        item {
                            EmptySectionCard(
                                "Nothing here yet",
                                if (role == Role.REQUESTER)
                                    "When you submit an emergency request, its status and location details will appear here."
                                else
                                    "Assignments and completed responses will appear here when they are returned by dispatch.",
                            )
                        }
                    } else if (filteredIncidents.isEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                EmptySectionCard(
                                    "No matching requests",
                                    "No requests match the current search and status filter.",
                                )
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        historyQuery = ""
                                        historyFilter = "all"
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Text("Clear search and filters")
                                }
                            }
                        }
                    } else {
                        items(filteredIncidents, key = { it.id }) { incident ->
                            com.tacresq.app.ui.common.IncidentHistoryListItem(
                                incident = incident,
                                selected = detailId == incident.id,
                                requesterSequence = if (role == Role.REQUESTER) {
                                    com.tacresq.app.ui.requester.requesterSequenceNumber(incident.id, incidents)
                                } else null,
                                onClick = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    scope.launch {
                                        navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, incident.id)
                                    }
                                },
                            )
                        }
                    }
                }
                }
            }
        },
        detailPane = {
            AnimatedPane {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.TopCenter,
                ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = horizontalGutter, vertical = verticalGutter),
                    verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp),
                ) {
                    if (!expandedWindow) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to incident list")
                        }
                    }
                    when {
                        detailId == null -> EmptySectionCard(
                            "Select an incident",
                            "Choose an incident from the list to review its current status and details.",
                        )
                        detailIncident != null -> {
                            if (
                                role == Role.REQUESTER &&
                                filteredIncidents.none { it.id == detailIncident.id } &&
                                (historyQuery.isNotBlank() || historyFilter != "all")
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            "Hidden by current filters",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "This request is still selected, but it does not match the current search or status filter.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        androidx.compose.material3.TextButton(
                                            onClick = {
                                                historyQuery = ""
                                                historyFilter = "all"
                                            },
                                            contentPadding = PaddingValues(0.dp),
                                        ) {
                                            Text("Show request in list")
                                        }
                                    }
                                }
                            }
                            AdaptivePaneHeader(
                                                eyebrow = if (role == Role.REQUESTER) "YOUR REQUEST" else "SELECTED INCIDENT",
                                title = if (role == Role.REQUESTER) "Request details" else detailIncident.publicNumberLabel,
                                supportingText = if (role == Role.REQUESTER)
                                    "Review the latest status, location, and emergency details"
                                else
                                    "Review the latest incident information and available actions",
                            )
                            com.tacresq.app.ui.common.IncidentHistoryDetail(
                                incident = detailIncident,
                                onOpenConversation = { onOpenChat(detailIncident.id) },
                                requesterSequence = if (role == Role.REQUESTER) {
                                    com.tacresq.app.ui.requester.requesterSequenceNumber(detailIncident.id, incidents)
                                } else null,
                                onEditRequest = if (
                                    role == Role.REQUESTER &&
                                    detailIncident.status == com.tacresq.app.data.model.IncidentStatus.PENDING
                                ) {
                                    { onEditRequesterRequest(detailIncident.id) }
                                } else null,
                                editEnabled = requesterActionsEnabled && !requesterSending,
                                statusWarning = historyStatusMessage,
                                onRefreshStatus = onRefresh,
                                onOpenMap = if (
                                    role == Role.REQUESTER &&
                                    detailIncident.latitude?.isFinite() == true &&
                                    detailIncident.longitude?.isFinite() == true &&
                                    detailIncident.latitude?.let { it in -90.0..90.0 } == true &&
                                    detailIncident.longitude?.let { it in -180.0..180.0 } == true
                                ) {
                                    { onOpenMapIncident(detailIncident.id) }
                                } else null,
                                onCancelRequest = if (
                                    role == Role.REQUESTER &&
                                    detailIncident.status == com.tacresq.app.data.model.IncidentStatus.PENDING
                                ) {
                                    { cancelTargetId = detailIncident.id }
                                } else null,
                                cancelEnabled = requesterActionsEnabled && !requesterSending,
                            )
                        }
                        else -> {
                            if (role == Role.REQUESTER) {
                                EmptySectionCard(
                                    "Request no longer available",
                                    "This request is no longer present in your latest request list. Refresh to check whether its status changed or return to your requests.",
                                )
                                androidx.compose.material3.OutlinedButton(
                                    onClick = onRefresh,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Text("Refresh requests")
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                                    androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                                    Text("Return to requests")
                                }
                            } else {
                                EmptySectionCard(
                                    "Incident not in the current list",
                                    "Refresh your role-scoped list before acting on this alert. If the incident still does not appear, it may no longer be available to this account.",
                                )
                                androidx.compose.material3.OutlinedButton(onClick = onRefresh) {
                                    Text("Refresh list")
                                }
                            }
                        }
                    }
                }
                }
            }
        },
    )
    val cancelTarget = cancelTargetId?.let { id -> incidents.firstOrNull { it.id == id } }
    if (cancelTarget != null) {
        AlertDialog(
            onDismissRequest = { if (!requesterSending) cancelTargetId = null },
            title = { Text("Cancel this request?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You can cancel only while the request is still pending and before dispatch assignment. " +
                            "TACResQ will recheck the request status when you confirm.",
                    )
                    if (cancelTarget.status != com.tacresq.app.data.model.IncidentStatus.PENDING) {
                        Text(
                            "This request is no longer pending. Cancellation is unavailable.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if (!requesterActionsEnabled) {
                        Text(
                            "Confirmation is paused until the latest live request status is confirmed.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        onCancelRequesterRequest(cancelTarget.id)
                        cancelTargetId = null
                    },
                    enabled = requesterActionsEnabled && !requesterSending &&
                        cancelTarget.status == com.tacresq.app.data.model.IncidentStatus.PENDING,
                ) {
                    Text(if (requesterSending) "Cancelling…" else "Cancel request")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { cancelTargetId = null },
                    enabled = !requesterSending,
                ) { Text("Keep request") }
            },
        )
    }
}

@Composable
private fun AdaptivePaneHeader(
    eyebrow: String,
    title: String,
    supportingText: String,
    count: Int? = null,
    countLabel: String = "incident",
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                eyebrow,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (count != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Text(
                        "$count ${if (count == 1) countLabel else "${countLabel}s"}",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            supportingText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptySectionCard(title: String, body: String) {
    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)), elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProfileDetail(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
