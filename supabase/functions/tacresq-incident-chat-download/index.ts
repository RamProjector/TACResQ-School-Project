import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

const BUCKET = "incident-chat-attachments";
const MAX_BYTES = 5 * 1024 * 1024;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const PATH = /^[1-9][0-9]*\/[1-9][0-9]*\/[0-9a-f-]{36}\.(jpg|png|webp)$/i;
const MIME = new Set(["image/jpeg", "image/png", "image/webp"]);

function response(body: string, status: number, headers: HeadersInit = {}) {
  return new Response(body, { status, headers: { "content-type": "application/json", "cache-control": "no-store", ...headers } });
}

Deno.serve(async (request) => {
  if (request.method === "OPTIONS") return new Response("ok", { headers: { "access-control-allow-origin": "*", "access-control-allow-headers": "authorization, apikey, content-type, x-client-info", "access-control-allow-methods": "POST, OPTIONS" } });
  if (request.method !== "POST") return response('{"error":"method_not_allowed"}', 405);

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const authorization = request.headers.get("authorization") ?? "";
  const match = /^Bearer\s+(.+)$/i.exec(authorization);
  if (!supabaseUrl || !anonKey || !serviceKey || !match) return response('{"error":"unauthorized"}', 401);

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authorization } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: claimsData, error: claimsError } = await userClient.auth.getClaims(match[1]);
  if (claimsError || !claimsData?.claims) return response('{"error":"unauthorized"}', 401);
  const claims = claimsData.claims as Record<string, unknown>;
  const expectedIssuer = new URL("/auth/v1", supabaseUrl).toString();
  const audience = claims.aud;
  const validAudience = audience === "authenticated" || (Array.isArray(audience) && audience.includes("authenticated"));
  if (claims.iss !== expectedIssuer || !validAudience || claims.role !== "authenticated"
      || claims.is_anonymous === true || typeof claims.sub !== "string" || !UUID.test(claims.sub)
      || typeof claims.session_id !== "string" || !UUID.test(claims.session_id)
      || typeof claims.exp !== "number" || claims.exp <= Math.floor(Date.now() / 1000)) {
    return response('{"error":"unauthorized"}', 401);
  }

  let path = "";
  try {
    const body = await request.json();
    path = typeof body?.path === "string" ? body.path : "";
  } catch {
    return response('{"error":"invalid_request"}', 400);
  }
  if (!PATH.test(path)) return response('{"error":"invalid_attachment_path"}', 400);

  // Forward the caller JWT to Storage. Do not use the service role for the
  // download: Storage RLS must independently authorize this exact object.
  const storageUrl = new URL(`/storage/v1/object/${BUCKET}/${path.split("/").map(encodeURIComponent).join("/")}`, supabaseUrl);
  const storageResponse = await fetch(storageUrl, {
    headers: { apikey: anonKey, Authorization: authorization, Accept: "application/octet-stream" },
  });
  if (!storageResponse.ok) {
    return response('{"error":"attachment_unavailable"}', storageResponse.status === 404 ? 404 : 403);
  }

  const declaredLength = Number(storageResponse.headers.get("content-length"));
  if (Number.isFinite(declaredLength) && declaredLength > MAX_BYTES) {
    return response('{"error":"invalid_attachment_response"}', 502);
  }
  const bytes = new Uint8Array(await storageResponse.arrayBuffer());
  const mime = (storageResponse.headers.get("content-type") ?? "").split(";")[0].trim().toLowerCase();
  if (bytes.byteLength > MAX_BYTES || !MIME.has(mime)) return response('{"error":"invalid_attachment_response"}', 502);
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  const sha256 = Array.from(digest, (value) => value.toString(16).padStart(2, "0")).join("");

  // Only the trusted Edge Function uses service role for the append-only
  // receipt. The database never receives the object path or the image bytes.
  const writer = createClient(supabaseUrl, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });
  const { error: auditError } = await writer.from("incident_chat_download_events").insert({
    actor_auth_user_id: claims.sub,
    auth_session_id: claims.session_id,
    bucket_id: BUCKET,
    object_size_bytes: bytes.byteLength,
    mime_type: mime,
    content_sha256: sha256,
  });
  const headers = new Headers({
    "content-type": mime,
    "content-length": String(bytes.byteLength),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
    "x-tacresq-content-sha256": sha256,
    "x-tacresq-telemetry": auditError ? "unavailable" : "recorded",
  });
  return new Response(bytes, { status: 200, headers });
});
