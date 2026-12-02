import { useCallback, useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { AlertCircle, CheckCircle2, Clock3, Eye, EyeOff, LogOut, RefreshCw, ShieldCheck, ShieldX } from "lucide-react";
import { getSupabase } from "@/lib/supabase";

type SecurityFactor = { id: string; name: string; status: string };
type TotpFactorRecord = { id: string; friendly_name?: string; status: "verified" | "unverified" };

function parseTotpFactorInventory(value: unknown): TotpFactorRecord[] {
  if (!Array.isArray(value)) throw new Error("The authenticator inventory response was invalid.");
  const seenIds = new Set<string>();
  const factors: TotpFactorRecord[] = [];
  for (const candidate of value) {
    if (typeof candidate !== "object" || candidate === null || !("factor_type" in candidate) ||
      typeof candidate.factor_type !== "string" || candidate.factor_type.length === 0 ||
      !("id" in candidate) || typeof candidate.id !== "string" ||
      !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(candidate.id) ||
      seenIds.has(candidate.id.toLowerCase()) ||
      !("status" in candidate) || (candidate.status !== "verified" && candidate.status !== "unverified") ||
      ("friendly_name" in candidate && candidate.friendly_name !== null && typeof candidate.friendly_name !== "string")) {
      throw new Error("The authenticator inventory contains an invalid or duplicate factor record.");
    }
    seenIds.add(candidate.id.toLowerCase());
    if (candidate.factor_type !== "totp") continue;
    factors.push({
      id: candidate.id,
      friendly_name: typeof candidate.friendly_name === "string" ? candidate.friendly_name : undefined,
      status: candidate.status,
    });
  }
  return factors;
}

type SecuritySnapshot = {
  currentLevel: string | null;
  usedTotp: boolean;
  factors: SecurityFactor[];
};
function parseTotpEnrollment(value: unknown): Enrollment {
  if (typeof value !== "object" || value === null || !("id" in value) ||
    typeof value.id !== "string" ||
    !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value.id) ||
    !("totp" in value) || typeof value.totp !== "object" || value.totp === null ||
    !("qr_code" in value.totp) || typeof value.totp.qr_code !== "string" ||
    !/^data:image\/(?:svg\+xml|png);/i.test(value.totp.qr_code) || value.totp.qr_code.length > 16384 ||
    !("secret" in value.totp) || typeof value.totp.secret !== "string" ||
    value.totp.secret.length < 8 || value.totp.secret.length > 512) {
    throw new Error("The backup authenticator enrollment response was invalid.");
  }
  return { factorId: value.id, qrCode: value.totp.qr_code, secret: value.totp.secret };
}

type Enrollment = { factorId: string; qrCode: string; secret: string };

function hasTotpMethod(data: { currentLevel: string | null; currentAuthenticationMethods?: unknown[] | null }) {
  const methods = data.currentAuthenticationMethods ?? [];
  const usedTotp = methods.some((method) =>
    typeof method === "string" ? method === "totp" :
      typeof method === "object" && method !== null && "method" in method && method.method === "totp"
  );
  return usedTotp;
}

function formatLevel(level: string | null) {
  if (level === "aal2") return "Elevated (AAL2)";
  if (level === "aal1") return "Password session (AAL1)";
  return "Unavailable";
}

function safeAuthErrorMessage(error: unknown, fallback: string) {
  const code = typeof error === "object" && error !== null && "code" in error
    ? String((error as { code?: unknown }).code ?? "")
    : "";
  const knownMessages = new Set([
    "Verify your authenticator again before adding a backup device.",
    "The maximum number of authenticator factors is already registered.",
    "The backup authenticator was not confirmed for this session. Please try again.",
    "Verify your authenticator again before revoking all sessions.",
    "Verify your authenticator again before removing a factor.",
    "This authenticator is no longer registered. Refresh the security status.",
    "Keep at least one verified authenticator registered for administrator access.",
  ]);
  if (error instanceof Error && knownMessages.has(error.message)) return error.message;
  if (["mfa_verification_failed", "invalid_otp", "mfa_verification_rejected"].includes(code)) {
    return "The authenticator code could not be verified. Check the current six-digit code and try again.";
  }
  if (code === "insufficient_aal") return "Verify your authenticator again before continuing.";
  if (code === "too_many_enrolled_mfa_factors") return "The maximum number of authenticator factors is already registered.";
  if (code === "mfa_factor_name_conflict") return "An authenticator with this name already exists. Refresh the factor list and try again.";
  return fallback;
}

