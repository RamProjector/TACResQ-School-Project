#!/usr/bin/env python3
"""Ensure the device verifier validates project-specific JWT issuer and audience."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "supabase/functions/tacresq-device-verifier/index.ts").read_text()
claims = source.split("type Claims =", 1)[1].split(";", 1)[0]
assert "iss?: unknown" in claims
assert "aud?: unknown" in claims

verified = source.split("async function verifiedClaims", 1)[1].split("// postgres.js", 1)[0]
for marker in (
    "authClient.auth.getClaims(match[1])",
    'new URL("/auth/v1", supabaseUrl).toString()',
    "claims.iss !== expectedIssuer",
    'audience === "authenticated"',
    'audience.includes("authenticated")',
    'claims.role !== "authenticated"',
    "claims.exp <= Math.floor(Date.now() / 1000)",
    "claims.session_id",
):
    assert marker in verified, f"Device verifier JWT validation omits {marker}"

print("Device verifier project-specific JWT issuer, audience, role, expiry, and session claims contract passed.")
