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

test("rejects malformed claim objects and project URLs", () => {
  assert.equal(validateDeviceVerifierClaims(null, projectUrl, 1_900_000_000), null);
  assert.equal(validateDeviceVerifierClaims(claims, "not-a-url", 1_900_000_000), null);
});
