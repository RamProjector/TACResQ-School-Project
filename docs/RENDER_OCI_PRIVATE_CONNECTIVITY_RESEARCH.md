# TACResQ Render-to-OCI private routing connectivity research

**Research date:** 2026-12-10  
**Decision status:** candidate designs evaluated; no network design selected or deployed  
**Scope:** connect the existing authenticated Render Laravel route-preview proxy to a self-hosted OSRM driving router on the selected OCI Always Free target.

## Executive finding

Render does not currently provide a native private-network path from the TACResQ service to an OCI VCN:

- The connected `TACResQ-Admin` Render service was inspected on 2026-12-10. It is a **Free web service**, in **Singapore**, with one instance.
- Render private networking is for services in the same workspace and region. Render explicitly says Free web services can initiate private-network requests but cannot receive them.
- Render Private Link is not an OCI solution: it requires a Pro workspace and an external provider hosted in an AWS VPC with a VPC endpoint service.
- Render's Free service limitations include spin-down after 15 minutes without inbound traffic, ephemeral local files, possible restarts, no persistent disk, and no production-use recommendation.

Therefore, do not configure `OSRM_BASE_URL=http://tacresq-osrm:5000` on the existing Render service and expect it to resolve. That hostname only works when Laravel and OSRM share a compatible private network.

The current fail-closed controls remain correct: keep `ROUTE_PREVIEW_ENABLED=false`, keep the Android route-preview build flag disabled, do not expose TCP/5000 publicly, and do not weaken the Laravel hostname validation as a shortcut.

## Existing TACResQ boundaries to preserve

1. Android calls only the authenticated Laravel route-preview API. It must never call OSRM or a tunnel endpoint directly.
2. Laravel validates the Supabase bearer session, field role, caller's own active assignment, and incident status before it obtains the incident destination.
3. Laravel forwards only the origin and destination coordinate pairs to the selected router. It does not forward the bearer token, incident ID, narrative, requester identity, or profile data.
4. OSRM requests use its supported JSON `POST /route/v1/driving` form. Coordinates remain in the request body rather than the URL.
5. Provider selection remains explicit. No automatic second-provider retry is allowed because that would disclose the same location to another recipient.
6. The backend kill switch and Android build flag remain independent. Either can keep the feature disabled.
7. OSRM request access logging remains disabled. Do not add request-body, coordinate, token, or upstream URL logging to a tunnel or proxy.

The official OSRM HTTP API documents JSON POST support for the route service, including a `coordinates` array of `[longitude, latitude]` pairs and route options. The current Laravel implementation and feature tests already use that request shape.

## Candidate A — direct WireGuard tunnel with userspace wireproxy

**Assessment:** best fit for a strictly self-hosted, zero-license-cost design *if Render UDP egress is verified first*.

### Topology

- OCI A1 runs a standard WireGuard server on a dedicated tunnel interface and a separate OSRM service.
- Render's Laravel container runs a pinned userspace WireGuard client such as `wireproxy`; it does not need a kernel TUN device or root privileges.
- `wireproxy` exposes a loopback-only SOCKS5 or HTTP proxy inside the Render container. Laravel uses that proxy only for the OSRM upstream request.
- The WireGuard peer address is the only router address Laravel is allowed to target.
- OSRM port 5000 is reachable only through the WireGuard interface. OCI VCN rules and the host firewall must not expose TCP/5000 to the public internet.
- OCI exposes only the WireGuard UDP listener needed for peer handshakes. WireGuard public-key authentication protects the tunnel; key rotation and least-privilege peer configuration remain required.

### Why it fits

- WireGuard is an open protocol and does not require a hosted control plane.
- `wireproxy` is a userspace client that exposes SOCKS5/HTTP proxying without creating a network interface or requiring root privileges.
- Its documented SOCKS5 support is CONNECT-oriented; that is sufficient for Laravel's TCP HTTP request to OSRM. UDP-over-SOCKS is not needed for the OSRM HTTP API.
- The design avoids a public OSRM HTTP listener, third-party VPN control plane, and external routing API.

### Unverified blocker

Render's public documentation does not establish that the current Free web-service runtime supports arbitrary outbound UDP for a persistent WireGuard peer. Render documents restrictions on some outbound SMTP ports, but that is not proof of UDP support. This must be tested from the actual Render service against a controlled UDP endpoint before selecting this design.

If UDP egress is blocked, filtered, or too unstable, this design must fail closed. Do not silently fall back to a public router or an unreviewed HTTP tunnel.

### Required implementation safeguards

