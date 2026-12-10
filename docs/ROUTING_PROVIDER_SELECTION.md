# TACResQ routing provider selection

## Selected design: phone-local routing first

The primary route calculation happens on the Android phone:

1. Android obtains the responder's current origin from the device GPS hardware.
2. The embedded Valhalla engine calculates a driving route locally using the verified offline routing package installed on the phone.
3. MapLibre renders the map and route geometry.
4. Supabase Storage privately distributes offline map packages; Supabase remains the authentication/application-data and responder-location service, not the routing engine.

This local path avoids sending the responder's origin and incident destination to an external routing provider for route calculation. It does require a suitable, verified, sufficiently current offline routing package on the device.

## Optional online fallback

The app retains a separate authenticated Laravel/Render route adapter as an optional fallback when no usable local package is available. The Android provider selector checks the local provider first. An online provider must separately disclose its recipient before any route coordinates are sent. If a route request fails, the app must not silently retry with a different provider.

The Laravel gateway validates the Supabase session, responder/driver role, individual active assignment, and incident status, and derives the destination from authorized incident data. It forwards only the origin and destination coordinates to the selected routing provider. It must not forward the bearer token, incident ID, requester identity, or incident narrative.

OSRM and Geoapify are server-side provider options only. They do not replace the on-device Valhalla engine:
- **OSRM:** requires an approved private host and prepared graph. Do not use a public demo endpoint or expose the service publicly.
- **Geoapify:** is an external hosted provider. It receives route coordinates and requires a backend-only API key; review its current privacy terms before any real responder coordinates are sent.

The online route-preview kill switch remains disabled by default. No OCI host, Render-to-OCI network, or self-hosted OSRM deployment is selected or provisioned as part of the phone-first design.

## Privacy and safety boundaries

- Do not automatically fail over to another provider. That would disclose the same precise coordinates to another recipient.
- Keep precise responder coordinates out of logs, URLs, and diagnostic output wherever possible.
- Use synthetic coordinates for provider testing; never use real requester or responder locations for setup checks.
- A passenger-car route is not proof of emergency-vehicle access, road passability, closures, flooding, or current traffic.
- Estimated duration is not a guaranteed ETA or dispatch promise.
- Keep external Maps as a deliberate, user-initiated fallback rather than silently redirecting navigation.

## Implementation and verification status

The repository contains the embedded Valhalla provider, local-first provider selection, offline package verification/installation, MapLibre route rendering, and an optional authenticated online provider adapter with authorization and provider-disclosure tests.

The responder/driver GPS screen exposes local route preview only after verifying an installed offline package; when none is ready, the incident card opens the package installer. The production Supabase project currently has no `tacresq-map-packages` bucket or package objects, and the repository migration remains pending production approval. A pinned package-build and opt-in publish workflow is committed; its first build has not yet produced a verified artifact. Physical-device route calculation remains unverified. Do not treat source implementation or synthetic unit tests as evidence of field readiness.
