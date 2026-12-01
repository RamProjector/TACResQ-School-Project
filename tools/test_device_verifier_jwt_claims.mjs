import assert from "node:assert/strict";
import test from "node:test";
import { validateDeviceVerifierClaims } from "../supabase/functions/_shared/device_verifier_jwt.mjs";

const projectUrl = "https://kttguamhznoflzagfutr.supabase.co";
const claims = {
  iss: projectUrl + "/auth/v1",
  aud: "authenticated",
  sub: "11111111-2222-4333-8444-555555555555",
  session_id: "22222222-3333-4444-8555-666666666666",
  role: "authenticated",
  exp: 2_000_000_000,
};

test("accepts a correctly signed-project claim set with authenticated audience", () => {
  assert.deepEqual(
    validateDeviceVerifierClaims(claims, projectUrl, 1_900_000_000),
    { authUserId: claims.sub, authSessionId: claims.session_id },
  );
});

test("accepts the authenticated audience in the supported array form", () => {
  assert.ok(validateDeviceVerifierClaims({ ...claims, aud: ["authenticated"] }, projectUrl, 1_900_000_000));
});

test("rejects a token issued by another Supabase project", () => {
  assert.equal(validateDeviceVerifierClaims({ ...claims, iss: "https://other.supabase.co/auth/v1" }, projectUrl, 1_900_000_000), null);
});

test("rejects anonymous or wrong audiences", () => {
  assert.equal(validateDeviceVerifierClaims({ ...claims, aud: "anon" }, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims({ ...claims, aud: ["anon"] }, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims({ ...claims, is_anonymous: true }, projectUrl, 1_900_000_000), null);
});

test("rejects expired and malformed subject/session claims", () => {
  assert.equal(validateDeviceVerifierClaims({ ...claims, exp: 1_899_999_999 }, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims({ ...claims, sub: "not-a-uuid" }, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims({ ...claims, session_id: "not-a-uuid" }, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims({ ...claims, role: "service_role" }, projectUrl, 1_900_000_000), null);
});

test("accepts an explicitly configured loopback Auth issuer when the Edge runtime uses an internal URL", () => {
  const externalIssuer = "http://127.0.0.1:54321/auth/v1";
  assert.deepEqual(
    validateDeviceVerifierClaims(
      { ...claims, iss: externalIssuer },
      "http://kong:8000",
      1_900_000_000,
      externalIssuer,
    ),
    { authUserId: claims.sub, authSessionId: claims.session_id },
  );
});

test("an explicit Auth issuer remains exact and rejects unsafe overrides", () => {
  const issuer = "https://auth.example.test/auth/v1";
  assert.equal(
    validateDeviceVerifierClaims(
      { ...claims, iss: "https://other.example.test/auth/v1" },
      "http://kong:8000",
      1_900_000_000,
      issuer,
    ),
    null,
  );
  for (const unsafe of [
    "http://auth.example.test/auth/v1",
    "https://user:pass@auth.example.test/auth/v1",
    "https://auth.example.test/other",
    "https://auth.example.test/auth/v1?next=evil",
  ]) {
    assert.equal(
      validateDeviceVerifierClaims({ ...claims, iss: unsafe }, projectUrl, 1_900_000_000, unsafe),
      null,
    );
  }
});

test("rejects malformed claim objects and project URLs", () => {
  assert.equal(validateDeviceVerifierClaims(null, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims(claims, "not-a-url", 1_900_000_000), null);
});
