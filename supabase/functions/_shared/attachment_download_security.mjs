const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const PATH = /^[1-9][0-9]*\/[1-9][0-9]*\/[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\.(jpg|png|webp)$/i;

export function validateAttachmentDownloadClaims(claims, supabaseUrl, nowSeconds = Math.floor(Date.now() / 1000)) {
  if (!claims || typeof claims !== "object" || Array.isArray(claims)
      || typeof supabaseUrl !== "string" || !supabaseUrl) return null;
  let issuer;
  try { issuer = new URL("/auth/v1", supabaseUrl).toString(); } catch { return null; }
  const audience = claims.aud;
  const authenticatedAudience = audience === "authenticated"
    || (Array.isArray(audience) && audience.includes("authenticated"));
  if (claims.iss !== issuer || !authenticatedAudience || claims.role !== "authenticated"
      || claims.is_anonymous === true || typeof claims.sub !== "string" || !UUID.test(claims.sub)
      || typeof claims.session_id !== "string" || !UUID.test(claims.session_id)
      || typeof claims.exp !== "number" || !Number.isFinite(claims.exp) || claims.exp <= nowSeconds) return null;
  return { authUserId: claims.sub, authSessionId: claims.session_id };
}

export function isAllowedAttachmentDownloadPath(path) {
  return typeof path === "string" && PATH.test(path);
}
