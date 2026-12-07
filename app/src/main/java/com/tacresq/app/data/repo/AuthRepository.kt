package com.tacresq.app.data.repo

import com.tacresq.app.data.remote.TotpFactor

/**
 * Authentication operations consumed by the sign-in and recovery ViewModel.
 * Keeping this boundary small allows the MFA UI lifecycle to be tested without
 * constructing Android Keystore/DataStore-backed session storage.
 */
interface AuthRepository {
    val hasPendingMfaLogin: Boolean
    val pendingMfaFactors: List<TotpFactor>
    suspend fun login(email: String, password: String): Result<Unit>
    suspend fun register(name: String, email: String, phone: String, password: String): Result<Unit>
    suspend fun resendSignupConfirmation(email: String): Result<Unit>
    suspend fun completeMfaLogin(code: String, factorId: String): Result<Unit>
    fun cancelMfaLogin()
    val pendingRecoveryMfaFactors: List<TotpFactor>
    val hasPendingPasswordRecoveryMfa: Boolean
    suspend fun requestPasswordRecovery(email: String): Result<Unit>
    suspend fun verifyPasswordRecovery(tokenHash: String): Result<Boolean>
    suspend fun requestPhonePasswordRecovery(phone: String): Result<Unit>
    suspend fun verifyPhonePasswordRecovery(phone: String, code: String): Result<Boolean>
    suspend fun completePasswordRecoveryMfa(code: String, factorId: String): Result<Unit>
    fun cancelPasswordRecoveryMfa()
    suspend fun hasPasswordRecoverySession(): Boolean
    suspend fun completePasswordRecovery(password: String): Result<Unit>
    suspend fun clearPasswordRecovery()
}
