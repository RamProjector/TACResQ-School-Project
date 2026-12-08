import { createClient, type SupabaseClient } from "@supabase/supabase-js";

export type TacruRole = "requester" | "responder" | "driver" | "dispatcher" | "admin";
export type AdminManagedRole = Exclude<TacruRole, "admin">;
export interface AdminUser { id: number; name: string; email: string; role: TacruRole; duty_status: DutyStatus | null; account_status: "active" | "suspended"; created_at: string; }
export interface AdminAuditEvent { id: number; actor_user_id: number | null; actor_identity: string; target_user_id: number | null; action: "user_role_changed"; old_role: TacruRole; new_role: TacruRole; reason: string; created_at: string; }
export type AdminInvestigationCategory = "all" | "administrative" | "authentication" | "operations" | "incident" | "assignment";
export type AdminInvestigationSource = "all" | "admin_audit_logs" | "account_lifecycle_audit_logs" | "supabase_auth_audit_logs" | "incident_status_logs" | "incident_claimability_logs" | "incident_request_edit_logs" | "incident_assignment_events" | "app_action_audit_logs" | "device_security_events" | "api_operation_logs" | "fcm_delivery_attempts" | "incident_chat_upload_events";
export interface AdminInvestigationEvent {
  event_id: string;
  source: string;
  category: Exclude<AdminInvestigationCategory, "all">;
  event_type: string;
  occurred_at: string;
  actor_user_id: number | null;
  actor_label: string;
  target_user_id: number | null;
  target_label: string | null;
  incident_id: number | null;
  summary: string;
  details: Record<string, unknown>;
}
export interface AdminInvestigationPage { contract_version: "session_trace_v1"; events: AdminInvestigationEvent[]; total_count: number; }
export interface AdminAccountLifecycleEvent { id: number; actor_profile_id: number; actor_identity: string; target_profile_id: number; target_name: string; action: "account_suspended" | "account_reactivated"; previous_status: "active" | "suspended"; new_status: "active" | "suspended"; reason: string; created_at: string; }
export interface AdminAccountLifecyclePage { events: AdminAccountLifecycleEvent[]; total_count: number; }
export type AdminAccountDeletionStatus = "requested" | "in_review" | "approved" | "rejected" | "withdrawn" | "completed";
export type AdminAccountDeletionAction = "start_review" | "approve" | "reject";
export interface AdminAccountDeletionEvent {
  action: "request_submitted" | "request_withdrawn" | "review_started" | "request_approved" | "request_rejected";
  actor_profile_id: number | null;
  previous_status: AdminAccountDeletionStatus | null;
  new_status: AdminAccountDeletionStatus;
  note: string | null;
  created_at: string;
}
export interface AdminAccountDeletionRequest {
  request_id: string;
  profile_id: number | null;
  requester_name: string;
  status: AdminAccountDeletionStatus;
  reason: string | null;
  requested_at: string;
  reviewed_at: string | null;
  reviewed_by: number | null;
  review_note: string | null;
  completed_at: string | null;
  event_history: AdminAccountDeletionEvent[];
}
export interface AdminAccountDeletionPage {
  requests: AdminAccountDeletionRequest[];
  total_count: number;
}
export interface AccountDeletionSelfRequest {
  request_id: string;
  status: AdminAccountDeletionStatus;
  requested_at: string;
  reviewed_at: string | null;
  review_note: string | null;
  completed_at: string | null;
}
export interface AccountDeletionSubmission {
  request_id: string;
  status: AdminAccountDeletionStatus;
  requested_at: string;
}
export type AdminRecoveryEvidenceType = "backup_created" | "checksum_verified" | "restore_drill_passed" | "restore_drill_failed" | "recovery_configuration_reviewed";
export type AdminRecoveryEvidenceProvider = "supabase_database" | "supabase_storage" | "supabase_auth" | "render" | "fcm" | "other";
export interface AdminRecoveryEvidence {
  id: number;
  evidence_type: AdminRecoveryEvidenceType;
  provider: AdminRecoveryEvidenceProvider;
  evidence_reference: string;
  artifact_sha256: string | null;
  observed_at: string;
  note: string;
  actor_profile_id: number | null;
  auth_session_id: string | null;
  actor_name: string;
  created_at: string;
}
export interface AdminRecoveryEvidencePage {
  events: AdminRecoveryEvidence[];
  total_count: number;
  observed_at: string;
  evidence_semantics: "operator_attested_not_provider_verified";
}
export interface AdminAttachmentInventory {
  observed_at: string;
  bucket: {
    exists: boolean;
    is_public: boolean | null;
    configured_max_bytes: number | null;
    allowed_mime_types: string[] | null;
    versioning_status: string | null;
    has_lifecycle_configuration: boolean | null;
  };
  policy_checks: {
    expected_insert_policy_matches: boolean;
    expected_select_policy_matches: boolean;
    unexpected_permissive_client_policy_count: number;
    unexpected_bucket_count: number;
    bucket_configuration_matches_contract: boolean;
  };
  objects: {
    object_count: number;
    referenced_object_count: number;
    unreferenced_object_count: number;
    pending_unfinalized_object_count: number;
    unreserved_orphan_object_count: number;
    unreserved_orphan_bytes: string;
    path_owner_mismatch_count: number;
    message_metadata_mismatch_count: number;
    reservation_metadata_mismatch_count: number;
    invalid_path_shape_count: number;
    missing_or_invalid_size_count: number;
    over_limit_size_count: number;
    unsupported_mime_type_count: number;
    oldest_object_created_at: string | null;
    newest_object_created_at: string | null;
    total_metadata_bytes: string;
  };
  messages: { messages_with_missing_object_count: number };
  reservations: {
    reservation_count: number;
    active_reservation_count: number;
    expired_unconsumed_reservation_count: number;
    active_reservation_without_object_count: number;
    expired_reservation_without_object_count: number;
    consumed_reservation_without_message_count: number;
    active_reserved_declared_bytes: string;
  };
  inventory_semantics: "live_metadata_aggregate_not_byte_integrity_verified";
}
export interface AdminAttachmentUploadEvent {
  event_id: number;
  actor_profile_id: number | null;
  auth_session_id: string | null;
  actor_name: string;
  bucket_id: "incident-chat-attachments";
  object_size_bytes: number | null;
  mime_type: string | null;
  created_at: string;
}
export interface AdminAttachmentUploadEventsPage {
  events: AdminAttachmentUploadEvent[];
  total_count: number;
  observed_at: string;
  telemetry_semantics: "successful_storage_object_insert_metadata_only_not_download_or_byte_integrity";
}
export interface AdminAttachmentDeletionEvent {
  event_id: number;
  actor_profile_id: number | null;
  auth_session_id: string | null;
  actor_name: string;
  bucket_id: "incident-chat-attachments";
  object_size_bytes: number | null;
  mime_type: string | null;
  deleted_at: string;
}
export interface AdminAttachmentDeletionEventsPage {
  events: AdminAttachmentDeletionEvent[];
  total_count: number;
  observed_at: string;
  telemetry_semantics: "storage_object_delete_metadata_only_not_download_or_byte_integrity";
}
export interface AdminAttachmentDownloadEvent {
  event_id: number;
  actor_profile_id: number | null;
  auth_session_id: string;
  actor_name: string;
  bucket_id: "incident-chat-attachments";
  object_size_bytes: number;
  mime_type: string;
  content_sha256: string;
  downloaded_at: string;
}
export interface AdminAttachmentDownloadEventsPage {
  events: AdminAttachmentDownloadEvent[];
  total_count: number;
  observed_at: string;
  telemetry_semantics: "verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt";
}
export interface AdminAuthSession { session_id: string; created_at: string | null; updated_at: string | null; last_refreshed_at: string | null; aal: string | null; not_after: string | null; record_status: "record_present"; validity_assessment: "not_evaluated"; }
export interface AdminAuthSessionCursor { created_at: string | null; session_id: string; }
export interface AdminAuthSessionPage { items: AdminAuthSession[]; has_more: boolean; next_cursor: AdminAuthSessionCursor | null; source: "supabase_auth_sessions"; source_status: "available"; observed_at: string; status_semantics: string; }
export interface AdminRoleChangeResult { id: number; name: string; email: string; old_role: AdminManagedRole; role: AdminManagedRole; duty_status: DutyStatus | null; }
export type DutyStatus = "off_duty" | "available" | "en_route" | "on_scene" | "transporting";
export type IncidentType = "medical" | "fire" | "vehicular" | "disaster" | "other";
export type IncidentStatus = "pending" | "assigned" | "en_route" | "on_scene" | "transporting" | "resolved" | "cancelled";

export interface TacruProfile {
  id: number;
  name: string;
  email: string;
  phone: string | null;
  role: TacruRole;
  duty_status: DutyStatus | null;
}

export interface Incident {
  id: number;
  type: IncidentType;
  description: string | null;
  latitude: number | null;
  longitude: number | null;
  accuracy_m: number | null;
  location_notes?: string | null;
  location_recorded_at?: string | null;
  status: IncidentStatus;
  requester_name: string | null;
  requester_phone: string | null;
  assigned_to: number | null;
  created_at: string | null;
}

export interface ResponderLocation {
  incident_id: number;
  user_id: number;
  latitude: number;
  longitude: number;
  accuracy_m: number | null;
  recorded_at: string;
}

