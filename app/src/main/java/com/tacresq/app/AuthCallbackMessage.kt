package com.tacresq.app

import java.net.URI
import java.net.URISyntaxException

/**
 * Recognizes only TACResQ's exact auth-return URI. Deep links can be invoked by
 * other apps, so this never treats a callback as proof of authentication and
 * never reads access tokens from query parameters or fragments.
 */
internal object AuthCallbackMessage {
    const val MESSAGE =
        "TACResQ received the return link. For your safety, sign in with your email and password. If sign-in fails, reopen the confirmation email or request a new confirmation link."
    const val EMAIL_CHANGE_MESSAGE =
        "TACResQ received the email-change return link. Open Account and refresh to check the email address confirmed by Supabase."

    fun recoveryTokenHash(rawUri: String?): String? {
        val uri = parseExpectedCallback(rawUri) ?: return null
        if (uri.rawFragment != null) return null
        val pairs = uri.rawQuery?.split('&') ?: return null
        val values = linkedMapOf<String, String>()
        try {
            for (pair in pairs) {
                val separator = pair.indexOf('=')
                if (separator <= 0) return null
                val key = java.net.URLDecoder.decode(pair.substring(0, separator), Charsets.UTF_8.name())
                val value = java.net.URLDecoder.decode(pair.substring(separator + 1), Charsets.UTF_8.name())
                if (values.put(key, value) != null) return null
            }
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (values.keys != setOf("type", "token_hash") || values["type"] != "recovery") return null
        val tokenHash = values["token_hash"] ?: return null
        return tokenHash.takeIf {
            it.matches(Regex("^[A-Za-z0-9_-]{16,2048}$"))
        }
    }

    fun from(rawUri: String?): String? {
        if (rawUri.isNullOrBlank()) return null
        if (parseExpectedCallback(rawUri) == null) return null
        if (recoveryTokenHash(rawUri) != null) return null
        if (isEmailChangeReturn(rawUri)) return EMAIL_CHANGE_MESSAGE
        return MESSAGE
    }

    /**
     * The URI is never treated as proof of email verification. It only selects
     * safe guidance; the Account screen must confirm the result from Supabase.
     */
    private fun isEmailChangeReturn(rawUri: String?): Boolean {
        val uri = parseExpectedCallback(rawUri) ?: return false
        val parameterSets = listOfNotNull(uri.rawQuery, uri.rawFragment)
        if (parameterSets.isEmpty()) return false
        return try {
            parameterSets.flatMap { it.split('&') }.mapNotNull { pair ->
                val separator = pair.indexOf('=')
                if (separator <= 0) return@mapNotNull null
                val key = java.net.URLDecoder.decode(pair.substring(0, separator), Charsets.UTF_8.name())
                val value = java.net.URLDecoder.decode(pair.substring(separator + 1), Charsets.UTF_8.name())
                key to value
            }.filter { it.first == "type" }.singleOrNull()?.second == "email_change"
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun parseExpectedCallback(rawUri: String?): URI? {
        if (rawUri.isNullOrBlank()) return null
        val uri = try {
            URI(rawUri)
        } catch (_: URISyntaxException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        val expected =
            uri.scheme.equals("tacresq", ignoreCase = true) &&
                uri.host.equals("auth", ignoreCase = true) &&
                uri.rawPath == "/callback" &&
                uri.rawUserInfo == null &&
                uri.port == -1
        return uri.takeIf { expected }
    }
}
