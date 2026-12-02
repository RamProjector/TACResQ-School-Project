import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { isAllowedAttachmentDownloadPath, validateAttachmentDownloadClaims } from "../_shared/attachment_download_security.mjs";

const BUCKET = "incident-chat-attachments";
const MAX_BYTES = 5 * 1024 * 1024;
const MIME = new Set(["image/jpeg", "image/png", "image/webp"]);

async function readBoundedBody(stream: ReadableStream<Uint8Array> | null, maxBytes: number): Promise<Uint8Array> {
  if (!stream) throw new Error("The Storage response has no body.");
  const reader = stream.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel("Attachment exceeds the permitted size.");
        throw new Error("The Storage response exceeds the permitted size.");
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return bytes;
}

function response(body: string, status: number, headers: HeadersInit = {}) {
  return new Response(body, { status, headers: { "content-type": "application/json", "cache-control": "no-store", ...headers } });
}

Deno.serve(async (request) => {
  // This endpoint is consumed by the native Android client, not browser JavaScript.
  // Do not advertise cross-origin access; native HTTP clients do not perform CORS preflights.
  if (request.method === "OPTIONS") return response('{"error":"method_not_allowed"}', 405);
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
  // getUser(jwt) is supported by the pinned supabase-js version and asks
  // Supabase Auth to validate the token signature and current user state.
  const { data: userData, error: userError } = await userClient.auth.getUser(match[1]);
  if (userError || !userData?.user?.id) return response('{"error":"unauthorized"}', 401);

  // Read session_id only after Auth has independently verified this exact JWT.
  const encodedPayload = match[1].split(".")[1] ?? "";
  let tokenClaims: Record<string, unknown>;
  try {
    const base64 = encodedPayload.replace(/-/g, "+").replace(/_/g, "/");
    tokenClaims = JSON.parse(atob(base64.padEnd(Math.ceil(base64.length / 4) * 4, "=")));
  } catch {
    return response('{"error":"unauthorized"}', 401);
  }
  if (tokenClaims.sub !== userData.user.id) return response('{"error":"unauthorized"}', 401);
  const verifiedClaims = validateAttachmentDownloadClaims(tokenClaims, supabaseUrl);
  if (!verifiedClaims || verifiedClaims.authUserId !== userData.user.id) {
    return response('{"error":"unauthorized"}', 401);
  }

  let path = "";
  try {
    const body = await request.json();
    path = typeof body?.path === "string" ? body.path : "";
  } catch {
    return response('{"error":"invalid_request"}', 400);
  }
  if (!isAllowedAttachmentDownloadPath(path)) return response('{"error":"invalid_attachment_path"}', 400);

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
  let bytes: Uint8Array;
  try {
    // Enforce the cap while consuming the stream. Checking arrayBuffer()
    // afterward would still allow an oversized response to exhaust memory.
    bytes = await readBoundedBody(storageResponse.body, MAX_BYTES);
  } catch {
    return response('{"error":"invalid_attachment_response"}', 502);
  }
  const mime = (storageResponse.headers.get("content-type") ?? "").split(";")[0].trim().toLowerCase();
  if (bytes.byteLength === 0 || !MIME.has(mime)) return response('{"error":"invalid_attachment_response"}', 502);
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  const sha256 = Array.from(digest, (value) => value.toString(16).padStart(2, "0")).join("");

  // Only the trusted Edge Function uses service role for the append-only
  // receipt. The database never receives the object path or the image bytes.
  const writer = createClient(supabaseUrl, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });
  const { error: auditError } = await writer.from("incident_chat_download_events").insert({
    actor_auth_user_id: verifiedClaims.authUserId,
    auth_session_id: verifiedClaims.authSessionId,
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
