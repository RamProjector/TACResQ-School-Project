<?php

namespace App;

/**
 * Emergency FCM priority is reserved for assignment alerts addressed to field units.
 * Unknown or unverified recipient roles deliberately fall back to FCM's normal priority.
 */
final class FcmMessagePriority
{
    public static function androidPriority(array $data): ?string
    {
        if (($data['event_type'] ?? null) !== 'incident_assigned') {
            return null;
        }

        return in_array($data['recipient_role'] ?? null, ['responder', 'driver'], true)
            ? 'HIGH'
            : null;
    }
}
