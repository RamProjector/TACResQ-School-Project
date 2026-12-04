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
private class MainDispatcherRule(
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
        override suspend fun verifyPasswordRecovery(tokenHash: String): Result<Unit> = Result.success(Unit)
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
    fun cancelMfaLoginClearsPromptAndCallsRepository() = runTest {
        val repository = FakeAuthRepository()
        val vm = viewModel(repository)

        vm.cancelMfaLogin()

        assertEquals(1, repository.cancelCalls)
        assertFalse(vm.state.value.mfaRequired)
        assertFalse(vm.state.value.loading)
    }
}
