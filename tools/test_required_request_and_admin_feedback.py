from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
auth = (ROOT / "app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt").read_text()
supabase_api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
admin_migration = (ROOT / "supabase/migrations/20261112215653_admin_role_audit_foundation.sql").read_text()
admin_runbook = (ROOT / "docs/ADMIN_PROVISIONING_RUNBOOK.md").read_text()
location_migration = (ROOT / "supabase/migrations/20261112215721_require_incident_location_fallback.sql").read_text().lower()
signup_migration = (ROOT / "supabase/migrations/20261112215734_require_requester_signup_contact.sql").read_text().lower()
signup_bounds_migration = (ROOT / "supabase/migrations/20261112215748_bound_requester_signup_contact_lengths.sql").read_text().lower()

# SOS category must be selected explicitly; Other requires details.
assert "mutableStateOf<IncidentType?>(null)" in requester
assert "emergencyTypeError = selectedType == null" in requester
assert "selectedType == IncidentType.OTHER && description.isBlank()" in requester
assert "Describe the emergency (required)" in requester
assert "Emergency type (required)" in requester
assert "an emergency description is required for the other type" in location_migration

# A fresh coordinate pin is mandatory; landmark/access text is optional context only.
assert "requesterLocationRequirementError(hasFreshPin)" in requester
assert "requesterLocationRequirementError(hasFreshPin = false)" in requester
assert "if (fix == null)" in requester
assert "freshFix != null && requesterActionsEnabled" in requester
assert 'Text("Landmark or access detail (optional)")' in requester
assert "landmark notes cannot replace coordinates" in (ROOT / "supabase/migrations/20261209010000_requester_incident_location_pin_required.sql").read_text().lower()
assert "before insert or update of" in (ROOT / "supabase/migrations/20261209010000_requester_incident_location_pin_required.sql").read_text().lower()

# Registration requires all requester identity/contact/credential fields.
for field in ("name.isBlank()", "email.isBlank()", "phone.isBlank()", "password.isBlank()"):
    assert field in auth, f"Missing required requester registration validation: {field}"
for label in ("Full name (required)", "Mobile number (required)", "Email address (required)", "Password (required)"):
    assert label in auth, f"Missing required registration label: {label}"
assert 'var password by remember { mutableStateOf("") }' in auth
assert "var passwordVisible by remember { mutableStateOf(false) }" in auth
assert "var password by rememberSaveable" not in auth
assert "var passwordVisible by rememberSaveable" not in auth
assert 'Text(if (passwordVisible) "Hide" else "Show")' in auth
assert "if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation()" in auth
assert "passwordVisible = false" in auth
assert "Public sign-up creates requester accounts only; other accounts are provisioned separately." in auth
assert '"role" to "requester"' in supabase_api
assert "administrator provisioning is operator-only" in admin_migration.lower()
assert "a full name is required for requester registration" in signup_migration
assert "a valid mobile number is required for requester registration" in signup_migration
assert "requester mobile numbers must contain 7 to 15 digits" in signup_migration
assert "'requester'" in signup_migration
assert "raw_user_meta_data ->> 'role'" not in signup_migration

# Client and database enforce the same bounded, ASCII-only contact validation.
assert "name.trim().length > 120" in auth
assert "requester names must contain 120 characters or fewer" in signup_bounds_migration
assert "char_length(full_name) > 120" in signup_bounds_migration
assert "phone.length > 25" in auth
assert "char_length(phone_value) > 25" in signup_bounds_migration
assert "phone.count { it in '0'..'9' }" in auth
assert "phone.any { it !in '0'..'9' && it !in \"+- ()\" }" in auth
assert "phone_value !~ '^[0-9+() -]+$'" in signup_bounds_migration

# Authentication errors must not reveal whether an account exists.
for snippet in (
    'val authPath = e.response()?.raw()?.request?.url?.encodedPath.orEmpty()',
    'if (authPath.endsWith("/supabase/auth/login") || authPath.endsWith("/auth/v1/token"))',
    '"Email or password is incorrect."',
    'if (authPath.endsWith("/auth/v1/signup"))',
    "We couldn't complete sign-up. Check your details or try again later.",
    '"Too many sign-in attempts. Wait a moment and try again."',
    '"Too many sign-up attempts. Wait a moment and try again."',
    'catch (e: ApiException)',
    'catch (e: IllegalArgumentException)',
    'Result.failure(ApiException("Please check the information you entered and try again."))',
    'Result.failure(ApiException("Something went wrong. Please try again."))',
):
    assert snippet in repository, f"Missing authentication privacy contract: {snippet}"

# Admin provisioning remains out-of-band and traceable.
for prerequisite in (
    "approved out-of-band process",
    "existing Supabase Auth user UUID",
    "verified email-backed account",
    "operator identity and change/ticket reference",
    "linked to a verified Supabase Auth user",
):
    assert prerequisite.lower() in admin_runbook.lower(), f"Missing Admin provisioning prerequisite: {prerequisite}"

print("Requester, SOS location, registration, authentication privacy, and out-of-band Admin provisioning contracts passed.")
