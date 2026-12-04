package com.tacresq.app.data.repo

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SessionPublicationGateTest {

    @Test
    fun signOutWaitsForInFlightPublicationAndClearsAfterward() = runBlocking {
        val tokenHolder = TokenHolder()
        tokenHolder.value = "old-session-token"
        val gate = SessionPublicationGate(tokenHolder)
        val revision = gate.currentRevision()
        val publicationEntered = CompletableDeferred<Unit>()
        val allowPublication = CompletableDeferred<Unit>()
        val signOutAttempted = CompletableDeferred<Unit>()
        val signOutFinished = CompletableDeferred<Unit>()

        val publication = launch {
            gate.publishIfCurrent(revision) {
                publicationEntered.complete(Unit)
                allowPublication.await()
                tokenHolder.value = "old-session-token"
            }
        }
        publicationEntered.await()

        val signOut = launch {
            signOutAttempted.complete(Unit)
            gate.transition {
                tokenHolder.value = null
                signOutFinished.complete(Unit)
            }
        }
        signOutAttempted.await()
        yield()
        assertFalse("Sign-out must wait for the in-flight publication lock.", signOutFinished.isCompleted)

        allowPublication.complete(Unit)
        publication.join()
        signOut.join()
        assertNull("The old bearer token must be cleared after sign-out.", tokenHolder.value)
    }

    @Test
    fun stalePublicationIsRejectedAfterSignOut() = runBlocking {
        val tokenHolder = TokenHolder()
        tokenHolder.value = "old-session-token"
        val gate = SessionPublicationGate(tokenHolder)
        val staleRevision = gate.currentRevision()

        gate.transition { tokenHolder.value = null }
        val publication = async {
            gate.publishIfCurrent(staleRevision) {
                tokenHolder.value = "stale-token"
            }
        }

        assertNull("A publication from an older revision must be rejected.", publication.await())
        assertNull(tokenHolder.value)
    }
}
