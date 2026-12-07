import { Fragment, useEffect, useRef, useState } from "react";
import { AlertCircle, Check, ChevronDown, ChevronLeft, ChevronRight, Clock3, Copy, Download, LoaderCircle, RefreshCw, Search } from "lucide-react";
import { getAdminInvestigationEventsPage } from "@/lib/supabase";
import type { AdminInvestigationCategory, AdminInvestigationEvent, AdminInvestigationSource, TacruProfile } from "@/lib/supabase";
import { getAuditDateRangeError } from "@/lib/adminAuditFilters";

type AuditLogsPageProps = { profile: TacruProfile };

const PAGE_SIZE = 25;
const MAX_EXPORT_EVENTS = 2000;
const categoryLabels: Record<Exclude<AdminInvestigationCategory, "all">, string> = {
  administrative: "Administrative",
  authentication: "Authentication",
  operations: "Operations",
  incident: "Incident",
  assignment: "Assignment",
};
const sourceLabels: Partial<Record<Exclude<AdminInvestigationSource, "all">, string>> = {
  admin_audit_logs: "Admin role changes",
  supabase_auth_audit_logs: "Supabase Auth",
  incident_status_logs: "Incident status",
  incident_claimability_logs: "Incident claiming",
  incident_request_edit_logs: "Requester edits",
  incident_assignment_events: "Responder assignments",
  app_action_audit_logs: "App actions",
  device_security_events: "Device security events",
  api_operation_logs: "Laravel API operations",
  fcm_delivery_attempts: "FCM delivery attempts",
  incident_chat_upload_events: "Incident-chat uploads",
};

