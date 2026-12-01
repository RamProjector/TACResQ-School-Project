package com.tacresq.app.data.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class AttachmentIntegrityTest {
    private fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    @Test fun acceptsExactSha256() {
        val bytes = "TACResQ attachment".toByteArray()
        assertTrue(hasMatchingAttachmentSha256(bytes, digest(bytes)))
    }

    @Test fun rejectsTamperedBytesAndMalformedDigests() {
        val bytes = "TACResQ attachment".toByteArray()
        assertFalse(hasMatchingAttachmentSha256(bytes + byteArrayOf(1), digest(bytes)))
        assertFalse(hasMatchingAttachmentSha256(bytes, null))
        assertFalse(hasMatchingAttachmentSha256(bytes, "not-a-digest"))
        assertFalse(hasMatchingAttachmentSha256(bytes, "A".repeat(64)))
    }

    @Test fun rejectsOversizedPayload() {
        assertFalse(hasMatchingAttachmentSha256(ByteArray(5 * 1024 * 1024 + 1), "0".repeat(64)))
    }
}
