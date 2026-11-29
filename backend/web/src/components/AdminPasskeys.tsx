import { useCallback, useEffect, useState } from "react";
import { AlertCircle, Fingerprint, LoaderCircle, Plus, RefreshCw, ShieldCheck, Trash2 } from "lucide-react";
import { getSupabase } from "@/lib/supabase";
import "./AdminPasskeys.css";

type PasskeyRecord = {
  id: string;
  friendly_name?: string | null;
  created_at: string;
  last_used_at?: string | null;
};

type PasskeyAuth = {
  registerPasskey: () => Promise<{ data: PasskeyRecord | null; error: Error | null }>;
  passkey?: {
    list: () => Promise<{ data: PasskeyRecord[] | null; error: Error | null }>;
    update: (input: { passkeyId: string; friendlyName: string }) => Promise<{ error: Error | null }>;
    delete: (input: { passkeyId: string }) => Promise<{ error: Error | null }>;
  };
};

function safePasskeyError(error: unknown) {
  const code = typeof error === "object" && error !== null && "code" in error
    ? String((error as { code?: unknown }).code ?? "")
    : "";
  if (code === "passkey_disabled") return "Passkeys are not enabled in the connected Supabase Auth project. An owner must configure the relying-party settings before enrollment.";
  if (code === "too_many_passkeys") return "This account has reached the passkey limit. Remove an unused passkey before adding another.";
  if (code === "webauthn_credential_exists") return "This passkey is already registered to this account.";
  if (code === "webauthn_challenge_expired") return "The passkey request expired. Try again.";
  if (code === "webauthn_verification_failed") return "The authenticator response could not be verified. No passkey was added.";
  return "The passkey operation could not be completed. Refresh the list and try again.";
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

export default function AdminPasskeys() {
  const [items, setItems] = useState<PasskeyRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [available, setAvailable] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [names, setNames] = useState<Record<string, string>>({});

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const auth = getSupabase().auth as unknown as PasskeyAuth;
      if (!auth.passkey?.list) {
        setAvailable(false);
        setItems([]);
        return;
      }
      const { data, error: listError } = await auth.passkey.list();
      if (listError) throw listError;
      if (!Array.isArray(data)) throw new Error("Invalid passkey list response");
      setAvailable(true);
      setItems(data);
      setNames(Object.fromEntries(data.map((item) => [item.id, item.friendly_name ?? ""])));
    } catch {
      setError("Passkey credentials could not be loaded. Refresh to retry.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function register() {
    if (busy) return;
    if (!window.isSecureContext || !("PublicKeyCredential" in window) || !navigator.credentials) {
      setError("This browser cannot use passkeys here. Use a supported browser on HTTPS, or continue with your existing authenticator.");
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth as unknown as PasskeyAuth;
      const { data, error: registerError } = await auth.registerPasskey();
      if (registerError) throw registerError;
      if (!data?.id) throw new Error("Passkey registration was not confirmed");
      setNotice("Passkey registered. Your existing Google Authenticator requirement remains in place for Admin access.");
      await load();
    } catch (cause) {
      setError(safePasskeyError(cause));
    } finally {
      setBusy(false);
    }
  }

  async function rename(passkeyId: string) {
    if (busy) return;
    const friendlyName = (names[passkeyId] ?? "").trim();
    if (!friendlyName || friendlyName.length > 120) {
      setError("Enter a passkey name between 1 and 120 characters.");
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth as unknown as PasskeyAuth;
      if (!auth.passkey?.update) throw new Error("Passkey management is unavailable");
      const { error: updateError } = await auth.passkey.update({ passkeyId, friendlyName });
      if (updateError) throw updateError;
      setNotice("Passkey name updated.");
      await load();
    } catch (cause) {
      setError(safePasskeyError(cause));
    } finally {
      setBusy(false);
    }
  }

  async function remove(passkey: PasskeyRecord) {
    if (busy) return;
    if (!window.confirm("Remove this passkey from your TACResQ account? This does not remove your Google Authenticator factor.")) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const auth = getSupabase().auth as unknown as PasskeyAuth;
      if (!auth.passkey?.delete) throw new Error("Passkey management is unavailable");
      const { error: deleteError } = await auth.passkey.delete({ passkeyId: passkey.id });
      if (deleteError) throw deleteError;
      setNotice("Passkey removed from this account.");
      await load();
    } catch (cause) {
      setError(safePasskeyError(cause));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="admin-panel admin-passkeys" aria-labelledby="admin-passkeys-title" aria-busy={loading || busy}>
      <div className="admin-panel__heading">
        <div><p className="admin-eyebrow">PHISHING-RESISTANT CREDENTIALS</p><h2 id="admin-passkeys-title"><Fingerprint size={19} /> Browser passkeys</h2></div>
        <button className="admin-refresh" type="button" onClick={() => { void load(); }} disabled={loading || busy}><RefreshCw size={14} /> Refresh</button>
      </div>
      <p className="admin-passkeys__intro">Manage passkeys registered with Supabase Auth for this administrator account. Passkeys can support passwordless sign-in, but this experimental Supabase feature is not treated as an Admin second factor in this release.</p>
      <div className="admin-passkeys__assurance"><ShieldCheck size={17} /><span>Google Authenticator TOTP and server-verified AAL2 remain mandatory for privileged Admin access. Adding or removing a passkey does not change that requirement.</span></div>
      {error && <p className="admin-passkeys__message admin-passkeys__message--error" role="alert"><AlertCircle size={16} />{error}</p>}
      {notice && <p className="admin-passkeys__message admin-passkeys__message--success" role="status">{notice}</p>}
      {!available ? (
        <p className="admin-passkeys__empty">Passkey management is not available in this client build.</p>
      ) : loading ? (
        <p className="admin-passkeys__empty" role="status"><LoaderCircle size={16} className="admin-spin" /> Loading registered passkeys…</p>
      ) : items.length === 0 ? (
        <p className="admin-passkeys__empty">No passkeys are registered to this account.</p>
      ) : (
        <div className="admin-passkeys__list">
          {items.map((item) => (
            <article className="admin-passkeys__item" key={item.id}>
              <div className="admin-passkeys__item-icon"><Fingerprint size={18} /></div>
              <div className="admin-passkeys__item-content">
                <strong>{item.friendly_name || "Passkey"}</strong>
                <small>Added {formatDate(item.created_at)} · Last used {formatDate(item.last_used_at)}</small>
                <label className="admin-passkeys__rename"><span className="sr-only">Passkey name</span><input aria-label={`Name for passkey ${item.id}`} maxLength={120} value={names[item.id] ?? ""} onChange={(event) => setNames((current) => ({ ...current, [item.id]: event.target.value }))} /><button type="button" className="admin-filter-reset" onClick={() => { void rename(item.id); }} disabled={busy || (names[item.id] ?? "").trim() === (item.friendly_name ?? "")}>Save name</button></label>
              </div>
              <button className="admin-filter-reset admin-passkeys__remove" type="button" onClick={() => { void remove(item); }} disabled={busy} aria-label={`Remove passkey ${item.friendly_name || item.id}`}><Trash2 size={15} /> Remove</button>
            </article>
          ))}
        </div>
      )}
      <div className="admin-passkeys__actions">
        <button className="admin-settings-save" type="button" onClick={() => { void register(); }} disabled={busy || loading || !available}><Plus size={15} /> {busy ? "Working…" : "Add a passkey"}</button>
      </div>
      <p className="admin-panel__footnote">Passkeys are stored and verified by Supabase Auth, not in TACResQ device-registry tables. Enrollment also requires the Supabase project owner to enable Passkeys and configure a stable relying-party ID and HTTPS origins. Do not change the relying-party ID after enrollment; doing so invalidates existing credentials.</p>
    </section>
  );
}