type TacruDatabase = {
  public: {
    Tables: Record<string, never>;
    Views: Record<string, never>;
    Functions: {
      api_me: { Args: Record<string, never>; Returns: TacruProfile };
      api_all_incidents: { Args: Record<string, never>; Returns: Incident[] };
      api_units: { Args: Record<string, never>; Returns: TacruProfile[] };
      api_assign_incident: { Args: { p_id: number; p_user_id: number }; Returns: Incident };
      api_active_responder_locations: { Args: Record<string, never>; Returns: ResponderLocation[] };
      api_admin_list_users_page: { Args: { p_limit: number; p_offset: number; p_query: string; p_role: string }; Returns: { users: AdminUser[]; total_count: number } };
      api_admin_set_user_role: { Args: { p_user_id: number; p_role: AdminManagedRole; p_reason: string }; Returns: AdminRoleChangeResult };
      api_admin_set_account_status: { Args: { p_target_profile_id: number; p_expected_account_status: "active" | "suspended"; p_account_status: "active" | "suspended"; p_reason: string }; Returns: Record<string, unknown> };
      api_admin_list_audit_logs: { Args: { p_limit: number }; Returns: AdminAuditEvent[] };
      api_admin_list_audit_logs_page: { Args: { p_limit: number; p_offset: number; p_query: string; p_action: string; p_from: string | null; p_to: string | null; p_actor_user_id: number | null; p_target_user_id: number | null }; Returns: { events: AdminAuditEvent[]; total_count: number } };
      api_admin_list_account_lifecycle_events: { Args: { p_limit: number; p_offset: number }; Returns: AdminAccountLifecyclePage };
      api_admin_list_account_deletion_requests: { Args: { p_limit: number; p_offset: number }; Returns: AdminAccountDeletionPage };
      api_admin_review_account_deletion_request: { Args: { p_request_id: string; p_action: AdminAccountDeletionAction; p_note: string | null }; Returns: Record<string, unknown> };
      api_request_account_deletion: { Args: { p_confirmation: string; p_reason: string | null }; Returns: AccountDeletionSubmission };
      api_my_account_deletion_request: { Args: Record<string, never>; Returns: AccountDeletionSelfRequest | null };
      api_withdraw_account_deletion_request: { Args: Record<string, never>; Returns: boolean };
      api_admin_record_recovery_evidence: { Args: { p_evidence_type: AdminRecoveryEvidenceType; p_provider: AdminRecoveryEvidenceProvider; p_evidence_reference: string; p_artifact_sha256: string | null; p_observed_at: string; p_note: string }; Returns: Record<string, unknown> };
      api_admin_list_recovery_evidence: { Args: { p_limit: number; p_offset: number; p_provider: string }; Returns: AdminRecoveryEvidencePage };
      api_admin_list_incident_chat_upload_events: { Args: { p_limit: number; p_offset: number }; Returns: AdminAttachmentUploadEventsPage };
      api_admin_incident_chat_attachment_inventory: { Args: Record<string, never>; Returns: AdminAttachmentInventory };
      api_admin_list_incident_chat_deletion_events: { Args: { p_limit: number; p_offset: number }; Returns: AdminAttachmentDeletionEventsPage };
      api_admin_list_incident_chat_download_events: { Args: { p_limit: number; p_offset: number }; Returns: AdminAttachmentDownloadEventsPage };
      api_admin_list_auth_sessions_page: { Args: { p_target_profile_id: number; p_limit: number; p_before_created_at: string | null; p_before_session_id: string | null }; Returns: AdminAuthSessionPage };
      api_admin_list_device_security: { Args: { p_limit: number; p_offset: number; p_query: string; p_status: string }; Returns: Record<string, unknown> };
      api_admin_revoke_device_binding: { Args: { p_device_id: string; p_reason: string }; Returns: Record<string, unknown> };
      device_security_admin_list_events: { Args: { p_device_id: string | null; p_limit: number; p_offset: number }; Returns: Record<string, unknown> };
      api_admin_list_investigation_events: { Args: { p_limit: number; p_offset: number; p_query: string; p_category: AdminInvestigationCategory; p_source: AdminInvestigationSource; p_from: string | null; p_to: string | null; p_actor_user_id: number | null; p_target_user_id: number | null; p_incident_id: number | null }; Returns: AdminInvestigationPage };
      api_admin_analytics_summary: { Args: { p_from: string; p_to: string }; Returns: AdminAnalyticsSummary };
      api_dependency_health: { Args: Record<string, never>; Returns: string };
      api_my_notifications: { Args: { p_limit: number }; Returns: AdminInboxNotification[] };
      api_my_unread_notifications_page: { Args: { p_limit?: number; p_before_created_at?: string | null; p_before_id?: number | null }; Returns: AdminInboxNotification[] };
      api_mark_notification_read: { Args: { p_notification_id: number }; Returns: boolean };
    };
    Enums: Record<string, never>;
    CompositeTypes: Record<string, never>;
  };
};

interface RuntimeSupabaseConfig {
  supabaseUrl?: string | null;
  supabasePublishableKey?: string | null;
}

function randomNonZeroHex(byteCount: number): string | null {
  if (!globalThis.crypto?.getRandomValues) return null;
  try {
    const bytes = new Uint8Array(byteCount);
    do {
      globalThis.crypto.getRandomValues(bytes);
    } while (bytes.every((value) => value === 0));
    return Array.from(bytes, (value) => value.toString(16).padStart(2, "0")).join("");
  } catch {
    // Tracing is optional; an unavailable random source must not block an API call.
    return null;
  }
}

// A new trace and span are generated for each Supabase HTTP request. This is
// caller-side observability context only; it is never used for authorization.
function createTraceparent(): string | null {
  const traceId = randomNonZeroHex(16);
  const spanId = randomNonZeroHex(8);
  return traceId && spanId ? `00-${traceId}-${spanId}-01` : null;
}

const traceAwareFetch: typeof fetch = (input, init) => {
  const traceparent = createTraceparent();
  if (!traceparent) return globalThis.fetch(input, init);

  const headers = new Headers(input instanceof Request ? input.headers : undefined);
  new Headers(init?.headers).forEach((value, key) => headers.set(key, value));
  headers.set("traceparent", traceparent);
  return globalThis.fetch(input, { ...init, headers });
};

let supabaseClient: SupabaseClient<TacruDatabase> | null = null;
let supabaseHealthConfig: { url: string; publishableKey: string } | null = null;

export async function initializeSupabase(): Promise<boolean> {
  let supabaseUrl = import.meta.env.VITE_SUPABASE_URL?.trim() ?? "";
  let supabasePublishableKey = import.meta.env.VITE_SUPABASE_PUBLISHABLE_KEY?.trim() ?? "";

  if (!supabaseUrl || !supabasePublishableKey) {
    try {
      const response = await fetch("/runtime-config.json", { cache: "no-store" });
      if (response.ok) {
        const runtimeConfig = await response.json() as RuntimeSupabaseConfig;
        supabaseUrl ||= runtimeConfig.supabaseUrl?.trim() ?? "";
        supabasePublishableKey ||= runtimeConfig.supabasePublishableKey?.trim() ?? "";
      }
    } catch {
      // Local Vite development can instead use VITE_SUPABASE_* in .env.local.
    }
  }

  if (!supabaseUrl || !supabasePublishableKey) return false;
  supabaseHealthConfig = { url: supabaseUrl.replace(/\/$/, ''), publishableKey: supabasePublishableKey };
  supabaseClient = createClient<TacruDatabase>(supabaseUrl, supabasePublishableKey, {
    auth: {
      autoRefreshToken: true,
      detectSessionInUrl: true,
      persistSession: true,
    },
    global: {
      fetch: traceAwareFetch,
    },
  });
  return true;
}

export function getSupabase() {
  if (!supabaseClient) {
    throw new Error("Supabase has not been initialized. Configure the Laravel runtime or local VITE_SUPABASE_* values.");
  }
  return supabaseClient;
}

function throwIfError(error: { message: string } | null) {
  if (error) throw new Error(error.message);
}

export async function getMyProfile(): Promise<TacruProfile> {
  const { data, error } = await getSupabase().rpc("api_me", {}, { get: true });
  throwIfError(error);
  if (!data) throw new Error("No TACRU profile is linked to this account.");
  return data as unknown as TacruProfile;
}

export async function getAllIncidents(): Promise<Incident[]> {
  const { data, error } = await getSupabase().rpc("api_all_incidents");
  throwIfError(error);
  return (data as unknown as Incident[] | null) ?? [];
}

export async function getFieldUnits(): Promise<TacruProfile[]> {
  const { data, error } = await getSupabase().rpc("api_units");
  throwIfError(error);
  return (data as unknown as TacruProfile[] | null) ?? [];
}

export async function getActiveResponderLocations(): Promise<ResponderLocation[]> {
  const { data, error } = await getSupabase().rpc("api_active_responder_locations");
  throwIfError(error);
  return (data as unknown as ResponderLocation[] | null) ?? [];
}

export async function assignIncident(incidentId: number, unitId: number): Promise<Incident> {
  const { data, error } = await getSupabase().rpc("api_assign_incident", {
    p_id: incidentId,
    p_user_id: unitId,
  });
  throwIfError(error);
  if (!data) throw new Error("The assignment request returned no incident record.");
  return data as unknown as Incident;
}

function throwAdminError(error: { code?: string; message?: string } | null) {
  if (!error) return;
  if (error.code === "42501" && error.message?.toLowerCase().includes("webauthn")) {
    throw new Error("Verify a registered WebAuthn passkey in Admin Security, then retry this protected action within five minutes. Google Authenticator TOTP remains required.");
  }
  if (error.code === "42501") throw new Error("Administrator access and a verified authenticator session are required.");
  if (error.code === "22023") throw new Error(error.message || "The requested administrative change is not valid.");
  if (error.code === "P0002") throw new Error("The selected account could not be found.");
  if (error.code === "55006") throw new Error("Release or complete this account’s active incident assignments before suspending it.");
  if (error.code === "PGRST202") throw new Error("The audit-history database function is not installed. The database migration must be applied before this page can load.");
  if (error.code === "PGRST301" || error.code === "PGRST302") throw new Error("Your administrator session could not be verified. Sign in again and complete the authenticator check.");
  if (error.code === "57014") throw new Error("The audit query took too long. Narrow the date range or search filters and try again.");
  if (!error.code) throw new Error("The Admin service could not be reached. Check your connection and try again.");
  throw new Error("The Admin service returned an unexpected response (" + error.code + "). Refresh the page; if it continues, contact the system operator.");
}
export interface AdminAnalyticsDailyPoint { day: string; requests: number; }
export interface AdminAnalyticsSummary {
  period_start: string;
  period_end: string;
  reporting_timezone: string;
  total_requests: number;
  pending: number;
  active: number;
  resolved: number;
  cancelled: number;
  average_assignment_minutes: number | null;
  median_assignment_minutes: number | null;
  assigned_request_count: number;
  daily_requests: AdminAnalyticsDailyPoint[];
}

