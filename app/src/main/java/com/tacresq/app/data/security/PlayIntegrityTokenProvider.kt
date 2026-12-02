package com.tacresq.app.data.security

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import com.google.android.play.core.integrity.model.StandardIntegrityErrorCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Android client for Play Integrity Standard API.
 *
 * This class only obtains an opaque provider token. The token is never parsed
 * on-device and the returned verdict must come from the trusted Edge verifier.
 * Callers must keep this staged until the hosted verifier and security review
 * gates are approved; it is not connected to SOS, dispatch, or login.
 */
internal class PlayIntegrityTokenProvider(
    context: Context,
    private val cloudProjectNumber: Long,
) {
    private val manager = IntegrityManagerFactory.createStandard(context.applicationContext)
    private val prepareMutex = Mutex()

    @Volatile
    private var tokenProvider: StandardIntegrityManager.StandardIntegrityTokenProvider? = null

    init {
        require(cloudProjectNumber > 0) { "A valid Play Integrity Cloud project number is required." }
    }

    suspend fun requestToken(requestHash: String): String {
        require(requestHash.matches(REQUEST_HASH_PATTERN)) {
            "Play Integrity request hash must be a lowercase SHA-256 digest."
        }
        val prepared = tokenProvider ?: prepareMutex.withLock {
            tokenProvider ?: manager.prepareIntegrityToken(
                StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
                    .setCloudProjectNumber(cloudProjectNumber)
                    .build(),
            ).await().also { tokenProvider = it }
        }
        return try {
            prepared.request(tokenRequest(requestHash)).await().token().also(::requireToken)
        } catch (error: ApiException) {
            if (error.statusCode != StandardIntegrityErrorCode.INTEGRITY_TOKEN_PROVIDER_INVALID) {
                throw error
            }
            // Google explicitly requires a fresh provider when the cached one expires.
            val refreshed = prepareMutex.withLock {
                manager.prepareIntegrityToken(
                    StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
                        .setCloudProjectNumber(cloudProjectNumber)
                        .build(),
                ).await().also { tokenProvider = it }
            }
            refreshed.request(tokenRequest(requestHash)).await().token().also(::requireToken)
        }
    }

    private fun tokenRequest(requestHash: String) =
        StandardIntegrityManager.StandardIntegrityTokenRequest.builder()
            .setRequestHash(requestHash)
            .build()

    private fun requireToken(token: String) {
        check(token.isNotBlank()) { "Play Integrity returned an empty token." }
    }

    companion object {
        private val REQUEST_HASH_PATTERN = Regex("^[a-f0-9]{64}$")

        /** Must remain byte-for-byte compatible with the Edge verifier and SQL routine. */
        fun buildRequestHash(
            challengeId: String,
            challenge: String,
            profileId: String,
            authSessionId: String,
            deviceUid: String,
        ): String {
            require(isCanonicalUuid(challengeId) && isCanonicalUuid(authSessionId)
                && isCanonicalUuid(deviceUid)) {
                "Play Integrity challenge identifiers must be canonical UUIDs."
            }
            require(profileId.matches(Regex("^[1-9][0-9]{0,18}$"))) {
                "Play Integrity profile identifier is invalid."
            }
            require(challenge.matches(Regex("^[A-Za-z0-9_-]{43}$"))) {
                "Play Integrity challenge encoding is invalid."
            }
            val canonical = listOf(
                "TACRESQ-PLAY-INTEGRITY",
                "v1",
                challengeId.lowercase(Locale.ROOT),
                challenge,
                profileId,
                authSessionId.lowercase(Locale.ROOT),
                deviceUid.lowercase(Locale.ROOT),
            ).joinToString("\n")
            return MessageDigest.getInstance("SHA-256")
                .digest(canonical.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and 0xff) }
        }

        private fun isCanonicalUuid(value: String): Boolean = try {
            UUID.fromString(value).toString() == value.lowercase(Locale.ROOT)
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
