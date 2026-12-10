# TACResQ zero-license-cost self-hosted driving routing

## Target architecture

- **Routing engine:** pinned OSRM Backend Docker image, MLD algorithm, car profile.
- **Road data:** bounded OpenStreetMap extract for the TACRU-approved operating area; preserve ODbL attribution and record extract source/date/bounds.
- **Android:** MapLibre renders the returned route; Android sends requests only to TACResQ's authenticated Laravel API.
- **Backend:** existing Render Laravel service validates the Supabase bearer session, responder/driver role, individual active assignment, incident status, and destination. It forwards only the two coordinate pairs to the explicitly configured OSRM service in a JSON POST body.
- **Database/auth:** Supabase remains the identity and authorization source. No routing graph, requester data, or incident narrative is added to Supabase.

No paid routing API or public OSRM demo endpoint is required. The existing Docker runner, graph preparation script, route adapter, provider normalization, rate limits, and synthetic feature tests are the implementation foundation. See [the local OSRM workflow](../backend/routing/README.md).

## Selected free hosting target: OCI Always Free (not provisioned)

The selected hosting target is an **OCI Ampere A1 Always Free VM**, with Singapore (`ap-singapore-1`) as the preferred home region. The free allowance currently covers up to **2 OCPUs and 12 GB RAM** for A1 compute, plus **200 GB total Always Free block-volume storage** across boot and block volumes. Always Free compute must be created in the tenancy's home region; the home region is selected during account creation and cannot be treated as a per-instance preference. Singapore is therefore usable for this target only if it is selected as the tenancy home region and A1 capacity is available there.

The user has no OCI account at the time this target was selected, so no tenancy, VM, public IP, VCN, storage volume, credentials, or live routing service has been provisioned. This repository must not imply otherwise. OCI can return an out-of-host-capacity error for Always Free shapes. Oracle also documents idle-instance reclamation thresholds; this free VM must not be treated as a guaranteed emergency-service host or SLA-backed always-on service.

The official OSRM Docker release workflow builds `linux/arm64` images, so the pinned OSRM container can target the A1 ARM architecture. Keep the pinned image tag and verify the exact tag's ARM64 manifest before first deployment.

### Render-to-OCI network blocker

OCI A1 hosting alone does not make the router reachable by the existing Render Laravel service. The current Laravel OSRM adapter deliberately accepts only a single-label internal hostname over HTTP. OCI VCN private addresses are not automatically routable or resolvable from Render. No private overlay/VPN, public authenticated gateway, DNS name, or Render-to-OCI link has been approved or configured.

Do not weaken the Laravel private-host validation, expose OSRM port 5000, put OSRM directly in Android, or add a public tunnel as a shortcut. A private connectivity design must be implemented and reviewed separately, preserving TLS/authentication where traffic crosses public networks, restricting the router to the Laravel caller, and preventing coordinate-bearing request logs. Until that is done, keep `ROUTE_PREVIEW_ENABLED=false` and the Android route-preview build flag disabled.

The free compute and OSM data do not eliminate costs for resources outside the Always Free allowance, nor do they guarantee host capacity, connectivity, uptime, backups, or maintenance.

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
