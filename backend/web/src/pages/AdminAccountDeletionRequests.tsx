import { useCallback, useEffect, useRef, useState } from "react";
import { AlertTriangle, Check, ChevronDown, ChevronLeft, ChevronRight, Clock3, LoaderCircle, RefreshCw, ShieldCheck, X } from "lucide-react";
import {
  getAdminAccountDeletionRequests,
  reviewAdminAccountDeletionRequest,
} from "@/lib/supabase";
import type {
  AdminAccountDeletionAction,
  AdminAccountDeletionPage,
  AdminAccountDeletionRequest,
  AdminAccountDeletionStatus,
} from "@/lib/supabase";
import "./AdminAccountDeletionRequests.css";

const PAGE_SIZE = 25;

function formatDate(value: string | null) {
  if (!value) return "Not recorded";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila",
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

function statusLabel(status: AdminAccountDeletionStatus) {
  return ({
    requested: "Requested",
    in_review: "In review",
    approved: "Approved for processing",
    rejected: "Rejected",
    withdrawn: "Withdrawn",
    completed: "Completed",
  })[status];
}

function eventLabel(action: string) {
  return ({
    request_submitted: "Request submitted",
    request_withdrawn: "Request withdrawn",
    review_started: "Review started",
    request_approved: "Request approved",
    request_rejected: "Request rejected",
  } as Record<string, string>)[action] ?? "Request event";
}

function canReview(request: AdminAccountDeletionRequest) {
  return request.status === "requested" || request.status === "in_review";
}

export default function AdminAccountDeletionRequests() {
  const [page, setPage] = useState<AdminAccountDeletionPage | null>(null);
  const [offset, setOffset] = useState(0);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [reviewNote, setReviewNote] = useState("");
  const [loading, setLoading] = useState(true);
  const [acting, setActing] = useState<AdminAccountDeletionAction | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const requestVersion = useRef(0);

  const refresh = useCallback(async () => {
    const version = ++requestVersion.current;
    setLoading(true);
    setError(null);
    try {
      const result = await getAdminAccountDeletionRequests(PAGE_SIZE, offset);
      if (version !== requestVersion.current) return;
      setPage(result);
      setSelectedId((current) => current && result.requests.some((item) => item.request_id === current)
        ? current
        : result.requests[0]?.request_id ?? null);
    } catch (caught) {
      if (version !== requestVersion.current) return;
      setError(caught instanceof Error ? caught.message : "Account-deletion requests could not be loaded.");
      setPage(null);
    } finally {
      if (version === requestVersion.current) setLoading(false);
    }
  }, [offset]);

  useEffect(() => {
    void refresh();
    return () => { requestVersion.current += 1; };
  }, [refresh]);

  const selected = page?.requests.find((request) => request.request_id === selectedId) ?? null;

  async function performReview(action: AdminAccountDeletionAction) {
    if (!selected || !canReview(selected) || acting) return;
    const note = reviewNote.trim();
    if ((action === "approve" || action === "reject") && note.length < 10) {
      setError("Add a review note of at least 10 characters before approving or rejecting a request.");
      return;
    }
    const prompt = action === "approve"
      ? "Approve this request for the separately controlled deletion/retention process? This will not delete any account data."
      : action === "reject"
        ? "Reject this account-deletion request? The requester will be able to see the review outcome."
        : "Move this request into review?";
    if (!window.confirm(prompt)) return;

    setActing(action);
    setError(null);
    setNotice(null);
    try {
      await reviewAdminAccountDeletionRequest(selected.request_id, action, note || null);
      setNotice(action === "start_review" ? "Request moved into review." : action === "approve" ? "Request approved for a separate processing step. No data was deleted." : "Request rejected.");
      setReviewNote("");
      await refresh();
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "The review action could not be completed.");
    } finally {
      setActing(null);
    }
  }

  const total = page?.total_count ?? 0;
  const currentPage = Math.floor(offset / PAGE_SIZE) + 1;
  const pageCount = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const pageCounts = (page?.requests ?? []).reduce((counts, item) => ({ ...counts, [item.status]: counts[item.status] + 1 }), { requested: 0, in_review: 0, approved: 0, rejected: 0, withdrawn: 0, completed: 0 });

  return (
    <section className="admin-deletion-requests" aria-labelledby="admin-deletion-requests-title" aria-busy={loading}>
      <header className="admin-deletion-requests__header">
        <div>
          <p className="admin-eyebrow">PRIVACY OPERATIONS</p>
          <h2 id="admin-deletion-requests-title">Account deletion requests</h2>
          <p>Review user-submitted requests, record the decision, and preserve an auditable history.</p>
        </div>
        <button type="button" className="admin-refresh" onClick={() => void refresh()} disabled={loading || Boolean(acting)}>
          <RefreshCw size={15} className={loading ? "admin-spin" : ""} /> Refresh
        </button>
      </header>

      <div className="admin-deletion-requests__notice" role="note">
        <ShieldCheck size={17} aria-hidden="true" />
        <p><strong>Approval is not deletion.</strong> This queue records and reviews requests only. Account/Auth removal, emergency-record retention, and completion must follow a separately approved procedure.</p>
      </div>

      {error && <div className="admin-deletion-requests__feedback is-error" role="alert"><AlertTriangle size={16} />{error}</div>}
      {notice && <div className="admin-deletion-requests__feedback is-success" role="status"><Check size={16} />{notice}</div>}

      <div className="admin-deletion-requests__page-summary" aria-label="Current page status counts">
        <span>Current page · {page?.requests.length ?? 0} of {total.toLocaleString()} requests</span>
        <div>
          <span><b>{pageCounts.requested}</b> Requested</span>
          <span><b>{pageCounts.in_review}</b> In review</span>
          <span><b>{pageCounts.approved}</b> Approved</span>
        </div>
      </div>

      <div className="admin-deletion-requests__layout">
        <div className="admin-deletion-requests__list">
          <div className="admin-deletion-requests__list-heading">
            <span>Requests</span>
            <span>{total.toLocaleString()} total</span>
          </div>
          {loading && !page ? (
            <div className="admin-deletion-requests__empty"><LoaderCircle className="admin-spin" size={20} /> Loading requests…</div>
          ) : page?.requests.length ? (
            <ul>
              {page.requests.map((request) => (
                <li key={request.request_id}>
                  <button type="button" className={"admin-deletion-requests__item" + (selectedId === request.request_id ? " is-selected" : "")} onClick={() => { setSelectedId(request.request_id); setReviewNote(""); setError(null); }}>
                    <span className="admin-deletion-requests__item-main">
                      <strong>{request.requester_name}</strong>
                      <small>{formatDate(request.requested_at)}</small>
                    </span>
                    <span className={"admin-deletion-requests__status status-" + request.status}>{statusLabel(request.status)}</span>
                    <ChevronDown size={15} aria-hidden="true" />
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <div className="admin-deletion-requests__empty">{loading ? "Refreshing…" : "No account-deletion requests have been submitted."}</div>
          )}
          <nav className="admin-deletion-requests__pagination" aria-label="Account-deletion request pages">
            <span>Page {total === 0 ? 0 : currentPage} of {pageCount}</span>
            <div>
              <button type="button" aria-label="Previous request page" disabled={offset === 0 || loading} onClick={() => { setReviewNote(""); setSelectedId(null); setOffset((value) => Math.max(0, value - PAGE_SIZE)); }}><ChevronLeft size={16} /></button>
              <button type="button" aria-label="Next request page" disabled={offset + PAGE_SIZE >= total || loading} onClick={() => { setReviewNote(""); setSelectedId(null); setOffset((value) => value + PAGE_SIZE); }}><ChevronRight size={16} /></button>
            </div>
          </nav>
        </div>

        <section className="admin-deletion-requests__detail" aria-label="Selected request details">
          {!selected ? (
            <div className="admin-deletion-requests__empty">Select a request to inspect its details and history.</div>
          ) : (
            <>
              <div className="admin-deletion-requests__detail-heading">
                <div>
                  <p className="admin-eyebrow">REQUEST DETAILS</p>
                  <h3>{selected.requester_name}</h3>
                  <span className={"admin-deletion-requests__status status-" + selected.status}>{statusLabel(selected.status)}</span>
                </div>
                <small>Submitted {formatDate(selected.requested_at)}</small>
              </div>
              <dl className="admin-deletion-requests__facts">
                <div><dt>Request reference</dt><dd><code>{selected.request_id}</code></dd></div>
                <div><dt>Profile reference</dt><dd>{selected.profile_id ?? "Profile no longer available"}</dd></div>
                <div><dt>Reason supplied</dt><dd>{selected.reason?.trim() || "No reason supplied"}</dd></div>
                <div><dt>Last reviewed</dt><dd>{formatDate(selected.reviewed_at)}</dd></div>
                <div><dt>Review note</dt><dd>{selected.review_note?.trim() || "No review note recorded"}</dd></div>
                <div><dt>Completion marker</dt><dd>{formatDate(selected.completed_at)}</dd></div>
              </dl>

              <div className="admin-deletion-requests__history">
                <h4>Request history</h4>
                {selected.event_history.length ? (
                  <ol>
                    {selected.event_history.map((event, index) => (
                      <li key={event.action + event.created_at + index}>
                        <span className="admin-deletion-requests__history-dot" />
                        <div><strong>{eventLabel(event.action)}</strong><small>{formatDate(event.created_at)} · {event.previous_status ? statusLabel(event.previous_status) + " → " : ""}{statusLabel(event.new_status)}</small>{event.actor_profile_id !== null && <small>Actor profile {event.actor_profile_id}</small>}{event.note && <p>{event.note}</p>}</div>
                      </li>
                    ))}
                  </ol>
                ) : <p className="admin-deletion-requests__muted">No event history was returned.</p>}
              </div>

              {canReview(selected) ? (
                <div className="admin-deletion-requests__actions">
                  <label htmlFor="admin-deletion-review-note">Review note <span>Required for approve/reject · shown to requester</span></label>
                  <textarea id="admin-deletion-review-note" rows={3} maxLength={1000} value={reviewNote} onChange={(event) => setReviewNote(event.target.value)} placeholder="Record the reason for the decision and any required follow-up." />
                  <div className="admin-deletion-requests__action-buttons">
                    {selected.status === "requested" && <button type="button" className="button-secondary" disabled={Boolean(acting)} onClick={() => void performReview("start_review")}>{acting === "start_review" ? <LoaderCircle className="admin-spin" size={15} /> : <Clock3 size={15} />} Start review</button>}
                    <button type="button" className="button-danger" disabled={Boolean(acting)} onClick={() => void performReview("reject")}>{acting === "reject" ? <LoaderCircle className="admin-spin" size={15} /> : <X size={15} />} Reject</button>
                    <button type="button" className="button-primary" disabled={Boolean(acting)} onClick={() => void performReview("approve")}>{acting === "approve" ? <LoaderCircle className="admin-spin" size={15} /> : <Check size={15} />} Approve</button>
                  </div>
                  <p className="admin-deletion-requests__disclaimer">Approval authorizes a separate, documented processing step. It does not remove the user, profile, incidents, messages, locations, or audit evidence.</p>
                </div>
              ) : (
                <div className="admin-deletion-requests__terminal"><ShieldCheck size={16} /> This request is no longer awaiting an Admin review action.</div>
              )}
            </>
          )}
        </section>
      </div>
    </section>
  );
}
