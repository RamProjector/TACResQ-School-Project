package com.tacresq.app.ui.dispatcher

import com.tacresq.app.data.model.IncidentStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DispatcherProgressActionTest {
    @Test
    fun deployedActionHasClearOperationalLabel() {
        assertEquals("Mark team deployed", dispatcherProgressActionLabel(IncidentStatus.EN_ROUTE))
    }

    @Test
    fun arrivalActionHasClearOperationalLabel() {
        assertEquals("Mark team on scene", dispatcherProgressActionLabel(IncidentStatus.ON_SCENE))
    }

    @Test
    fun transportActionHasClearOperationalLabel() {
        assertEquals("Mark transport in progress", dispatcherProgressActionLabel(IncidentStatus.TRANSPORTING))
    }

    @Test
    fun completionActionIsExplicit() {
        assertEquals("Complete incident", dispatcherProgressActionLabel(IncidentStatus.RESOLVED))
    }
}
