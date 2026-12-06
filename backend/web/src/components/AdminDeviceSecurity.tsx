import { useCallback, useEffect, useRef, useState } from "react";
import { AlertTriangle, Download, LoaderCircle, RefreshCw, Search, ShieldAlert, ShieldCheck, X } from "lucide-react";
import {
  getAdminDeviceSecurityPage,
  revokeAdminDeviceBinding,
  getAdminDeviceSecurityEvents,
  type AdminDeviceSecurityRecord,
  type AdminDeviceSecurityEvent,
} from "@/lib/supabase";
import "./AdminDeviceSecurity.css";

function formatDate(value: string | null) {
  if (!value) return "Not recorded";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila", dateStyle: "medium", timeStyle: "short",
  }).format(date);
}

function assertNewestFirst(events: AdminDeviceSecurityEvent[], previousLast?: AdminDeviceSecurityEvent) {
  const seen = new Set<number>();
  let previous = previousLast ?? null;
  for (const event of events) {
    if (!event || !Number.isSafeInteger(event.event_id) || event.event_id <= 0 || !Number.isFinite(Date.parse(event.occurred_at))) throw new Error("The security event page contains an invalid event.");
    if (seen.has(event.event_id)) throw new Error("The security event page contains duplicate identifiers.");
    seen.add(event.event_id);
    if (previous) {
      const previousTime = Date.parse(previous.occurred_at);
      const currentTime = Date.parse(event.occurred_at);
      if (currentTime > previousTime || (currentTime === previousTime && event.event_id >= previous.event_id)) throw new Error("The security event page overlaps or reverses the newest-first timeline.");
    }
    previous = event;
  }
}