export default function AdminSecurityStatus() {
  const [snapshot, setSnapshot] = useState<SecuritySnapshot | null>(null);
  const [lastCheckedAt, setLastCheckedAt] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [enrollment, setEnrollment] = useState<Enrollment | null>(null);
  const [verificationCode, setVerificationCode] = useState("");
  const [showEnrollmentSecret, setShowEnrollmentSecret] = useState(false);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [confirmGlobalSignOut, setConfirmGlobalSignOut] = useState(false);
  const [confirmRemoveFactorId, setConfirmRemoveFactorId] = useState<string | null>(null);
  const [removalCode, setRemovalCode] = useState("");
  const refreshVersion = useRef(0);
  const pendingEnrollmentId = useRef<string | null>(null);
  const mountedRef = useRef(false);
  // React state updates are asynchronous; lock privileged Auth mutations before
  // a second click can start a duplicate enrollment, verification, or revocation.
  const actionInFlightRef = useRef(false);

  const refresh = useCallback(async () => {
    const requestId = ++refreshVersion.current;
    setLoading(true);
    setError(null);
    setActionError(null);
    setNotice(null);
    setConfirmRemoveFactorId(null);
    setRemovalCode("");
    setConfirmGlobalSignOut(false);
    // Do not present the previous session/factor inventory as current while
    // a new Supabase Auth read is in flight.
    setSnapshot(null);
    setLastCheckedAt(null);
    try {
      const auth = getSupabase().auth;
      const [aalResult, factorsResult] = await Promise.all([
        auth.mfa.getAuthenticatorAssuranceLevel(),
        auth.mfa.listFactors(),
      ]);
      if (aalResult.error) throw aalResult.error;
      if (factorsResult.error) throw factorsResult.error;
      const usedTotp = hasTotpMethod(aalResult.data);
      if (requestId !== refreshVersion.current) return;
      const totpFactors = parseTotpFactorInventory(factorsResult.data?.all);
      setSnapshot({
        currentLevel: aalResult.data.currentLevel ?? null,
        usedTotp,
        factors: totpFactors.map((factor) => ({
          id: factor.id,
          name: factor.friendly_name || "Authenticator app",
          status: factor.status,
        })),
      });
      setLastCheckedAt(new Date().toISOString());
    } catch (cause) {
      if (requestId !== refreshVersion.current) return;
      setError(safeAuthErrorMessage(cause, "Could not retrieve the current MFA status. Check your access and connection, then retry."));
      setSnapshot(null);
      setLastCheckedAt(null);
    } finally {
      if (requestId === refreshVersion.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    void refresh();
    return () => {
      mountedRef.current = false;
      // Ignore a response from an earlier request after unmount or effect cleanup.
      refreshVersion.current += 1;
    };
  }, [refresh]);

  useEffect(() => () => {
    // Navigating away must not leave an abandoned, unverified factor behind.
    // This is best-effort cleanup; Supabase remains the authority on factor state.
    // A rejected cleanup must not become an unhandled promise after this view unmounts.
    const factorId = pendingEnrollmentId.current;
    if (!factorId) return;
    try {
      void getSupabase().auth.mfa.unenroll({ factorId }).catch(() => {
        // The component is already unmounted, so there is no safe UI surface
        // for retrying. Keep this explicitly best-effort rather than leaking
        // an unhandled rejection; the next security-status read is authoritative.
      });
    } catch {
      // Client initialization may also fail during teardown.
    }
  }, []);

  const verifiedFactors = snapshot?.factors.filter((factor) => factor.status === "verified") ?? [];
  const pendingFactors = snapshot?.factors.filter((factor) => factor.status !== "verified") ?? [];
  const canManageFactors = snapshot?.currentLevel === "aal2" && snapshot.usedTotp === true;

  async function addBackupAuthenticator() {
    if (busy || actionInFlightRef.current || enrollment || !snapshot || snapshot.factors.length >= 10) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setActionError(null);
    setNotice(null);
    try {
      // Do not rely on the status snapshot rendered earlier; require a fresh
      // TOTP-verified AAL2 session immediately before creating another factor.
      const auth = getSupabase().auth;
      const { data: aal, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      const usedTotp = aal.currentLevel === "aal2" && hasTotpMethod(aal);
      if (aal.currentLevel !== "aal2" || !usedTotp) {
        throw new Error("Verify your authenticator again before adding a backup device.");
      }
      // Do not trust the rendered factor count when another session may have
      // enrolled a device since this page was loaded.
      const { data: latestFactors, error: factorsError } = await auth.mfa.listFactors();
      if (factorsError) throw factorsError;
      const currentTotpFactors = parseTotpFactorInventory(latestFactors?.all);
      // Supabase's account factor cap applies to the complete inventory, not
      // only TOTP factors. Count WebAuthn and other factor types as well.
      if (!Array.isArray(latestFactors?.all) || latestFactors.all.length >= 10) {
        await refresh();
        throw new Error("The maximum number of authenticator factors is already registered.");
      }
      const existingNames = new Set(currentTotpFactors.map((factor) => factor.friendly_name || "Authenticator app"));
      let suffix = 1;
      while (existingNames.has(`TACResQ Backup ${suffix}`)) suffix += 1;
      const { data, error: enrollError } = await getSupabase().auth.mfa.enroll({
        factorType: "totp",
        friendlyName: `TACResQ Backup ${suffix}`,
      });
      if (enrollError) throw enrollError;
      const validatedEnrollment = parseTotpEnrollment(data);
      pendingEnrollmentId.current = validatedEnrollment.factorId;
      // The enrollment request may resolve after navigation has already run
      // teardown. In that case, immediately cancel the newly-created pending
      // factor instead of leaving an abandoned enrollment in the account.
      if (!mountedRef.current) {
        try {
          const { error: cleanupError } = await auth.mfa.unenroll({ factorId: validatedEnrollment.factorId });
          if (!cleanupError) pendingEnrollmentId.current = null;
        } catch {
          // Best-effort cleanup; a later factor inventory remains authoritative.
        }
        return;
      }
      setEnrollment(validatedEnrollment);
      setVerificationCode("");
      setShowEnrollmentSecret(false);
    } catch (cause) {
      setActionError(safeAuthErrorMessage(cause, "A backup authenticator could not be started. Check your access and connection, then retry."));
    } finally {
      actionInFlightRef.current = false;
      setBusy(false);
    }
  }

  async function verifyBackupAuthenticator(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!enrollment || !/^\d{6}$/.test(verificationCode) || busy || actionInFlightRef.current) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setActionError(null);
    try {
      const auth = getSupabase().auth;
      const { error: verifyError } = await auth.mfa.challengeAndVerify({
        factorId: enrollment.factorId,
        code: verificationCode,
      });
      if (verifyError) throw verifyError;
      // challengeAndVerify has now verified this factor. Clear the pending
      // enrollment marker immediately so unmount cleanup cannot unenroll a
      // verified backup factor if the follow-up assurance read fails.
      pendingEnrollmentId.current = null;
      setEnrollment(null);
      setVerificationCode("");
      setShowEnrollmentSecret(false);
      const { data, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      const usedTotp = data.currentLevel === "aal2" && hasTotpMethod(data);
      if (data.currentLevel !== "aal2" || !usedTotp) {
        throw new Error("The backup authenticator was not confirmed for this session. Please try again.");
      }
      await refresh();
      setNotice("Backup authenticator verified and added.");
    } catch (cause) {
      setActionError(safeAuthErrorMessage(cause, "The authenticator code could not be verified. Check the current six-digit code and try again."));
    } finally {
      actionInFlightRef.current = false;
      setBusy(false);
    }
  }

  async function signOutAllDevices() {
    if (busy || actionInFlightRef.current) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setActionError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth;
      const { data, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      const methods = data.currentAuthenticationMethods ?? [];
      const usedTotp = methods.some((method) =>
        typeof method === "string" ? method === "totp" :
          typeof method === "object" && method !== null && method.method === "totp"
      );
      if (data.currentLevel !== "aal2" || !usedTotp) {
        setConfirmGlobalSignOut(false);
        throw new Error("Verify your authenticator again before revoking all sessions.");
      }
      const { error: signOutError } = await auth.signOut({ scope: "global" });
      if (signOutError) throw signOutError;
      // A successful global sign-out clears this browser session as well.
    } catch (cause) {
      setActionError(safeAuthErrorMessage(cause, "All-device sign-out could not be completed. Refresh the session status and retry."));
      setBusy(false);
    } finally {
      actionInFlightRef.current = false;
    }
  }

  async function removeAuthenticatorFactor(factor: SecurityFactor) {
    if (busy || actionInFlightRef.current) return;
    if (!/^\d{6}$/.test(removalCode.trim())) {
      setActionError("Enter the current six-digit Google Authenticator code to remove this factor.");
      return;
    }
    if (factor.status === "verified" && verifiedFactors.length <= 1) {
      setActionError("Keep at least one verified authenticator registered for administrator access.");
      setConfirmRemoveFactorId(null);
      return;
    }
    actionInFlightRef.current = true;
    setBusy(true);
    setActionError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth;
      const { data: aal, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      const methods = aal.currentAuthenticationMethods ?? [];
      const usedTotp = methods.some((method) =>
        typeof method === "string" ? method === "totp" :
          typeof method === "object" && method !== null && method.method === "totp"
      );
      if (aal.currentLevel !== "aal2" || !usedTotp) {
        throw new Error("Verify your authenticator again before removing a factor.");
      }
      // Re-read factor inventory immediately before removal. The rendered
      // snapshot may be stale if another browser removed a backup factor.
      const { data: latestFactors, error: factorsError } = await auth.mfa.listFactors();
      if (factorsError) throw factorsError;
      const currentTotpFactors = parseTotpFactorInventory(latestFactors?.all);
      const currentTarget = currentTotpFactors.find((item) => item.id === factor.id);
      if (!currentTarget) {
        setConfirmRemoveFactorId(null);
        throw new Error("This authenticator is no longer registered. Refresh the security status.");
      }
      const currentVerifiedFactors = currentTotpFactors.filter((item) => item.status === "verified");
      if (currentTarget.status === "verified" && currentVerifiedFactors.length <= 1) {
        setConfirmRemoveFactorId(null);
        throw new Error("Keep at least one verified authenticator registered for administrator access.");
      }
      const challengeFactor = currentVerifiedFactors.find((item) => item.id !== currentTarget.id) ?? currentVerifiedFactors[0];
      if (!challengeFactor) throw new Error("A verified Google Authenticator factor is required to authorize factor removal.");
      const { error: challengeError } = await auth.mfa.challengeAndVerify({
        factorId: challengeFactor.id,
        code: removalCode.trim(),
      });
      if (challengeError) throw challengeError;
      // Re-read after the fresh challenge: another browser may have changed
      // either factor while the user was completing the code challenge.
      const { data: confirmedFactors, error: confirmedFactorsError } = await auth.mfa.listFactors();
      if (confirmedFactorsError) throw confirmedFactorsError;
      const confirmedTotpFactors = parseTotpFactorInventory(confirmedFactors?.all);
      const confirmedTarget = confirmedTotpFactors.find((item) => item.id === currentTarget.id);
      const confirmedChallengeFactor = confirmedTotpFactors.find((item) => item.id === challengeFactor.id && item.status === "verified");
      if (!confirmedTarget || !confirmedChallengeFactor) {
        setConfirmRemoveFactorId(null);
        throw new Error("The authenticator list changed during verification. Refresh the security status before retrying.");
      }
      const confirmedVerifiedCount = confirmedTotpFactors.filter((item) => item.status === "verified").length;
      if (confirmedTarget.status === "verified" && confirmedVerifiedCount <= 1) {
        setConfirmRemoveFactorId(null);
        throw new Error("Keep at least one verified authenticator registered for administrator access.");
      }
      const { error: unenrollError } = await auth.mfa.unenroll({ factorId: confirmedTarget.id });
      if (unenrollError) throw unenrollError;
      if (pendingEnrollmentId.current === factor.id) pendingEnrollmentId.current = null;
      if (enrollment?.factorId === factor.id) {
        setEnrollment(null);
        setVerificationCode("");
      }
      setConfirmRemoveFactorId(null);
      setRemovalCode("");
      await refresh();
      setNotice(factor.name + " was removed.");
    } catch (cause) {
      setRemovalCode("");
      setActionError(safeAuthErrorMessage(cause, "The authenticator factor could not be removed. Refresh the factor list and retry."));
    } finally {
      actionInFlightRef.current = false;
      setBusy(false);
    }
  }

  async function cancelBackupEnrollment() {
    if (!enrollment || busy || actionInFlightRef.current) return;
    actionInFlightRef.current = true;
    setBusy(true);
    setActionError(null);
    try {
      const { error: unenrollError } = await getSupabase().auth.mfa.unenroll({ factorId: enrollment.factorId });
      if (unenrollError) throw unenrollError;
      pendingEnrollmentId.current = null;
      setEnrollment(null);
      setVerificationCode("");
      setShowEnrollmentSecret(false);
      await refresh();
      setNotice("Unverified backup enrollment cancelled.");
    } catch (cause) {
      setActionError(safeAuthErrorMessage(cause, "The pending enrollment could not be cancelled. Refresh the factor list and retry."));
    } finally {
      actionInFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <section className="admin-panel admin-security-status" aria-labelledby="admin-security-status-title" aria-busy={loading || busy}>
      <div className="admin-panel__heading">
        <div>
          <p className="admin-eyebrow">LIVE SESSION CHECK</p>
          <h2 id="admin-security-status-title"><ShieldCheck size={19} /> Current MFA status</h2>
        </div>
        <button className="admin-refresh" type="button" onClick={() => { void refresh(); }} disabled={loading || busy}>
          <RefreshCw size={15} className={loading ? "admin-spin" : ""} /> Refresh status
        </button>
      </div>
      {lastCheckedAt && snapshot && <p className="admin-security-status__checked">Last checked {new Intl.DateTimeFormat("en-PH", { timeZone: "Asia/Manila", dateStyle: "medium", timeStyle: "short" }).format(new Date(lastCheckedAt))} (Asia/Manila). Refresh to retrieve the latest session and factor state.</p>}
      {loading && snapshot && <p className="admin-security-status__message" role="status" aria-live="polite"><Clock3 size={16} /> Refreshing Supabase Auth status…</p>}
      {loading && !snapshot ? (
        <p className="admin-security-status__message" role="status" aria-live="polite"><Clock3 size={16} /> Checking Supabase Auth…</p>
      ) : error ? (
        <p className="admin-security-status__message admin-security-status__message--error" role="alert"><AlertCircle size={16} /> {error}</p>
      ) : snapshot ? (
        <>
          <div className="admin-security-status__grid">
            <div className="admin-security-status__item">
              <span>Current session</span>
              <strong>{formatLevel(snapshot.currentLevel)}</strong>
              <small>{snapshot.currentLevel === "aal2" && snapshot.usedTotp ? "TOTP verified for this session" : "This session has not completed TOTP verification"}</small>
            </div>
            <div className="admin-security-status__item">
              <span>Verified authenticator factors</span>
              <strong>{verifiedFactors.length}</strong>
              <small>{verifiedFactors.length > 0 ? verifiedFactors.map((factor) => factor.name).join(", ") : "No verified TOTP factor found"}</small>
            </div>
          </div>
          {verifiedFactors.length < 2 && (
            <div className="admin-security-status__recovery-warning" role="status">
              <strong>{verifiedFactors.length === 0 ? "No verified authenticator is available" : "Add a backup authenticator to prevent lockout"}</strong>
              <p>{verifiedFactors.length === 0
                ? "A verified TOTP factor is required for administrator access. Complete authenticator setup before relying on this account for incident operations."
                : "Only one verified device is protecting this administrator account. If it is lost or unavailable, you may be locked out of privileged controls. Register and verify a second authenticator on a separate device before removing the current one."}</p>
            </div>
          )}
          <section className="admin-security-status__factor-list" aria-labelledby="admin-security-factor-list-title">
            <h3 id="admin-security-factor-list-title">Registered authenticator factors</h3>
            {snapshot.factors.length === 0 ? (
              <p>No TOTP factors are registered for this account.</p>
            ) : (
              <ul>
                {snapshot.factors.map((factor) => (
                  <li key={factor.id}>
                    <span className="admin-security-status__factor-icon">{factor.status === "verified" ? <CheckCircle2 size={16} /> : <ShieldX size={16} />}</span>
                    <span><strong>{factor.name}</strong><small>{factor.status === "verified" ? "Verified" : "Pending verification"}</small></span>
                    {confirmRemoveFactorId === factor.id ? (
                      <span className="admin-security-status__actions" role="group" aria-label={`Confirm removal of ${factor.name}`} aria-live="polite" aria-atomic="true">
                        <label className="admin-security-status__remove-code" htmlFor={`admin-remove-totp-${factor.id}`}>
                          <span>Current Google Authenticator code</span>
                          <input id={`admin-remove-totp-${factor.id}`} type="text" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} value={removalCode} onChange={(event) => setRemovalCode(event.target.value.replace(/\D/g, "").slice(0, 6))} placeholder="000000" />
                        </label>
                        <button className="admin-refresh" type="button" onClick={() => { setConfirmRemoveFactorId(null); setRemovalCode(""); }} disabled={busy}>Keep</button>
                        <button className="admin-refresh admin-security-status__danger-action" type="button" onClick={() => { void removeAuthenticatorFactor(factor); }} disabled={busy || !canManageFactors || removalCode.length !== 6 || (factor.status === "verified" && verifiedFactors.length <= 1)}>{busy ? "Removing…" : "Confirm remove"}</button>
                      </span>
                    ) : (
                      <button className="admin-refresh admin-security-status__danger-action" type="button" onClick={() => { setActionError(null); setRemovalCode(""); setConfirmRemoveFactorId(factor.id); }} disabled={busy || !canManageFactors || (factor.status === "verified" && verifiedFactors.length <= 1)} title={!canManageFactors ? "Verify an authenticator in this session before managing factors" : factor.status === "verified" && verifiedFactors.length <= 1 ? "Add and verify a backup authenticator before removing this factor" : "Remove this authenticator"}>{factor.status === "verified" && verifiedFactors.length <= 1 ? "Primary factor locked" : "Remove"}</button>
                    )}
                  </li>
                ))}
              </ul>
            )}
            {pendingFactors.length > 0 && <p className="admin-security-status__note">{pendingFactors.length} pending factor(s) are not accepted for privileged operations.</p>}
            {!canManageFactors && <p className="admin-security-status__note" role="status">Verify a registered authenticator in this session to add or remove factors. Factor-management actions remain unavailable until the session reaches TOTP-verified AAL2.</p>}
          </section>
          <section className="admin-security-status__revocation" aria-labelledby="admin-security-revocation-title">
            <div>
              <h3 id="admin-security-revocation-title">Sign out all devices</h3>
              <p>Revoke refreshable Supabase sessions for this account across TACResQ browsers and devices, including the Android app. This action requires a current TOTP-verified AAL2 session.</p>
            </div>
            {!confirmGlobalSignOut ? (
              <button className="admin-refresh admin-security-status__danger-action" type="button" onClick={() => { setActionError(null); setConfirmGlobalSignOut(true); }} disabled={busy || snapshot.currentLevel !== "aal2" || !snapshot.usedTotp}>
                <LogOut size={15} /> Sign out all devices
              </button>
            ) : (
              <div className="admin-security-status__confirm" role="group" aria-label="Confirm global sign-out" aria-live="polite" aria-atomic="true">
                <p><strong>Confirm global sign-out?</strong> All devices will need to sign in again. Already-issued access tokens may remain valid until they expire.</p>
                <div className="admin-security-status__actions">
                  <button className="admin-refresh" type="button" onClick={() => setConfirmGlobalSignOut(false)} disabled={busy}>Cancel</button>
                  <button className="admin-refresh admin-security-status__danger-action" type="button" onClick={() => { void signOutAllDevices(); }} disabled={busy}>{busy ? "Revoking sessions…" : "Confirm sign out everywhere"}</button>
                </div>
              </div>
            )}
          </section>
          <section className="admin-security-status__backup" aria-labelledby="admin-security-backup-title">
            <div>
              <h3 id="admin-security-backup-title">Backup authenticator</h3>
              <p>Add a second authenticator on a separate device so access does not depend on one phone. TACResQ uses Supabase's supported TOTP factor flow; recovery codes are not assumed to be enabled for project users.</p>
            </div>
            {!enrollment && (
              <button className="admin-refresh" type="button" onClick={() => { void addBackupAuthenticator(); }} disabled={busy || !canManageFactors || snapshot.factors.length >= 10}>
                Add backup authenticator
              </button>
            )}
            {snapshot.factors.length >= 10 && <p className="admin-security-status__note">Supabase's per-user MFA factor limit has been reached.</p>}
          </section>
          {enrollment && (
            <form className="admin-security-status__enrollment" aria-labelledby="admin-security-enrollment-title" aria-describedby="admin-backup-enrollment-guidance" onSubmit={verifyBackupAuthenticator}>
              <h3 id="admin-security-enrollment-title">Register the backup device</h3>
              <p id="admin-backup-enrollment-guidance">Scan this QR code with an authenticator app on a different device. Keep the setup key private and do not send it to anyone.</p>
              <img src={enrollment.qrCode} alt="QR code for the backup authenticator" />
              <label htmlFor="admin-backup-secret">Manual setup key</label>
              <div className="admin-security-status__secret-field">
                <input id="admin-backup-secret" type={showEnrollmentSecret ? "text" : "password"} readOnly value={enrollment.secret} autoComplete="off" spellCheck={false} aria-describedby="admin-backup-secret-guidance" />
                <button className="admin-refresh" type="button" onClick={() => setShowEnrollmentSecret((visible) => !visible)} aria-label={showEnrollmentSecret ? "Hide manual setup key" : "Show manual setup key"} aria-pressed={showEnrollmentSecret}>
                  {showEnrollmentSecret ? <EyeOff size={15} /> : <Eye size={15} />}{showEnrollmentSecret ? "Hide key" : "Show key"}
                </button>
              </div>
              <small id="admin-backup-secret-guidance">The key is hidden until you choose to reveal it. Treat it like a password and do not share it.</small>
              <label htmlFor="admin-backup-code">Six-digit code</label>
              <input id="admin-backup-code" type="text" aria-describedby="admin-backup-enrollment-guidance" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} placeholder="000000" value={verificationCode} onChange={(event) => setVerificationCode(event.target.value.replace(/\D/g, "").slice(0, 6))} required />
              <div className="admin-security-status__actions">
                <button className="admin-refresh" type="button" onClick={() => { void cancelBackupEnrollment(); }} disabled={busy}>Cancel</button>
                <button className="admin-refresh" type="submit" disabled={busy || verificationCode.length !== 6}>{busy ? "Verifying…" : "Verify backup device"}</button>
              </div>
            </form>
          )}
          {actionError && <p className="admin-security-status__message admin-security-status__message--error" role="alert"><AlertCircle size={16} /> {actionError}</p>}
          {notice && <p className="admin-security-status__message admin-security-status__message--success" role="status"><CheckCircle2 size={16} /> {notice}</p>}
          <details className="admin-security-status__coverage">
            <summary>Security coverage &amp; deployment notes</summary>
              <div className="admin-security-status__coverage-heading">
                <div>
                  <p className="admin-eyebrow">BRANCH IMPLEMENTATION INVENTORY</p>
                  <h3 id="admin-security-coverage-title">Database controls defined in this branch</h3>
                  <p>This inventory describes code and migrations in the current branch only. It is separate from the live MFA and session controls above and does not confirm that any database migration has been applied to a deployed environment.</p>
                </div>
              </div>
              <div className="admin-security-status__coverage-grid">
                <div className="admin-security-status__coverage-group">
                  <h4><ShieldCheck size={15} /> Implemented in branch · deployment unverified</h4>
                  <ul>
                    <li><strong>TOTP + AAL2 gate</strong><span>Admin RPCs require an active Admin profile, a TOTP method in the session claims, AAL2, and a current matching Auth session record.</span></li>
                    <li><strong>Protected Admin operations</strong><span>User listing, role changes, audit retrieval, and analytics summary are wrapped by the MFA gate.</span></li>
                    <li><strong>Audit-table read protection</strong><span>Direct reads of Admin audit records also require TOTP-verified AAL2 claims.</span></li>
                    <li><strong>Role-change accountability</strong><span>Role changes require a reason and are recorded through the protected Admin operation.</span></li>
                  </ul>
                  <p className="admin-security-status__coverage-caveat">Environment verification: unavailable. Do not treat these controls as active in production until the target project's migration history and deployed database behavior have been independently checked.</p>
                </div>
                <div className="admin-security-status__coverage-group admin-security-status__coverage-group--gaps">
                  <h4><ShieldX size={15} /> Not verified by this Admin console</h4>
                  <ul>
                    <li><strong>Account suspension</strong><span>The User management page implements reason-required suspend/reactivate actions for ordinary non-Admin accounts. The connected Supabase migration ledger includes 20261125020926, and read-only catalog inspection confirms the deployed transition RPC grants EXECUTE to authenticated while denying anon and PUBLIC; it is SECURITY DEFINER with search_path pinned to pg_catalog. The function independently enforces active Admin + AAL2/TOTP, expected-status compare-and-set, self/Admin-target exclusion, active-assignment protection, and atomic lifecycle audit. This verifies the transition-RPC boundary only—not complete suspension enforcement across every direct RPC, Storage bucket, Edge Function, or legacy Laravel/Sanctum path. Already-issued access JWTs are not globally revoked by this action.</span></li>
                    <li><strong>Denied-action audit trail</strong><span>Trusted Laravel-mediated role-gate denials are now written as rejected API-operation events with the authenticated local account ID and can be reviewed through Activity Log → Role denials. Admin re-authentication failures and suspended-account requests also have Laravel-side rejection events. This remains best-effort and covers only the Laravel API path; direct Supabase/PostgREST permission denials, unauthenticated requests, and all privileged RPC denials are not yet captured in this feed. Audit-sink delivery is not live-verified.</span></li>
                    <li><strong>Device-security telemetry</strong><span>The branch includes a trusted database writer for device-verifier and Play Integrity outcomes, plus owner/Admin revocation events, using minimized event records. Hosted deployment, physical-device execution, and complete event coverage across every client path remain unverified. Empty results are not evidence that devices are safe.</span></li>
                    <li><strong>Backup and restore status</strong><span>Live backup-job and restore-drill evidence is not connected to this page.</span></li>
                    <li><strong>Push-delivery monitoring</strong><span>The protected Activity Log now includes the server-side FCM delivery-attempt ledger with recipient, attempt count, status, retry time, and sanitized error code. Render worker scheduling and physical-device receipt/display remain unverified; provider acceptance is not proof of delivery to a handset.</span></li>
                  </ul>
                </div>
              </div>
  
          </details>
          <p className="admin-security-status__footnote">Authenticator setup keys and QR codes are shown only while registering a factor. A verified factor can be removed only when another verified factor remains, and removal requires fresh TOTP verification. Cancel only removes the unverified factor created by the active setup flow. Global sign-out revokes refreshable sessions; ordinary JWT-verified endpoints may continue accepting already-issued access tokens until expiry. Protected Admin RPCs and selected sensitive RLS reads additionally require the matching Auth session record to remain present.</p>
        </>
      ) : null}
    </section>
  );
}
