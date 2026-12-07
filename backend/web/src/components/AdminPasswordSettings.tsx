import { useState, type FormEvent } from "react";
import { Eye, EyeOff, KeyRound, LoaderCircle } from "lucide-react";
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
  const [currentPasswordVisible, setCurrentPasswordVisible] = useState(false);
  const [newPasswordVisible, setNewPasswordVisible] = useState(false);
  const [confirmationVisible, setConfirmationVisible] = useState(false);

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
      setCurrentPasswordVisible(false);
      setNewPasswordVisible(false);
      setConfirmationVisible(false);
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
        <div className="admin-password-settings__field">
          <label htmlFor="admin-current-password">Current password</label>
          <span className="admin-password-settings__input-wrap">
            <input id="admin-current-password" type={currentPasswordVisible ? "text" : "password"} autoComplete="current-password" autoCapitalize="off" autoCorrect="off" spellCheck={false} value={currentPassword} onChange={(event) => setCurrentPassword(event.target.value)} required disabled={busy} />
            <button className="admin-password-settings__visibility" type="button" aria-label={currentPasswordVisible ? "Hide current password" : "Show current password"} aria-pressed={currentPasswordVisible} aria-controls="admin-current-password" onClick={() => setCurrentPasswordVisible((visible) => !visible)} disabled={busy}>{currentPasswordVisible ? <EyeOff size={16} /> : <Eye size={16} />}</button>
          </span>
        </div>
        <div className="admin-password-settings__field">
          <label htmlFor="admin-new-password">New password</label>
          <span className="admin-password-settings__input-wrap">
            <input id="admin-new-password" type={newPasswordVisible ? "text" : "password"} autoComplete="new-password" autoCapitalize="off" autoCorrect="off" spellCheck={false} aria-describedby="admin-password-policy" minLength={MIN_PASSWORD_LENGTH} maxLength={MAX_PASSWORD_LENGTH} value={newPassword} onChange={(event) => setNewPassword(event.target.value)} required disabled={busy} />
            <button className="admin-password-settings__visibility" type="button" aria-label={newPasswordVisible ? "Hide new password" : "Show new password"} aria-pressed={newPasswordVisible} aria-controls="admin-new-password" onClick={() => setNewPasswordVisible((visible) => !visible)} disabled={busy}>{newPasswordVisible ? <EyeOff size={16} /> : <Eye size={16} />}</button>
          </span>
        </div>
        <div className="admin-password-settings__field">
          <label htmlFor="admin-confirm-password">Confirm new password</label>
          <span className="admin-password-settings__input-wrap">
            <input id="admin-confirm-password" type={confirmationVisible ? "text" : "password"} autoComplete="new-password" autoCapitalize="off" autoCorrect="off" spellCheck={false} aria-describedby="admin-password-policy" minLength={MIN_PASSWORD_LENGTH} maxLength={MAX_PASSWORD_LENGTH} value={confirmation} onChange={(event) => setConfirmation(event.target.value)} required disabled={busy} />
            <button className="admin-password-settings__visibility" type="button" aria-label={confirmationVisible ? "Hide confirmation password" : "Show confirmation password"} aria-pressed={confirmationVisible} aria-controls="admin-confirm-password" onClick={() => setConfirmationVisible((visible) => !visible)} disabled={busy}>{confirmationVisible ? <EyeOff size={16} /> : <Eye size={16} />}</button>
          </span>
        </div>
        <p id="admin-password-policy" className="admin-password-settings__hint">12–72 characters. Choose a password you do not use elsewhere.</p>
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
