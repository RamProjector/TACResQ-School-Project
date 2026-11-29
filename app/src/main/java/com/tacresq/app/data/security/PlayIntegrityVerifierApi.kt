package com.tacresq.app.data.security

import android.content.Context
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import com.tacresq.app.AppConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import java.util.UUID
import java.util.concurrent.TimeUnit

internal interface PlayIntegrityVerifierOperations {
    suspend fun issueChallenge(accessToken: String, deviceId: String): PlayIntegrityChallenge
    suspend fun verify(
        accessToken: String,
        challenge: PlayIntegrityChallenge,
        integrityToken: String,
    ): PlayIntegrityVerification
}

internal class PlayIntegrityVerifierApi private constructor(
    private val wire: PlayIntegrityVerifierWire,
    private val publishableKey: String,
) : PlayIntegrityVerifierOperations {
    override suspend fun issueChallenge(
        accessToken: String,
        deviceId: String,
    ): PlayIntegrityChallenge {
        require(isUuid(deviceId)) { "A canonical device identifier is required." }
        val challenge = wire.issue(
            publishableKey,
            bearer(accessToken),
            PlayIntegrityIssueRequest(deviceId = UUID.fromString(deviceId).toString()),
        )
        require(
            challenge.challengeId.let(::isUuid)
                && challenge.deviceId.equals(deviceId, ignoreCase = true)
                && challenge.deviceUid.let(::isUuid)
                && challenge.purpose == "integrity_check"
                && challenge.challenge.matches(CHALLENGE_PATTERN)
                && challenge.profileId.matches(PROFILE_ID_PATTERN)
                && challenge.expiresAt.isNotBlank()
        ) { "Device verifier returned an invalid integrity challenge." }
        return challenge
    }

    override suspend fun verify(
        accessToken: String,
        challenge: PlayIntegrityChallenge,
        integrityToken: String,
    ): PlayIntegrityVerification {
        require(challenge.purpose == "integrity_check" && challenge.challengeId.let(::isUuid)) {
            "A valid integrity challenge is required."
        }
        require(integrityToken.isNotBlank() && integrityToken.length <= MAX_TOKEN_LENGTH
            && integrityToken.none(Char::isWhitespace)) {
            "A valid Play Integrity token is required."
        }
        val result = wire.verify(
            publishableKey,
            bearer(accessToken),
            PlayIntegrityVerifyRequest(
                challengeId = challenge.challengeId,
                challenge = challenge.challenge,
                integrityToken = integrityToken,
            ),
        )
        require(
            result.deviceId.equals(challenge.deviceId, ignoreCase = true)
                && result.verdict in setOf("pass", "fail")
                && result.integrityCheckId > 0
                && result.checkedAt.isNotBlank()
        ) { "Device verifier returned an invalid integrity result." }
        return result
    }

    private fun bearer(token: String): String {
        require(token.isNotBlank() && token.length <= MAX_ACCESS_TOKEN_LENGTH
            && token.none(Char::isWhitespace)) {
            "A valid authenticated session is required."
        }
        return "Bearer $token"
    }

    companion object {
        private const val MAX_ACCESS_TOKEN_LENGTH = 8192
        private const val MAX_TOKEN_LENGTH = 16384
        private val CHALLENGE_PATTERN = Regex("^[A-Za-z0-9_-]{43}$")
        private val PROFILE_ID_PATTERN = Regex("^[1-9][0-9]{0,18}$")
        private val UUID_PATTERN = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$", RegexOption.IGNORE_CASE)

        private fun isUuid(value: String): Boolean = UUID_PATTERN.matches(value)

        fun create(): PlayIntegrityVerifierApi {
            val parsed = AppConfig.SUPABASE_URL.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Supabase URL is invalid.")
            require(parsed.encodedPath == "/" && parsed.query == null && parsed.fragment == null
                && (parsed.scheme == "https" || (parsed.scheme == "http" && parsed.host in setOf("localhost", "127.0.0.1")))) {
                "Device verifier transport requires a secure project origin."
            }
            require(AppConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) {
                "Supabase publishable key is required."
            }
            val retrofit = Retrofit.Builder()
                .baseUrl(parsed.toString().trimEnd('/') + "/")
                .client(OkHttpClient.Builder()
                    .addInterceptor(com.tacresq.app.data.remote.TraceparentInterceptor())
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .build())
                .addConverterFactory(GsonConverterFactory.create(GsonBuilder().create()))
                .build()
            return PlayIntegrityVerifierApi(
                retrofit.create(PlayIntegrityVerifierWire::class.java),
                AppConfig.SUPABASE_PUBLISHABLE_KEY,
            )
        }

        internal fun createForTesting(
            baseUrl: String,
            publishableKey: String,
            client: OkHttpClient = OkHttpClient.Builder().build(),
        ): PlayIntegrityVerifierApi {
            require(publishableKey.isNotBlank())
            val parsed = baseUrl.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Supabase URL is invalid.")
            require(parsed.encodedPath == "/" && parsed.query == null && parsed.fragment == null
                && (parsed.scheme == "https" || (parsed.scheme == "http" && parsed.host in setOf("localhost", "127.0.0.1"))))
            val retrofit = Retrofit.Builder()
                .baseUrl(parsed.toString().trimEnd('/') + "/")
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(GsonBuilder().create()))
                .build()
            return PlayIntegrityVerifierApi(
                retrofit.create(PlayIntegrityVerifierWire::class.java),
                publishableKey,
            )
        }
    }
}

