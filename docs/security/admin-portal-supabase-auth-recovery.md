# TACResQ Admin Portal — Supabase sign-in, throttling, and password recovery

## Implemented in the Admin web portal

- The sign-in form posts password credentials to the same-origin Render `POST /api/supabase/auth/login` endpoint. Render applies the existing trusted-source IP and per-account-plus-source failed-password limits, then forwards the password grant to Supabase Auth. The browser installs the returned provider session with `auth.setSession`; it has no direct password-sign-in fallback.
- HTTP 429 responses mirror the server's `Retry-After` header in an informational countdown. The browser does not lock out another account or replace server enforcement; the button remains available and Render decides whether a subsequent attempt is accepted. Other credential failures use a generic message rather than echoing Auth internals.
- The Forgot password form calls `resetPasswordForEmail` and redirects to the canonical Admin portal origin: `https://tacresq-school-project.onrender.com/admin/`.
- The shared TACResQ recovery template passes `type=recovery` and the one-time `token_hash` to the requested redirect URL.
- The Admin portal validates the callback shape and redeems the proof with `auth.verifyOtp({ token_hash, type: "recovery" })` before presenting the password-update form.
- The portal clears recovery query parameters and URL fragments from browser history after redemption. Invalid, expired, malformed, and replayed proofs fail closed.
- The portal retains compatibility with the previous `?auth=recovery` PKCE callback during rollout; newly generated recovery messages use the shared token-hash template.
- New passwords are checked in the client for 12–72 characters and matching confirmation; Supabase Auth remains authoritative for password policy and update acceptance.
- The recovery request success message does not reveal whether an account exists.

## Authentication UI and error handling

- Password fields provide an explicit show/hide control. The control changes only local presentation state and does not copy or persist credentials.
- Password-reset requests keep the account-enumeration-safe success response. Provider and network exception messages are not echoed into the browser UI; only a recognized rate-limit response receives specific wait-and-retry guidance. A response is recognized when its status is 429 or its error code or message identifies a rate limit.
- MFA verification uses a numeric one-time-code field. A failed verification clears the entered code, and changing the selected authenticator also clears the code and prior error.
- The TOTP setting's switch visual reflects the verified Supabase factor inventory. Activating it begins the existing enrollment or verified disable workflow; it does not bypass QR enrollment, current-code verification, AAL2 confirmation, or the global sign-out performed after a successful disable.
- These visual controls are inspired by Uiverse's open-source login-form and toggle-switch collections. They are implemented with TACResQ's existing design tokens and are not copied as unmodified third-party components.

## Shared Android and Admin recovery contract

The recovery template in `supabase/templates/recovery.html` uses `{{ .RedirectTo }}?type=recovery&amp;token_hash={{ .TokenHash }}`. This is intentional:

- Android requests `tacresq://auth/callback` and accepts only that exact URI with `type=recovery` and one `token_hash`.
- The Admin portal requests `https://tacresq-school-project.onrender.com/admin/` and redeems the same proof through Supabase Auth JavaScript `verifyOtp`.
- Neither client treats the token hash as an access token or accepts it for a different Auth purpose.
- Supabase remains responsible for one-time proof validation, expiry, and session issuance.

Do not deploy the recovery template until the Admin portal token-hash callback is deployed and both redirect URLs are allowlisted. See [the template rollout guide](../../supabase/templates/README.md).

## Throttling boundary

The Admin website and Android app now use the existing Render `POST /api/supabase/auth/login` proxy for password sign-in. The route requires Cloudflare's validated `CF-Connecting-IP` header and fails closed with 503 when the trusted source address is unavailable. It enforces:
- A source-IP ceiling of 120 requests per 60 seconds.
- Five failed credential attempts per normalized email plus source IP over 15 minutes.
- A successful password sign-in clears only that matching account/source failure bucket.
- HTTP 429 responses include `Retry-After`; the browser mirrors this as a temporary countdown and Android mirrors it in its existing cooldown.

The browser passes the returned access and refresh tokens to Supabase Auth `setSession`. It must never fall back to direct `signInWithPassword` if Render is unavailable, because that would bypass the server-enforced limits. Refresh, sign-out, recovery email, password update, MFA challenge/verification, and authenticator management remain direct Supabase Auth operations.

Supabase Auth provider rate limits remain an additional layer, including IP-based limits on Auth token requests and per-user timing controls for password-reset requests. Provider defaults are not proof of TACResQ's configured values; project-specific quotas remain under **Authentication → Rate Limits**. The actual deployed quota values and any CAPTCHA requirement still need verification in the Supabase project dashboard.

No hosted Auth quota, CAPTCHA, SMTP, redirect, Render environment, or production configuration was changed by this repository commit.

## Required deployment checks

1. Set the Supabase Site URL to `https://tacresq-school-project.onrender.com/admin/` and allowlist that exact Admin route plus `tacresq://auth/callback`; do not use broad wildcards.
2. Configure a verified production SMTP sender domain, paste the six authentication templates into their matching Supabase Auth slots, and install the seven security notification templates. Enable only notification types approved by the organization.
3. Deploy the Admin portal token-hash callback before enabling the shared recovery template.
4. Request a reset email from a real Android test account and a real Admin portal test account. Confirm both links reach their intended client.
5. Verify valid, expired, reused, malformed, and wrong-purpose recovery proofs. Update the password and confirm normal sign-in with the new password.
6. Confirm repeated password sign-in requests eventually return 429 at the configured Auth threshold and that the portal displays the wait message.
7. Test signup confirmation, invitation, magic link, email change, and reauthentication separately. A successful Auth API response is not proof of SMTP delivery.

## Separation from local Laravel Admin authentication

The local Laravel Sanctum Admin/TOTP domain remains separate. This portal recovery feature changes Supabase Auth passwords only; it does not reset local Sanctum credentials, TOTP factors, or recovery state. Do not match identities across the two systems by email to create a bypass.
