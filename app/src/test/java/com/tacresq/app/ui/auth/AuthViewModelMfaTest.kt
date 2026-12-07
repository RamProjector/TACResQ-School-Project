package com.tacresq.app.ui.auth

import com.tacresq.app.data.repo.AuthRepository
import com.tacresq.app.data.remote.TotpFactor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelMfaTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeAuthRepository : AuthRepository {
        override var hasPendingMfaLogin: Boolean = true
        override val pendingMfaFactors = listOf(
            TotpFactor("factor-11111111", "verified", "totp", "Primary phone"),
            TotpFactor("factor-22222222", "verified", "totp", "Backup phone"),
        )
        override val pendingRecoveryMfaFactors = pendingMfaFactors
        override var hasPendingPasswordRecoveryMfa: Boolean = false
        var phoneRecoveryRequiresMfa = false
        var emailRecoveryRequiresMfa = false
        var phoneRecoveryRequests = 0
        var phoneRecoveryVerifications = 0
        var recoveryMfaCalls = 0
        var recoveryMfaFactorId: String? = null
        var completeCalls = 0
        var cancelCalls = 0
        var lastFactorId: String? = null
        var complete: suspend (String, String) -> Result<Unit> = { _, factorId ->
            completeCalls++
            lastFactorId = factorId
            Result.success(Unit)
        }

        override suspend fun login(email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun register(name: String, email: String, phone: String, password: String): Result<Unit> =
            Result.success(Unit)
        override suspend fun resendSignupConfirmation(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun completeMfaLogin(code: String, factorId: String): Result<Unit> = complete(code, factorId)
        override fun cancelMfaLogin() {
            cancelCalls++
            hasPendingMfaLogin = false
        }
        override suspend fun requestPasswordRecovery(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun verifyPasswordRecovery(tokenHash: String): Result<Boolean> {
            hasPendingPasswordRecoveryMfa = emailRecoveryRequiresMfa
            return Result.success(emailRecoveryRequiresMfa)
        }
        override suspend fun requestPhonePasswordRecovery(phone: String): Result<Unit> {
            phoneRecoveryRequests++
            return Result.success(Unit)
        }
        override suspend fun verifyPhonePasswordRecovery(phone: String, code: String): Result<Boolean> {
            phoneRecoveryVerifications++
            hasPendingPasswordRecoveryMfa = phoneRecoveryRequiresMfa
            return Result.success(phoneRecoveryRequiresMfa)
        }
        override suspend fun completePasswordRecoveryMfa(code: String, factorId: String): Result<Unit> {
            recoveryMfaCalls++
            recoveryMfaFactorId = factorId
            hasPendingPasswordRecoveryMfa = false
            return Result.success(Unit)
        }
        override fun cancelPasswordRecoveryMfa() {
            hasPendingPasswordRecoveryMfa = false
        }
        override suspend fun hasPasswordRecoverySession(): Boolean = false
        override suspend fun completePasswordRecovery(password: String): Result<Unit> = Result.success(Unit)
        override suspend fun clearPasswordRecovery() = Unit
    }

    private fun viewModel(repository: FakeAuthRepository) = AuthViewModel(
        repo = repository,
        elapsedRealtime = { 1L },
        initialState = AuthUiState(
            mfaRequired = true,
            mfaFactors = repository.pendingMfaFactors,
            selectedMfaFactorId = repository.pendingMfaFactors.first().id,
        ),
    )

    @Test
    fun rejectsCodesThatAreNotSixAsciiDigitsWithoutCallingRepository() = runTest {
        val repository = FakeAuthRepository()
        val vm = viewModel(repository)

        vm.completeMfaLogin("12345")
        assertEquals(0, repository.completeCalls)
        assertNotNull(vm.state.value.mfaError)

        vm.clearError()
        vm.completeMfaLogin("１２３４５６")
        assertEquals(0, repository.completeCalls)
        assertNotNull(vm.state.value.mfaError)
        assertTrue(vm.state.value.mfaRequired)
    }

    @Test
    fun secondSubmissionWhileLoadingDoesNotStartAnotherRequest() = runTest {
        val repository = FakeAuthRepository()
        val response = CompletableDeferred<Result<Unit>>()
        repository.complete = { _, factorId ->
            repository.completeCalls++
            repository.lastFactorId = factorId
            response.await()
        }
        val vm = viewModel(repository)

        vm.completeMfaLogin("123456")
        assertTrue(vm.state.value.loading)
        vm.completeMfaLogin("654321")
        runCurrent()

        assertEquals(1, repository.completeCalls)
        response.complete(Result.success(Unit))
        advanceUntilIdle()
        assertFalse(vm.state.value.loading)
        assertFalse(vm.state.value.mfaRequired)
    }

    @Test
    fun failedVerificationClearsLoadingAndKeepsMfaPrompt() = runTest {
        val repository = FakeAuthRepository()
        repository.complete = { _, factorId ->
            repository.completeCalls++
            repository.lastFactorId = factorId
            Result.failure(IllegalStateException("The code is invalid."))
        }
        val vm = viewModel(repository)

        vm.completeMfaLogin("123456")
        advanceUntilIdle()

        assertEquals(1, repository.completeCalls)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.mfaRequired)
        assertEquals("The code is invalid.", vm.state.value.mfaError)
    }

    @Test
    fun selectedBackupAuthenticatorIsPassedToRepository() = runTest {
        val repository = FakeAuthRepository()
        val vm = viewModel(repository)

        vm.selectMfaFactor("factor-22222222")
        vm.completeMfaLogin("123456")
        advanceUntilIdle()

        assertEquals(1, repository.completeCalls)
        assertEquals("factor-22222222", repository.lastFactorId)
    }

    @Test
    fun emailRecoveryAlsoRequiresAuthenticatorBeforeAllowingPasswordChange() = runTest {
        val repository = FakeAuthRepository().apply { emailRecoveryRequiresMfa = true }
        val vm = AuthViewModel(repository, elapsedRealtime = { 1L })

        vm.verifyPasswordRecovery("test-token-hash")
        advanceUntilIdle()

        assertTrue(repository.hasPendingPasswordRecoveryMfa)
        assertEquals(PasswordRecoveryStage.MFA_REQUIRED, vm.state.value.recoveryStage)

        vm.selectRecoveryMfaFactor("factor-11111111")
        vm.completePasswordRecoveryMfa("123456")
        advanceUntilIdle()

        assertEquals(1, repository.recoveryMfaCalls)
        assertEquals("factor-11111111", repository.recoveryMfaFactorId)
        assertFalse(repository.hasPendingPasswordRecoveryMfa)
        assertEquals(PasswordRecoveryStage.SET_PASSWORD, vm.state.value.recoveryStage)
    }

    @Test
    fun phoneRecoveryRequiresAuthenticatorBeforeAllowingPasswordChange() = runTest {
        val repository = FakeAuthRepository().apply { phoneRecoveryRequiresMfa = true }
        val vm = AuthViewModel(repository, elapsedRealtime = { 1L })

        vm.beginPhonePasswordRecovery()
        vm.verifyPhonePasswordRecovery("+639171234567", "123456")
        advanceUntilIdle()

        assertEquals(1, repository.phoneRecoveryVerifications)
        assertTrue(repository.hasPendingPasswordRecoveryMfa)
        assertEquals(PasswordRecoveryStage.MFA_REQUIRED, vm.state.value.recoveryStage)

        vm.selectRecoveryMfaFactor("factor-22222222")
        vm.completePasswordRecoveryMfa("654321")
        advanceUntilIdle()

        assertEquals(1, repository.recoveryMfaCalls)
        assertEquals("factor-22222222", repository.recoveryMfaFactorId)
        assertFalse(repository.hasPendingPasswordRecoveryMfa)
        assertEquals(PasswordRecoveryStage.SET_PASSWORD, vm.state.value.recoveryStage)
    }

    @Test
    fun phoneRecoveryRejectsMalformedSmsCodesBeforeCallingRepository() = runTest {
        val repository = FakeAuthRepository()
        val vm = AuthViewModel(repository, elapsedRealtime = { 1L })

        vm.beginPhonePasswordRecovery()
        vm.verifyPhonePasswordRecovery("+639171234567", "１２３４５６")

        assertEquals(0, repository.phoneRecoveryVerifications)
        assertNotNull(vm.state.value.recoveryError)
    }

    @Test
    fun cancelMfaLoginClearsPromptAndCallsRepository() = runTest {
        val repository = FakeAuthRepository()
        val vm = viewModel(repository)

        vm.cancelMfaLogin()

        assertEquals(1, repository.cancelCalls)
        assertFalse(vm.state.value.mfaRequired)
        assertFalse(vm.state.value.loading)
    }
}
