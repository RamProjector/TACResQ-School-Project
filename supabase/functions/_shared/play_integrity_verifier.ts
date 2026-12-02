const GOOGLE_OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token";
const GOOGLE_PLAY_INTEGRITY_SCOPE = "https://www.googleapis.com/auth/playintegrity";
const GOOGLE_PLAY_INTEGRITY_API = "https://playintegrity.googleapis.com/v1";

export type PlayIntegrityServiceAccount = {
  client_email: string;
  private_key: string;
  token_uri?: string;
};

export type PlayIntegrityVerdict = {
  verdict: "pass" | "fail";
  appRecognized: boolean;
  deviceIntegrity: boolean;
  checkedAt: string;
  requestTimestamp: string;
};

function encodeBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function encodeJson(value: unknown): string {
  return encodeBase64Url(new TextEncoder().encode(JSON.stringify(value)));
}

function pemToBytes(pem: string): Uint8Array {
  const body = pem.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(body)) throw new Error("Invalid service account key");
  const binary = atob(body);
  return Uint8Array.from(binary, (character) => character.charCodeAt(0));
}

function parseServiceAccount(raw: string): PlayIntegrityServiceAccount {
  let parsed: unknown;
  try { parsed = JSON.parse(raw); } catch { throw new Error("Play Integrity service account configuration is invalid"); }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new Error("Play Integrity service account configuration is invalid");
  }
  const account = parsed as Record<string, unknown>;
  if (typeof account.client_email !== "string" || !/^[^\s@]+@[^\s@]+$/.test(account.client_email)
      || typeof account.private_key !== "string" || !account.private_key.includes("BEGIN PRIVATE KEY")
      || (account.token_uri !== undefined && account.token_uri !== GOOGLE_OAUTH_TOKEN_URL)) {
    throw new Error("Play Integrity service account configuration is invalid");
  }
  return {
    client_email: account.client_email,
    private_key: account.private_key,
    token_uri: GOOGLE_OAUTH_TOKEN_URL,
  };
}