- Pin the exact `wireproxy` release and verify its Linux/ARM64 or Linux/AMD64 artifact as appropriate for the Render runtime.
- Keep the WireGuard private key in a Render secret only; never put it in the image, repository, logs, or build arguments.
- Generate the runtime config in a protected temporary location with restrictive permissions.
- Bind the SOCKS5/HTTP proxy to `127.0.0.1` only.
- Configure Laravel's HTTP client with an explicit per-request proxy option for OSRM only. Do not set a process-wide `HTTP_PROXY` or `ALL_PROXY` that could redirect Supabase, FCM, or unrelated calls.
- Use an exact configured tunnel peer address and port allowlist. Do not broadly allow arbitrary RFC1918, CGNAT, or user-supplied hosts.
- Configure the OCI host firewall so TCP/5000 is accepted only on the WireGuard interface; verify this from an external network scan.
- Use a client-side persistent keepalive only if required for NAT mapping; it does not prevent Render Free from spinning down the web service.
- Supervise the Laravel server and tunnel process together. If the tunnel dies, OSRM requests must fail closed; the API must not bypass the proxy.

## Candidate B — Headscale plus Tailscale userspace networking and self-hosted DERP

**Assessment:** strongest fallback when UDP egress cannot be relied on, but operationally more complex.

### Topology

- OCI hosts Headscale as the self-hosted coordination/control server.
- OCI also hosts the embedded DERP relay, or a separately managed DERP endpoint.
- The OCI Tailscale client and Render's Tailscale userspace client join that Headscale network using tagged, short-lived/pre-authenticated credentials.
- Render runs `tailscaled` with `--tun=userspace-networking` and a loopback-only SOCKS5 or HTTP proxy. This mode is specifically documented for container/serverless environments without `/dev/net/tun`.
- ACLs/grants allow only the tagged Render API node to reach the tagged OSRM node on TCP/5000. No broad subnet routes, exit-node access, or peer-to-peer access to other OCI services are required.
- OSRM remains bound to a local/private interface and is reachable through the overlay only.

### Connectivity behavior

Tailscale can use direct UDP peer connections or relay encrypted traffic through DERP. Its documentation states that devices able to open HTTPS connections to arbitrary hosts can use DERP relays when direct connections are unavailable. The WireGuard data plane remains end-to-end encrypted; relay use primarily changes latency and throughput.

Headscale can run its own embedded DERP relay. Its documentation identifies HTTPS/TCP 443 for Headscale/DERP and UDP/3478 for STUN/NAT discovery. STUN assists direct connectivity; if Render cannot use UDP, a TCP/443 DERP path is the relevant fallback to test.

### Trade-offs and prerequisites

- Headscale requires a publicly reachable server and strongly recommends HTTPS on port 443. A usable DNS name and trusted TLS certificate are therefore prerequisites; do not invent a domain or use a self-signed-certificate bypass.
- Headscale is community-maintained self-hosted software, not a managed control plane. The project owner must maintain upgrades, state/database backups, ACL policy, keys, and recovery.
- The embedded DERP server is not throughput-optimized. If it is the only relay, it is a single point of failure. This is acceptable only for a prototype/preview after latency tests, not an emergency-service availability guarantee.
- The OCI host would carry OSRM, Headscale, and possibly DERP. Resource contention, maintenance, and one-host failure must be measured.
- Use tagged ephemeral nodes for Render's restart-prone environment and tightly scoped ACLs. Do not persist a long-lived node identity in the image.
- Do not silently load Tailscale's public DERP map if the requirement is to keep relay traffic self-hosted. If the public DERP map is retained as a deliberate availability choice, document that relay metadata is processed by an external service even though WireGuard payloads remain encrypted.

## Managed Tailscale service — not selected as the default

Managed Tailscale userspace networking is technically the easiest implementation: it supports a userspace SOCKS5/HTTP proxy, ephemeral nodes, tagged auth keys, ACLs, and HTTPS DERP fallback.

However, the free plan needs an eligibility check:
- Tailscale's Personal plan is for personal use.
- Its Community on GitHub plan is for GitHub organizations using an OSI-licensed open-source project.
- TACResQ's repository has an MIT license but is currently under a personal GitHub account, not a GitHub organization. The project's use by a rescue organization also means personal-plan eligibility must not be assumed.

Do not build the design around a free managed Tailscale entitlement until the account/use eligibility is confirmed. A paid Tailscale plan is outside the zero-cost scope.

## Options ruled out or not preferred

### Render Private Link to OCI

Not available under the documented product constraints: Private Link requires Pro and an AWS VPC endpoint service. OCI is not an AWS VPC endpoint service.

### A new Render private service for OSRM

Private services are not available on Render's Free instance type. This would also move the router onto paid Render compute and would not satisfy the selected OCI zero-cost hosting target.

### Public OSRM port 5000

Rejected. Never expose the OSRM HTTP API directly to the public internet, even with an obscure hostname or URL path.

### Public HTTPS reverse proxy