export interface AdminUserPage { users: AdminUser[]; total_count: number; }
export async function getAdminUsersPage(limit: number, offset: number, query: string, role: string): Promise<AdminUserPage> {
  const { data, error } = await getSupabase().rpc("api_admin_list_users_page", { p_limit: limit, p_offset: offset, p_query: query.trim(), p_role: role });
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The Admin service returned an invalid user page.");
  const page = data as unknown as AdminUserPage;
  if (
    !Array.isArray(page.users)
    || !Number.isSafeInteger(page.total_count)
    || page.total_count < 0
    || page.users.length > limit
    || page.total_count < offset + page.users.length
  ) {
    throw new Error("The Admin service returned an invalid user page.");
  }
  const roles = new Set<TacruRole>(["requester", "responder", "driver", "dispatcher", "admin"]);
  const dutyStatuses = new Set<DutyStatus>(["off_duty", "available", "en_route", "on_scene", "transporting"]);
  const userIds = new Set<number>();
  for (const user of page.users) {
    if (
      !user || typeof user !== "object"
      || !Number.isSafeInteger(user.id) || user.id < 1
      || typeof user.name !== "string" || !user.name.trim()
      || typeof user.email !== "string" || !user.email.trim()
      || !roles.has(user.role)
      || (user.duty_status !== null && !dutyStatuses.has(user.duty_status))
      || !["active", "suspended"].includes(user.account_status)
      || typeof user.created_at !== "string"
      || !Number.isFinite(Date.parse(user.created_at))
    ) {
      throw new Error("The Admin service returned an invalid account record.");
    }
    if (userIds.has(user.id)) {
      throw new Error("The Admin service returned duplicate account identifiers.");
    }
    userIds.add(user.id);
  }
  return page;
}
export async function getAdminAuthSessionsPage(
  profileId: number,
  limit = 10,
  cursor: AdminAuthSessionCursor | null = null,
): Promise<AdminAuthSessionPage> {
  if (!Number.isSafeInteger(profileId) || profileId < 1) {
    throw new Error("A valid account is required to retrieve session records.");
  }
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 50) {
    throw new Error("The session page size is outside the allowed range.");
  }
  if (cursor !== null && (
    !cursor || typeof cursor !== "object"
    || typeof cursor.session_id !== "string"
    || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(cursor.session_id)
    || (cursor.created_at !== null
      && (typeof cursor.created_at !== "string" || !Number.isFinite(Date.parse(cursor.created_at))))
  )) {
    throw new Error("The session page cursor is invalid. Refresh the session inventory and retry.");
  }

  const { data, error } = await getSupabase().rpc("api_admin_list_auth_sessions_page", {
    p_target_profile_id: profileId,
    p_limit: limit,
    p_before_created_at: cursor?.created_at ?? null,
    p_before_session_id: cursor?.session_id ?? null,
  });
  if (error?.code === "PGRST202") {
    throw new Error("The Admin session inventory RPC is not visible in this database's API schema cache. Confirm migration 20261127020000 is applied, refresh the schema cache, and reload the Admin portal.");
  }
  throwAdminError(error);

  if (!data || typeof data !== "object") {
    throw new Error("The Admin service returned an invalid session page.");
  }
  const page = data as unknown as AdminAuthSessionPage;
  if (
    !Array.isArray(page.items)
    || page.items.length > limit
    || typeof page.has_more !== "boolean"
    || page.source !== "supabase_auth_sessions"
    || page.source_status !== "available"
    || typeof page.observed_at !== "string"
    || !Number.isFinite(Date.parse(page.observed_at))
    || typeof page.status_semantics !== "string"
    || (page.next_cursor !== null && (
      !page.next_cursor
      || typeof page.next_cursor.session_id !== "string"
      || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(page.next_cursor.session_id)
      || (page.next_cursor.created_at !== null && (
        typeof page.next_cursor.created_at !== "string"
        || !Number.isFinite(Date.parse(page.next_cursor.created_at))
      ))
    ))
    || (page.has_more && page.next_cursor === null)
    || (!page.has_more && page.next_cursor !== null)
  ) {
    throw new Error("The Admin service returned an invalid session page.");
  }

  const seen = new Set<string>();
  let previous: AdminAuthSessionPage["items"][number] | null = null;
  for (const item of page.items) {
    if (
      !item || typeof item !== "object"
      || typeof item.session_id !== "string"
      || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(item.session_id)
      || !["record_present"].includes(item.record_status)
      || item.validity_assessment !== "not_evaluated"
      || (item.aal !== null && !["aal1", "aal2"].includes(item.aal))
      || [item.created_at, item.updated_at, item.last_refreshed_at, item.not_after].some(
        (value) => value !== null && (typeof value !== "string" || !Number.isFinite(Date.parse(value))),
      )
      || seen.has(item.session_id)
    ) {
      throw new Error("The Admin service returned an invalid session record.");
    }
    seen.add(item.session_id);
    if (previous) {
      const previousCreated = previous.created_at === null ? null : Date.parse(previous.created_at);
      const currentCreated = item.created_at === null ? null : Date.parse(item.created_at);
      const previousId = previous.session_id.toLowerCase();
      const currentId = item.session_id.toLowerCase();
      if (
        (previousCreated === null && currentCreated !== null)
        || (previousCreated !== null && currentCreated !== null && (
          currentCreated > previousCreated
          || (currentCreated === previousCreated && currentId >= previousId)
        ))
        || (previousCreated === null && currentCreated === null && currentId >= previousId)
      ) {
        throw new Error("The Admin service returned sessions outside the declared newest-first order.");
      }
    }
    previous = item;
  }

  if (page.has_more && page.items.length !== limit) {
    throw new Error("The Admin service returned an incomplete session cursor.");
  }
  if (page.has_more) {
    const last = page.items[page.items.length - 1];
    if (last?.session_id !== page.next_cursor?.session_id
      || last?.created_at !== page.next_cursor?.created_at) {
      throw new Error("The Admin service returned a mismatched session cursor.");
    }

    // A cursor must move strictly forward through the declared newest-first
    // ordering. This prevents a faulty/stale RPC response from creating an
    // endless Next-page loop that repeatedly returns the same page.
    if (cursor !== null) {
      const incomingCreated = cursor.created_at === null ? null : Date.parse(cursor.created_at);
      const outgoingCreated = page.next_cursor?.created_at === null
        ? null
        : Date.parse(page.next_cursor?.created_at ?? "");
      const incomingId = cursor.session_id.toLowerCase();
      const outgoingId = page.next_cursor?.session_id.toLowerCase() ?? "";
      const advances = incomingCreated === null
        ? outgoingCreated === null && outgoingId < incomingId
        : outgoingCreated === null
          || (outgoingCreated !== null && (
            outgoingCreated < incomingCreated
            || (outgoingCreated === incomingCreated && outgoingId < incomingId)
          ));
      if (!advances) {
        throw new Error("The Admin service returned a session cursor that did not advance. Refresh the session inventory before continuing.");
      }
    }
  }
  return page;
}

export async function setAdminUserRole(userId: number, role: AdminManagedRole, reason: string): Promise<AdminRoleChangeResult> {
  const { data, error } = await getSupabase().rpc("api_admin_set_user_role", { p_user_id: userId, p_role: role, p_reason: reason });
  if (error) {
    if (error.code === "42501" || error.code === "22023" || error.code === "P0002") {
      throwAdminError(error);
    }
    throw new Error("The role change outcome for profile #" + userId + " could not be confirmed. The database may have applied it before the connection was interrupted. Do not retry yet: refresh the account directory, then open Audit Logs, select “Admin role changes”, filter Target profile ID to " + userId + ", and refresh the audit results.");
  }
  if (!data || typeof data !== "object") {
    throw new Error("The role change outcome for profile #" + userId + " could not be confirmed. Do not retry yet: refresh the account directory, then open Audit Logs, select “Admin role changes”, filter Target profile ID to " + userId + ", and refresh the audit results.");
  }
  const result = data as unknown as AdminRoleChangeResult;
  const validRoles = new Set<AdminManagedRole>(["requester", "responder", "driver", "dispatcher"]);
  const expectedDutyStatus: DutyStatus | null = role === "responder" || role === "driver" ? "off_duty" : null;
  if (
    !Number.isSafeInteger(result.id) || result.id !== userId
    || typeof result.name !== "string" || !result.name.trim()
    || typeof result.email !== "string" || !result.email.trim()
    || !validRoles.has(result.old_role)
    || result.old_role === role
    || result.role !== role
    || result.duty_status !== expectedDutyStatus
  ) {
    throw new Error("The role change outcome for profile #" + userId + " could not be confirmed because the service returned an invalid confirmation. Do not retry yet: refresh the account directory, then open Audit Logs, select “Admin role changes”, filter Target profile ID to " + userId + ", and refresh the audit results.");
  }
  return result;
}
export async function setAdminAccountStatus(profileId: number, expectedStatus: "active" | "suspended", status: "active" | "suspended", reason: string): Promise<void> {
  const { data, error } = await getSupabase().rpc("api_admin_set_account_status", {
    p_target_profile_id: profileId, p_expected_account_status: expectedStatus, p_account_status: status, p_reason: reason,
  });
  if (error) {
    if (error.code === "40001") throw new Error("This account was changed by another administrator. Refresh the directory and review its current status before trying again.");
    if (["42501", "22023", "P0002", "55006"].includes(error.code ?? "")) throwAdminError(error);
    throw new Error("The account status change for profile #" + profileId + " could not be confirmed. Refresh the directory and lifecycle history before retrying.");
  }
  const result = data as Record<string, unknown> | null;
  if (!result || !["changed", "unchanged"].includes(String(result.status))
    || result.target_profile_id !== profileId || result.account_status !== status) {
    throw new Error("The account status change for profile #" + profileId + " returned an invalid confirmation. Refresh the directory and lifecycle history before retrying.");
  }
}
export async function getAdminAnalyticsSummary(from: string, to: string): Promise<AdminAnalyticsSummary> {
  const { data, error } = await getSupabase().rpc("api_admin_analytics_summary", {
    p_from: from,
    p_to: to,
  });
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The analytics service returned an invalid summary.");
  const summary = data as unknown as AdminAnalyticsSummary;
  const counts = [summary.total_requests, summary.pending, summary.active, summary.resolved, summary.cancelled, summary.assigned_request_count];
  const validTimestamp = (value: unknown) => typeof value === "string" && Number.isFinite(Date.parse(value));
  const validDuration = (value: unknown) => value === null || (typeof value === "number" && Number.isFinite(value) && value >= 0);
  const validDailyPoints = Array.isArray(summary.daily_requests)
    && summary.daily_requests.every((point) =>
      point !== null
      && typeof point === "object"
      && typeof point.day === "string"
      && /^\d{4}-\d{2}-\d{2}$/.test(point.day)
      && Number.isFinite(Date.parse(point.day + "T00:00:00Z"))
      && new Date(point.day + "T00:00:00Z").toISOString().slice(0, 10) === point.day
      && Number.isSafeInteger(point.requests)
      && point.requests >= 0
    );
  const dailyTotal = validDailyPoints
    ? summary.daily_requests.reduce((total, point) => total + point.requests, 0)
    : -1;
  if (!counts.every((value) => Number.isSafeInteger(value) && value >= 0)
      || !validTimestamp(summary.period_start)
      || !validTimestamp(summary.period_end)
      || Date.parse(summary.period_end) <= Date.parse(summary.period_start)
      || summary.reporting_timezone !== "Asia/Manila"
      || !validDuration(summary.average_assignment_minutes)
      || !validDuration(summary.median_assignment_minutes)
      || summary.assigned_request_count > summary.total_requests
      || (summary.assigned_request_count === 0 && (summary.average_assignment_minutes !== null || summary.median_assignment_minutes !== null))
      || (summary.assigned_request_count > 0 && (summary.average_assignment_minutes === null || summary.median_assignment_minutes === null))
      || summary.pending + summary.active + summary.resolved + summary.cancelled > summary.total_requests
      || !validDailyPoints
      || dailyTotal !== summary.total_requests) {
    throw new Error("The analytics service returned invalid aggregate values.");
  }
  return summary;
}

