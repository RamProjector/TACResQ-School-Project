from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
read = lambda path: (ROOT / path).read_text(encoding="utf-8")

migration = read("supabase/migrations/20261208100000_account_deletion_request_workflow.sql")
api = read("backend/web/src/lib/supabase.ts")
app = read("backend/web/src/App.tsx")
portal = read("backend/web/src/pages/AccountDeletionPortal.tsx")
admin = read("backend/web/src/pages/AdminAccountDeletionRequests.tsx")
console = read("backend/web/src/pages/AdminConsole.tsx")
navigation_icon = read("backend/web/src/components/AdminNavigationIcon.tsx")
android_profile = read("app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt")
browser_test = read("tools/test_admin_portal_browser.py")

checks = {
    "public deletion route is an explicit opt-in route and does not bypass Supabase initialization": (
        "initializeSupabase()" in app
        and 'get("account-deletion") === "1"' in app
        and "return <AccountDeletionPortal />" in app
        and app.index("if (!configured)") < app.index('get("account-deletion")')
    ),
    "public portal authenticates the caller and never invokes Admin queue/review RPCs": (
        "signInWithPassword" in portal
        and "getMyAccountDeletionRequest" in portal
        and "submitMyAccountDeletionRequest" in portal
        and "withdrawMyAccountDeletionRequest" in portal
        and "api_admin_list_account_deletion_requests" not in portal
        and "api_admin_review_account_deletion_request" not in portal
        and "p_profile_id" not in portal
        and "p_auth_user_id" not in portal
    ),
    "self-service API uses caller-bound RPCs and validates returned values": (
        "api_my_account_deletion_request" in api
        and "api_request_account_deletion" in api
        and "api_withdraw_account_deletion_request" in api
        and "isAccountDeletionStatus" in api
        and "withdrawMyAccountDeletionRequest" in api
    ),
    "public portal sign-out handles Auth errors and clears local account state only on success": (
        "const { error: signOutError } = await getSupabase().auth.signOut({ scope: \"local\" })" in portal
        and "if (signOutError) throw signOutError" in portal
        and "setSession(null)" in portal
        and "Sign-out could not be completed" in portal
        and 'disabled={submitting}' in portal
        and '"/auth/v1/logout"' in browser_test
        and '"You have been signed out."' in browser_test
    ),
    "public portal discards stale profile and request loads after an auth-session change": (
        "const profileRequestVersion = useRef(0)" in portal
        and "profileRequestVersion.current += 1" in portal
        and "const authVersion = authEventVersion.current" in portal
        and "authVersion !== authEventVersion.current || requestVersion !== profileRequestVersion.current" in portal
        and "if (!nextSession)" in portal
        and "setLoading(false)" in portal
    ),
    "Admin workspace is reachable through a dedicated section and displays request history": (
        "account-requests" in console
        and "Account requests" in console
        and "AdminAccountDeletionRequests" in console
        and "event_history" in admin
        and "Request history" in admin
        and "start_review" in admin
        and "approve" in admin
        and "reject" in admin
    ),
    "Admin review requires reasoned decisions and explicit confirmation": (
        "note.length < 10" in admin
        and "window.confirm(prompt)" in admin
        and "Approval is not deletion" in admin
        and "This will not delete any account data" in admin
    ),
    "real-browser coverage exercises public requester submission and Admin review": (
        'BASE_URL + "?account-deletion=1"' in browser_test
        and 'name="Account requests"' in browser_test
        and 'name="Approve"' in browser_test
        and 'name="Withdraw request"' in browser_test
        and "public account-deletion route authenticates a requester" in browser_test
    ),
    "Admin navigation icon is custom and typed": (
        '| "account-requests"' in navigation_icon
        and 'name === "account-requests"' in navigation_icon
    ),
    "database request and review RPCs preserve caller identity and Admin AAL2 boundary": (
        "auth.uid()" in migration
        and "private.tacresq_current_account_active()" in migration
        and "CREATE OR REPLACE FUNCTION public.api_my_account_deletion_request()\nRETURNS jsonb\nLANGUAGE plpgsql\nSTABLE" in migration
        and "private.tacresq_require_admin_mfa()" in migration
        and "length(coalesce(v_note, '')) < 10" in migration
        and "SET status = 'in_review', review_note = v_note" not in migration
        and "account_deletion_requests_user_recent_idx" in migration
        and "REVOKE ALL PRIVILEGES ON TABLE public.account_deletion_requests" in migration
        and "REVOKE ALL PRIVILEGES ON TABLE public.account_deletion_request_events" in migration
        and "FROM PUBLIC, anon, service_role" in migration
        and "tacresq_account_deletion_request_events_immutable" in migration
        and "DELETE FROM auth.users" not in migration
        and "DELETE FROM public.profiles" not in migration
    ),
    "Android privacy notice links to the external request page and guidance explains help boundaries": (
        "LocalUriHandler" in android_profile
        and "https://tacresq-school-project.onrender.com/admin/?account-deletion=1" in android_profile
        and "Notifications and connection" in android_profile
        and "Getting assistance" in android_profile
        and "verified organizational support channel" in android_profile
    ),
}

for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")

failed = [name for name, passed in checks.items() if not passed]
if failed:
    raise SystemExit(f"{len(failed)} Admin account-deletion contract check(s) failed")
print(f"Admin account-deletion portal contract OK: {len(checks)} checks.")
