package com.tacresq.app.ui.requester

import org.junit.Assert.assertEquals
import org.junit.Test

class RequesterMediaSelectionTest {
    @Test
    fun galleryAndCameraUrisShareOneFiveFileLimit() {
        val existing = listOf(
            "content://capture/photo-1",
            "content://gallery/photo-2",
        )
        val incoming = listOf(
            "content://gallery/photo-2",
            "content://capture/video-3",
            "content://gallery/photo-4",
            "content://gallery/photo-5",
            "content://gallery/photo-6",
        )

        assertEquals(
            listOf(
                "content://capture/photo-1",
                "content://gallery/photo-2",
                "content://capture/video-3",
                "content://gallery/photo-4",
                "content://gallery/photo-5",
            ),
            mergeRequesterEvidenceUris(existing, incoming),
        )
    }

    @Test
    fun evidenceSelectionKeepsExistingItemsWhenPickerIsCancelled() {
        val existing = listOf("content://capture/photo-1")

        assertEquals(existing, mergeRequesterEvidenceUris(existing, emptyList()))
    }
}
