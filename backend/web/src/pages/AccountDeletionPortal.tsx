import { useCallback, useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import type { Session } from "@supabase/supabase-js";
import { AlertCircle, ArrowLeft, CheckCircle2, LoaderCircle, LogOut, ShieldCheck, Trash2 } from "lucide-react";
import { Brand } from "@/components/Brand";
import {
  getMyAccountDeletionRequest,
  getMyProfile,
  getSupabase,
  submitMyAccountDeletionRequest,
  withdrawMyAccountDeletionRequest,
} from "@/lib/supabase";
import type { AccountDeletionSelfRequest, TacruProfile } from "@/lib/supabase";
import "./AccountDeletionPortal.css";

function statusText(status: AccountDeletionSelfRequest["status"]) {
  return ({
    requested: "Request received",
    in_review: "Under review",
    approved: "Approved for processing",
    rejected: "Request declined",
    withdrawn: "Request withdrawn",
    completed: "Processing marked complete",
  })[status];
}

function formatDate(value: string | null) {
  if (!value) return "Not recorded";
  const date = new Date(value);
  return Number.isFinite(date.getTime())
    ? new Intl.DateTimeFormat("en-PH", { timeZone: "Asia/Manila", dateStyle: "medium", timeStyle: "short" }).format(date)
    : "Time unavailable";
}

export default function AccountDeletionPortal() {
  const [session, setSession] = useState<Session | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [profile, setProfile] = useState<TacruProfile | null>(null);
  const [request, setRequest] = useState<AccountDeletionSelfRequest | null>(null);
  const [loading, setLoading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const authEventVersion = useRef(0);
  const profileRequestVersion = useRef(0);

  useEffect(() => {
    const previousTitle = document.title;
    document.title = "TACResQ | Account deletion request";
    return () => { document.title = previousTitle; };
  }, []);

  useEffect(() => {
    const client = getSupabase();
    let active = true;
    const { data: { subscription } } = client.auth.onAuthStateChange((_event, nextSession) => {
      authEventVersion.current += 1;
      profileRequestVersion.current += 1;
      if (active) {
        if (!nextSession) {
          setProfile(null);
          setRequest(null);
          setLoading(false);
        }
        setSession(nextSession);
      }
    });
    const initialVersion = authEventVersion.current;
    void client.auth.getSession().then(({ data, error: sessionError }) => {
      if (!active || initialVersion !== authEventVersion.current) return;
      if (sessionError) setError("Your sign-in session could not be restored. Please sign in again.");
      setSession(data.session);
    }).catch(() => {
      if (active) setError("Your sign-in session could not be restored. Please sign in again.");
    }).finally(() => {
      if (active) setAuthLoading(false);
    });
    return () => { active = false; subscription.unsubscribe(); };
  }, []);

  const refresh = useCallback(async () => {
    if (!session) return;
    const authVersion = authEventVersion.current;
    const requestVersion = ++profileRequestVersion.current;
    setLoading(true);
    setError(null);
    try {
      const [nextProfile, nextRequest] = await Promise.all([getMyProfile(), getMyAccountDeletionRequest()]);
      if (authVersion !== authEventVersion.current || requestVersion !== profileRequestVersion.current) return;
      setProfile(nextProfile);
      setRequest(nextRequest);
    } catch (cause) {
      if (authVersion !== authEventVersion.current || requestVersion !== profileRequestVersion.current) return;
      setError(cause instanceof Error ? cause.message : "Account-deletion details could not be loaded.");
      setProfile(null);
      setRequest(null);
    } finally {
      if (authVersion === authEventVersion.current && requestVersion === profileRequestVersion.current) {
        setLoading(false);
      }
    }
  }, [session]);

  useEffect(() => {
    if (!session) {
      profileRequestVersion.current += 1;
      setProfile(null);
      setRequest(null);
      setLoading(false);
      return;
    }
    void refresh();
  }, [refresh]);

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      const { error: signInError } = await getSupabase().auth.signInWithPassword({ email: email.trim(), password });
      if (signInError) throw signInError;
      setPassword("");
    } catch {
      setError("Sign-in could not be completed. Check your email and password, then try again.");
    } finally {
      setSubmitting(false);
    }
  }

  async function submitRequest(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (confirmation !== "DELETE") {
      setError("Type DELETE exactly to confirm your account-deletion request.");
      return;
    }
    if (request && ["requested", "in_review", "approved"].includes(request.status)) {
      setError("An open account-deletion request already exists for this account.");
      return;
    }
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      await submitMyAccountDeletionRequest(reason || null);
      setConfirmation("");
      setReason("");
      setNotice("Your request was submitted. You can return to this page to check its status.");
      await refresh();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Your request could not be submitted.");
    } finally {
      setSubmitting(false);
    }
  }

  async function withdrawRequest() {
    if (!request || request.status !== "requested" || submitting) return;
    if (!window.confirm("Withdraw this account-deletion request? Your account will remain active.")) return;
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      const withdrawn = await withdrawMyAccountDeletionRequest();
      setNotice(withdrawn ? "Your request has been withdrawn." : "The request could not be withdrawn because its status has changed.");
      await refresh();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "The request could not be withdrawn.");
    } finally {
      setSubmitting(false);
    }
  }

  async function signOut() {
    if (submitting) return;
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      const { error: signOutError } = await getSupabase().auth.signOut({ scope: "local" });
      if (signOutError) throw signOutError;
      authEventVersion.current += 1;
      profileRequestVersion.current += 1;
      setSession(null);
      setProfile(null);
      setRequest(null);
      setNotice("You have been signed out.");
    } catch {
      setError("Sign-out could not be completed. Your current session may still be active; try again.");
    } finally {
      setSubmitting(false);
    }
  }

  if (authLoading) {
    return <main className="account-deletion-page"><div className="account-deletion-loading"><LoaderCircle className="account-deletion-spin" size={22} /> Checking sign-in…</div></main>;
  }

  return (
    <main className="account-deletion-page">
      <header className="account-deletion-header">
        <Brand />
        {session && <button type="button" className="account-deletion-signout" onClick={() => void signOut()} disabled={submitting}><LogOut size={15} /> {submitting ? "Please wait…" : "Sign out"}</button>}
      </header>
      <div className="account-deletion-content">
        <p className="account-deletion-eyebrow">TACRESQ · PRIVACY</p>
        <h1>Account deletion request</h1>
        <p className="account-deletion-lead">Use this page to request deletion of your TACResQ account and check the status of a request already submitted.</p>

        <section className="account-deletion-explainer">
          <ShieldCheck size={20} />
          <div>
            <strong>What happens after you submit</strong>
            <p>Your request is linked to the account you sign in with and reviewed by an authorized administrator. Submission does not immediately remove your sign-in identity or emergency-response records. Some incident, safety, legal, and audit records may need to be retained under applicable obligations.</p>
          </div>
        </section>

        {error && <div className="account-deletion-feedback is-error" role="alert"><AlertCircle size={16} />{error}</div>}
        {notice && <div className="account-deletion-feedback is-success" role="status"><CheckCircle2 size={16} />{notice}</div>}

        {!session ? (
          <section className="account-deletion-card">
            <h2>Sign in to continue</h2>
            <p>Sign in with the TACResQ account whose data you want to delete. This page does not create accounts or change your account role.</p>
            <form onSubmit={signIn}>
              <label htmlFor="deletion-email">Account email</label>
              <input id="deletion-email" type="email" autoComplete="username" value={email} onChange={(event) => setEmail(event.target.value)} required disabled={submitting} />
              <label htmlFor="deletion-password">Password</label>
              <input id="deletion-password" type="password" autoComplete="current-password" value={password} onChange={(event) => setPassword(event.target.value)} required disabled={submitting} />
              <button type="submit" disabled={submitting}>{submitting ? <><LoaderCircle className="account-deletion-spin" size={16} /> Signing in…</> : "Sign in securely"}</button>
            </form>
            <a href="/admin/">Return to the TACResQ portal <ArrowLeft size={14} /></a>
          </section>
        ) : loading ? (
          <div className="account-deletion-card account-deletion-loading"><LoaderCircle className="account-deletion-spin" size={20} /> Loading account details…</div>
        ) : profile ? (
          <>
            <section className="account-deletion-card">
              <div className="account-deletion-account">
                <div><span>Signed-in account</span><strong>{profile.name}</strong><small>{session.user.email ?? profile.email}</small></div>
                <span className="account-deletion-account-role">{profile.role}</span>
              </div>
              {request && (
                <div className="account-deletion-current-request">
                  <div><span>Current request status</span><strong>{statusText(request.status)}</strong></div>
                  <dl>
                    <div><dt>Submitted</dt><dd>{formatDate(request.requested_at)}</dd></div>
                    <div><dt>Last reviewed</dt><dd>{formatDate(request.reviewed_at)}</dd></div>
                    <div><dt>Processing marker</dt><dd>{formatDate(request.completed_at)}</dd></div>
                  </dl>
                  {request.review_note && <p className="account-deletion-review-note"><strong>Administrator note:</strong> {request.review_note}</p>}
                  {request.status === "requested" && <button type="button" className="account-deletion-secondary" onClick={() => void withdrawRequest()} disabled={submitting}>Withdraw request</button>}
                  {request.status === "approved" && <p className="account-deletion-status-note">Your request has been approved for a separate processing step. Approval does not mean deletion has been completed.</p>}
                  {request.status === "completed" && <p className="account-deletion-status-note">The request is marked complete. Contact TACRU through its official support channel if you need clarification about retained records.</p>}
                </div>
              )}
              {(!request || ["rejected", "withdrawn"].includes(request.status)) && (
                <form className="account-deletion-request-form" onSubmit={submitRequest}>
                  <h2>{request ? "Submit another request" : "Request account deletion"}</h2>
                  <p>This action requests review. It does not immediately delete your account.</p>
                  <label htmlFor="deletion-reason">Reason (optional)</label>
                  <textarea id="deletion-reason" rows={3} maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} placeholder="You may leave this blank." disabled={submitting} />
                  <small className="account-deletion-field-hint">Do not include passwords, one-time codes, or emergency medical details.</small>
                  <label htmlFor="deletion-confirmation">Type DELETE to confirm</label>
                  <input id="deletion-confirmation" value={confirmation} onChange={(event) => setConfirmation(event.target.value)} autoComplete="off" spellCheck={false} maxLength={6} required disabled={submitting} />
                  <button type="submit" disabled={submitting || confirmation !== "DELETE"}>{submitting ? <><LoaderCircle className="account-deletion-spin" size={16} /> Submitting…</> : <><Trash2 size={16} /> Submit deletion request</>}</button>
                </form>
              )}
            </section>
          </>
        ) : (
          <section className="account-deletion-card">
            <h2>Account profile unavailable</h2>
            <p>The signed-in identity does not currently resolve to a TACResQ profile. No deletion request was submitted.</p>
            <button type="button" onClick={() => void signOut()}>Sign out</button>
          </section>
        )}

        <footer className="account-deletion-footer">
          <p>Need help? Use the in-app Help and guidance information or contact TACRU through its verified official support channel. Do not send passwords, one-time codes, or emergency medical details in a deletion request.</p>
          <a href="/admin/">Return to portal sign-in <ArrowLeft size={14} /></a>
        </footer>
      </div>
    </main>
  );
}
