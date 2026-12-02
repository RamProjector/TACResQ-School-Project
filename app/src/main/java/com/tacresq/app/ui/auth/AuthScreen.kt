package com.tacresq.app.ui.auth

import android.os.SystemClock
import android.util.Patterns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tacresq.app.BuildConfig
import com.tacresq.app.R
import com.tacresq.app.data.repo.ApiException
import com.tacresq.app.data.repo.TacRepository
import com.tacresq.app.security.PasswordBreachChecker
import com.tacresq.app.security.CompromisedPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val nameError: String? = null,
    val emailError: String? = null,
    val phoneError: String? = null,
    val passwordError: String? = null,
    val retryAfterSeconds: Int = 0,
)

class AuthViewModel(private val repo: TacRepository) : ViewModel() {
    private val loginCooldown = LoginRetryCooldown()
    private var loginCooldownJob: Job? = null
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun login(email: String, password: String) {
        val remainingSeconds = loginCooldown.remainingSeconds(SystemClock.elapsedRealtime())
        if (remainingSeconds > 0) {
            _state.value = _state.value.copy(
                error = "Too many sign-in attempts. Wait before trying again.",
                retryAfterSeconds = remainingSeconds,
            )
            return
        }
        val emailError = when {
            email.isBlank() -> "Enter your email address."
            !Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() -> "Enter a valid email address."
            else -> null
        }
        val passwordError = if (password.isBlank()) "Enter your password." else null
        if (emailError != null || passwordError != null) {
            _state.value = AuthUiState(emailError = emailError, passwordError = passwordError)
            return
        }
        submit(isLogin = true) { repo.login(email.trim(), password) }
    }

