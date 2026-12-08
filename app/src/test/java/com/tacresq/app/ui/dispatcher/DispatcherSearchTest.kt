package com.tacresq.app.ui.dispatcher

import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.User
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DispatcherSearchTest {
    private val incident = Incident(
        id = 41L,
        type = IncidentType.MEDICAL,
        description = "Chest pain reported near the public market",
        status = IncidentStatus.PENDING,
        requesterName = "Maria Santos",
        requesterPhone = "09171234567",
        locationNotes = "Near city hall entrance",
        incidentReference = "TRQ-AB12CD34-EF56AB78",
    )

    @Test
    fun incidentSearchMatchesPublicReferenceRequesterAndReportDetails() {
        assertTrue(matchesDispatcherSearch(incident, "trq-ab12cd34"))
        assertTrue(matchesDispatcherSearch(incident, "maria santos"))
        assertTrue(matchesDispatcherSearch(incident, "CHEST PAIN"))
        assertTrue(matchesDispatcherSearch(incident, "city hall"))
        assertTrue(matchesDispatcherSearch(incident, "09171234567"))
    }

    @Test
    fun incidentSearchTrimsWhitespaceAndDoesNotMatchUnrelatedText() {
        assertTrue(matchesDispatcherSearch(incident, "  maria  "))
        assertFalse(matchesDispatcherSearch(incident, "unrelated incident"))
    }

    @Test
    fun blankIncidentSearchKeepsEveryIncidentVisible() {
        assertTrue(matchesDispatcherSearch(incident, "   "))
    }

    @Test
    fun fieldUnitSearchMatchesNameRolePhoneAndDutyStatus() {
        val unit = User(
            id = 9L,
            name = "Alex Rivera",
            email = "alex@example.test",
            phone = "09981234567",
            role = Role.RESPONDER,
            dutyStatus = DutyStatus.AVAILABLE,
        )
        assertTrue(matchesDispatcherUnitSearch(unit, "alex"))
        assertTrue(matchesDispatcherUnitSearch(unit, "RESPONDER"))
        assertTrue(matchesDispatcherUnitSearch(unit, "09981234567"))
        assertTrue(matchesDispatcherUnitSearch(unit, "available"))
        assertFalse(matchesDispatcherUnitSearch(unit, "not this unit"))
    }

    @Test
    fun blankFieldUnitSearchKeepsEveryUnitVisible() {
        val unit = User(9L, "Alex Rivera", "alex@example.test", role = Role.RESPONDER)
        assertTrue(matchesDispatcherUnitSearch(unit, ""))
    }
}
