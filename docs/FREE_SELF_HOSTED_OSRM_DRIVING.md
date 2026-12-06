# TACResQ zero-license-cost self-hosted driving routing

## Target architecture

- **Routing engine:** pinned OSRM Backend Docker image, MLD algorithm, car profile.
- **Road data:** bounded OpenStreetMap extract for the TACRU-approved operating area; preserve ODbL attribution and record extract source/date/bounds.
- **Android:** MapLibre renders the returned route; Android sends requests only to TACResQ's authenticated Laravel API.
- **Backend:** existing Render Laravel service validates the Supabase bearer session, responder/driver role, individual active assignment, incident status, and destination. It forwards only the two coordinate pairs to the explicitly configured OSRM service in a JSON POST body.
- **Database/auth:** Supabase remains the identity and authorization source. No routing graph, requester data, or incident narrative is added to Supabase.

No paid routing API or public OSRM demo endpoint is required. The existing Docker runner, graph preparation script, route adapter, provider normalization, rate limits, and synthetic feature tests are the implementation foundation. See [the local OSRM workflow](../backend/routing/README.md).

## Hosting is not yet selected

The hosting situation is unknown. Do not assume TACRU has an always-on machine, persistent storage, a routable private network, or a spare server. The current free Render web service cannot host a separate private OSRM service with a persistent disk, and Render's private service networking does not automatically connect to an arbitrary organization LAN.

The existing Laravel OSRM adapter deliberately accepts only a single-label internal hostname over HTTP. It rejects public DNS names, public IPs, loopback targets, URL credentials, query strings, fragments, and non-root paths. Do not weaken these checks, expose port 5000 to the internet, or put OSRM directly in the Android app to bridge a hosting gap. A public reverse proxy or tunnel is a separate security/privacy design and must not be introduced without an explicit review of authentication, TLS, access controls, coordinate logging, and Render connectivity.

A zero-new-infrastructure-cost deployment is possible only if the organization already has an operator-controlled, always-on host and a supported private network path from Render to that host. If that prerequisite cannot be met, leave routing disabled. Do not buy a Render private service or disk under this no-cost scope.

## Operator preparation

1. Obtain approval for the TACRU service area, OSM extract source, geographic bounds, refresh cadence, ODbL attribution, retention, and rollback process.
2. Confirm an existing host is available, always on, maintained, backed up, and has sufficient RAM, CPU, and persistent disk for both the source extract and the generated graph. Record the owner and maintenance contact.
3. Confirm Laravel can reach the host through an approved private network path without exposing the OSRM listener publicly. The Laravel runtime must resolve the configured single-label hostname.
4. On the host, install Docker and use the repository's pinned workflow:

   ```sh
   cd backend/routing
   ./prepare-graph.sh /path/to/approved-area.osm.pbf /path/to/graph
   OSRM_GRAPH_DIR=/path/to/graph docker compose up --build --detach
   ./smoke-test.sh
   ```

5. The default Compose port is loopback-only for local testing. For a separate Render-to-host deployment, do not simply change it to `0.0.0.0`; first implement and approve a private network interface/firewall path that exposes only the Laravel backend to the router. The current repo does not configure that network link.
6. Verify a synthetic in-area driving route returns valid geometry, distance, duration, and maneuver instructions. Inspect router logs for coordinate-bearing request lines. Do not use real responder or requester coordinates for setup checks.
7. Only after connectivity and privacy checks pass, set the Render backend secrets/configuration to `ROUTE_PROVIDER=osrm` and `OSRM_BASE_URL=http://<approved-single-label-private-host>:5000`. Then deliberately enable `ROUTE_PREVIEW_ENABLED=true` and build Android with the explicit route-preview flag. Keep the backend kill switch available for immediate rollback.

## Current capability and limits

This stack provides a static driving route preview with geometry, distance, duration, and bounded maneuver text. It is not turn-by-turn voice navigation, live traffic, automatic road-closure avoidance, flood-aware routing, or proof of emergency-vehicle access. Do not treat its ETA as a dispatch guarantee. Keep dispatcher confirmation and the existing external Maps fallback.

## Readiness gate

Routing is **not operational** until all of the following are verified:

- an approved existing host and private Render connectivity path are documented;
- the bounded OSM extract and graph are prepared and their disk/RAM requirements measured;
- the OSRM listener is not internet-accessible and logs do not expose coordinates;
- Laravel provider disclosure refuses to identify OSRM when the private host is absent or invalid;
- synthetic backend tests confirm role, own-assignment, incident-status, rate-limit, provider-consent, and coordinates-only upstream contracts;
- an authorized controlled-device test confirms MapLibre route rendering, cancellation, stale-route handling, and external Maps fallback;
- a named operator owns graph updates, backups, monitoring, and rollback.

If any item is unknown or fails, leave `ROUTE_PREVIEW_ENABLED=false` and the Android route-preview build flag off. A successful CI run or local OSRM smoke test is not evidence of live Render connectivity or field readiness.
