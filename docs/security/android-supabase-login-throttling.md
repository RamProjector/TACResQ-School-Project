# Android Supabase password-login throttling

## Purpose

Android password sign-in now goes through the Render API, which forwards to Supabase Auth and returns the real Supabase session. It does not create a Laravel user or Sanctum token.

## Enforcement

The public route is POST /api/supabase/auth/login.

- Source ceiling: 120 login requests per trusted source IP per minute.
- Account/source ceiling: five failed credential attempts per normalized email plus source IP per 15 minutes.
- A successful Supabase sign-in clears that account/source failure bucket.
- HTTP 429 responses include Retry-After; Android mirrors that value in its disabled-button countdown.
- The route requires a valid Cloudflare-overwritten CF-Connecting-IP header and fails closed if it is missing or invalid. It does not trust caller-supplied X-Forwarded-For.
- Rate-limit keys contain SHA-256 digests, not raw email addresses or IP addresses.

## Authentication boundary

Render forwards credentials over HTTPS to Supabase Auth /auth/v1/token?grant_type=password using the server-side publishable key. No service-role/secret key is sent to Android or used for password sign-in. The response remains the Supabase session, preserving the existing Supabase JWT, profile RPC, RLS, AAL, and session semantics.

Signup, logout, password recovery, MFA, and normal Supabase RPC calls remain on their existing paths. The optional Render RPC bridge is separate from this always-on password-login proxy.

## Privacy and audit

Audit records contain provider, operation, outcome, HTTP status, duration, provider request ID, error code, and request correlation only. Email, password, access token, and refresh token are never included in audit payloads. Android HTTP logging remains at BASIC level and does not log request bodies or credentials.

## Availability and rollout

Android password login now depends on Render being reachable. If Render is unavailable, sign-in fails closed; the app must not fall back to direct Supabase password sign-in because that would bypass the throttle.

Deploy the Render backend route before distributing the Android build that calls it. Older Android builds continue to use their previous direct Supabase sign-in path until updated. Verify the deployed route through backend feature tests and a real-device sign-in before broad rollout.

## Verification

- Laravel feature tests cover successful session forwarding, metadata-only audit, five-failure throttling, source isolation, source ceiling, missing trusted IP, upstream 429 propagation, and successful bucket clearing.
- Android MockWebServer tests verify the Render route, absence of cached Authorization/API-key headers on the pre-auth request, use of the fresh Supabase token for profile RPC, and preservation of Retry-After.
- CI source contracts verify that Android no longer calls the direct Supabase password-token endpoint.


## Current cache and scaling boundary

The current Render service is a single instance and its Dockerfile sets CACHE_STORE=file. These custom counters are server-side and shared by requests handled by that running instance, but they reset when the container is redeployed or restarted and are not shared across multiple instances. Supabase Auth's own platform rate limits remain independently enforced. Do not scale the Render service horizontally without first moving these counters to a shared durable cache. The Android Render login client allows a longer response window for a sleeping free-tier service to start.


The trusted CF-Connecting-IP value is used only to derive hashed per-source and per-account/source rate-limit keys. It is not persisted in the API operation audit schema; audit events retain operation, outcome, status, timing, provider request metadata, and correlation identifiers without IP addresses, email addresses, or passwords.