export async function getAdminAttachmentInventory(): Promise<AdminAttachmentInventory> {
  const { data, error } = await getSupabase().rpc("api_admin_incident_chat_attachment_inventory");
  if (error?.code === "PGRST202") {
    throw new Error("Live attachment inventory is unavailable until migration 20261130230000 is applied and the API schema cache is refreshed.");
  }
  throwAdminError(error);
  if (!isRecord(data) || data.inventory_semantics !== "live_metadata_aggregate_not_byte_integrity_verified"
    || !isDeviceSecurityTimestamp(data.observed_at)
    || !isRecord(data.bucket) || typeof data.bucket.exists !== "boolean"
    || (data.bucket.is_public !== null && typeof data.bucket.is_public !== "boolean")
    || (data.bucket.configured_max_bytes !== null
      && (!Number.isSafeInteger(data.bucket.configured_max_bytes) || (data.bucket.configured_max_bytes as number) < 1))
    || (data.bucket.allowed_mime_types !== null
      && (!Array.isArray(data.bucket.allowed_mime_types)
        || !data.bucket.allowed_mime_types.every((item) => typeof item === "string")))
    || (data.bucket.versioning_status !== null && typeof data.bucket.versioning_status !== "string")
    || (data.bucket.has_lifecycle_configuration !== null && typeof data.bucket.has_lifecycle_configuration !== "boolean")
    || !isRecord(data.policy_checks)
    || typeof data.policy_checks.expected_insert_policy_matches !== "boolean"
    || typeof data.policy_checks.expected_select_policy_matches !== "boolean"
    || !Number.isSafeInteger(data.policy_checks.unexpected_permissive_client_policy_count)
    || (data.policy_checks.unexpected_permissive_client_policy_count as number) < 0
    || !Number.isSafeInteger(data.policy_checks.unexpected_bucket_count)
    || (data.policy_checks.unexpected_bucket_count as number) < 0
    || typeof data.policy_checks.bucket_configuration_matches_contract !== "boolean"
    || !isRecord(data.objects) || !isRecord(data.messages) || !isRecord(data.reservations)) {
    throw new Error("The live attachment inventory returned an invalid response.");
  }
  const objects = data.objects as Record<string, unknown>;
  const messages = data.messages as Record<string, unknown>;
  const reservations = data.reservations as Record<string, unknown>;
  const countFields = [
    "object_count", "referenced_object_count", "unreferenced_object_count",
    "pending_unfinalized_object_count", "unreserved_orphan_object_count",
    "path_owner_mismatch_count", "message_metadata_mismatch_count",
    "reservation_metadata_mismatch_count", "invalid_path_shape_count",
    "missing_or_invalid_size_count", "over_limit_size_count", "unsupported_mime_type_count",
  ];
  const reservationCountFields = [
    "reservation_count", "active_reservation_count", "expired_unconsumed_reservation_count",
    "active_reservation_without_object_count", "expired_reservation_without_object_count",
    "consumed_reservation_without_message_count",
  ];
  if (!countFields.every((field) => Number.isSafeInteger(objects[field]) && (objects[field] as number) >= 0)
    || !reservationCountFields.every((field) => Number.isSafeInteger(reservations[field]) && (reservations[field] as number) >= 0)
    || !Number.isSafeInteger(data.messages.messages_with_missing_object_count)
    || (data.messages.messages_with_missing_object_count as number) < 0
    || !["unreserved_orphan_bytes", "total_metadata_bytes"].every((field) => typeof objects[field] === "string" && /^\d+$/.test(objects[field] as string))
    || typeof data.reservations.active_reserved_declared_bytes !== "string"
    || !/^\d+$/.test(data.reservations.active_reserved_declared_bytes)
    || (data.objects.oldest_object_created_at !== null && !isDeviceSecurityTimestamp(data.objects.oldest_object_created_at))
    || (data.objects.newest_object_created_at !== null && !isDeviceSecurityTimestamp(data.objects.newest_object_created_at))) {
    throw new Error("The live attachment inventory returned invalid aggregate values.");
  }
  if (data.bucket.exists === false && (data.objects.object_count as number) !== 0) {
    throw new Error("The live attachment inventory reports objects for a missing bucket.");
  }
  return data as unknown as AdminAttachmentInventory;
}

export async function getAdminIncidentChatUploadEventsPage(
  limit: number,
  offset: number,
): Promise<AdminAttachmentUploadEventsPage> {
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 100
    || !Number.isSafeInteger(offset) || offset < 0 || offset > 100000) {
    throw new Error("The attachment upload event page is outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("api_admin_list_incident_chat_upload_events", {
    p_limit: limit, p_offset: offset,
  });
  if (error?.code === "PGRST202") {
    throw new Error("Trusted upload telemetry is unavailable until migration 20261130235000 is applied and the API schema cache is refreshed.");
  }
  throwAdminError(error);
  if (!isRecord(data) || data.telemetry_semantics !== "successful_storage_object_insert_metadata_only_not_download_or_byte_integrity"
    || !Array.isArray(data.events)
    || !Number.isSafeInteger(data.total_count) || (data.total_count as number) < 0
    || data.events.length > limit || (data.total_count as number) < offset + data.events.length
    || data.events.length !== Math.min(limit, Math.max(0, (data.total_count as number) - offset))
    || !isDeviceSecurityTimestamp(data.observed_at)) {
    throw new Error("The trusted upload telemetry service returned an invalid page.");
  }
  const events: AdminAttachmentUploadEvent[] = [];
  const ids = new Set<number>();
  let previous: AdminAttachmentUploadEvent | null = null;
  for (const raw of data.events) {
    if (!isRecord(raw)
      || !Number.isSafeInteger(raw.event_id) || (raw.event_id as number) < 1
      || (raw.actor_profile_id !== null
        && (!Number.isSafeInteger(raw.actor_profile_id) || (raw.actor_profile_id as number) < 1))
      || (raw.auth_session_id !== null && (typeof raw.auth_session_id !== "string"
        || !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(raw.auth_session_id)))
      || typeof raw.actor_name !== "string" || raw.actor_name.trim() !== raw.actor_name || raw.actor_name.length < 1 || raw.actor_name.length > 200
      || raw.bucket_id !== "incident-chat-attachments"
      || (raw.object_size_bytes !== null
        && (!Number.isSafeInteger(raw.object_size_bytes) || (raw.object_size_bytes as number) < 0))
      || (raw.mime_type !== null
        && (typeof raw.mime_type !== "string" || raw.mime_type.length > 127
          || !/^[A-Za-z0-9.+-]+\/[A-Za-z0-9.+-]+$/.test(raw.mime_type)))
      || !isDeviceSecurityTimestamp(raw.created_at)
      || ids.has(raw.event_id as number)) {
      throw new Error("The trusted upload telemetry service returned an invalid event.");
    }
    const event = raw as unknown as AdminAttachmentUploadEvent;
    if (previous) {
      const priorTime = Date.parse(previous.created_at);
      const currentTime = Date.parse(event.created_at);
      if (currentTime > priorTime || (currentTime === priorTime && event.event_id >= previous.event_id)) {
        throw new Error("The trusted upload telemetry page is not in newest-first order.");
      }
    }
    ids.add(event.event_id);
    events.push(event);
    previous = event;
  }
  return data as unknown as AdminAttachmentUploadEventsPage;
}

