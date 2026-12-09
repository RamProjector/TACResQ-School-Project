from pathlib import Path

root = Path(__file__).resolve().parents[1]
gradle = (root / "app/build.gradle.kts").read_text()
source = (root / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text()
navigation = (root / "app/src/main/java/com/tacresq/app/ui/RoleShell.kt").read_text()
profile = (root / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text()

for artifact in (
    "androidx.compose.material3.adaptive:adaptive:1.3.0",
    "androidx.compose.material3.adaptive:adaptive-layout:1.3.0",
    "androidx.compose.material3.adaptive:adaptive-navigation:1.3.0",
):
    assert artifact in gradle, f"Missing Material 3 adaptive dependency: {artifact}"

assert "IncidentHistoryAdaptiveScaffold(" in source
assert "rememberListDetailPaneScaffoldNavigator<String>" in profile
assert "NavigableListDetailPaneScaffold(" in profile
assert "BackNavigationBehavior.PopUntilContentChange" in profile
assert "navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, page.key)" in profile
assert "navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)" in profile
assert "AnimatedPane" in profile
assert "NavigationDrawerItem(" in profile
assert "minWidthDp >= 840" in profile
assert "ProfilePage(\"Account\"" in profile
assert "ProfilePage(\"Security\"" in profile
assert "ProfilePage(\"App settings\"" in profile
assert "ProfilePage(\"Privacy & account\"" in profile
assert "ProfilePage(\"Safety & guidance\"" in profile

assert "rememberListDetailPaneScaffoldNavigator<Long>(" in source
assert "NavigableListDetailPaneScaffold(" in source
assert "ListDetailPaneScaffoldRole.Detail" in source
assert "AnimatedPane" in source
assert "BackNavigationBehavior.PopUntilContentChange" in source
assert "LaunchedEffect(selectedIncidentId)" in source
assert "val incidentId = selectedIncidentId ?: return@LaunchedEffect" in source
assert "navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, incidentId)" in source
assert "onIncidentSelectionConsumed()" in source
assert "navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)" in source
assert "modifier = Modifier.weight(1f)" in source
assert "detailId == incident.id" in source
components = (root / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text()
assert "BorderStroke(" in components
assert "width = if (selected) 1.5.dp else 1.dp" in components
assert "border = BorderStroke(" in components
assert "MaterialTheme.colorScheme.outlineVariant" in components
assert "containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer" in components
assert "else MaterialTheme.colorScheme.surface" in components
assert "elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)" in components
assert '"Open conversation"' in components
assert "Incident not in the current list" in source


assert "currentWindowAdaptiveInfoV2()" in source
assert "currentWindowAdaptiveInfo(" not in source
assert "calculatePaneScaffoldDirective(adaptiveInfo)" in source
assert "minWidthDp >= 600" in source
assert "minWidthDp >= 840" in source
assert "minWidthDp >= 1200" in source
assert "minWidthDp >= 1600" in source
assert "minHeightDp < 480" in source
assert "minWidthDp >= 840 && !compactHeight" in source
assert "baseDirective.copy(maxHorizontalPartitions = 1)" in source
assert ".widthIn(max = 560.dp)" in source
assert ".widthIn(max = 680.dp)" in source
assert "horizontalGutter" in source
assert "verticalGutter" in source

assert "selected: Boolean = false" in (root / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text()
assert "containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer" in components
assert "contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer" in components
assert "AdaptivePaneHeader(" in source
assert 'eyebrow = if (role == Role.REQUESTER) "REQUEST HISTORY" else "INCIDENT HISTORY"' in source
assert 'eyebrow = "SELECTED INCIDENT"' in source
assert "surfaceContainerLow" in source
assert "selected = detailId == incident.id" in source
assert "IncidentHistoryListItem(" in source
assert "LazyColumn(" in source
assert "items(filteredIncidents, key = { it.id })" in source
assert "historyQuery" in source
assert "historyFilter" in source
assert "FilterChip(" in source
assert "No matching requests" in source
assert "focusManager.clearFocus()" in source
assert "keyboardController?.hide()" in source
assert "onEditRequesterRequest" in source
assert "onCancelRequesterRequest" in source
assert "sortedIncidents.forEach" not in source
assert "IncidentHistoryDetail(" in source
assert "fun IncidentHistoryListItem(" in components
assert "selectable(selected = selected, role = Role.Button, onClick = onClick)" in components
assert "fun IncidentHistoryDetail(" in components
assert '"CURRENT STATUS"' in components
assert '"EMERGENCY DETAILS"' in components
assert '"LOCATION"' in components

# Top-level navigation adapts with the actual app window instead of keeping
# five destinations compressed into a bottom bar on expanded screens.
assert "currentWindowAdaptiveInfoV2()" in navigation
assert "@OptIn(ExperimentalMaterial3AdaptiveApi::class)" in navigation
assert "shouldUseNavigationRail(windowSizeClass.minWidthDp, windowSizeClass.minHeightDp)" in navigation
assert "internal fun shouldUseNavigationRail(minWidthDp: Int, minHeightDp: Int)" in navigation
assert "minWidthDp >= 600 && minHeightDp >= 480" in navigation
assert "TacruNavigationRail(" in navigation
assert "NavigationRail(" in navigation
assert "roleNavigationDestinations(role).take(2)" in navigation
assert "roleNavigationDestinations(role).drop(2)" in navigation
assert "NavigationRailItem(" in navigation
assert "TacruBottomNavigation(" in navigation
assert "Scaffold(" in navigation
assert "if (useNavigationRail)" in navigation
assert navigation.count("widthIn(max = 960.dp)") == 2
assert navigation.count("contentAlignment = Alignment.TopCenter") == 2
map_branch = navigation.split("if (selected == AppDestination.MAP)", 1)[1].split("} else {", 1)[0]
assert "mapContent()" in map_branch
assert "widthIn(max = 960.dp)" not in map_branch
assert ".padding(padding)" in navigation
assert "AppDestination.MAP" in navigation
assert 'label = "GPS Map"' in navigation
assert "emphasized = true" in navigation
assert "selected == AppDestination.MAP" in navigation
assert "if (selected == AppDestination.MAP)" in navigation
assert "mapContent()" in navigation

print("Adaptive incident list-detail and role navigation scaffold contracts passed.")
