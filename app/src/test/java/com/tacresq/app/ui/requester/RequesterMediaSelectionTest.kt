package com.tacresq.app.ui.requester

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import okio.Buffer
import java.io.File
import java.io.IOException
import org.junit.Test

class RequesterMediaSelectionTest {
    @Test
    fun capturedEvidenceIsMergedWithoutDuplicatesAndCappedAtFive() {
        val merged = mergeRequesterEvidenceUris(
            existing = listOf("content://capture/one", "content://capture/two"),
            incoming = listOf("content://capture/two", "content://capture/three", "content://capture/four", "content://capture/five", "content://capture/six"),
        )
        assertEquals(
            listOf("content://capture/one", "content://capture/two", "content://capture/three", "content://capture/four", "content://capture/five"),
            merged,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun evidenceMergeRejectsInvalidLimit() {
        mergeRequesterEvidenceUris(emptyList(), listOf("content://capture/one"), maxFiles = 0)
    }

    @Test
    fun retryRequestBodyStreamsTheExactPersistedCameraFile() {
        val file = File.createTempFile("tacresq-evidence-test-", ".mp4")
        try {
            val expected = ByteArray(64 * 1024) { (it % 251).toByte() }
            file.writeBytes(expected)
            val media = PendingRequesterMedia(
                clientUploadId = "b6edc5b1-9b82-4c0a-8b4a-b5f2d96b2c8f",
                displayName = "camera-video.mp4",
                mimeType = "video/mp4",
                sizeBytes = expected.size.toLong(),
                filePath = file.absolutePath,
            )
            val sink = Buffer()
            val body = media.requestBody()
            body.writeTo(sink)

            assertEquals(expected.size.toLong(), body.contentLength())
            assertArrayEquals(expected, sink.readByteArray())
        } finally {
            file.delete()
        }
    }

    @Test(expected = IOException::class)
    fun retryRequestBodyRejectsChangedOrMissingCameraFile() {
        val file = File.createTempFile("tacresq-evidence-test-", ".jpg")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            val media = PendingRequesterMedia(
                clientUploadId = "8b4edbb4-3d0c-4d0a-9f9b-5bfb87c9b9e1",
                displayName = "camera-photo.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 4L,
                filePath = file.absolutePath,
            )
            media.requestBody().writeTo(Buffer())
        } finally {
            file.delete()
        }
    }
}
