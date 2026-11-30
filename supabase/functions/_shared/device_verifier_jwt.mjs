const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/**
 * Validate the claims returned by Supabase auth.getClaims(jwt).
 * Signature verification is performed by Supabase Auth; this function binds
 * the verified claims to this project and the authenticated audience.
 */
export function validateDeviceVerifierClaims(claims, supabaseUrl, nowSeconds = Math.floor(Date.now() / 1000)) {
  if (!claims || typeof claims !== "object" || Array.isArray(claims)
      || typeof supabaseUrl !== "string" || !supabaseUrl) return null;

  let expectedIssuer;
  try {
    expectedIssuer = new URL("/auth/v1", supabaseUrl).toString();
  } catch {
    return null;
  }

  const audience = claims.aud;
  const hasAuthenticatedAudience = audience === "authenticated"
    || (Array.isArray(audience) && audience.includes("authenticated"));

  if (claims.iss !== expectedIssuer || !hasAuthenticatedAudience
      || typeof claims.sub !== "string" || !UUID.test(claims.sub)
      || typeof claims.session_id !== "string" || !UUID.test(claims.session_id)
      || claims.role !== "authenticated"
      || claims.is_anonymous === true
      || typeof claims.exp !== "number" || !Number.isFinite(claims.exp)
      || claims.exp <= nowSeconds) {
    return null;
  }

  return { authUserId: claims.sub, authSessionId: claims.session_id };
}
