<?php

namespace App;

/**
 * Emergency FCM priority is reserved for new requests addressed to dispatchers and
 * assignment alerts addressed to field units. Unknown roles fail closed to normal priority.
 */
final class FcmMessagePriority
{
    public static function androidPriority(array $data): ?string
    {
        $eventType = $data['event_type'] ?? null;
        $role = $data['recipient_role'] ?? null;

        $fieldUnitAssignment = $eventType === 'incident_assigned'
            && in_array($role, ['responder', 'driver'], true);
        $newRequestForDispatcher = $eventType === 'incident_request_created'
            && $role === 'dispatcher';

        return $fieldUnitAssignment || $newRequestForDispatcher ? 'HIGH' : null;
    }
}
