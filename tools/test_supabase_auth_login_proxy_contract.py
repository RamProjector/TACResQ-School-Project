from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
route = (ROOT / "backend/src/routes/api.php").read_text(encoding="utf-8")
bridge = (ROOT / "backend/src/app/SupabaseBridge.php").read_text(encoding="utf-8")
android = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text(encoding="utf-8")
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text(encoding="utf-8")
web_home = (ROOT / "backend/web/src/pages/Home.tsx").read_text(encoding="utf-8")
auth_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt").read_text(encoding="utf-8")

checks = {
    "public Supabase password-login proxy route": "Route::post('/supabase/auth/login'" in route,
    "trusted Cloudflare client IP is required": "CF-Connecting-IP" in route and "FILTER_VALIDATE_IP" in route,
    "caller-controlled X-Forwarded-For is not read": "$request->header('X-Forwarded-For')" not in route and "$request->input('X-Forwarded-For')" not in route,
    "source request ceiling is enforced": "RateLimiter::tooManyAttempts($ipKey, 120)" in route and "RateLimiter::hit($ipKey, 60)" in route,
    "source rate-limit key hashes the validated Cloudflare IP": "hash('sha256', $clientIp)" in route,
    "account-plus-source failure limit is enforced": "RateLimiter::tooManyAttempts($accountKey, 5)" in route and "RateLimiter::hit($accountKey, 900)" in route,
    "successful login clears account-plus-source failures": "RateLimiter::clear($accountKey)" in route,
    "Retry-After is returned for throttles": "Retry-After" in route,
    "all login responses are non-cacheable": "no-store, private" in route,
    "bridge forwards password grant to Supabase Auth": "/auth/v1/token?grant_type=password" in bridge,
    "bridge uses only the publishable key for Auth": "'apikey' => $publishableKey" in bridge,
    "bridge audits operation metadata without client IP or credentials": "'auth.sign_in_with_password'" in bridge and "providerRequestId($response)" in bridge and "providerErrorCode($response)" in bridge and "ipAddressOverride" not in bridge and "ip_address" not in bridge,
    "Android password login uses Render proxy": "renderAuth.login(body)" in android,
    "Admin web password login uses the same Render throttle": 'fetch("/api/supabase/auth/login"' in web_home,
    "Admin web installs the returned Supabase session": "auth.setSession({" in web_home,
    "Admin web has no direct password Auth fallback": "auth.signInWithPassword" not in web_home,
    "Render auth interface uses proxy route": '@POST("supabase/auth/login")' in android,
    "direct Supabase password login is removed": '@POST("auth/v1/token")' not in android,
    "Render login transport does not attach stored session": "renderAuthClient" in android and "withStoredSessionAuthorization(request.build(), tokenProvider)" not in android[android.index("val renderAuthClient"):android.index("val renderAuthRetrofit")],
    "repository parses Retry-After": 'headers()?.get("Retry-After")' in repository and "retryAfterSeconds" in repository,
    "repository maps Render login errors safely": 'authPath.endsWith("/supabase/auth/login")' in repository,
    "Android cooldown mirrors server Retry-After": "(failure as? ApiException)?.retryAfterSeconds" in auth_screen and "retryAfterMillis" in auth_screen,
}

failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} Android Supabase login proxy contract check(s) failed.")
print(f"Android Supabase login proxy contract passed: {len(checks)} checks.")
