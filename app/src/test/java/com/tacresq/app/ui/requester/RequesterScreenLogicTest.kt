package com.tacresq.app.ui.requester

import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import com.tacresq.app.ui.common.hasValidIncidentLocationPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequesterScreenLogicTest {
    @Test
    fun gpsPinRequiresValidCoordinatesTimestampAndAllowsMissingAccuracy() {
        val valid = incident(20L, "2026-12-09T00:00:00Z").copy(
            latitude = 11.2445,
            longitude = 125.0032,
            accuracyM = 18f,
            locationRecordedAt = "2026-12-09T00:00:00Z",
            locationSource = "gps",
        )
        assertTrue(hasValidIncidentLocationPin(valid))
        assertTrue(hasValidIncidentLocationPin(valid.copy(accuracyM = null)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(locationRecordedAt = null)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(accuracyM = Float.NaN)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(accuracyM = -1f)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(accuracyM = 100001f)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(latitude = 91.0)))
    }

    @Test
    fun manualPinRequiresTimestampAndMustNotClaimGpsAccuracy() {
        val valid = incident(21L, "2026-12-09T00:00:00Z").copy(
            latitude = 11.2445,
            longitude = 125.0032,
            accuracyM = null,
            locationRecordedAt = "2026-12-09T00:00:00Z",
            locationSource = "manual",
        )
        assertTrue(hasValidIncidentLocationPin(valid))
        assertFalse(hasValidIncidentLocationPin(valid.copy(locationRecordedAt = null)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(accuracyM = 10f)))
        assertFalse(hasValidIncidentLocationPin(valid.copy(locationSource = "none")))
    }

    @Test
    fun activeRequesterRequestIsNotDuplicatedInHomeHistory() {
        val incidents = listOf(
            incident(id = 10L, createdAt = "2026-12-01T00:00:00Z"),
            incident(id = 11L, createdAt = "2026-12-02T00:00:00Z"),
            incident(id = 12L, createdAt = "2026-12-03T00:00:00Z"),
        )
        assertEquals(listOf(10L, 11L), requesterHistoryIncidents(incidents, 12L).map { it.id })
    }

    @Test
    fun requesterSequenceIsStableChronologicalAndSeparateFromPublicReference() {
        val incidents = listOf(
            incident(id = 12L, createdAt = "2026-12-03T00:00:00Z"),
            incident(id = 10L, createdAt = "2026-12-01T00:00:00Z"),
            incident(id = 11L, createdAt = "2026-12-02T00:00:00Z"),
        )
        assertEquals(1, requesterSequenceNumber(10L, incidents))
        assertEquals(2, requesterSequenceNumber(11L, incidents))
        assertEquals(3, requesterSequenceNumber(12L, incidents))
        assertEquals(0, requesterSequenceNumber(99L, incidents))
    }

    @Test
    fun landmarkNoteNeverSatisfiesRequiredIncidentLocationPin() {
        assertEquals(
            "Capture a fresh device location or choose the incident location on the map. A landmark or access note is optional and cannot replace the location pin.",
            requesterLocationRequirementError(hasFreshPin = false),
        )
        assertEquals(null, requesterLocationRequirementError(hasFreshPin = true))
    }

    @Test
    fun mapPinCannotBeConfirmedUntilMapDataIsRenderedAndFallbackWasMoved() {
        assertFalse(canConfirmRequesterMapLocation(true, false, false, false, true))
        assertFalse(canConfirmRequesterMapLocation(true, true, true, false, true))
        assertFalse(canConfirmRequesterMapLocation(true, true, false, true, false))
        assertTrue(canConfirmRequesterMapLocation(true, true, false, true, true))
    }

    @Test
    fun requesterNumbersAreScopedToItsHistoryAndKeepGlobalReference() {
        val incidents = listOf(
            incident(42L, "2026-03-05T10:00:00Z").copy(incidentReference = "TRQ-0000002A-0000002A"),
            incident(9L, "2026-01-01T10:00:00Z").copy(incidentReference = "TRQ-00000009-00000009"),
            incident(23L, "2026-02-01T10:00:00Z").copy(incidentReference = "TRQ-00000017-00000017"),
        )

        assertEquals(1, requesterSequenceNumber(9L, incidents))
        assertEquals(2, requesterSequenceNumber(23L, incidents))
        assertEquals(3, requesterSequenceNumber(42L, incidents))
        assertEquals("Incident TRQ-0000002A-0000002A", requesterRequestLabel(42L, incidents))
        assertEquals("Your request #3 · reference #TRQ-0000002A-0000002A", requesterHistoryLabel(42L, incidents))
        assertEquals("Incident number syncing", requesterRequestLabel(100L, incidents))
    }

    @Test
    fun acceptedEditMatchesCanonicalBlankTextAndTinyCoordinateRoundTrip() {
        val returned = incident(8L, "2026-01-01T10:00:00Z").copy(
            description = null,
            locationNotes = null,
            latitude = 11.2443004,
            longitude = 125.0030003,
            locationSource = "manual",
        )

        assertTrue(
            requesterEditResponseMatches(
                updated = returned,
                type = IncidentType.MEDICAL,
                description = "   ",
                locationNotes = "",
                latitude = 11.2443,
                longitude = 125.003,
                locationSource = "manual",
            ),
        )
    }

    @Test
    fun acceptedEditStillFlagsMeaningfulDifferenceOrMissingPin() {
        val returned = incident(8L, "2026-01-01T10:00:00Z").copy(
            latitude = 11.25,
            longitude = 125.003,
            locationSource = "manual",
        )

        assertFalse(
            requesterEditResponseMatches(
                updated = returned,
                type = IncidentType.MEDICAL,
                description = "",
                locationNotes = "",
                latitude = 11.2443,
                longitude = 125.003,
                locationSource = "manual",
            ),
        )
        assertFalse(
            requesterEditResponseMatches(
                updated = returned,
                type = IncidentType.MEDICAL,
                description = "",
                locationNotes = "",
                latitude = null,
                longitude = null,
                locationSource = "none",
            ),
        )
    }

    private fun incident(id: Long, createdAt: String) = Incident(
        id = id,
        type = IncidentType.MEDICAL,
        status = IncidentStatus.PENDING,
        createdAt = createdAt,
    )
}