export async function getAdminIncidentChatDeletionEventsPage(
  limit: number,
  offset: number,
): Promise<AdminAttachmentDeletionEventsPage> {
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 100
    || !Number.isSafeInteger(offset) || offset < 0 || offset > 100000) {
    throw new Error("The attachment deletion event page is outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("api_admin_list_incident_chat_deletion_events", {
    p_limit: limit, p_offset: offset,
  });
  if (error?.code === "PGRST202") {
    throw new Error("Trusted deletion telemetry is unavailable until migration 20261201010000 is applied and the API schema cache is refreshed.");
  }
  throwAdminError(error);
  if (!isRecord(data) || data.telemetry_semantics !== "storage_object_delete_metadata_only_not_download_or_byte_integrity"
    || !Array.isArray(data.events)
    || !Number.isSafeInteger(data.total_count) || (data.total_count as number) < 0
    || data.events.length > limit || (data.total_count as number) < offset + data.events.length
    || data.events.length !== Math.min(limit, Math.max(0, (data.total_count as number) - offset))
    || !isDeviceSecurityTimestamp(data.observed_at)) {
    throw new Error("The trusted deletion telemetry service returned an invalid page.");
  }
  const events: AdminAttachmentDeletionEvent[] = [];
  const ids = new Set<number>();
  let previous: AdminAttachmentDeletionEvent | null = null;
  for (const raw of data.events) {
    if (!isRecord(raw)
      || !Number.isSafeInteger(raw.event_id) || (raw.event_id as number) < 1
      || (raw.actor_profile_id !== null
        && (!Number.isSafeInteger(raw.actor_profile_id) || (raw.actor_profile_id as number) < 1))
      || (raw.auth_session_id !== null && (typeof raw.auth_session_id !== "string"
        || !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(raw.auth_session_id)))
      || typeof raw.actor_name !== "string" || raw.actor_name.trim() !== raw.actor_name || raw.actor_name.length < 1 || raw.actor_name.length > 200
      || raw.bucket_id !== "incident-chat-attachments"
      || (raw.object_size_bytes !== null
        && (!Number.isSafeInteger(raw.object_size_bytes) || (raw.object_size_bytes as number) < 0))
      || (raw.mime_type !== null
        && (typeof raw.mime_type !== "string" || raw.mime_type.length > 127
          || !/^[A-Za-z0-9.+-]+\/[A-Za-z0-9.+-]+$/.test(raw.mime_type)))
      || !isDeviceSecurityTimestamp(raw.deleted_at)
      || ids.has(raw.event_id as number)) {
      throw new Error("The trusted deletion telemetry service returned an invalid event.");
    }
    const event = raw as unknown as AdminAttachmentDeletionEvent;
    if (previous) {
      const priorTime = Date.parse(previous.deleted_at);
      const currentTime = Date.parse(event.deleted_at);
      if (currentTime > priorTime || (currentTime === priorTime && event.event_id >= previous.event_id)) {
        throw new Error("The trusted deletion telemetry page is not in newest-first order.");
      }
    }
    ids.add(event.event_id);
    events.push(event);
    previous = event;
  }
  return data as unknown as AdminAttachmentDeletionEventsPage;
}

export async function getAdminIncidentChatDownloadEventsPage(
  limit: number,
  offset: number,
): Promise<AdminAttachmentDownloadEventsPage> {
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 100
    || !Number.isSafeInteger(offset) || offset < 0 || offset > 100000) {
    throw new Error("The attachment download event page is outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("api_admin_list_incident_chat_download_events", {
    p_limit: limit, p_offset: offset,
  });
  if (error?.code === "PGRST202") {
    throw new Error("Trusted download telemetry is unavailable until migration 20261201070000 is applied and the API schema cache is refreshed.");
  }
  throwAdminError(error);
  if (!isRecord(data) || data.telemetry_semantics !== "verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt"
    || !Array.isArray(data.events)
    || !Number.isSafeInteger(data.total_count) || (data.total_count as number) < 0
    || data.events.length > limit || (data.total_count as number) < offset + data.events.length
    || data.events.length !== Math.min(limit, Math.max(0, (data.total_count as number) - offset))
    || !isDeviceSecurityTimestamp(data.observed_at)) {
    throw new Error("The trusted download telemetry service returned an invalid page.");
  }
  const events: AdminAttachmentDownloadEvent[] = [];
  const ids = new Set<number>();
  let previous: AdminAttachmentDownloadEvent | null = null;
  for (const raw of data.events) {
    if (!isRecord(raw)
      || !Number.isSafeInteger(raw.event_id) || (raw.event_id as number) < 1
      || (raw.actor_profile_id !== null
        && (!Number.isSafeInteger(raw.actor_profile_id) || (raw.actor_profile_id as number) < 1))
      || typeof raw.auth_session_id !== "string"
      || !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(raw.auth_session_id)
      || typeof raw.actor_name !== "string" || raw.actor_name.trim() !== raw.actor_name || raw.actor_name.length < 1 || raw.actor_name.length > 200
      || raw.bucket_id !== "incident-chat-attachments"
      || !Number.isSafeInteger(raw.object_size_bytes) || (raw.object_size_bytes as number) < 0 || (raw.object_size_bytes as number) > 5 * 1024 * 1024
      || typeof raw.mime_type !== "string" || !["image/jpeg", "image/png", "image/webp"].includes(raw.mime_type)
      || typeof raw.content_sha256 !== "string" || !/^[0-9a-f]{64}$/.test(raw.content_sha256)
      || !isDeviceSecurityTimestamp(raw.downloaded_at)
      || ids.has(raw.event_id as number)) {
      throw new Error("The trusted download telemetry service returned an invalid event.");
    }
    const event = raw as unknown as AdminAttachmentDownloadEvent;
    if (previous) {
      const priorTime = Date.parse(previous.downloaded_at);
      const currentTime = Date.parse(event.downloaded_at);
      if (currentTime > priorTime || (currentTime === priorTime && event.event_id >= previous.event_id)) {
        throw new Error("The trusted download telemetry page is not in newest-first order.");
      }
    }
    ids.add(event.event_id);
    events.push(event);
    previous = event;
  }
  return data as unknown as AdminAttachmentDownloadEventsPage;
}

export async function getAdminRecoveryEvidencePage(
  limit: number,
  offset: number,
  provider: AdminRecoveryEvidenceProvider | "all",
): Promise<AdminRecoveryEvidencePage> {
  const { data, error } = await getSupabase().rpc("api_admin_list_recovery_evidence", {
    p_limit: limit, p_offset: offset, p_provider: provider,
  });
  if (error?.code === "PGRST202") {
    throw new Error("The recovery evidence register is not available in this database. Apply migration 20261130170000 and refresh the API schema cache.");
  }
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The recovery evidence service returned an invalid page.");
  const page = data as unknown as AdminRecoveryEvidencePage;
  if (page.evidence_semantics !== "operator_attested_not_provider_verified"
    || !Array.isArray(page.events)
    || !Number.isSafeInteger(page.total_count) || page.total_count < 0
    || page.events.length > limit || page.total_count < offset + page.events.length
    || typeof page.observed_at !== "string" || !Number.isFinite(Date.parse(page.observed_at))) {
    throw new Error("The recovery evidence service returned an invalid page.");
  }
  const eventIds = new Set<number>();
  let previousEvent: AdminRecoveryEvidence | null = null;
  for (const event of page.events) {
    if (!event || !Number.isSafeInteger(event.id) || event.id < 1 || eventIds.has(event.id)
      || !["backup_created", "checksum_verified", "restore_drill_passed", "restore_drill_failed", "recovery_configuration_reviewed"].includes(event.evidence_type)
      || !["supabase_database", "supabase_storage", "supabase_auth", "render", "fcm", "other"].includes(event.provider)
      || typeof event.evidence_reference !== "string" || event.evidence_reference.trim() !== event.evidence_reference
      || event.evidence_reference.length < 1 || event.evidence_reference.length > 240
      || /[\u0000-\u001f\u007f]/.test(event.evidence_reference) || /https?:\/\//i.test(event.evidence_reference)
      || (event.artifact_sha256 !== null && (typeof event.artifact_sha256 !== "string" || !/^[0-9a-f]{64}$/.test(event.artifact_sha256)))
      || (event.evidence_type === "checksum_verified" && event.artifact_sha256 === null)
      || typeof event.observed_at !== "string" || !Number.isFinite(Date.parse(event.observed_at))
      || Date.parse(event.observed_at) > Date.parse(page.observed_at) + 5 * 60_000
      || typeof event.note !== "string" || event.note.length > 500 || /[\u0000-\u001f\u007f]/.test(event.note) || /https?:\/\//i.test(event.note)
      || (event.actor_profile_id !== null && (!Number.isSafeInteger(event.actor_profile_id) || event.actor_profile_id < 1))
      || typeof event.actor_name !== "string" || event.actor_name.trim() !== event.actor_name
      || event.actor_name.length < 1 || event.actor_name.length > 255
      || /[\u0000-\u001f\u007f]/.test(event.actor_name)
      || typeof event.created_at !== "string" || !Number.isFinite(Date.parse(event.created_at))
      || Date.parse(event.observed_at) < Date.parse("2000-01-01T00:00:00Z")
      || Date.parse(event.created_at) > Date.parse(page.observed_at) + 5 * 60_000) {
      throw new Error("The recovery evidence service returned an invalid event.");
    }
    const observedTime = Date.parse(event.observed_at);
    const createdTime = Date.parse(event.created_at);
    if (previousEvent) {
      const previousCreatedTime = Date.parse(previousEvent.created_at);
      // The RPC promises newest-first ordering with ID as a deterministic
      // tie-breaker. Reject reordered/duplicated pages rather than silently
      // presenting a misleading evidence timeline.
      if (createdTime > previousCreatedTime
        || (createdTime === previousCreatedTime && event.id >= previousEvent.id)) {
        throw new Error("The recovery evidence service returned an incorrectly ordered history page.");
      }
    }
    if (event.note.trim() !== event.note || event.actor_name.trim() !== event.actor_name
      || observedTime < Date.parse("2000-01-01T00:00:00Z")
      || createdTime < Date.parse("2000-01-01T00:00:00Z")) {
      throw new Error("The recovery evidence service returned an invalid event.");
    }
    eventIds.add(event.id);
    previousEvent = event;
  }
  return page;
}

