import { useCallback, useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { AlertCircle, CheckCircle2, LoaderCircle, ShieldCheck, ShieldOff } from "lucide-react";
import { getSupabase } from "@/lib/supabase";
import "./AdminTotpSettings.css";

type TotpFactor = { id: string; status: "verified" | "unverified"; name: string };

function parseFactors(value: unknown): TotpFactor[] {
  if (!Array.isArray(value)) throw new Error("Supabase returned an invalid authenticator inventory.");
  const seen = new Set<string>();
  const totpRecords = value.filter((item): item is Record<string, unknown> =>
    typeof item === "object" && item !== null && item.factor_type === "totp");
  return totpRecords.map((item) => {
    if (typeof item.id !== "string"
        || !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(item.id)
        || (item.status !== "verified" && item.status !== "unverified")
        || (item.friendly_name !== undefined && item.friendly_name !== null && typeof item.friendly_name !== "string")) {
      throw new Error("Supabase returned an invalid authenticator record.");
    }
    const key = item.id.toLowerCase();
    if (seen.has(key)) throw new Error("Supabase returned duplicate authenticator records.");
    seen.add(key);
    return { id: item.id, status: item.status, name: typeof item.friendly_name === "string" && item.friendly_name ? item.friendly_name : "Authenticator app" };
  });
}

function hasTotpMethod(methods: unknown): boolean {
  return Array.isArray(methods) && methods.some((method) =>
    method === "totp" || (typeof method === "object" && method !== null && "method" in method && method.method === "totp"));
}

async function fetchTotpFactors(): Promise<TotpFactor[]> {
  const { data, error } = await getSupabase().auth.mfa.listFactors();
  if (error) throw error;
  return parseFactors(data?.all);
}

export default function AdminTotpSettings() {
  const [factors, setFactors] = useState<TotpFactor[]>([]);
  const [loading, setLoading] = useState(true);
  const [statusUnavailable, setStatusUnavailable] = useState(false);
  const [aalConfirmationPending, setAalConfirmationPending] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [enrollment, setEnrollment] = useState<{ id: string; qrCode: string; secret: string } | null>(null);
  const [showSecret, setShowSecret] = useState(false);
  const [code, setCode] = useState("");
  const [selectedFactor, setSelectedFactor] = useState("");
  const [disableRequested, setDisableRequested] = useState(false);
  const actionInFlightRef = useRef(false);
  const refreshVersion = useRef(0);
  const mountedRef = useRef(false);
  // Only factors created by this mounted Settings flow may be cleaned up here.
  // Never remove a pending factor created by another browser or device.
  const pendingEnrollmentId = useRef<string | null>(null);

  const refresh = useCallback(async () => {
    if (!mountedRef.current) return;
    const requestId = ++refreshVersion.current;
    setLoading(true);
    setError(null);
    try {
      const next = await fetchTotpFactors();
      if (requestId !== refreshVersion.current) return;
      setFactors(next);
      setStatusUnavailable(false);
      setSelectedFactor((current) => next.some((factor) => factor.id === current && factor.status === "verified")
        ? current : next.find((factor) => factor.status === "verified")?.id ?? "");
    } catch {
      if (requestId !== refreshVersion.current) return;
      setStatusUnavailable(true);
      setError("The authenticator status could not be loaded. Retry the status check before changing TOTP.");
    } finally {
      if (requestId === refreshVersion.current) setLoading(false);
    }
  }, []);

  const cleanupOwnedPendingEnrollment = useCallback(async () => {
    const factorId = pendingEnrollmentId.current;
    if (!factorId) return;
    try {
      const currentFactors = await fetchTotpFactors();
      const currentFactor = currentFactors.find((factor) => factor.id === factorId);
      // A successful verification must never be undone by unmount cleanup.
      if (!currentFactor || currentFactor.status === "verified") {
        pendingEnrollmentId.current = null;
        return;
      }
      const { error: removeError } = await getSupabase().auth.mfa.unenroll({ factorId });
      if (!removeError) pendingEnrollmentId.current = null;
    } catch {
      // Cleanup is intentionally best-effort; a later Settings visit can show
      // and cancel any still-pending factor without touching other devices.
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    void refresh();
    return () => {
      mountedRef.current = false;
      refreshVersion.current += 1;
      const factorId = pendingEnrollmentId.current;
      // An in-flight action owns its completion path and will reconcile the
      // factor after its request settles. Avoid racing verification/cancellation.
      if (!factorId || actionInFlightRef.current) return;
      // Re-read the provider inventory before cleanup: another session may
      // have verified this factor since the current Settings view was rendered.
      void cleanupOwnedPendingEnrollment();
    };
  }, [refresh, cleanupOwnedPendingEnrollment]);


  const verified = factors.filter((factor) => factor.status === "verified");
  const pending = factors.filter((factor) => factor.status === "unverified");
  const enabled = verified.length > 0;

  async function startEnrollment() {
    if (busy || actionInFlightRef.current || loading || enabled || pending.length > 0) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth;
      const { data, error: enrollError } = await auth.mfa.enroll({
        factorType: "totp",
        friendlyName: "TACResQ Administrator",
      });
      if (enrollError) throw enrollError;
      if (typeof data?.id === "string"
          && /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(data.id)) {
        pendingEnrollmentId.current = data.id;
      }
      if (typeof data?.id !== "string" || typeof data.totp?.qr_code !== "string"
          || !/^data:image\/(?:svg\+xml|png);/i.test(data.totp.qr_code)
          || data.totp.qr_code.length > 16384
          || typeof data.totp.secret !== "string" || data.totp.secret.length < 8 || data.totp.secret.length > 512) {
        throw new Error("Invalid TOTP enrollment response.");
      }
      if (!mountedRef.current) {
        await cleanupOwnedPendingEnrollment();
        return;
      }
      setEnrollment({ id: data.id, qrCode: data.totp.qr_code, secret: data.totp.secret });
      setCode("");
      setShowSecret(false);
    } catch {
      if (mountedRef.current) {
        await cleanupOwnedPendingEnrollment();
        await refresh();
        if (mountedRef.current) setError("TOTP setup could not be started. Check Supabase Auth's authenticator settings and try again.");
      } else {
        await cleanupOwnedPendingEnrollment();
      }
    } finally {
      actionInFlightRef.current = false;
      if (mountedRef.current) setBusy(false);
      else await cleanupOwnedPendingEnrollment();
    }
  }



  async function retryAalConfirmation() {
    if (!aalConfirmationPending || busy || actionInFlightRef.current) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const { data: aal, error: aalError } = await getSupabase().auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      if (aal.currentLevel !== "aal2" || !hasTotpMethod(aal.currentAuthenticationMethods)) {
        throw new Error("AAL2 is not active for this session yet.");
      }
      if (mountedRef.current) {
        setAalConfirmationPending(false);
        await refresh();
        if (mountedRef.current) setNotice("Authenticator is verified and this session is confirmed at AAL2.");
      }
    } catch {
      if (mountedRef.current) {
        setError("The authenticator remains enrolled, but this session still cannot be confirmed at AAL2. Use Retry AAL2 confirmation after re-authenticating with your authenticator.");
      }
    } finally {
      actionInFlightRef.current = false;
      if (mountedRef.current) setBusy(false);
    }
  }

  async function verifyEnrollment(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!enrollment || !/^\d{6}$/.test(code) || busy || actionInFlightRef.current) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setError(null);
    setNotice(null);
    let factorVerified = false;
    try {
      const auth = getSupabase().auth;
      const { error: verifyError } = await auth.mfa.challengeAndVerify({ factorId: enrollment.id, code });
      if (verifyError) throw verifyError;
      factorVerified = true;
      // Supabase has activated this factor. Clear the cleanup marker before
      // the follow-up AAL read so an unmount cannot remove a verified factor.
      pendingEnrollmentId.current = null;
      if (mountedRef.current) {
        setAalConfirmationPending(true);
        setEnrollment(null);
        setCode("");
      }
      const { data: aal, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      if (aal.currentLevel !== "aal2" || !hasTotpMethod(aal.currentAuthenticationMethods)) {
        throw new Error("TOTP verification did not establish AAL2.");
      }
      if (mountedRef.current) {
        setAalConfirmationPending(false);
        setNotice("Authenticator enabled and verified. This session is now at AAL2.");
        await refresh();
      }
    } catch {
      if (factorVerified) {
        if (mountedRef.current) {
          await refresh();
          if (mountedRef.current) setError("The authenticator was verified, but the elevated session could not be confirmed. Use Retry AAL2 confirmation before continuing.");
        }
      } else if (mountedRef.current) {
        setError("That code could not be verified. Enter the current six-digit code from your authenticator app.");
      }
    } finally {
      actionInFlightRef.current = false;
      if (mountedRef.current) setBusy(false);
      else await cleanupOwnedPendingEnrollment();
    }
  }


  async function cancelPendingEnrollment(factorId: string) {
    if (busy || actionInFlightRef.current) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const currentFactors = await fetchTotpFactors();
      const currentFactor = currentFactors.find((factor) => factor.id === factorId);
      if (!currentFactor) {
        await refresh();
        if (mountedRef.current) setNotice("That unfinished setup was already removed.");
        return;
      }
      if (currentFactor.status !== "unverified") {
        throw new Error("This factor is no longer pending.");
      }
      const { error: removeError } = await getSupabase().auth.mfa.unenroll({ factorId });
      if (removeError) throw removeError;
      if (pendingEnrollmentId.current === factorId) pendingEnrollmentId.current = null;
      if (enrollment?.id === factorId) {
        if (mountedRef.current) {
          setEnrollment(null);
          setCode("");
        }
      }
      await refresh();
      if (mountedRef.current) setNotice("Unfinished authenticator setup was cancelled.");
    } catch {
      if (mountedRef.current) {
        await refresh();
        if (mountedRef.current) setError("The unfinished setup could not be cancelled. Review the refreshed factor status and try again.");
      }
    } finally {
      actionInFlightRef.current = false;
      if (mountedRef.current) setBusy(false);
      else await cleanupOwnedPendingEnrollment();
    }
  }


  async function disableTotp(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selectedFactor || !/^\d{6}$/.test(code) || busy || actionInFlightRef.current || verified.length === 0) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth;
      const { error: verifyError } = await auth.mfa.challengeAndVerify({ factorId: selectedFactor, code });
      if (verifyError) throw verifyError;
      const { data: aal, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      if (aal.currentLevel !== "aal2" || !hasTotpMethod(aal.currentAuthenticationMethods)) {
        throw new Error("AAL2 verification was not confirmed.");
      }
      // Refresh the provider inventory after step-up so newly added devices are
      // not missed and stale pending records are not treated as current state.
      const currentFactors = await fetchTotpFactors();
      if (!currentFactors.some((factor) => factor.id === selectedFactor && factor.status === "verified")) {
        throw new Error("The selected authenticator is no longer verified.");
      }
      // This is an explicit account-owner action. Remove all current TOTP
      // factors so the setting really becomes Off, including additional devices.
      for (const factor of currentFactors) {
        const { error: removeError } = await auth.mfa.unenroll({ factorId: factor.id });
        if (removeError) throw removeError;
      }
      const remainingFactors = await fetchTotpFactors();
      if (remainingFactors.length > 0) throw new Error("One or more TOTP factors remain enrolled.");
      const { error: signOutError } = await auth.signOut({ scope: "global" });
      if (signOutError) throw signOutError;
      if (mountedRef.current) {
        setCode("");
        setDisableRequested(false);
        setFactors([]);
        setNotice("TOTP is off. Active refresh sessions were revoked.");
      }
    } catch {
      if (mountedRef.current) {
        await refresh();
        if (mountedRef.current) {
          setError("TOTP could not be disabled. The factor list was not assumed to be cleared; review the refreshed status and try again.");
        }
      }
    } finally {
      actionInFlightRef.current = false;
      if (mountedRef.current) setBusy(false);
    }
  }

  return (
    <article className="admin-settings-security-card admin-totp-card">
      <span className="admin-settings-security-card__icon">{enabled ? <ShieldCheck size={18} /> : <ShieldOff size={18} />}</span>
      <div className="admin-totp-card__body">
        <div className="admin-totp-card__heading"><strong>Administrator TOTP</strong><span className={enabled ? "admin-totp-state admin-totp-state--on" : "admin-totp-state"}>{loading ? "CHECKING" : statusUnavailable ? "UNAVAILABLE" : enabled ? "ON" : "OFF"}</span></div>
        <p>{statusUnavailable ? "Authenticator state could not be verified." : enabled ? verified.length + " verified authenticator" + (verified.length === 1 ? "" : "s") + " on this account." : "No verified authenticator is active on this account."}</p>
        {pending.length > 0 && <div className="admin-totp-pending"><strong>Unfinished setup</strong><span>{pending.length} pending authenticator{pending.length === 1 ? "" : "s"}. Cancel an abandoned setup before starting another.</span>{pending.map((factor) => <button key={factor.id} className="button button--quiet" type="button" onClick={() => { void cancelPendingEnrollment(factor.id); }} disabled={busy}>Cancel pending setup</button>)}</div>}
        {enrollment && (
          <div className="admin-totp-enrollment">
            <p>"Scan the QR code with Google Authenticator, then verify a current six-digit code to turn TOTP on."</p>
            <img className="mfa-qr" src={enrollment.qrCode} alt="TOTP enrollment QR code" />
            <label htmlFor="admin-totp-secret">Manual setup key</label>
            <div className="mfa-secret-field"><input id="admin-totp-secret" type={showSecret ? "text" : "password"} readOnly value={enrollment.secret} autoComplete="off" /><button className="button button--quiet" type="button" onClick={() => setShowSecret((value) => !value)}>{showSecret ? "Hide key" : "Show key"}</button></div>
            <form className="admin-totp-form" onSubmit={(event) => { void verifyEnrollment(event); }}>
              <label htmlFor="admin-totp-enroll-code">Six-digit code</label>
              <input id="admin-totp-enroll-code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} value={code} onChange={(event) => setCode(event.target.value.replace(/\D/g, "").slice(0, 6))} required />
              <button className="button button--primary" type="submit" disabled={busy || code.length !== 6}>{busy ? "Verifying…" : "Verify and enable TOTP"}</button>
              <button className="button button--quiet" type="button" disabled={busy} onClick={() => { void cancelPendingEnrollment(enrollment.id); }}>Cancel setup</button>
            </form>
          </div>
        )}
        {enabled && disableRequested && (
          <form className="admin-totp-form" onSubmit={(event) => { void disableTotp(event); }}>
            <p>Verify with an enrolled authenticator before removing all TOTP factors. Active sessions will be signed out. Privileged administrator actions will stay locked until TOTP is enabled again. Previously issued access tokens may remain valid until they expire.</p>
            {verified.length > 1 && <label htmlFor="admin-totp-disable-factor">Authenticator</label>}
            {verified.length > 1 && <select id="admin-totp-disable-factor" value={selectedFactor} onChange={(event) => setSelectedFactor(event.target.value)}>{verified.map((factor) => <option key={factor.id} value={factor.id}>{factor.name}</option>)}</select>}
            <label htmlFor="admin-totp-disable-code">Current six-digit code</label>
            <input id="admin-totp-disable-code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} value={code} onChange={(event) => setCode(event.target.value.replace(/\D/g, "").slice(0, 6))} required />
            <button className="button button--danger" type="submit" disabled={busy || code.length !== 6}>{busy ? "Verifying and disabling…" : "Confirm turn TOTP off"}</button>
            <button className="button button--quiet" type="button" disabled={busy} onClick={() => { setDisableRequested(false); setCode(""); }}>Cancel</button>
          </form>
        )}
        {!enabled && !enrollment && pending.length === 0 && <button className="button button--primary" type="button" role="switch" aria-checked={false} aria-label="Enable administrator TOTP" onClick={() => { void startEnrollment(); }} disabled={loading || busy || statusUnavailable}>{busy ? "Preparing…" : "Turn TOTP on"}</button>}
        {enabled && !disableRequested && <p>Backup authenticators are managed in Security → Account protection.</p>}
        {enabled && !disableRequested && <button className="button button--danger" type="button" role="switch" aria-checked={true} aria-label="Disable administrator TOTP" onClick={() => { setDisableRequested(true); setCode(""); setError(null); }} disabled={loading || busy || statusUnavailable}>Turn TOTP off</button>}
        {aalConfirmationPending && <div className="admin-totp-recovery"><p>The authenticator is enrolled and verified. Confirm the current session assurance level before using privileged Admin actions.</p><button className="button button--quiet" type="button" onClick={() => { void retryAalConfirmation(); }} disabled={busy}> {busy ? "Checking session…" : "Retry AAL2 confirmation"} </button></div>}
        {statusUnavailable && <button className="button button--quiet" type="button" onClick={() => { void refresh(); }} disabled={loading || busy}>Retry status check</button>}
        {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={16} />{error}</div>}
        {notice && <div className="inline-alert inline-alert--success" role="status"><CheckCircle2 size={16} />{notice}</div>}
        {loading && <LoaderCircle size={18} className="spin" aria-label="Checking authenticator status" />}
      </div>
    </article>
  );
}
