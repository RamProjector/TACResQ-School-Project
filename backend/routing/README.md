# Optional server-side OSRM route provider

TACResQ's primary routing design is **on-device Valhalla in Android**. The phone obtains its current origin from device GPS, calculates the road route locally using an installed and verified offline routing package, and MapLibre renders the resulting geometry. Offline map/routing packages are distributed through the app's private Supabase Storage workflow.

This directory contains the optional OSRM service wrapper used only if the separate authenticated Laravel/Render online route fallback is deliberately enabled. It is not required for phone-local routing. No OCI host, Render-to-OCI private network, or production OSRM graph is selected or provisioned.

## Optional local OSRM development

The Docker files and graph runner are retained for isolated development or future evaluation of the server-side fallback. They do not enable the fallback, configure Render, change Android provider selection, or provision a graph. Keep the backend `ROUTE_PREVIEW_ENABLED=false` unless the online provider has been explicitly approved, configured, and tested.

If an approved private OSRM instance is ever used, Laravel must reach it only over an approved private network path. Do not expose port 5000 publicly, use the OSRM demo server, or weaken the host validator. Android must continue to call only the authenticated Laravel API; it must never call OSRM directly.

The OSRM car profile represents passenger-car routing. It does not establish emergency-vehicle access, road passability, closures, flooding, live traffic, or a guaranteed ETA. No automatic fallback to another provider is permitted because that would disclose responder coordinates to an additional recipient.

For the primary Android implementation, see [the in-app routing foundation](../../docs/IN_APP_ROUTING_FOUNDATION.md) and [provider selection](../../docs/ROUTING_PROVIDER_SELECTION.md).
