from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
gate = (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text(encoding="utf-8")

assert "async function handleSignOut()" in gate
sign_out = gate.split("async function handleSignOut()", 1)[1].split("async function verifyCode", 1)[0]
assert "onSignOut();" in sign_out
assert "auth.mfa.unenroll(" not in gate, "The sign-in gate must not mutate authenticator factors."
assert "cancelEnrollment" not in gate, "Factor enrollment and cancellation belong to the account Settings control."
assert 'onClick={() => { void handleSignOut(); }} disabled={busy}' in gate

print("Admin MFA gate sign-out is side-effect-free: passed")
