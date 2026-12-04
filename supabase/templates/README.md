# TACResQ Supabase Auth email templates

This directory contains copy-ready HTML templates for Supabase Auth. They change email presentation only; Supabase remains responsible for generating, expiring, and verifying every authentication proof.

## Template mapping

| Supabase Auth template | Repository file | Link / proof behavior |
| --- | --- | --- |
| Confirm signup | `confirmation.html` | Uses Supabase's `{{ .ConfirmationURL }}` |
| Invite user | `invite.html` | Uses Supabase's `{{ .ConfirmationURL }}` |
| Magic link | `magic-link.html` | Uses Supabase's `{{ .ConfirmationURL }}` |
| Change email address | `email-change.html` | Uses Supabase's `{{ .ConfirmationURL }}` |
| Reset password | `recovery.html` | Uses `{{ .RedirectTo }}`, `{{ .TokenHash }}`, and `type=recovery` |
| Reauthentication | `reauthentication.html` | Displays Supabase's one-time `{{ .Token }}` code |

## Security notification templates

| Supabase security notification | Repository file | Variables |
| --- | --- | --- |
| Password changed | `password-changed-notification.html` | — |
| Email address changed | `email-changed-notification.html` | `{{ .OldEmail }}`, `{{ .Email }}` |
| Phone number changed | `phone-changed-notification.html` | `{{ .OldPhone }}`, `{{ .Phone }}` |
| MFA factor enrolled | `mfa-factor-enrolled-notification.html` | `{{ .FactorType }}` |
| MFA factor unenrolled | `mfa-factor-unenrolled-notification.html` | `{{ .FactorType }}` |
| Sign-in identity linked | `identity-linked-notification.html` | `{{ .Provider }}`, `{{ .Email }}` |
| Sign-in identity unlinked | `identity-unlinked-notification.html` | `{{ .Provider }}`, `{{ .Email }}` |

Security notifications are separate from authentication emails. Supabase sends them only when the matching project-level notification toggle is enabled. Review the organization's desired alert policy first, then enable the relevant events under **Authentication → Email Templates → Security Notifications**. These files do not enable notification delivery by themselves.

The recovery template is deliberately different from the default `{{ .ConfirmationURL }}` link. TACResQ Android validates the exact `tacresq://auth/callback?type=recovery&token_hash=…` shape and redeems the one-time proof through Supabase Auth. The Admin portal now redeems the same proof using `supabase.auth.verifyOtp({ token_hash, type: "recovery" })` before showing the password-update form. Neither client treats a token hash as an access token.

## Recommended email subjects

Set the matching subject in Supabase alongside each HTML body.

| Template | Suggested subject |
| --- | --- |
| Confirm signup | `Confirm your TACResQ email address` |
| Invite user | `You are invited to TACResQ` |
| Magic link | `Your TACResQ sign-in link` |
| Change email | `Confirm your TACResQ email change` |
| Reset password | `Reset your TACResQ password` |
| Reauthentication | `{{ .Token }} is your TACResQ verification code` |
| Password changed | `Your TACResQ password was changed` |
| Email address changed | `Your TACResQ email address was changed` |
| Phone number changed | `Your TACResQ phone number was changed` |
| MFA factor enrolled | `A TACResQ verification method was added` |
| MFA factor unenrolled | `A TACResQ verification method was removed` |
| Sign-in identity linked | `A sign-in method was linked to TACResQ` |
| Sign-in identity unlinked | `A sign-in method was removed from TACResQ` |

## Supabase Dashboard configuration

No production Supabase Auth setting is changed by committing these files. Apply the following settings manually after reviewing the deployment:

1. Open **Authentication → URL Configuration**.
2. Set the Site URL to the canonical Admin portal origin: `https://tacresq-school-project.onrender.com/admin/`.
3. Add these exact redirect URLs:
   - `https://tacresq-school-project.onrender.com/admin/`
   - `tacresq://auth/callback`
4. Do not add broad wildcard redirects. Keep any existing, independently required callback URLs only after confirming their owners and use.
5. Open **Authentication → Email Templates** and paste each corresponding file into its named template. Save the Reset Password template last, after the Admin portal token-hash callback build is deployed.
6. Paste the seven security notification files into their matching notification templates. Set a clear subject for each and enable only the notification types approved by the organization.
7. Open **Project Settings → Authentication → SMTP Settings** (the dashboard label may vary) and configure a production SMTP provider. Use a sender address on a domain verified with that provider; keep SMTP credentials in the Supabase dashboard/provider secret store, never in this repository or browser bundle.
8. Set the sender name to `TACResQ` and use the verified sender address approved by the organization. Disable provider click-tracking/link rewriting for authentication emails so it does not replace or mutate Supabase verification links.

A provider such as Resend can supply SMTP delivery, but the provider account, verified sending domain, DNS records, sending limits, and credentials must be owned and configured by the project operator. Do not assume that a successful Supabase API response proves inbox delivery.

## Guarded Management API deployment

The hosted Supabase Management API also supports updating Auth mailer settings. The repository includes a guarded script for that API:

```sh
# Preview the 13 template files and exact Auth config keys; this is the default.
python3 tools/apply_supabase_auth_email_templates.py --project-ref kttguamhznoflzagfutr

# Only after the Admin callback is deployed and production rollout is approved:
export SUPABASE_ACCESS_TOKEN='your Supabase Personal Access Token'
python3 tools/apply_supabase_auth_email_templates.py --project-ref kttguamhznoflzagfutr --apply
unset SUPABASE_ACCESS_TOKEN
```

The script is restricted to the TACResQ project reference shown above. The token must be supplied through the environment, never committed or passed as a command-line argument. The script PATCHes only template subject/content fields. It deliberately does not change SMTP credentials, redirect allowlists, or security-notification enable flags. The default invocation is a dry run and makes no network request.

## Rollout order

1. Deploy the Admin portal change that accepts and redeems the recovery token hash.
2. Add the exact HTTPS and Android redirect URLs in Supabase Auth.
3. Configure verified SMTP and send a delivery test.
4. Install the matching template set, with the recovery template last.
5. Test a fresh recovery request from the Android app and the Admin portal separately.
6. Verify expiry, replay rejection, malformed callback rejection, password update, and subsequent normal sign-in.
7. Confirm signup confirmation, invitations, magic links, email changes, and reauthentication independently.

Do not enable the recovery template in production until both client builds that need it are deployed and the callback URLs are allowlisted. During rollout, a recovery email generated before the template switch can still use the previous format; request a fresh email for every test.

## Security notes

- Never put access tokens, refresh tokens, service-role keys, or SMTP credentials in an email template.
- Keep the recovery proof one-time and purpose-bound with `type=recovery`.
- The Admin portal removes callback query parameters and fragments from browser history after redemption.
- Do not log the token hash, OTP, or complete callback URL.
- A custom sender domain improves deliverability and identity; it does not replace SPF, DKIM, DMARC, rate limits, redirect allowlists, or Supabase Auth verification.
- These templates use inline styles and no external scripts, fonts, or stylesheets. The only remote asset is the existing public TACResQ app icon at `https://tacresq-school-project.onrender.com/admin/tacresq-app-icon-192.png`; the adjacent text wordmark remains visible when email clients block images.