function formatDate(value: string | null | undefined) {
  if (!value) return "Time unavailable";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat(undefined, {
    timeZone: "Asia/Manila",
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

// Audit date filters use the fixed TACResQ reporting zone, independent of the
// administrator's device timezone.
function startOfDay(value: string) {
  return value ? value + "T00:00:00+08:00" : null;
}

function manilaDateOffset(daysAgo: number) {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Manila",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(new Date());
  const part = (type: string) => parts.find((item) => item.type === type)?.value || "";
  const date = new Date(Date.UTC(Number(part("year")), Number(part("month")) - 1, Number(part("day")) - daysAgo));
  return date.toISOString().slice(0, 10);
}

function isDatePresetSelected(days: number, from: string, to: string) {
  return from === manilaDateOffset(days - 1) && to === manilaDateOffset(0);
}

function startOfNextDay(value: string) {
  if (!value) return null;
  const date = new Date(value + "T00:00:00Z");
  date.setUTCDate(date.getUTCDate() + 1);
  return date.toISOString().slice(0, 10) + "T00:00:00+08:00";
}

function formatDetailLabel(value: string) {
  return value.replaceAll("_", " ").replace(/\b\w/g, (letter) => letter.toUpperCase());
}

function sourceDisplay(value: string) {
  if (value === "account_lifecycle_audit_logs") return "Administrative record";
  return sourceLabels[value as Exclude<AdminInvestigationSource, "all">] || formatDetailLabel(value);
}

const MAX_AUDIT_DETAIL_DEPTH = 3;
const MAX_AUDIT_DETAIL_ITEMS = 20;
const MAX_AUDIT_DETAIL_TEXT = 500;

// Defense in depth: even if an upstream source accidentally adds a sensitive
// field to its allowlisted JSON details, the Admin UI must not render it.
const SENSITIVE_AUDIT_DETAIL_KEY = /(?:^|_)(?:access_token|refresh_token|id_token|token|secret|password|passwd|authorization|cookie|otp|totp|private_key|device_token|fcm_token|message_body|message_content|attachment_bytes|raw_payload|latitude|longitude|precise_location)(?:$|_)/i;

function isSensitiveAuditDetailKey(key: string): boolean {
  // Normalize camelCase/PascalCase and punctuation before matching so
  // accessToken, refreshToken, privateKey, and similar variants are covered.
  const normalized = key
    .replace(/([a-z0-9])([A-Z])/g, "$1_$2")
    .replace(/[^a-zA-Z0-9]+/g, "_")
    .toLowerCase();
  return SENSITIVE_AUDIT_DETAIL_KEY.test(normalized);
}

function boundedAuditText(value: string): string {
  return value.length > MAX_AUDIT_DETAIL_TEXT
    ? value.slice(0, MAX_AUDIT_DETAIL_TEXT) + "…"
    : value;
}

function formatDetailValue(value: unknown, depth = 0): string {
  if (typeof value === "boolean") return value ? "Yes" : "No";
  if (typeof value === "string") return boundedAuditText(value);
  if (typeof value === "number") return String(value);
  if (Array.isArray(value)) {
    const stringValues = value.filter((item): item is string => typeof item === "string");
    const labels = stringValues.slice(0, MAX_AUDIT_DETAIL_ITEMS).map(boundedAuditText);
    if (!labels.length) return "None";
    const remaining = stringValues.length > labels.length
      ? " · +" + (stringValues.length - labels.length) + " more"
      : "";
    return labels.join(", ") + remaining;
  }
  if (value && typeof value === "object") {
    if (depth >= MAX_AUDIT_DETAIL_DEPTH) return "Additional nested details omitted";
    const entries = Object.entries(value as Record<string, unknown>);
    const safeEntries = entries.filter(([key]) => !isSensitiveAuditDetailKey(key));
    const omittedSensitive = entries.length - safeEntries.length;
    const visible = safeEntries.slice(0, MAX_AUDIT_DETAIL_ITEMS);
    const formatted = visible
      .map(([key, item]) => boundedAuditText(formatDetailLabel(key)) + ": " + formatDetailValue(item, depth + 1));
    if (omittedSensitive > 0) formatted.push(omittedSensitive + " sensitive field" + (omittedSensitive === 1 ? "" : "s") + " omitted");
    if (safeEntries.length > visible.length) formatted.push("+" + (safeEntries.length - visible.length) + " more fields");
    return formatted.join(" · ");
  }
  return "Not available";
}

function deviceDisplay(event: AdminInvestigationEvent): string {
  const details = event.details as Record<string, unknown>;
  const firstText = (keys: string[]) => {
    for (const key of keys) {
      const value = details[key];
      if (typeof value === "string" && value.trim()) return value.trim();
    }
    return "";
  };
  const model = firstText(["device_model", "model", "hardware_model", "device_name"]);
  const os = firstText(["os_name", "operating_system", "os", "platform"]);
  const osVersion = firstText(["os_version", "operating_system_version"]);
  const browser = firstText(["browser", "browser_name"]);
  const app = firstText(["app_version", "client_version"]);
  const platform = [os, osVersion].filter(Boolean).join(" ");
  const primary = [model, platform].filter(Boolean).join(" · ");
  return [primary, browser, app ? "App " + app : ""].filter(Boolean).join(" · ") || "Not recorded";
}

function actorDisplay(event: AdminInvestigationEvent, profile: TacruProfile) {
  return event.actor_user_id === profile.id ? "You" : event.actor_label || "Unknown actor";
}

function getTechnicalReference(event: AdminInvestigationEvent, key: string): string | null {
  const value = event.details[key];
  if (typeof value === "string" && value.trim()) return value.trim();
  // FCM notification IDs are numeric ledger references; preserve their exact
  // decimal representation so an investigation search can find every attempt.
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  return null;
}

function getEventRequestCorrelationId(event: AdminInvestigationEvent): string | null {
  // Only Laravel API-operation records use correlation_id as a request-scoped
  // reference. Other sources generate row-local IDs that must not be presented
  // as cross-source correlation keys.
  if (event.source !== "api_operation_logs") return null;
  return getTechnicalReference(event, "correlation_id");
}

function parseOptionalPositiveId(value: string): number | null {
  if (!value.trim() || !/^[1-9]\d*$/.test(value)) return null;
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) ? parsed : null;
}

function formatUtcTimestamp(value: string): string {
  const timestamp = Date.parse(value);
  if (!Number.isFinite(timestamp)) {
    throw new Error("An Activity Log timestamp was invalid; no CSV was downloaded.");
  }
  return new Date(timestamp).toISOString();
}

function csvCell(value: string): string {
  // CSV quoting alone does not stop spreadsheet formula execution.
  const safe = /^[\s\u0000-\u001f]*[=+@-]/.test(value) ? "'" + value : value;
  return '"' + safe.replaceAll('"', '""') + '"';
}

function exportVisibleInvestigationEvents(events: AdminInvestigationEvent[], profile: TacruProfile): string {
  const rows = [
    ["Event reference", "Recorded at (UTC)", "Source", "Category", "Event type", "Actor", "Target", "Incident reference", "Summary"],
    ...events.map((event) => [
      event.event_id, formatUtcTimestamp(event.occurred_at), sourceDisplay(event.source), categoryLabels[event.category],
      formatDetailLabel(event.event_type), actorDisplay(event, profile), event.target_label ?? "",
      event.incident_id === null ? "" : String(event.incident_id), event.summary,
    ]),
  ];
  const csv = "\uFEFF" + rows.map((row) => row.map((value) => csvCell(String(value))).join(",")).join("\r\n");
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8;" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = "tacresq-activity-log-" + new Date().toISOString().slice(0, 10) + ".csv";
  link.hidden = true;
  document.body.appendChild(link);
  link.click();
  const filename = link.download;
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  return filename;
}

export default function AuditLogsPage({ profile }: AuditLogsPageProps) {
  const [events, setEvents] = useState<AdminInvestigationEvent[]>([]);
  // Clipboard promises can resolve after a filter/page change has cleared the
  // current result set. Track the IDs rendered now, not the stale closure.
  const visibleEventIds = useRef<Set<string>>(new Set());
  visibleEventIds.current = new Set(events.map((event) => String(event.event_id)));
  const [total, setTotal] = useState(0);
  const [query, setQuery] = useState(() => new URLSearchParams(window.location.search).get("auditQuery") ?? "");
  const [category, setCategory] = useState<AdminInvestigationCategory>("all");
  const [source, setSource] = useState<AdminInvestigationSource>("all");
  const [from, setFrom] = useState(() => new URLSearchParams(window.location.search).get("auditFrom") ?? "");
  const [to, setTo] = useState(() => new URLSearchParams(window.location.search).get("auditTo") ?? "");
  const [actorId, setActorId] = useState("");
  const [targetId, setTargetId] = useState("");
  const [incidentId, setIncidentId] = useState("");
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [expanded, setExpanded] = useState<string | null>(null);
  const [refreshVersion, setRefreshVersion] = useState(0);
  const [lastSuccessfulRefresh, setLastSuccessfulRefresh] = useState<string | null>(null);
  const [copiedEventId, setCopiedEventId] = useState<string | null>(null);
  const [copyError, setCopyError] = useState<string | null>(null);
  const [exporting, setExporting] = useState(false);
  const [exportFeedback, setExportFeedback] = useState<string | null>(null);

  // The Admin user-detail session action seeds one search through the URL.
  // Consume that handoff value after initializing state so later manual
  // searches are not overwritten by a stale session ID on refresh.
  useEffect(() => {
    const url = new URL(window.location.href);
    if (!url.searchParams.has("auditQuery")) return;
    url.searchParams.delete("auditQuery");
    window.history.replaceState(window.history.state, "", url.toString());
  }, []);

  const dateRangeError = getAuditDateRangeError(from, to);
  const actorFilterId = parseOptionalPositiveId(actorId);
  const targetFilterId = parseOptionalPositiveId(targetId);
  const incidentFilterId = parseOptionalPositiveId(incidentId);
  const idFilterError = (
    (actorId.trim() && actorFilterId === null)
    || (targetId.trim() && targetFilterId === null)
    || (incidentId.trim() && incidentFilterId === null)
  ) ? "Actor, target, and incident filters must be positive whole numbers." : null;

  useEffect(() => {
    let active = true;
    // Clipboard feedback belongs to the currently displayed investigation
    // result. Clear it as soon as filters or pagination change.
    setCopiedEventId(null);
    setCopyError(null);
    if (dateRangeError || idFilterError) {
      setEvents([]);
      setTotal(0);
      setExpanded(null);
      setLastSuccessfulRefresh(null);
      setError(dateRangeError || idFilterError || "Invalid audit filter.");
      setLoading(false);
      return () => { active = false; };
    }
    // Invalidate the prior result as soon as filters/page change, including
    // during the search debounce, so old events cannot look like matches.
    setLoading(true);
    setError(null);
    setEvents([]);
    setTotal(0);
    setExpanded(null);
    setLastSuccessfulRefresh(null);
    const timer = window.setTimeout(() => {
      void getAdminInvestigationEventsPage(
        PAGE_SIZE,
        page * PAGE_SIZE,
        query,
        category,
        source,
        startOfDay(from),
        startOfNextDay(to),
        actorFilterId,
        targetFilterId,
        incidentFilterId,
      ).then((result) => {
        if (!active) return;
        if (page > 0 && page * PAGE_SIZE >= result.total_count) {
          setEvents([]);
          setTotal(result.total_count);
          setExpanded(null);
          setPage(Math.max(0, Math.ceil(result.total_count / PAGE_SIZE) - 1));
          return;
        }
        setEvents(result.events);
        setTotal(result.total_count);
        setExpanded(null);
        setLastSuccessfulRefresh(new Date().toISOString());
      }).catch(() => {
        if (!active) return;
        setEvents([]);
        setTotal(0);
        setLastSuccessfulRefresh(null);
        setError("Investigation history could not be loaded. Check Admin access and connection, then retry.");
      }).finally(() => {
        if (active) setLoading(false);
      });
    }, query.trim() ? 250 : 0);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [page, query, category, source, from, to, actorId, targetId, incidentId, actorFilterId, targetFilterId, incidentFilterId, idFilterError, refreshVersion, dateRangeError]);

  async function exportAllMatchingEvents() {
    if (exporting || loading || dateRangeError || idFilterError || total === 0) return;
    setExporting(true);
    setExportFeedback(null);
    try {
      const filters = {
        query, category, source,
        from: startOfDay(from),
        to: startOfNextDay(to),
        actor: actorFilterId,
        target: targetFilterId,
        incident: incidentFilterId,
      };
      const first = await getAdminInvestigationEventsPage(
        PAGE_SIZE, 0, filters.query, filters.category, filters.source,
        filters.from, filters.to, filters.actor, filters.target, filters.incident,
      );
      if (first.total_count > MAX_EXPORT_EVENTS) {
        throw new Error("This filter matches " + first.total_count.toLocaleString() + " events. Narrow the date range or filters to export no more than " + MAX_EXPORT_EVENTS.toLocaleString() + " events at once.");
      }
      const collected = [...first.events];
      const exportedEventIds = new Set<string>();
      for (const event of collected) {
        if (exportedEventIds.has(event.event_id)) {
          throw new Error("The first export page contains duplicate event identifiers. No CSV was downloaded.");
        }
        exportedEventIds.add(event.event_id);
      }
      for (let offset = PAGE_SIZE; offset < first.total_count; offset += PAGE_SIZE) {
        const next = await getAdminInvestigationEventsPage(
          PAGE_SIZE, offset, filters.query, filters.category, filters.source,
          filters.from, filters.to, filters.actor, filters.target, filters.incident,
        );
        if (next.total_count !== first.total_count) {
          throw new Error("The matching event count changed during export. Refresh the Activity Log and retry to avoid an inconsistent archive.");
        }
        for (const event of next.events) {
          if (exportedEventIds.has(event.event_id)) {
            throw new Error("The matching event pages overlap. No CSV was downloaded; refresh and retry to avoid a duplicated or incomplete archive.");
          }
          exportedEventIds.add(event.event_id);
          collected.push(event);
        }
      }
      if (collected.length !== first.total_count) {
        throw new Error("The export returned an incomplete event set. No CSV was downloaded; refresh and retry.");
      }
      exportVisibleInvestigationEvents(collected, profile);
      setExportFeedback("Exported " + collected.length.toLocaleString() + " matching events.");
    } catch {
      setExportFeedback("The matching Activity Log events could not be exported. Refresh the filters and retry.");
    } finally {
      setExporting(false);
    }
  }

  async function copyEventId(eventId: string) {
    setCopyError(null);
    try {
      if (!navigator.clipboard?.writeText) throw new Error("Clipboard access is unavailable in this browser context.");
      await navigator.clipboard.writeText(eventId);
      if (visibleEventIds.current.has(eventId)) setCopiedEventId(eventId);
    } catch {
      if (!visibleEventIds.current.has(eventId)) return;
      setCopiedEventId(null);
      setCopyError("Could not copy the technical reference. Select the reference text and copy it manually.");
    }
  }

  function resetFilters() {
    setQuery("");
    setCategory("all");
    setSource("all");
    setFrom("");
    setTo("");
    setActorId("");
    setTargetId("");
    setIncidentId("");
    setPage(0);
  }

  // Correlation searches must cross source/category boundaries. Retaining a
  // previous source, date, actor, target, or incident filter can hide the very
  // related events this action is meant to find.
  function findRelatedEvents(reference: string) {
    const value = reference.trim();
    if (!value) return;
    setQuery(value);
    setCategory("all");
    setSource("all");
    setFrom("");
    setTo("");
    setActorId("");
    setTargetId("");
    setIncidentId("");
    setPage(0);
    setExpanded(null);
  }

  const pageCount = Math.ceil(total / PAGE_SIZE);

  const hasFilters = Boolean(query || category !== "all" || source !== "all" || from || to || actorId || targetId || incidentId);
  const activeFilters: { key: string; label: string; clear: () => void }[] = [
    ...(query ? [{ key: "query", label: "Search: " + query, clear: () => setQuery("") }] : []),
    ...(category !== "all" ? [{ key: "category", label: "Category: " + categoryLabels[category], clear: () => setCategory("all") }] : []),
    ...(source !== "all" ? [{ key: "source", label: "Source: " + sourceDisplay(source), clear: () => setSource("all") }] : []),
    ...(from ? [{ key: "from", label: "From: " + from, clear: () => setFrom("") }] : []),
    ...(to ? [{ key: "to", label: "To: " + to, clear: () => setTo("") }] : []),
    ...(actorId ? [{ key: "actor", label: "Actor ID: " + actorId, clear: () => setActorId("") }] : []),
    ...(targetId ? [{ key: "target", label: "Target ID: " + targetId, clear: () => setTargetId("") }] : []),
    ...(incidentId ? [{ key: "incident", label: "Incident ID: " + incidentId, clear: () => setIncidentId("") }] : []),
  ];
  const advancedFilterCount = [actorId, targetId, incidentId].filter((value) => value.trim().length > 0).length;
  const firstVisiblePage = Math.max(0, Math.min(page - 2, pageCount - 5));
  const visiblePages = Array.from({ length: Math.min(5, pageCount) }, (_, index) => firstVisiblePage + index);
  const rangeStart = total === 0 ? 0 : page * PAGE_SIZE + 1;
  const rangeEnd = Math.min((page + 1) * PAGE_SIZE, total);
  return (
    <section className="admin-panel admin-activity-log" aria-labelledby="admin-system-logs-title" aria-busy={loading}>
      <div className="admin-panel__heading admin-activity-log__heading">
        <div>
          <p className="admin-eyebrow">AUDIT &amp; INVESTIGATION</p>
          <h2 id="admin-system-logs-title">Activity log</h2>
        </div>
        <div className="admin-activity-log__toolbar" aria-label="System log actions">
        <button className="admin-refresh" type="button" onClick={() => {
          setLoading(true);
          setRefreshVersion((current) => current + 1);
        }} disabled={loading || Boolean(dateRangeError || idFilterError)} aria-label="Refresh investigation activity">
          <RefreshCw size={15} className={loading ? "admin-spin" : undefined} /> {loading ? "Refreshing…" : error ? "Retry" : "Refresh"}
        </button>
        <button className="admin-refresh" type="button" onClick={() => { void exportAllMatchingEvents(); }} disabled={loading || exporting || total === 0 || Boolean(dateRangeError || idFilterError)} title={`Export all matching events, up to ${MAX_EXPORT_EVENTS.toLocaleString()}.`}>
          {exporting ? <LoaderCircle size={15} className="admin-spin" /> : <Download size={15} />} {exporting ? "Preparing…" : "Export CSV"}
        </button>
        </div>
      </div>

      <p className="admin-activity-log__coverage" role="note" aria-label="Activity log coverage">
        This feed shows only events recorded by connected sources. Direct Supabase Auth and uninstrumented Android/browser activity may be absent; an empty result does not prove no suspicious activity occurred. IP and device details appear only when the source records them.
      </p>

      <div className="admin-activity-log__filters">
        <div className="admin-activity-log__filter-primary">
          <label className="admin-search admin-activity-log__search">
            <Search size={16} />
            <input type="search" value={query} onChange={(event) => { setPage(0); setQuery(event.target.value); }} maxLength={120} placeholder="Search users, operations, sessions, or log references" aria-label="Search system logs" />
          </label>
          <label><span>Category</span><select value={category} onChange={(event) => { setPage(0); setCategory(event.target.value as AdminInvestigationCategory); }}><option value="all">All categories</option><option value="administrative">Administrative</option><option value="authentication">Authentication</option><option value="operations">API operations</option><option value="incident">Incident</option><option value="assignment">Assignment</option></select></label>
          <label><span>Source</span><select value={source} onChange={(event) => { setPage(0); setSource(event.target.value as AdminInvestigationSource); }}><option value="all">All sources</option>{Object.entries(sourceLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
        </div>
        <div className="admin-activity-log__filter-secondary">
          <div className="admin-activity-log__date-range" role="group" aria-label="Activity date range">
            <label><span>From</span><input type="date" value={from} max={to || undefined} aria-invalid={Boolean(dateRangeError)} onChange={(event) => { setPage(0); setFrom(event.target.value); }} /></label>
            <label><span>To</span><input type="date" value={to} min={from || undefined} aria-invalid={Boolean(dateRangeError)} onChange={(event) => { setPage(0); setTo(event.target.value); }} /></label>
            <div className="admin-activity-log__date-presets" role="group" aria-label="Quick date range">
              {[7, 30, 90].map((days) => <button key={days} type="button" aria-pressed={isDatePresetSelected(days, from, to)} onClick={() => { setPage(0); setFrom(manilaDateOffset(days - 1)); setTo(manilaDateOffset(0)); }}>{days}d</button>)}
            </div>
          </div>
          <details className="admin-activity-log__technical-filters">
            <summary><ChevronDown size={14} /> More filters{advancedFilterCount > 0 ? <span className="admin-activity-log__filter-count">{advancedFilterCount}</span> : null}</summary>
            <div className="admin-activity-log__advanced-grid">
              <label><span>Actor profile ID</span><input type="number" inputMode="numeric" min="1" step="1" value={actorId} aria-invalid={Boolean(actorId.trim() && actorFilterId === null)} onChange={(event) => { setPage(0); setActorId(event.target.value); }} placeholder="Any actor" /></label>
              <label><span>Target profile ID</span><input type="number" inputMode="numeric" min="1" step="1" value={targetId} aria-invalid={Boolean(targetId.trim() && targetFilterId === null)} onChange={(event) => { setPage(0); setTargetId(event.target.value); }} placeholder="Any target" /></label>
              <label><span>Incident ID</span><input type="number" inputMode="numeric" min="1" step="1" value={incidentId} aria-invalid={Boolean(incidentId.trim() && incidentFilterId === null)} onChange={(event) => { setPage(0); setIncidentId(event.target.value); }} placeholder="Any incident" /></label>
            </div>
          </details>
          <button className="admin-activity-log__reset" type="button" onClick={resetFilters} disabled={!hasFilters}>Clear all</button>
        </div>
      </div>

      {activeFilters.length > 0 && (
        <div className="admin-activity-log__active-filters" aria-label="Active filters">
          <span className="admin-activity-log__active-label">Filtered by</span>
          {activeFilters.map((filter) => (
            <button key={filter.key} type="button" className="admin-activity-log__filter-chip" onClick={() => { filter.clear(); setPage(0); }} aria-label={"Remove " + filter.label}>
              {filter.label}<span aria-hidden="true">×</span>
            </button>
          ))}
          <button type="button" className="admin-activity-log__clear-inline" onClick={resetFilters}>Clear all</button>
        </div>
      )}
      {error && <div className="admin-banner admin-banner--error" role="alert"><AlertCircle size={17} /><span>{error}</span></div>}

      <div className="admin-activity-log__summary" role="status" aria-live="polite">
        <span>{loading ? "Loading activity…" : error ? "Results unavailable" : total.toLocaleString() + " matching events"}</span>
        <span className="admin-data-freshness" data-state={error ? "error" : loading ? "loading" : lastSuccessfulRefresh ? "success" : "empty"}>{error ? "Unavailable" : loading ? "Refreshing…" : lastSuccessfulRefresh ? "Updated " + formatDate(lastSuccessfulRefresh) + " · Asia/Manila" : "Not yet refreshed"}</span>
      </div>

      {(copyError || copiedEventId) && <p className={"admin-activity-log__feedback" + (copyError ? " admin-activity-log__feedback--error" : "")} role="status" aria-live="polite">{copyError || "Technical reference copied."}</p>}
      {exportFeedback && <p className={"admin-activity-log__feedback" + (exportFeedback.startsWith("The matching") ? " admin-activity-log__feedback--error" : "")} role="status" aria-live="polite">{exportFeedback}</p>}

      <div className="admin-activity-log__list admin-activity-log__results" id="audit-event-list" aria-busy={loading}>
        <div className="admin-table-wrap admin-activity-log__table-wrap" role="region" aria-label="System log entries; horizontally scrollable" tabIndex={0}>
          <table className="admin-table admin-activity-log__table" aria-label="Recorded administrative and operational activity">
            <thead>
              <tr>
                <th scope="col">Event</th>
                <th scope="col">Category</th>
                <th scope="col">Performed by</th>
                <th scope="col">Device</th>
                <th scope="col">Related record</th>
                <th scope="col">Recorded</th>
                <th scope="col">Details</th>
              </tr>
            </thead>
            <tbody>
              {loading ? (
                <tr><td colSpan={7}><div className="admin-empty" role="status"><LoaderCircle size={19} className="admin-spin" /> Loading recorded activity…</div></td></tr>
              ) : events.length === 0 ? (
                <tr><td colSpan={7}><div className="admin-empty"><Clock3 size={20} /><strong>{error ? "Activity unavailable" : "No matching activity"}</strong><span>{error ? "Check the connection and retry." : "Try another search, date range, category, or source."}</span></div></td></tr>
              ) : events.map((event) => (
                <Fragment key={event.event_id}>
                  <tr className={expanded === event.event_id ? "admin-activity-log__row admin-activity-log__row--expanded" : "admin-activity-log__row"}>
                    <td className="admin-activity-log__event-cell">
                      <strong>{event.summary}</strong>
                      <small>{sourceDisplay(event.source)} · {formatDetailLabel(event.event_type)}</small>
                    </td>
                    <td><span className={"admin-activity-log__category admin-activity-log__category--" + event.category}>{categoryLabels[event.category]}</span></td>
                    <td>{actorDisplay(event, profile)}</td>
                    <td className="admin-activity-log__device-cell">{deviceDisplay(event)}</td>
                    <td>{event.target_label || (event.incident_id !== null ? "Incident #" + event.incident_id : "—")}</td>
                    <td><time dateTime={event.occurred_at}>{formatDate(event.occurred_at)}</time></td>
                    <td>
                      <button className="admin-activity-log__details" type="button" aria-label={(expanded === event.event_id ? "Hide details for " : "View details for ") + event.summary} aria-expanded={expanded === event.event_id} aria-controls={expanded === event.event_id ? "audit-event-details-" + event.event_id : undefined} onClick={() => setExpanded(expanded === event.event_id ? null : event.event_id)}>
                        {expanded === event.event_id ? "Close" : "View"} <ChevronDown size={14} />
                      </button>
                    </td>
                  </tr>
                  {expanded === event.event_id && (
                    <tr className="admin-activity-log__detail-row">
                      <td colSpan={7}>
              <div className="admin-activity-event-card__details" id={"audit-event-details-" + event.event_id}>
                <dl className="admin-activity-log__record-context" aria-label="Record context">
                  <div><dt>Device</dt><dd>{deviceDisplay(event)}</dd></div>
                  <div><dt>Related record</dt><dd>{event.target_label || (event.incident_id !== null ? "Incident #" + event.incident_id : "—")}</dd></div>
                </dl>
                <section className="admin-activity-log__evidence" aria-label="Event evidence">
                  <h3>Event evidence</h3>
                  <dl>
                  {Object.entries(event.details).filter(([key]) => !isSensitiveAuditDetailKey(key) && key !== "edit_number" && key !== "trace_id").map(([key, value]) => (
                    <div key={key}><dt>{formatDetailLabel(key)}</dt><dd>{formatDetailValue(value)}</dd></div>
                  ))}
                  </dl>
                </section>
                <section className="admin-activity-event-card__references" aria-labelledby={"audit-technical-title-" + event.event_id}>
                  <h3 id={"audit-technical-title-" + event.event_id}>Technical context</h3>
                  <dl>
                    <div><dt>Event reference</dt><dd><code>{event.event_id}</code><button type="button" onClick={() => void copyEventId(event.event_id)} aria-label={copiedEventId === event.event_id ? "Reference copied" : "Copy technical reference"} title={copiedEventId === event.event_id ? "Copied" : "Copy reference"}>{copiedEventId === event.event_id ? <Check size={12} /> : <Copy size={12} />}{copiedEventId === event.event_id ? "Copied" : "Copy"}</button></dd></div>
                    <div><dt>Source key</dt><dd><code>{event.source}</code></dd></div>
                    {getTechnicalReference(event, "trace_id") && (
                      <div>
                        <dt>W3C trace ID</dt>
                        <dd>
                          <code>{getTechnicalReference(event, "trace_id")}</code>
                          <button type="button" onClick={() => findRelatedEvents(getTechnicalReference(event, "trace_id") || "")} aria-label="Find events with this W3C trace ID" title="Find traced events">Find related</button>
                        </dd>
                      </div>
                    )}
                    {getEventRequestCorrelationId(event) && (
                      <div>
                        <dt>Laravel request correlation ID</dt>
                        <dd>
                          <code>{getEventRequestCorrelationId(event)}</code>
                          <button type="button" onClick={() => findRelatedEvents(getEventRequestCorrelationId(event) || "")} aria-label="Find API operations with this Laravel request correlation ID" title="Find related API operations">Find related</button>
                        </dd>
                      </div>
                    )}
                    {getTechnicalReference(event, "auth_session_id") && (
                      <div>
                        <dt>Auth session ID</dt>
                        <dd>
                          <code>{getTechnicalReference(event, "auth_session_id")}</code>
                          <button type="button" onClick={() => findRelatedEvents(getTechnicalReference(event, "auth_session_id") || "")} aria-label="Find events from this Auth session" title="Find session activity">Find related</button>
                        </dd>
                      </div>
                    )}
                    {getTechnicalReference(event, "provider_request_id") && (
                      <div>
                        <dt>Provider request ID</dt>
                        <dd>
                          <code>{getTechnicalReference(event, "provider_request_id")}</code>
                          <button type="button" onClick={() => findRelatedEvents(getTechnicalReference(event, "provider_request_id") || "")} aria-label="Find events with this provider request ID" title="Find related events">Find related</button>
                        </dd>
                      </div>
                    )}
                    {event.source === "fcm_delivery_attempts" && getTechnicalReference(event, "notification_id") && (
                      <div>
                        <dt>Notification reference</dt>
                        <dd>
                          <code>{getTechnicalReference(event, "notification_id")}</code>
                          <button type="button" onClick={() => findRelatedEvents(getTechnicalReference(event, "notification_id") || "")} aria-label="Find all delivery attempts for this notification" title="Find notification delivery attempts">Find attempts</button>
                        </dd>
                      </div>
                    )}
                    {getTechnicalReference(event, "device_id") && /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(getTechnicalReference(event, "device_id") || "") && (
                      <div>
                        <dt>Device reference</dt>
                        <dd>
                          <code>{getTechnicalReference(event, "device_id")}</code>
                          <button type="button" onClick={() => findRelatedEvents(getTechnicalReference(event, "device_id") || "")} aria-label="Find events for this registered device" title="Find device activity">Find device activity</button>
                        </dd>
                      </div>
                    )}
                    {event.actor_user_id !== null && <div><dt>Actor profile reference</dt><dd>{event.actor_user_id}</dd></div>}
                    {event.target_user_id !== null && <div><dt>Target profile reference</dt><dd>{event.target_user_id}</dd></div>}
                    {event.incident_id !== null && <div><dt>Incident reference</dt><dd>{event.incident_id}</dd></div>}
                    <div><dt>Exact timestamp</dt><dd><code>{event.occurred_at}</code></dd></div>
                  </dl>
                  {!getTechnicalReference(event, "trace_id") && !getTechnicalReference(event, "auth_session_id") && (
                    <p role="note">No Auth-session or W3C trace reference was recorded for this event. Do not infer a relationship from timestamps or account names.</p>
                  )}
                </section>
              </div>
                      </td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <nav className="admin-pagination admin-activity-log__pagination" aria-label="Activity log pagination" aria-controls="audit-event-list">
        <span aria-live="polite" aria-atomic="true">Showing {rangeStart}–{rangeEnd} of {total.toLocaleString()} <small>{pageCount ? "· Page " + (page + 1) + " of " + pageCount : ""}</small></span>
        <div>
          <button type="button" onClick={() => setPage((current) => Math.max(0, current - 1))} disabled={page === 0 || loading}><ChevronLeft size={14} /> Previous</button>
          <div className="admin-activity-log__page-numbers" aria-label="Page numbers">
            {visiblePages.map((pageIndex) => <button key={pageIndex} type="button" className={pageIndex === page ? "is-current" : ""} aria-current={pageIndex === page ? "page" : undefined} onClick={() => setPage(pageIndex)} disabled={loading}>{pageIndex + 1}</button>)}
          </div>
          <button type="button" onClick={() => setPage((current) => current + 1)} disabled={loading || page + 1 >= pageCount}>Next <ChevronRight size={14} /></button>
        </div>
      </nav>

    </section>
  );
}
