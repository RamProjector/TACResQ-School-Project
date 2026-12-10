# TACResQ phone-based in-app routing foundation

## Primary architecture: route on the Android device

TACResQ's primary routing design calculates driving routes on the responder's Android phone. The phone's GPS hardware supplies the current origin coordinate; the embedded Valhalla engine calculates the road route locally from an installed, verified offline routing package. MapLibre Native renders the map, current location, and returned route geometry.

The responsibilities are separate:

- **Android GPS hardware:** obtains the responder's current position. GPS positioning is not itself road-route calculation.
- **Embedded Valhalla:** calculates the road route on the phone using the locally installed routing data.
- **Offline package repository:** verifies and installs the map/routing package as a consistent package before the local engine uses it.
- **Supabase Storage:** private distribution source for offline map packages. Supabase Auth/database remain the identity, application-data, and location-sharing services; they are not the route-calculation engine.
- **MapLibre:** displays the map and route geometry.
- **Render/Laravel:** remains the existing backend and may provide a separately disclosed online route fallback. It is not required for local route calculation.

A local route calculation does not send the origin or destination to an external routing provider. It still depends on having the correct, current offline package installed on the device.

## Provider selection and fallback

The Android provider selector prefers the verified on-device provider. Only when the local provider cannot disclose a usable installed package does it consider the separately configured online provider. The online provider must produce its own disclosure before route coordinates are sent. A route failure does not silently retry against a second provider.

The online path is an optional compatibility/fallback path through the authenticated Laravel API. The server validates the Supabase session, responder/driver role, individual active assignment, and incident status, and derives the destination from authorized incident data. The client supplies its current origin and incident identifier; the server forwards only the origin and destination coordinates to its configured routing provider. The bearer token, incident identifier, requester identity, and incident narrative are not forwarded to the routing provider.

OSRM and Geoapify are server-side provider implementations, not the primary Android routing engine. OSRM requires a configured private host and graph; Geoapify is an external provider requiring separate privacy review and a backend-only key. Neither should be silently enabled as a replacement for local Valhalla. No OCI host or Render-to-OCI private connectivity is part of the selected phone-first architecture.

## Current implementation status and limitations

The repository contains:
- an embedded Android `ValhallaLocalRoutingProvider`;
- app-container lifecycle management for the local engine;
- a local-first `RoutingProviderSelector`;
- offline map package download, verification, and installation code;
- a MapLibre route-rendering path;
- a separate authenticated Render/Laravel provider adapter for optional online routing;
- automated tests for local provider lifecycle, package handling, route validation, and provider selection.

**UI/runtime status:** the responder/driver GPS map exposes an offline route-preview action only after the provider disclosure confirms that a verified local Valhalla package is installed. If no local package is ready, the incident card directs the user to install the verified offline map/routing package. The optional online route-preview build flag and backend kill switch remain separate and disabled by default; enabling the local UI does not enable external routing. A pinned offline package build workflow and manual opt-in publisher are committed, but the first package artifact is not yet verified and production Storage publication remains pending migration approval. Do not claim that a passing source test proves routing works on a physical device.

Not yet established by the repository alone:
- successful route calculation on a physical TACRU device using the intended offline package;
- production publication and availability of the approved TACRU-area routing package;
- package refresh cadence, operational monitoring, and rollback in production;
- field validation of route quality, road restrictions, closures, flooding, or emergency-vehicle suitability.

A Valhalla passenger-car route is guidance only. It does not prove that a road is passable, safe, open, flood-free, or legally accessible to an emergency vehicle, and its duration is not a dispatch promise.

## Map rendering and attribution

MapLibre Native renders the Android map using the configured OpenFreeMap Liberty style. Keep OpenStreetMap attribution visible. Map tiles and route data are separate: the map renderer does not calculate routes, and the routing engine does not replace the map renderer. Do not send requester names, phone numbers, incident narratives, or other personal data to map-tile providers.

## Safety and privacy requirements

- Obtain a fresh, valid device location before requesting a route.
- Keep route destinations derived from the responder's own authorized active assignment.
- Do not allow a client to substitute an arbitrary incident destination.
- Do not send precise coordinates to an online provider without a clear provider disclosure.
- Do not automatically fail over between routing providers.
- Keep the optional online route endpoint disabled until its host, privacy controls, authorization tests, synthetic QA, and device validation are complete.
- Never treat route geometry or estimated duration as a road-safety determination.
