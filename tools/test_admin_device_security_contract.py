from pathlib import Path

root = Path(__file__).resolve().parents[1]
migration = (root / "supabase/migrations/20261128100000_admin_device_security_inventory_and_revocation.sql").read_text()
client = (root / "backend/web/src/components/AdminDeviceSecurity.tsx").read_text()
styles = (root / "backend/web/src/components/AdminDeviceSecurity.css").read_text()
console = (root / "backend/web/src/pages/AdminConsole.tsx").read_text()
supabase = (root / "backend/web/src/lib/supabase.ts").read_text()
browser = (root / "tools/test_admin_portal_browser.py").read_text()

for token in ("tacresq_require_admin_mfa", "api_admin_list_device_security", "api_admin_revoke_device_binding",
              "device_security_events", "revoked_session_bindings", "auth_sessions_terminated"):
    assert token in migration, f"missing SQL security contract: {token}"
assert "char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500" in migration
assert "REVOKE ALL" in migration and "FROM PUBLIC, anon;" in migration
assert "REVOKE EXECUTE" in migration and "FROM service_role;" in migration
for token in ("getAdminDeviceSecurityPage", "revokeAdminDeviceBinding", "reason.trim().length < 10",
              "Existing Supabase Auth sessions were not terminated", "aria-modal=\"true\""):
    assert token in client, f"missing Admin device UI contract: {token}"
assert "grid-template-columns:1fr" in styles
assert "AdminDeviceSecurity" in console
assert "api_admin_list_device_security" in supabase and "api_admin_revoke_device_binding" in supabase
assert "/rest/v1/rpc/api_admin_list_device_security" in browser
assert "Device security" in browser and "No device records match this filter." in browser
print("Admin device-security UI and RPC source contracts passed.")
