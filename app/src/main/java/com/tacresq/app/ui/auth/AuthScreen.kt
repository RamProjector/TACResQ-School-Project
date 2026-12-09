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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.tacresq.app.data.repo.AuthRepository
import com.tacresq.app.data.remote.TotpFactor
import com.tacresq.app.data.remote.EmailConfirmationRequiredException
import com.tacresq.app.data.remote.UnsupportedMfaFactorException
import com.tacresq.app.security.PasswordBreachChecker
import com.tacresq.app.security.CompromisedPasswordException
import com.tacresq.app.ui.theme.TACResQCardShape
import com.tacresq.app.ui.theme.TACResQControlShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val AuthControlShape = TACResQControlShape
private val AuthCardShape = TACResQCardShape

enum class PasswordRecoveryStage {
    NONE,
    REQUEST,
    SENDING,
    EMAIL_SENT,
    PHONE_REQUEST,
    PHONE_SENDING,
    PHONE_SENT,
    PHONE_VERIFYING,
    MFA_REQUIRED,
    MFA_VERIFYING,
    VERIFYING,
    SET_PASSWORD,
    SAVING_PASSWORD,
    COMPLETE,
}

data class AuthUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val nameError: String? = null,
    val emailError: String? = null,
    val phoneError: String? = null,
    val passwordError: String? = null,
    val retryAfterSeconds: Int = 0,
    val recoveryStage: PasswordRecoveryStage = PasswordRecoveryStage.NONE,
    val recoveryInfo: String? = null,
    val recoveryError: String? = null,
    val recoveryRetryAfterSeconds: Int = 0,
    val recoveryMfaFactors: List<TotpFactor> = emptyList(),
    val selectedRecoveryMfaFactorId: String? = null,
    val recoveryMfaError: String? = null,
    val mfaRequired: Boolean = false,
    val mfaFactors: List<TotpFactor> = emptyList(),
    val selectedMfaFactorId: String? = null,
    val mfaError: String? = null,
)

