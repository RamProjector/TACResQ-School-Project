import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { readFile } from "node:fs/promises";
import { webcrypto } from "node:crypto";
import { buildDeviceProofMessage, encodeBase64Url } from "../supabase/functions/_shared/device_proof_crypto.mjs";

const encoder = new TextEncoder();
const envPath = process.argv[2];
const edgeEnvPath = process.argv[3];
if (!envPath || !edgeEnvPath) throw new Error("Usage: node tools/test_device_verifier_local.mjs <supabase-status-env-file> <edge-env-file>");
const env = {};
for (const line of (await readFile(envPath, "utf8")).split(/\r?\n/)) {
  const match = /^([A-Z0-9_]+)=(.*)$/.exec(line.trim());
  if (!match) continue;
  const raw = match[2];
  env[match[1]] = raw.startsWith("'") && raw.endsWith("'")
    ? raw.slice(1, -1).replaceAll("'\\''", "'")
    : raw.startsWith('"') && raw.endsWith('"') ? raw.slice(1, -1) : raw;
}
const api = env.API_URL?.replace(/\/$/, "");
const anon = env.ANON_KEY;
const service = env.SERVICE_ROLE_KEY;
const dbUrl = env.DB_URL;
if (!api?.startsWith("http://127.0.0.1:") || !anon || !service || !dbUrl?.includes("127.0.0.1")) {
  throw new Error("Refusing device verifier integration test outside the disposable loopback Supabase stack");
}
const endpoint = `${api}/functions/v1/tacresq-device-verifier`;
const edgeEnv = {};
for (const line of (await readFile(edgeEnvPath, "utf8")).split(/\r?\n/)) {
  const match = /^([A-Z0-9_]+)=(.*)$/.exec(line.trim());
  if (match) edgeEnv[match[1]] = match[2];
}
const verifierDbUrl = edgeEnv.TACRESQ_DEVICE_VERIFIER_DATABASE_URL;
const verifierConnection = verifierDbUrl ? new URL(verifierDbUrl) : null;
if (verifierConnection?.username !== "tacresq_device_verifier"
    || verifierConnection.hostname !== "host.docker.internal") {
  throw new Error("Refusing to test a verifier database connection outside the dedicated local login");
}
const verifierHostConnection = new URL(verifierDbUrl);
verifierHostConnection.hostname = "127.0.0.1";
const verifierHostDbUrl = verifierHostConnection.toString();
const authHeaders = { apikey: anon, "Content-Type": "application/json" };
const adminHeaders = { apikey: service, Authorization: `Bearer ${service}`, "Content-Type": "application/json" };
const createdUsers = [];

async function request(url, { method = "GET", headers = {}, body } = {}) {
  const response = await fetch(url, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { /* Keep malformed response as null. */ }
  return { status: response.status, data };
}
async function createUser(label) {
  const email = `tacresq-device-${label}-${crypto.randomUUID()}@example.invalid`;
  const password = `${crypto.randomUUID()}Aa1!`;
  const created = await request(`${api}/auth/v1/admin/users`, {
    method: "POST", headers: adminHeaders,
    body: { email, password, email_confirm: true, user_metadata: { name: `Device Proof ${label}`, phone: "+63917000000" } },
  });
  assert.ok([200, 201].includes(created.status) && created.data?.id, `synthetic Auth user creation failed: HTTP ${created.status}`);
  const signedIn = await request(`${api}/auth/v1/token?grant_type=password`, {
    method: "POST", headers: authHeaders, body: { email, password },
  });
  assert.equal(signedIn.status, 200, "synthetic Auth sign-in failed");
  const token = signedIn.data.access_token;
  const claims = JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString("utf8"));
  assert.equal(claims.sub, created.data.id);
  assert.ok(claims.session_id);
  const user = { id: created.data.id, email, password, token, sessionId: claims.session_id, refreshToken: signedIn.data.refresh_token };
  createdUsers.push(user);
  return user;
}
async function createAdditionalSession(user) {
  const signedIn = await request(`${api}/auth/v1/token?grant_type=password`, {
    method: "POST", headers: authHeaders, body: { email: user.email, password: user.password },
  });
  assert.equal(signedIn.status, 200, "additional synthetic Auth sign-in failed");
  const claims = JSON.parse(Buffer.from(signedIn.data.access_token.split(".")[1], "base64url").toString("utf8"));
  assert.equal(claims.sub, user.id);
  assert.notEqual(claims.session_id, user.sessionId);
  return { ...user, token: signedIn.data.access_token, sessionId: claims.session_id, refreshToken: signedIn.data.refresh_token };
}
async function invoke(user, body, extraHeaders = {}) {
  return request(endpoint, {
    method: "POST",
    headers: { ...authHeaders, Authorization: `Bearer ${user.token}`, ...extraHeaders },
    body,
  });
}

async function rpc(user, name, body) {
  return request(`${api}/rest/v1/rpc/${name}`, {
    method: "POST",
    headers: { ...authHeaders, Authorization: `Bearer ${user.token}` },
    body,
  });
}
function assertBoundDeviceCheckpointAccepts(user, label) {
  const claims = JSON.stringify({
    sub: user.id, session_id: user.sessionId, role: "authenticated",
    aal: "aal1", amr: [{ method: "password" }],
  }).replaceAll("'", "''");
  const result = psql(`
    BEGIN;
    DO $test$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${claims}', true);
      PERFORM private.tacresq_require_bound_device_session();
    END;
    $test$;
    ROLLBACK;
    SELECT 'ok';
  `);
  assert.equal(result, "ok", `${label}: active device-bound session should be accepted`);
}

