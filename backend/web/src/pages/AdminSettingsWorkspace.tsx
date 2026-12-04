import { Eye, LockKeyhole, RotateCcw, Save, Settings, SlidersHorizontal } from "lucide-react";
import AdminTotpSettings from "@/components/AdminTotpSettings";
import AdminSecurityStatus from "@/components/AdminSecurityStatus";
import AdminPasskeys from "@/components/AdminPasskeys";
import AdminPasswordSettings from "@/components/AdminPasswordSettings";
import type { AdminPageSize, AdminPreferences, AdminSettingsPage } from "./adminSettingsTypes";

type AdminSettingsWorkspaceProps = {
  settingsPage: AdminSettingsPage;
  preferences: AdminPreferences;
  preferencesDirty: boolean;
  preferencesError: string | null;
  onNavigate: (page: AdminSettingsPage) => void;
  onDensityChange: (density: AdminPreferences["density"]) => void;
  onDirectoryPageSizeChange: (pageSize: AdminPageSize) => void;
  onReducedMotionChange: (enabled: boolean) => void;
  onHighContrastChange: (enabled: boolean) => void;
  onContextualHelpChange: (enabled: boolean) => void;
  onReset: () => void;
  onSave: () => void;
};

const settingsPages = [
  { id: "general", label: "Workspace", icon: SlidersHorizontal },
  { id: "accessibility", label: "Accessibility", icon: Eye },
  { id: "security", label: "Sign-in & security", icon: LockKeyhole },
] satisfies { id: AdminSettingsPage; label: string; icon: typeof Settings }[];

const settingsTitles: Record<AdminSettingsPage, string> = {
  general: "Workspace preferences",
  accessibility: "Accessibility",
  security: "Sign-in & security",
};

/** Presentation-only settings workspace. Persistence and route guards stay in AdminConsole. */
export default function AdminSettingsWorkspace({
  settingsPage,
  preferences,
  preferencesDirty,
  preferencesError,
  onNavigate,
  onDensityChange,
  onDirectoryPageSizeChange,
  onReducedMotionChange,
  onHighContrastChange,
  onContextualHelpChange,
  onReset,
  onSave,
}: AdminSettingsWorkspaceProps) {
  const editablePage = settingsPage === "general" || settingsPage === "accessibility";

  return (
    <section className="admin-panel admin-settings-panel" aria-labelledby="admin-settings-title">
      <div className="admin-panel__heading">
        <div>
          <p className="admin-eyebrow">YOUR WORKSPACE</p>
          <h2 id="admin-settings-title"><Settings size={19} /> {settingsTitles[settingsPage]}</h2>
        </div>
        <span className="admin-count">
          {editablePage ? (preferencesDirty ? "Unsaved changes" : "Saved on this device") : "Account security"}
        </span>
      </div>

      <div className="admin-settings-overview">
        <div className="admin-settings-overview__copy">
          <span className="admin-settings-overview__mark"><Settings size={18} /></span>
          <div><strong>Workspace preferences</strong><p>Adjust the interface and accessibility settings.</p></div>
        </div>
        <div className="admin-settings-overview__meta"><span>WORKSPACE</span><span>ACCOUNT SECURITY</span></div>
      </div>

      <nav className="admin-settings-nav" aria-label="Settings pages">
        {settingsPages.map(({ id, label, icon: Icon }) => (
          <button
            key={id}
            type="button"
            className={settingsPage === id ? "admin-settings-nav__item admin-settings-nav__item--active" : "admin-settings-nav__item"}
            aria-current={settingsPage === id ? "page" : undefined}
            onClick={() => onNavigate(id)}
          >
            <Icon size={15} aria-hidden="true" /><span>{label}</span>
          </button>
        ))}
      </nav>

      {settingsPage === "general" && (
        <div className="admin-settings-grid">
          <article className="admin-settings-card">
            <div className="admin-settings-card__heading">
              <div><h3>Interface density</h3><p>Choose how much information appears in tables and workspace panels.</p></div>
            </div>
            <label className="admin-settings-field">
              <span>Layout density</span>
              <select value={preferences.density} onChange={(event) => onDensityChange(event.target.value === "compact" ? "compact" : "comfortable")}>
                <option value="comfortable">Comfortable</option>
                <option value="compact">Compact</option>
              </select>
            </label>
            <label className="admin-settings-field">
              <span>Default account rows per page</span>
              <select value={preferences.directoryPageSize} onChange={(event) => onDirectoryPageSizeChange(Number(event.target.value) as AdminPageSize)}>
                <option value={10}>10 accounts</option>
                <option value={25}>25 accounts</option>
                <option value={50}>50 accounts</option>
                <option value={100}>100 accounts</option>
              </select>
            </label>
            <label className="admin-settings-toggle">
              <span><strong>Contextual guidance</strong><small>Show or hide helper hints across the admin workspace.</small></span>
              <input type="checkbox" checked={preferences.contextualHelp} onChange={(event) => onContextualHelpChange(event.target.checked)} />
            </label>
          </article>
        </div>
      )}

      {settingsPage === "accessibility" && (
        <div className="admin-settings-grid">
          <article className="admin-settings-card">
            <div className="admin-settings-card__heading">
              <div><h3>Accessibility</h3><p>Adjust motion and contrast to make the interface easier to use.</p></div>
            </div>
            <label className="admin-settings-toggle">
              <span><strong>Reduce motion</strong><small>Limit decorative transitions and animations.</small></span>
              <input type="checkbox" checked={preferences.reducedMotion} onChange={(event) => onReducedMotionChange(event.target.checked)} />
            </label>
            <label className="admin-settings-toggle">
              <span><strong>High contrast</strong><small>Improve text, table, form-control, navigation, and keyboard-focus contrast.</small></span>
              <input type="checkbox" checked={preferences.highContrast} onChange={(event) => onHighContrastChange(event.target.checked)} />
            </label>
          </article>
        </div>
      )}

      {editablePage && preferencesError && <p className="admin-settings-error" role="alert">{preferencesError}</p>}
      {(editablePage || preferencesDirty) && (
        <div className="admin-settings-actions">
          <button className="admin-refresh" type="button" onClick={onReset} disabled={!preferencesDirty}><RotateCcw size={15} /> Reset defaults</button>
          <button className="admin-settings-save" type="button" onClick={onSave} disabled={!preferencesDirty}><Save size={15} /> Save preferences</button>
        </div>
      )}

      {settingsPage === "security" && (
        <div className="admin-settings-subsection admin-settings-security">
          <p className="admin-eyebrow">ACCOUNT PROTECTION</p>
          <h3>Sign-in security</h3>
          <p>Manage the password and authenticators used to protect your administrator account.</p>
          <div className="admin-settings-security-grid">
            <AdminPasswordSettings />
            <AdminTotpSettings />
            <AdminSecurityStatus />
            <AdminPasskeys />
          </div>
        </div>
      )}
    </section>
  );
}