class AuthViewModel internal constructor(
    private val repo: AuthRepository,
    private val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
    initialState: AuthUiState = AuthUiState(),
) : ViewModel() {
    private val loginCooldown = LoginRetryCooldown()
    private var loginCooldownJob: Job? = null
    private val recoveryCooldown = LoginRetryCooldown()
    private var recoveryCooldownJob: Job? = null
    private var recoveryJob: Job? = null
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun login(email: String, password: String) {
        val remainingSeconds = loginCooldown.remainingSeconds(elapsedRealtime())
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

    fun beginPasswordRecovery() {
        _state.value = _state.value.copy(
            error = null,
            info = null,
            recoveryStage = PasswordRecoveryStage.REQUEST,
            recoveryInfo = null,
            recoveryError = null,
            recoveryMfaFactors = emptyList(),
            selectedRecoveryMfaFactorId = null,
            recoveryMfaError = null,
        )
    }

    fun beginPhonePasswordRecovery() {
        _state.value = _state.value.copy(
            error = null,
            info = null,
            recoveryStage = PasswordRecoveryStage.PHONE_REQUEST,
            recoveryInfo = null,
            recoveryError = null,
            recoveryMfaFactors = emptyList(),
            selectedRecoveryMfaFactorId = null,
            recoveryMfaError = null,
        )
    }

    fun requestPasswordRecovery(email: String) {
        val normalizedEmail = email.trim()
        if (normalizedEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(normalizedEmail).matches()) {
            _state.value = _state.value.copy(
                recoveryStage = PasswordRecoveryStage.REQUEST,
                recoveryError = "Enter a valid email address.",
            )
            return
        }
        val remaining = recoveryCooldown.remainingSeconds(elapsedRealtime())
        if (remaining > 0) {
            _state.value = _state.value.copy(recoveryRetryAfterSeconds = remaining)
            startRecoveryCooldownTicker()
            return
        }
        if (_state.value.recoveryStage == PasswordRecoveryStage.SENDING) return
        _state.value = _state.value.copy(
            recoveryStage = PasswordRecoveryStage.SENDING,
            recoveryError = null,
            recoveryInfo = null,
        )
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            val result = repo.requestPasswordRecovery(normalizedEmail)
            val failure = result.exceptionOrNull()
            if (failure != null) {
                val rateLimited = failure is ApiException && failure.httpCode == 429
                val retryAfter = if (rateLimited) {
                    (failure as? ApiException)?.retryAfterSeconds?.coerceIn(1, 900) ?: 60
                } else {
                    null
                }
                if (retryAfter != null) {
                    recoveryCooldown.start(elapsedRealtime(), retryAfter * 1_000L)
                    startRecoveryCooldownTicker()
                }
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.REQUEST,
                    recoveryError = if (rateLimited) {
                        "Too many recovery requests. Wait before trying again."
                    } else {
                        "We couldn't process that request right now. Try again later."
                    },
                )
            } else {
                recoveryCooldown.start(elapsedRealtime(), 60_000L)
                startRecoveryCooldownTicker()
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.EMAIL_SENT,
                    recoveryError = null,
                    recoveryInfo = "If an account matches that address, a recovery link will be sent.",
                )
            }
        }
    }

    fun requestPhonePasswordRecovery(phone: String) {
        val normalizedPhone = phone.trim()
        if (!normalizedPhone.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            _state.value = _state.value.copy(
                recoveryStage = PasswordRecoveryStage.PHONE_REQUEST,
                recoveryError = "Enter a valid Philippine mobile number in +63 format.",
            )
            return
        }
        val remaining = recoveryCooldown.remainingSeconds(elapsedRealtime())
        if (remaining > 0) {
            _state.value = _state.value.copy(recoveryRetryAfterSeconds = remaining)
            startRecoveryCooldownTicker()
            return
        }
        if (_state.value.recoveryStage == PasswordRecoveryStage.PHONE_SENDING) return
        _state.value = _state.value.copy(
            recoveryStage = PasswordRecoveryStage.PHONE_SENDING,
            recoveryError = null,
            recoveryInfo = null,
            recoveryMfaError = null,
        )
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            val result = repo.requestPhonePasswordRecovery(normalizedPhone)
            val failure = result.exceptionOrNull()
            if (failure != null) {
                val rateLimited = failure is ApiException && failure.httpCode == 429
                val retryAfter = if (rateLimited) {
                    (failure as? ApiException)?.retryAfterSeconds?.coerceIn(1, 900) ?: 60
                } else null
                if (retryAfter != null) {
                    recoveryCooldown.start(elapsedRealtime(), retryAfter * 1_000L)
                    startRecoveryCooldownTicker()
                }
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.PHONE_REQUEST,
                    recoveryError = if (rateLimited) {
                        "Too many recovery requests. Wait before trying again."
                    } else {
                        "We couldn't process that request right now. Check the number or try again later."
                    },
                )
            } else {
                recoveryCooldown.start(elapsedRealtime(), 60_000L)
                startRecoveryCooldownTicker()
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.PHONE_SENT,
                    recoveryError = null,
                    recoveryInfo = "If an account matches that number, a recovery code will be sent.",
                )
            }
        }
    }

    fun verifyPhonePasswordRecovery(phone: String, code: String) {
        if (!code.matches(Regex("^[0-9]{6}$"))) {
            _state.value = _state.value.copy(recoveryError = "Enter the six-digit SMS code.")
            return
        }
        if (_state.value.recoveryStage == PasswordRecoveryStage.PHONE_VERIFYING) return
        _state.value = _state.value.copy(
            recoveryStage = PasswordRecoveryStage.PHONE_VERIFYING,
            recoveryError = null,
            recoveryInfo = null,
        )
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            val result = repo.verifyPhonePasswordRecovery(phone.trim(), code)
            val failure = result.exceptionOrNull()
            if (failure != null) {
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.PHONE_SENT,
                    recoveryError = when (failure) {
                        is UnsupportedMfaFactorException -> failure.message
                            ?: "This account uses an authenticator that this recovery flow cannot verify. Use email recovery or contact support."
                        is ApiException -> if (failure.httpCode == 429) {
                            "Too many verification attempts. Wait before trying again."
                        } else {
                            "The code could not be verified. Check it and request a new code if it has expired."
                        }
                        else -> "The code could not be verified. Check it and request a new code if it has expired."
                    },
                )
            } else if (result.getOrNull() == true) {
                val factors = repo.pendingRecoveryMfaFactors
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.MFA_REQUIRED,
                    recoveryMfaFactors = factors,
                    selectedRecoveryMfaFactorId = factors.firstOrNull()?.id,
                    recoveryError = null,
                    recoveryInfo = "This account has two-step verification enabled. Verify an authenticator before changing the password.",
                )
            } else {
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.SET_PASSWORD,
                    recoveryError = null,
                    recoveryInfo = "Your mobile number has been verified. Choose a new password.",
                )
            }
        }
    }

    fun selectRecoveryMfaFactor(factorId: String) {
        if (_state.value.recoveryStage != PasswordRecoveryStage.MFA_REQUIRED) return
        if (_state.value.recoveryMfaFactors.none { it.id == factorId }) return
        _state.value = _state.value.copy(
            selectedRecoveryMfaFactorId = factorId,
            recoveryMfaError = null,
        )
    }

    fun completePasswordRecoveryMfa(code: String) {
        if (_state.value.recoveryStage != PasswordRecoveryStage.MFA_REQUIRED) return
        if (!code.matches(Regex("^[0-9]{6}$"))) {
            _state.value = _state.value.copy(recoveryMfaError = "Enter the six-digit authenticator code.")
            return
        }
        val factorId = _state.value.selectedRecoveryMfaFactorId
        if (factorId.isNullOrBlank() || _state.value.recoveryMfaFactors.none { it.id == factorId }) {
            _state.value = _state.value.copy(recoveryMfaError = "Choose an authenticator linked to this account.")
            return
        }
        _state.value = _state.value.copy(
            recoveryStage = PasswordRecoveryStage.MFA_VERIFYING,
            recoveryMfaError = null,
        )
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            val result = repo.completePasswordRecoveryMfa(code, factorId)
            if (result.isSuccess) {
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.SET_PASSWORD,
                    recoveryInfo = "Your recovery proof and authenticator have been verified. Choose a new password.",
                    recoveryError = null,
                    recoveryMfaError = null,
                )
            } else {
                _state.value = _state.value.copy(
                    recoveryStage = PasswordRecoveryStage.MFA_REQUIRED,
                    recoveryMfaError = result.exceptionOrNull()?.message
                        ?: "The authenticator code could not be verified.",
                )
            }
        }
    }

    fun verifyPasswordRecovery(tokenHash: String) {
        if (_state.value.recoveryStage == PasswordRecoveryStage.VERIFYING ||
            _state.value.recoveryStage == PasswordRecoveryStage.SET_PASSWORD
        ) return
        _state.value = AuthUiState(recoveryStage = PasswordRecoveryStage.VERIFYING)
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            val result = repo.verifyPasswordRecovery(tokenHash)
            val failure = result.exceptionOrNull()
            if (failure == null && result.getOrNull() == true) {
                val factors = repo.pendingRecoveryMfaFactors
                _state.value = AuthUiState(
                    recoveryStage = PasswordRecoveryStage.MFA_REQUIRED,
                    recoveryMfaFactors = factors,
                    selectedRecoveryMfaFactorId = factors.firstOrNull()?.id,
                    recoveryInfo = "This account has two-step verification enabled. Verify an authenticator before changing the password.",
                )
            } else if (failure == null) {
                _state.value = AuthUiState(recoveryStage = PasswordRecoveryStage.SET_PASSWORD)
            } else {
                val invalidProof = failure is ApiException &&
                    (failure.httpCode == 400 || failure.httpCode == 401 || failure.httpCode == 403)
                _state.value = AuthUiState(
                    recoveryStage = PasswordRecoveryStage.REQUEST,
                    recoveryError = if (invalidProof) {
                        "This recovery link is invalid, expired, or already used. Request a new link."
                    } else {
                        failure.message ?: "We couldn't verify the recovery link. Check your connection and try again."
                    },
                )
            }
        }
    }

    fun restorePasswordRecovery() {
        if (_state.value.recoveryStage != PasswordRecoveryStage.NONE) return
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            if (repo.hasPasswordRecoverySession()) {
                _state.value = _state.value.copy(recoveryStage = PasswordRecoveryStage.SET_PASSWORD)
            }
        }
    }

    fun updateRecoveredPassword(password: String, confirmation: String) {
        val validation = when {
            password.length < 8 -> "Use at least 8 characters."
            password != confirmation -> "The passwords do not match."
            else -> null
        }
        if (validation != null) {
            _state.value = _state.value.copy(
                recoveryStage = PasswordRecoveryStage.SET_PASSWORD,
                recoveryError = validation,
            )
            return
        }
        if (_state.value.recoveryStage == PasswordRecoveryStage.SAVING_PASSWORD) return
        _state.value = _state.value.copy(
            recoveryStage = PasswordRecoveryStage.SAVING_PASSWORD,
            recoveryError = null,
            recoveryInfo = null,
        )
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            if (!BuildConfig.USE_FAKE_API) {
                val compromised = try {
                    PasswordBreachChecker.isCompromised(password)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    _state.value = _state.value.copy(
                        recoveryStage = PasswordRecoveryStage.SET_PASSWORD,
                        recoveryError = failure.message
                            ?: "We couldn't verify this password. Check your connection and try again.",
                    )
                    return@launch
                }
                if (compromised) {
                    _state.value = _state.value.copy(
                        recoveryStage = PasswordRecoveryStage.SET_PASSWORD,
                        recoveryError = "This password appears in known data breaches. Choose a different password.",
                    )
                    return@launch
                }
            }
            val result = repo.completePasswordRecovery(password)
            if (result.isSuccess) {
                _state.value = AuthUiState(
                    recoveryStage = PasswordRecoveryStage.COMPLETE,
                    recoveryInfo = "Your password has been changed. Sign in with your new password.",
                )
            } else {
                val recoverySessionStillValid = repo.hasPasswordRecoverySession()
                _state.value = _state.value.copy(
                    recoveryStage = if (recoverySessionStillValid) {
                        PasswordRecoveryStage.SET_PASSWORD
                    } else {
                        PasswordRecoveryStage.REQUEST
                    },
                    recoveryError = result.exceptionOrNull()?.message
                        ?: "The password could not be changed. Request a new recovery link if the session expired.",
                )
            }
        }
    }

    fun cancelPasswordRecovery() {
        recoveryJob?.cancel()
        recoveryJob = null
        repo.cancelPasswordRecoveryMfa()
        recoveryCooldownJob?.cancel()
        recoveryCooldownJob = null
        viewModelScope.launch { repo.clearPasswordRecovery() }
        _state.value = AuthUiState()
    }

    private fun startRecoveryCooldownTicker() {
        recoveryCooldownJob?.cancel()
        recoveryCooldownJob = viewModelScope.launch {
            while (true) {
                val remaining = recoveryCooldown.remainingSeconds(elapsedRealtime())
                _state.value = _state.value.copy(recoveryRetryAfterSeconds = remaining)
                if (remaining == 0) break
                delay(250)
            }
        }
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

    fun resendSignupConfirmation(email: String) {
        val normalizedEmail = email.trim()
        if (normalizedEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(normalizedEmail).matches()) {
            _state.value = _state.value.copy(
                emailError = "Enter a valid email address before requesting another confirmation email.",
            )
            return
        }
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val result = repo.resendSignupConfirmation(normalizedEmail)
            val failure = result.exceptionOrNull()
            _state.value = _state.value.copy(
                loading = false,
                error = failure?.message,
                info = if (failure == null) {
                    "If this address has a pending signup, you can request another confirmation email. Check your inbox and spam folder."
                } else null,
            )
        }
    }

    fun selectMfaFactor(factorId: String) {
        if (_state.value.loading || _state.value.mfaFactors.none { it.id == factorId }) return
        _state.value = _state.value.copy(selectedMfaFactorId = factorId, mfaError = null)
    }

    fun completeMfaLogin(code: String) {
        if (_state.value.loading) return
        if (!code.matches(Regex("^[0-9]{6}$"))) {
            _state.value = _state.value.copy(mfaError = "Enter the six-digit code from your authenticator app.")
            return
        }
        val selectedFactorId = _state.value.selectedMfaFactorId
        if (selectedFactorId.isNullOrBlank() || _state.value.mfaFactors.none { it.id == selectedFactorId }) {
            _state.value = _state.value.copy(mfaError = "Choose an authenticator linked to this account.")
            return
        }
        _state.value = _state.value.copy(loading = true, mfaError = null)
        viewModelScope.launch {
            val result = repo.completeMfaLogin(code, selectedFactorId)
            val failure = result.exceptionOrNull()
            _state.value = if (failure == null) {
                AuthUiState()
            } else {
                _state.value.copy(
                    loading = false,
                    mfaError = failure.message ?: "The authenticator code could not be verified.",
                )
            }
        }
    }

    fun cancelMfaLogin() {
        repo.cancelMfaLogin()
        _state.value = AuthUiState()
    }

    fun clearError() {
        _state.value = _state.value.copy(
            error = null,
            info = null,
            nameError = null,
            emailError = null,
            phoneError = null,
            passwordError = null,
            mfaError = null,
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
            if (isLogin && failure == null && repo.hasPendingMfaLogin) {
                val factors = repo.pendingMfaFactors
                _state.value = AuthUiState(
                    mfaRequired = true,
                    mfaFactors = factors,
                    selectedMfaFactorId = factors.firstOrNull()?.id,
                    info = "Enter the current code from your authenticator app to finish signing in.",
                )
                return@launch
            }
            val emailConfirmationRequired = failure is EmailConfirmationRequiredException
            val loginRateLimited = isLogin && failure is ApiException && failure.httpCode == 429
            if (loginRateLimited) {
                val retryAfterMillis = (failure as? ApiException)?.retryAfterSeconds
                    ?.coerceIn(1, 900)
                    ?.times(1_000L)
                    ?: 60_000L
                loginCooldown.start(elapsedRealtime(), retryAfterMillis)
                startLoginCooldownTicker()
            }
            _state.value = AuthUiState(
                error = when {
                    failure is CompromisedPasswordException || emailConfirmationRequired -> null
                    failure != null -> failure.message?.takeIf { it.isNotBlank() }
                        ?: "Something went wrong. Please try again."
                    else -> null
                },
                info = if (emailConfirmationRequired) failure.message else null,
                passwordError = if (failure is CompromisedPasswordException) {
                    "This password appears in known data breaches. Choose a different password."
                } else null,
                retryAfterSeconds = if (loginRateLimited) {
                    loginCooldown.remainingSeconds(elapsedRealtime())
                } else 0,
            )
        }
    }

    private fun startLoginCooldownTicker() {
        loginCooldownJob?.cancel()
        loginCooldownJob = viewModelScope.launch {
            while (true) {
                val remaining = loginCooldown.remainingSeconds(elapsedRealtime())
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
    recoveryTokenHash: String? = null,
    onRecoveryTokenHashConsumed: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    var registering by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    // Credentials are intentionally transient: never place the password in
    // the Activity saved-instance-state Bundle.
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var recoveryEmail by rememberSaveable { mutableStateOf("") }
    // Authenticator codes are transient and must not be included in saved-instance state.
    var mfaCode by remember { mutableStateOf("") }

    LaunchedEffect(recoveryTokenHash) {
        if (!recoveryTokenHash.isNullOrBlank()) {
            vm.verifyPasswordRecovery(recoveryTokenHash)
        } else {
            vm.restorePasswordRecovery()
        }
    }
    LaunchedEffect(recoveryTokenHash, state.recoveryStage) {
        if (!recoveryTokenHash.isNullOrBlank() &&
            state.recoveryStage != PasswordRecoveryStage.NONE &&
            state.recoveryStage != PasswordRecoveryStage.VERIFYING
        ) {
            onRecoveryTokenHashConsumed()
        }
    }

    val selectionHandle = MaterialTheme.colorScheme.primary
    val selectionColors = remember(selectionHandle) {
        TextSelectionColors(handleColor = selectionHandle, backgroundColor = selectionHandle.copy(alpha = 0.28f))
    }

    if (state.recoveryStage != PasswordRecoveryStage.NONE) {
        CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
            PasswordRecoveryScreen(
                state = state,
                email = recoveryEmail,
                onEmailChanged = { recoveryEmail = it },
                onRequest = { vm.requestPasswordRecovery(recoveryEmail) },
                onRequestPhone = vm::requestPhonePasswordRecovery,
                onVerifyPhone = vm::verifyPhonePasswordRecovery,
                onSelectMethod = { usePhone ->
                    if (usePhone) vm.beginPhonePasswordRecovery() else vm.beginPasswordRecovery()
                },
                onSelectRecoveryMfaFactor = vm::selectRecoveryMfaFactor,
                onCompleteRecoveryMfa = vm::completePasswordRecoveryMfa,
                onUpdatePassword = vm::updateRecoveredPassword,
                onCancel = vm::cancelPasswordRecovery,
            )
        }
        return
    }

    LaunchedEffect(state.info) {
        if (state.info != null) {
            registering = false
            password = ""
            passwordVisible = false
        }
    }

    val patternColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.055f)
    CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                        MaterialTheme.colorScheme.surface,
                    ),
                ),
            )
            .drawBehind {
                val spacing = 30.dp.toPx()
                val radius = 1.25.dp.toPx()
                var y = spacing / 2f
                while (y < size.height) {
                    var x = spacing / 2f
                    while (x < size.width) {
                        drawCircle(patternColor, radius, Offset(x, y))
                        x += spacing
                    }
                    y += spacing
                }
            }
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = R.mipmap.ic_launcher),
                contentDescription = "TACResQ app icon",
                modifier = Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)),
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
            shape = AuthCardShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    if (registering) "Create a requester account" else "Sign in to TACResQ",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (registering) {
                        "Enter your details to request emergency assistance."
                    } else {
                        "Sign in to continue to your TACResQ workspace."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                infoMessage?.let { message ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AuthStatusBanner(message, AuthStatusTone.INFO)
                        TextButton(onClick = onInfoMessageDismissed, modifier = Modifier.align(Alignment.End)) {
                            Text("Dismiss")
                        }
                    }
                }

                if (state.mfaRequired) {
                    Text("Two-step verification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "This account has an authenticator linked. Enter its current six-digit code to complete sign-in.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.mfaFactors.size > 1) {
                        Text("Choose an authenticator:")
                        state.mfaFactors.forEachIndexed { index, factor ->
                            val label = factor.friendlyName?.trim()?.takeIf(String::isNotEmpty)
                                ?: "Authenticator ${index + 1}"
                            val selected = factor.id == state.selectedMfaFactorId
                            OutlinedButton(
                                onClick = { vm.selectMfaFactor(factor.id) },
                                enabled = !state.loading,
                                modifier = Modifier.fillMaxWidth(),
                                shape = AuthControlShape,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surface,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RadioButton(selected = selected, onClick = null)
                                    Text(
                                        label,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = mfaCode,
                        onValueChange = { mfaCode = it.filter { digit -> digit in '0'..'9' }.take(6) },
                        label = { Text("Authenticator code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.completeMfaLogin(mfaCode) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.info?.let { AuthStatusBanner(it, AuthStatusTone.INFO) }
                    state.mfaError?.let { AuthStatusBanner(it, AuthStatusTone.ERROR) }
                    Button(
                        onClick = { vm.completeMfaLogin(mfaCode) },
                        enabled = !state.loading && mfaCode.length == 6,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = AuthControlShape,
                    ) {
                        if (state.loading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Text("Verifying…")
                            }
                        } else {
                            Text("Verify and sign in")
                        }
                    }
                    TextButton(
                        onClick = { mfaCode = ""; vm.cancelMfaLogin() },
                        enabled = !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Back to sign in") }
                } else {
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
                            OutlinedButton(
                                onClick = { email = "requester@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                                shape = AuthControlShape,
                            ) { Text("Requester") }
                            OutlinedButton(
                                onClick = { email = "responder@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                                shape = AuthControlShape,
                            ) { Text("Responder") }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlinedButton(
                                onClick = { email = "driver@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                                shape = AuthControlShape,
                            ) { Text("Driver") }
                            OutlinedButton(
                                onClick = { email = "dispatcher@demo.com"; password = "demo123" },
                                modifier = Modifier.weight(1f),
                                shape = AuthControlShape,
                            ) { Text("Dispatcher") }
                        }
                    }
                }

                if (registering) {
                    Text(
                        "Your details",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "All four fields are required. Public sign-up creates requester accounts only; other accounts are provisioned separately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = name,
                        onValueChange = { name = it.take(120); vm.clearFieldError("name") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        label = { Text("Full name (required)") },
                        singleLine = true,
                        isError = state.nameError != null,
                        supportingText = { state.nameError?.let { Text(it) } },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentType = ContentType.PersonFullName
                        },
                    )
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = phone,
                        onValueChange = { phone = it.take(25); vm.clearFieldError("phone") },
                        label = { Text("Mobile number (required)") },
                        singleLine = true,
                        isError = state.phoneError != null,
                        supportingText = { state.phoneError?.let { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentType = ContentType.PhoneNumberNational
                        },
                    )
                }
                OutlinedTextField(
                        shape = AuthControlShape,
                    value = email,
                    onValueChange = { email = it.take(254); vm.clearFieldError("email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    label = { Text("Email address (required)") },
                    singleLine = true,
                    isError = state.emailError != null,
                    supportingText = { state.emailError?.let { Text(it) } },
                    // Android's autofill overlay paints the entire focused field on
                    // some devices. Keep autofill for account creation, but omit login
                    // autofill semantics so the credential fields retain the app styling.
                    modifier = if (registering) {
                        Modifier.fillMaxWidth().semantics {
                            contentType = ContentType.NewUsername + ContentType.EmailAddress
                        }
                    } else {
                        Modifier.fillMaxWidth()
                    },
                )
                OutlinedTextField(
                        shape = AuthControlShape,
                    value = password,
                    onValueChange = { password = it; vm.clearFieldError("password") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        passwordVisible = false
                        if (registering) vm.register(name, email, phone, password) else vm.login(email, password)
                    }),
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
                    modifier = if (registering) {
                        Modifier.fillMaxWidth().semantics {
                            contentType = ContentType.NewPassword
                        }
                    } else {
                        Modifier.fillMaxWidth()
                    },
                )

                if (!registering && !BuildConfig.USE_FAKE_API) {
                    TextButton(
                        onClick = {
                            recoveryEmail = email
                            vm.beginPasswordRecovery()
                        },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Forgot password?")
                    }
                }

                state.info?.let { message ->
                    AuthStatusBanner(message, if (message.contains("confirmation", ignoreCase = true)) AuthStatusTone.WARNING else AuthStatusTone.SUCCESS)
                }
                if (state.info?.contains("confirmation email", ignoreCase = true) == true) {
                    OutlinedButton(
                        onClick = { vm.resendSignupConfirmation(email) },
                        enabled = !state.loading,
                        modifier = Modifier.align(Alignment.Start),
                        shape = AuthControlShape,
                    ) {
                        if (state.loading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Sending…")
                            }
                        } else {
                            Text("Resend confirmation email")
                        }
                    }
                }

                state.error?.let { AuthStatusBanner(it, AuthStatusTone.ERROR) }

                if (!registering && state.retryAfterSeconds > 0) {
                    AuthStatusBanner("You can try again in ${state.retryAfterSeconds} seconds.", AuthStatusTone.WARNING)
                }

                Button(
                    onClick = {
                        passwordVisible = false
                        if (registering) vm.register(name, email, phone, password) else vm.login(email, password)
                    },
                    enabled = !state.loading && (registering || state.retryAfterSeconds == 0),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = AuthControlShape,
                ) {
                    if (state.loading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Text(if (registering) "Creating account…" else "Signing in…")
                        }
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
    }
    }

}

private enum class AuthStatusTone { INFO, SUCCESS, WARNING, ERROR }

@Composable
private fun AuthStatusBanner(message: String, tone: AuthStatusTone) {
    val scheme = MaterialTheme.colorScheme
    val (container, content, label) = when (tone) {
        AuthStatusTone.INFO -> Triple(scheme.primaryContainer, scheme.onPrimaryContainer, "INFO")
        AuthStatusTone.SUCCESS -> Triple(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, "SUCCESS")
        AuthStatusTone.WARNING -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, "ACTION NEEDED")
        AuthStatusTone.ERROR -> Triple(scheme.errorContainer, scheme.onErrorContainer, "ERROR")
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = AuthControlShape,
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = container),
        border = BorderStroke(1.dp, content.copy(alpha = 0.16f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, color = content, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            Text(message, color = content, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PasswordRecoveryScreen(
    state: AuthUiState,
    email: String,
    onEmailChanged: (String) -> Unit,
    onRequest: () -> Unit,
    onRequestPhone: (String) -> Unit,
    onVerifyPhone: (String, String) -> Unit,
    onSelectMethod: (Boolean) -> Unit,
    onSelectRecoveryMfaFactor: (String) -> Unit,
    onCompleteRecoveryMfa: (String) -> Unit,
    onUpdatePassword: (String, String) -> Unit,
    onCancel: () -> Unit,
) {
    var method by remember { mutableStateOf("email") }
    var phone by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var mfaCode by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val emailRequesting = state.recoveryStage in setOf(
        PasswordRecoveryStage.REQUEST,
        PasswordRecoveryStage.SENDING,
        PasswordRecoveryStage.EMAIL_SENT,
    )
    val phoneRequesting = state.recoveryStage in setOf(
        PasswordRecoveryStage.PHONE_REQUEST,
        PasswordRecoveryStage.PHONE_SENDING,
        PasswordRecoveryStage.PHONE_SENT,
        PasswordRecoveryStage.PHONE_VERIFYING,
    )
    val patternColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.055f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                        MaterialTheme.colorScheme.surface,
                    ),
                ),
            )
            .drawBehind {
                val spacing = 30.dp.toPx()
                val radius = 1.25.dp.toPx()
                var y = spacing / 2f
                while (y < size.height) {
                    var x = spacing / 2f
                    while (x < size.width) {
                        drawCircle(patternColor, radius, Offset(x, y))
                        x += spacing
                    }
                    y += spacing
                }
            }
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = R.mipmap.ic_launcher),
                contentDescription = "TACResQ app icon",
                modifier = Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "TACResQ",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "Account recovery",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
            shape = AuthCardShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    when (state.recoveryStage) {
                        PasswordRecoveryStage.VERIFYING -> "Verifying recovery link"
                        PasswordRecoveryStage.PHONE_VERIFYING -> "Verifying SMS code"
                        PasswordRecoveryStage.MFA_REQUIRED, PasswordRecoveryStage.MFA_VERIFYING -> "Verify your authenticator"
                        PasswordRecoveryStage.SET_PASSWORD, PasswordRecoveryStage.SAVING_PASSWORD -> "Set a new password"
                        PasswordRecoveryStage.COMPLETE -> "Password updated"
                        else -> "Reset your password"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (emailRequesting || phoneRequesting) {
                    Text(
                        "Choose a recovery method. For privacy, TACResQ will not reveal whether an account matches the details you enter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (method != "email") {
                                    method = "email"
                                    phone = ""
                                    smsCode = ""
                                    mfaCode = ""
                                    onSelectMethod(false)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = state.recoveryStage !in setOf(
                                PasswordRecoveryStage.SENDING,
                                PasswordRecoveryStage.PHONE_SENDING,
                                PasswordRecoveryStage.PHONE_VERIFYING,
                            ),
                            shape = AuthControlShape,
                        ) { Text("Email") }
                        OutlinedButton(
                            onClick = {
                                if (method != "phone") {
                                    method = "phone"
                                    smsCode = ""
                                    mfaCode = ""
                                    onSelectMethod(true)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = state.recoveryStage !in setOf(
                                PasswordRecoveryStage.SENDING,
                                PasswordRecoveryStage.PHONE_SENDING,
                                PasswordRecoveryStage.PHONE_VERIFYING,
                            ),
                            shape = AuthControlShape,
                        ) { Text("Mobile number") }
                    }
                }
                if (method == "email" && emailRequesting) {
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = email,
                        onValueChange = { onEmailChanged(it.take(254)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onRequest() }),
                        label = { Text("Email address") },
                        singleLine = true,
                        enabled = state.recoveryStage != PasswordRecoveryStage.SENDING,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (method == "phone" && phoneRequesting) {
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = phone,
                        onValueChange = { phone = it.filter { char -> char.isDigit() || char == '+' }.take(13) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                        label = { Text("Confirmed mobile number (+63)") },
                        supportingText = { Text("Use the number already verified on your TACResQ account.") },
                        singleLine = true,
                        enabled = state.recoveryStage !in setOf(
                            PasswordRecoveryStage.PHONE_SENDING,
                            PasswordRecoveryStage.PHONE_VERIFYING,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (method == "phone" && state.recoveryStage in setOf(
                        PasswordRecoveryStage.PHONE_SENT,
                        PasswordRecoveryStage.PHONE_VERIFYING,
                    )
                ) {
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = smsCode,
                        onValueChange = { smsCode = it.filter { digit -> digit in '0'..'9' }.take(6) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onVerifyPhone(phone, smsCode) }),
                        label = { Text("Six-digit SMS code") },
                        singleLine = true,
                        enabled = state.recoveryStage != PasswordRecoveryStage.PHONE_VERIFYING,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.recoveryStage == PasswordRecoveryStage.MFA_REQUIRED ||
                    state.recoveryStage == PasswordRecoveryStage.MFA_VERIFYING
                ) {
                    Text(
                        "This account has two-step verification enabled. The first recovery step alone is not enough to reset this password.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.recoveryMfaFactors.size > 1) {
                        Text("Choose an authenticator:")
                        state.recoveryMfaFactors.forEachIndexed { index, factor ->
                            val label = factor.friendlyName?.trim()?.takeIf(String::isNotEmpty)
                                ?: "Authenticator ${index + 1}"
                            val selected = factor.id == state.selectedRecoveryMfaFactorId
                            OutlinedButton(
                                onClick = { onSelectRecoveryMfaFactor(factor.id) },
                                enabled = state.recoveryStage == PasswordRecoveryStage.MFA_REQUIRED,
                                modifier = Modifier.fillMaxWidth(),
                                shape = AuthControlShape,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surface,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RadioButton(selected = selected, onClick = null)
                                    Text(label)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = mfaCode,
                        onValueChange = { mfaCode = it.filter { digit -> digit in '0'..'9' }.take(6) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onCompleteRecoveryMfa(mfaCode) }),
                        label = { Text("Authenticator code") },
                        singleLine = true,
                        enabled = state.recoveryStage == PasswordRecoveryStage.MFA_REQUIRED,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.recoveryMfaError?.let { AuthStatusBanner(it, AuthStatusTone.ERROR) }
                    Button(
                        onClick = { onCompleteRecoveryMfa(mfaCode) },
                        enabled = state.recoveryStage == PasswordRecoveryStage.MFA_REQUIRED && mfaCode.length == 6,
                        modifier = Modifier.fillMaxWidth(),
                        shape = AuthControlShape,
                    ) {
                        if (state.recoveryStage == PasswordRecoveryStage.MFA_VERIFYING) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Verify authenticator")
                        }
                    }
                }
                if (state.recoveryStage == PasswordRecoveryStage.EMAIL_SENT ||
                    state.recoveryStage == PasswordRecoveryStage.PHONE_SENT
                ) {
                    AuthStatusBanner(state.recoveryInfo.orEmpty(), AuthStatusTone.SUCCESS)
                }
                if (state.recoveryStage in setOf(
                        PasswordRecoveryStage.SENDING,
                        PasswordRecoveryStage.PHONE_SENDING,
                        PasswordRecoveryStage.VERIFYING,
                        PasswordRecoveryStage.PHONE_VERIFYING,
                        PasswordRecoveryStage.MFA_VERIFYING,
                        PasswordRecoveryStage.SAVING_PASSWORD,
                    )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text(
                            when (state.recoveryStage) {
                                PasswordRecoveryStage.SENDING -> "Sending your recovery email…"
                                PasswordRecoveryStage.PHONE_SENDING -> "Sending your SMS code…"
                                PasswordRecoveryStage.VERIFYING -> "Verifying your recovery link…"
                                PasswordRecoveryStage.PHONE_VERIFYING -> "Checking your SMS code…"
                                PasswordRecoveryStage.MFA_VERIFYING -> "Checking your authenticator…"
                                else -> "Updating your password…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.recoveryStage == PasswordRecoveryStage.SET_PASSWORD) {
                    Text(
                        "Your recovery proof has been verified. Choose a new password to finish resetting your account.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        label = { Text("New password") },
                        singleLine = true,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                Text(if (passwordVisible) "Hide" else "Show")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.NewPassword },
                    )
                    OutlinedTextField(
                        shape = AuthControlShape,
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onUpdatePassword(newPassword, confirmPassword) }),
                        label = { Text("Confirm new password") },
                        singleLine = true,
                        visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { confirmPasswordVisible = !confirmPasswordVisible }) {
                                Text(if (confirmPasswordVisible) "Hide" else "Show")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.NewPassword },
                    )
                }
                state.recoveryInfo?.takeIf {
                    it.isNotBlank() &&
                        state.recoveryStage !in setOf(PasswordRecoveryStage.EMAIL_SENT, PasswordRecoveryStage.PHONE_SENT)
                }?.let {
                    AuthStatusBanner(it, AuthStatusTone.INFO)
                }
                state.recoveryError?.let { AuthStatusBanner(it, AuthStatusTone.ERROR) }
                if (state.recoveryRetryAfterSeconds > 0) {
                    AuthStatusBanner("Try again in ${state.recoveryRetryAfterSeconds} seconds.", AuthStatusTone.WARNING)
                }
                when (state.recoveryStage) {
                    PasswordRecoveryStage.REQUEST -> if (method == "email") Button(
                        shape = AuthControlShape,
                        onClick = onRequest,
                        enabled = email.isNotBlank() && state.recoveryRetryAfterSeconds == 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Send recovery email") }
                    PasswordRecoveryStage.SENDING -> Unit
                    PasswordRecoveryStage.EMAIL_SENT -> if (method == "email") Button(
                        shape = AuthControlShape,
                        onClick = onRequest,
                        enabled = state.recoveryRetryAfterSeconds == 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Send another email") }
                    PasswordRecoveryStage.PHONE_REQUEST -> if (method == "phone") Button(
                        shape = AuthControlShape,
                        onClick = { onRequestPhone(phone) },
                        enabled = phone.isNotBlank() && state.recoveryRetryAfterSeconds == 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Send SMS code") }
                    PasswordRecoveryStage.PHONE_SENT -> if (method == "phone") {
                        Button(
                            shape = AuthControlShape,
                            onClick = { onVerifyPhone(phone, smsCode) },
                            enabled = smsCode.length == 6,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Verify SMS code") }
                        OutlinedButton(
                            shape = AuthControlShape,
                            onClick = { onRequestPhone(phone) },
                            enabled = state.recoveryRetryAfterSeconds == 0,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Resend SMS code") }
                    }
                    PasswordRecoveryStage.PHONE_SENDING,
                    PasswordRecoveryStage.PHONE_VERIFYING,
                    PasswordRecoveryStage.VERIFYING,
                    PasswordRecoveryStage.MFA_REQUIRED,
                    PasswordRecoveryStage.MFA_VERIFYING,
                    PasswordRecoveryStage.SAVING_PASSWORD -> Unit
                    PasswordRecoveryStage.SET_PASSWORD -> Button(
                        shape = AuthControlShape,
                        onClick = { onUpdatePassword(newPassword, confirmPassword) },
                        enabled = newPassword.isNotBlank() && confirmPassword.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Update password") }
                    PasswordRecoveryStage.COMPLETE -> Button(
                        shape = AuthControlShape,
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Back to sign in") }
                    PasswordRecoveryStage.NONE -> Unit
                }
                if (state.recoveryStage != PasswordRecoveryStage.COMPLETE) {
                    TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                        Text("Back to sign in")
                    }
                }
            }
        }
    }
}
