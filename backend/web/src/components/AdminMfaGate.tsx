import { useEffect, useRef, useState } from "react";
import type { FormEvent, ReactNode } from "react";
import { AlertCircle, LoaderCircle, LogOut, ShieldCheck } from "lucide-react";
import { Brand } from "@/components/Brand";
import { getSupabase } from "@/lib/supabase";
import "./AdminMfaGate.css";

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

function safeMfaPreparationError(): string {
  return "The administrator security status could not be verified. Retry the check or sign out.";
}

type GateState = "checking" | "verify" | "ready" | "error";
type PreparedMfa =
  | { state: "ready" }
  | { state: "verify"; factors: Array<{ id: string; name: string }> };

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
  const usedTotp = aalResult.data.currentAuthenticationMethods?.some((method) =>
    typeof method === "string" ? method === "totp" :
      typeof method === "object" && method !== null && method.method === "totp") ?? false;

  // AAL2 claims alone are not enough to bypass inventory validation: the
  // current session must have used TOTP and a verified TOTP factor must still
  // exist in the complete, validated provider inventory.
  if (aalResult.data.currentLevel === "aal2" && usedTotp && verified.length > 0) {
    return { state: "ready" };
  }

  if (verified.length > 0) return { state: "verify", factors: verified };

  // TOTP is an account setting. Do not silently enroll or delete factors during
  // sign-in: administrators with TOTP disabled must reach Settings to enable it.
  // Privileged RPCs continue to enforce AAL2 server-side.
  return { state: "ready" };
}

export default function AdminMfaGate({ children, onSignOut }: {
  children: ReactNode;
  onSignOut: () => void;
}) {
  const [state, setState] = useState<GateState>("checking");
  const [factorId, setFactorId] = useState("");
  const [availableFactors, setAvailableFactors] = useState<Array<{ id: string; name: string }>>([]);
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const codeInputRef = useRef<HTMLInputElement>(null);
  // Cache the preparation promise so React StrictMode effect replay cannot
  // duplicate Auth requests or race a fresh factor inventory.
  const preparation = useRef<Promise<PreparedMfa> | null>(null);

  useEffect(() => {
    let active = true;
    preparation.current ??= prepareAdminMfa();
    void preparation.current.then((result) => {
      if (!active) return;
      if (result.state === "ready") {
        setState("ready");
      } else {
        setAvailableFactors(result.factors);
        setFactorId(result.factors[0].id);
        setState("verify");
      }
    }).catch(() => {
      if (!active) return;
      setError(safeMfaPreparationError());
      setState("error");
    });
    return () => { active = false; };
  }, []);

  async function handleSignOut() {
    if (busy) return;
    onSignOut();
  }

  async function verifyCode(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!factorId || !/^\d{6}$/.test(code) || busy) return;
    setBusy(true);
    setError(null);
    let restoreCodeFocus = false;
    try {
      const auth = getSupabase().auth;
      const { error: verifyError } = await auth.mfa.challengeAndVerify({ factorId, code });
      if (verifyError) throw verifyError;
      const { data, error: aalError } = await auth.mfa.getAuthenticatorAssuranceLevel();
      if (aalError) throw aalError;
      const usedTotp = data.currentAuthenticationMethods?.some((method) =>
        typeof method === "string" ? method === "totp" :
          typeof method === "object" && method !== null && method.method === "totp") ?? false;
      if (data.currentLevel !== "aal2" || !usedTotp) {
        throw new Error("TOTP verification was not confirmed. Please check your authenticator code and try again.");
      }
      setCode("");
      setState("ready");
    } catch (cause) {
      // Supabase Auth errors may include provider internals. Expose only
      // known MFA outcomes and a bounded fallback to the login surface.
      setCode("");
      setError(safeMfaVerificationError(cause));
      restoreCodeFocus = true;
    } finally {
      setBusy(false);
      if (restoreCodeFocus) {
        window.requestAnimationFrame(() => codeInputRef.current?.focus());
      }
    }
  }

  if (state === "ready") return <>{children}</>;

  return (
    <main className="gate-screen">
      <header className="gate-header"><Brand /><button className="button button--quiet" type="button" onClick={() => { void handleSignOut(); }} disabled={busy}><LogOut size={16} /> Sign out</button></header>
      <section className="gate-card">
        <div className="gate-icon"><ShieldCheck size={24} /></div>
        <p className="eyebrow">TACRESQ · ADMINISTRATOR MFA</p>
        <h1>{state === "verify" ? "Verify your identity" : state === "error" ? "Security status unavailable" : "Checking your security…"}</h1>
        <p className="muted">
          {state === "verify"
            ? "Enter the current six-digit code from Google Authenticator to continue to the administrator portal."
            : state === "error"
              ? "The administrator security status could not be verified. Retry the check or sign out; no security check is being skipped."
              : "Checking your administrator authentication level…"}
        </p>
        {state === "checking" && <LoaderCircle size={22} className="spin" />}
        {state === "verify" && (
          <form className="login-form mfa-verification-form" onSubmit={verifyCode} aria-busy={busy}>
            {availableFactors.length > 1 && (
              <>
                <label htmlFor="mfa-factor">Authenticator device</label>
                <select id="mfa-factor" value={factorId} disabled={busy} onChange={(event) => { setFactorId(event.target.value); setCode(""); setError(null); }}>
                  {availableFactors.map((factor) => <option key={factor.id} value={factor.id}>{factor.name}</option>)}
                </select>
              </>
            )}
            <label htmlFor="mfa-code">Six-digit authenticator code</label>
            <input ref={codeInputRef} className="mfa-code-input" id="mfa-code" type="text" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} placeholder="000000" aria-describedby="mfa-code-help" value={code} onChange={(event) => setCode(event.target.value.replace(/\D/g, "").slice(0, 6))} required readOnly={busy} />
            <p className="mfa-code-help" id="mfa-code-help">Enter the current six-digit code. The code is used only for this verification attempt.</p>
            {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />{error}</div>}
            <button className="button button--primary button--wide" type="submit" disabled={busy || code.length !== 6}>
              {busy ? <><LoaderCircle size={17} className="spin" /> Verifying…</> : "Verify and continue"}
            </button>
          </form>
        )}
        {state === "error" && (
          <>
            {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />{error}</div>}
            <button className="button button--primary button--wide" type="button" onClick={() => window.location.reload()}>Retry security check</button>
          </>
        )}
      </section>
    </main>
  );
}
