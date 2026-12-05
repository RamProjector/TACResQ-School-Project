package com.tacresq.app.ui.responder

/**
 * Describes whether the responder's last location write is recent enough to present
 * as actively updating. The fused provider requests fixes every 12 seconds; allowing
 * five missed intervals avoids warning on ordinary scheduling jitter.
 */
internal enum class ResponderLocationDeliveryFreshness {
    WAITING,
    CURRENT,
    DELAYED,
    INVALID_TIMESTAMP,
}

internal const val RESPONDER_LOCATION_STALE_AFTER_MILLIS = 60_000L

internal fun responderLocationDeliveryFreshness(
    lastSentAtEpochMillis: Long?,
    nowEpochMillis: Long,
    staleAfterMillis: Long = RESPONDER_LOCATION_STALE_AFTER_MILLIS,
): ResponderLocationDeliveryFreshness {
    if (lastSentAtEpochMillis == null) return ResponderLocationDeliveryFreshness.WAITING
    if (staleAfterMillis < 0L || lastSentAtEpochMillis < 0L || nowEpochMillis < 0L || lastSentAtEpochMillis > nowEpochMillis) {
        return ResponderLocationDeliveryFreshness.INVALID_TIMESTAMP
    }
    return if (nowEpochMillis - lastSentAtEpochMillis > staleAfterMillis) {
        ResponderLocationDeliveryFreshness.DELAYED
    } else {
        ResponderLocationDeliveryFreshness.CURRENT
    }
}
