package com.tacresq.app.data.repo

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes token publication with session transitions.
 *
 * A revision check performed before an asynchronous state-flow publication is not
 * sufficient: sign-out can happen between the check and the token write. This gate
 * keeps the check/action pair and every transition under the same mutex.
 */
internal class SessionPublicationGate(
    private val tokenHolder: TokenHolder,
) {
    private val mutex = Mutex()
    private var revision: Long = 0L

    suspend fun currentRevision(): Long = mutex.withLock { revision }

    suspend fun <T> publishIfCurrent(
        expectedRevision: Long,
        action: suspend () -> T,
    ): T? {
        mutex.lock()
        try {
            if (revision != expectedRevision) return null
            return action()
        } finally {
            mutex.unlock()
        }
    }

    suspend fun <T> transition(action: suspend () -> T): T {
        mutex.lock()
        try {
            revision += 1L
            return action()
        } finally {
            mutex.unlock()
        }
    }

    suspend fun <T> transitionIfCurrent(
        expectedRevision: Long,
        action: suspend () -> T,
    ): T? {
        mutex.lock()
        try {
            if (revision != expectedRevision) return null
            revision += 1L
            return action()
        } finally {
            mutex.unlock()
        }
    }
}
