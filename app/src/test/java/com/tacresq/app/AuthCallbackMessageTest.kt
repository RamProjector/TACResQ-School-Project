package com.tacresq.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthCallbackMessageTest {
    @Test
    fun acceptsExactCallbackAndIgnoresTokens() {
        assertEquals(
            AuthCallbackMessage.MESSAGE,
            AuthCallbackMessage.from("tacresq://auth/callback#access_token=untrusted&token_type=bearer"),
        )
    }

    @Test
    fun recoveryCallbackExtractsOnlyOneTimeTokenHashForServerVerification() {
        assertEquals(
            "untrusted-proof-token-hash",
            AuthCallbackMessage.recoveryTokenHash("tacresq://auth/callback?type=recovery&token_hash=untrusted-proof-token-hash"),
        )
        assertNull(AuthCallbackMessage.from("tacresq://auth/callback?type=recovery&token_hash=untrusted-proof-token-hash"))
        assertNull(AuthCallbackMessage.recoveryTokenHash("tacresq://auth/callback?access_token=untrusted-token"))
        assertEquals(
            AuthCallbackMessage.MESSAGE,
            AuthCallbackMessage.from("tacresq://auth/callback?access_token=untrusted-token"),
        )
    }

    @Test
    fun emailChangeReturnProvidesVerificationRefreshGuidanceWithoutTrustingTokens() {
        assertEquals(
            AuthCallbackMessage.EMAIL_CHANGE_MESSAGE,
            AuthCallbackMessage.from("tacresq://auth/callback?type=email_change"),
        )
        assertEquals(
            AuthCallbackMessage.EMAIL_CHANGE_MESSAGE,
            AuthCallbackMessage.from("tacresq://auth/callback?type=email_change&token_hash=untrusted"),
        )
        assertEquals(
            AuthCallbackMessage.EMAIL_CHANGE_MESSAGE,
            AuthCallbackMessage.from("tacresq://auth/callback?access_token=untrusted#type=email_change"),
        )
    }

    @Test
    fun recoveryCallbackRejectsWrongTypeDuplicateOrExtraParameters() {
        assertNull(AuthCallbackMessage.recoveryTokenHash("tacresq://auth/callback?type=email&token_hash=untrusted-proof-token-hash"))
        assertNull(AuthCallbackMessage.recoveryTokenHash("tacresq://auth/callback?type=recovery&token_hash=first-proof-token-hash&token_hash=second-proof-token-hash"))
        assertNull(AuthCallbackMessage.recoveryTokenHash("tacresq://auth/callback?type=recovery&token_hash=untrusted-proof-token-hash&access_token=untrusted"))
        assertNull(AuthCallbackMessage.recoveryTokenHash("tacresq://auth/callback?type=recovery&token_hash=short"))
    }

    @Test
    fun rejectsOtherSchemesHostsAndPaths() {
        assertNull(AuthCallbackMessage.from("https://example.com/auth/callback"))
        assertNull(AuthCallbackMessage.from("tacresq://other/callback"))
        assertNull(AuthCallbackMessage.from("tacresq://auth/other"))
        assertNull(AuthCallbackMessage.from("tacresq://user@auth/callback"))
        assertNull(AuthCallbackMessage.from("tacresq://auth:123/callback"))
    }

    @Test
    fun rejectsMissingAndMalformedUris() {
        assertNull(AuthCallbackMessage.from(null))
        assertNull(AuthCallbackMessage.from(" "))
        assertNull(AuthCallbackMessage.from("tacresq://auth/callback%ZZ"))
    }
}