function assertBoundDeviceCheckpointRejects(user, label) {
  const claims = JSON.stringify({
    sub: user.id, session_id: user.sessionId, role: "authenticated",
    aal: "aal1", amr: [{ method: "password" }],
  }).replaceAll("'", "''");
  const result = psql(`
    BEGIN;
    DO $test$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${claims}', true);
      BEGIN
        PERFORM private.tacresq_require_bound_device_session();
        RAISE EXCEPTION 'expected bound-device denial for ${label}';
      EXCEPTION WHEN insufficient_privilege THEN
        NULL;
      END;
    END;
    $test$;
    ROLLBACK;
    SELECT 'ok';
  `);
  assert.equal(result, "ok", `${label}: revoked/stale device binding must be denied`);
}
function assertAdminMfaGuard(user, aal, method, shouldPass) {
  const claims = JSON.stringify({
    sub: user.id, session_id: user.sessionId, role: "authenticated",
    aal, amr: method ? [{ method }] : [{ method: "password" }],
  }).replaceAll("'", "''");
  const call = shouldPass
    ? "PERFORM public.device_security_admin_list_events(NULL, 50, 0);"
    : "BEGIN PERFORM public.device_security_admin_list_events(NULL, 50, 0); RAISE EXCEPTION 'unexpected Admin MFA acceptance'; EXCEPTION WHEN insufficient_privilege THEN NULL; END;";
  const result = psql(`
    BEGIN;
    DO $test$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${claims}', true);
      ${call}
    END;
    $test$;
    ROLLBACK;
    SELECT 'ok';
  `);
  assert.equal(result, "ok", `Admin MFA guard mismatch for aal=${aal}, amr=${method}`);
}
function psql(sql, url = dbUrl) {
  return execFileSync("psql", [url, "-X", "-v", "ON_ERROR_STOP=1", "-q", "-t", "-A", "-c", sql], {
    encoding: "utf8",
    env: { ...process.env, PGOPTIONS: "-c client_min_messages=warning" },
  }).trim();
}

function verifierPsql(sql) {
  return psql(sql, verifierHostDbUrl);
}

