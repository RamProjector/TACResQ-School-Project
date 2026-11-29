import {
  buildPlayIntegrityRequestHash,
  verifyPlayIntegrityToken,
} from "./play_integrity_verifier.ts";

const now = Date.parse("2026-11-29T10:00:00.000Z");
const context = {
  challengeId: "123e4567-e89b-42d3-a456-426614174000",
  challenge: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  profileId: "42",
  authSessionId: "123e4567-e89b-42d3-a456-426614174001",
  deviceUid: "123e4567-e89b-42d3-a456-426614174002",
};

async function serviceAccountJson(): Promise<string> {
  const pair = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  );
  const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  let binary = "";
  for (const byte of der) binary += String.fromCharCode(byte);
  const base64 = btoa(binary);
  const begin = ["BEGIN", "PRIVATE", "KEY"].join(" ");\n  const end = ["END", "PRIVATE", "KEY"].join(" ");\n  const pem = `-----${begin}-----\\n${base64.match(/.{1,64}/g)?.join("\\n")}\\n-----${end}-----\\n`;
  return JSON.stringify({ client_email: "tacresq-integrity@example.iam.gserviceaccount.com", private_key: pem });
}

function mockGoogle(payload: Record<string, unknown>, options: { tokenStatus?: number; decodeStatus?: number } = {}) {
  const calls: Request[] = [];
  const fetcher: typeof fetch = async (input, init) => {
    const request = new Request(input, init);
    calls.push(request);
    if (request.url === "https://oauth2.googleapis.com/token") {
      return Response.json({ access_token: ["mock", "oauth", "response"].join("-"), expires_in: 300 }, { status: options.tokenStatus ?? 200 });
    }
    return Response.json({ tokenPayloadExternal: payload }, { status: options.decodeStatus ?? 200 });
  };
  return { fetcher, calls };
}

function payload(requestHash: string, overrides: {
  packageName?: string;
  timestamp?: string;
  appVerdict?: string;
  deviceVerdicts?: string[];
} = {}) {
  return {
    requestDetails: {
      requestPackageName: overrides.packageName ?? "com.tacresq.app",
      requestHash,
      timestampMillis: overrides.timestamp ?? String(now),
    },
    appIntegrity: { appRecognitionVerdict: overrides.appVerdict ?? "PLAY_RECOGNIZED" },
    deviceIntegrity: { deviceRecognitionVerdict: overrides.deviceVerdicts ?? ["MEETS_DEVICE_INTEGRITY"] },
  };
}

Deno.test("request hash is deterministic and binds every server context field", async () => {
  const first = await buildPlayIntegrityRequestHash(context);
  const second = await buildPlayIntegrityRequestHash({ ...context });
  const changed = await buildPlayIntegrityRequestHash({ ...context, deviceUid: "123e4567-e89b-42d3-a456-426614174003" });
  if (first !== second || first === changed || !/^[a-f0-9]{64}$/.test(first)) {
    throw new Error("Request hash binding contract failed");
  }
});

Deno.test("valid Standard API token produces only a minimal pass summary", async () => {
  const hash = await buildPlayIntegrityRequestHash(context);
  const account = await serviceAccountJson();
  const mock = mockGoogle(payload(hash));
  const result = await verifyPlayIntegrityToken({
    integrityToken: "opaque-integrity-token",
    expectedPackageName: "com.tacresq.app",
    expectedRequestHash: hash,
    serviceAccountJson: account,
    fetcher: mock.fetcher,
    nowMs: now,
  });
  if (result.verdict !== "pass" || !result.appRecognized || !result.deviceIntegrity
      || "token" in result || "payload" in result) {
    throw new Error("Valid token did not produce the expected minimal result");
  }
  if (mock.calls.length !== 2 || mock.calls[1].url !== "https://playintegrity.googleapis.com/v1/com.tacresq.app:decodeIntegrityToken") {
    throw new Error("Expected OAuth exchange followed by Google token decoding");
  }
  const decodeBody = await mock.calls[1].clone().json() as Record<string, unknown>;
  if (decodeBody.integrityToken !== "opaque-integrity-token") throw new Error("Opaque token was not forwarded to Google");
});

Deno.test("wrong package, hash, stale token, and future token are rejected", async () => {
  const hash = await buildPlayIntegrityRequestHash(context);
  const account = await serviceAccountJson();
  const cases = [
    payload(hash, { packageName: "com.attacker.clone" }),
    payload("f".repeat(64)),
    payload(hash, { timestamp: String(now - 120001) }),
    payload(hash, { timestamp: String(now + 30001) }),
  ];
  for (const candidate of cases) {
    const mock = mockGoogle(candidate);
    let rejected = false;
    try {
      await verifyPlayIntegrityToken({
        integrityToken: "opaque-token",
        expectedPackageName: "com.tacresq.app",
        expectedRequestHash: hash,
        serviceAccountJson: account,
        fetcher: mock.fetcher,
        nowMs: now,
      });
    } catch {
      rejected = true;
    }
    if (!rejected) throw new Error("Unbound or stale token was accepted");
  }
});

Deno.test("unrecognized app or device is a fail verdict, not a pass", async () => {
  const hash = await buildPlayIntegrityRequestHash(context);
  const account = await serviceAccountJson();
  for (const candidate of [
    payload(hash, { appVerdict: "UNRECOGNIZED_VERSION" }),
    payload(hash, { deviceVerdicts: ["MEETS_BASIC_INTEGRITY"] }),
  ]) {
    const result = await verifyPlayIntegrityToken({
      integrityToken: "opaque-token",
      expectedPackageName: "com.tacresq.app",
      expectedRequestHash: hash,
      serviceAccountJson: account,
      fetcher: mockGoogle(candidate).fetcher,
      nowMs: now,
    });
    if (result.verdict !== "fail") throw new Error("Unrecognized integrity verdict was accepted");
  }
});

Deno.test("Google outages fail closed without exposing provider response", async () => {
  const hash = await buildPlayIntegrityRequestHash(context);
  const account = await serviceAccountJson();
  const mock = mockGoogle(payload(hash), { decodeStatus: 503 });
  let message = "";
  try {
    await verifyPlayIntegrityToken({
      integrityToken: "opaque-token",
      expectedPackageName: "com.tacresq.app",
      expectedRequestHash: hash,
      serviceAccountJson: account,
      fetcher: mock.fetcher,
      nowMs: now,
    });
  } catch (error) {
    message = error instanceof Error ? error.message : "";
  }
  if (message !== "Google Play Integrity token verification is unavailable"
      || message.includes("opaque-token")) {
    throw new Error("Provider failure was not safely bounded");
  }
});
