import { useState } from "react";
import { setAdminAccountStatus } from "@/lib/supabase";
import "./AdminAccountLifecycleControl.css";

type AccountStatus = "active" | "suspended" | "deleted";

type Props = {
  profileId: number;
  accountName: string;
  status: AccountStatus;
  onUpdated: () => void | Promise<void>;
};

export default function AdminAccountLifecycleControl({ profileId, accountName, status, onUpdated }: Props) {
  const [reason, setReason] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [feedbackError, setFeedbackError] = useState(false);
  const nextStatus: Exclude<AccountStatus, "deleted"> | "deleted" =
    status === "active" ? "suspended" : status === "suspended" ? "active" : "deleted";
  const canSubmit = reason.trim().length >= 10 && reason.trim().length <= 500
    && (nextStatus !== "deleted" || confirmation === "DELETE") && !busy;

  async function apply(next: AccountStatus) {
    if (busy || status === "deleted" || reason.trim().length < 10 || reason.trim().length > 500) return;
    if (next === "deleted" && confirmation !== "DELETE") return;
    setBusy(true);
    setFeedback(null);
    setFeedbackError(false);
    try {
      await setAdminAccountStatus(profileId, status, next, reason.trim());
      setFeedback(next === "deleted"
        ? accountName + " was soft-deleted. Normal TACResQ app access and operations are blocked; database records were retained."
        : next === "suspended" ? accountName + " was suspended." : accountName + " was reactivated.");
      setReason("");
      setConfirmation("");
      await onUpdated();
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
          <span>The profile and related emergency, assignment, message, and audit records remain stored. This terminal status cannot be reactivated here.</span>
        </div>
        {feedback && <p role={feedbackError ? "alert" : "status"}>{feedback}</p>}
      </section>
    );
  }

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
      {(
        <label>
          <span>Type DELETE to confirm soft deletion</span>
          <input value={confirmation} onChange={(event) => setConfirmation(event.target.value)}
            autoComplete="off" spellCheck={false} disabled={busy} />
          <small>Only access is disabled. TACResQ data and related records are retained.</small>
        </label>
      )}
      <div className="admin-lifecycle-control__actions">
        <button type="button" onClick={() => void apply(nextStatus)} disabled={!canSubmit}>
          {busy ? "Saving…" : nextStatus === "suspended" ? "Suspend account" : nextStatus === "active" ? "Reactivate account" : "Mark account deleted"}
        </button>
        {(status === "active" || status === "suspended") && (
          <button type="button" className="admin-lifecycle-control__delete"
            onClick={() => void apply("deleted")} disabled={!canSubmit || confirmation !== "DELETE"}>
            Mark account deleted
          </button>
        )}
      </div>
      {feedback && <p role={feedbackError ? "alert" : "status"}>{feedback}</p>}
    </section>
  );
}
