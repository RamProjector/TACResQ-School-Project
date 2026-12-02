#!/usr/bin/env python3
"""Static contract for Supabase Admin Portal password recovery and rate-limit UX."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
APP = (ROOT / "backend/web/src/App.tsx").read_text(encoding="utf-8")
HOME = (ROOT / "backend/web/src/pages/Home.tsx").read_text(encoding="utf-8")
SETTINGS = (ROOT / "backend/web/src/pages/AdminSettingsWorkspace.tsx").read_text(encoding="utf-8")
LOGIN_CSS = (ROOT / "backend/web/src/index.css").read_text(encoding="utf-8")
assert 'event === "PASSWORD_RECOVERY"' in APP
assert 'passwordRecovery={passwordRecovery}' in APP
assert 'resetPasswordForEmail(email.trim(), { redirectTo })' in HOME
assert 'new URL("/?auth=recovery", window.location.origin)' in HOME
assert 'updateUser({ password })' in HOME
assert "The recovery link may have expired or is no longer valid" in HOME
assert 'password.length < 12 || password.length > 72' in HOME
assert 'password !== confirmation' in HOME
assert 'authErrorStatus(authError) === 429' in HOME
assert 'authErrorStatus(resetError) === 429' in HOME
assert 'If an account matches that email address' in HOME
assert 'Too many sign-in requests were received' in HOME
assert 'Forgot password?' in HOME
assert 'No additional per-account failed-password lockout' in SETTINGS
assert 'Authentication → Rate Limits' in SETTINGS
assert 'login-page--recovery' in LOGIN_CSS
assert 'inline-alert--success' in LOGIN_CSS
assert 'setTimeout(' not in HOME, "A client-side timer must not be presented as a security throttle."
print("PASS: Forgot-password requests use Supabase Auth and a same-origin recovery redirect.")
print("PASS: PASSWORD_RECOVERY sessions can set a confirmed 12–72 character password.")
print("PASS: Supabase 429 responses receive explicit retry guidance without fake client throttling.")
print("PASS: Reset responses avoid revealing whether an email has an account.")
