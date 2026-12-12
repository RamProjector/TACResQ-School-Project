from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
service = (ROOT / "app/src/main/java/com/tacresq/app/location/ResponderLocationTrackingService.kt").read_text()
controller = (ROOT / "app/src/main/java/com/tacresq/app/location/ResponderLocationTrackingService.kt").read_text()
provider = (ROOT / "app/src/main/java/com/tacresq/app/data/routing/RenderRoutingProvider.kt").read_text()
models = (ROOT / "app/src/main/java/com/tacresq/app/data/routing/RoutingModels.kt").read_text()
map_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text()
api_routes = (ROOT / "backend/src/routes/api.php").read_text()
route_config = (ROOT / "backend/src/config/tacru.php").read_text()
route_env = (ROOT / "backend/.env.example").read_text()
route_docs = (ROOT / "docs/ROUTING_PROVIDER_SELECTION.md").read_text()
policy = (ROOT / "app/src/main/java/com/tacresq/app/data/routing/RouteReroutePolicy.kt").read_text()
progress = (ROOT / "app/src/main/java/com/tacresq/app/data/routing/RouteProgressTracker.kt").read_text()

checks = {
    "navigation is an explicit controller/service action": "EXTRA_START_NAVIGATION" in controller and "fun startNavigation" in controller,
    "service requests routing through configured server-side provider": "val provider = appContainer.routingProvider" in service and "provider.route(" in service,
    "reroute decisions are accuracy-qualified and throttled": all(token in policy for token in ("MAX_ACCURACY_METERS", "REQUIRED_OFF_ROUTE_FIXES", "MIN_REQUEST_INTERVAL_MILLIS")),
    "route-provider failures use bounded exponential backoff": "recordRequestResult" in service and "MAX_FAILURE_BACKOFF_MILLIS" in policy,
    "Android routing adapter stays on TACResQ route-preview endpoint": "@POST(\"route-preview\")" in provider and "apiKey" not in provider,
    "location sharing continues using the assignment-checked RPC": "repository.recordResponderLocation(incidentId, capture.fix, eventId, expectedOwnerUserId = user.id)" in service,
    "service stops tracking when assignment ends": "assignment is no longer en route" in service,
    "repository-wrapped auth and assignment errors are recognized": all(token in service for token in ("is ApiException -> httpCode", "failure.hasHttpStatus(401, 403)", "failure.hasHttpStatus(401, 403, 404)")),
    "a rejected location write is handled before route forwarding": service.index("failure.hasHttpStatus(401, 403, 404)") < service.index("maybeRecalculateRoute(incidentId, sessionId, capture.fix)"),
    "waiting navigation state clears old route geometry": "navigationRoute = null" in service and "val displayedRoute = if (liveNavigationForSelection)" in map_screen,
    "foreground notification is refreshed when sharing upgrades to navigation": "updateForegroundNotification(navigationEnabled = true)" in service and "createNotification(navigationEnabled)" in service,
    "provider identity is verified without coordinates before consent": all(token in provider for token in ("@GET(\"route-preview/provider\")", "providerDisclosure(incidentId: Long)")) and "routeProviderRecipient != null" in map_screen and "provider_id" in api_routes,
    "provider disclosure is scoped to the selected incident": "providerDisclosure(incidentId)" in map_screen and "selectedIncidentId, routingProviderRefreshGeneration" in map_screen and "routeProviderDisclosureIncidentId != incident.id" in map_screen,
    "route requests are rejected before forwarding if the disclosed provider changes": "expectedProviderId = expectedProviderId" in provider and "expected_provider_id" in api_routes and "The routing provider changed" in api_routes,
    "consent names the verified recipient and service type": "active route recipient was verified from TACResQ's server before this prompt" in map_screen and all(name in models for name in ("Geoapify, an external routing provider", "privately operated OSRM")),
    "backend routing has an independent fail-closed rollout gate": all(token in route_config for token in ("route_preview_enabled", "ROUTE_PREVIEW_ENABLED")) and api_routes.count("In-app routing is not enabled for this environment.") == 2,
    "route progress uses validated fresh fixes and monotonic geometry projection": all(token in progress for token in ("route.isUsable(nowEpochMillis)", "accuracy > maxAccuracyMeters", "furthestAlongMeters = maxOf", "updatedAtEpochMillis = nowEpochMillis", "distanceRemainingMeters", "nextInstruction")),
    "tracking service publishes route progress only for the current navigation session": "routeProgressTracker?.let { tracker ->" in service and "controller.navigationProgressUpdated(incidentId, sessionId, progress)" in service and "isCurrentSession(incidentId, sessionId) && _status.value.navigationActive" in controller,
    "unusable GPS fixes clear progress and the map UI expires stale snapshots": "RouteProgress?)" in controller and "progress.updatedAtEpochMillis" in map_screen and "30_000L" in map_screen,
    "route progress resets when the route or destination changes": "routeProgressTracker = RouteProgressTracker(route)" in service and "routeProgressTracker = null" in service and "navigationProgress = null" in controller,
    "map navigation card exposes progress, remaining distance, next maneuver, and off-route state": all(token in map_screen for token in ("trackingStatus.navigationProgress", "progress.progressFraction", "progress.distanceRemainingMeters", "progress.nextInstruction", "progress.isOffRoute")),
    "route progress remains display-only and does not mutate incident status": "navigationProgressUpdated" in controller and "incidentStatus" not in progress and "assignmentStatus" not in progress,
    "optional online routing remains fail-closed by default and provider selection is separate from local Valhalla": "ROUTE_PREVIEW_ENABLED=false" in route_env and "disabled by default" in route_docs and "ROUTE_PROVIDER=osrm" in route_env and "'route_provider' => env('ROUTE_PROVIDER', 'osrm')" in route_config and "OSRM and Geoapify are server-side provider options only" in route_docs,
}

for label, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {label}")

if not all(checks.values()):
    raise SystemExit(1)
