# TACResQ Admin Portal — Supabase sign-in, throttling, and password recovery

## Implemented in the Admin web portal

- The sign-in form calls Supabase Auth directly with `signInWithPassword`.
- HTTP 429 / rate-limit responses are rendered as a clear wait-and-retry message. Other credential failures use a generic message rather than echoing Auth internals.
- The Forgot password form calls `resetPasswordForEmail` and redirects to the portal origin with `?auth=recovery`.
- The app listens for Supabase's `PASSWORD_RECOVERY` auth event and presents a dedicated password-update form.
- New passwords are checked in the client for 12–72 characters and matching confirmation; Supabase Auth remains authoritative for password policy and update acceptance.
- The recovery request success message does not reveal whether an account exists.

## Throttling boundary

The Admin website uses Supabase Auth, not the Laravel Sanctum `/api/login` endpoint. Laravel's account/source and IP throttles therefore do not protect this browser sign-in flow and must not be described as doing so.

Supabase Auth provides endpoint rate limiting, including IP-based limits on Auth token requests and per-user timing controls for password-reset requests. The project-specific quotas are managed under **Authentication → Rate Limits**. The browser now handles 429 responses explicitly, but a client-side cooldown is deliberately not used as a security control.

No project-level Auth configuration was changed by this repository commit. The actual deployed quota values and any CAPTCHA requirement still need verification in the Supabase project dashboard. If a stronger failed-password account lockout is required beyond Supabase's native endpoint limits, it must be designed as a server-enforced flow that cannot be bypassed by direct Auth API calls; do not implement a browser-only counter.

## Required deployment checks

1. Add the deployed Admin portal origin / recovery URL to Supabase Auth's allowed redirect URLs.
2. Verify the recovery email template uses the correct confirmation link and that the configured SMTP provider can deliver it.
3. Request a reset email on a real test account, open the link in a fresh browser session, update the password, and confirm that the new password signs in.
4. Confirm repeated password sign-in requests eventually return 429 at the configured Auth threshold and that the portal displays the wait message.
5. Verify expired / reused recovery links fail safely and that no user is told an email was sent when the request was rejected by a rate limit.

## Separation from local Laravel Admin authentication

The local Laravel Sanctum Admin/TOTP domain remains separate. This portal recovery feature changes Supabase Auth passwords only; it does not reset local Sanctum credentials, TOTP factors, or recovery state. Do not match identities across the two systems by email to create a bypass.