export async function recordAdminRecoveryEvidence(input: {
  evidenceType: AdminRecoveryEvidenceType;
  provider: AdminRecoveryEvidenceProvider;
  reference: string;
  sha256: string | null;
  observedAt: string;
  note: string;
}): Promise<void> {
  const { data, error } = await getSupabase().rpc("api_admin_record_recovery_evidence", {
    p_evidence_type: input.evidenceType,
    p_provider: input.provider,
    p_evidence_reference: input.reference.trim(),
    p_artifact_sha256: input.sha256,
    p_observed_at: input.observedAt,
    p_note: input.note.trim(),
  });
  if (error?.code === "PGRST202") {
    throw new Error("The recovery evidence register is not available in this database. Apply migration 20261130170000 and refresh the API schema cache.");
  }
  throwAdminError(error);
  const result = data as Record<string, unknown> | null;
  if (!result || !Number.isSafeInteger(result.id) || Number(result.id) < 1
    || result.evidence_type !== input.evidenceType
    || result.provider !== input.provider
    || result.evidence_reference !== input.reference.trim()
    || result.artifact_sha256 !== input.sha256
    || result.note !== input.note.trim()
    || typeof result.observed_at !== "string" || !Number.isFinite(Date.parse(result.observed_at))
    || Date.parse(result.observed_at) !== Date.parse(input.observedAt)
    || typeof result.created_at !== "string" || !Number.isFinite(Date.parse(result.created_at))
    || typeof result.actor_profile_id !== "number" || !Number.isSafeInteger(result.actor_profile_id)
    || result.actor_profile_id < 1) {
    throw new Error("The recovery evidence service did not return a valid saved-record confirmation. Refresh the evidence history before retrying.");
  }
}

export async function getAdminInvestigationEventsPage(
  limit: number,
  offset: number,
  query: string,
  category: AdminInvestigationCategory,
  source: AdminInvestigationSource,
  from: string | null,
  to: string | null,
  actorUserId: number | null,
  targetUserId: number | null,
  incidentId: number | null,
): Promise<AdminInvestigationPage> {
  const { data, error } = await getSupabase().rpc("api_admin_list_investigation_events", {
    p_limit: limit,
    p_offset: offset,
    p_query: query.trim(),
    p_category: category,
    p_source: source,
    p_from: from,
    p_to: to,
    p_actor_user_id: actorUserId,
    p_target_user_id: targetUserId,
    p_incident_id: incidentId,
  });
  if (error?.code === "PGRST202") {
    throw new Error("The Admin investigation reader is not visible in this database's API schema cache. Confirm migration 20261127080000 is applied, refresh the schema cache, and reload the Admin portal.");
  }
  throwAdminError(error);
  if (!data || typeof data !== "object") {
    throw new Error("The investigation service returned an invalid page.");
  }
  const page = data as unknown as AdminInvestigationPage;
  if (page.contract_version !== "session_trace_v1") {
    throw new Error("This database's Admin investigation feed does not include the reviewed session and trace correlation contract. Apply migration 20261127080000 and refresh the Admin portal before relying on cross-source searches.");
  }
  if (
    !Array.isArray(page.events)
    || !Number.isSafeInteger(page.total_count)
    || page.total_count < 0
    || page.events.length > limit
    || page.total_count < offset + page.events.length
  ) {
    throw new Error("The investigation service returned an invalid page.");
  }
  const categories = new Set(["administrative", "authentication", "operations", "incident", "assignment"]);
  const eventIds = new Set<string>();
  for (const event of page.events) {
    if (
      !event || typeof event !== "object"
      || typeof event.event_id !== "string" || !event.event_id
      || typeof event.source !== "string" || !event.source
      || !categories.has(event.category)
      || typeof event.event_type !== "string" || !event.event_type
      || typeof event.occurred_at !== "string" || !Number.isFinite(Date.parse(event.occurred_at))
      || typeof event.actor_label !== "string"
      || (event.target_label !== null && typeof event.target_label !== "string")
      || typeof event.summary !== "string"
      || (event.actor_user_id !== null && (!Number.isSafeInteger(event.actor_user_id) || event.actor_user_id < 1))
      || (event.target_user_id !== null && (!Number.isSafeInteger(event.target_user_id) || event.target_user_id < 1))
      || (event.incident_id !== null && (!Number.isSafeInteger(event.incident_id) || event.incident_id < 1))
      || !event.details || typeof event.details !== "object" || Array.isArray(event.details)
    ) {
      throw new Error("The investigation service returned an invalid event.");
    }
    if (eventIds.has(event.event_id)) {
      throw new Error("The investigation service returned duplicate event identifiers.");
    }
    eventIds.add(event.event_id);
  }
  return page;
}

export async function getAdminAccountLifecycleEvents(limit = 5, offset = 0): Promise<AdminAccountLifecyclePage> {
  const { data, error } = await getSupabase().rpc("api_admin_list_account_lifecycle_events", {
    p_limit: limit,
    p_offset: offset,
  });
  if (error?.code === "PGRST202") {
    throw new Error("Account lifecycle history will appear after the reviewed database migration is applied.");
  }
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The account lifecycle service returned an invalid page.");
  const page = data as unknown as AdminAccountLifecyclePage;
  if (!Array.isArray(page.events) || !Number.isSafeInteger(page.total_count) || page.total_count < 0 || page.events.length > limit || page.total_count < offset + page.events.length) {
    throw new Error("The account lifecycle service returned an invalid page.");
  }
  const ids = new Set<number>();
  for (const event of page.events) {
    if (!event || !Number.isSafeInteger(event.id) || event.id < 1 || ids.has(event.id)
      || !Number.isSafeInteger(event.actor_profile_id) || event.actor_profile_id < 1
      || !Number.isSafeInteger(event.target_profile_id) || event.target_profile_id < 1
      || typeof event.actor_identity !== "string" || !event.actor_identity.trim()
      || typeof event.target_name !== "string" || !event.target_name.trim()
      || !["account_suspended", "account_reactivated"].includes(event.action)
      || !["active", "suspended"].includes(event.previous_status)
      || !["active", "suspended"].includes(event.new_status)
      || typeof event.reason !== "string" || event.reason.length < 10 || event.reason.length > 500
      || typeof event.created_at !== "string" || !Number.isFinite(Date.parse(event.created_at))) {
      throw new Error("The account lifecycle service returned an invalid event.");
    }
    ids.add(event.id);
  }
  return page;
}

function isAccountDeletionStatus(value: unknown): value is AdminAccountDeletionStatus {
  return typeof value === "string" && ["requested", "in_review", "approved", "rejected", "withdrawn", "completed"].includes(value);
}

export async function getMyAccountDeletionRequest(): Promise<AccountDeletionSelfRequest | null> {
  const { data, error } = await getSupabase().rpc("api_my_account_deletion_request", {}, { get: true });
  if (error?.code === "PGRST202") throw new Error("Account-deletion status is unavailable until the reviewed account-deletion migration is applied.");
  throwAdminError(error);
  if (data === null) return null;
  if (!data || typeof data !== "object") throw new Error("The account-deletion status service returned an invalid response.");
  const request = data as unknown as AccountDeletionSelfRequest;
  if (typeof request.request_id !== "string" || !/^[0-9a-f-]{36}$/i.test(request.request_id)
    || !isAccountDeletionStatus(request.status)
    || typeof request.requested_at !== "string" || !Number.isFinite(Date.parse(request.requested_at))
    || (request.reviewed_at !== null && !Number.isFinite(Date.parse(request.reviewed_at)))
    || (request.completed_at !== null && !Number.isFinite(Date.parse(request.completed_at)))
    || (request.review_note !== null && typeof request.review_note !== "string")) {
    throw new Error("The account-deletion status service returned an invalid request.");
  }
  return request;
}

export async function submitMyAccountDeletionRequest(reason: string | null): Promise<AccountDeletionSubmission> {
  const normalizedReason = reason?.trim().slice(0, 500) || null;
  const { data, error } = await getSupabase().rpc("api_request_account_deletion", {
    p_confirmation: "DELETE",
    p_reason: normalizedReason,
  });
  if (error?.code === "PGRST202") throw new Error("Account-deletion requests are unavailable until the reviewed account-deletion migration is applied.");
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The account-deletion service returned an invalid submission.");
  const result = data as unknown as AccountDeletionSubmission;
  if (typeof result.request_id !== "string" || !/^[0-9a-f-]{36}$/i.test(result.request_id)
    || !isAccountDeletionStatus(result.status)
    || typeof result.requested_at !== "string" || !Number.isFinite(Date.parse(result.requested_at))) {
    throw new Error("The account-deletion service returned an invalid submission.");
  }
  return result;
}

export async function withdrawMyAccountDeletionRequest(): Promise<boolean> {
  const { data, error } = await getSupabase().rpc("api_withdraw_account_deletion_request");
  if (error?.code === "PGRST202") throw new Error("Account-deletion withdrawal is unavailable until the reviewed account-deletion migration is applied.");
  throwAdminError(error);
  if (typeof data !== "boolean") throw new Error("The account-deletion service returned an invalid withdrawal response.");
  return data;
}

