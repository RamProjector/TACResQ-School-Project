import { useCallback, useEffect, useRef, useState } from "react";
import { AlertCircle, Fingerprint, LoaderCircle, Plus, RefreshCw, ShieldCheck, Trash2 } from "lucide-react";
import { getSupabase } from "@/lib/supabase";
import "./AdminPasskeys.css";

type WebAuthnFactor = {
  id: string;
  factor_type: "webauthn";
  friendly_name?: string;
  status: "verified" | "unverified";
  created_at: string;
  updated_at: string;
  last_challenged_at?: string;
};

function safeWebAuthnError(error: unknown) {
  const code = typeof error === "object" && error !== null && "code" in error
    ? String((error as { code?: unknown }).code ?? "")
    : "";
  if (code === "mfa_web_authn_enroll_not_enabled" || code === "mfa_webauthn_enroll_not_enabled") return "WebAuthn MFA enrollment is disabled in the connected Supabase Auth project. The project owner must enable it before a passkey can be registered.";
  if (code === "mfa_web_authn_verify_not_enabled" || code === "mfa_webauthn_verify_not_enabled") return "WebAuthn MFA verification is disabled in the connected Supabase Auth project. The project owner must enable verification before passkeys can be used.";
  if (code === "mfa_factor_name_conflict") return "A factor with this name already exists. Choose a different name.";
  if (code === "too_many_enrolled_mfa_factors") return "This account has reached the MFA factor limit. Remove an unused factor before adding another.";
  if (code === "mfa_challenge_expired" || code === "webauthn_challenge_expired" || code === "webauthn_challenge_not_found") return "The WebAuthn challenge expired or is no longer available. Start the verification again.";
  if (code === "mfa_verification_failed" || code === "mfa_verification_rejected" || code === "webauthn_verification_failed") return "The authenticator response could not be verified. No security change was made.";
  if (code === "webauthn_credential_not_found") return "The authenticator credential is no longer available. Use Google Authenticator to remove the stale factor and register a replacement.";
  if (code === "webauthn_credential_exists") return "This authenticator is already registered to your account. Use the existing factor instead of registering it again.";
  if (code === "insufficient_aal") return "Complete your Google Authenticator verification again before managing security factors.";
  return "The WebAuthn operation could not be completed. Refresh the factor list and try again.";
}

