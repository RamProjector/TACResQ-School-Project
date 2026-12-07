#!/usr/bin/env python3
"""Static contract for Supabase Admin Portal password recovery and rate-limit UX."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
APP = (ROOT / "backend/web/src/App.tsx").read_text(encoding="utf-8")
HOME = (ROOT / "backend/web/src/pages/Home.tsx").read_text(encoding="utf-8")
assert 'import "./PortalVisualFoundation.css";' in HOME
SECURITY = (ROOT / "backend/web/src/pages/AdminSecurityWorkspace.tsx").read_text(encoding="utf-8")
TECHNICAL = (ROOT / "docs/admin-portal-technical-status.md").read_text(encoding="utf-8")
RECOVERY_DOC = (ROOT / "docs/security/admin-portal-supabase-auth-recovery.md").read_text(encoding="utf-8")
LOGIN_CSS = (ROOT / "backend/web/src/index.css").read_text(encoding="utf-8")
assert 'event === "PASSWORD_RECOVERY"' in APP
assert 'passwordRecovery={passwordRecovery}' in APP
assert 'const isLegacyPkceRecoveryCallback = callbackParams.get("auth") === "recovery"' in APP
assert 'const hasTokenHashRecoveryIntent = callbackParams.get("type") === "recovery"' in APP
assert 'client.auth.verifyOtp({ token_hash: recoveryTokenHash, type: "recovery" })' in APP
assert "isValidTokenHashRecoveryCallback" in APP
assert 'const hasLegacyRecoveryProof =' in APP
assert 'callbackParams.has("code")' in APP
assert 'event === "SIGNED_OUT"' in APP
assert 'event === "SIGNED_IN" && !isRecoveryCallback' in APP
assert 'recoveryLinkInvalid={recoveryLinkInvalid}' in APP
assert 'if (isLegacyPkceRecoveryCallback && !data.session)' in APP
assert 'clearRecoveryCallbackUrl();' in APP
assert 'event === "SIGNED_OUT" || event === "SIGNED_IN"' not in APP
assert 'resetPasswordForEmail(email.trim(), { redirectTo })' in HOME
assert 'const ADMIN_PORTAL_RECOVERY_REDIRECT_URL = "https://tacresq-school-project.onrender.com/admin/"' in HOME
assert 'const redirectTo = ADMIN_PORTAL_RECOVERY_REDIRECT_URL' in HOME
assert 'window.location.origin' not in HOME
assert 'updateUser({ password })' in HOME
assert "The recovery link may have expired or is no longer valid" in HOME
assert "This password-reset link is invalid or expired" in HOME
assert "recoveryLinkInvalid={recoveryLinkInvalid}" in HOME
assert 'window.history.replaceState(window.history.state' in HOME
assert 'password.length < 12 || password.length > 72' in HOME
assert 'password !== confirmation' in HOME
assert 'isAuthRateLimitError(resetError)' in HOME
assert 'getSupabase().auth.signInWithPassword({ email: email.trim(), password })' in HOME
assert 'isAuthRateLimitError(authError)' in HOME
assert "only a recognized rate-limit response receives specific wait-and-retry guidance" in RECOVERY_DOC
assert "status is 429 or its error code or message identifies a rate limit" in RECOVERY_DOC
assert 'Retry-After' not in HOME
assert 'Account-level failed-password lockout' in TECHNICAL
assert 'No additional per-account failed-password lockout' in TECHNICAL
assert 'server-enforced Render Supabase login proxy' not in TECHNICAL
assert 'fetch("/api/supabase/auth/login"' not in HOME
assert 'getSupabase().auth.setSession({' not in HOME
assert 'parseRetryAfterSeconds' not in HOME
assert 'retryAfterSeconds' not in HOME
assert 'setPassword("");\n        setShowPassword(false);' in HOME

assert 'disabled={submitting}' in HOME

assert 'catch {\n      setError("Sign-in could not be completed. Check your connection and try again.");' in HOME
assert "catch {\n      setError(\"We couldn't send the recovery request right now. Please try again later.\");" in HOME
assert 'Eye, EyeOff' in HOME
assert 'auth-password-control' in HOME
assert "aria-pressed" not in HOME
assert 'aria-controls="password"' in HOME
assert 'aria-controls="new-password"' in HOME
assert 'aria-controls="confirm-password"' in HOME

assert 'setPassword("");\n      setConfirmation("");' in HOME
assert 'aria-busy={submitting}' in HOME
assert 'If an account matches that email address' in HOME
assert 'Supabase Auth has temporarily limited sign-in requests from this network' in HOME
assert 'Supabase Auth has temporarily limited recovery emails' in HOME
assert 'Forgot password?' in HOME

assert 'Authentication → Rate Limits' not in SECURITY
assert 'Supabase provider rate limits' in TECHNICAL

assert 'login-page--recovery' in LOGIN_CSS
assert 'inline-alert--success' in LOGIN_CSS
assert 'setTimeout(' not in HOME, "A client-side timer must not be presented as a security throttle."
print("PASS: Forgot-password requests use Supabase Auth and the canonical HTTPS admin recovery URL.")
print("PASS: Recovery callbacks require callback proof, reject invalid/expired links, and clear stale recovery URL state.")
print("PASS: PASSWORD_RECOVERY sessions can set a confirmed 12–72 character password.")
print("PASS: Supabase 429 responses receive explicit retry guidance without fake client throttling.")
print("PASS: Reset responses avoid revealing whether an email has an account.")

MFA_GATE = (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text(encoding="utf-8")
TOTP_SETTINGS = (ROOT / "backend/web/src/components/AdminTotpSettings.tsx").read_text(encoding="utf-8")
assert "Do not silently enroll or delete factors during" in MFA_GATE
assert "return { state: \"ready\" };" in MFA_GATE
assert "AdminTotpSettings" in SECURITY and "AdminSecurityStatus" in SECURITY and "AdminPasskeys" in SECURITY and "AdminPasswordSettings" in SECURITY
assert 'role="switch"' in TOTP_SETTINGS
assert 'auth.mfa.enroll({' in TOTP_SETTINGS
assert 'factorType: "totp"' in TOTP_SETTINGS
assert "auth.mfa.challengeAndVerify" in TOTP_SETTINGS
assert "auth.mfa.unenroll" in TOTP_SETTINGS
assert 'currentLevel !== "aal2"' in TOTP_SETTINGS
assert 'await auth.signOut({ scope: "global" })' in TOTP_SETTINGS
assert 'admin-totp-toggle' in TOTP_SETTINGS and 'aria-describedby="admin-totp-state"' in TOTP_SETTINGS
assert '<span>Administrator TOTP</span>' in TOTP_SETTINGS
assert 'Starting setup…' in TOTP_SETTINGS and 'role="status"' in TOTP_SETTINGS
assert 'className="mfa-code-input"' in MFA_GATE
assert 'disabled={busy} onChange=' in MFA_GATE
assert 'required readOnly={busy}' in MFA_GATE
assert 'ref={codeInputRef}' in MFA_GATE and 'requestAnimationFrame(() => codeInputRef.current?.focus())' in MFA_GATE
assert 'setCode("");\n      setError(safeMfaVerificationError(cause));' in MFA_GATE
assert 'setFactorId(event.target.value); setCode(""); setError(null);' in MFA_GATE
print("PASS: Admin TOTP can be explicitly enabled/disabled from Security → Account protection with verified enrollment and AAL2-gated removal.")

assert 'autoCapitalize="off" autoCorrect="off" spellCheck={false}' in HOME
assert HOME.count('disabled={submitting}') >= 9, "Login and recovery fields/actions must not remain editable during an Auth request."
assert 'aria-describedby="recovery-password-policy"' in HOME
assert 'id="recovery-password-policy"' in HOME
assert HOME.count('disabled={submitting}') >= 9
assert '.login-form input:disabled' in LOGIN_CSS
assert '.auth-password-toggle:disabled' in LOGIN_CSS