export default function AdminDeviceSecurity({ onFindRelated }: { onFindRelated: (reference: string) => void }) {
  const [devices, setDevices] = useState<AdminDeviceSecurityRecord[]>([]);
  const [total, setTotal] = useState(0);
  const [query, setQuery] = useState("");
  const [searchInput, setSearchInput] = useState("");
  const [filter, setFilter] = useState<"all" | "active" | "restricted" | "revoked" | "pending">("all");
  const [offset, setOffset] = useState(0);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [selected, setSelected] = useState<AdminDeviceSecurityRecord | null>(null);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [observedAt, setObservedAt] = useState<string | null>(null);
  const [securityEvents, setSecurityEvents] = useState<AdminDeviceSecurityEvent[]>([]);
  const [securityEventsTotal, setSecurityEventsTotal] = useState(0);
  const [securityEventsOffset, setSecurityEventsOffset] = useState(0);
  const [securityEventsHasMore, setSecurityEventsHasMore] = useState(false);
  const [securityEventsLoading, setSecurityEventsLoading] = useState(true);
  const [securityEventsError, setSecurityEventsError] = useState<string | null>(null);
  const [securityEventsObservedAt, setSecurityEventsObservedAt] = useState<string | null>(null);
  const [exportingEvents, setExportingEvents] = useState(false);
  const [exportError, setExportError] = useState<string | null>(null);
  const [historyDevice, setHistoryDevice] = useState<AdminDeviceSecurityRecord | null>(null);
  const [historyEvents, setHistoryEvents] = useState<AdminDeviceSecurityEvent[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyLoadingMore, setHistoryLoadingMore] = useState(false);
  const [historyTotal, setHistoryTotal] = useState(0);
  const [historyHasMore, setHistoryHasMore] = useState(false);
  const historyOffsetRef = useRef(0);
  const [historyError, setHistoryError] = useState<string | null>(null);
  const [historyMoreError, setHistoryMoreError] = useState<string | null>(null);
  // Supabase RPCs do not expose AbortSignal. Generation guards prevent an older
  // response from replacing a newer filter/search result or another device's history.
  const inventoryRequestRef = useRef(0);
  const historyRequestRef = useRef(0);
  const historyMoreRequestRef = useRef(false);
  const revokeRequestInFlightRef = useRef(false);
  const exportRequestInFlightRef = useRef(false);
  const securityEventsRequestRef = useRef(0);
  const securityEventsCursorRef = useRef<{
    offset: number;
    first: AdminDeviceSecurityEvent | null;
    last: AdminDeviceSecurityEvent | null;
    total_count: number;
  } | null>(null);
  const revokeDialogRef = useRef<HTMLElement | null>(null);
  const revokeTriggerRef = useRef<HTMLButtonElement | null>(null);

  // Keep keyboard focus inside the privileged confirmation dialog and return
  // focus to the initiating control when it closes. Escape never dismisses an
  // in-flight revocation request.
  useEffect(() => {
    if (!selected) {
      revokeTriggerRef.current?.focus();
      revokeTriggerRef.current = null;
      return;
    }

    const dialog = revokeDialogRef.current;
    if (dialog === null) return;
    const activeDialog: HTMLElement = dialog;
    const focusableSelector = [
      "button:not([disabled])",
      "textarea:not([disabled])",
      "input:not([disabled])",
      "select:not([disabled])",
      "a[href]",
      '[tabindex]:not([tabindex="-1"])',
    ].join(",");
    const focusableElements = () => Array.from(
      activeDialog.querySelectorAll<HTMLElement>(focusableSelector),
    ).filter((element) => !element.hasAttribute("hidden"));
    (focusableElements()[0] ?? activeDialog).focus();

    function handleDialogKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        event.preventDefault();
        if (!revokeRequestInFlightRef.current) setSelected(null);
        return;
      }
      if (event.key !== "Tab") return;

      const elements = focusableElements();
      if (elements.length === 0) {
        event.preventDefault();
        activeDialog.focus();
        return;
      }
      const first = elements[0];
      const last = elements[elements.length - 1];
      if (event.shiftKey && (document.activeElement === first || !activeDialog.contains(document.activeElement))) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && (document.activeElement === last || !activeDialog.contains(document.activeElement))) {
        event.preventDefault();
        first.focus();
      }
    }

    document.addEventListener("keydown", handleDialogKeyDown);
    return () => document.removeEventListener("keydown", handleDialogKeyDown);
  }, [selected]);

  const refresh = useCallback(async () => {
    const requestId = ++inventoryRequestRef.current;
    setLoading(true);
    setError(null);
    try {
      const page = await getAdminDeviceSecurityPage(25, offset, query.trim(), filter);
      if (requestId !== inventoryRequestRef.current) return;
      setDevices(page.devices);
      setTotal(page.total_count);
      setObservedAt(page.observed_at);
    } catch {
      if (requestId !== inventoryRequestRef.current) return;
      setError("Device inventory could not be loaded. Check your access and connection, then retry.");
      setDevices([]);
      setTotal(0);
      // Do not leave a previous successful snapshot timestamp visible after
      // the current protected read has failed.
      setObservedAt(null);
    } finally {
      if (requestId === inventoryRequestRef.current) setLoading(false);
    }
  }, [offset, query, filter]);

  useEffect(() => {
    void refresh();
    return () => { inventoryRequestRef.current += 1; };
  }, [refresh]);

  useEffect(() => {
    const timeoutId = window.setTimeout(() => {
      setQuery(searchInput);
      setOffset(0);
    }, 300);
    return () => window.clearTimeout(timeoutId);
  }, [searchInput]);

  const refreshSecurityEvents = useCallback(async () => {
    const requestId = ++securityEventsRequestRef.current;
    setSecurityEventsLoading(true);
    setSecurityEventsError(null);
    setSecurityEvents([]);
    setSecurityEventsTotal(0);
    setSecurityEventsHasMore(false);
    setSecurityEventsObservedAt(null);
    try {
      // A null device ID asks the existing protected RPC for the global,
      // newest-first device-security event stream. It does not create alerts
      // or infer a threat from an empty event source.
      const page = await getAdminDeviceSecurityEvents(null, 25, securityEventsOffset);
      if (requestId !== securityEventsRequestRef.current) return;
      if (!Number.isSafeInteger(page.total_count) || page.total_count < 0) throw new Error("The security event count is inconsistent.");
      const expectedPageLength = Math.min(25, Math.max(0, page.total_count - securityEventsOffset));
      if (page.events.length !== expectedPageLength) {
        throw new Error("The security event page is short or inconsistent with its reported total.");
      }
      const previousPage = securityEventsCursorRef.current;
      let orderingBoundary: AdminDeviceSecurityEvent | undefined;
      let backwardBoundary: AdminDeviceSecurityEvent | undefined;
      if (securityEventsOffset > 0) {
        if (!previousPage || previousPage.total_count !== page.total_count) {
          throw new Error("The security event count changed while paging.");
        }
        if (securityEventsOffset === previousPage.offset + 25) {
          // Moving forward: the previously loaded page's final event must
          // remain newer than the first event in this next page.
          orderingBoundary = previousPage.last ?? undefined;
        } else if (securityEventsOffset === previousPage.offset - 25) {
          // Moving backward: this newly loaded page is newer than the page
          // we came from. Validate its internal order first, then validate
          // that its final (oldest) event is still newer than that older
          // page's first (newest) event.
          backwardBoundary = previousPage.first ?? undefined;
        } else {
          throw new Error("The security event page skipped an expected offset.");
        }
      }
      assertNewestFirst(page.events, orderingBoundary);
      if (backwardBoundary && page.events.length > 0) {
        assertNewestFirst([backwardBoundary], page.events[page.events.length - 1]);
      }
      securityEventsCursorRef.current = {
        offset: securityEventsOffset,
        first: page.events[0] ?? null,
        last: page.events[page.events.length - 1] ?? null,
        total_count: page.total_count,
      };
      setSecurityEvents(page.events);
      setSecurityEventsTotal(page.total_count);
      // Only advertise another offset page when a full source page was
      // consumed. A short/empty page with a larger stale total cannot be
      // advanced safely without a cursor-based snapshot.
      setSecurityEventsHasMore(page.events.length === 25 && securityEventsOffset + 25 < page.total_count);
      setSecurityEventsObservedAt(page.observed_at);
    } catch {
      if (requestId !== securityEventsRequestRef.current) return;
      setSecurityEvents([]);
      setSecurityEventsTotal(0);
      setSecurityEventsHasMore(false);
      setSecurityEventsObservedAt(null);
      securityEventsCursorRef.current = null;
      setSecurityEventsError("Security events could not be loaded. Check your access and connection, then retry.");
    } finally {
      if (requestId === securityEventsRequestRef.current) setSecurityEventsLoading(false);
    }
  }, [securityEventsOffset]);

  useEffect(() => {
    void refreshSecurityEvents();
    return () => { securityEventsRequestRef.current += 1; };
  }, [refreshSecurityEvents]);

  function refreshLatestSecurityEvents() {
    if (securityEventsOffset === 0) {
      void refreshSecurityEvents();
      return;
    }
    setSecurityEventsOffset(0);
  }

  async function showHistory(device: AdminDeviceSecurityRecord) {
    const requestId = ++historyRequestRef.current;
    // A previous device's older-page request may still be settling. Invalidate
    // its synchronous lock so the newly selected device can paginate.
    historyMoreRequestRef.current = false;
    setHistoryDevice(device);
    setHistoryEvents([]);
    setHistoryTotal(0);
    historyOffsetRef.current = 0;
    setHistoryHasMore(false);
    setHistoryLoadingMore(false);
    setHistoryLoading(true);
    setHistoryError(null);
    setHistoryMoreError(null);
    try {
      const page = await getAdminDeviceSecurityEvents(device.device_id, 50, 0);
      if (requestId !== historyRequestRef.current) return;
      if (!Number.isSafeInteger(page.total_count) || page.total_count < page.events.length) throw new Error("The verification event count is inconsistent.");
      assertNewestFirst(page.events);
      setHistoryEvents(page.events);
      historyOffsetRef.current = page.events.length;
      setHistoryTotal(page.total_count);
      setHistoryHasMore(page.events.length === 50 && page.events.length < page.total_count);
      if (page.events.length < Math.min(50, page.total_count)) {
        setHistoryMoreError(page.total_count > 0
          ? "The source returned a short first page. Older-page navigation is paused because offset paging could skip records; refresh this device history before continuing."
          : null);
      }
    } catch {
      if (requestId !== historyRequestRef.current) return;
      setHistoryEvents([]);
      setHistoryError("Verification history could not be loaded. Check your access and connection, then retry.");
    } finally {
      if (requestId === historyRequestRef.current) setHistoryLoading(false);
    }
  }

  async function loadOlderHistory() {
    if (!historyDevice || historyMoreRequestRef.current || historyLoadingMore || !historyHasMore) return;
    historyMoreRequestRef.current = true;
    const requestId = historyRequestRef.current;
    const deviceId = historyDevice.device_id;
    const sourceOffset = historyOffsetRef.current;
    setHistoryLoadingMore(true);
    setHistoryMoreError(null);
    try {
      const page = await getAdminDeviceSecurityEvents(deviceId, 50, sourceOffset);
      if (requestId !== historyRequestRef.current) return;
      if (!Number.isSafeInteger(page.total_count) || page.total_count < page.events.length) throw new Error("The verification event count is inconsistent.");
      if (page.total_count !== historyTotal) {
        throw new Error("The verification event count changed while paging.");
      }
      const expectedPageLength = Math.min(50, Math.max(0, historyTotal - sourceOffset));
      if (page.events.length !== expectedPageLength) {
        throw new Error("The verification event page is short or incomplete.");
      }
      const nextOffset = sourceOffset + page.events.length;
      const knownIds = new Set(historyEvents.map((event) => event.event_id));
      const overlaps = page.events.some((event) => knownIds.has(event.event_id));
      if (page.events.length === 0 || overlaps) {
        setHistoryHasMore(false);
        setHistoryMoreError("The source page made no safe forward progress. Its rows may have shifted; refresh this device history before continuing.");
        return;
      }
      assertNewestFirst(page.events, historyEvents[historyEvents.length - 1]);
      historyOffsetRef.current = nextOffset;
      setHistoryEvents((current) => [...current, ...page.events.filter((event) => !knownIds.has(event.event_id))]);
      setHistoryHasMore(nextOffset < historyTotal);
    } catch {
      if (requestId !== historyRequestRef.current) return;
      // A failed or inconsistent offset page is not safe to retry at the same
      // cursor indefinitely. Reopen the device history to obtain a fresh first
      // page and cursor after the source has settled.
      setHistoryHasMore(false);
      setHistoryMoreError("Older verification events could not be loaded safely. Close and reopen this device history to refresh its paging position.");
    } finally {
      if (requestId === historyRequestRef.current) {
        historyMoreRequestRef.current = false;
        setHistoryLoadingMore(false);
      }
    }
  }

  function csvCell(value: string | number | boolean | null): string {
    const raw = value === null ? "" : String(value);
    // Neutralize spreadsheet formula prefixes before CSV quoting.
    const safe = /^[\s]*[=+@\-]/.test(raw) ? "'" + raw : raw;
    return '"' + safe.replaceAll('"', '""') + '"';
  }

  async function exportSecurityEvents(device: AdminDeviceSecurityRecord | null) {
    if (exportRequestInFlightRef.current) return;
    exportRequestInFlightRef.current = true;
    setExportingEvents(true);
    setExportError(null);
    try {
      const pageSize = 100;
      const maximumRows = 2000;
      const firstPage = await getAdminDeviceSecurityEvents(device?.device_id ?? null, pageSize, 0);
      const expectedTotal = firstPage.total_count;
      if (!Number.isSafeInteger(expectedTotal) || expectedTotal < 0 || expectedTotal > maximumRows) {
        throw new Error("The result exceeds the safe export limit.");
      }
      const rows = [...firstPage.events];
      if (rows.length !== Math.min(pageSize, expectedTotal)) throw new Error("The first event page is incomplete.");
      const ids = new Set<number>();
      for (const event of rows) {
        if (ids.has(event.event_id)) throw new Error("Duplicate event identifiers were returned.");
        ids.add(event.event_id);
      }
      assertNewestFirst(rows);
      for (let offset = pageSize; offset < expectedTotal; offset += pageSize) {
        const page = await getAdminDeviceSecurityEvents(device?.device_id ?? null, pageSize, offset);
        const expectedPageLength = Math.min(pageSize, expectedTotal - offset);
        if (page.total_count !== expectedTotal || page.events.length !== expectedPageLength) {
          throw new Error("The event count changed during export.");
        }
        assertNewestFirst(page.events, rows[rows.length - 1]);
        for (const event of page.events) {
          if (ids.has(event.event_id)) throw new Error("Overlapping event pages were returned.");
          ids.add(event.event_id);
        }
        rows.push(...page.events);
      }
      if (rows.length !== expectedTotal) throw new Error("The export did not retrieve every reported event.");
      const headers = ["event_id", "occurred_at", "event_type", "severity", "account_name", "profile_id", "device_id", "reason", "source", "auth_sessions_terminated", "trace_id", "auth_session_id"];
      const csv = [
        headers.map(csvCell).join(","),
        ...rows.map((event) => [
          event.event_id, event.occurred_at, event.event_type, event.severity,
          event.account_name, event.profile_id, event.device_id, event.reason,
          event.source, event.auth_sessions_terminated, event.trace_id, event.auth_session_id,
        ].map(csvCell).join(",")),
      ].join("\r\n");
      const blob = new Blob(["\uFEFF", csv], { type: "text/csv;charset=utf-8" });
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = device
        ? "tacresq-device-security-" + device.device_id + ".csv"
        : "tacresq-device-security-events.csv";
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 0);
    } catch {
      setExportError("The event export could not be completed. No partial CSV was created; refresh the source and retry.");
    } finally {
      exportRequestInFlightRef.current = false;
      setExportingEvents(false);
    }
  }

  async function revoke() {
    // React state updates are asynchronous; acquire synchronously so a rapid
    // double activation cannot issue two privileged revocation RPCs.
    if (!selected || reason.trim().length < 10 || reason.trim().length > 500
      || busyId || revokeRequestInFlightRef.current) return;
    revokeRequestInFlightRef.current = true;
    setBusyId(selected.device_id);
    setError(null);
    setNotice(null);
    try {
      const result = await revokeAdminDeviceBinding(selected.device_id, reason.trim());
      setNotice(result.already_revoked
        ? "This device registration was already marked revoked. No additional registry bindings were changed. Supabase Auth sessions and already-issued access tokens were not invalidated."
        : "Device registration marked revoked and " + result.revoked_session_bindings + " associated registry binding(s) marked revoked. Supabase Auth sessions and already-issued access tokens were not invalidated; this is not an immediate device lockout.");
      setSelected(null);
      setReason("");
      await refresh();
    } catch {
      setError("The revocation result could not be confirmed. Refresh the device inventory before trying again.");
    } finally {
      revokeRequestInFlightRef.current = false;
      setBusyId(null);
    }
  }

  function closeHistory() {
    historyRequestRef.current += 1;
    historyMoreRequestRef.current = false;
    setHistoryDevice(null);
    setHistoryEvents([]);
    setHistoryTotal(0);
    setHistoryLoading(false);
    setHistoryLoadingMore(false);
    setHistoryError(null);
    setHistoryMoreError(null);
  }

  return (
    <section className="admin-device-security" aria-labelledby="admin-device-security-title" aria-busy={loading}>
      <div className="admin-device-security__heading">
        <div>
          <p className="admin-eyebrow">DEVICE REGISTRY</p>
          <h2 id="admin-device-security-title"><ShieldAlert size={19} /> Device security</h2>
          <p>Review device-registry records and mark registrations revoked with an audit reason.</p>
          <p className="admin-device-security__scope-note" role="note">Partial registry only: Android device registration is paused and browser registry enrollment is not implemented, so this is not a complete device inventory; a missing record does not mean a device is trusted or verified. Marking a registration revoked updates device-registry records and associated bindings only. It does not terminate Auth sessions, invalidate already-issued access tokens, or guarantee immediate blocking of existing API requests from that device.</p>
        </div>
        <button className="admin-refresh" type="button" onClick={() => { void refresh(); }} disabled={loading}>
          <RefreshCw size={15} className={loading ? "admin-spin" : ""} /> Refresh
        </button>
      </div>

      <section className="admin-device-security__global-events" aria-labelledby="admin-device-security-events-title" aria-busy={securityEventsLoading}>
        <div className="admin-device-security__events-heading">
          <div>
            <p className="admin-eyebrow">DEVICE SECURITY FEED</p>
            <h3 id="admin-device-security-events-title">Security events</h3>
            <p>This is a source-specific device-security event feed, not a unified alert engine. Severity reflects the recorded event classification, not a confirmed compromise.</p>
            <p className="admin-device-security__events-export-note">CSV exports are capped at 2,000 records and include account, device, trace, and Auth-session identifiers. Treat downloaded files as sensitive and store them only in approved restricted locations.</p>
          </div>
          <div className="admin-device-security__events-actions">
            <span>{securityEventsObservedAt ? "Retrieved " + formatDate(securityEventsObservedAt) : "Not yet retrieved"}</span>
            <button type="button" onClick={() => { void exportSecurityEvents(null); }} disabled={exportingEvents || securityEventsLoading || securityEventsTotal === 0}>
              <Download size={14} /> {exportingEvents ? "Exporting…" : "Export events (max 2,000)"}
            </button>
            <button type="button" onClick={refreshLatestSecurityEvents} disabled={securityEventsLoading}>
              <RefreshCw size={14} className={securityEventsLoading ? "admin-spin" : ""} /> Refresh events
            </button>
          </div>
        </div>
        {exportError && <p className="admin-device-security__message admin-device-security__message--error" role="alert">{exportError}</p>}
        {securityEventsError && <p className="admin-device-security__message admin-device-security__message--error" role="alert">{securityEventsError} <button type="button" onClick={refreshLatestSecurityEvents}>Retry events</button></p>}
        {securityEventsLoading ? <p className="admin-device-security__empty" role="status"><LoaderCircle size={16} className="admin-spin" /> Loading device-security events…</p>
          : securityEventsError ? null
          : securityEvents.length === 0 ? <p className="admin-device-security__empty" role="status">No events recorded in this feed.</p>
          : <ol className="admin-device-security__global-list">
            {securityEvents.map((event) => (
              <li key={event.event_id} className="admin-device-security__event">
                <div className="admin-device-security__event-summary">
                  <div className="admin-device-security__event-title">
                    <strong>{event.event_type.replaceAll("_", " ")}</strong>
                    <span>{event.account_name || (event.profile_id ? "Account " + event.profile_id : "Account not identified")}</span>
                  </div>
                  <div className="admin-device-security__global-meta">
                    <span className={"admin-device-security__severity admin-device-security__severity--" + event.severity}>{event.severity}</span>
                    <time dateTime={event.occurred_at}>{formatDate(event.occurred_at)}</time>
                  </div>
                  <details className="admin-device-security__event-details">
                    <summary>Event details</summary>
                    <div className="admin-device-security__global-main">
                      {event.reason && <p>{event.reason}</p>}
                      <small>{event.device_id ? "Device · " + event.device_id.slice(-8) : "No device reference"} · {event.source} · Auth sessions terminated: {event.auth_sessions_terminated ? "Yes" : "No"}</small>
                      <div className="admin-device-security__correlations">
                        {event.trace_id && <span><small>Recorded trace reference · <code>{event.trace_id}</code></small><button type="button" className="admin-device-security__related" onClick={() => onFindRelated(event.trace_id!)}>Search trace reference</button></span>}
                        {event.device_id && <span><small>Device reference · <code>{event.device_id}</code></small><button type="button" className="admin-device-security__related" onClick={() => onFindRelated(event.device_id!)}>Search device reference</button></span>}
                        {event.auth_session_id && <span><small>Auth session · <code>{event.auth_session_id}</code></small><button type="button" className="admin-device-security__related" onClick={() => onFindRelated(event.auth_session_id!)}>Search Auth session</button></span>}
                        {!event.trace_id && !event.device_id && !event.auth_session_id && <small>No trace, device, or Auth-session reference was recorded on this event. It cannot be linked to another source by timestamp or account name alone.</small>}
                      </div>
                    </div>
                  </details>
                </div>
              </li>
            ))}
          </ol>}
        <div className="admin-device-security__events-pagination">
          <span>{securityEventsTotal} recorded event{securityEventsTotal === 1 ? "" : "s"} · page {Math.floor(securityEventsOffset / 25) + 1}</span>
          <div>
            <button type="button" disabled={securityEventsOffset === 0 || securityEventsLoading || Boolean(securityEventsError)} onClick={() => setSecurityEventsOffset(Math.max(0, securityEventsOffset - 25))}>Previous</button>
            <button type="button" disabled={!securityEventsHasMore || securityEventsLoading} onClick={() => setSecurityEventsOffset(securityEventsOffset + 25)}>Next</button>
          </div>
        </div>
        {!securityEventsHasMore && securityEventsOffset + securityEvents.length < securityEventsTotal && (
          <p className="admin-device-security__events-export-note" role="status">The source returned a short page while reporting more rows. Further paging is paused; refresh the event stream to obtain a new position.</p>
        )}
      </section>

      <div className="admin-device-security__controls">
        <label>
          <span>Search devices or accounts</span>
          <span className="admin-device-security__search"><Search size={15} /><input value={searchInput} onChange={(event) => setSearchInput(event.target.value)} maxLength={120} placeholder="Name, model, account, or device ID" aria-label="Search registered devices and accounts" /></span>
        </label>
        <label>
          <span>Trust state</span>
          <select value={filter} onChange={(event) => { setFilter(event.target.value as typeof filter); setOffset(0); }}>
            <option value="all">All states</option><option value="active">Active</option><option value="restricted">Restricted</option><option value="pending">Pending</option><option value="revoked">Revoked</option>
          </select>
        </label>
      </div>

      {error && <p className="admin-device-security__message admin-device-security__message--error" role="alert"><AlertTriangle size={15} /> {error}</p>}
      {notice && <p className="admin-device-security__message" role="status"><ShieldCheck size={15} /> {notice}</p>}

      {loading ? <p className="admin-device-security__empty" role="status"><LoaderCircle size={16} className="admin-spin" /> Loading protected device records…</p>
        : devices.length === 0 ? <p className="admin-device-security__empty">No device records match this filter.</p>
        : <div className="admin-device-security__list">
          {devices.map((device) => (
            <article className="admin-device-security__device" key={device.device_id}>
              <div className="admin-device-security__device-head">
                <div><strong>{device.device_name}</strong><span>{device.account_name} · {device.account_email}</span><span className="admin-device-security__account-role">Account role: {device.account_role.replaceAll("_", " ")}</span></div>
                <span className={"admin-device-security__state admin-device-security__state--" + device.trust_status}>{device.trust_status}</span>
              </div>
              <dl>
                <div><dt>Platform</dt><dd>{device.platform} · {device.device_model || "Model not recorded"}</dd></div>
                <div><dt>App / key</dt><dd>{device.app_version || "Version unknown"} · {device.key_algorithm}</dd></div>
                <div><dt>Registered</dt><dd>{formatDate(device.registered_at)}</dd></div>
                <div><dt>Last seen / verified</dt><dd>{formatDate(device.last_seen_at)} / {formatDate(device.last_verified_at)}</dd></div>
                <div><dt>Associated session records</dt><dd>{device.associated_session_records}</dd></div>
                <div><dt>Last security event</dt><dd>{formatDate(device.last_security_event_at)}</dd></div>
              </dl>
              <div className="admin-device-security__device-actions">
                <button type="button" onClick={() => { void showHistory(device); }}>Verification history</button>
                {device.trust_status !== "revoked" && (
                  <button className="admin-device-security__revoke" type="button" onClick={(event) => { revokeTriggerRef.current = event.currentTarget; setSelected(device); setReason(""); }}>
                    Mark registration revoked
                  </button>
                )}
              </div>
              {device.revoked_at && <p className="admin-device-security__revoked">Revoked {formatDate(device.revoked_at)} · {device.revoked_reason || "No reason recorded"}</p>}
            </article>
          ))}
        </div>}

      {historyDevice && (
        <section className="admin-device-security__history" aria-labelledby="admin-device-history-title">
          <div className="admin-device-security__device-head">
            <div><h3 id="admin-device-history-title">Verification history · {historyDevice.device_name}</h3><span>Server-recorded events for this device</span></div>
            <div className="admin-device-security__history-actions">
              <button type="button" onClick={() => { void exportSecurityEvents(historyDevice); }} disabled={exportingEvents || historyLoading || historyTotal === 0}><Download size={14} /> {exportingEvents ? "Exporting…" : "Export history (max 2,000)"}</button>
              <button type="button" onClick={closeHistory}>Close history</button>
            </div>
          </div>
          {exportError && <p className="admin-device-security__message admin-device-security__message--error" role="alert">{exportError}</p>}
          {historyLoading ? <p role="status">Loading event history…</p>
            : historyError ? <p className="admin-device-security__message admin-device-security__message--error" role="alert">{historyError} <button type="button" onClick={() => { void showHistory(historyDevice); }}>Retry history</button></p>
            : historyEvents.length === 0 ? <p>No verification or security events are recorded for this device.</p>
            : <ol className="admin-device-security__events">
              {historyEvents.map((event) => (
                <li key={event.event_id}>
                  <div><strong>{event.event_type.replaceAll("_", " ")}</strong><span>{event.severity} · {formatDate(event.occurred_at)}</span></div>
                  {event.reason && <p>Reason: {event.reason}</p>}
                  <small>{event.source} · Auth sessions terminated: {event.auth_sessions_terminated ? "Yes" : "No"}</small>
                  <div className="admin-device-security__correlations">
                    {event.trace_id && <button type="button" className="admin-device-security__related" onClick={() => onFindRelated(event.trace_id!)}>Find traced activity</button>}
                    {event.device_id && <button type="button" className="admin-device-security__related" onClick={() => onFindRelated(event.device_id!)}>Find device activity</button>}
                    {event.auth_session_id && <button type="button" className="admin-device-security__related" onClick={() => onFindRelated(event.auth_session_id!)}>Find session activity</button>}
                  </div>
                </li>
              ))}
            </ol>}
          {historyMoreError && <p className="admin-device-security__message admin-device-security__message--error" role="alert">{historyMoreError}</p>}
          {historyHasMore && !historyError && (
            <button type="button" onClick={() => { void loadOlderHistory(); }} disabled={historyLoadingMore}>
              {historyLoadingMore ? "Loading…" : historyMoreError ? "Retry older events" : "Load older events"}
            </button>
          )}
        </section>
      )}

      <div className="admin-device-security__pagination">
        <span>{total} device record{total === 1 ? "" : "s"} · {observedAt ? "Retrieved " + formatDate(observedAt) : "Not yet retrieved"}</span>
        <div><button type="button" disabled={offset === 0 || loading} onClick={() => setOffset(Math.max(0, offset - 25))}>Previous</button>
          <button type="button" disabled={offset + devices.length >= total || loading} onClick={() => setOffset(offset + 25)}>Next</button></div>
      </div>

      {selected && (
        <div className="admin-device-security__dialog-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget && !busyId) setSelected(null); }}>
          <section ref={revokeDialogRef} className="admin-device-security__dialog" role="dialog" aria-modal="true" aria-labelledby="admin-device-revoke-title" aria-describedby="admin-device-revoke-description" tabIndex={-1}>
            <button className="admin-device-security__close" type="button" aria-label="Close" onClick={() => setSelected(null)} disabled={!!busyId}><X size={18} /></button>
            <p className="admin-eyebrow">CONFIRM DEVICE ACTION</p>
            <h3 id="admin-device-revoke-title">Mark {selected.device_name} registration revoked?</h3>
            <p id="admin-device-revoke-description">This updates the device registry and associated registry bindings only. It does not revoke Supabase Auth sessions, invalidate already-issued access tokens, or guarantee that existing API requests from this device are blocked. Treat this as a registry and audit action, not an immediate device lockout.</p>
            <label htmlFor="admin-device-revoke-reason">Reason (10–500 characters)</label>
            <textarea id="admin-device-revoke-reason" value={reason} onChange={(event) => setReason(event.target.value)} maxLength={500} rows={4} />
            <div className="admin-device-security__dialog-actions">
              <button type="button" onClick={() => setSelected(null)} disabled={!!busyId}>Cancel</button>
              <button type="button" onClick={() => { void revoke(); }} disabled={reason.trim().length < 10 || !!busyId}>{busyId ? "Updating registry…" : "Confirm registry update"}</button>
            </div>
          </section>
        </div>
      )}
    </section>
  );
}
