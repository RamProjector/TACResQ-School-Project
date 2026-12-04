import { useState, type FormEvent } from "react";
import { KeyRound, LoaderCircle } from "lucide-react";
import { getSupabase } from "@/lib/supabase";
import "./AdminPasswordSettings.css";

const MIN_PASSWORD_LENGTH = 12;
const MAX_PASSWORD_LENGTH = 72;

function passwordErrorMessage(code: string | undefined) {
  if (code === "current_password_mismatch" || code === "current_password_required") {
    return "The current password is incorrect. Check it and try again.";
  }
  if (code === "weak_password") {
    return "Choose a stronger password that meets the account password policy.";
  }
  if (code === "same_password") {
    return "Choose a new password that is different from your current password.";
  }
  return "The password could not be changed. Verify your current password and try again.";
}

export default function AdminPasswordSettings() {
  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    setError(null);
    setNotice(null);

    if (newPassword.length < MIN_PASSWORD_LENGTH || newPassword.length > MAX_PASSWORD_LENGTH) {
      setError("Use a password between 12 and 72 characters.");
      return;
    }
    if (newPassword !== confirmation) {
      setError("The new passwords do not match.");
      return;
    }

    setBusy(true);
    try {
      const { error: updateError } = await getSupabase().auth.updateUser({
        password: newPassword,
        current_password: currentPassword,
      });
      if (updateError) {
        setError(passwordErrorMessage(updateError.code));
        return;
      }
      setCurrentPassword("");
      setNewPassword("");
      setConfirmation("");
      setNotice("Your password has been updated.");
    } catch {
      setError("The password could not be changed. Verify your current password and try again.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="admin-password-settings" aria-labelledby="admin-password-settings-title" aria-busy={busy}>
      <div className="admin-password-settings__heading">
        <div>
          <h3 id="admin-password-settings-title"><KeyRound size={17} /> Change password</h3>
          <p>Confirm your current password before choosing a new one.</p>
        </div>
      </div>
      <form className="admin-password-settings__form" onSubmit={handleSubmit}>
        <label className="admin-password-settings__field">
          <span>Current password</span>
          <input type="password" autoComplete="current-password" value={currentPassword} onChange={(event) => setCurrentPassword(event.target.value)} required disabled={busy} />
        </label>
        <label className="admin-password-settings__field">
          <span>New password</span>
          <input type="password" autoComplete="new-password" minLength={MIN_PASSWORD_LENGTH} maxLength={MAX_PASSWORD_LENGTH} value={newPassword} onChange={(event) => setNewPassword(event.target.value)} required disabled={busy} />
        </label>
        <label className="admin-password-settings__field">
          <span>Confirm new password</span>
          <input type="password" autoComplete="new-password" minLength={MIN_PASSWORD_LENGTH} maxLength={MAX_PASSWORD_LENGTH} value={confirmation} onChange={(event) => setConfirmation(event.target.value)} required disabled={busy} />
        </label>
        <p className="admin-password-settings__hint">12–72 characters. Choose a password you do not use elsewhere.</p>
        {error && <p className="admin-password-settings__message admin-password-settings__message--error" role="alert">{error}</p>}
        {notice && <p className="admin-password-settings__message admin-password-settings__message--success" role="status">{notice}</p>}
        <div className="admin-password-settings__actions">
          <button className="admin-settings-save" type="submit" disabled={busy || !currentPassword || !newPassword || !confirmation}>
            {busy ? <><LoaderCircle size={15} className="admin-spin" /> Updating…</> : "Update password"}
          </button>
        </div>
      </form>
    </section>
  );
}
