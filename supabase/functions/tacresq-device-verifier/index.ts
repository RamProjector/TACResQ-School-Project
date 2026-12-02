import { createClient } from "npm:@supabase/supabase-js@2.119.2";
import postgres from "npm:postgres@3.4.7";
import {
  buildDeviceProofMessage,
  verifyP256DeviceSignature,
} from "../_shared/device_proof_crypto.mjs";
import { validateDeviceVerifierClaims } from "../_shared/device_verifier_jwt.mjs";

import {
  buildPlayIntegrityRequestHash,
  verifyPlayIntegrityToken,
} from "../_shared/play_integrity_verifier.ts";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status,
  headers: {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "Pragma": "no-cache",
  },
});
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const ISO_TIMESTAMP = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,6})?(?:Z|[+-]\d{2}:\d{2})$/;
const MAX_BODY_BYTES = 24576;

const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
const configuredAuthIssuer = Deno.env.get("TACRESQ_DEVICE_VERIFIER_AUTH_ISSUER") ?? null;
const publishableKey = Deno.env.get("SUPABASE_ANON_KEY") ?? Deno.env.get("SUPABASE_PUBLISHABLE_KEY") ?? "";
const databaseUrl = Deno.env.get("TACRESQ_DEVICE_VERIFIER_DATABASE_URL") ?? "";
const playIntegrityServiceAccount = Deno.env.get("TACRESQ_PLAY_INTEGRITY_SERVICE_ACCOUNT_JSON") ?? "";
const PLAY_INTEGRITY_PACKAGE_NAME = "com.tacresq.app";

if (!supabaseUrl || !publishableKey || !databaseUrl) {
  throw new Error("Device verifier server configuration is incomplete");
}
const authClient = createClient(supabaseUrl, publishableKey, {
  auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
});
const localDatabase = /(?:127\.0\.0\.1|localhost|host\.docker\.internal)/i.test(databaseUrl);
const db = postgres(databaseUrl, {
  max: 1,
  prepare: false,
  ssl: localDatabase ? false : "require",
});

type ChallengeContext = {
  challenge_id: string;
  purpose: "registration" | "session_proof";
  profile_id: number | string;
  auth_session_id: string;
  device_id: string | null;
  device_uid: string;
  public_key: string | null;
  key_algorithm: string | null;
  expires_at: string;
};

type IntegrityChallengeContext = {
  challenge_id: string;
  purpose: "integrity_check";
  profile_id: string;
  auth_session_id: string;
  device_id: string;
  device_uid: string;
  expires_at: string;
};

function isChallengeContext(value: unknown): value is ChallengeContext {
  if (!value || typeof value !== "object" || Array.isArray(value)) return false;
  const context = value as Record<string, unknown>;
  const profileId = typeof context.profile_id === "number"
    ? context.profile_id
    : typeof context.profile_id === "string" && /^[1-9]\d*$/.test(context.profile_id)
      ? Number(context.profile_id)
      : NaN;
  if (!Number.isSafeInteger(profileId) || profileId <= 0
      || typeof context.challenge_id !== "string" || !UUID.test(context.challenge_id)
      || (context.purpose !== "registration" && context.purpose !== "session_proof")
      || typeof context.auth_session_id !== "string" || !UUID.test(context.auth_session_id)
      || typeof context.device_uid !== "string"
      || (context.purpose === "registration" ? context.device_uid !== "-" : !UUID.test(context.device_uid))
      || (context.device_id !== null && (typeof context.device_id !== "string" || !UUID.test(context.device_id)))
      || (context.public_key !== null && (typeof context.public_key !== "string" || context.public_key.length > 1024))
      || (context.key_algorithm !== null && context.key_algorithm !== "ES256")
      || typeof context.expires_at !== "string" || !ISO_TIMESTAMP.test(context.expires_at)
      || !Number.isFinite(Date.parse(context.expires_at))) {
    return false;
  }
  if (context.purpose === "registration") {
    return context.device_id === null && context.public_key === null && context.key_algorithm === null;
  }
  return typeof context.device_id === "string"
    && typeof context.public_key === "string" && context.public_key.length > 0
    && context.key_algorithm === "ES256";
}

