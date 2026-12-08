package com.tacresq.app.ui.responder

import com.tacresq.app.data.model.DutyStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponderClaimableEmptyStateTest {
    @Test
    fun showsEmptyStateOnlyAfterSuccessfulAvailableQueueRefresh() {
        assertTrue(
            shouldShowResponderClaimableEmptyState(
                dutyStatus = DutyStatus.AVAILABLE,
                loading = false,
                claimableError = null,
                claimableCount = 0,
                activeCount = 0,
            ),
        )
    }

    @Test
    fun hidesEmptyStateWhileLoadingOrRefreshing() {
        assertFalse(
            shouldShowResponderClaimableEmptyState(
                DutyStatus.AVAILABLE, loading = true, claimableError = null,
                claimableCount = 0, activeCount = 0,
            ),
        )
    }

    @Test
    fun hidesEmptyStateWhenQueueCouldNotBeLoaded() {
        assertFalse(
            shouldShowResponderClaimableEmptyState(
                DutyStatus.AVAILABLE, loading = false, claimableError = "Network unavailable",
                claimableCount = 0, activeCount = 0,
            ),
        )
    }

    @Test
    fun hidesEmptyStateWhenClaimsOrActiveResponsesExist() {
        assertFalse(
            shouldShowResponderClaimableEmptyState(
                DutyStatus.AVAILABLE, loading = false, claimableError = null,
                claimableCount = 2, activeCount = 0,
            ),
        )
        assertFalse(
            shouldShowResponderClaimableEmptyState(
                DutyStatus.AVAILABLE, loading = false, claimableError = null,
                claimableCount = 0, activeCount = 1,
            ),
        )
    }

    @Test
    fun hidesEmptyStateWhenOffDuty() {
        assertFalse(
            shouldShowResponderClaimableEmptyState(
                DutyStatus.OFF_DUTY, loading = false, claimableError = null,
                claimableCount = 0, activeCount = 0,
            ),
        )
    }
}
