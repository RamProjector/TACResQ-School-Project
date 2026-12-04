<?php

namespace Tests\Unit;

use App\FcmMessagePriority;
use PHPUnit\Framework\TestCase;

final class FcmMessagePriorityTest extends TestCase
{
    public function test_responder_and_driver_assignment_alerts_are_high_priority(): void
    {
        self::assertSame('HIGH', FcmMessagePriority::androidPriority([
            'event_type' => 'incident_assigned',
            'recipient_role' => 'responder',
        ]));
        self::assertSame('HIGH', FcmMessagePriority::androidPriority([
            'event_type' => 'incident_assigned',
            'recipient_role' => 'driver',
        ]));
    }

    public function test_new_request_alerts_are_high_priority_only_for_dispatchers(): void
    {
        self::assertSame('HIGH', FcmMessagePriority::androidPriority([
            'event_type' => 'incident_request_created',
            'recipient_role' => 'dispatcher',
        ]));

        foreach (['requester', 'responder', 'driver', 'admin'] as $role) {
            self::assertNull(FcmMessagePriority::androidPriority([
                'event_type' => 'incident_request_created',
                'recipient_role' => $role,
            ]));
        }
    }

    public function test_dispatcher_admin_and_requester_assignments_use_normal_priority(): void
    {
        foreach (['dispatcher', 'admin', 'requester'] as $role) {
            self::assertNull(FcmMessagePriority::androidPriority([
                'event_type' => 'incident_assigned',
                'recipient_role' => $role,
            ]));
        }
    }

    public function test_routine_events_and_unverified_roles_use_normal_priority(): void
    {
        self::assertNull(FcmMessagePriority::androidPriority([
            'event_type' => 'incident_status_changed',
            'recipient_role' => 'responder',
        ]));
        self::assertNull(FcmMessagePriority::androidPriority([
            'event_type' => 'incident_request_created',
            'recipient_role' => 'responder',
        ]));
        self::assertNull(FcmMessagePriority::androidPriority([
            'event_type' => 'incident_assigned',
        ]));
        self::assertNull(FcmMessagePriority::androidPriority([
            'event_type' => 'incident_assigned',
            'recipient_role' => 'unknown',
        ]));
    }
}
