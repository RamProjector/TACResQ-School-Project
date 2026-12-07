import AdminAccountSessions from "@/components/AdminAccountSessions";
import AdminPasskeys from "@/components/AdminPasskeys";
import AdminPasswordSettings from "@/components/AdminPasswordSettings";
import AdminSecurityStatus from "@/components/AdminSecurityStatus";
import AdminTotpSettings from "@/components/AdminTotpSettings";
import type { TacruProfile } from "@/lib/supabase";
import "./AdminSecurityWorkspace.css";

type AdminSecurityWorkspaceProps = {
  profile: TacruProfile;
  onFindRelated: (reference: string) => void;
};

/** Account protection and read-only session evidence for the signed-in Admin. */
export default function AdminSecurityWorkspace({ profile, onFindRelated }: AdminSecurityWorkspaceProps) {
  return (
    <div className="admin-security-workspace">
      <p className="admin-security-workspace__intro">
        Protect this administrator account and review the authentication sessions returned by Supabase Auth.
      </p>

      <section className="admin-security-workspace__section" aria-labelledby="admin-security-account-title">
        <div className="admin-security-workspace__section-heading">
          <p className="admin-eyebrow">ACCOUNT PROTECTION</p>
          <h2 id="admin-security-account-title">Account protection</h2>
          <p>Manage the password and authenticators used to protect the currently signed-in administrator.</p>
        </div>
        <div className="admin-settings-security-grid">
          <AdminPasswordSettings />
          <AdminTotpSettings />
          <AdminSecurityStatus />
          <AdminPasskeys />
        </div>
      </section>

      <section className="admin-security-workspace__section" aria-labelledby="admin-security-sessions-title">
        <div className="admin-security-workspace__section-heading">
          <p className="admin-eyebrow">AUTHENTICATION SESSIONS</p>
          <h2 id="admin-security-sessions-title">Session inventory</h2>
          <p>Read-only records for this administrator. A listed record is not a live validity check.</p>
        </div>
        <AdminAccountSessions
          profileId={profile.id}
          accountName={profile.name}
          onFindSessionActivity={onFindRelated}
        />
      </section>
    </div>
  );
}
