import { useEffect, useRef, useState } from "react";
import type { FormEvent, ReactNode } from "react";
import { AlertCircle, Eye, EyeOff, LoaderCircle, LogOut, ShieldCheck } from "lucide-react";
import { Brand } from "@/components/Brand";
import { getSupabase } from "@/lib/supabase";

function safeMfaVerificationError(error: unknown): string {
  const code = typeof error === "object" && error !== null && "code" in error
    ? String((error as { code?: unknown }).code ?? "")
    : "";
  if (["mfa_verification_failed", "invalid_otp", "mfa_verification_rejected"].includes(code)) {
    return "The authenticator code could not be verified. Check the current six-digit code and try again.";
  }
  if (code === "insufficient_aal") {
    return "Verify your authenticator again before continuing.";
  }
  if (error instanceof Error
      && error.message === "TOTP verification was not confirmed. Please check your authenticator code and try again.") {
    return error.message;
  }
  return "The code could not be verified. Check Google Authenticator and try again.";
}

function safeMfaPreparationError(error: unknown): string {
  const code = typeof error === "object" && error !== null && "code" in error
    ? String((error as { code?: unknown }).code ?? "")
    : "";
  if (code === "too_many_enrolled_mfa_factors" ||
      (error instanceof Error && error.message === "The account has reached the MFA factor limit.")) {
    return "This account has reached the authenticator limit. Contact the project owner to review enrolled factors.";
  }
  if (code === "mfa_factor_name_conflict") {
    return "An authenticator with this name already exists. Contact the project owner for assistance.";
  }
  if (code === "mfa_enroll_not_enabled" || code === "mfa_totp_enroll_not_enabled") {
    return "Authenticator enrollment is not enabled in the connected Supabase Auth project. Contact the project owner.";
  }
  return "The administrator authenticator could not be prepared. Check your connection or contact the project owner; no security check was skipped.";
}
import "./AdminMfaGate.css";

type GateState = "checking" | "enroll" | "verify" | "ready" | "error";
type PreparedMfa =
  | { state: "ready" }
  | { state: "verify"; factors: Array<{ id: string; name: string }> }
  | { state: "enroll"; factorId: string; qrCode: string; secret: string };

function parseTotpEnrollment(value: unknown): { factorId: string; qrCode: string; secret: string } {
  if (typeof value !== "object" || value === null || !("id" in value) ||
    typeof value.id !== "string" ||
    !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value.id) ||
    !("totp" in value) || typeof value.totp !== "object" || value.totp === null ||
    !("qr_code" in value.totp) || typeof value.totp.qr_code !== "string" ||
    !/^data:image\/(?:svg\+xml|png);/i.test(value.totp.qr_code) || value.totp.qr_code.length > 16384 ||
    !("secret" in value.totp) || typeof value.totp.secret !== "string" ||
    value.totp.secret.length < 8 || value.totp.secret.length > 512) {
    throw new Error("The authenticator enrollment response was invalid. No factor can be verified from this response.");
  }
  return { factorId: value.id, qrCode: value.totp.qr_code, secret: value.totp.secret };
}

function parseVerifiedTotpFactors(value: unknown): Array<{ id: string; name: string }> {
  if (!Array.isArray(value)) throw new Error("The authenticator inventory response was invalid.");
  const seenIds = new Set<string>();
  const verified: Array<{ id: string; name: string }> = [];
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
    if (candidate.status === "verified") {
      verified.push({ id: candidate.id, name: typeof candidate.friendly_name === "string" && candidate.friendly_name ? candidate.friendly_name : "Authenticator app" });
    }
  }
  return verified;
}