async function readJsonBounded(request: Request): Promise<Record<string, unknown> | null> {
  const declared = request.headers.get("content-length");
  if (declared && /^\d+$/.test(declared) && Number(declared) > MAX_BODY_BYTES) return null;
  if (!request.body) return null;
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > MAX_BODY_BYTES) {
        await reader.cancel("Request body exceeds the permitted size.");
        return null;
      }
      chunks.push(value);
    }
  } catch {
    try {
      await reader.cancel("Request body stream could not be read.");
    } catch {
      // A failed/cancelled stream must not prevent the bounded 400 response.
    }
    return null;
  } finally {
    reader.releaseLock();
  }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  try {
    const value: unknown = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
    return value && typeof value === "object" && !Array.isArray(value)
      ? value as Record<string, unknown>
      : null;
  } catch {
    return null;
  }
}

async function verifiedClaims(request: Request): Promise<{
  authUserId: string;
  authSessionId: string;
}> {
  const header = request.headers.get("authorization") ?? "";
  const match = /^Bearer\s+([^\s]+)$/i.exec(header);
  if (!match) throw new Error("unauthorized");
  // getClaims verifies the JWT against Supabase's configured signing keys.
  // For legacy symmetric signing keys the SDK asks Auth to verify the token.
  const { data, error } = await authClient.auth.getClaims(match[1]);
  if (error || !data?.claims) throw new Error("unauthorized");
  const verified = validateDeviceVerifierClaims(data.claims, supabaseUrl, undefined, configuredAuthIssuer);
  if (!verified) throw new Error("unauthorized");
  return verified;
}

// postgres.js cannot parameterize an identifier. Keep the function names
// fixed in this allowlist; all values remain bound parameters.
async function issue(
  authUserId: string,
  authSessionId: string,
  purpose: "registration" | "session_proof",
  deviceId: string | null,
) {
  const rows = await db`
    select private.device_verifier_issue_challenge(
      ${authUserId}::uuid, ${authSessionId}::uuid, ${purpose}::text, ${deviceId}::uuid
    ) as result
  `;
  return rows[0]?.result;
}

async function getChallenge(
  authUserId: string,
  authSessionId: string,
  challengeId: string,
): Promise<ChallengeContext> {
  const rows = await db`
    select private.device_verifier_get_challenge(
      ${authUserId}::uuid, ${authSessionId}::uuid, ${challengeId}::uuid
    ) as result
  `;
  return rows[0]?.result as ChallengeContext;
}
async function issueIntegrityChallenge(
  authUserId: string,
  authSessionId: string,
  deviceId: string,
) {
  const rows = await db`
    select private.device_verifier_issue_integrity_challenge(
      ${authUserId}::uuid, ${authSessionId}::uuid, ${deviceId}::uuid
    ) as result
  `;
  return rows[0]?.result;
}

async function getIntegrityChallenge(
  authUserId: string,
  authSessionId: string,
  challengeId: string,
): Promise<IntegrityChallengeContext | null> {
  const rows = await db`
    select private.device_verifier_get_integrity_challenge(
      ${authUserId}::uuid, ${authSessionId}::uuid, ${challengeId}::uuid
    ) as result
  `;
  return (rows[0]?.result ?? null) as IntegrityChallengeContext | null;
}

async function completeIntegrityCheck(
  authUserId: string,
  authSessionId: string,
  challengeId: string,
  rawChallenge: string,
  requestHash: string,
  appRecognized: boolean,
  deviceIntegrity: boolean,
  requestTimestamp: string,
  traceparent: string | null,
) {
  return await db.begin(async (tx) => {
    await tx`select set_config('request.headers', ${JSON.stringify(traceparent ? { traceparent } : {})}, true)`;
    const rows = await tx`
      select private.device_verifier_complete_integrity_check(
        ${authUserId}::uuid, ${authSessionId}::uuid, ${challengeId}::uuid,
        ${rawChallenge}::text, ${requestHash}::text, ${appRecognized}::boolean,
        ${deviceIntegrity}::boolean, ${requestTimestamp}::timestamptz
      ) as result
    `;
    return rows[0]?.result;
  });
}

async function complete(
  authUserId: string,
  authSessionId: string,
  payload: Record<string, unknown>,
  traceparent: string | null,
) {
  return await db.begin(async (tx) => {
    await tx`select set_config('request.headers', ${JSON.stringify(traceparent ? { traceparent } : {})}, true)`;
    const rows = await tx`
      select private.device_verifier_complete_challenge(
        ${authUserId}::uuid,
        ${authSessionId}::uuid,
        ${payload.challengeId as string}::uuid,
        ${payload.challenge as string}::text,
        ${(payload.publicKeySpkiBase64 ?? null) as string | null}::text,
        ${(payload.deviceName ?? "Android device") as string}::text,
        ${(payload.deviceModel ?? null) as string | null}::text,
        ${(payload.appVersion ?? null) as string | null}::text
      ) as result
    `;
    return rows[0]?.result;
  });
}