    fun register(name: String, email: String, phone: String, password: String) {
        val nameError = when {
            name.isBlank() -> "Enter your full name."
            name.trim().length > 120 -> "Keep your name to 120 characters or fewer."
            else -> null
        }
        val emailError = when {
            email.isBlank() -> "Enter your email address."
            !Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() -> "Enter a valid email address."
            else -> null
        }
        val phoneDigits = phone.count { it in '0'..'9' }
        val phoneError = when {
            phone.isBlank() -> "Enter your mobile number so responders can reach you."
            phone.length > 25 -> "Use at most 25 characters for your mobile number."
            phone.any { it !in '0'..'9' && it !in "+- ()" } ->
                "Use digits and optional +, spaces, hyphens, or parentheses."
            phoneDigits !in 7..15 -> "Enter a valid mobile number with 7–15 digits."
            else -> null
        }
        val passwordError = when {
            password.isBlank() -> "Enter a password."
            password.length < 8 -> "Use at least 8 characters."
            else -> null
        }
        if (nameError != null || emailError != null || phoneError != null || passwordError != null) {
            _state.value = AuthUiState(
                nameError = nameError,
                emailError = emailError,
                phoneError = phoneError,
                passwordError = passwordError,
            )
            return
        }
        submit {
            if (!BuildConfig.USE_FAKE_API && PasswordBreachChecker.isCompromised(password)) {
                throw CompromisedPasswordException()
            }
            repo.register(name.trim(), email.trim(), phone.trim(), password)
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(
            error = null,
            info = null,
            nameError = null,
            emailError = null,
            phoneError = null,
            passwordError = null,
        )
    }

    fun clearFieldError(field: String) {
        _state.value = when (field) {
            "name" -> _state.value.copy(error = null, info = null, nameError = null)
            "email" -> _state.value.copy(error = null, info = null, emailError = null)
            "phone" -> _state.value.copy(error = null, info = null, phoneError = null)
            "password" -> _state.value.copy(error = null, info = null, passwordError = null)
            else -> _state.value.copy(error = null, info = null)
        }
    }

    /** On success the session flips to LoggedIn and AppRoot swaps this screen out by itself. */
    private fun submit(isLogin: Boolean = false, call: suspend () -> Result<Unit>) {
        if (_state.value.loading) return
        // Claim the operation synchronously so rapid repeated taps cannot launch
        // duplicate login/signup requests before the coroutine starts running.
        _state.value = AuthUiState(loading = true)
        viewModelScope.launch {
            val result = try {
                call()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
            val failure = result.exceptionOrNull()
            val emailConfirmationRequired = failure?.message?.startsWith("Account created.") == true
            val loginRateLimited = isLogin && failure is ApiException && failure.httpCode == 429
            if (loginRateLimited) {
                val retryAfterMillis = (failure as? ApiException)?.retryAfterSeconds
                    ?.coerceIn(1, 900)
                    ?.times(1_000L)
                    ?: 60_000L
                loginCooldown.start(SystemClock.elapsedRealtime(), retryAfterMillis)
                startLoginCooldownTicker()
            }
            _state.value = AuthUiState(
                error = when {
                    failure is CompromisedPasswordException || emailConfirmationRequired -> null
                    failure != null -> failure.message?.takeIf { it.isNotBlank() }
                        ?: "Something went wrong. Please try again."
                    else -> null
                },
                info = if (emailConfirmationRequired) failure?.message else null,
                passwordError = if (failure is CompromisedPasswordException) {
                    "This password appears in known data breaches. Choose a different password."
                } else null,
                retryAfterSeconds = if (loginRateLimited) {
                    loginCooldown.remainingSeconds(SystemClock.elapsedRealtime())
                } else 0,
            )
        }
    }

    private fun startLoginCooldownTicker() {
        loginCooldownJob?.cancel()
        loginCooldownJob = viewModelScope.launch {
            while (true) {
                val remaining = loginCooldown.remainingSeconds(SystemClock.elapsedRealtime())
                _state.value = _state.value.copy(retryAfterSeconds = remaining)
                if (remaining == 0) break
                delay(250)
            }
        }
    }
}

@Composable
fun AuthScreen(
    vm: AuthViewModel,
    infoMessage: String? = null,
    onInfoMessageDismissed: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var registering by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    // Credentials are intentionally transient: never place the password in
    // the Activity saved-instance-state Bundle.
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var showForgotPasswordDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.info) {
        if (state.info != null) {
            registering = false
            password = ""
            passwordVisible = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_tacresq_emergency_launcher),
                contentDescription = "TACResQ app icon",
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "TACResQ",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "Emergency GPS and response coordination",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    if (registering) "Create a requester account" else "Welcome back",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (registering) {
                        "Enter your details to request emergency assistance."
                    } else {
                        "Sign in to access your role-specific emergency tools."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                infoMessage?.let { message ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            TextButton(
                                onClick = onInfoMessageDismissed,
                                modifier = Modifier.align(Alignment.End),
                            ) { Text("Dismiss") }
                        }
                    }
                }

                if (BuildConfig.USE_FAKE_API && !registering) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "DEMO ACCOUNTS",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "Debug build only · demo data resets when the app process restarts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextButton(
                                onClick = { email = "requester@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                            ) { Text("Requester") }
                            TextButton(
                                onClick = { email = "responder@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                            ) { Text("Responder") }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextButton(
                                onClick = { email = "driver@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                            ) { Text("Driver") }
                            TextButton(
                                onClick = { email = "dispatcher@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                            ) { Text("Dispatcher") }
                        }
                    }
                }

                if (registering) {
                    Text(
                        "All four fields are required. Public sign-up creates requester accounts only; other accounts are provisioned separately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; vm.clearFieldError("name") },
                        label = { Text("Full name (required)") },
                        singleLine = true,
                        isError = state.nameError != null,
                        supportingText = { state.nameError?.let { Text(it) } },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentType = ContentType.PersonFullName
                        },
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it; vm.clearFieldError("phone") },
                        label = { Text("Mobile number (required)") },
                        singleLine = true,
                        isError = state.phoneError != null,
                        supportingText = { state.phoneError?.let { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentType = ContentType.PhoneNumberNational
                        },
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it; vm.clearFieldError("email") },
                    label = { Text("Email address (required)") },
                    singleLine = true,
                    isError = state.emailError != null,
                    supportingText = { state.emailError?.let { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentType = if (registering) {
                            ContentType.NewUsername + ContentType.EmailAddress
                        } else {
                            ContentType.Username + ContentType.EmailAddress
                        }
                    },
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; vm.clearFieldError("password") },
                    label = { Text("Password (required)") },
                    singleLine = true,
                    isError = state.passwordError != null,
                    supportingText = { state.passwordError?.let { Text(it) } },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { passwordVisible = !passwordVisible }) {
                            Text(if (passwordVisible) "Hide" else "Show")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentType = if (registering) ContentType.NewPassword else ContentType.Password
                    },
                )

                if (!registering) {
                    TextButton(
                        onClick = { showForgotPasswordDialog = true },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Forgot password?")
                    }
                }

                state.info?.let { message ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Text(
                            message,
                            modifier = Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                state.error?.let { message ->
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                if (!registering && state.retryAfterSeconds > 0) {
                    Text(
                        "You can try again in ${state.retryAfterSeconds} seconds.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Button(
                    onClick = {
                        passwordVisible = false
                        if (registering) vm.register(name, email, phone, password) else vm.login(email, password)
                    },
                    enabled = !state.loading && (registering || state.retryAfterSeconds == 0),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(if (registering) "Create account" else if (state.retryAfterSeconds > 0) "Wait ${state.retryAfterSeconds}s" else "Sign in")
                    }
                }

                TextButton(
                    onClick = {
                        registering = !registering
                        passwordVisible = false
                        vm.clearError()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (registering) "I already have an account" else "New requester? Create an account")
                }
            }
        }
    }

    if (showForgotPasswordDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showForgotPasswordDialog = false },
            title = { Text("Reset your password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Password reset is not connected to the authentication service in this build. No email has been sent. Contact the TACResQ administrator through your organization's official support channel for help.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showForgotPasswordDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}
