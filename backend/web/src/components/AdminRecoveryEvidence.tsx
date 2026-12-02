import { useCallback, useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { AlertCircle, CheckCircle2, ChevronLeft, ChevronRight, Clock3, LoaderCircle, Plus, RefreshCw, ShieldCheck } from "lucide-react";
import {
  getAdminRecoveryEvidencePage,
  recordAdminRecoveryEvidence,
  type AdminRecoveryEvidence,
  type AdminRecoveryEvidenceProvider,
  type AdminRecoveryEvidenceType,
} from "@/lib/supabase";
import "./AdminRecoveryEvidence.css";

const PAGE_SIZE = 10;
const providers: { value: AdminRecoveryEvidenceProvider; label: string }[] = [
  { value: "supabase_database", label: "Supabase database" },
  { value: "supabase_storage", label: "Supabase Storage" },
  { value: "supabase_auth", label: "Supabase Auth / configuration" },
  { value: "render", label: "Render hosting" },
  { value: "fcm", label: "FCM delivery infrastructure" },
  { value: "other", label: "Other approved recovery system" },
];
const evidenceTypes: { value: AdminRecoveryEvidenceType; label: string }[] = [
  { value: "backup_created", label: "Backup created" },
  { value: "checksum_verified", label: "Checksum verified" },
  { value: "restore_drill_passed", label: "Isolated restore drill passed" },
  { value: "restore_drill_failed", label: "Isolated restore drill failed" },
  { value: "recovery_configuration_reviewed", label: "Recovery configuration reviewed" },
];

function localDateTimeValue(date = new Date()) {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

function formatDate(value: string) {
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila", dateStyle: "medium", timeStyle: "short",
  }).format(date);
}

function eventLabel(value: AdminRecoveryEvidenceType) {
  return evidenceTypes.find((item) => item.value === value)?.label ?? value.replaceAll("_", " ");
}

function providerLabel(value: AdminRecoveryEvidenceProvider) {
  return providers.find((item) => item.value === value)?.label ?? value;
}

function csvCell(value: string | number | null) {
  const raw = value === null ? "" : String(value);
  const safe = /^[\s]*[=+@\-]/.test(raw) ? "'" + raw : raw;
  return '"' + safe.replaceAll('"', '""') + '"';
}

