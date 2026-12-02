package com.tacresq.app.data.remote

import java.security.MessageDigest

internal fun hasMatchingAttachmentSha256(bytes: ByteArray, expected: String?): Boolean {
    if (bytes.size > 5 * 1024 * 1024) return false
    if (expected == null || !expected.matches(Regex("^[0-9a-f]{64}$"))) return false
    val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    return MessageDigest.isEqual(
        actual.toByteArray(Charsets.US_ASCII),
        expected.toByteArray(Charsets.US_ASCII),
    )
}