async function prepareAdminMfa(): Promise<PreparedMfa> {
  const auth = getSupabase().auth;
  const [aalResult, factorsResult] = await Promise.all([
    auth.mfa.getAuthenticatorAssuranceLevel(),
    auth.mfa.listFactors(),
  ]);
  if (aalResult.error) throw aalResult.error;
  if (factorsResult.error) throw factorsResult.error;

  const verified = parseVerifiedTotpFactors(factorsResult.data?.all);
  const usedTotp = aalResult.data.currentAuthenticationMethods?.some((method) => typeof method === "string" ? method === "totp" : typeof method === "object" && method !== null && method.method === "totp") ?? false;
  // AAL2 claims alone are not enough to bypass inventory validation: the
  // current session must have used TOTP and a verified TOTP factor must still
  // exist in the complete, validated provider inventory.
  if (aalResult.data.currentLevel === "aal2" && usedTotp && verified.length > 0) return { state: "ready" };

  if (verified.length > 0) return {
    state: "verify",
    factors: verified,
  };

  // Never delete pending factors during sign-in. A pending enrollment may belong
  // to another active browser/device; only the factor's explicit owner action
  // should cancel it. Start this session's own enrollment instead, unless the
  // complete account-wide provider factor cap has already been reached.
  const allFactors = factorsResult.data?.all;
  if (!Array.isArray(allFactors)) throw new Error("The authenticator inventory response was invalid.");
  if (allFactors.length >= 10) throw new Error("The account has reached the MFA factor limit.");
  const { data, error } = await auth.mfa.enroll({
    factorType: "totp",
    friendlyName: "TACResQ Administrator",
  });
  if (error) throw error;
  const enrollment = parseTotpEnrollment(data);
  return { state: "enroll", ...enrollment };
}