export async function getAdminAccountDeletionRequests(limit = 25, offset = 0): Promise<AdminAccountDeletionPage> {
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 100 || !Number.isSafeInteger(offset) || offset < 0 || offset > 1_000_000) {
    throw new Error("Account-deletion request pagination is outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("api_admin_list_account_deletion_requests", {
    p_limit: limit,
    p_offset: offset,
  });
  if (error?.code === "PGRST202") {
    throw new Error("Account-deletion review is unavailable until migration 20261208100000 is applied and the API schema cache is refreshed.");
  }
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The account-deletion service returned an invalid page.");
  const page = data as unknown as AdminAccountDeletionPage;
  if (!Array.isArray(page.requests) || !Number.isSafeInteger(page.total_count) || page.total_count < 0
    || page.requests.length > limit || page.total_count < offset + page.requests.length) {
    throw new Error("The account-deletion service returned an invalid page.");
  }
  const statuses = new Set<AdminAccountDeletionStatus>(["requested", "in_review", "approved", "rejected", "withdrawn", "completed"]);
  const actions = new Set<AdminAccountDeletionEvent["action"]>(["request_submitted", "request_withdrawn", "review_started", "request_approved", "request_rejected"]);
  const ids = new Set<string>();
  for (const request of page.requests) {
    if (!request || typeof request.request_id !== "string" || !/^[0-9a-f-]{36}$/i.test(request.request_id)
      || ids.has(request.request_id) || (request.profile_id !== null && (!Number.isSafeInteger(request.profile_id) || request.profile_id < 1))
      || typeof request.requester_name !== "string" || !request.requester_name.trim()
      || !statuses.has(request.status)
      || (request.reason !== null && typeof request.reason !== "string")
      || typeof request.requested_at !== "string" || !Number.isFinite(Date.parse(request.requested_at))
      || (request.reviewed_at !== null && !Number.isFinite(Date.parse(request.reviewed_at)))
      || (request.completed_at !== null && !Number.isFinite(Date.parse(request.completed_at)))
      || !Array.isArray(request.event_history)) {
      throw new Error("The account-deletion service returned an invalid request.");
    }
    ids.add(request.request_id);
    let previousEventTime = Number.NEGATIVE_INFINITY;
    for (const event of request.event_history) {
      const eventTime = Date.parse(event.created_at);
      if (!event || !actions.has(event.action) || !statuses.has(event.new_status)
        || (event.previous_status !== null && !statuses.has(event.previous_status))
        || (event.actor_profile_id !== null && (!Number.isSafeInteger(event.actor_profile_id) || event.actor_profile_id < 1))
        || (event.note !== null && typeof event.note !== "string")
        || !Number.isFinite(eventTime) || eventTime < previousEventTime) {
        throw new Error("The account-deletion service returned invalid request history.");
      }
      previousEventTime = eventTime;
    }
  }
  return page;
}

export async function reviewAdminAccountDeletionRequest(
  requestId: string,
  action: AdminAccountDeletionAction,
  note: string | null,
): Promise<void> {
  if (!/^[0-9a-f-]{36}$/i.test(requestId) || !["start_review", "approve", "reject"].includes(action)) {
    throw new Error("The account-deletion review action is invalid.");
  }
  const normalizedNote = note?.trim() || null;
  if (normalizedNote && normalizedNote.length > 1000) throw new Error("The review note must be 1,000 characters or fewer.");
  const { error } = await getSupabase().rpc("api_admin_review_account_deletion_request", {
    p_request_id: requestId,
    p_action: action,
    p_note: normalizedNote,
  });
  if (error?.code === "PGRST202") {
    throw new Error("Account-deletion review is unavailable until migration 20261208100000 is applied and the API schema cache is refreshed.");
  }
  throwAdminError(error);
}

export interface AdminAuditPage { events: AdminAuditEvent[]; total_count: number; }

export async function getAdminAuditLogsPage(
  limit: number,
  offset: number,
  query: string,
  action: "all" | "user_role_changed",
  from: string | null,
  to: string | null,
  actorUserId: number | null,
  targetUserId: number | null,
): Promise<AdminAuditPage> {
  const { data, error } = await getSupabase().rpc("api_admin_list_audit_logs_page", {
    p_limit: limit,
    p_offset: offset,
    p_query: query.trim(),
    p_action: action,
    p_from: from,
    p_to: to,
    p_actor_user_id: actorUserId,
    p_target_user_id: targetUserId,
  });
  throwAdminError(error);
  if (!data || typeof data !== "object") throw new Error("The audit service returned an invalid page.");
  const page = data as unknown as AdminAuditPage;
  if (!Array.isArray(page.events) || !Number.isSafeInteger(page.total_count) || page.total_count < 0) {
    throw new Error("The audit service returned an invalid page.");
  }
  return page;
}


export type DependencyProbeResult = {
  status: "healthy" | "slow" | "unavailable";
  duration_ms: number | null;
};

export type AdminDependencyHealth = {
  checked_at: string;
  laravel_backend: DependencyProbeResult;
  supabase_auth: DependencyProbeResult;
  supabase_database: DependencyProbeResult;
};

async function runDependencyProbe(
  request: (signal: AbortSignal) => Promise<boolean>,
): Promise<DependencyProbeResult> {
  const controller = new AbortController();
  const timeout = window.setTimeout(() => controller.abort(), 5000);
  const started = performance.now();
  let abortHandler: (() => void) | null = null;
  const aborted = new Promise<never>((_resolve, reject) => {
    abortHandler = () => reject(new DOMException("Dependency probe timed out.", "AbortError"));
    controller.signal.addEventListener("abort", abortHandler, { once: true });
  });
  try {
    // Race the whole probe, not only fetch(): session retrieval and other
    // preflight work may not accept an AbortSignal themselves.
    const healthy = await Promise.race([request(controller.signal), aborted]);
    return {
      status: healthy ? "healthy" : "unavailable",
      duration_ms: Math.max(0, Math.round(performance.now() - started)),
    };
  } catch {
    return {
      status: controller.signal.aborted ? "slow" : "unavailable",
      duration_ms: Math.max(0, Math.round(performance.now() - started)),
    };
  } finally {
    window.clearTimeout(timeout);
    if (abortHandler) controller.signal.removeEventListener("abort", abortHandler);
  }
}

/**
 * Data-free provider diagnostics for the already-authorized Admin console.
 * The database probe returns a fixed literal and the Auth probe calls only
 * Laravel liveness and Supabase's public Auth health endpoint. The current session token is used only
 * to authorize that fixed RPC; no profile, incident, or operational data is read.
 */
export async function getAdminDependencyHealth(): Promise<AdminDependencyHealth> {
  if (!supabaseHealthConfig || !supabaseClient) {
    throw new Error("Supabase is not initialized.");
  }

  const { url, publishableKey } = supabaseHealthConfig;
  const [backend, auth, database] = await Promise.all([
    runDependencyProbe(async (signal) => {
      const response = await fetch("/up", {
        method: "GET",
        credentials: "omit",
        headers: { Accept: "application/json" },
        cache: "no-store",
        signal,
      });
      return response.ok;
    }),
    runDependencyProbe(async (signal) => {
      const response = await fetch(url + "/auth/v1/health", {
        method: "GET",
        credentials: "omit",
        headers: { apikey: publishableKey, Accept: "application/json" },
        cache: "no-store",
        signal,
      });
      return response.ok;
    }),
    runDependencyProbe(async (signal) => {
      const { data, error } = await getSupabase().auth.getSession();
      const accessToken = data.session?.access_token;
      if (error || !accessToken) return false;
      const response = await fetch(url + "/rest/v1/rpc/api_dependency_health", {
        method: "POST",
        credentials: "omit",
        headers: {
          apikey: publishableKey,
          Authorization: "Bearer " + accessToken,
          "Content-Type": "application/json",
          Accept: "application/json",
        },
        body: "{}",
        cache: "no-store",
        signal,
      });
      if (!response.ok) return false;
      return await response.json() === "tacresq_database_ok";
    }),
  ]);

  return {
    checked_at: new Date().toISOString(),
    laravel_backend: backend,
    supabase_auth: auth,
    supabase_database: database,
  };
}


export interface AdminDeviceSecurityRecord {
  device_id: string;
  profile_id: number;
  account_name: string;
  account_email: string;
  account_role: string;
  device_name: string;
  platform: string;
  device_model: string | null;
  app_version: string | null;
  key_algorithm: string;
  trust_status: "pending" | "active" | "restricted" | "revoked";
  registered_at: string;
  last_seen_at: string | null;
  last_verified_at: string | null;
  revoked_at: string | null;
  revoked_reason: string | null;
  associated_session_records: number;
  last_security_event_at: string | null;
}
export interface AdminDeviceSecurityPage {
  devices: AdminDeviceSecurityRecord[];
  total_count: number;
  observed_at: string;
  source: "device_registry";
  session_semantics: string;
}
function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function isDeviceSecurityUuid(value: unknown): value is string {
  return typeof value === "string"
    && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
}

function isDeviceSecurityTimestamp(value: unknown): value is string {
  return typeof value === "string"
    && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$/.test(value)
    && Number.isFinite(Date.parse(value));
}

function isNullableBoundedText(value: unknown, maxLength: number): value is string | null {
  return value === null || (typeof value === "string" && value.length <= maxLength);
}

function isAdminDeviceSecurityRecord(value: unknown): value is AdminDeviceSecurityRecord {
  if (!isRecord(value)) return false;
  return isDeviceSecurityUuid(value.device_id)
    && Number.isSafeInteger(value.profile_id) && (value.profile_id as number) > 0
    && typeof value.account_name === "string" && value.account_name.length > 0 && value.account_name.length <= 255
    && typeof value.account_email === "string" && value.account_email.length > 0 && value.account_email.length <= 320
    && typeof value.account_role === "string" && value.account_role.length > 0 && value.account_role.length <= 32
    && typeof value.device_name === "string" && value.device_name.length > 0 && value.device_name.length <= 120
    && typeof value.platform === "string" && value.platform.length > 0 && value.platform.length <= 32
    && isNullableBoundedText(value.device_model, 120)
    && isNullableBoundedText(value.app_version, 80)
    && typeof value.key_algorithm === "string" && value.key_algorithm.length > 0 && value.key_algorithm.length <= 32
    && ["pending", "active", "restricted", "revoked"].includes(String(value.trust_status))
    && isDeviceSecurityTimestamp(value.registered_at)
    && (value.last_seen_at === null || isDeviceSecurityTimestamp(value.last_seen_at))
    && (value.last_verified_at === null || isDeviceSecurityTimestamp(value.last_verified_at))
    && (value.revoked_at === null || isDeviceSecurityTimestamp(value.revoked_at))
    && isNullableBoundedText(value.revoked_reason, 500)
    && Number.isSafeInteger(value.associated_session_records)
    && (value.associated_session_records as number) >= 0
    && (value.last_security_event_at === null || isDeviceSecurityTimestamp(value.last_security_event_at));
}