private interface PlayIntegrityVerifierWire {
    @POST("functions/v1/tacresq-device-verifier")
    suspend fun issue(
        @Header("apikey") publishableKey: String,
        @Header("Authorization") authorization: String,
        @Body body: PlayIntegrityIssueRequest,
    ): PlayIntegrityChallenge

    @POST("functions/v1/tacresq-device-verifier")
    suspend fun verify(
        @Header("apikey") publishableKey: String,
        @Header("Authorization") authorization: String,
        @Body body: PlayIntegrityVerifyRequest,
    ): PlayIntegrityVerification
}

private data class PlayIntegrityIssueRequest(
    val action: String = "issue_integrity_challenge",
    val deviceId: String,
)

private data class PlayIntegrityVerifyRequest(
    val action: String = "verify_integrity",
    val challengeId: String,
    val challenge: String,
    val integrityToken: String,
)

internal data class PlayIntegrityChallenge(
    @SerializedName("challenge_id") val challengeId: String,
    val challenge: String,
    val purpose: String,
    @SerializedName("profile_id") val profileId: String,
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("device_uid") val deviceUid: String,
    @SerializedName("expires_at") val expiresAt: String,
)

internal data class PlayIntegrityVerification(
    @SerializedName("integrity_check_id") val integrityCheckId: Long,
    @SerializedName("device_id") val deviceId: String,
    val verdict: String,
    @SerializedName("checked_at") val checkedAt: String,
)

/**
 * Staged end-to-end client orchestration. This coordinator is deliberately not
 * injected into authentication, SOS, dispatch, or emergency request flows.
 */
internal class PlayIntegrityVerificationCoordinator(
    private val tokenProvider: PlayIntegrityTokenProvider,
    private val verifier: PlayIntegrityVerifierOperations,
) {
    companion object {
        fun create(context: Context, cloudProjectNumber: Long): PlayIntegrityVerificationCoordinator =
            PlayIntegrityVerificationCoordinator(
                tokenProvider = PlayIntegrityTokenProvider(context, cloudProjectNumber),
                verifier = PlayIntegrityVerifierApi.create(),
            )
    }

    suspend fun verifyCurrentDevice(
        accessToken: String,
        deviceId: String,
    ): PlayIntegrityVerification {
        val challenge = verifier.issueChallenge(accessToken, deviceId)
        val requestHash = PlayIntegrityTokenProvider.buildRequestHash(
            challengeId = challenge.challengeId,
            challenge = challenge.challenge,
            profileId = challenge.profileId,
            authSessionId = sessionIdFromAccessToken(accessToken),
            deviceUid = challenge.deviceUid,
        )
        val integrityToken = tokenProvider.requestToken(requestHash)
        return verifier.verify(accessToken, challenge, integrityToken).also { result ->
            check(result.deviceId.equals(deviceId, ignoreCase = true)) {
                "Play Integrity result did not match the requested device."
            }
        }
    }

    private fun sessionIdFromAccessToken(accessToken: String): String {
        require(accessToken.isNotBlank() && accessToken.length <= 8192 && accessToken.none(Char::isWhitespace)) {
            "A valid authenticated access token is required."
        }
        val parts = accessToken.split('.')
        require(parts.size == 3) { "Authenticated access token is malformed." }
        val payload = try {
            android.util.Base64.decode(
                parts[1].replace('-', '+').replace('_', '/').padEnd(
                    parts[1].length + (4 - parts[1].length % 4) % 4,
                    '=',
                ),
                android.util.Base64.DEFAULT,
            )
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Authenticated access token payload is malformed.")
        }
        val claims = try {
            org.json.JSONObject(String(payload, Charsets.UTF_8))
        } catch (_: org.json.JSONException) {
            throw IllegalArgumentException("Authenticated access token claims are malformed.")
        }
        val sessionId = claims.optString("session_id", "")
        require(sessionId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))) {
            "Authenticated access token does not contain a valid session identifier."
        }
        return sessionId.lowercase()
    }
}
