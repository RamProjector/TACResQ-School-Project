from pathlib import Path

source = Path("app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt").read_text()
repository = Path("app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
required = (
    "val nameError: String? = null",
    "val emailError: String? = null",
    "val phoneError: String? = null",
    "val passwordError: String? = null",
    "val retryAfterSeconds: Int = 0",
    "loginCooldown.remainingSeconds(elapsedRealtime())",
    "private val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() }",
    "failure is ApiException && failure.httpCode == 429",
    "(failure as? ApiException)?.retryAfterSeconds",
    "loginCooldown.start(elapsedRealtime(), retryAfterMillis)",
    "startLoginCooldownTicker()",
    "delay(250)",
    "enabled = !state.loading && (registering || state.retryAfterSeconds == 0)",
    "You can try again in ${state.retryAfterSeconds} seconds.",
    "Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()",
    "repo.login(email.trim(), password)",
    "repo.register(name.trim(), email.trim(), phone.trim(), password)",
    "phoneDigits !in 7..15",
    'phone.any { it !in \'0\'..\'9\' && it !in "+- ()" }',
    'password.isBlank() -> "Enter a password."',
    "catch (cancelled: CancellationException)",
    "catch (failure: Exception)",
    '"Something went wrong. Please try again."',
    "isError = state.nameError != null",
    "isError = state.emailError != null",
    "isError = state.phoneError != null",
    "isError = state.passwordError != null",
    "supportingText = { state.emailError?.let { Text(it) } }",
    "supportingText = { state.passwordError?.let { Text(it) } }",
    "import android.os.SystemClock",
    "import com.tacresq.app.data.repo.ApiException",
    "val info: String? = null",
    "failure is EmailConfirmationRequiredException",
    "fun resendSignupConfirmation(email: String)",
    "repo.resendSignupConfirmation(normalizedEmail)",
    "Resend confirmation email",
    "info = if (failure == null)",
    "import com.tacresq.app.data.remote.EmailConfirmationRequiredException",
    "info = if (emailConfirmationRequired) failure.message else null",
    "MaterialTheme.colorScheme.secondaryContainer",
    "if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation()",
    "LaunchedEffect(state.info)",
    "registering = false",
    'password = ""',
    "passwordVisible = false",
    "var password by remember { mutableStateOf(\"\") }",
    "var passwordVisible by remember { mutableStateOf(false) }",
    "Credentials are intentionally transient",
    'Text(if (passwordVisible) "Hide" else "Show")',
    "fun clearFieldError(field: String)",
    "contentType = ContentType.PersonFullName",
    "contentType = ContentType.NewUsername + ContentType.EmailAddress",
    "contentType = ContentType.NewPassword",
    "if (registering) {",
    "Android's autofill overlay paints the entire focused field",
    "contentType = ContentType.PhoneNumberNational",
    "ContentType.NewUsername + ContentType.EmailAddress",
    "import androidx.compose.ui.autofill.ContentType",
    "import androidx.compose.ui.semantics.contentType",
    'vm.clearFieldError("email")',
    'vm.clearFieldError("password")',
    "import androidx.compose.foundation.text.KeyboardActions",
    "import androidx.compose.ui.focus.FocusDirection",
    "import androidx.compose.ui.text.input.ImeAction",
    "KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })",
    "KeyboardActions(onDone = { onRequest() })",
    "KeyboardActions(onDone = { onUpdatePassword(newPassword, confirmPassword) })",
    "name = it.take(120)",
    "phone = it.take(25)",
    "email = it.take(254)",
    "Creating account…",
    "Signing in…",
    "Verifying…",
    "Sending…",
    "Account recovery",
    "contentDescription = \"TACResQ app icon\"",
)
missing = [snippet for snippet in required if snippet not in source]
if missing:
    raise SystemExit("Inline authentication validation contract failed: " + ", ".join(missing))

auth_error_contract = (
    'val authPath = e.response()?.raw()?.request?.url?.encodedPath.orEmpty()',
    'if (authPath.endsWith("/supabase/auth/login") || authPath.endsWith("/auth/v1/token"))',
    'e.response()?.headers()?.get("Retry-After")',
    '"Email or password is incorrect."',
    'if (authPath.endsWith("/auth/v1/resend"))',
    "Too many confirmation email requests. Wait a moment before trying again.",
        'if (authPath.endsWith("/auth/v1/signup"))',
    "We couldn't complete sign-up. Check your details or try again later.",
    '"Too many sign-in attempts. Wait a moment and try again."',
    '"Too many sign-up attempts. Wait a moment and try again."',
)
missing_auth = [snippet for snippet in auth_error_contract if snippet not in repository]
if missing_auth:
    raise SystemExit("Authentication error privacy contract failed: " + ", ".join(missing_auth))

supabase_api = Path("app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
resend_contract = (
    '@POST("auth/v1/resend")',
    '@Query("type") type: String = "signup"',
    "ResendSignupBody(email = email.trim())",
    "throw EmailConfirmationRequiredException()",
)
missing_resend = [snippet for snippet in resend_contract if snippet not in supabase_api]
if missing_resend:
    raise SystemExit("Signup confirmation recovery contract failed: " + ", ".join(missing_resend))

print(f"Inline authentication validation contract passed: {len(required) + len(auth_error_contract) + len(resend_contract)} checks.")