Not a private network. It could be evaluated only as a separately approved fallback with TLS, mutual authentication or request signing, strict request-size/rate limits, a fixed host allowlist, and no coordinate-bearing access logs. Render's shared outbound IP ranges are shared across services in a region; dedicated outbound IPs are a paid feature. An IP allowlist alone is therefore not a sufficient identity boundary. This alternative would also require a separate Laravel configuration mode and security review; do not weaken the existing private-host policy to accommodate it.

## Hosting reliability constraints

The selected OCI Always Free A1 target is limited to the tenancy's home region and the documented allowance (up to 2 OCPUs and 12 GB RAM, plus the combined Always Free block-volume allowance). Oracle documents possible out-of-capacity errors and idle-instance reclamation when CPU, network, and (for A1) memory usage remain below documented thresholds over a seven-day period.

The current Render service is also Free. Render documents spin-down after 15 minutes without inbound traffic, ephemeral local files, possible restarts, no persistent disk, and explicitly says not to use Free instances for production applications.

These limits mean the all-free design is suitable only for controlled development, demonstrations, and non-critical route-preview evaluation. It must not be represented as an always-on emergency navigation service or used as the sole source of dispatch guidance. Keep dispatcher confirmation and user-initiated external Maps available.

## Required proof sequence before choosing a design

1. **Confirm the service facts.** Recheck Render plan, region, and instance type immediately before any network change; do not rely on this dated snapshot.
2. **Test outbound transport.** From a non-production test process on the actual Render service, verify whether UDP can reach a controlled endpoint. Use no responder or incident coordinates.
3. **Prototype WireGuard first.** If UDP works, test a WireGuard peer plus userspace `wireproxy` with synthetic packets and route requests. If UDP fails, stop this candidate.
4. **Evaluate Headscale only if needed.** Confirm DNS/TLS prerequisites, ephemeral node registration, ACL isolation, and TCP/443 DERP connectivity before introducing it.
5. **Measure performance.** Capture connection establishment, p50/p95 route latency, relay/direct status, restart recovery, and failure behavior using synthetic coordinates.
6. **Validate isolation.** Prove that only the Laravel service can reach the OSRM peer and that public TCP/5000 is closed. Attempt unauthorized peer, port, and host access.
7. **Validate Laravel integration.** Add a dedicated, opt-in proxy transport setting; enforce an exact host/IP allowlist; use the proxy only for OSRM; retain JSON POST coordinates; preserve sanitized errors and existing authorization.
8. **Inspect logs.** Confirm Render, tunnel, host firewall, Headscale/DERP, and OSRM logs contain no coordinates, request bodies, bearer tokens, private keys, or full upstream URLs.
9. **Exercise failures.** Stop the tunnel, restart Render, restart OCI, and simulate unavailable OSRM. Requests must fail closed and never switch providers automatically.
10. **Keep both rollout gates off** until the approved graph, network, security tests, latency tests, and controlled-device checks all pass.

## Current status

- OSRM remains the selected self-hosted driving engine.
- OCI A1 remains the selected zero-license-cost hosting target, but no OCI account, VM, public IP, VCN, or graph is provisioned.
- The current Render TACResQ service is Free and in Singapore.
- Native Render private networking to OCI is not available under the current plan/product constraints.
- WireGuard/wireproxy is the first technical candidate, pending UDP egress proof.
- Headscale/self-hosted DERP is the fallback candidate, pending DNS/TLS and relay proof.
- No tunnel, proxy, public listener, secret, Render setting, OCI resource, or production routing flag has been created or changed.

## Primary references

- Render private network: https://render.com/docs/private-network
- Render Free instance limitations: https://render.com/docs/free
- Render Private Link limitations: https://render.com/docs/private-link
- Render outbound IP ranges: https://render.com/docs/outbound-ip-addresses
- Render dedicated outbound IP pricing/requirements: https://render.com/docs/dedicated-ips
- Tailscale userspace networking: https://tailscale.com/docs/concepts/userspace-networking
- Tailscale connection types and DERP: https://tailscale.com/docs/reference/connection-types
- Tailscale ephemeral nodes: https://tailscale.com/docs/features/ephemeral-nodes
- Tailscale free-plan eligibility: https://tailscale.com/docs/account/manage-plans/free-plans-discounts
- Headscale requirements: https://headscale.net/stable/setup/requirements/
- Headscale embedded DERP: https://headscale.net/stable/ref/derp/
- Headscale tags: https://headscale.net/stable/ref/tags/
- WireGuard quick start and persistent keepalive: https://www.wireguard.com/quickstart/
- wireproxy: https://github.com/windtf/wireproxy
- OSRM HTTP API (including route POST JSON): https://project-osrm.org/docs/v26.10.0/http
- OCI Always Free resources and idle reclamation: https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm
- OCI network security guidance: https://docs.oracle.com/en-us/iaas/Content/Security/Reference/networking_security.htm
