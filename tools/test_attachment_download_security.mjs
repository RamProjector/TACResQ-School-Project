import assert from "node:assert/strict";
import test from "node:test";
import { isAllowedAttachmentDownloadPath, validateAttachmentDownloadClaims } from "../supabase/functions/_shared/attachment_download_security.mjs";

const project = "https://kttguamhznoflzagfutr.supabase.co";
const valid = {
  iss: project + "/auth/v1", aud: "authenticated",
  sub: "11111111-2222-4333-8444-555555555555",
  session_id: "22222222-3333-4444-8555-666666666666",
  role: "authenticated", exp: 2_000_000_000,
};

test("accepts project-bound authenticated claims", () => {
  assert.deepEqual(validateAttachmentDownloadClaims(valid, project, 1_900_000_000), {
    authUserId: valid.sub, authSessionId: valid.session_id,
  });
  assert.ok(validateAttachmentDownloadClaims({ ...valid, aud: ["authenticated"] }, project, 1_900_000_000));
});

test("rejects wrong project, audience, anonymous, role, and expired claims", () => {
  for (const claims of [
    { ...valid, iss: "https://other.supabase.co/auth/v1" },
    { ...valid, aud: "anon" }, { ...valid, is_anonymous: true },
    { ...valid, role: "service_role" }, { ...valid, exp: 1_899_999_999 },
    { ...valid, sub: "bad" }, { ...valid, session_id: "bad" },
  ]) assert.equal(validateAttachmentDownloadClaims(claims, project, 1_900_000_000), null);
  assert.equal(validateAttachmentDownloadClaims(valid, "bad-url", 1_900_000_000), null);
});

test("accepts only deterministic incident/profile/UUID image paths", () => {
  assert.equal(isAllowedAttachmentDownloadPath("1/2/11111111-2222-4333-8444-555555555555.jpg"), true);
  for (const path of ["../1/2/x.jpg", "0/2/11111111-2222-4333-8444-555555555555.jpg",
    "1/2/11111111-2222-4333-8444-555555555555.svg", "1/2/../secret.jpg", "1/2/zzzzzzzz-2222-4333-8444-555555555555.jpg", null]) {
    assert.equal(isAllowedAttachmentDownloadPath(path), false);
  }
});
