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

1. Obtain approval for the TACRU service area, OSM extract source, geographic polygon, refresh cadence, ODbL attribution, retention, and rollback process. Use `prepare-area-extract.sh` to create a checksummed bounded extract; do not route on the full Philippines PBF.
2. Provision only the selected OCI Always Free A1 resources after an OCI account exists and the home region/shape/storage allowances are confirmed. Keep the instance within 2 OCPUs, 12 GB RAM, and the combined 200 GB block-volume allowance. Do not create paid resources or use trial credits as a substitute for Always Free.
3. Resolve and approve the Render-to-OCI private network path before opening the OSRM service to any remote caller. The current repository does not yet implement that path; no public listener or unauthenticated tunnel is acceptable.
4. On the host, install Docker and use the repository's pinned workflow:

   ```sh
   cd backend/routing
   ./prepare-graph.sh /path/to/approved-area.osm.pbf /path/to/graph
   OSRM_GRAPH_DIR=/path/to/graph docker compose up --build --detach
   ./smoke-test.sh
   ```

5. Keep the OSRM listener private and block inbound TCP/5000 from the public internet. The local Compose port binding remains loopback-only unless the separately approved private network design requires another private interface.
6. Verify a synthetic in-area driving route returns valid geometry, distance, duration, and maneuver instructions. Inspect router logs for coordinate-bearing request lines. Do not use real responder or requester coordinates for setup checks.
7. Only after the network path and privacy review pass, configure the Render backend for the approved private hostname. Deliberately enabling `ROUTE_PREVIEW_ENABLED=true` and the Android route-preview build flag remains a separate release decision.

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


## Connectivity research update (2026-12-10)

The current Render TACResQ service is a Free web service in Singapore. Render's documented private networking and Private Link constraints mean there is no native Render-to-OCI private link for this service. Two self-hosted candidates are under evaluation: WireGuard with a userspace `wireproxy` client (pending proof of Render UDP egress), and Headscale with Tailscale userspace networking plus a self-hosted DERP relay (more operationally complex, with DNS/TLS and relay requirements). Neither is deployed or selected. See [Render-to-OCI private connectivity research](RENDER_OCI_PRIVATE_CONNECTIVITY_RESEARCH.md) for the evidence, trade-offs, and proof sequence. Keep both routing rollout gates disabled.
