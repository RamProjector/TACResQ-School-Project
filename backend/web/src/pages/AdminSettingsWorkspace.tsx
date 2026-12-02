import { RotateCcw, Save, Settings } from "lucide-react";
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
  onReset: () => void;
  onSave: () => void;
};

const settingsPages: { id: AdminSettingsPage; label: string }[] = [
  { id: "general", label: "General" },
  { id: "accessibility", label: "Accessibility" },
  { id: "notifications", label: "Notifications" },
  { id: "privacy", label: "Privacy & data" },
];

const settingsTitles: Record<AdminSettingsPage, string> = {
  general: "General & appearance",
  accessibility: "Accessibility",
  notifications: "Notifications",
  privacy: "Privacy & data",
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
          {editablePage ? (preferencesDirty ? "Unsaved changes" : "Saved on this device") : "Read-only guidance"}
        </span>
      </div>

      <nav className="admin-settings-nav" aria-label="Settings pages">
        {settingsPages.map(({ id, label }) => (
          <button
            key={id}
            type="button"
            className={settingsPage === id ? "admin-settings-nav__item admin-settings-nav__item--active" : "admin-settings-nav__item"}
            aria-current={settingsPage === id ? "page" : undefined}
            onClick={() => onNavigate(id)}
          >
            {label}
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

      {settingsPage === "privacy" && (
        <div className="admin-settings-subsection admin-privacy-workspace">
          <p className="admin-eyebrow">PRIVACY & DATA GOVERNANCE</p>
          <h3>Data subject rights and request handling</h3>
          <p>TACResQ processes account and emergency-response information. The project owner must approve and publish the privacy notice, identify the responsible personal information controller and privacy contact, and approve a retention schedule before this workspace can accept or decide formal requests.</p>
          <div className="admin-settings-status"><span>Approved privacy notice and contact</span><strong>Not verified in this release</strong></div>
          <div className="admin-settings-status"><span>Formal request intake and case register</span><strong>Not connected — no online submission or case tracking</strong></div>
          <div className="admin-settings-status"><span>Identity verification and representative authority</span><strong>Not implemented as a controlled workflow</strong></div>
          <div className="admin-settings-status"><span>Per-case authorization and append-only decision audit</span><strong>Not implemented — no case actions available</strong></div>
          <div className="admin-settings-status"><span>Retention schedule and disposal evidence</span><strong>Not verified — no retention controls exposed</strong></div>
          <div className="admin-settings-status"><span>Personal-data export, correction, and erasure</span><strong>Not available as Admin actions</strong></div>
          <div className="admin-settings-card">
            <h4>Rights to recognize</h4>
            <ul>
              <li><strong>Be informed and access:</strong> explain whether personal data is processed and provide the information the law makes accessible to the data subject.</li>
              <li><strong>Rectification:</strong> assess requests to correct inaccurate or incomplete personal data.</li>
              <li><strong>Erasure or blocking:</strong> assess the legal grounds and any applicable retention, legal-claim, or emergency-record obligations before action.</li>
              <li><strong>Object and data portability:</strong> assess the processing basis and statutory conditions; portability is not an unrestricted dump of every system record.</li>
              <li><strong>Complaint and damages:</strong> explain the available complaint route and applicable rights without discouraging escalation.</li>
            </ul>
          </div>
          <div className="admin-settings-card">
            <h4>Interim handling procedure — manual, not an online workflow</h4>
            <ol>
              <li>Direct the requester to the project owner’s currently approved privacy contact or channel. Do not invent or publish an unverified email address.</li>
              <li>Record only the minimum details needed in an owner-approved, access-restricted register. Do not paste identity documents, precise incident locations, narratives, or attachments into general Admin notes or chat.</li>
              <li>Have the designated privacy lead verify the requester’s identity and, where relevant, authority to act for another person using proportionate evidence.</li>
              <li>Classify the right requested, identify the systems and processors involved, and check whether emergency, legal, security, or records-preservation obligations affect the request.</li>
              <li>Refer the case to the authorized privacy decision-maker. Record the decision, rationale, actions, recipients notified where applicable, and response date in the approved register.</li>
              <li>Provide the requester with the outcome and any applicable explanation or complaint route. Follow the organization’s approved legal deadlines; this page does not calculate or promise a response period.</li>
            </ol>
          </div>
          <div className="admin-settings-card">
            <h4>Release gates for an online request centre</h4>
            <ul>
              <li>Approve the controller identity, privacy notice, contact channel, request categories, identity-verification procedure, and response-time policy.</li>
              <li>Define a restricted case model with actor attribution, status history, reasoned decisions, access controls, and retention/disposal rules.</li>
              <li>Map each data category to its source and processor, including Supabase records, Storage objects, Laravel services, notifications, and backups.</li>
              <li>Implement and test per-request authorization, secure evidence handling, export redaction, deletion/retention exceptions, and append-only case audit.</li>
              <li>Obtain privacy and security review before enabling requester submission or administrative fulfillment controls.</li>
            </ul>
          </div>
        </div>
      )}

      {settingsPage === "notifications" && (
        <div className="admin-settings-subsection admin-notifications-workspace">
          <p className="admin-eyebrow">NOTIFICATIONS & DELIVERY ASSURANCE</p>
          <h3>Emergency alert delivery</h3>
          <p>Use this section to understand the current delivery boundary. It does not change recipient eligibility, mute alerts, or control emergency dispatch.</p>
          <div className="admin-settings-status"><span>Persistent in-app notification inbox</span><strong>Primary notification record</strong></div>
          <div className="admin-settings-status"><span>Firebase Cloud Messaging sender and retry ledger</span><strong>Implemented — delivery remains best-effort</strong></div>
          <div className="admin-settings-status"><span>Automatic queue execution</span><strong>Not enabled in the current deployment</strong></div>
          <div className="admin-settings-status"><span>Physical-device delivery verification</span><strong>Not verified for this release</strong></div>
          <div className="admin-settings-card">
            <h4>Operational safeguards</h4>
            <ul>
              <li>The in-app notification inbox is authoritative. A push attempt is not proof that a person received, opened, or acted on an alert.</li>
              <li>Push messages are supplemental and should remain generic; incident details must be fetched again through the authenticated app.</li>
              <li>The current Render web-service startup does not run the dispatcher. Free-tier spin-down can delay a wake-up, so do not treat push as a guaranteed emergency channel.</li>
              <li>Do not enable quiet hours, suppression, or per-role delivery switches until server-side enforcement, emergency exceptions, audit history, and device tests are approved.</li>
            </ul>
          </div>
          <div className="admin-settings-status"><span>Recipient preference controls</span><strong>Not connected — no server-enforced preference service</strong></div>
        </div>
      )}
    </section>
  );
}