function isAdminDeviceSecurityEvent(value: unknown): value is AdminDeviceSecurityEvent {
  if (!isRecord(value)) return false;
  return Number.isSafeInteger(value.event_id) && (value.event_id as number) > 0
    && (value.device_id === null || isDeviceSecurityUuid(value.device_id))
    && (value.profile_id === null || (Number.isSafeInteger(value.profile_id) && (value.profile_id as number) > 0))
    && isNullableBoundedText(value.account_name, 255)
    && isNullableBoundedText(value.account_email, 320)
    && typeof value.event_type === "string" && value.event_type.length > 0 && value.event_type.length <= 80
    && ["info", "warning", "high", "critical"].includes(String(value.severity))
    && isDeviceSecurityTimestamp(value.occurred_at)
    && isNullableBoundedText(value.reason, 500)
    && typeof value.source === "string" && value.source.length > 0 && value.source.length <= 80
    && typeof value.auth_sessions_terminated === "boolean"
    && (value.trace_id === null || (typeof value.trace_id === "string" && /^[0-9a-f]{32}$/.test(value.trace_id)))
    && (value.auth_session_id === null || (typeof value.auth_session_id === "string"
      && /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value.auth_session_id)));
}

export async function getAdminDeviceSecurityPage(
  limit = 25,
  offset = 0,
  query = "",
  status: "all" | "active" | "restricted" | "revoked" | "pending" = "all",
): Promise<AdminDeviceSecurityPage> {
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 50
      || !Number.isSafeInteger(offset) || offset < 0 || offset > 10000
      || typeof query !== "string" || query.length > 120
      || !["all", "active", "restricted", "revoked", "pending"].includes(status)) {
    throw new Error("The device inventory filters are outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("api_admin_list_device_security", {
    p_limit: limit, p_offset: offset, p_query: query.trim(), p_status: status,
  });
  throwAdminError(error);
  if (!isRecord(data)) throw new Error("The device inventory returned an invalid response.");
  const value = data;
  if (!Array.isArray(value.devices) || !Number.isSafeInteger(value.total_count)
      || (value.total_count as number) < 0 || value.devices.length > limit
      || (value.total_count as number) < offset + value.devices.length
      || !isDeviceSecurityTimestamp(value.observed_at) || value.source !== "device_registry"
      || typeof value.session_semantics !== "string" || value.session_semantics.length > 1000
      || !value.devices.every(isAdminDeviceSecurityRecord)) {
    throw new Error("The device inventory response did not match its contract.");
  }
  const deviceIds = new Set<string>();
  const observedAt = Date.parse(value.observed_at as string);
  let previousDevice: AdminDeviceSecurityRecord | null = null;
  for (const device of value.devices as AdminDeviceSecurityRecord[]) {
    if (deviceIds.has(device.device_id)) {
      throw new Error("The device inventory returned duplicate device identifiers.");
    }
    if (Date.parse(device.registered_at) > observedAt) {
      throw new Error("The device inventory contains a registration later than its observation time.");
    }
    if (previousDevice) {
      const previousTime = Date.parse(previousDevice.registered_at);
      const currentTime = Date.parse(device.registered_at);
      const previousId = previousDevice.device_id.toLowerCase();
      const currentId = device.device_id.toLowerCase();
      // The SQL inventory orders registration timestamps descending,
      // then device UUIDs ascending (ORDER BY registered_at DESC, id).
      if (currentTime > previousTime || (currentTime === previousTime && currentId <= previousId)) {
        throw new Error("The device inventory page is not in its declared chronological order.");
      }
    }
    deviceIds.add(device.device_id);
    previousDevice = device;
  }
  return value as unknown as AdminDeviceSecurityPage;
}
export interface AdminDeviceRevocationResult {
  already_revoked: boolean;
  revoked_session_bindings: number;
}

export async function revokeAdminDeviceBinding(
  deviceId: string,
  reason: string,
): Promise<AdminDeviceRevocationResult> {
  if (!isDeviceSecurityUuid(deviceId) || typeof reason !== "string"
      || reason.trim().length < 10 || reason.trim().length > 500) {
    throw new Error("A valid device and a reason between 10 and 500 characters are required.");
  }
  const { data, error } = await getSupabase().rpc("api_admin_revoke_device_binding", {
    p_device_id: deviceId, p_reason: reason.trim(),
  });
  throwAdminError(error);
  if (!isRecord(data) || data.device_id !== deviceId || data.trust_status !== "revoked"
      || data.auth_sessions_terminated !== false
      || typeof data.already_revoked !== "boolean"
      || !Number.isSafeInteger(data.revoked_session_bindings)
      || (data.revoked_session_bindings as number) < 0
      || (data.already_revoked === true
        && (data.revoked_session_bindings !== 0 || data.revoked_at !== undefined))
      || (data.already_revoked === false
        && !isDeviceSecurityTimestamp(data.revoked_at))) {
    throw new Error("The device revocation response could not be verified.");
  }
  return {
    already_revoked: data.already_revoked,
    revoked_session_bindings: data.revoked_session_bindings as number,
  };
}


export interface AdminDeviceSecurityEvent {
  event_id: number;
  device_id: string | null;
  profile_id: number | null;
  account_name: string | null;
  account_email: string | null;
  event_type: string;
  severity: "info" | "warning" | "high" | "critical";
  occurred_at: string;
  reason: string | null;
  source: string;
  auth_sessions_terminated: boolean;
  trace_id: string | null;
  auth_session_id: string | null;
}
export interface AdminDeviceSecurityEventPage {
  events: AdminDeviceSecurityEvent[];
  total_count: number;
  observed_at: string;
}
export async function getAdminDeviceSecurityEvents(
  deviceId: string | null = null,
  limit = 50,
  offset = 0,
): Promise<AdminDeviceSecurityEventPage> {
  if ((deviceId !== null && !isDeviceSecurityUuid(deviceId))
      || !Number.isSafeInteger(limit) || limit < 1 || limit > 100
      || !Number.isSafeInteger(offset) || offset < 0 || offset > 10000) {
    throw new Error("The device event-history filters are outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("device_security_admin_list_events", {
    p_device_id: deviceId, p_limit: limit, p_offset: offset,
  });
  throwAdminError(error);
  if (!isRecord(data)) throw new Error("Device event history returned an invalid response.");
  const value = data;
  if (!Array.isArray(value.events) || !Number.isSafeInteger(value.total_count)
      || (value.total_count as number) < 0 || value.events.length > limit
      || (value.total_count as number) < offset + value.events.length
      || !isDeviceSecurityTimestamp(value.observed_at)
      || !value.events.every(isAdminDeviceSecurityEvent)) {
    throw new Error("Device event history did not match its response contract.");
  }
  const eventIds = new Set<number>();
  const observedAt = Date.parse(value.observed_at as string);
  let previousEvent: AdminDeviceSecurityEvent | null = null;
  for (const event of value.events as AdminDeviceSecurityEvent[]) {
    if (eventIds.has(event.event_id)) {
      throw new Error("Device event history returned duplicate event identifiers.");
    }
    if (deviceId !== null && event.device_id !== deviceId) {
      throw new Error("Device event history returned an event outside the requested device.");
    }
    const occurredAt = Date.parse(event.occurred_at);
    if (occurredAt > observedAt) {
      throw new Error("Device event history contains an event later than its observation time.");
    }
    if (previousEvent) {
      const previousTime = Date.parse(previousEvent.occurred_at);
      if (occurredAt > previousTime
          || (occurredAt === previousTime && event.event_id >= previousEvent.event_id)) {
        throw new Error("Device event history is not in its declared newest-first order.");
      }
    }
    eventIds.add(event.event_id);
    previousEvent = event;
  }
  return value as unknown as AdminDeviceSecurityEventPage;
}

export interface AdminInboxNotification {
  id: number;
  incident_id: number | null;
  event_type: string;
  title: string;
  body: string;
  created_at: string;
  read_at: string | null;
}

export async function getMyAdminNotifications(limit = 50): Promise<AdminInboxNotification[]> {
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > 100) {
    throw new Error("Notification page size is outside the allowed range.");
  }
  const { data, error } = await getSupabase().rpc("api_my_notifications", { p_limit: limit });
  throwAdminError(error);
  if (!Array.isArray(data)) throw new Error("Notifications could not be loaded.");
  const ids = new Set<number>();
  return data.map((value: unknown) => {
    if (!isRecord(value)
      || !Number.isSafeInteger(value.id) || (value.id as number) < 1
      || (value.incident_id !== null && (!Number.isSafeInteger(value.incident_id) || (value.incident_id as number) < 1))
      || typeof value.event_type !== "string" || value.event_type.length < 1 || value.event_type.length > 80
      || typeof value.title !== "string" || value.title.trim().length < 1 || value.title.length > 120
      || typeof value.body !== "string" || value.body.trim().length < 1 || value.body.length > 300
      || typeof value.created_at !== "string" || !Number.isFinite(Date.parse(value.created_at))
      || (value.read_at !== null && (typeof value.read_at !== "string" || !Number.isFinite(Date.parse(value.read_at))))) {
      throw new Error("Notifications returned an invalid response.");
    }
    const notification = value as unknown as AdminInboxNotification;
    if (ids.has(notification.id)) throw new Error("Notifications returned duplicate records.");
    ids.add(notification.id);
    return notification;
  });
}

export async function markMyAdminNotificationRead(notificationId: number): Promise<boolean> {
  if (!Number.isSafeInteger(notificationId) || notificationId < 1) {
    throw new Error("Notification ID is invalid.");
  }
  const { data, error } = await getSupabase().rpc("api_mark_notification_read", {
    p_notification_id: notificationId,
  });
  throwAdminError(error);
  if (typeof data !== "boolean") throw new Error("Notification read state could not be confirmed.");
  return data;
}

