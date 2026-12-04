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
    fun removingSelectedBackupKeepsPrimaryAuthenticatorAvailable() {
        val selected = selectedVerifiedTotpFactor(listOf(primary, backup), backup.id)
        assertEquals(backup, selected)

        // The refreshed server inventory contains the untouched primary factor only.
        assertEquals(primary, selectedVerifiedTotpFactor(listOf(primary), selected!!.id))
    }

    @Test
    fun pendingOrUnknownSelectionFallsBackOnlyToVerifiedFactor() {
        assertEquals(primary, selectedVerifiedTotpFactor(listOf(primary, pending), pending.id))
        assertEquals(primary, selectedVerifiedTotpFactor(listOf(primary, backup), "missing-factor"))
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
