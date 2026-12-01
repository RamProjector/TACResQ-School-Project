import { useCallback, useEffect, useRef, useState } from "react";
import { AlertTriangle, Database, RefreshCw, ShieldCheck } from "lucide-react";
import { getAdminAttachmentInventory, getAdminIncidentChatUploadEventsPage, getAdminIncidentChatDeletionEventsPage, getAdminIncidentChatDownloadEventsPage, type AdminAttachmentInventory as Inventory, type AdminAttachmentUploadEvent, type AdminAttachmentDeletionEvent, type AdminAttachmentDownloadEvent } from "@/lib/supabase";
import "./AdminAttachmentInventory.css";

function formatCount(value: number) {
  return new Intl.NumberFormat("en-PH").format(value);
}

function formatBytes(value: string) {
  // Storage totals are transported as decimal text because PostgreSQL bigint
  // values can exceed JavaScript's exact integer range. Keep them as BigInt
  // through unit selection and rounding so large inventories are not silently
  // displayed with a rounded byte count.
  if (!/^-?\\d+$/.test(value)) return value + " bytes";
  let amount: bigint;
  try {
    amount = BigInt(value);
  } catch {
    return value + " bytes";
  }
  if (amount < 0n) return value + " bytes";
  if (amount < 1024n) return new Intl.NumberFormat("en-PH").format(amount) + " B";

  const units = ["KB", "MB", "GB", "TB"];
  let divisor = 1024n;
  let unitIndex = 0;
  while (amount >= divisor * 1024n && unitIndex < units.length - 1) {
    divisor *= 1024n;
    unitIndex += 1;
  }

  // Round to one decimal place using integer arithmetic. Promote a rounded
  // 1024.0 value to the next unit instead of displaying a misleading boundary.
  let tenths = (amount * 10n + divisor / 2n) / divisor;
  if (tenths >= 10240n && unitIndex < units.length - 1) {
    divisor *= 1024n;
    unitIndex += 1;
    tenths = (amount * 10n + divisor / 2n) / divisor;
  }
  const whole = tenths / 10n;
  const fraction = tenths % 10n;
  return new Intl.NumberFormat("en-PH").format(whole) + "." + fraction.toString() + " " + units[unitIndex];
}

function formatDate(value: string | null) {
  if (!value) return "No objects recorded";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila", dateStyle: "medium", timeStyle: "short",
  }).format(date);
}

function Metric({ label, value, detail }: { label: string; value: string; detail?: string }) {
  return (
    <article className="admin-attachment-live-metric">
      <span>{label}</span>
      <strong>{value}</strong>
      {detail && <small>{detail}</small>}
    </article>
  );
}