async function createServiceAssertion(
  account: PlayIntegrityServiceAccount,
  nowMs: number,
): Promise<string> {
  const issuedAt = Math.floor(nowMs / 1000);
  const header = encodeJson({ alg: "RS256", typ: "JWT" });
  const claims = encodeJson({
    iss: account.client_email,
    scope: GOOGLE_PLAY_INTEGRITY_SCOPE,
    aud: GOOGLE_OAUTH_TOKEN_URL,
    iat: issuedAt,
    exp: issuedAt + 300,
  });
  const signingInput = `${header}.${claims}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToBytes(account.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = new Uint8Array(await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(signingInput),
  ));
  return `${signingInput}.${encodeBase64Url(signature)}`;
}

async function accessToken(
  account: PlayIntegrityServiceAccount,
  fetcher: typeof fetch,
  nowMs: number,
): Promise<string> {
  const assertion = await createServiceAssertion(account, nowMs);
  const response = await fetcher(GOOGLE_OAUTH_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!response.ok) throw new Error("Google Play Integrity authorization is unavailable");
  const body: unknown = await response.json();
  if (!body || typeof body !== "object" || typeof (body as Record<string, unknown>).access_token !== "string"
      || !(body as Record<string, unknown>).access_token
      || typeof (body as Record<string, unknown>).expires_in !== "number"
      || (body as Record<string, unknown>).expires_in <= 0) {
    throw new Error("Google Play Integrity authorization response is invalid");
  }
  return (body as { access_token: string }).access_token;
}

function safeTimestamp(value: unknown): number {
  if (typeof value !== "string" || !/^\d{13}$/.test(value)) return NaN;
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) ? parsed : NaN;
}

/**
 * Deterministic Standard API request hash. Inputs are server-owned challenge
 * context, never values copied from the token response or client verdict.
 */
export async function buildPlayIntegrityRequestHash(input: {
  challengeId: string;
  challenge: string;
  profileId: string;
  authSessionId: string;
  deviceUid: string;
}): Promise<string> {
  const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
  if (!uuid.test(input.challengeId) || !uuid.test(input.authSessionId) || !uuid.test(input.deviceUid)
      || !/^[1-9][0-9]{0,18}$/.test(input.profileId)
      || !/^[A-Za-z0-9_-]{43}$/.test(input.challenge)) {
    throw new Error("Invalid Play Integrity challenge context");
  }
  const canonical = [
    "TACRESQ-PLAY-INTEGRITY",
    "v1",
    input.challengeId.toLowerCase(),
    input.challenge,
    input.profileId,
    input.authSessionId.toLowerCase(),
    input.deviceUid.toLowerCase(),
  ].join("\n");
  const digest = new Uint8Array(await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(canonical),
  ));
  return Array.from(digest, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * Decodes a Standard API token on the server and validates all request-binding
 * and verdict fields. The raw token and decoded payload are never returned.
 */
export async function verifyPlayIntegrityToken(input: {
  integrityToken: string;
  expectedPackageName: string;
  expectedRequestHash: string;
  serviceAccountJson: string;
  fetcher?: typeof fetch;
  nowMs?: number;
  maxAgeMs?: number;
}): Promise<PlayIntegrityVerdict> {
  if (typeof input.integrityToken !== "string" || input.integrityToken.length < 1
      || input.integrityToken.length > 16384
      || typeof input.expectedPackageName !== "string"
      || !/^[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+$/.test(input.expectedPackageName)
      || !/^[a-f0-9]{64}$/.test(input.expectedRequestHash)) {
    throw new Error("Invalid Play Integrity verification request");
  }
  const account = parseServiceAccount(input.serviceAccountJson);
  const fetcher = input.fetcher ?? fetch;
  const nowMs = input.nowMs ?? Date.now();
  const maxAgeMs = input.maxAgeMs ?? 120000;
  if (!Number.isSafeInteger(nowMs) || !Number.isSafeInteger(maxAgeMs) || maxAgeMs < 1000 || maxAgeMs > 300000) {
    throw new Error("Invalid Play Integrity verifier clock policy");
  }

  const bearer = await accessToken(account, fetcher, nowMs);
  const response = await fetcher(
    `${GOOGLE_PLAY_INTEGRITY_API}/${encodeURIComponent(input.expectedPackageName)}:decodeIntegrityToken`,
    {
      method: "POST",
      headers: { Authorization: `Bearer ${bearer}`, "Content-Type": "application/json" },
      body: JSON.stringify({ integrityToken: input.integrityToken }),
    },
  );
  if (!response.ok) throw new Error("Google Play Integrity token verification is unavailable");
  const decoded: unknown = await response.json();
  const payload = decoded && typeof decoded === "object"
    ? (decoded as Record<string, unknown>).tokenPayloadExternal
    : null;
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
    throw new Error("Google Play Integrity returned an invalid token payload");
  }

  const root = payload as Record<string, unknown>;
  const requestDetails = root.requestDetails as Record<string, unknown> | undefined;
  const appIntegrity = root.appIntegrity as Record<string, unknown> | undefined;
  const deviceIntegrity = root.deviceIntegrity as Record<string, unknown> | undefined;
  const requestTimestamp = safeTimestamp(requestDetails?.timestampMillis);
  const age = nowMs - requestTimestamp;
  const requestBound = requestDetails?.requestPackageName === input.expectedPackageName
    && requestDetails?.requestHash === input.expectedRequestHash
    && Number.isFinite(requestTimestamp)
    && age >= -30000 && age <= maxAgeMs;
  const appRecognized = appIntegrity?.appRecognitionVerdict === "PLAY_RECOGNIZED";
  const verdicts = deviceIntegrity?.deviceRecognitionVerdict;
  const deviceRecognized = Array.isArray(verdicts)
    && verdicts.includes("MEETS_DEVICE_INTEGRITY");
  if (!requestBound) throw new Error("Play Integrity token does not match the active challenge");
  if (typeof appIntegrity?.appRecognitionVerdict !== "string" || !Array.isArray(verdicts)) {
    throw new Error("Play Integrity verdict payload is incomplete");
  }
  return {
    verdict: appRecognized && deviceRecognized ? "pass" : "fail",
    appRecognized,
    deviceIntegrity: deviceRecognized,
    checkedAt: new Date(nowMs).toISOString(),
    requestTimestamp: new Date(requestTimestamp).toISOString(),
  };
}
