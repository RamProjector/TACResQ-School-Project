import { useState } from "react";
import { setAdminAccountStatus } from "@/lib/supabase";
import "./AdminAccountLifecycleControl.css";

type AccountStatus = "active" | "suspended" | "deleted";

type Props = {
  profileId: number;
  accountName: string;
  status: AccountStatus;
  onUpdated: (status: AccountStatus) => void | Promise<void>;
};

export default function AdminAccountLifecycleControl({ profileId, accountName, status, onUpdated }: Props) {
  const [reason, setReason] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [deleteConfirmationOpen, setDeleteConfirmationOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [feedbackError, setFeedbackError] = useState(false);

  async function apply(next: "active" | "suspended" | "deleted") {
    if (busy || status === "deleted" || reason.trim().length < 10 || reason.trim().length > 500) return;
    if (next === "deleted" && (!deleteConfirmationOpen || confirmation !== "DELETE")) return;

    setBusy(true);
    setFeedback(null);
    setFeedbackError(false);
    try {
      await setAdminAccountStatus(profileId, status, next, reason.trim());
      setFeedback(next === "deleted"
        ? accountName + " was soft-deleted. Normal TACResQ app access and operations are blocked; the Auth identity and database records were retained."
        : next === "suspended" ? accountName + " was suspended." : accountName + " was reactivated.");
      setReason("");
      setConfirmation("");
      setDeleteConfirmationOpen(false);
      try {
        await onUpdated(next);
      } catch {
        setFeedback(next === "deleted"
          ? accountName + " was soft-deleted and its Auth identity and database records were retained, but the directory could not refresh. Refresh the directory before another action."
          : accountName + "'s access status changed, but the directory could not refresh. Refresh before another action.");
        setFeedbackError(true);
      }
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "The account status could not be changed.");
      setFeedbackError(true);
    } finally {
      setBusy(false);
    }
  }

  if (status === "deleted") {
    return (
      <section className="admin-lifecycle-control" aria-label={"Deleted account status for " + accountName}>
        <div className="admin-lifecycle-control__status">
          <strong>Deleted · access blocked</strong>
          <span>The Auth identity, profile, and related TACResQ records remain stored. This terminal status cannot be reactivated here.</span>
        </div>
        {feedback && <p role={feedbackError ? "alert" : "status"}>{feedback}</p>}
      </section>
    );
  }

  const nextStatus = status === "active" ? "suspended" : "active";
  const reasonValid = reason.trim().length >= 10 && reason.trim().length <= 500;
  const canSubmit = reasonValid && !busy;

  return (
    <section className="admin-lifecycle-control" aria-label={"Account access controls for " + accountName}>
      <div className="admin-lifecycle-control__status">
        <strong>Account access: {status === "active" ? "Active" : "Suspended"}</strong>
        <span>{status === "active"
          ? "The account can use normal app features."
          : "Normal app access is blocked. Reactivation restores access after review."}</span>
      </div>
      <label>
        <span>Audit reason</span>
        <textarea value={reason} onChange={(event) => setReason(event.target.value.slice(0, 500))}
          minLength={10} maxLength={500} rows={3}
          placeholder="Explain the operational reason (10–500 characters)." disabled={busy} />
        <small>{reason.trim().length}/500 · at least 10 characters</small>
      </label>
      <div className="admin-lifecycle-control__actions">
        <button type="button" onClick={() => void apply(nextStatus)} disabled={!canSubmit}>
          {busy ? "Saving…" : nextStatus === "suspended" ? "Suspend account" : "Reactivate account"}
        </button>
        {!deleteConfirmationOpen && (
          <button type="button" className="admin-lifecycle-control__delete"
            onClick={() => { setDeleteConfirmationOpen(true); setConfirmation(""); }}
            disabled={!reasonValid || busy}>
            Mark account deleted
          </button>
        )}
      </div>
      {deleteConfirmationOpen && (
        <div className="admin-lifecycle-control__confirm">
          <label>
            <span>Type DELETE to confirm soft deletion</span>
            <input value={confirmation} onChange={(event) => setConfirmation(event.target.value)}
              autoComplete="off" spellCheck={false} disabled={busy} />
            <small>Only access is disabled. The Auth identity and all TACResQ data remain stored.</small>
          </label>
          <div className="admin-lifecycle-control__actions">
            <button type="button" className="admin-lifecycle-control__delete"
              onClick={() => void apply("deleted")} disabled={!canSubmit || confirmation !== "DELETE"}>
              {busy ? "Saving…" : "Confirm soft deletion"}
            </button>
            <button type="button" onClick={() => { setDeleteConfirmationOpen(false); setConfirmation(""); }} disabled={busy}>
              Cancel
            </button>
          </div>
        </div>
      )}
      {feedback && <p role={feedbackError ? "alert" : "status"}>{feedback}</p>}
    </section>
  );
}
