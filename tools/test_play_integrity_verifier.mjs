import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import {
  buildPlayIntegrityRequestHash,
  verifyPlayIntegrityToken,
} from "../supabase/functions/_shared/play_integrity_verifier.ts";

if (!globalThis.crypto) globalThis.crypto = webcrypto;

const nowMs = Date.parse("2026-11-29T10:00:00.000Z");
const context = {
  challengeId: "123e4567-e89b-42d3-a456-426614174000",
  challenge: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  profileId: "42",
  authSessionId: "123e4567-e89b-42d3-a456-426614174001",
  deviceUid: "123e4567-e89b-42d3-a456-426614174002",
};

async function serviceAccountJson() {
  const pair = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  );
  const der = Buffer.from(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  const base64 = der.toString("base64").match(/.{1,64}/g).join("\n");
  const begin = ["BEGIN", "PRIVATE", "KEY"].join(" ");
  const end = ["END", "PRIVATE", "KEY"].join(" ");
  return JSON.stringify({
    client_email: "tacresq-integrity@example.iam.gserviceaccount.com",
    private_key: `-----${begin}-----\n${base64}\n-----${end}-----\n`,
  });
}

function mockGoogle(decoded, decodeStatus = 200) {
  const calls = [];
  const fetcher = async (input, init) => {
    const request = new Request(input, init);
    calls.push(request);
    if (request.url === "https://oauth2.googleapis.com/token") {
      return Response.json({ access_token: ["mock", "oauth", "response"].join("-"), expires_in: 300 });
    }
    return Response.json({ tokenPayloadExternal: decoded }, { status: decodeStatus });
  };
  return { calls, fetcher };
}

function googlePayload(hash, overrides = {}) {
  return {
    requestDetails: {
      requestPackageName: overrides.packageName ?? "com.tacresq.app",
      requestHash: overrides.requestHash ?? hash,
      timestampMillis: overrides.timestamp ?? String(nowMs),
    },
    appIntegrity: { appRecognitionVerdict: overrides.appVerdict ?? "PLAY_RECOGNIZED" },
    deviceIntegrity: { deviceRecognitionVerdict: overrides.deviceVerdicts ?? ["MEETS_DEVICE_INTEGRITY"] },
  };
}

const hash = await buildPlayIntegrityRequestHash(context);
assert.equal(hash, "00359ecbf1bb24b3da4377b176d35f965f96e89991bb1e835ce586769f3cbab5");
assert.notEqual(
  hash,
  await buildPlayIntegrityRequestHash({ ...context, deviceUid: "123e4567-e89b-42d3-a456-426614174003" }),
);

const account = await serviceAccountJson();
const validMock = mockGoogle(googlePayload(hash));
const valid = await verifyPlayIntegrityToken({
  integrityToken: "opaque-integrity-token",
  expectedPackageName: "com.tacresq.app",
  expectedRequestHash: hash,
  serviceAccountJson: account,
  fetcher: validMock.fetcher,
  nowMs,
});
assert.deepEqual(
  { verdict: valid.verdict, appRecognized: valid.appRecognized, deviceIntegrity: valid.deviceIntegrity },
  { verdict: "pass", appRecognized: true, deviceIntegrity: true },
);
assert.equal(validMock.calls.length, 2);
assert.equal(
  validMock.calls[1].url,
  "https://playintegrity.googleapis.com/v1/com.tacresq.app:decodeIntegrityToken",
);
assert.deepEqual(
  await validMock.calls[1].clone().json(),
  { integrityToken: "opaque-integrity-token" },
);

for (const bad of [
  googlePayload(hash, { packageName: "com.attacker.clone" }),
  googlePayload(hash, { requestHash: "f".repeat(64) }),
  googlePayload(hash, { timestamp: String(nowMs - 120001) }),
  googlePayload(hash, { timestamp: String(nowMs + 30001) }),
]) {
  await assert.rejects(() => verifyPlayIntegrityToken({
    integrityToken: "opaque-token",
    expectedPackageName: "com.tacresq.app",
    expectedRequestHash: hash,
    serviceAccountJson: account,
    fetcher: mockGoogle(bad).fetcher,
    nowMs,
  }));
}

for (const untrusted of [
  googlePayload(hash, { appVerdict: "UNRECOGNIZED_VERSION" }),
  googlePayload(hash, { deviceVerdicts: ["MEETS_BASIC_INTEGRITY"] }),
]) {
  const result = await verifyPlayIntegrityToken({
    integrityToken: "opaque-token",
    expectedPackageName: "com.tacresq.app",
    expectedRequestHash: hash,
    serviceAccountJson: account,
    fetcher: mockGoogle(untrusted).fetcher,
    nowMs,
  });
  assert.equal(result.verdict, "fail");
}

await assert.rejects(() => verifyPlayIntegrityToken({
  integrityToken: "opaque-token",
  expectedPackageName: "com.tacresq.app",
  expectedRequestHash: hash,
  serviceAccountJson: account,
  fetcher: mockGoogle(googlePayload(hash), 503).fetcher,
  nowMs,
}), /Google Play Integrity token verification is unavailable/);

console.log("Play Integrity request binding, Google decode, verdict and failure tests passed.");
