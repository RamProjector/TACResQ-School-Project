#!/usr/bin/env python3
"""Ensure the device verifier delegates authenticated claims to its tested validator."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "supabase/functions/tacresq-device-verifier/index.ts").read_text()
assert 'from "../_shared/device_verifier_jwt.mjs"' in source
verified = source.split("async function verifiedClaims", 1)[1].split("// postgres.js", 1)[0]
assert "authClient.auth.getClaims(match[1])" in verified
assert "validateDeviceVerifierClaims(data.claims, supabaseUrl, undefined, configuredAuthIssuer)" in verified
assert 'Deno.env.get("TACRESQ_DEVICE_VERIFIER_AUTH_ISSUER")' in source
assert 'if (!verified) throw new Error("unauthorized")' in verified

print("Device verifier delegates verified project-bound claims to the tested JWT validator.")