export default function AdminAttachmentInventory() {
  const [inventory, setInventory] = useState<Inventory | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [uploadEvents, setUploadEvents] = useState<AdminAttachmentUploadEvent[]>([]);
  const [uploadTotal, setUploadTotal] = useState(0);
  const [uploadObservedAt, setUploadObservedAt] = useState<string | null>(null);
  const [uploadLoading, setUploadLoading] = useState(true);
  const [uploadError, setUploadError] = useState<string | null>(null);
  const [deletionEvents, setDeletionEvents] = useState<AdminAttachmentDeletionEvent[]>([]);
  const [deletionTotal, setDeletionTotal] = useState(0);
  const [deletionObservedAt, setDeletionObservedAt] = useState<string | null>(null);
  const [deletionLoading, setDeletionLoading] = useState(true);
  const [deletionError, setDeletionError] = useState<string | null>(null);
  const [downloadEvents, setDownloadEvents] = useState<AdminAttachmentDownloadEvent[]>([]);
  const [downloadTotal, setDownloadTotal] = useState(0);
  const [downloadObservedAt, setDownloadObservedAt] = useState<string | null>(null);
  const [downloadLoading, setDownloadLoading] = useState(true);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [uploadPageIndex, setUploadPageIndex] = useState(0);
  const [deletionPageIndex, setDeletionPageIndex] = useState(0);
  const [downloadPageIndex, setDownloadPageIndex] = useState(0);
  const refreshRequestRef = useRef(0);
  const uploadRequestRef = useRef(0);
  const deletionRequestRef = useRef(0);
  const downloadRequestRef = useRef(0);

  const loadUploadPage = useCallback(async (pageIndex: number) => {
    const requestId = ++uploadRequestRef.current;
    setUploadLoading(true);
    setUploadError(null);
    try {
      let result = await getAdminIncidentChatUploadEventsPage(10, pageIndex * 10);
      if (requestId !== uploadRequestRef.current) return;
      if (pageIndex > 0 && result.events.length === 0 && pageIndex * 10 >= result.total_count) {
        const lastPage = Math.max(0, Math.ceil(result.total_count / 10) - 1);
        setUploadPageIndex(lastPage);
        if (lastPage !== pageIndex) {
          result = await getAdminIncidentChatUploadEventsPage(10, lastPage * 10);
          if (requestId !== uploadRequestRef.current) return;
        }
      }
      setUploadEvents(result.events);
      setUploadTotal(result.total_count);
      setUploadObservedAt(result.observed_at);
    } catch {
      if (requestId !== uploadRequestRef.current) return;
      setUploadEvents([]);
      setUploadTotal(0);
      setUploadObservedAt(null);
      setUploadError("Trusted upload telemetry could not be loaded. Check Admin access and retry.");
    } finally {
      if (requestId === uploadRequestRef.current) setUploadLoading(false);
    }
  }, []);

  const loadDeletionPage = useCallback(async (pageIndex: number) => {
    const requestId = ++deletionRequestRef.current;
    setDeletionLoading(true);
    setDeletionError(null);
    try {
      let result = await getAdminIncidentChatDeletionEventsPage(10, pageIndex * 10);
      if (requestId !== deletionRequestRef.current) return;
      if (pageIndex > 0 && result.events.length === 0 && pageIndex * 10 >= result.total_count) {
        const lastPage = Math.max(0, Math.ceil(result.total_count / 10) - 1);
        setDeletionPageIndex(lastPage);
        if (lastPage !== pageIndex) {
          result = await getAdminIncidentChatDeletionEventsPage(10, lastPage * 10);
          if (requestId !== deletionRequestRef.current) return;
        }
      }
      setDeletionEvents(result.events);
      setDeletionTotal(result.total_count);
      setDeletionObservedAt(result.observed_at);
    } catch {
      if (requestId !== deletionRequestRef.current) return;
      setDeletionEvents([]);
      setDeletionTotal(0);
      setDeletionObservedAt(null);
      setDeletionError("Trusted deletion telemetry could not be loaded. Check Admin access and retry.");
    } finally {
      if (requestId === deletionRequestRef.current) setDeletionLoading(false);
    }
  }, []);

  const loadDownloadPage = useCallback(async (pageIndex: number) => {
    const requestId = ++downloadRequestRef.current;
    setDownloadLoading(true);
    setDownloadError(null);
    try {
      let result = await getAdminIncidentChatDownloadEventsPage(10, pageIndex * 10);
      if (requestId !== downloadRequestRef.current) return;
      if (pageIndex > 0 && result.events.length === 0 && pageIndex * 10 >= result.total_count) {
        const lastPage = Math.max(0, Math.ceil(result.total_count / 10) - 1);
        setDownloadPageIndex(lastPage);
        if (lastPage !== pageIndex) {
          result = await getAdminIncidentChatDownloadEventsPage(10, lastPage * 10);
          if (requestId !== downloadRequestRef.current) return;
        }
      }
      setDownloadEvents(result.events);
      setDownloadTotal(result.total_count);
      setDownloadObservedAt(result.observed_at);
    } catch {
      if (requestId !== downloadRequestRef.current) return;
      setDownloadEvents([]);
      setDownloadTotal(0);
      setDownloadObservedAt(null);
      setDownloadError("Trusted download telemetry could not be loaded. Check Admin access and retry.");
    } finally {
      if (requestId === downloadRequestRef.current) setDownloadLoading(false);
    }
  }, []);

  const refresh = useCallback(async () => {
    const requestId = ++refreshRequestRef.current;
    setLoading(true);
    setError(null);
    setInventory(null);
    setUploadPageIndex(0);
    setDeletionPageIndex(0);
    setDownloadPageIndex(0);
    const [inventoryResult] = await Promise.allSettled([
      getAdminAttachmentInventory(),
      loadUploadPage(0),
      loadDeletionPage(0),
      loadDownloadPage(0),
    ]);
    if (requestId !== refreshRequestRef.current) return;
    if (inventoryResult.status === "fulfilled") {
      setInventory(inventoryResult.value);
    } else {
      setError("Live attachment inventory could not be loaded. Check Admin access and retry.");
    }
    setLoading(false);
  }, [loadUploadPage, loadDeletionPage, loadDownloadPage]);

  useEffect(() => {
    void refresh();
    return () => { refreshRequestRef.current += 1; uploadRequestRef.current += 1; deletionRequestRef.current += 1; downloadRequestRef.current += 1; };
  }, [refresh]);

  const bucket = inventory?.bucket;
  const objects = inventory?.objects;
  const reservations = inventory?.reservations;
  const policyChecks = inventory?.policy_checks;
  const messageIssues = inventory?.messages.messages_with_missing_object_count ?? 0;
  const policyWarnings = policyChecks
    ? Number(!policyChecks.expected_insert_policy_matches)
      + Number(!policyChecks.expected_select_policy_matches)
      + policyChecks.unexpected_permissive_client_policy_count
      + policyChecks.unexpected_bucket_count
      + Number(!policyChecks.bucket_configuration_matches_contract)
    : 0;
  const integrityWarnings = objects
    ? objects.path_owner_mismatch_count
      + objects.message_metadata_mismatch_count
      + objects.reservation_metadata_mismatch_count
      + objects.invalid_path_shape_count
      + objects.missing_or_invalid_size_count
      + objects.over_limit_size_count
      + objects.unsupported_mime_type_count
      + messageIssues
      + policyWarnings
    : 0;
  const reservationWarnings = reservations
    ? reservations.expired_unconsumed_reservation_count
      + reservations.active_reservation_without_object_count
      + reservations.expired_reservation_without_object_count
      + reservations.consumed_reservation_without_message_count
    : 0;

  return (
    <section className="admin-attachment-live" aria-labelledby="admin-attachment-live-title">
      <div className="admin-attachment-live__heading">
        <div>
          <p className="admin-eyebrow">PROTECTED LIVE INVENTORY</p>
          <h3 id="admin-attachment-live-title">Incident-chat Storage snapshot</h3>
          <p>Read-only aggregate metadata from Supabase Storage, incident messages, and upload reservations.</p>
        </div>
        <button type="button" className="admin-refresh" onClick={() => { void refresh(); }} disabled={loading}>
          <RefreshCw size={15} className={loading ? "admin-attachment-live__spin" : ""} />
          {loading ? "Refreshing…" : "Refresh inventory"}
        </button>
      </div>

      {loading && <p className="admin-attachment-live__state" role="status">Retrieving protected Storage metadata…</p>}
      {error && (
        <div className="admin-attachment-live__error" role="alert">
          <AlertTriangle size={18} />
          <div><strong>Live inventory unavailable</strong><span>{error}</span></div>
          <button type="button" onClick={() => { void refresh(); }}>Retry</button>
        </div>
      )}

      {inventory && bucket && objects && reservations && (
        <>
          <div className="admin-attachment-live__status" role="status">
            {bucket.exists ? (
              <>{bucket.is_public === false ? <ShieldCheck size={17} /> : <AlertTriangle size={17} />}<strong>{bucket.is_public === false ? "Private bucket present" : bucket.is_public === true ? "Public bucket detected" : "Bucket present; visibility unavailable"}</strong></>
            ) : (
              <><AlertTriangle size={17} /><strong>Expected attachment bucket is missing</strong></>
            )}
            <span>Observed {formatDate(inventory.observed_at)}</span>
          </div>

          <div className="admin-attachment-live__metrics">
            <Metric label="Stored objects" value={formatCount(objects.object_count)} detail={formatBytes(objects.total_metadata_bytes) + " metadata-declared"} />
            <Metric label="Referenced objects" value={formatCount(objects.referenced_object_count)} />
            <Metric label="Unreferenced objects" value={formatCount(objects.unreferenced_object_count)} />
            <Metric label="Pending uploads" value={formatCount(objects.pending_unfinalized_object_count)} />
            <Metric label="Unreserved orphan candidates" value={formatCount(objects.unreserved_orphan_object_count)} detail={formatBytes(objects.unreserved_orphan_bytes)} />
            <Metric label="Messages missing objects" value={formatCount(messageIssues)} />
            <Metric label="Reservation records" value={formatCount(reservations.reservation_count)} detail={formatCount(reservations.active_reservation_count) + " active"} />
            <Metric label="Reservation warning signals" value={formatCount(reservationWarnings)} />
          </div>

          <div className="admin-attachment-live__details">
            <div><span>Storage policy contract</span><strong>{policyChecks && policyChecks.expected_insert_policy_matches && policyChecks.expected_select_policy_matches && policyChecks.unexpected_permissive_client_policy_count === 0 && policyChecks.unexpected_bucket_count === 0 && policyChecks.bucket_configuration_matches_contract ? "Matches reviewed contract" : "Review required"}</strong></div>
            <div><span>Unexpected client policies</span><strong>{formatCount(policyChecks?.unexpected_permissive_client_policy_count ?? 0)}</strong></div>
            <div><span>Additional Storage buckets</span><strong>{formatCount(policyChecks?.unexpected_bucket_count ?? 0)}</strong></div>
            <div><span>Configured maximum</span><strong>{bucket.configured_max_bytes === null ? "Unavailable" : formatBytes(String(bucket.configured_max_bytes))}</strong></div>
            <div><span>Allowed MIME types</span><strong>{bucket.allowed_mime_types?.join(", ") || "Unavailable"}</strong></div>
            <div><span>Versioning</span><strong>{bucket.versioning_status || "Not reported"}</strong></div>
            <div><span>Lifecycle configuration</span><strong>{bucket.has_lifecycle_configuration === null ? "Not reported" : bucket.has_lifecycle_configuration ? "Present" : "Absent"}</strong></div>
            <div><span>Oldest object</span><strong>{formatDate(objects.oldest_object_created_at)}</strong></div>
            <div><span>Newest object</span><strong>{formatDate(objects.newest_object_created_at)}</strong></div>
          </div>

          <div className="admin-attachment-live__signals" aria-label="Inventory warning breakdown">
            <div><span>Path ownership mismatches</span><strong>{formatCount(objects.path_owner_mismatch_count)}</strong></div>
            <div><span>Message metadata mismatches</span><strong>{formatCount(objects.message_metadata_mismatch_count)}</strong></div>
            <div><span>Reservation metadata mismatches</span><strong>{formatCount(objects.reservation_metadata_mismatch_count)}</strong></div>
            <div><span>Invalid object path shapes</span><strong>{formatCount(objects.invalid_path_shape_count)}</strong></div>
            <div><span>Missing / invalid sizes</span><strong>{formatCount(objects.missing_or_invalid_size_count)}</strong></div>
            <div><span>Over-limit objects</span><strong>{formatCount(objects.over_limit_size_count)}</strong></div>
            <div><span>Unsupported MIME metadata</span><strong>{formatCount(objects.unsupported_mime_type_count)}</strong></div>
            <div><span>Active reservations without objects</span><strong>{formatCount(reservations.active_reservation_without_object_count)}</strong></div>
            <div><span>Expired unconsumed reservations</span><strong>{formatCount(reservations.expired_unconsumed_reservation_count)}</strong></div>
            <div><span>Expired reservations without objects</span><strong>{formatCount(reservations.expired_reservation_without_object_count)}</strong></div>
            <div><span>Consumed reservations without messages</span><strong>{formatCount(reservations.consumed_reservation_without_message_count)}</strong></div>
          </div>

        </>
      )}

      <section className="admin-attachment-live__uploads" aria-labelledby="admin-attachment-upload-events-title">
            <div className="admin-attachment-live__uploads-heading">
              <div>
                <h4 id="admin-attachment-upload-events-title">Successful upload events</h4>
                <span>{formatCount(uploadTotal)} server-recorded object creations · {uploadObservedAt ? "Observed " + formatDate(uploadObservedAt) : "Not yet retrieved"}</span>
              </div>
              {uploadLoading && <span role="status">Refreshing…</span>}
            </div>
            {uploadError && <p className="admin-attachment-live__upload-error" role="alert">{uploadError}</p>}
            {!uploadError && uploadEvents.length === 0 && !uploadLoading && <p className="admin-attachment-live__upload-empty">No successful object-creation events have been recorded yet. Events begin after the telemetry migration is deployed.</p>}
            {uploadEvents.length > 0 && (
              <ol className="admin-attachment-live__upload-list">
                {uploadEvents.map((event) => (
                  <li key={event.event_id}>
                    <div><strong>{event.actor_name}</strong><span>{formatDate(event.created_at)}</span></div>
                    <small>{event.mime_type || "MIME unavailable"} · {event.object_size_bytes === null ? "Size unavailable" : formatBytes(String(event.object_size_bytes))} · {event.bucket_id}</small>
                  </li>
                ))}
              </ol>
            )}
            {uploadTotal > 10 && <div className="admin-attachment-live__pagination" aria-label="Upload event pages"><span>Page {uploadPageIndex + 1} of {Math.ceil(uploadTotal / 10)}</span><div><button type="button" onClick={() => { const next = Math.max(0, uploadPageIndex - 1); setUploadPageIndex(next); void loadUploadPage(next); }} disabled={uploadLoading || uploadPageIndex === 0}>Previous</button><button type="button" onClick={() => { const next = uploadPageIndex + 1; setUploadPageIndex(next); void loadUploadPage(next); }} disabled={uploadLoading || (uploadPageIndex + 1) * 10 >= uploadTotal}>Next</button></div></div>}
            <p className="admin-attachment-live__upload-note">This is trusted metadata recorded when a new Storage object row is created. It does not record downloads, prove that a recipient opened an attachment, verify the stored bytes cryptographically, or include uploads made before the migration.</p>
          </section>

          <section className="admin-attachment-live__uploads" aria-labelledby="admin-attachment-deletion-events-title">
            <div className="admin-attachment-live__uploads-heading">
              <div>
                <h4 id="admin-attachment-deletion-events-title">Storage object deletion events</h4>
                <span>{formatCount(deletionTotal)} server-recorded deletions · {deletionObservedAt ? "Observed " + formatDate(deletionObservedAt) : "Not yet retrieved"}</span>
              </div>
              {deletionLoading && <span role="status">Refreshing…</span>}
            </div>
            {deletionError && <p className="admin-attachment-live__upload-error" role="alert">{deletionError}</p>}
            {!deletionError && deletionEvents.length === 0 && !deletionLoading && <p className="admin-attachment-live__upload-empty">No deletion events have been recorded. Events begin after the deletion telemetry migration is deployed.</p>}
            {deletionEvents.length > 0 && (
              <ol className="admin-attachment-live__upload-list">
                {deletionEvents.map((event) => (
                  <li key={event.event_id}>
                    <div><strong>{event.actor_name}</strong><span>{formatDate(event.deleted_at)}</span></div>
                    <small>{event.mime_type || "MIME unavailable"} · {event.object_size_bytes === null ? "Size unavailable" : formatBytes(String(event.object_size_bytes))} · {event.bucket_id}</small>
                  </li>
                ))}
              </ol>
            )}
            {deletionTotal > 10 && <div className="admin-attachment-live__pagination" aria-label="Deletion event pages"><span>Page {deletionPageIndex + 1} of {Math.ceil(deletionTotal / 10)}</span><div><button type="button" onClick={() => { const next = Math.max(0, deletionPageIndex - 1); setDeletionPageIndex(next); void loadDeletionPage(next); }} disabled={deletionLoading || deletionPageIndex === 0}>Previous</button><button type="button" onClick={() => { const next = deletionPageIndex + 1; setDeletionPageIndex(next); void loadDeletionPage(next); }} disabled={deletionLoading || (deletionPageIndex + 1) * 10 >= deletionTotal}>Next</button></div></div>}
            <p className="admin-attachment-live__upload-note">Deletion events record Storage object-row removal metadata only. They do not identify the deleted object path, establish who downloaded or opened an attachment, or prove the underlying bytes were securely erased.</p>
          </section>

          <section className="admin-attachment-live__uploads" aria-labelledby="admin-attachment-download-events-title">
            <div className="admin-attachment-live__uploads-heading">
              <div>
                <h4 id="admin-attachment-download-events-title">Verified attachment download responses</h4>
                <span>{formatCount(downloadTotal)} server-computed SHA-256 receipts · {downloadObservedAt ? "Observed " + formatDate(downloadObservedAt) : "Not yet retrieved"}</span>
              </div>
              {downloadLoading && <span role="status">Refreshing…</span>}
            </div>
            {downloadError && <p className="admin-attachment-live__upload-error" role="alert">{downloadError}</p>}
            {!downloadError && downloadEvents.length === 0 && !downloadLoading && <p className="admin-attachment-live__upload-empty">No verified download responses have been recorded. This begins after the Edge Function and database migration are deployed.</p>}
            {downloadEvents.length > 0 && (
              <ol className="admin-attachment-live__upload-list">
                {downloadEvents.map((event) => (
                  <li key={event.event_id}>
                    <div><strong>{event.actor_name}</strong><span>{formatDate(event.downloaded_at)}</span></div>
                    <small>{event.mime_type} · {formatBytes(String(event.object_size_bytes))} · SHA-256 {event.content_sha256.slice(0, 16)}… · session {event.auth_session_id.slice(0, 8)}…</small>
                  </li>
                ))}
              </ol>
            )}
            {downloadTotal > 10 && <div className="admin-attachment-live__pagination" aria-label="Download response pages"><span>Page {downloadPageIndex + 1} of {Math.ceil(downloadTotal / 10)}</span><div><button type="button" onClick={() => { const next = Math.max(0, downloadPageIndex - 1); setDownloadPageIndex(next); void loadDownloadPage(next); }} disabled={downloadLoading || downloadPageIndex === 0}>Previous</button><button type="button" onClick={() => { const next = downloadPageIndex + 1; setDownloadPageIndex(next); void loadDownloadPage(next); }} disabled={downloadLoading || (downloadPageIndex + 1) * 10 >= downloadTotal}>Next</button></div></div>}
            <p className="admin-attachment-live__upload-note">The Edge Function retrieves bytes through the caller’s authenticated Storage policy, computes SHA-256, and records metadata without storing object paths or image bytes. The response digest is checked by Android. A server receipt means the response was prepared, not proof the client received or opened it.</p>
          </section>

      {inventory && bucket && objects && reservations && (
        <div className={integrityWarnings > 0 ? "admin-attachment-live__warning" : "admin-attachment-live__note"} role="status">
          {integrityWarnings > 0 ? <AlertTriangle size={17} /> : <Database size={17} />}
          <span>
            {integrityWarnings > 0
              ? formatCount(integrityWarnings) + " metadata/reference warning counts were reported. Review the underlying Storage and message records through the approved operator procedure."
              : "No metadata/reference inconsistencies were reported in this snapshot."}
            {" "}This inventory does not download or hash object bytes and is not proof of successful upload/download, backup freshness, or restore integrity.
          </span>
        </div>
      )}
    </section>
  );
}