export default function AdminRecoveryEvidence() {
  const [events, setEvents] = useState<AdminRecoveryEvidence[]>([]);
  const [total, setTotal] = useState(0);
  const [providerFilter, setProviderFilter] = useState<AdminRecoveryEvidenceProvider | "all">("all");
  const [pageIndex, setPageIndex] = useState(0);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [lastCheckedAt, setLastCheckedAt] = useState<string | null>(null);
  const [paginationBlocked, setPaginationBlocked] = useState(false);
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<string | null>(null);
  const exportInFlight = useRef(false);
  const [evidenceType, setEvidenceType] = useState<AdminRecoveryEvidenceType>("backup_created");
  const [provider, setProvider] = useState<AdminRecoveryEvidenceProvider>("supabase_database");
  const [reference, setReference] = useState("");
  const [sha256, setSha256] = useState("");
  const [observedAt, setObservedAt] = useState(() => localDateTimeValue());
  const [note, setNote] = useState("");
  const requestVersion = useRef(0);
  const submitInFlight = useRef(false);

  const refresh = useCallback(async () => {
    const requestId = ++requestVersion.current;
    setLoading(true);
    setError(null);
    setEvents([]);
    setLastCheckedAt(null);
    setPaginationBlocked(false);
    try {
      const result = await getAdminRecoveryEvidencePage(PAGE_SIZE, pageIndex * PAGE_SIZE, providerFilter);
      if (requestId !== requestVersion.current) return;
      if (pageIndex > 0 && pageIndex * PAGE_SIZE >= result.total_count) {
        setTotal(result.total_count);
        setPageIndex(Math.max(0, Math.ceil(result.total_count / PAGE_SIZE) - 1));
        return;
      }
      if (pageIndex > 0 && result.events.length < PAGE_SIZE
        && pageIndex * PAGE_SIZE + result.events.length < result.total_count) {
        setEvents(result.events);
        setTotal(result.total_count);
        setLastCheckedAt(result.observed_at);
        setPaginationBlocked(true);
        setError("The evidence source returned a short page while reporting more records. Further paging is paused; refresh the register to obtain a new position.");
        return;
      }
      setEvents(result.events);
      setTotal(result.total_count);
      setLastCheckedAt(result.observed_at);
    } catch {
      if (requestId !== requestVersion.current) return;
      setEvents([]);
      setTotal(0);
      // Provider/PostgREST exception details can contain internal schema information.
      setError("Recovery evidence could not be loaded. Check Admin access and connection, then retry.");
    } finally {
      if (requestId === requestVersion.current) setLoading(false);
    }
  }, [pageIndex, providerFilter]);

  useEffect(() => {
    void refresh();
    return () => { requestVersion.current += 1; };
  }, [refresh]);


  async function exportEvidence() {
    if (exportInFlight.current || loading || saving || submitInFlight.current) return;
    exportInFlight.current = true;
    setExporting(true);
    setExportError(null);
    try {
      const pageSize = 100;
      const maximumRows = 2000;
      const first = await getAdminRecoveryEvidencePage(pageSize, 0, providerFilter);
      const expectedTotal = first.total_count;
      if (!Number.isSafeInteger(expectedTotal) || expectedTotal < 0 || expectedTotal > maximumRows) {
        throw new Error("The evidence history exceeds the safe export limit.");
      }
      const rows = [...first.events];
      if (rows.length !== Math.min(pageSize, expectedTotal)) throw new Error("The first evidence page is incomplete.");
      const ids = new Set<number>();
      for (const item of rows) {
        if (ids.has(item.id)) throw new Error("Duplicate evidence identifiers were returned.");
        ids.add(item.id);
      }
      const assertOrder = (page: AdminRecoveryEvidence[], previous?: AdminRecoveryEvidence) => {
        let prior = previous ?? null;
        for (const item of page) {
          if (prior) {
            const priorTime = Date.parse(prior.created_at);
            const currentTime = Date.parse(item.created_at);
            if (currentTime > priorTime || (currentTime === priorTime && item.id >= prior.id)) {
              throw new Error("The evidence source returned an inconsistent order.");
            }
          }
          prior = item;
        }
      };
      assertOrder(rows);
      for (let offset = pageSize; offset < expectedTotal; offset += pageSize) {
        const page = await getAdminRecoveryEvidencePage(pageSize, offset, providerFilter);
        const expectedLength = Math.min(pageSize, expectedTotal - offset);
        if (page.total_count !== expectedTotal || page.events.length !== expectedLength) {
          throw new Error("The evidence count changed during export.");
        }
        assertOrder(page.events, rows[rows.length - 1]);
        for (const item of page.events) {
          if (ids.has(item.id)) throw new Error("Overlapping evidence pages were returned.");
          ids.add(item.id);
        }
        rows.push(...page.events);
      }
      if (rows.length !== expectedTotal) throw new Error("The evidence export is incomplete.");
      const headers = ["record_id", "evidence_type", "provider", "evidence_reference", "artifact_sha256", "observed_at", "operator_note", "actor_name", "actor_profile_id", "recorded_at"];
      const csv = [
        headers.map(csvCell).join(","),
        ...rows.map((item) => [
          item.id, item.evidence_type, item.provider, item.evidence_reference,
          item.artifact_sha256, item.observed_at, item.note, item.actor_name,
          item.actor_profile_id, item.created_at,
        ].map(csvCell).join(",")),
      ].join("\r\n");
      const blob = new Blob(["\uFEFF", csv], { type: "text/csv;charset=utf-8" });
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = "tacresq-recovery-evidence-" + providerFilter + ".csv";
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 0);
    } catch {
      setExportError("The evidence export could not be completed. No partial CSV was created; refresh the source and retry. Exports are limited to 2,000 consistent records.");
    } finally {
      exportInFlight.current = false;
      setExporting(false);
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitInFlight.current || saving || exportInFlight.current) return;
    const cleanReference = reference.trim();
    const cleanNote = note.trim();
    const cleanHash = sha256.trim().toLowerCase();
    if (!cleanReference || cleanReference.length > 240 || /[\x00-\x1f\x7f]/.test(cleanReference)) {
      setError("Enter a safe evidence reference between 1 and 240 printable characters. Do not paste credentials or signed URLs.");
      return;
    }
    if (cleanNote.length > 500 || /[\x00-\x1f\x7f]/.test(cleanNote)) {
      setError("The operator note must be 500 characters or fewer and contain no control characters.");
      return;
    } 
    if (/https?:\/\//i.test(cleanReference) || /https?:\/\//i.test(cleanNote)) {
      setError("Do not store URLs or signed links here. Use an approved non-secret evidence reference.");
      return;
    }
    if (cleanHash && !/^[0-9a-f]{64}$/.test(cleanHash)) {
      setError("The SHA-256 value must contain exactly 64 hexadecimal characters.");
      return;
    }
    if (evidenceType === "checksum_verified" && !cleanHash) {
      setError("A SHA-256 digest is required for checksum verification evidence.");
      return;
    }
    if ((evidenceType === "restore_drill_passed" || evidenceType === "restore_drill_failed")
      && (cleanNote.length < 40 || !/isolat/i.test(cleanNote) || !/review/i.test(cleanNote))) {
      setError("Restore-drill evidence requires a note of at least 40 characters that identifies the isolated restore target and the review performed.");
      return;
    }
    const observed = new Date(observedAt);
    if (!Number.isFinite(observed.getTime()) || observed.getTime() > Date.now() + 5 * 60_000) {
      setError("Enter a valid observation time that is not in the future.");
      return;
    }
    submitInFlight.current = true;
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      await recordAdminRecoveryEvidence({
        evidenceType,
        provider,
        reference: cleanReference,
        sha256: cleanHash || null,
        observedAt: observed.toISOString(),
        note: cleanNote,
      });
      setReference("");
      setSha256("");
      setNote("");
      setPageIndex(0);
      setNotice("Operator-attested evidence was recorded. This entry does not independently verify the provider artifact or restore result.");
      if (pageIndex === 0 && (providerFilter === "all" || providerFilter === provider)) {
        await refresh();
      } else {
        setProviderFilter("all");
      }
    } catch {
      // Do not reflect provider or database exception text into the privileged UI.
      setError("Recovery evidence could not be recorded. Check Admin access and connection, then retry.");
    } finally {
      submitInFlight.current = false;
      setSaving(false);
    }
  }

  const pageCount = Math.ceil(total / PAGE_SIZE);
  return (
    <section className="admin-recovery-evidence" aria-labelledby="admin-recovery-evidence-title" aria-busy={loading || saving || exporting}>
      <div className="admin-recovery-evidence__heading">
        <div>
          <p className="admin-eyebrow">OPERATOR EVIDENCE REGISTER</p>
          <h3 id="admin-recovery-evidence-title"><ShieldCheck size={18} /> Record recovery evidence</h3>
          <p>Append-only, administrator-attributed records of backup and restore checks.</p>
        </div>
        <button type="button" className="admin-refresh" onClick={() => { void refresh(); }} disabled={loading || saving || exporting}>
          <RefreshCw size={14} className={loading ? "admin-spin" : ""} /> Refresh
        </button>
      </div>
      <div className="admin-recovery-evidence__disclosure" role="note">
        <AlertCircle size={17} />
        <p><strong>Operator attestation, not provider verification.</strong> The register stores the reference and result you submit. It does not query Supabase or Render backup jobs, validate the referenced object, verify a digest against downloaded bytes, or prove a restore succeeded. Only record a passed restore after an isolated drill has actually been completed and reviewed.</p>
      </div>
      {error && <p className="admin-recovery-evidence__message admin-recovery-evidence__message--error" role="alert">{error}</p>}
      {notice && <p className="admin-recovery-evidence__message" role="status"><CheckCircle2 size={15} /> {notice}</p>}
      <form className="admin-recovery-evidence__form" onSubmit={submit}>
        <div className="admin-recovery-evidence__form-heading">
          <h4><Plus size={16} /> Add evidence entry</h4>
          <span>Admin MFA required</span>
        </div>
        <div className="admin-recovery-evidence__fields">
          <label><span>Evidence event</span><select value={evidenceType} onChange={(event) => setEvidenceType(event.target.value as AdminRecoveryEvidenceType)}>{evidenceTypes.map((item) => <option key={item.value} value={item.value}>{item.label}</option>)}</select></label>
          <label><span>Recovery system</span><select value={provider} onChange={(event) => setProvider(event.target.value as AdminRecoveryEvidenceProvider)}>{providers.map((item) => <option key={item.value} value={item.value}>{item.label}</option>)}</select></label>
          <label className="admin-recovery-evidence__wide"><span>Evidence reference</span><input value={reference} onChange={(event) => setReference(event.target.value)} maxLength={240} required placeholder="Approved backup ID, immutable object reference, or drill record ID" /></label>
          <label><span>Observed at</span><input type="datetime-local" value={observedAt} onChange={(event) => setObservedAt(event.target.value)} required /></label>
          <label><span>Artifact SHA-256 {evidenceType === "checksum_verified" ? "(required)" : "(optional)"}</span><input value={sha256} onChange={(event) => setSha256(event.target.value.replace(/[^0-9a-f]/gi, "").slice(0, 64))} maxLength={64} spellCheck={false} placeholder="64 hexadecimal characters" /></label>
          <label className="admin-recovery-evidence__wide"><span>Operator note {evidenceType === "restore_drill_passed" || evidenceType === "restore_drill_failed" ? "(required for restore drills)" : ""}</span><textarea value={note} onChange={(event) => setNote(event.target.value)} maxLength={500} rows={2} placeholder={evidenceType === "restore_drill_passed" || evidenceType === "restore_drill_failed" ? "Identify the isolated restore target, what was restored, reviewer, and measured result. Minimum 40 characters." : "Record scope, isolated target, reviewer, or measured result. Never include secrets or personal/incident data."} /></label>
        </div>
        <div className="admin-recovery-evidence__form-actions">
          <span>Submitted identity is derived from the authenticated administrator session.</span>
          <button className="admin-settings-save" type="submit" disabled={saving || loading || exporting || !reference.trim() || (evidenceType === "checksum_verified" && sha256.length !== 64) || ((evidenceType === "restore_drill_passed" || evidenceType === "restore_drill_failed") && (note.trim().length < 40 || !/isolat/i.test(note) || !/review/i.test(note)))}>
            {saving ? <LoaderCircle size={15} className="admin-spin" /> : <Plus size={15} />} {saving ? "Recording…" : "Record evidence"}
          </button>
        </div>
      </form>
      <div className="admin-recovery-evidence__list-heading">
        <div><h4>Recorded evidence</h4><span>{total.toLocaleString()} entries · {lastCheckedAt ? "Retrieved " + formatDate(lastCheckedAt) : "Not retrieved"} · CSV export max 2,000</span></div>
        <button type="button" className="admin-recovery-evidence__export" onClick={() => { void exportEvidence(); }} disabled={loading || saving || exporting || total > 2000} aria-label="Export recovery evidence CSV">{exporting ? <LoaderCircle size={14} className="admin-spin" /> : <ShieldCheck size={14} />} {exporting ? "Exporting…" : "Export CSV"}</button>
        <label><span>System</span><select value={providerFilter} disabled={loading || saving || exporting} onChange={(event) => { setPageIndex(0); setProviderFilter(event.target.value as AdminRecoveryEvidenceProvider | "all"); }}><option value="all">All systems</option>{providers.map((item) => <option key={item.value} value={item.value}>{item.label}</option>)}</select></label>
      </div>
      {exportError && <p className="admin-recovery-evidence__message admin-recovery-evidence__message--error" role="alert">{exportError}</p>}
      {loading ? <p className="admin-recovery-evidence__empty" role="status"><LoaderCircle size={15} className="admin-spin" /> Loading recorded evidence…</p>
        : events.length === 0 ? <p className="admin-recovery-evidence__empty">No operator-attested recovery evidence has been recorded for this filter.</p>
        : <ol className="admin-recovery-evidence__list">
          {events.map((item) => (
            <li key={item.id}>
              <div className="admin-recovery-evidence__event-main">
                <strong>{eventLabel(item.evidence_type)}</strong>
                <span>{providerLabel(item.provider)} · {item.evidence_reference}</span>
                {item.artifact_sha256 && <code>SHA-256 · {item.artifact_sha256}</code>}
                {item.note && <p>{item.note}</p>}
                <small>Recorded by {item.actor_name} · Observed {formatDate(item.observed_at)}</small>
              </div>
              <time dateTime={item.created_at}>{formatDate(item.created_at)}</time>
            </li>
          ))}
        </ol>}
      <div className="admin-recovery-evidence__pagination" role="navigation" aria-label="Recovery evidence pages">
        <span>Page {pageCount === 0 ? 0 : pageIndex + 1} of {pageCount}</span>
        <div>
          <button type="button" onClick={() => setPageIndex(Math.max(0, pageIndex - 1))} disabled={pageIndex === 0 || loading || saving || exporting}><ChevronLeft size={14} /> Previous</button>
          <button type="button" onClick={() => setPageIndex(pageIndex + 1)} disabled={loading || saving || exporting || paginationBlocked || pageIndex + 1 >= pageCount}>Next <ChevronRight size={14} /></button>
        </div>
      </div>
      {paginationBlocked && <p className="admin-recovery-evidence__message" role="status">Pagination is paused because the source page and reported total disagree. Refresh before continuing.</p>}
      <p className="admin-recovery-evidence__footnote"><Clock3 size={13} /> Entries are append-only and tied to the authenticated administrator. They do not replace encrypted off-site backups, provider retention, immutable manifests, or independent restore validation.</p>
    </section>
  );
}
