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

# The bounded request reader must release its stream lock on normal completion,
# overflow, and read failure; a broken client stream must not retain resources.
bounded_reader = source.split("async function readJsonBounded", 1)[1].split("async function verifiedClaims", 1)[0]
assert "const reader = request.body.getReader();" in bounded_reader
assert "size += value.byteLength;" in bounded_reader
assert "if (size > MAX_BODY_BYTES)" in bounded_reader
assert 'await reader.cancel("Request body exceeds the permitted size.")' in bounded_reader
assert 'await reader.cancel("Request body stream could not be read.")' in bounded_reader
assert "finally {\n    reader.releaseLock();\n  }" in bounded_reader

print("Device verifier delegates verified project-bound claims to the tested JWT validator.")

# The Edge Function must implement every Play Integrity SQL adapter it calls.
for token in (
    "async function issueIntegrityChallenge(",
    "private.device_verifier_issue_integrity_challenge(",
    "async function getIntegrityChallenge(",
    "private.device_verifier_get_integrity_challenge(",
    "async function completeIntegrityCheck(",
    "private.device_verifier_complete_integrity_check(",
):
    assert token in source, f"missing Play Integrity Edge Function adapter: {token}"

# Device-verifier event writes use a direct PostgreSQL login rather than
# PostgREST. Carry validated W3C traceparent into a transaction-local
# request.headers setting so the existing DB trigger can stamp trace_id.
assert "function traceparentForRequest(request: Request): string | null" in source
assert "const traceparent = traceparentForRequest(request);" in source
assert source.count("set_config('request.headers'") == 3
for token in (
    "payload, traceparent)",
    "verdict.requestTimestamp,\n        traceparent,",
    "context.challenge_id,\n        traceparent,",
    "context.challenge_id,\n          traceparent,",
):
    assert token in source, f"missing device-verifier trace propagation: {token}"
assert source.count("async function recordFailedProof(") == 1
assert source.count("traceparent: string | null") == 3