async function playIntegrityRequestHash(challenge, sessionId) {
  const canonical = [
    "TACRESQ-PLAY-INTEGRITY",
    "v1",
    challenge.challenge_id.toLowerCase(),
    challenge.challenge,
    String(challenge.profile_id),
    sessionId.toLowerCase(),
    challenge.device_uid.toLowerCase(),
  ].join("\n");
  const digest = new Uint8Array(await webcrypto.subtle.digest("SHA-256", Buffer.from(canonical, "utf8")));
  return Array.from(digest, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function assertRecentAuthWrapper(user, createdAtOffsetSeconds, sqlCall, shouldPass, label, sessionId = user.sessionId) {
  const claims = {
    sub: user.id,
    session_id: sessionId,
    role: "authenticated",
  };
  const serialized = JSON.stringify(claims).replaceAll("'", "''");
  const adjustSession = sessionId === user.sessionId
    ? `UPDATE auth.sessions
          SET created_at = clock_timestamp() + make_interval(secs => ${createdAtOffsetSeconds})
        WHERE id = '${sessionId}'::uuid AND user_id = '${user.id}'::uuid;`
    : "";
  const invocation = shouldPass
    ? `PERFORM ${sqlCall};`
    : `BEGIN
         PERFORM ${sqlCall};
         RAISE EXCEPTION 'expected recent-authentication denial for ${label}';
       EXCEPTION WHEN insufficient_privilege THEN
         NULL;
       END;`;
  const result = psql(`
    BEGIN;
    DO $test$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${serialized}', true);
      ${adjustSession}
      ${invocation}
    END;
    $test$;
    ROLLBACK;
    SELECT 'ok';
  `);
  assert.equal(result, "ok", `${label}: recent-authentication wrapper contract mismatch`);
}

function adminWebAuthnClaims(user) {
  return JSON.stringify({
    sub: user.id,
    session_id: user.sessionId,
    role: "authenticated",
    aal: "aal2",
    amr: [
      { method: "totp" },
      { method: "mfa/webauthn", timestamp: String(Math.floor(Date.now() / 1000)) },
    ],
  }).replaceAll("'", "''");
}

function assertAdminWebAuthnStepUpRequired(user, deviceId) {
  const claims = JSON.stringify({
    sub: user.id, session_id: user.sessionId, role: "authenticated",
    aal: "aal2", amr: [{ method: "totp" }],
  }).replaceAll("'", "''");
  const result = psql(`
    BEGIN;
    DO $test$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${claims}', true);
      BEGIN
        PERFORM public.api_admin_revoke_device_binding('${deviceId}'::uuid, 'Admin verified the registered device was lost');
        RAISE EXCEPTION 'expected WebAuthn step-up denial for TOTP-only Admin session';
      EXCEPTION WHEN insufficient_privilege THEN
        NULL;
      END;
    END;
    $test$;
    ROLLBACK;
    SELECT 'ok';
  `);
  assert.equal(result, "ok", "TOTP-only Admin session must not revoke a device without recent WebAuthn");
  assert.equal(psql(`SELECT trust_status FROM public.user_devices WHERE id='${deviceId}'::uuid`), "active",
    "WebAuthn step-up denial must leave the device unchanged");
}

function assertAdminRevokeReasonRejected(user, deviceId) {
  const claims = adminWebAuthnClaims(user);
  const result = psql(`
    BEGIN;
    DO $test$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${claims}', true);
      BEGIN
        PERFORM public.api_admin_revoke_device_binding('${deviceId}'::uuid, 'lost');
        RAISE EXCEPTION 'expected Admin reason validation to reject a short reason';
      EXCEPTION WHEN SQLSTATE '22023' THEN
        NULL;
      END;
    END;
    $test$;
    ROLLBACK;
    SELECT 'ok';
  `);
  assert.equal(result, "ok", "Admin device revocation must reject a reason shorter than 10 characters");
  assert.equal(psql(`SELECT trust_status FROM public.user_devices WHERE id='${deviceId}'::uuid`), "active",
    "invalid Admin reason must not mutate the device");
}

function adminRevokeDevice(user, deviceId, reason) {
  const claims = adminWebAuthnClaims(user);
  const result = psql(`
    BEGIN;
    DO $claims$
    BEGIN
      PERFORM set_config('request.jwt.claim.sub', '${user.id}', true);
      PERFORM set_config('request.jwt.claims', '${claims}', true);
    END;
    $claims$;
    SELECT public.api_admin_revoke_device_binding('${deviceId}'::uuid, '${reason.replaceAll("'", "''")}')::text;
    COMMIT;
  `);
  return JSON.parse(result);
}
function derInteger(input) {
  let first = 0;
  while (first < input.length - 1 && input[first] === 0) first++;
  let value = Buffer.from(input.subarray(first));
  if (value[0] & 0x80) value = Buffer.concat([Buffer.from([0]), value]);
  return Buffer.concat([Buffer.from([0x02, value.length]), value]);
}
function rawToDer(raw) {
  assert.equal(raw.length, 64);
  const r = derInteger(raw.subarray(0, 32));
  const s = derInteger(raw.subarray(32));
  const body = Buffer.concat([r, s]);
  return Buffer.concat([Buffer.from([0x30, body.length]), body]);
}
async function makeKeyPair() {
  return webcrypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
}
async function signedRequest(user, challenge, pair, publicKeySpkiBase64, overrides = {}) {
  const message = buildDeviceProofMessage({
    challengeId: challenge.challenge_id,
    purpose: challenge.purpose,
    profileId: String(challenge.profile_id),
    sessionId: user.sessionId,
    deviceUid: challenge.device_uid,
    challenge: challenge.challenge,
  });
  const signature = new Uint8Array(await webcrypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" }, pair.privateKey, encoder.encode(message),
  ));
  const payload = {
    action: "verify",
    challengeId: challenge.challenge_id,
    challenge: challenge.challenge,
    signatureDerBase64Url: encodeBase64Url(rawToDer(signature)),
    ...(challenge.purpose === "registration" ? { publicKeySpkiBase64 } : {}),
    deviceName: "CI test device",
    deviceModel: "Synthetic Android",
    appVersion: "0.0-test",
    ...overrides,
  };
  return { payload, message };
}
async function issue(user, purpose, deviceId = undefined) {
  const result = await invoke(user, { action: "issue", purpose, ...(deviceId ? { deviceId } : {}) });
  assert.equal(result.status, 200, `challenge issuance failed: HTTP ${result.status}: ${JSON.stringify(result.data)}`);
  assert.ok(result.data?.challenge_id && result.data?.challenge);
  assert.equal(Buffer.from(result.data.challenge, "base64url").length, 32);
  return result.data;
}
async function cleanup() {
  try {
    psql(`
      DROP TRIGGER IF EXISTS __device_verifier_fail_event ON public.device_security_events;
      DROP FUNCTION IF EXISTS public.__device_verifier_fail_event();
    `);
    if (createdUsers.length > 0) {
      const authIds = createdUsers.map((user) => `'${user.id}'::uuid`).join(", ");
      psql(`
        DELETE FROM public.device_integrity_checks
         WHERE profile_id IN (SELECT id FROM public.profiles WHERE auth_user_id IN (${authIds}));
        DELETE FROM public.device_security_events
         WHERE profile_id IN (SELECT id FROM public.profiles WHERE auth_user_id IN (${authIds}));
        DELETE FROM public.device_challenges
         WHERE profile_id IN (SELECT id FROM public.profiles WHERE auth_user_id IN (${authIds}));
        DELETE FROM public.device_sessions
         WHERE profile_id IN (SELECT id FROM public.profiles WHERE auth_user_id IN (${authIds}));
        DELETE FROM public.user_devices
         WHERE profile_id IN (SELECT id FROM public.profiles WHERE auth_user_id IN (${authIds}));
      `);
    }
  } catch { /* The disposable database may already be stopping. */ }
  for (const user of createdUsers) {
    try {
      await request(`${api}/auth/v1/admin/users/${user.id}`, {
        method: "DELETE", headers: adminHeaders,
      });
    } catch { /* Continue cleanup for remaining synthetic users. */ }
  }
}

try {
  const roleChecks = psql(`
    SELECT
      has_function_privilege('tacresq_device_verifier', 'private.device_verifier_issue_challenge(uuid,uuid,text,uuid)', 'EXECUTE')
      AND has_function_privilege('tacresq_device_verifier', 'private.device_verifier_get_challenge(uuid,uuid,uuid)', 'EXECUTE')
      AND has_function_privilege('tacresq_device_verifier', 'private.device_verifier_complete_challenge(uuid,uuid,uuid,text,text,text,text,text)', 'EXECUTE')
      AND has_function_privilege('tacresq_device_verifier', 'private.device_verifier_record_failure(uuid,uuid,uuid)', 'EXECUTE')
      AND NOT has_function_privilege('authenticated', 'private.device_verifier_record_failure(uuid,uuid,uuid)', 'EXECUTE')
      AND NOT has_function_privilege('service_role', 'private.device_verifier_record_failure(uuid,uuid,uuid)', 'EXECUTE')
      AND NOT has_table_privilege('tacresq_device_verifier', 'public.user_devices', 'SELECT')
      AND NOT has_table_privilege('tacresq_device_verifier', 'public.device_challenges', 'UPDATE')
  `);
  assert.equal(roleChecks, "t", "dedicated verifier role must have only private function execution");
  const verifierUrl = new URL(verifierDbUrl);
  const directHost = new URL(dbUrl).hostname;
  const directRead = await import("node:child_process").then(({ spawnSync }) =>
    spawnSync("psql", [
      "-h", directHost,
      "-p", verifierUrl.port || "5432",
      "-U", decodeURIComponent(verifierUrl.username),
      "-d", verifierUrl.pathname.slice(1),
      "-X", "-v", "ON_ERROR_STOP=1", "-q",
      "-c", "SELECT * FROM public.user_devices LIMIT 1",
    ], {
      encoding: "utf8",
      env: { ...process.env, PGPASSWORD: decodeURIComponent(verifierUrl.password) },
    })
  );
  assert.equal(directRead.error, undefined, "psql must run for the direct-table denial check");
  assert.notEqual(directRead.status, 0, "dedicated verifier login must not read registry tables directly");
  assert.match(directRead.stderr, /permission denied for table user_devices/i,
    "the verifier login must connect successfully and be denied specifically by table privileges");
  console.log("PASS: dedicated verifier login has narrow function execution and no direct registry table privileges");

  const alpha = await createUser("alpha");
  const bravo = await createUser("bravo");
  const alphaPair = await makeKeyPair();
  const alphaPublicKey = Buffer.from(await webcrypto.subtle.exportKey("spki", alphaPair.publicKey)).toString("base64");

  const alphaRegistration = await issue(alpha, "registration");
  const crossUser = await invoke(bravo, {
    action: "verify",
    challengeId: alphaRegistration.challenge_id,
    challenge: alphaRegistration.challenge,
    signatureDerBase64Url: "AA",
    publicKeySpkiBase64: alphaPublicKey,
  });
  assert.equal(crossUser.status, 400, "another Auth user must not retrieve or consume this challenge");
  const alphaSecondSession = await createAdditionalSession(alpha);
  assert.equal((await invoke(alphaSecondSession, {
    action: "verify",
    challengeId: alphaRegistration.challenge_id,
    challenge: alphaRegistration.challenge,
    signatureDerBase64Url: "AA",
    publicKeySpkiBase64: alphaPublicKey,
  })).status, 400, "another session belonging to the same Auth user must not retrieve this challenge");
  console.log("PASS: cross-user and cross-session challenge lookups are rejected");

  // A correctly signed but caller-substituted raw challenge must count as a
  // failed proof at the database hash boundary, while leaving room for retry.
  const alphaHashChallenge = await issue(alpha, "registration");
  const alphaSigned = await signedRequest(alpha, alphaHashChallenge, alphaPair, alphaPublicKey);
  const alteredChallenge = {
    ...alphaHashChallenge,
    challenge: encodeBase64Url(webcrypto.getRandomValues(new Uint8Array(32))),
  };
  const alteredChallengeProof = await signedRequest(alpha, alteredChallenge, alphaPair, alphaPublicKey);
  assert.equal((await invoke(alpha, alteredChallengeProof.payload)).status, 400,
    "a valid signature over a challenge not matching the stored hash must be rejected");
  const wrongPair = await makeKeyPair();
  const wrongKeyProof = await signedRequest(alpha, alphaHashChallenge, wrongPair, alphaPublicKey);
  assert.equal((await invoke(alpha, wrongKeyProof.payload)).status, 400, "signature from a different private key must be rejected");
  const registrationTraceparent = "00-11111111111111111111111111111111-2222222222222222-01";
  const registered = await invoke(alpha, alphaSigned.payload, { traceparent: registrationTraceparent });
  assert.equal(registered.status, 200, `valid registration proof failed: HTTP ${registered.status}`);
  assert.equal(registered.data.trust_status, "active");
  const alphaDeviceId = registered.data.device_id;
  const alphaDeviceUid = registered.data.device_uid;
  const registrationTraceId = psql(`
    SELECT coalesce(trace_id, '')
      FROM public.device_security_events
     WHERE device_id = '${alphaDeviceId}'::uuid
       AND event_type = 'registration_verified'
     ORDER BY created_at DESC, id DESC
     LIMIT 1
  `);
  assert.equal(registrationTraceId, "11111111111111111111111111111111",
    "the verifier must stamp the W3C trace ID onto the registration event");
  assert.equal((await invoke(bravo, {
    action: "issue", purpose: "session_proof", deviceId: alphaDeviceId,
  })).status, 400, "a different profile must not issue a challenge for this device");
  assert.equal((await invoke(alphaSecondSession, {
    action: "issue", purpose: "session_proof", deviceId: alphaDeviceId,
  })).status, 200, "a new session for the same profile may request a proof for its registered device");
  const integrityChallengeResponse = await invoke(alpha, {
    action: "issue_integrity_challenge",
    deviceId: alphaDeviceId,
  });
  assert.equal(integrityChallengeResponse.status, 200,
    `Play Integrity challenge adapter failed: HTTP ${integrityChallengeResponse.status}`);
  assert.equal(integrityChallengeResponse.data?.purpose, "integrity_check");
  assert.equal(integrityChallengeResponse.data?.device_id, alphaDeviceId);
  console.log("PASS: Play Integrity challenge action is wired to its protected database adapter");
  console.log("PASS: P-256 registration proof created one active device; foreign profiles cannot claim it");

  const replay = await invoke(alpha, alphaSigned.payload);
  assert.equal(replay.status, 400, "a consumed registration challenge must not be replayable");
  console.log("PASS: successful challenge cannot be replayed");
  console.log("PASS: challenge-hash mismatch and wrong-key signatures are counted; valid retry remains possible");

  const unavailableChallenge = await invoke(alphaSecondSession, {
    action: "verify",
    challengeId: "00000000-0000-4000-8000-000000000000",
    challenge: "AA",
    signatureDerBase64Url: "AA",
  });
  assert.equal(unavailableChallenge.status, 400,
    "an unknown or unavailable challenge must return a bounded proof rejection, not a server error");

  const alphaLockedChallenge = await issue(alphaSecondSession, "registration");
  const lockedProof = await signedRequest(alphaSecondSession, alphaLockedChallenge, alphaPair, alphaPublicKey);
  const invalidProof = { ...lockedProof.payload, signatureDerBase64Url: "AA" };
  const failureTraceparent = "00-33333333333333333333333333333333-4444444444444444-01";
  assert.equal((await invoke(alphaSecondSession, invalidProof, { traceparent: failureTraceparent })).status, 400, "first invalid signature should be counted");
  assert.equal((await invoke(alphaSecondSession, invalidProof)).status, 400, "second invalid signature should be counted");
  assert.equal((await invoke(alphaSecondSession, invalidProof)).status, 429, "third invalid signature must lock only this challenge");
  assert.equal((await invoke(alphaSecondSession, lockedProof.payload)).status, 400, "a challenge locked after three failures must reject a valid proof");
  const lockedState = JSON.parse(psql(`
    SELECT jsonb_build_object(
      'failed_attempts', c.failed_attempts,
      'consumed', c.consumed_at IS NOT NULL,
      'rejected_events', (
        SELECT count(*) FROM public.device_security_events e
         WHERE e.profile_id = c.profile_id
           AND e.auth_session_id = c.auth_session_id
           AND e.event_type = 'proof_rejected'
           AND e.details->>'challenge_id' = c.id::text
      ),
      'account_active', p.account_status = 'active'
    )::text
      FROM public.device_challenges c
      JOIN public.profiles p ON p.id = c.profile_id
     WHERE c.id = '${alphaLockedChallenge.challenge_id}'::uuid
  `));
  assert.equal(Number(lockedState.failed_attempts), 3, "database must persist exactly three failed attempts");
  assert.equal(lockedState.consumed, true, "third failure must consume the challenge");
  assert.equal(Number(lockedState.rejected_events), 3, "each failed proof must append one correlated event");
  const failureTraceId = psql(`
    SELECT coalesce(trace_id, '')
      FROM public.device_security_events
     WHERE device_id IS NULL
       AND event_type = 'proof_rejected'
       AND details->>'challenge_id' = '${alphaLockedChallenge.challenge_id}'::text
     ORDER BY created_at ASC, id ASC
     LIMIT 1
  `);
  assert.equal(failureTraceId, "33333333333333333333333333333333",
    "the verifier must stamp the W3C trace ID onto failed-proof events");
  assert.equal(lockedState.account_active, true, "challenge lockout must not suspend the account");
  console.log("PASS: three invalid signatures consume only the affected challenge and append correlated events without account lockout");

  const alphaSessionChallenge = await issue(alpha, "session_proof", alphaDeviceId);
  const alphaSessionProof = await signedRequest(alpha, alphaSessionChallenge, alphaPair, alphaPublicKey);
  const concurrent = await Promise.all([
    invoke(alpha, alphaSessionProof.payload),
    invoke(alpha, alphaSessionProof.payload),
  ]);
  assert.equal(concurrent.filter((item) => item.status === 200).length, 1, "exactly one concurrent proof must consume the challenge");
  assert.equal(concurrent.filter((item) => item.status === 400).length, 1, "the losing concurrent proof must be rejected");
  console.log("PASS: concurrent duplicate proofs have exactly one winner");

  // Exercise the Play Integrity database boundary as the dedicated verifier
  // login. The provider decode itself is covered by deterministic mock tests.
  const integrityChallenge = JSON.parse(verifierPsql(`
    SELECT private.device_verifier_issue_integrity_challenge(
      '${alpha.id}'::uuid, '${alpha.sessionId}'::uuid, '${alphaDeviceId}'::uuid
    )::text
  `));
  assert.equal(integrityChallenge.purpose, "integrity_check");
  assert.equal(integrityChallenge.device_id, alphaDeviceId);
  const integrityHash = await playIntegrityRequestHash(integrityChallenge, alpha.sessionId);
  const integrityTimestamp = new Date().toISOString();
  const integrityResult = JSON.parse(verifierPsql(`
    SELECT private.device_verifier_complete_integrity_check(
      '${alpha.id}'::uuid,
      '${alpha.sessionId}'::uuid,
      '${integrityChallenge.challenge_id}'::uuid,
      '${integrityChallenge.challenge}',
      '${integrityHash}',
      true,
      true,
      '${integrityTimestamp}'::timestamptz
    )::text
  `));
  assert.equal(integrityResult.verdict, "pass");
  assert.equal(integrityResult.device_id, alphaDeviceId);
  const persistedIntegrity = JSON.parse(psql(`
    SELECT jsonb_build_object(
      'provider', provider,
      'verdict', verdict,
      'app_recognized', app_recognized,
      'device_integrity', device_integrity
    )::text
    FROM public.device_integrity_checks
    WHERE id = ${integrityResult.integrity_check_id}
  `));
  assert.deepEqual(persistedIntegrity, {
    provider: "play_integrity",
    verdict: "pass",
    app_recognized: true,
    device_integrity: true,
  });
  let replayRejected = false;
  try {
    verifierPsql(`
      SELECT private.device_verifier_complete_integrity_check(
        '${alpha.id}'::uuid, '${alpha.sessionId}'::uuid,
        '${integrityChallenge.challenge_id}'::uuid,
        '${integrityChallenge.challenge}', '${integrityHash}',
        true, true, '${integrityTimestamp}'::timestamptz
      )
    `);
  } catch {
    replayRejected = true;
  }
  assert.equal(replayRejected, true, "a consumed Play Integrity challenge must not be reusable");

  const failedIntegrityChallenge = JSON.parse(verifierPsql(`
    SELECT private.device_verifier_issue_integrity_challenge(
      '${alpha.id}'::uuid, '${alpha.sessionId}'::uuid, '${alphaDeviceId}'::uuid
    )::text
  `));
  const failedIntegrityHash = await playIntegrityRequestHash(failedIntegrityChallenge, alpha.sessionId);
  const failedIntegrity = JSON.parse(verifierPsql(`
    SELECT private.device_verifier_complete_integrity_check(
      '${alpha.id}'::uuid,
      '${alpha.sessionId}'::uuid,
      '${failedIntegrityChallenge.challenge_id}'::uuid,
      '${failedIntegrityChallenge.challenge}',
      '${failedIntegrityHash}',
      false,
      false,
      clock_timestamp()
    )::text
  `));
  assert.equal(failedIntegrity.verdict, "fail");
  assert.equal(psql(`
    SELECT count(*) FROM public.device_security_events
    WHERE device_id = '${alphaDeviceId}'::uuid
      AND event_type = 'integrity_failed'
  `), "1");
  console.log("PASS: Play Integrity challenges are bound to the active device session, atomically consumed, replay rejected, and minimal pass/fail verdicts audited");

  const bravoPair = await makeKeyPair();
  const bravoPublicKey = Buffer.from(await webcrypto.subtle.exportKey("spki", bravoPair.publicKey)).toString("base64");
  const bravoRegistration = await issue(bravo, "registration");
  const bravoSigned = await signedRequest(bravo, bravoRegistration, bravoPair, bravoPublicKey);

  // Force the append-only event insert to fail. The challenge consumption,
  // device insert, and session binding must all roll back with it.
  psql(`
    CREATE OR REPLACE FUNCTION public.__device_verifier_fail_event()
    RETURNS trigger LANGUAGE plpgsql AS $body$
    BEGIN
      RAISE EXCEPTION 'synthetic event insert failure';
    END;
    $body$;
    CREATE TRIGGER __device_verifier_fail_event
      BEFORE INSERT ON public.device_security_events
      FOR EACH ROW EXECUTE FUNCTION public.__device_verifier_fail_event();
  `);
  const rollbackResponse = await invoke(bravo, bravoSigned.payload);
  assert.equal(rollbackResponse.status, 503, "synthetic event failure should not be reported as success");
  psql(`
    DROP TRIGGER __device_verifier_fail_event ON public.device_security_events;
    DROP FUNCTION public.__device_verifier_fail_event();
  `);
  const bravoProfile = psql(`SELECT id FROM public.profiles WHERE auth_user_id = '${bravo.id}'::uuid`);
  const rollbackState = psql(`
    SELECT
      (SELECT consumed_at IS NULL FROM public.device_challenges WHERE id = '${bravoRegistration.challenge_id}'::uuid)
      AND NOT EXISTS (SELECT 1 FROM public.user_devices WHERE profile_id = ${bravoProfile})
      AND NOT EXISTS (SELECT 1 FROM public.device_sessions WHERE auth_session_id = '${bravo.sessionId}'::uuid)
  `);
  assert.equal(rollbackState, "t", "event failure must roll back challenge, device, and session writes");
  assert.equal((await invoke(bravo, bravoSigned.payload)).status, 200, "unconsumed challenge should succeed after rollback condition is removed");
  console.log("PASS: failed event insert rolls back challenge consumption, device creation, and session binding");

  const bravoDevice = psql(`SELECT id FROM public.user_devices WHERE profile_id = ${bravoProfile} AND trust_status = 'active'`);
  const expired = await issue(bravo, "session_proof", bravoDevice);
  psql(`UPDATE public.device_challenges
           SET created_at = clock_timestamp() - interval '3 minutes',
               expires_at = clock_timestamp() - interval '1 second'
         WHERE id = '${expired.challenge_id}'::uuid`);
  const expiredAttempt = await invoke(bravo, {
    action: "verify",
    challengeId: expired.challenge_id,
    challenge: expired.challenge,
    signatureDerBase64Url: "AA",
  });
  assert.equal(expiredAttempt.status, 400, "expired challenge must be rejected");
  console.log("PASS: expired challenge is rejected");

  // Bind the recovery session, then keep the same total challenge count for
  // the existing per-session rate-limit boundary.
  const bravoSessionChallenge = await issue(bravo, "session_proof", bravoDevice);
  const bravoSessionProof = await signedRequest(bravo, bravoSessionChallenge, bravoPair, bravoPublicKey);
  assert.equal((await invoke(bravo, bravoSessionProof.payload)).status, 200);
  for (let i = 0; i < 2; i++) await issue(bravo, "session_proof", bravoDevice);
  const limited = await invoke(bravo, { action: "issue", purpose: "session_proof", deviceId: bravoDevice });
  assert.equal(limited.status, 429, "persistent per-session issuance limit must reject the sixth challenge");
  console.log("PASS: persistent per-session challenge issuance limit is enforced");

  // Spread issuance over additional Auth sessions to prove the account-level
  // ceiling cannot be bypassed by opening more sessions.
  let accountLimitSession = bravo;
  for (let sessionIndex = 0; sessionIndex < 3; sessionIndex++) {
    accountLimitSession = await createAdditionalSession(bravo);
    for (let challengeIndex = 0; challengeIndex < 5; challengeIndex++) {
      await issue(accountLimitSession, "session_proof", bravoDevice);
    }
  }
  const accountLimited = await invoke(accountLimitSession, {
    action: "issue", purpose: "session_proof", deviceId: bravoDevice,
  });
  assert.equal(accountLimited.status, 429, "persistent account-level issuance limit must reject the twenty-first challenge across sessions");
  console.log("PASS: persistent per-account challenge limit cannot be bypassed with additional Auth sessions");

  const bravoExpiredSession = await createAdditionalSession(bravo);
  psql(`UPDATE auth.sessions SET not_after = clock_timestamp() - interval '1 second' WHERE id = '${bravoExpiredSession.sessionId}'::uuid`);
  const expiredAuthSession = await invoke(bravoExpiredSession, {
    action: "issue", purpose: "session_proof", deviceId: bravoDevice,
  });
  assert.equal(expiredAuthSession.status, 400, "session beyond auth.sessions.not_after must be rejected even while its JWT signature is valid");
  console.log("PASS: database rejects Auth sessions beyond their not_after deadline");

  // A still-unexpired JWT after sign-out must not issue a challenge because
  // the database boundary checks the live auth.sessions row.
  const logout = await request(`${api}/auth/v1/logout?scope=local`, {
    method: "POST",
    headers: { ...authHeaders, Authorization: `Bearer ${alpha.token}` },
  });
  assert.ok([200, 204].includes(logout.status), "synthetic local sign-out failed");
  const staleJwt = await invoke(alpha, { action: "issue", purpose: "session_proof", deviceId: alphaDeviceId });
  assert.equal(staleJwt.status, 400, "stale access JWT must not pass the live Auth session database check");
  console.log("PASS: stale access JWT after sign-out cannot issue a device challenge");

  // Private verifier schema/functions must not be reachable through PostgREST.
  const directRpc = await request(`${api}/rest/v1/rpc/device_verifier_issue_challenge`, {
    method: "POST",
    headers: { ...authHeaders, Authorization: `Bearer ${bravo.token}` },
    body: { p_auth_user_id: bravo.id, p_auth_session_id: bravo.sessionId, p_purpose: "registration", p_device_id: null },
  });
  assert.ok([401, 404, 406].includes(directRpc.status), "PostgREST must not expose private verifier routines");
  console.log("PASS: direct authenticated PostgREST calls cannot bypass the Edge verifier");

  // Ensure the device UID returned to the registration client is the one
  // persisted with the device row, not an arbitrary client-selected value.
  const storedUid = psql(`SELECT device_uid::text FROM public.user_devices WHERE id = '${alphaDeviceId}'::uuid`);
  assert.equal(storedUid, alphaDeviceUid);

  console.log("PASS: device UID is generated and persisted by the database");

  // Owner inventory and event history must derive identity from auth.uid and
  // never accept a client-selected profile/session/event identity.
  const staleInventory = await rpc(alpha, "device_security_my_list_devices", { p_limit: 25, p_offset: 0 });
  assert.equal(staleInventory.status, 403, "signed-out Auth sessions must not read My Devices");
  const staleSelfRevoke = await rpc(alpha, "device_security_my_revoke_device", {
    p_device_id: alphaDeviceId, p_reason: "Attempted with a signed-out token",
  });
  assert.equal(staleSelfRevoke.status, 403, "signed-out Auth sessions must not revoke devices");
  const staleRecovery = await rpc(alpha, "device_security_revoke_all_my_devices", {
    p_reason: "Attempted with a signed-out token",
  });
  assert.equal(staleRecovery.status, 403, "signed-out Auth sessions must not invoke lost-device recovery");

  const alphaRevocationSession = await createAdditionalSession(alpha);
  const alphaRevocationChallenge = await issue(alphaRevocationSession, "session_proof", alphaDeviceId);
  const alphaRevocationProof = await signedRequest(alphaRevocationSession, alphaRevocationChallenge, alphaPair, alphaPublicKey);
  assert.equal((await invoke(alphaRevocationSession, alphaRevocationProof.payload)).status, 200);
  assertBoundDeviceCheckpointAccepts(alphaRevocationSession, "active device-bound session");

  const alphaPage = await rpc(alphaRevocationSession, "device_security_my_list_devices", { p_limit: 25, p_offset: 0 });
  const bravoPage = await rpc(bravo, "device_security_my_list_devices", { p_limit: 25, p_offset: 0 });
  assert.equal(alphaPage.status, 200, "owner device inventory should be available");
  assert.equal(bravoPage.status, 200, "second owner device inventory should be available");
  assert.ok(alphaPage.data.devices.some((device) => device.device_id === alphaDeviceId));
  assert.ok(!alphaPage.data.devices.some((device) => device.device_id === bravoDevice));
  assert.ok(bravoPage.data.devices.some((device) => device.device_id === bravoDevice));
  const alphaEvents = await rpc(alphaRevocationSession, "device_security_my_list_events", {
    p_device_id: alphaDeviceId, p_limit: 25, p_offset: 0,
  });
  assert.equal(alphaEvents.status, 200);
  assert.ok(alphaEvents.data.events.length > 0);
  const foreignEvents = await rpc(bravo, "device_security_my_list_events", {
    p_device_id: alphaDeviceId, p_limit: 25, p_offset: 0,
  });
  assert.equal(foreignEvents.status, 403, "another profile must not read device event history");
  console.log("PASS: My Devices and device event history enforce owner isolation");

  // Bind a second Auth session, then expire the provider-owned session row.
  const secondSessionChallenge = await issue(alphaSecondSession, "session_proof", alphaDeviceId);
  const secondSessionProof = await signedRequest(alphaSecondSession, secondSessionChallenge, alphaPair, alphaPublicKey);
  assert.equal((await invoke(alphaSecondSession, secondSessionProof.payload)).status, 200);
  psql(`UPDATE auth.sessions SET not_after = clock_timestamp() - interval '1 second'
         WHERE id = '${alphaSecondSession.sessionId}'::uuid`);
  assertBoundDeviceCheckpointRejects(alphaSecondSession, "expired Auth session");
  assert.equal((await rpc(alphaSecondSession, "device_security_my_list_devices", { p_limit: 25, p_offset: 0 })).status, 403);
  assert.equal((await rpc(alphaSecondSession, "device_security_my_revoke_device", {
    p_device_id: alphaDeviceId, p_reason: "Attempted with expired Auth session",
  })).status, 403);
  assert.equal((await rpc(alphaSecondSession, "device_security_revoke_all_my_devices", {
    p_reason: "Attempted with expired Auth session",
  })).status, 403);
  console.log("PASS: expired provider-side Auth sessions cannot read or mutate device security state");

  const invalidReason = await rpc(alphaRevocationSession, "device_security_my_revoke_device", {
    p_device_id: alphaDeviceId, p_reason: "lost",
  });
  assert.equal(invalidReason.status, 400, "self-revocation must reject a reason shorter than 10 characters");

  // Concurrent requests serialize on the device row. One performs the state
  // transition; the other observes the terminal state and returns idempotently.
  const alphaConcurrentSession = await createAdditionalSession(alpha);
  const concurrentRevocations = await Promise.all([
    rpc(alphaRevocationSession, "device_security_my_revoke_device", {
      p_device_id: alphaDeviceId, p_reason: "Owner reported this device lost",
    }),
    rpc(alphaConcurrentSession, "device_security_my_revoke_device", {
      p_device_id: alphaDeviceId, p_reason: "Owner reported this device lost",
    }),
  ]);
  assert.ok(concurrentRevocations.every((item) => item.status === 200),
    `concurrent revocation requests must both complete idempotently: ${JSON.stringify(concurrentRevocations.map((item) => ({ status: item.status, data: item.data }))) }`);
  assert.equal(concurrentRevocations.filter((item) => item.data.already_revoked === false).length, 1);
  assert.equal(concurrentRevocations.filter((item) => item.data.already_revoked === true).length, 1);
  assert.equal(concurrentRevocations[0].data.auth_sessions_terminated, false);
  const alphaRevocationState = JSON.parse(psql(`
    SELECT jsonb_build_object(
      'device_status', d.trust_status,
      'revoked_bindings', (SELECT count(*) FROM public.device_sessions ds
        WHERE ds.device_id = d.id AND ds.profile_id = d.profile_id AND ds.revoked_at IS NOT NULL),
      'auth_session_exists', EXISTS (SELECT 1 FROM auth.sessions s WHERE s.id = '${alphaRevocationSession.sessionId}'::uuid),
      'self_revoke_events', (SELECT count(*) FROM public.device_security_events e
        WHERE e.device_id = d.id AND e.event_type = 'device_revoked'
          AND e.details->>'source' = 'self_service')
    )::text
    FROM public.user_devices d
    WHERE d.id = '${alphaDeviceId}'::uuid
  `));
  assert.equal(alphaRevocationState.device_status, "revoked");
  assert.ok(Number(alphaRevocationState.revoked_bindings) >= 1, "all device-bound sessions must be revoked");
  assert.equal(alphaRevocationState.auth_session_exists, true, "registry revocation must not delete the Auth session");
  assert.equal(Number(alphaRevocationState.self_revoke_events), 1, "concurrent revocation must append exactly one event");
  assertBoundDeviceCheckpointRejects(alphaRevocationSession, "revoked device binding");
  const sosAfterDeviceRevocation = await rpc(alphaRevocationSession, "api_create_incident_v4", {
    p_type: "medical",
    p_description: "Synthetic SOS availability test after device registry revocation",
    p_latitude: 11.244,
    p_longitude: 125.003,
    p_accuracy_m: 5,
    p_location_notes: "Disposable local integration fixture",
    p_location_recorded_at: new Date().toISOString(),
    p_location_source: "gps",
    p_client_request_id: crypto.randomUUID(),
  });
  assert.equal(sosAfterDeviceRevocation.status, 200,
    "requester SOS must remain available from a still-authenticated session after device revocation");
  const replayedRevocation = await rpc(alphaRevocationSession, "device_security_my_revoke_device", {
    p_device_id: alphaDeviceId, p_reason: "Owner repeated the revoke request",
  });
  assert.equal(replayedRevocation.status, 200);
  assert.equal(replayedRevocation.data.already_revoked, true, "replayed revocation must be idempotent");
  console.log("PASS: reason validation, concurrent revocation, replay, Auth-session semantics, and revoked-device denial");

  // Destructive self-service recovery must require a fresh auth_time, not
  // merely a still-valid bearer token. Run wrapper calls in rolled-back SQL
  // transactions so the negative/positive gate checks do not mutate fixtures.
  assertRecentAuthWrapper(
    bravo, -301,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    false, "stale Auth session",
  );
  assertRecentAuthWrapper(
    bravo, 60,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    false, "future Auth session creation time",
  );
  assertRecentAuthWrapper(
    bravo, 0,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    true, "recent Auth session",
  );
  assertRecentAuthWrapper(
    bravo, 0,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    false, "missing provider Auth session", crypto.randomUUID(),
  );
  assertRecentAuthWrapper(
    bravo, 0,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    false, "missing JWT session_id claim", null,
  );
  assertRecentAuthWrapper(
    bravo, 0,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    false, "malformed JWT session_id claim", "not-a-uuid",
  );
  assertRecentAuthWrapper(
    bravo, 0,
    "public.device_security_revoke_all_my_devices('Recent authentication contract test')",
    false, "foreign account Auth session", alphaRevocationSession.sessionId,
  );
  assertRecentAuthWrapper(
    alphaRevocationSession, -301,
    `public.device_security_my_revoke_device('${alphaDeviceId}'::uuid, 'Recent authentication contract test')`,
    false, "stale self-revocation Auth session",
  );
  console.log("PASS: device self-revocation and lost-device recovery require recent auth_time");

  // Lost-device recovery revokes all of this account's registry bindings but
  // leaves its Auth session intact and reports emergency access as preserved.
  const recovery = await rpc(bravo, "device_security_revoke_all_my_devices", {
    p_reason: "Owner cannot access the previously registered phone",
  });
  assert.equal(recovery.status, 200, `lost-device recovery failed: ${JSON.stringify(recovery.data)}`);
  assert.equal(recovery.data.auth_sessions_terminated, false);
  assert.equal(recovery.data.emergency_access_preserved, true);
  assert.ok(recovery.data.revoked_devices >= 1);
  assert.equal(psql(`SELECT EXISTS(SELECT 1 FROM auth.sessions WHERE id = '${bravo.sessionId}'::uuid)`), "t");
  assertBoundDeviceCheckpointRejects(bravo, "lost-device recovery");
  console.log("PASS: lost-device recovery preserves the account Auth session and emergency-access invariant");
  const sosDefinition = psql(`SELECT pg_get_functiondef(
    'public.api_create_incident_v4(text,text,double precision,double precision,real,text,timestamp with time zone,text,uuid)'::regprocedure
  )`);
  assert.ok(!sosDefinition.includes("tacresq_require_bound_device_session"),
    "requester SOS creation must remain independent of device registration and attestation");
  const dispatchDefinitions = psql(`
    SELECT string_agg(pg_get_functiondef(p.oid), E'\\n')
    FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
    WHERE n.nspname='public'
      AND p.proname IN ('api_claim_incident','api_update_incident_status',
        'api_assign_incident_team','api_set_incident_claimable')
  `);
  assert.ok(dispatchDefinitions.length > 0, "expected the existing dispatch RPC inventory");
  assert.ok(!dispatchDefinitions.includes("tacresq_require_bound_device_session"),
    "emergency dispatch operations must remain independent of device registration and attestation");
  console.log("PASS: requester SOS and emergency dispatch remain outside device-bound authorization");

  // Exercise the shared Admin MFA helper with synthetic local JWT claims. This
  // validates the database guard logic, not a hosted Auth factor enrollment.
  const admin = await createUser("admin-device");
  psql(`UPDATE public.profiles SET role = 'admin' WHERE auth_user_id = '${admin.id}'::uuid`);
  assertAdminMfaGuard(admin, "aal1", "totp", false);
  assertAdminMfaGuard(admin, "aal2", "password", false);

  const adminPair = await makeKeyPair();
  const adminPublicKey = Buffer.from(await webcrypto.subtle.exportKey("spki", adminPair.publicKey)).toString("base64");
  const adminRegistrationChallenge = await issue(admin, "registration");
  const adminRegistrationProof = await signedRequest(admin, adminRegistrationChallenge, adminPair, adminPublicKey);
  const adminRegistration = await invoke(admin, adminRegistrationProof.payload);
  assert.equal(adminRegistration.status, 200, "Admin device registration fixture should be verified");
  const adminDeviceId = adminRegistration.data.device_id;
  const adminSessionChallenge = await issue(admin, "session_proof", adminDeviceId);
  const adminSessionProof = await signedRequest(admin, adminSessionChallenge, adminPair, adminPublicKey);
  assert.equal((await invoke(admin, adminSessionProof.payload)).status, 200);
  assertAdminMfaGuard(admin, "aal2", "totp", true);
  assertAdminWebAuthnStepUpRequired(admin, adminDeviceId);

  assertAdminRevokeReasonRejected(admin, adminDeviceId);
  const adminRevocation = adminRevokeDevice(admin, adminDeviceId, "Admin verified the registered device was lost");
  assert.equal(adminRevocation.trust_status, "revoked");
  assert.equal(adminRevocation.auth_sessions_terminated, false);
  assert.equal(psql(`SELECT details->>'source' FROM public.device_security_events
    WHERE device_id='${adminDeviceId}'::uuid AND event_type='device_revoked'
    ORDER BY id DESC LIMIT 1`), "admin_device_security", "Admin revocation must append a sourced audit event");
  const adminRevocationSession = psql(`
    SELECT coalesce(auth_session_id::text, '')
      FROM public.device_security_events
     WHERE device_id = '${adminDeviceId}'::uuid
       AND event_type = 'device_revoked'
     ORDER BY id DESC
     LIMIT 1
  `);
  assert.equal(adminRevocationSession, admin.sessionId,
    "Admin-created device-security events must retain the verified actor Auth session");
  assertAdminMfaGuard(admin, "aal2", "totp", false);
  console.log("PASS: Admin revocation requires AAL2/TOTP and a valid reason, writes an audit event, and rejects the revoked bound session");
} finally {
  await cleanup();
}
