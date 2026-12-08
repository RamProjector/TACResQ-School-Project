package com.tacresq.app.ui.dispatcher

import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.User
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DispatcherAssignmentSearchTest {
    private val responder = User(
        id = 17L,
        name = "Alex Rivera",
        email = "alex@example.test",
        phone = "09981234567",
        role = Role.RESPONDER,
    )

    @Test
    fun searchMatchesResponderNameRoleAndContact() {
        assertTrue(matchesAssignmentResponderSearch(responder, "alex"))
        assertTrue(matchesAssignmentResponderSearch(responder, "FIELD RESPONDER"))
        assertTrue(matchesAssignmentResponderSearch(responder, "09981234567"))
    }

    @Test
    fun searchTrimsWhitespaceAndIgnoresCase() {
        assertTrue(matchesAssignmentResponderSearch(responder, "  aLeX  "))
    }

    @Test
    fun blankSearchKeepsAllAvailableRespondersVisible() {
        assertTrue(matchesAssignmentResponderSearch(responder, "   "))
    }

    @Test
    fun unrelatedSearchDoesNotMatchResponder() {
        assertFalse(matchesAssignmentResponderSearch(responder, "not this responder"))
    }
}
