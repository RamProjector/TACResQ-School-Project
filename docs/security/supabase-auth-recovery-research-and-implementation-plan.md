# TACResQ Supabase Auth Recovery — Research and Implementation Plan

**Status:** Android token-hash recovery is implemented and Admin web now redeems the same Supabase token-hash proof. Six branded Auth templates and a deployment guide are committed under `supabase/templates/`. Production email delivery and callback acceptance remain unverified because the live Supabase Auth templates, redirect allowlist, and SMTP configuration have not been changed.
**Scope:** Android Supabase Auth account recovery. This is separate from Laravel Sanctum password change and token revocation.

## 1. Current implementation

- Android sends password-recovery requests directly to Supabase Auth `POST /auth/v1/recover`; it does not route recovery through the Laravel Sanctum password-change endpoint.
- The request uses the configured `tacresq://auth/callback` redirect and a neutral response that does not disclose whether an account exists.
- The app accepts only the exact TACResQ callback URI with exactly two query parameters: `type=recovery` and one `token_hash`. Duplicate, extra, malformed, wrong-type, or access-token parameters are rejected.
- The token hash is submitted to Supabase Auth `POST /auth/v1/verify`. The app does not treat a deep link itself as authentication and never accepts an access token from a query parameter or fragment.
- A verified recovery access token is stored separately from the normal app session, encrypted with the existing Android Keystore AES-GCM key, and expires according to the provider's `expires_in` response.
- The new password is sent to Supabase Auth `PUT /auth/v1/user` with only that verified recovery bearer token. The flow does not create a normal signed-in app session; after success, the user returns to sign-in.
- The recovery UI checks password confirmation and uses the existing breached-password checker. The email request has a local cooldown and provider throttling is surfaced without revealing account existence.
- A recovery callback received while a normal app session is active first signs out that local session. Recovery credentials are never added to normal navigation state or logs.
- The old "not connected" dialog has been replaced with the recovery request, link-verification, password-update, and completion states.

## 2. Provider behavior and constraints

Supabase password recovery has two distinct operations:

1. Request a recovery email with the user's email address and a configured redirect URL.
2. Validate the email proof, establish a recovery session, and submit an authenticated password update.

Supabase's reset request is designed not to disclose whether an email belongs to an account. The app shows the same neutral message for existing and unknown accounts. Do not add client-side account-existence checks or distinguish provider responses in the UI.

This implementation selects the token-hash proof flow rather than PKCE. The app expects the email link to deliver `token_hash` and `type=recovery` as query parameters, then redeems that one-time proof through the Auth verify endpoint. The default email confirmation template may instead verify the token and redirect with access-token fragments; that format is intentionally not accepted by the app.

The default Supabase email sender is best-effort and rate-limited. An HTTP success response from the recovery endpoint is not proof that an email was delivered.

## 3. Required Supabase configuration

The shared Supabase Auth recovery template at `supabase/templates/recovery.html` links directly to the one-time token hash and requested redirect URL. Its critical link is:

```html
<h2>Reset your TACResQ password</h2>
<p>Use this one-time link to choose a new password:</p>
<p><a href="{{ .RedirectTo }}?type=recovery&amp;token_hash={{ .TokenHash }}">Reset password</a></p>
```

The Android request sends `redirect_to=tacresq://auth/callback`. Add that exact URI to the Supabase Auth redirect allowlist. Do not use broad wildcard redirects.

**Configuration status:** The template files are committed in the repository, but the connected Supabase tools do not expose Auth email-template or redirect-allowlist mutation. No live Auth settings, email templates, SMTP settings, or production allowlists have been changed. Apply the steps in `supabase/templates/README.md` before production rollout.

## 4. Security and rollout gates

1. Verify the recovery email template uses `{{ .RedirectTo }}`, `{{ .TokenHash }}`, and `type=recovery`, and does not send access tokens in URL fragments.
2. Verify the exact callback URI is allowed in Supabase Auth; reject broad wildcards.
3. Verify SMTP/provider delivery with real recipient mailboxes. Do not promise delivery based only on HTTP 200.
4. Test the full round trip on a physical Android device using the intended release build.
5. The current callback uses a custom URI scheme. A different installed app may register the same scheme and intercept the one-time proof. For broad production deployment, prefer a verified HTTPS Android App Link with a matching asset-links file and the actual release-signing certificate fingerprint. Release signing is not currently configured in CI, so this verification is still outstanding.
6. Verify Supabase's actual session-revocation behavior after password change. This implementation clears its local recovery session and requires a normal sign-in; it does not claim to revoke other devices' sessions.
7. Do not call the feature production-ready until the email template, allowlist, SMTP, callback ownership, and full device round-trip have all been verified.

## 5. Automated coverage in the branch

- Callback tests verify the exact scheme/host/path, reject malformed URIs, ignore access-token fragments, and reject wrong-purpose, duplicate, extra, or malformed recovery query parameters.
- MockWebServer tests verify the request, token-hash verification, and authenticated password-update REST calls.
- The source contract verifies that the recovery token remains separate from the normal app session, is encrypted with Android Keystore, expires and clears, and is not accepted from arbitrary access-token URL parameters.
- CI runs the recovery source contract alongside Android source checks, Gradle builds, JVM tests, instrumentation-test compilation, and lint.

## 6. Manual provider/device test matrix still required

- Existing and unknown email addresses produce the same user-facing response.
- The configured provider actually sends the recovery email to a real mailbox.
- The email link opens the intended TACResQ app on a physical device.
- A valid token hash establishes the recovery session; expired, replayed, wrong-purpose, and already-consumed proofs fail closed.
- Signup confirmation remains distinct from password recovery.
- A weak or breached password is rejected; mismatch does not send a request.
- A failed password update does not report success; expired recovery credentials return the user to request a new link.
- The resulting normal sign-in works with the new password.
- Verify whether other active Supabase sessions are revoked or remain active after the password change.

## 7. References

- Supabase password-based Auth and password recovery: https://supabase.com/docs/guides/auth/passwords
- Supabase Kotlin reset-password request: https://supabase.com/docs/reference/kotlin/auth-resetpasswordforemail
- Supabase Kotlin Auth API reference: https://supabase.com/docs/reference/kotlin/v2
- Supabase native mobile deep linking: https://supabase.com/docs/guides/auth/native-mobile-deep-linking
- Supabase PKCE flow: https://supabase.com/docs/guides/auth/sessions/pkce-flow
