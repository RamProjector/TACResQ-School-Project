package com.tacresq.app.ui.requester

import org.junit.Assert.assertEquals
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
}