function databaseErrorCode(error: unknown): string {
  return error && typeof error === "object" && "code" in error
    ? String((error as { code?: unknown }).code ?? "")
    : "";
}
function traceparentForRequest(request: Request): string | null {
  const value = request.headers.get("traceparent");
  if (!value || value.length !== 55) return null;
  const match = /^00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$/i.exec(value);
  if (!match || /^0+$/.test(match[1]) || /^0+$/.test(match[2])) return null;
  return value.toLowerCase();
}

async function recordFailedProof(
  authUserId: string,
  authSessionId: string,
  challengeId: string,
  traceparent: string | null,
): Promise<number> {
  try {
    return await db.begin(async (tx) => {
      await tx`select set_config('request.headers', ${JSON.stringify(traceparent ? { traceparent } : {})}, true)`;
      const rows = await tx`
        select private.device_verifier_record_failure(
          ${authUserId}::uuid, ${authSessionId}::uuid, ${challengeId}::uuid
        ) as attempts
      `;
      return Number(rows[0]?.attempts ?? 0);
    });
  } catch (error) {
    // A concurrent successful proof, expiry, or prior lock can make the
    // challenge unavailable before failure accounting obtains its row lock.
    if (databaseErrorCode(error) === "42501") return 0;
    throw error;
  }
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") return json({ error: "Method not allowed" }, 405);
  let auth: { authUserId: string; authSessionId: string };
  try {
    auth = await verifiedClaims(request);
  } catch {
    return json({ error: "Valid authenticated session required" }, 401);
  }

  const payload = await readJsonBounded(request);
  if (!payload) return json({ error: "Invalid or oversized request body" }, 400);  // Trace context is attribution-only. The DB trigger validates the W3C
  // version, non-zero trace ID, and non-zero span ID before stamping events.
  const traceparent = traceparentForRequest(request);

  try {
    if (payload.action === "issue_integrity_challenge") {
      if (typeof payload.deviceId !== "string" || !UUID.test(payload.deviceId)) {
        return json({ error: "Invalid device identifier" }, 400);
      }
      return json(await issueIntegrityChallenge(
        auth.authUserId,
        auth.authSessionId,
        payload.deviceId,
      ));
    }

    if (payload.action === "verify_integrity") {
      if (!playIntegrityServiceAccount) {
        return json({ error: "Device integrity verification is not configured" }, 503);
      }
      if (typeof payload.challengeId !== "string" || !UUID.test(payload.challengeId)
          || typeof payload.challenge !== "string" || !/^[A-Za-z0-9_-]{43}$/.test(payload.challenge)
          || typeof payload.integrityToken !== "string" || payload.integrityToken.length < 1
          || payload.integrityToken.length > 16384) {
        return json({ error: "Invalid integrity verification request" }, 400);
      }
      const context = await getIntegrityChallenge(
        auth.authUserId,
        auth.authSessionId,
        payload.challengeId,
      );
      if (!context
          || context.challenge_id !== payload.challengeId
          || context.purpose !== "integrity_check"
          || context.auth_session_id !== auth.authSessionId
          || typeof context.profile_id !== "string"
          || typeof context.device_uid !== "string"
          || !UUID.test(context.device_uid)
          || typeof context.expires_at !== "string"
          || Date.parse(context.expires_at) <= Date.now()) {
        return json({ error: "Integrity challenge is invalid or unavailable" }, 400);
      }
      const requestHash = await buildPlayIntegrityRequestHash({
        challengeId: payload.challengeId,
        challenge: payload.challenge,
        profileId: context.profile_id,
        authSessionId: auth.authSessionId,
        deviceUid: context.device_uid,
      });
      let verdict: Awaited<ReturnType<typeof verifyPlayIntegrityToken>>;
      try {
        verdict = await verifyPlayIntegrityToken({
          integrityToken: payload.integrityToken,
          expectedPackageName: PLAY_INTEGRITY_PACKAGE_NAME,
          expectedRequestHash: requestHash,
          serviceAccountJson: playIntegrityServiceAccount,
        });
      } catch (error) {
        if (error instanceof Error && error.message === "Play Integrity token does not match the active challenge") {
          return json({ error: "Play Integrity token is invalid or stale" }, 400);
        }
        throw error;
      }
      const result = await completeIntegrityCheck(
        auth.authUserId,
        auth.authSessionId,
        payload.challengeId,
        payload.challenge,
        requestHash,
        verdict.appRecognized,
        verdict.deviceIntegrity,
        verdict.requestTimestamp,
        traceparent,
      );
      return json(result);
    }

    if (payload.action === "issue") {
      if (payload.purpose !== "registration" && payload.purpose !== "session_proof") {
        return json({ error: "Unsupported proof purpose" }, 400);
      }
      const deviceId = payload.deviceId === undefined ? null : payload.deviceId;
      if (deviceId !== null && (typeof deviceId !== "string" || !UUID.test(deviceId))) {
        return json({ error: "Invalid device identifier" }, 400);
      }
      const challenge = await issue(
        auth.authUserId,
        auth.authSessionId,
        payload.purpose,
        deviceId as string | null,
      );
      return json(challenge);
    }

    if (payload.action !== "verify"
        || typeof payload.challengeId !== "string" || !UUID.test(payload.challengeId)
        || typeof payload.challenge !== "string"
        || typeof payload.signatureDerBase64Url !== "string") {
      return json({ error: "Invalid proof request" }, 400);
    }

    const context = await getChallenge(
      auth.authUserId,
      auth.authSessionId,
      payload.challengeId,
    );
    if (!isChallengeContext(context)
        || context.challenge_id !== payload.challengeId
        || context.auth_session_id !== auth.authSessionId
        || Date.parse(context.expires_at) <= Date.now()) {
      return json({ error: "Device proof is invalid or unavailable" }, 400);
    }
    const proposedKey = context.purpose === "registration"
      ? payload.publicKeySpkiBase64
      : context.public_key;
    if (typeof proposedKey !== "string" || !proposedKey
        || (context.purpose === "session_proof" && context.key_algorithm !== "ES256")) {
      return json({ error: "Invalid device proof" }, 400);
    }

    let valid = false;
    try {
      const message = buildDeviceProofMessage({
        challengeId: context.challenge_id,
        purpose: context.purpose,
        profileId: String(context.profile_id),
        sessionId: context.auth_session_id,
        deviceUid: context.device_uid,
        challenge: payload.challenge,
      });
      valid = await verifyP256DeviceSignature({
        publicKeySpkiBase64: proposedKey,
        signatureDerBase64Url: payload.signatureDerBase64Url,
        message,
      });
    } catch {
      const attempts = await recordFailedProof(
        auth.authUserId,
        auth.authSessionId,
        context.challenge_id,
        traceparent,
      );
      return attempts >= 3
        ? json({ error: "Too many invalid proofs. Request a new device challenge." }, 429)
        : json({ error: "Device proof could not be verified" }, 400);
    }
    if (!valid) {
      const attempts = await recordFailedProof(
        auth.authUserId,
        auth.authSessionId,
        context.challenge_id,
        traceparent,
      );
      return attempts >= 3
        ? json({ error: "Too many invalid proofs. Request a new device challenge." }, 429)
        : json({ error: "Device proof could not be verified" }, 400);
    }

    try {
      const result = await complete(auth.authUserId, auth.authSessionId, payload, traceparent);
      return json(result);
    } catch (error) {
      // A cryptographically valid signature over a caller-substituted raw
      // challenge fails the database hash comparison. Count that as a failed
      // proof too; other transactional failures remain service errors.
      if (databaseErrorCode(error) === "42501") {
        const attempts = await recordFailedProof(
          auth.authUserId,
          auth.authSessionId,
          context.challenge_id,
          traceparent,
        );
        if (attempts >= 3) {
          return json({ error: "Too many invalid proofs. Request a new device challenge." }, 429);
        }
      }
      throw error;
    }
  } catch (error) {
    const message = error instanceof Error ? error.message : "";
    const sqlState = error && typeof error === "object" && "code" in error
      ? String((error as { code?: unknown }).code ?? "")
      : "";
    // Do not echo SQL details, challenge material, signatures, tokens, or keys.
    if (sqlState === "53300" || message.toLowerCase().includes("rate limit")) {
      return json({ error: "Too many device challenges. Try again later." }, 429);
    }
    if (["42501", "23505", "22023"].includes(sqlState)) {
      return json({ error: "Device proof is invalid or unavailable" }, 400);
    }
    return json({ error: "Device verification is temporarily unavailable" }, 503);
  }
});