export default function AdminMfaGate({ children, onSignOut }: {
  children: ReactNode;
  onSignOut: () => void;
}) {
  const [state, setState] = useState<GateState>("checking");
  const [factorId, setFactorId] = useState("");
  const [availableFactors, setAvailableFactors] = useState<Array<{ id: string; name: string }>>([]);
  const [qrCode, setQrCode] = useState("");
  const [secret, setSecret] = useState("");
  const [showSecret, setShowSecret] = useState(false);
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Cache the preparation promise so React StrictMode's effect replay cannot
  // accidentally enroll duplicate factors or invalidate a fresh QR code.
  const preparation = useRef<Promise<PreparedMfa> | null>(null);

  useEffect(() => {
    let active = true;
    preparation.current ??= prepareAdminMfa();
    void preparation.current.then((result) => {
      if (!active) return;
      if (result.state === "ready") {
        setState("ready");
      } else if (result.state === "verify") {
        setAvailableFactors(result.factors);
        setFactorId(result.factors[0].id);
        setState("verify");
      } else {
        setFactorId(result.factorId);
        setQrCode(result.qrCode);
        setSecret(result.secret);
        setShowSecret(false);
        setState("enroll");
      }
    }).catch((cause: unknown) => {
      if (!active) return;
      setError(safeMfaPreparationError(cause));
      setState("error");
    });
    return () => { active = false; };
  }, []);

  async function handleSignOut() {
    if (busy) return;

    if (state === "enroll" && factorId) {
      await cancelEnrollment();
      return;
    }

    if (state === "checking" && preparation.current) {
      setBusy(true);
      setError(null);
      try {
        const prepared = await preparation.current;
        if (prepared.state === "enroll") {
          // Cleanup is best-effort. Sign-out must remain possible even when Auth is unavailable.
          try {
            const { error: unenrollError } = await getSupabase().auth.mfa.unenroll({
              factorId: prepared.factorId,
            });
            if (unenrollError) throw unenrollError;
          } catch {
            // A later authenticated visit can clean up a pending factor.
          }
        }
      } catch {
        // Sign-out must remain possible when MFA preparation fails.
      } finally {
        onSignOut();
      }
      return;
    }

    onSignOut();
  }

  async function cancelEnrollment() {
    if (state !== "enroll" || !factorId || busy) return;
    setBusy(true);
    setError(null);
    try {
      // This ID is the pending factor created by this gate instance only.
      // Never enumerate and remove other pending factors from another device.
      const { error: unenrollError } = await getSupabase().auth.mfa.unenroll({ factorId });
      if (unenrollError) throw unenrollError;
    } catch {
      // Cancellation includes signing out. Do not keep the administrator
      // authenticated merely because Supabase could not remove this factor.
    } finally {
      setSecret("");
      setQrCode("");
      setShowSecret(false);
      setCode("");
      onSignOut();
    }
  }

  async function verifyCode(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!factorId || !/^\d{6}$/.test(code) || busy) return;
    setBusy(true);
    setError(null);
    try {
      const auth = getSupabase().auth;
      const { error: verifyError } = await auth.mfa.challengeAndVerify({ factorId, code });
      if (verifyError) throw verifyError;
      const { data, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      const usedTotp = data.currentAuthenticationMethods?.some((method) => typeof method === "string" ? method === "totp" : typeof method === "object" && method !== null && method.method === "totp") ?? false;
      if (data.currentLevel !== "aal2" || !usedTotp) {
        throw new Error("TOTP verification was not confirmed. Please check your authenticator code and try again.");
      }
      setCode("");
      setSecret("");
      setQrCode("");
      setShowSecret(false);
      setState("ready");
    } catch (cause) {
      // Supabase Auth error messages may include provider internals. Expose
      // only known MFA outcomes and a bounded fallback to the login surface.
      setError(safeMfaVerificationError(cause));
    } finally {
      setBusy(false);
    }
  }

  if (state === "ready") return <>{children}</>;

  return (
    <main className="gate-screen">
      <header className="gate-header"><Brand /><button className="button button--quiet" type="button" onClick={() => { void handleSignOut(); }} disabled={busy}><LogOut size={16} /> Sign out</button></header>
      <section className="gate-card">
        <div className="gate-icon"><ShieldCheck size={24} /></div>
        <p className="eyebrow">TACRESQ · ADMINISTRATOR MFA</p>
        <h1>{state === "enroll" ? "Set up Google Authenticator" : state === "verify" ? "Verify your identity" : state === "error" ? "MFA setup unavailable" : "Checking your security…"}</h1>
        <p className="muted">
          {state === "enroll"
            ? "Scan this QR code with Google Authenticator, then enter the six-digit code it generates. Administrator access stays locked until setup is verified."
            : state === "verify"
              ? "Enter the current six-digit code from Google Authenticator to continue to the administrator portal."
              : state === "error"
                ? "The administrator portal requires a verified TOTP factor. Retry the check or sign out; no security check is being skipped."
                : "Checking your administrator authentication level…"}
        </p>
        {state === "checking" && <LoaderCircle size={22} className="spin" />}
        {state === "enroll" && (
          <div className="mfa-enrollment">
            {qrCode && <img className="mfa-qr" src={qrCode} alt="Scan this QR code with Google Authenticator" />}
            <label htmlFor="mfa-secret">Manual setup key</label>
            <div className="mfa-secret-field">
              <input id="mfa-secret" type={showSecret ? "text" : "password"} readOnly value={secret} autoComplete="off" spellCheck={false} aria-describedby="mfa-secret-help" />
              <button className="button button--quiet" type="button" onClick={() => setShowSecret((visible) => !visible)} aria-label={showSecret ? "Hide manual setup key" : "Show manual setup key"} aria-pressed={showSecret}>
                {showSecret ? <EyeOff size={15} /> : <Eye size={15} />}{showSecret ? "Hide key" : "Show key"}
              </button>
            </div>
            <p className="mfa-help" id="mfa-secret-help">The setup key is hidden until you choose to reveal it. Keep it private; anyone who has it can generate your administrator codes.</p>
          </div>
        )}
        {(state === "enroll" || state === "verify") && (
          <form className="login-form" onSubmit={verifyCode}>
            {state === "verify" && availableFactors.length > 1 && (
              <>
                <label htmlFor="mfa-factor">Authenticator device</label>
                <select id="mfa-factor" value={factorId} onChange={(event) => setFactorId(event.target.value)}>
                  {availableFactors.map((factor) => <option key={factor.id} value={factor.id}>{factor.name}</option>)}
                </select>
              </>
            )}
            <label htmlFor="mfa-code">Six-digit authenticator code</label>
            <input id="mfa-code" type="text" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} placeholder="000000" value={code} onChange={(event) => setCode(event.target.value.replace(/\D/g, "").slice(0, 6))} required />
            {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />{error}</div>}
            <button className="button button--primary button--wide" type="submit" disabled={busy || code.length !== 6}>
              {busy ? <><LoaderCircle size={17} className="spin" /> Verifying…</> : "Verify and continue"}
            </button>
            {state === "enroll" && (
              <button className="button button--quiet button--wide" type="button" onClick={() => { void cancelEnrollment(); }} disabled={busy}>
                {busy ? "Cancelling setup…" : "Cancel setup and sign out"}
              </button>
            )}
          </form>
        )}
        {state === "error" && (
          <>
            {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />{error}</div>}
            <button className="button button--primary button--wide" type="button" onClick={() => window.location.reload()}>Retry security check</button>
          </>
        )}
        <div className="gate-footnote">Supabase Auth generates and verifies the TOTP factor. TACResQ does not send OTP codes by SMS or email. The setup key is shown only during enrollment and is not written to TACResQ application tables.</div>
      </section>
    </main>
  );
}