function formatDate(value: string | null | undefined) {
  if (!value) return "Not recorded";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Not recorded";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila",
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

function parseWebAuthnFactors(value: unknown): WebAuthnFactor[] {
  if (!Array.isArray(value)) throw new Error("The authenticator inventory response was invalid.");
  const seenIds = new Set<string>();
  const factors: WebAuthnFactor[] = [];
  for (const candidate of value) {
    // Supabase returns every enrolled MFA factor in `all`, not only
    // WebAuthn. Still validate the collection envelope before filtering so a
    // malformed row cannot silently disappear from the security inventory.
    if (typeof candidate !== "object" || candidate === null || !("factor_type" in candidate) ||
      typeof candidate.factor_type !== "string" || candidate.factor_type.length === 0 ||
      !("id" in candidate) || typeof candidate.id !== "string" ||
      !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(candidate.id) ||
      !("status" in candidate) || (candidate.status !== "verified" && candidate.status !== "unverified") ||
      ("friendly_name" in candidate && candidate.friendly_name !== null && typeof candidate.friendly_name !== "string")) {
      throw new Error("The authenticator inventory contains an invalid factor record.");
    }
    const normalizedId = candidate.id.toLowerCase();
    if (seenIds.has(normalizedId)) throw new Error("The authenticator inventory contains duplicate factor identifiers.");
    seenIds.add(normalizedId);
    if (candidate.factor_type !== "webauthn") continue;
    if (!("created_at" in candidate) || typeof candidate.created_at !== "string" || !Number.isFinite(Date.parse(candidate.created_at))) {
      throw new Error("The authenticator inventory contains an invalid passkey creation time.");
    }
    if (!("updated_at" in candidate) || typeof candidate.updated_at !== "string" || !Number.isFinite(Date.parse(candidate.updated_at))) {
      throw new Error("The authenticator inventory contains an invalid passkey update time.");
    }
    if ("last_challenged_at" in candidate && candidate.last_challenged_at !== null &&
      (typeof candidate.last_challenged_at !== "string" || !Number.isFinite(Date.parse(candidate.last_challenged_at)))) {
      throw new Error("The authenticator inventory contains an invalid passkey verification time.");
    }
    factors.push({
      id: candidate.id,
      factor_type: "webauthn",
      friendly_name: typeof candidate.friendly_name === "string" ? candidate.friendly_name : undefined,
      status: candidate.status,
      created_at: candidate.created_at,
      updated_at: candidate.updated_at,
      last_challenged_at: typeof candidate.last_challenged_at === "string" ? candidate.last_challenged_at : undefined,
    });
  }
  return factors;
}

function parseVerifiedTotpFactorId(value: unknown, expectedId?: string): string {
  if (!Array.isArray(value)) throw new Error("The authenticator inventory response was invalid.");
  const seenIds = new Set<string>();
  const verifiedTotpIds: string[] = [];
  for (const candidate of value) {
    if (typeof candidate !== "object" || candidate === null ||
      !("factor_type" in candidate) || typeof candidate.factor_type !== "string" || candidate.factor_type.length === 0 ||
      !("id" in candidate) || typeof candidate.id !== "string" ||
      !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(candidate.id) ||
      !("status" in candidate) || (candidate.status !== "verified" && candidate.status !== "unverified")) {
      throw new Error("The authenticator inventory contains an invalid factor record.");
    }
    const normalizedId = candidate.id.toLowerCase();
    if (seenIds.has(normalizedId)) throw new Error("The authenticator inventory contains duplicate factor identifiers.");
    seenIds.add(normalizedId);
    if (candidate.factor_type === "totp" && candidate.status === "verified") verifiedTotpIds.push(candidate.id);
  }
  if (expectedId) {
    const match = verifiedTotpIds.find((id) => id.toLowerCase() === expectedId.toLowerCase());
    if (!match) throw new Error("The required verified Google Authenticator factor is no longer present.");
    return match;
  }
  if (verifiedTotpIds.length === 0) throw new Error("A verified Google Authenticator TOTP factor must remain enrolled for Admin access.");
  return verifiedTotpIds[0];
}

function webAuthnAvailable() {
  return window.isSecureContext && "PublicKeyCredential" in window && Boolean(navigator.credentials);
}

function relyingParty() {
  const configuredRpId = (import.meta.env as unknown as Record<string, string | undefined>).VITE_TACRESQ_WEBAUTHN_RP_ID?.trim();
  return { rpId: configuredRpId || window.location.hostname, rpOrigins: [window.location.origin] };
}

export default function AdminPasskeys() {
  const [items, setItems] = useState<WebAuthnFactor[]>([]);
  const [name, setName] = useState("");
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [pendingRemovalId, setPendingRemovalId] = useState<string | null>(null);
  const [totpCode, setTotpCode] = useState("");
  const [registering, setRegistering] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const loadRequestRef = useRef(0);
  // React state updates are asynchronous; serialize WebAuthn ceremonies and
  // factor mutations before a second click can enter the same operation.
  const actionInFlightRef = useRef(false);
  const totpCodeInputRef = useRef<HTMLInputElement>(null);

  const load = useCallback(async () => {
    const requestId = ++loadRequestRef.current;
    setLoading(true);
    setError(null);
    // A refresh invalidates the previous factor snapshot immediately. Do not
    // leave stale credentials actionable if the provider read later fails.
    setItems([]);
    setPendingRemovalId(null);
    setTotpCode("");
    try {
      const { data, error: listError } = await getSupabase().auth.mfa.listFactors();
      if (listError) throw listError;
      if (requestId !== loadRequestRef.current) return;
      setItems(parseWebAuthnFactors(data?.all));
    } catch {
      if (requestId !== loadRequestRef.current) return;
      setItems([]);
      setPendingRemovalId(null);
      setTotpCode("");
      setError("MFA factors could not be loaded. Refresh to retry.");
    } finally {
      if (requestId === loadRequestRef.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    return () => {
      // Supabase Auth factor reads are not abortable. Invalidate pending
      // responses on unmount so an old factor snapshot cannot update this view.
      loadRequestRef.current += 1;
    };
  }, [load]);

  async function ensureTotpAal2() {
    const auth = getSupabase().auth;
    const [{ data: factors, error: factorsError }, { data: assurance, error: assuranceError }] = await Promise.all([
      auth.mfa.listFactors(),
      auth.mfa.getAuthenticatorAssuranceLevel(),
    ]);
    if (factorsError) throw factorsError;
    if (assuranceError) throw assuranceError;
    const currentMethods = assurance?.currentAuthenticationMethods ?? [];
    const usedTotp = currentMethods.some((method) =>
      typeof method === "string" ? method === "totp" :
        typeof method === "object" && method !== null && "method" in method && method.method === "totp"
    );
    if (assurance?.currentLevel !== "aal2" || !usedTotp) {
      throw new Error("Complete Google Authenticator verification before managing WebAuthn factors.");
    }
    parseWebAuthnFactors(factors?.all);
    return parseVerifiedTotpFactorId(factors?.all);
  }

  async function register() {
    if (registering || busyId || actionInFlightRef.current) return;
    if (!webAuthnAvailable()) {
      setError("WebAuthn requires a supported browser on HTTPS. Use a platform authenticator or security key.");
      return;
    }
    const friendlyName = name.trim();
    if (!friendlyName || friendlyName.length > 120) {
      setError("Enter a passkey name between 1 and 120 characters.");
      return;
    }
    actionInFlightRef.current = true;
    setRegistering(true);
    setError(null);
    setNotice(null);
    try {
      await ensureTotpAal2();
      const { data, error: registerError } = await getSupabase().auth.mfa.webauthn.register({
        friendlyName,
        webauthn: relyingParty(),
      });
      if (registerError) throw registerError;
      if (typeof data?.access_token !== "string" || data.access_token.length === 0) {
        throw new Error("WebAuthn enrollment was not confirmed");
      }
      setName("");
      setNotice("WebAuthn MFA factor registered and verified. This is an additional step-up factor, not a replacement for Google Authenticator TOTP; currently enabled protected Admin operations require a fresh WebAuthn proof as well.");
      await load();
    } catch (cause) {
      setError(cause instanceof Error && cause.message.startsWith("Complete Google")
        ? cause.message
        : cause instanceof Error && cause.message.startsWith("A verified Google")
          ? cause.message
          : safeWebAuthnError(cause));
    } finally {
      actionInFlightRef.current = false;
      setRegistering(false);
    }
  }

  async function verifyForStepUp(factor: WebAuthnFactor) {
    if (registering || busyId || actionInFlightRef.current) return;
    if (!webAuthnAvailable()) {
      setError("WebAuthn requires a supported browser on HTTPS.");
      return;
    }
    actionInFlightRef.current = true;
    setBusyId(factor.id);
    setError(null);
    setNotice(null);
    try {
      await ensureTotpAal2();
      const { data, error: verifyError } = await getSupabase().auth.mfa.webauthn.authenticate({
        factorId: factor.id,
        webauthn: relyingParty(),
      });
      if (verifyError) throw verifyError;
      if (typeof data?.access_token !== "string" || data.access_token.length === 0) {
        throw new Error("WebAuthn verification was not confirmed");
      }
      setNotice("WebAuthn verified for this session. The database accepts this proof for currently enabled protected Admin operations, including role changes and device-registration revocation, for five minutes alongside TOTP-verified AAL2.");
      await load();
    } catch (cause) {
      setError(cause instanceof Error && (cause.message.startsWith("Complete Google") || cause.message.startsWith("A verified Google"))
        ? cause.message
        : safeWebAuthnError(cause));
    } finally {
      actionInFlightRef.current = false;
      setBusyId(null);
    }
  }

  function requestRemove(factor: WebAuthnFactor) {
    if (registering || busyId || actionInFlightRef.current) return;
    if (!window.confirm("Remove this WebAuthn MFA factor? You will need a fresh Google Authenticator code. TOTP will remain enrolled.")) return;
    setPendingRemovalId(factor.id);
    setTotpCode("");
    setError(null);
    setNotice(null);
  }

  async function confirmRemove(factor: WebAuthnFactor) {
    if (registering || busyId || actionInFlightRef.current || pendingRemovalId !== factor.id) return;
    const code = totpCode.trim();
    if (!/^\d{6}$/.test(code)) {
      setError("Enter the current six-digit Google Authenticator code to remove this factor.");
      return;
    }
    actionInFlightRef.current = true;
    setBusyId(factor.id);
    setError(null);
    setNotice(null);
    let keepRemovalPrompt = true;
    try {
      const totpFactorId = await ensureTotpAal2();
      const auth = getSupabase().auth;
      const { data: beforeRemoval, error: beforeRemovalError } = await auth.mfa.listFactors();
      if (beforeRemovalError) throw beforeRemovalError;
      const beforeFactors = parseWebAuthnFactors(beforeRemoval?.all);
      const currentTarget = beforeFactors.find((candidate) => candidate.id.toLowerCase() === factor.id.toLowerCase());
      const verifiedTotpIdBefore = parseVerifiedTotpFactorId(beforeRemoval?.all, totpFactorId);
      if (!currentTarget || !verifiedTotpIdBefore) {
        keepRemovalPrompt = false;
        setPendingRemovalId(null);
        throw new Error("The passkey or required TOTP factor changed. Refresh the factor list before retrying.");
      }
      const { error: challengeError } = await auth.mfa.challengeAndVerify({
        factorId: totpFactorId,
        code,
      });
      if (challengeError) throw challengeError;
      // Re-read after fresh TOTP proof so concurrent factor changes cannot
      // remove the last required TOTP factor or act on a stale passkey record.
      const { data: afterRemovalChallenge, error: afterRemovalChallengeError } = await auth.mfa.listFactors();
      if (afterRemovalChallengeError) throw afterRemovalChallengeError;
      const afterFactors = parseWebAuthnFactors(afterRemovalChallenge?.all);
      const confirmedTarget = afterFactors.find((candidate) =>
        candidate.id.toLowerCase() === currentTarget.id.toLowerCase() && candidate.factor_type === "webauthn"
      );
      const verifiedTotpIdAfter = parseVerifiedTotpFactorId(afterRemovalChallenge?.all, totpFactorId);
      if (!confirmedTarget || !verifiedTotpIdAfter) {
        keepRemovalPrompt = false;
        setPendingRemovalId(null);
        throw new Error("The authenticator list changed during verification. Refresh the factor list before retrying.");
      }
      const { error: unenrollError } = await auth.mfa.unenroll({ factorId: confirmedTarget.id });
      if (unenrollError) throw unenrollError;
      keepRemovalPrompt = false;
      setPendingRemovalId(null);
      setTotpCode("");
      setNotice("WebAuthn factor removed after fresh Google Authenticator verification. Your TOTP factor remains enrolled.");
      await load();
    } catch (cause) {
      // Never retain a one-time code after a failed removal challenge or
      // provider response; the operator must enter a fresh code to retry.
      setTotpCode("");
      setError(cause instanceof Error && (cause.message.startsWith("Complete Google") || cause.message.startsWith("A verified Google"))
        ? cause.message
        : safeWebAuthnError(cause));
      if (keepRemovalPrompt) {
        window.requestAnimationFrame(() => totpCodeInputRef.current?.focus());
      }
    } finally {
      actionInFlightRef.current = false;
      setBusyId(null);
    }
  }

  return (
    <section className="admin-panel admin-passkeys" aria-labelledby="admin-passkeys-title" aria-busy={loading || registering || Boolean(busyId)}>
      <div className="admin-panel__heading">
        <div><p className="admin-eyebrow">ADDITIONAL MFA · WEBAUTHN</p><h2 id="admin-passkeys-title"><Fingerprint size={19} /> WebAuthn passkeys</h2></div>
        <button className="admin-refresh" type="button" onClick={() => { void load(); }} disabled={loading || registering || Boolean(busyId)}><RefreshCw size={14} /> Refresh</button>
      </div>
      <div className="admin-passkeys__assurance"><ShieldCheck size={17} /><span>Google Authenticator TOTP and AAL2 remain mandatory for Admin access. In the current portal, role changes and device-registration revocation also require a fresh WebAuthn assertion from this session within five minutes. Account suspension/reactivation is not currently available from the Admin UI.</span></div>
      <p className="admin-passkeys__message admin-passkeys__message--warning" role="note">WebAuthn is an additional step-up, not a sign-in replacement. Confirm that it is enabled in the connected Supabase Auth project and complete a real browser or hardware-key test before relying on it; until verified, protected role changes and device-registry revocation may be unavailable. Keep TOTP enrolled.</p>
      {error && <p className="admin-passkeys__message admin-passkeys__message--error" role="alert"><AlertCircle size={16} />{error}</p>}
      {notice && <p className="admin-passkeys__message admin-passkeys__message--success" role="status">{notice}</p>}
      {!webAuthnAvailable() && <p className="admin-passkeys__message admin-passkeys__message--warning">This browser or connection does not currently support WebAuthn. Use HTTPS and a supported browser to register or verify a passkey.</p>}
      {loading ? (
        <p className="admin-passkeys__empty" role="status"><LoaderCircle size={16} className="admin-spin" /> Loading registered WebAuthn factors…</p>
      ) : items.length === 0 ? (
        <p className="admin-passkeys__empty">No WebAuthn MFA factors are registered to this administrator account.</p>
      ) : (
        <div className="admin-passkeys__list">
          {items.map((item) => (
            <article className="admin-passkeys__item" key={item.id}>
              <div className="admin-passkeys__item-icon"><Fingerprint size={18} /></div>
              <div className="admin-passkeys__item-content">
                <strong>{item.friendly_name || "WebAuthn passkey"}</strong>
                <small>{item.status === "verified" ? "Verified MFA factor" : "Enrollment incomplete"} · Added {formatDate(item.created_at)} · Last challenged {formatDate(item.last_challenged_at)}</small>
              </div>
              <div className="admin-passkeys__item-actions">
                {item.status === "verified" && <button type="button" className="admin-filter-reset" onClick={() => { void verifyForStepUp(item); }} disabled={registering || Boolean(busyId)}>{busyId === item.id ? "Verifying…" : "Verify for protected actions"}</button>}
                <button className="admin-filter-reset admin-passkeys__remove" type="button" onClick={() => { requestRemove(item); }} disabled={registering || Boolean(busyId)} aria-label={`Remove WebAuthn factor ${item.friendly_name || item.id}`}><Trash2 size={15} /> Remove</button>
              </div>
              {pendingRemovalId === item.id && (
                <div className="admin-passkeys__remove-confirm">
                  <label htmlFor={`admin-webauthn-totp-${item.id}`}>Google Authenticator code</label>
                  <div className="admin-passkeys__remove-confirm-row">
                    <input ref={totpCodeInputRef} id={`admin-webauthn-totp-${item.id}`} inputMode="numeric" aria-describedby={`admin-webauthn-totp-help-${item.id}`} autoComplete="one-time-code" maxLength={6} value={totpCode} onChange={(event) => setTotpCode(event.target.value.replace(/\D/g, "").slice(0, 6))} placeholder="6-digit code" disabled={busyId === item.id} />
                    <button type="button" className="admin-settings-save" onClick={() => { void confirmRemove(item); }} disabled={busyId === item.id || totpCode.length !== 6}>{busyId === item.id ? "Verifying…" : "Confirm removal"}</button>
                    <button type="button" className="admin-filter-reset" onClick={() => { setPendingRemovalId(null); setTotpCode(""); }} disabled={busyId === item.id}>Cancel</button>
                  </div>
                  <small id={`admin-webauthn-totp-help-${item.id}`}>A fresh TOTP challenge is required so a lost passkey can be removed safely. This action never removes your Google Authenticator factor.</small>
                </div>
              )}
            </article>
          ))}
        </div>
      )}
      <div className="admin-passkeys__register">
        <label htmlFor="admin-webauthn-name">New passkey name</label>
        <div className="admin-passkeys__register-row">
          <input id="admin-webauthn-name" maxLength={120} value={name} onChange={(event) => setName(event.target.value)} placeholder="e.g. Office security key" />
          <button className="admin-settings-save" type="button" onClick={() => { void register(); }} disabled={registering || loading || Boolean(busyId) || !webAuthnAvailable()}><Plus size={15} /> {registering ? "Registering…" : "Register passkey"}</button>
        </div>
      </div>
    </section>
  );
}
