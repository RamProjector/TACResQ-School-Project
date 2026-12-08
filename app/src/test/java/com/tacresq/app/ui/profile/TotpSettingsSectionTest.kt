package com.tacresq.app.ui.profile

import com.tacresq.app.data.remote.TotpFactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TotpSettingsSectionTest {
    private val primary = TotpFactor("factor-primary1", "verified", "totp", "Primary")
    private val backup = TotpFactor("factor-backup1", "verified", "totp", "Backup")
    private val pending = TotpFactor("factor-pending1", "unverified", "totp", "Pending")

    @Test
    fun selectedBackupFactorIsReturnedWithoutChangingPrimaryFactor() {
        val selected = selectedVerifiedTotpFactor(listOf(primary, backup), backup.id)

        assertEquals(backup, selected)
        assertEquals(primary, selectedVerifiedTotpFactor(listOf(primary, backup), primary.id))
    }

    @Test
    fun removingSelectedBackupResetsSelectionToRemainingVerifiedAuthenticator() {
        val selected = selectedVerifiedTotpFactor(listOf(primary, backup), backup.id)
        assertEquals(backup, selected)

        // After successful removal the UI clears the old selection before refreshing.
        assertEquals(primary, selectedVerifiedTotpFactor(listOf(primary), null))
    }

    @Test
    fun staleOrPendingSelectionNeverFallsBackToAnotherAuthenticator() {
        assertNull(selectedVerifiedTotpFactor(listOf(primary, pending), pending.id))
        assertNull(selectedVerifiedTotpFactor(listOf(primary, backup), "missing-factor"))
        assertNull(selectedVerifiedTotpFactor(listOf(primary, backup), null))
    }

    @Test
    fun multipleVerifiedFactorsRequireAnExplicitSelection() {
        assertNull(selectedVerifiedTotpFactor(listOf(primary, backup), null))
        assertEquals(backup, selectedVerifiedTotpFactor(listOf(primary, backup), backup.id))
    }

    @Test
    fun oneVerifiedFactorCanStillBeManagedWithoutAnExtraSelectionStep() {
        assertEquals(primary, selectedVerifiedTotpFactor(listOf(primary), null))
    }

    @Test
    fun noVerifiedFactorReturnsNullEvenWhenPendingFactorExists() {
        assertNull(selectedVerifiedTotpFactor(listOf(pending), pending.id))
    }

    @Test
    fun cancellingPendingFactorPreservesExistingVerifiedAuthenticator() {
        val mixedFactors = listOf(primary, pending)

        val factorToCancel = pendingTotpFactorToCancel(mixedFactors, pending.id)

        assertEquals(pending, factorToCancel)
        val remainingFactors = mixedFactors.filterNot { it.id == factorToCancel?.id }
        assertEquals(listOf(primary), remainingFactors)
        assertEquals(primary, selectedVerifiedTotpFactor(remainingFactors, primary.id))
    }

    @Test
    fun verifiedFactorCannotBeSelectedForPendingCancellation() {
        assertNull(pendingTotpFactorToCancel(listOf(primary, pending), primary.id))
    }
}
