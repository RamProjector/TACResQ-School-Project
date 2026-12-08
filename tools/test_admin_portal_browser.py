#!/usr/bin/env python3
"""Real-browser smoke tests for the TACResQ React Admin portal.

All Supabase requests are intercepted and answered with deterministic fixtures.
No production credentials, database writes, or live user data are used.
"""
from __future__ import annotations

import base64
import json
import os
import re
import signal
import socket
import subprocess
import sys
import time
from datetime import datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo
from typing import Any

from playwright.sync_api import Browser, Page, Route, expect, sync_playwright

ROOT = Path(__file__).resolve().parents[1]
WEB = ROOT / "backend" / "web"
HOST = "127.0.0.1"
PORT = 4173
BASE_URL = f"http://{HOST}:{PORT}/admin/"
SUPABASE_URL = "https://tacresq-browser-test.invalid"
PUBLISHABLE_KEY = "sb_publishable_browser_test_only"

def capture_admin_screen(page: Page, name: str) -> None:
    """Save deterministic Admin screen captures when CI provides an output directory."""
    output_dir = os.environ.get("TACRESQ_ADMIN_SCREENSHOT_DIR")
    if not output_dir:
        return
    destination = Path(output_dir)
    destination.mkdir(parents=True, exist_ok=True)
    page.screenshot(
        path=str(destination / f"{name}.png"),
        full_page=True,
        animations="disabled",
    )



def fixture_session(aal: str = "aal1") -> dict[str, Any]:
    now = int(time.time())
    user_id = "00000000-0000-4000-8000-000000000001"
    header = base64.urlsafe_b64encode(b'{"alg":"HS256","typ":"JWT"}').rstrip(b"=").decode()
    claims = {
        "aud": "authenticated",
        "exp": now + 3600,
        "iat": now,
        "sub": user_id,
        "role": "authenticated",
        "aal": aal,
        "amr": [{"method": "password", "timestamp": now}] + ([{"method": "totp", "timestamp": now}] if aal == "aal2" else []),
    }
    payload = base64.urlsafe_b64encode(json.dumps(claims).encode()).rstrip(b"=").decode()
    # Supabase's client decodes the JWT claims locally; no signature is trusted
    # or sent to a live Auth service in these intercepted browser tests.
    access_token = f"{header}.{payload}.dGVzdC1zaWduYXR1cmU"
    return {
        "access_token": access_token,
        "token_type": "bearer",
        "expires_in": 3600,
        "expires_at": now + 3600,
        "refresh_token": "browser-test-refresh-token",
        "user": {
            "id": user_id,
            "aud": "authenticated",
            "role": "authenticated",
            "email": "admin@example.test",
            "app_metadata": {"provider": "email", "providers": ["email"]},
            "user_metadata": {},
            "factors": [{
                "id": "11111111-2222-4333-8444-555555555555",
                "friendly_name": "Test authenticator",
                "factor_type": "totp",
                "status": "verified",
                "created_at": "2026-01-01T00:00:00.000Z",
                "updated_at": "2026-01-01T00:00:00.000Z",
            }, {
                "id": "22222222-3333-4444-8555-666666666666",
                "friendly_name": "Browser test passkey",
                "factor_type": "webauthn",
                "status": "verified",
                "created_at": "2026-02-01T00:00:00.000Z",
                "updated_at": "2026-02-01T00:00:00.000Z",
                "last_challenged_at": "2026-02-01T00:00:00.000Z",
            }],
            "created_at": "2026-01-01T00:00:00.000Z",
        },
    }


def profile_for(role: str) -> dict[str, Any]:
    return {
        "id": 1001,
        "name": "Browser Test Account",
        "email": "admin@example.test",
        "phone": None,
        "role": role,
        "duty_status": None,
    }


def fulfill_json(route: Route, payload: Any, *, status: int = 200) -> None:
    route.fulfill(
        status=status,
        content_type="application/json",
        headers={"Access-Control-Allow-Origin": "http://127.0.0.1:4173"},
        body=json.dumps(payload),
    )


def mock_supabase(page: Page, *, login: str, role: str | None = None, aal: str = "aal1", totp_enabled: bool = True) -> None:
    """Intercept only the known Auth/RPC endpoints used by this flow."""
    managed_lifecycle_events: list[dict[str, Any]] = []
    device_event_history_calls = 0
    global_device_event_calls = 0

    def current_session() -> dict[str, Any]:
        session = fixture_session(aal)
        if not totp_enabled:
            session["user"]["factors"] = [factor for factor in session["user"]["factors"] if factor["factor_type"] != "totp"]
        return session
    managed_device: dict[str, Any] = {
        "device_id": "11111111-2222-4333-8444-555555555555",
        "profile_id": 1003,
        "account_name": "Device Owner",
        "account_email": "device-owner@example.test",
        "account_role": "requester",
        "device_name": "Test Android Device",
        "platform": "android",
        "device_model": "Pixel",
        "app_version": "1.0.0",
        "key_algorithm": "ES256",
        "trust_status": "active",
        "registered_at": "2026-11-28T10:00:00.000Z",
        "last_seen_at": None,
        "last_verified_at": None,
        "revoked_at": None,
        "revoked_reason": None,
        "associated_session_records": 1,
        "last_security_event_at": None,
    }
    managed_user: dict[str, Any] = {
        "id": 1002,
        "name": "Test Requester",
        "email": "requester@example.test",
        "role": "requester",
        "duty_status": None,
        "account_status": "active",
        "created_at": "2026-10-01T00:00:00.000Z",
    }
    deletion_requests: list[dict[str, Any]] = [{
        "request_id": "33333333-4444-4555-8666-777777777777",
        "profile_id": 1002,
        "requester_name": "Test Requester",
        "status": "requested",
        "reason": "I no longer need the account.",
        "requested_at": "2026-12-08T00:00:00+00:00",
        "reviewed_at": None,
        "reviewed_by": None,
        "review_note": None,
        "completed_at": None,
        "event_history": [{
            "action": "request_submitted",
            "actor_profile_id": 1002,
            "previous_status": None,
            "new_status": "requested",
            "note": "I no longer need the account.",
            "created_at": "2026-12-08T00:00:00+00:00",
        }],
    }]
    self_deletion_request: dict[str, Any] | None = None

    notification_fixtures: list[dict[str, Any]] = [
        {
            "id": 41,
            "incident_id": 100,
            "event_type": "incident_assigned",
            "title": "Incident assigned",
            "body": "An incident was assigned to your response team.",
            "created_at": "2026-11-29T10:00:00+08:00",
            "read_at": None,
        },
        {
            "id": 40,
            "incident_id": 99,
            "event_type": "incident_status_changed",
            "title": "Incident status updated",
            "body": "The incident status changed.",
            "created_at": "2026-11-29T09:00:00+08:00",
            "read_at": "2026-11-29T09:05:00+08:00",
        },
    ]

    def handle(route: Route) -> None:
        nonlocal device_event_history_calls, global_device_event_calls, self_deletion_request
        request = route.request
        url = request.url
        if request.method == "OPTIONS":
            route.fulfill(
                status=204,
                headers={
                    "Access-Control-Allow-Origin": "http://127.0.0.1:4173",
                    "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
                    "Access-Control-Allow-Headers": "apikey,authorization,content-type,x-client-info,x-supabase-api-version,traceparent",
                },
            )
            return
        if "/auth/v1/logout" in url and request.method == "POST":
            route.fulfill(
                status=204,
                headers={"Access-Control-Allow-Origin": "http://127.0.0.1:4173"},
                body="",
            )
            return

        if "/auth/v1/token" in url and "grant_type=password" in url:
            if login == "invalid":
                fulfill_json(route, {
                    "code": "invalid_credentials",
                    "msg": "Invalid login credentials",
                    "message": "Invalid login credentials",
                }, status=400)
            elif login == "rate_limited":
                fulfill_json(route, {
                    "code": "over_request_rate_limit",
                    "message": "Too many requests",
                }, status=429)
            else:
                fulfill_json(route, current_session())
            return

        if "/auth/v1/factors/" in url and request.method == "POST" and url.endswith("/challenge"):
            fulfill_json(route, {"id": "browser-test-challenge", "type": "totp", "expires_at": int(time.time()) + 60})
            return

        if "/auth/v1/factors/" in url and request.method == "POST" and url.endswith("/verify"):
            fulfill_json(route, {"code": "mfa_verification_failed", "message": "Invalid authenticator code"}, status=403)
            return

        if "/auth/v1/factors" in url:
            factors = current_session()["user"]["factors"]
            fulfill_json(route, {
                "all": factors,
                "totp": [factor for factor in factors if factor["factor_type"] == "totp"],
                "webauthn": [factor for factor in factors if factor["factor_type"] == "webauthn"],
            })
            return

        if "/auth/v1/user" in url:
            fulfill_json(route, current_session()["user"] )
            return

        if "/rest/v1/rpc/api_my_notifications" in url:
            params = request.post_data_json or {}
            limit = max(1, min(100, int(params.get("p_limit") or 50)))
            fulfill_json(route, [dict(item) for item in notification_fixtures[:limit]])
            return

        if "/rest/v1/rpc/api_mark_notification_read" in url:
            params = request.post_data_json or {}
            notification_id = params.get("p_notification_id")
            matched = next((item for item in notification_fixtures if item["id"] == notification_id), None)
            if matched is None:
                fulfill_json(route, False)
            else:
                matched["read_at"] = datetime.now().astimezone().isoformat()
                fulfill_json(route, True)
            return

        if "/rest/v1/rpc/api_me" in url and role:
            fulfill_json(route, profile_for(role))
            return

        if "/rest/v1/rpc/api_admin_list_users_page" in url:
            params = request.post_data_json or {}
            query = str(params.get("p_query", "")).strip().casefold()
            requested_role_filter = str(params.get("p_role", "all"))
            matches = [dict(managed_user)]
            if query and not any(query in str(managed_user[field]).casefold() for field in ("name", "email", "id")):
                matches = []
            if requested_role_filter != "all" and managed_user["role"] != requested_role_filter:
                matches = []
            offset = max(0, int(params.get("p_offset") or 0))
            limit = max(1, int(params.get("p_limit") or 25))
            fulfill_json(route, {"users": matches[offset:offset + limit], "total_count": len(matches)})
            return

        if "/rest/v1/rpc/api_admin_set_user_role" in url:
            params = request.post_data_json or {}
            requested_role = str(params.get("p_role", ""))
            old_role = str(managed_user["role"])
            if (
                params.get("p_user_id") != managed_user["id"]
                or requested_role not in {"requester", "responder", "driver", "dispatcher"}
                or params.get("p_reason") != "Operational reassignment approved"
            ):
                fulfill_json(route, {"code": "22023", "message": "Invalid test role change"}, status=400)
                return
            managed_user["role"] = requested_role
            managed_user["duty_status"] = "off_duty" if requested_role in {"responder", "driver"} else None
            fulfill_json(route, {
                "id": managed_user["id"],
                "name": managed_user["name"],
                "email": managed_user["email"],
                "old_role": old_role,
                "role": requested_role,
                "duty_status": managed_user["duty_status"],
            })
            return

        if "/rest/v1/rpc/api_admin_set_account_status" in url:
            params = request.post_data_json or {}
            expected_status = str(params.get("p_expected_account_status", ""))
            next_status = str(params.get("p_account_status", ""))
            reason = str(params.get("p_reason", ""))
            expected_reason = (
                "Temporary account suspension"
                if next_status == "suspended"
                else "Account access reinstated"
            )
            if (
                params.get("p_target_profile_id") != managed_user["id"]
                or expected_status != managed_user["account_status"]
                or next_status not in {"active", "suspended"}
                or next_status == expected_status
                or reason != expected_reason
            ):
                fulfill_json(route, {"code": "22023", "message": "Invalid test account status change"}, status=400)
                return
            managed_user["account_status"] = next_status
            managed_lifecycle_events.append({
                "id": len(managed_lifecycle_events) + 1,
                "actor_profile_id": 1001,
                "actor_identity": "admin@example.test",
                "target_profile_id": managed_user["id"],
                "target_name": managed_user["name"],
                "action": "account_suspended" if next_status == "suspended" else "account_reactivated",
                "previous_status": expected_status,
                "new_status": next_status,
                "reason": reason,
                "created_at": datetime.now().astimezone().isoformat(),
            })
            fulfill_json(route, {
                "status": "changed",
                "target_profile_id": managed_user["id"],
                "account_status": next_status,
            })
            return

        if "/rest/v1/rpc/api_admin_list_account_lifecycle_events" in url:
            fulfill_json(route, {
                "events": list(reversed(managed_lifecycle_events)),
                "total_count": len(managed_lifecycle_events),
            })
            return

        if "/rest/v1/rpc/api_admin_list_account_deletion_requests" in url:
            params = request.post_data_json or {}
            offset = max(0, int(params.get("p_offset") or 0))
            limit = max(1, min(100, int(params.get("p_limit") or 25)))
            fulfill_json(route, {
                "requests": [dict(item) for item in deletion_requests[offset:offset + limit]],
                "total_count": len(deletion_requests),
            })
            return

        if "/rest/v1/rpc/api_admin_review_account_deletion_request" in url:
            params = request.post_data_json or {}
            request_id = params.get("p_request_id")
            action = params.get("p_action")
            note = str(params.get("p_note") or "").strip()
            selected = next((item for item in deletion_requests if item["request_id"] == request_id), None)
            if selected is None or selected["status"] not in {"requested", "in_review"}:
                fulfill_json(route, {"code": "P0002", "message": "Request is not reviewable"}, status=400)
                return
            if action in {"approve", "reject"} and len(note) < 10:
                fulfill_json(route, {"code": "22023", "message": "Review note is required"}, status=400)
                return
            previous_status = selected["status"]
            if action == "start_review" and previous_status == "requested":
                selected["status"] = "in_review"
                event_action = "review_started"
            elif action == "approve":
                selected["status"] = "approved"
                selected["reviewed_at"] = datetime.now().astimezone().isoformat()
                selected["reviewed_by"] = 1001
                selected["review_note"] = note
                event_action = "request_approved"
            elif action == "reject":
                selected["status"] = "rejected"
                selected["reviewed_at"] = datetime.now().astimezone().isoformat()
                selected["reviewed_by"] = 1001
                selected["review_note"] = note
                event_action = "request_rejected"
            else:
                fulfill_json(route, {"code": "22023", "message": "Unsupported review action"}, status=400)
                return
            selected["event_history"].append({
                "action": event_action,
                "actor_profile_id": 1001,
                "previous_status": previous_status,
                "new_status": selected["status"],
                "note": note or None,
                "created_at": datetime.now().astimezone().isoformat(),
            })
            fulfill_json(route, {
                "request_id": selected["request_id"],
                "status": selected["status"],
                "requested_at": selected["requested_at"],
                "reviewed_at": selected["reviewed_at"],
                "reviewed_by": selected["reviewed_by"],
                "review_note": selected["review_note"],
            })
            return

        if "/rest/v1/rpc/api_my_account_deletion_request" in url:
            fulfill_json(route, dict(self_deletion_request) if self_deletion_request else None)
            return

        if "/rest/v1/rpc/api_request_account_deletion" in url:
            params = request.post_data_json or {}
            if params.get("p_confirmation") != "DELETE":
                fulfill_json(route, {"code": "22023", "message": "Type DELETE to confirm"}, status=400)
                return
            if self_deletion_request and self_deletion_request["status"] in {"requested", "in_review", "approved"}:
                fulfill_json(route, {
                    "request_id": self_deletion_request["request_id"],
                    "status": self_deletion_request["status"],
                    "requested_at": self_deletion_request["requested_at"],
                })
                return
            self_deletion_request = {
                "request_id": "44444444-5555-4666-8777-888888888888",
                "status": "requested",
                "requested_at": datetime.now().astimezone().isoformat(),
                "reviewed_at": None,
                "review_note": None,
                "completed_at": None,
            }
            fulfill_json(route, {
                "request_id": self_deletion_request["request_id"],
                "status": self_deletion_request["status"],
                "requested_at": self_deletion_request["requested_at"],
            })
            return

        if "/rest/v1/rpc/api_withdraw_account_deletion_request" in url:
            withdrawn = bool(self_deletion_request and self_deletion_request["status"] == "requested")
            if withdrawn and self_deletion_request:
                self_deletion_request["status"] = "withdrawn"
            fulfill_json(route, withdrawn)
            return

        if "/rest/v1/rpc/api_admin_list_auth_sessions_page" in url:
            fulfill_json(route, {
                "items": [],
                "has_more": False,
                "next_cursor": None,
                "source": "supabase_auth_sessions",
                "source_status": "available",
                "observed_at": datetime.now().astimezone().isoformat(),
                "status_semantics": "A record being present does not establish that the session is currently valid.",
            })
            return

        if "/rest/v1/rpc/api_admin_list_device_security" in url:
            params = request.post_data_json or {}
            if params.get("p_query") == "__test_inventory_failure__":
                fulfill_json(route, {"code": "PGRST000", "message": "Synthetic device inventory outage"}, status=500)
                return
            fulfill_json(route, {
                "devices": [dict(managed_device)],
                "total_count": 1,
                "observed_at": datetime.now().astimezone().isoformat(),
                "source": "device_registry",
                "session_semantics": "Associated session counts are registry records only; they do not prove active Auth sessions and this reader does not terminate Supabase Auth sessions.",
            })
            return

        if "/rest/v1/rpc/api_admin_revoke_device_binding" in url:
            params = request.post_data_json or {}
            reason = str(params.get("p_reason", "")).strip()
            if (
                params.get("p_device_id") != managed_device["device_id"]
                or reason != "Approved device ownership recovery"
                or len(reason) < 10 or len(reason) > 500
                or managed_device["trust_status"] == "revoked"
            ):
                fulfill_json(route, {"code": "22023", "message": "Invalid synthetic device revocation"}, status=400)
                return
            managed_device["trust_status"] = "revoked"
            managed_device["revoked_at"] = datetime.now().astimezone().isoformat()
            managed_device["revoked_reason"] = reason
            fulfill_json(route, {
                "device_id": managed_device["device_id"],
                "trust_status": "revoked",
                "auth_sessions_terminated": False,
                "already_revoked": False,
                "revoked_session_bindings": 1,
                "revoked_at": managed_device["revoked_at"],
            })
            return

        if "/rest/v1/rpc/device_security_admin_list_events" in url:
            params = request.post_data_json or {}
            if params.get("p_device_id") is None:
                global_device_event_calls += 1
                offset = int(params.get("p_offset") or 0)
                limit = int(params.get("p_limit") or 25)
                total = 51
                first_event_time = datetime.fromisoformat("2026-11-29T10:00:00+08:00")
                events = []
                for index in range(offset, min(offset + limit, total)):
                    events.append({
                        "event_id": 9001 - index,
                        "device_id": managed_device["device_id"],
                        "profile_id": managed_device["profile_id"],
                        "account_name": managed_device["account_name"],
                        "account_email": managed_device["account_email"],
                        "event_type": "suspicious_activity" if index == 0 else "proof_rejected",
                        "severity": "high",
                        "occurred_at": (first_event_time - timedelta(minutes=index)).isoformat(),
                        "reason": "Synthetic repeated proof failures",
                        "source": "device_verifier",
                        "auth_sessions_terminated": False,
                        "trace_id": "0123456789abcdef0123456789abcdef",
                        "auth_session_id": "11111111-2222-4333-8444-555555555555",
                    })
                fulfill_json(route, {
                    "events": events,
                    "total_count": total,
                    "observed_at": datetime.now().astimezone().isoformat(),
                })
                return
            device_event_history_calls += 1
            if device_event_history_calls == 1:
                fulfill_json(route, {"code": "PGRST000", "message": "Synthetic device history outage"}, status=500)
                return
            fulfill_json(route, {
                "events": [{
                    "event_id": 9002,
                    "device_id": managed_device["device_id"],
                    "profile_id": managed_device["profile_id"],
                    "account_name": managed_device["account_name"],
                    "account_email": managed_device["account_email"],
                    "event_type": "session_revoked",
                    "severity": "high",
                    "occurred_at": "2026-11-29T09:59:00+08:00",
                    "reason": "Synthetic session revocation",
                    "source": "device_verifier",
                    "auth_sessions_terminated": True,
                    "trace_id": "1123456789abcdef0123456789abcdef",
                    "auth_session_id": "22222222-3333-4444-8555-666666666666",
                }],
                "total_count": 1,
                "observed_at": datetime.now().astimezone().isoformat(),
            })
            return

        if "/rest/v1/rpc/api_admin_list_investigation_events" in url:
            params = request.post_data_json or {}
            query = str(params.get("p_query", ""))
            source = str(params.get("p_source", "all"))
            if source == "api_operation_logs" and query in {"failure", "rejected"}:
                outcome = query
                event_id = "api-operation:701" if outcome == "failure" else "api-operation:702"
                status = 503 if outcome == "failure" else 403
                error_code = "UPSTREAM_UNAVAILABLE" if outcome == "failure" else "AUTH_DENIED"
                fulfill_json(route, {
                    "contract_version": "session_trace_v1",
                    "events": [{
                        "event_id": event_id,
                        "source": "api_operation_logs",
                        "category": "operations",
                        "event_type": "auth.get_user",
                        "occurred_at": "2026-11-29T10:30:00+08:00",
                        "actor_user_id": None,
                        "actor_label": "System / service operation",
                        "target_user_id": None,
                        "target_label": None,
                        "incident_id": None,
                        "summary": f"API operation auth.get_user ({outcome})",
                        "details": {
                            "correlation_id": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
                            "provider": "supabase",
                            "operation": "auth.get_user",
                            "outcome": outcome,
                            "http_status": status,
                            "duration_ms": 1200,
                            "error_code": error_code,
                            "recording_source": "render_api",
                        },
                    }],
                    "total_count": 1,
                })
                return
            lifecycle_events = [
                {
                    "event_id": "account-lifecycle:" + str(event["id"]),
                    "source": "account_lifecycle_audit_logs",
                    "category": "administrative",
                    "event_type": event["action"],
                    "occurred_at": event["created_at"],
                    "actor_user_id": event["actor_profile_id"],
                    "actor_label": event["actor_identity"],
                    "target_user_id": event["target_profile_id"],
                    "target_label": event["target_name"],
                    "incident_id": None,
                    "summary": event["target_name"] + (" account suspended" if event["action"] == "account_suspended" else " account reactivated"),
                    "details": {
                        "reason": event["reason"],
                        "previous_status": event["previous_status"],
                        "new_status": event["new_status"],
                    },
                }
                for event in reversed(managed_lifecycle_events)
            ] if source == "all" and not query else []
            fulfill_json(route, {
                "contract_version": "session_trace_v1",
                "events": lifecycle_events,
                "total_count": len(lifecycle_events),
            })
            return

        if "/rest/v1/rpc/api_admin_analytics_summary" in url:
            params = request.post_data_json or {}
            period_end = str(params.get("p_to", ""))
            period_start = str(params.get("p_from", ""))
            report_day = datetime.fromisoformat(
                period_end.replace("Z", "+00:00")
            ).astimezone(ZoneInfo("Asia/Manila")).date().isoformat()
            fulfill_json(route, {
                "period_start": period_start,
                "period_end": period_end,
                "reporting_timezone": "Asia/Manila",
                "total_requests": 1,
                "pending": 0,
                "active": 0,
                "resolved": 1,
                "cancelled": 0,
                "average_assignment_minutes": 5,
                "median_assignment_minutes": 4,
                "assigned_request_count": 1,
                "daily_requests": [{"day": report_day, "requests": 1}],
            })
            return

        if "/rest/v1/rpc/api_dependency_health" in url:
            fulfill_json(route, "tacresq_database_ok")
            return

        if "/auth/v1/health" in url:
            route.fulfill(
                status=200,
                headers={"Access-Control-Allow-Origin": "http://127.0.0.1:4173"},
                body="ok",
            )
            return

        if "/auth/v1/aal" in url:
            fulfill_json(route, {
                "currentLevel": aal,
                "nextLevel": "aal2",
                "currentAuthenticationMethods": ([{"method": "totp", "timestamp": int(time.time())}] if aal == "aal2" else []),
            })
            return

        if "/rest/v1/rpc/api_admin_list_recovery_evidence" in url:
            params = request.post_data_json or {}
            offset = int(params.get("p_offset", 0))
            rows = [
                {
                    "id": 2,
                    "evidence_type": "checksum_verified",
                    "provider": "supabase_database",
                    "evidence_reference": "synthetic-db-backup-002",
                    "artifact_sha256": "a" * 64,
                    "observed_at": "2026-12-01T07:58:00+00:00",
                    "note": "=1+1",
                    "actor_profile_id": 1001,
                    "auth_session_id": None,
                    "actor_name": "Synthetic Admin",
                    "created_at": "2026-12-01T07:59:00+00:00",
                },
                {
                    "id": 1,
                    "evidence_type": "backup_created",
                    "provider": "supabase_database",
                    "evidence_reference": "synthetic-db-backup-001",
                    "artifact_sha256": None,
                    "observed_at": "2026-12-01T07:00:00+00:00",
                    "note": "Synthetic operator attestation only",
                    "actor_profile_id": 1001,
                    "auth_session_id": None,
                    "actor_name": "Synthetic Admin",
                    "created_at": "2026-12-01T07:01:00+00:00",
                },
            ]
            if params.get("p_provider") == "other":
                # Deliberately inconsistent fixture: the source reports two
                # rows but returns an empty first page. Export must fail closed.
                fulfill_json(route, {
                    "events": [],
                    "total_count": 2,
                    "observed_at": "2026-12-01T08:00:00+00:00",
                    "evidence_semantics": "operator_attested_not_provider_verified",
                })
                return
            fulfill_json(route, {
                "events": rows[offset:offset + int(params.get("p_limit", 10))],
                "total_count": len(rows),
                "observed_at": "2026-12-01T08:00:00+00:00",
                "evidence_semantics": "operator_attested_not_provider_verified",
            })
            return

        if "/rest/v1/rpc/api_admin_incident_chat_attachment_inventory" in url:
            fulfill_json(route, {"code": "PGRST000", "message": "Synthetic inventory unavailable"}, status=500)
            return

        if "/rest/v1/rpc/api_admin_list_incident_chat_upload_events" in url:
            params = request.post_data_json or {}
            offset = int(params.get("p_offset", 0))
            events = []
            for index in range(offset, min(offset + 10, 11)):
                events.append({
                    "event_id": 11 - index,
                    "actor_profile_id": 1002,
                    "auth_session_id": None,
                    "actor_name": "Synthetic uploader",
                    "bucket_id": "incident-chat-attachments",
                    "object_size_bytes": 1024,
                    "mime_type": "image/jpeg",
                    "created_at": f"2026-12-01T12:00:{59 - index:02d}+00:00",
                })
            fulfill_json(route, {
                "events": events,
                "total_count": 11,
                "observed_at": datetime.now().astimezone().isoformat(),
                "telemetry_semantics": "successful_storage_object_insert_metadata_only_not_download_or_byte_integrity",
            })
            return

        if "/rest/v1/rpc/api_admin_list_incident_chat_deletion_events" in url:
            fulfill_json(route, {
                "events": [], "total_count": 0,
                "observed_at": datetime.now().astimezone().isoformat(),
                "telemetry_semantics": "storage_object_delete_metadata_only_not_download_or_byte_integrity",
            })
            return

        if "/rest/v1/rpc/api_admin_list_incident_chat_download_events" in url:
            fulfill_json(route, {
                "events": [], "total_count": 0,
                "observed_at": datetime.now().astimezone().isoformat(),
                "telemetry_semantics": "verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt",
            })
            return

        # Unanticipated calls should not be silently converted into fake success.
        route.continue_()

    page.route(f"{SUPABASE_URL}/**", handle)


def wait_for_server(process: subprocess.Popen[str]) -> None:
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"Vite exited early with code {process.returncode}")
        try:
            with socket.create_connection((HOST, PORT), timeout=1):
                return
        except OSError:
            time.sleep(0.5)
    raise TimeoutError("Vite did not become ready within 60 seconds")


def run_browser_tests(browser: Browser) -> list[str]:
    completed: list[str] = []

    # Invalid credentials must remain on the isolated login screen.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="invalid")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible()
    expect(page.get_by_label("Email address")).to_be_visible()
    expect(page.get_by_label("Password", exact=True)).to_be_visible()
    password_field = page.get_by_label("Password", exact=True)
    expect(password_field).to_have_attribute("type", "password")
    page.get_by_role("button", name="Show password").click()
    expect(password_field).to_have_attribute("type", "text")
    page.get_by_role("button", name="Hide password").click()
    expect(password_field).to_have_attribute("type", "password")
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password", exact=True).fill("wrong-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("alert")).to_contain_text("The email or password is incorrect")
    expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible()
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    completed.append("invalid credentials remain on the isolated administrator sign-in screen")
    page.close()

    # Supabase Auth's provider 429 is surfaced without a separate browser cooldown.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="rate_limited")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password", exact=True).fill("wrong-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("alert")).to_contain_text("Supabase Auth has temporarily limited sign-in requests from this network")
    expect(page.get_by_role("button", name="Open admin portal")).to_be_enabled()
    completed.append("Supabase Auth 429 is surfaced without a client-side login lockout")
    page.close()


    # A signed-in non-admin must not enter the Admin workspace.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="valid", role="dispatcher")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password", exact=True).fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("heading", name="Dispatch is handled in the Android app.")).to_be_visible(timeout=10000)
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    page.get_by_role("button", name="Sign out").click()
    expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible(timeout=10000)
    completed.append("dispatcher role is denied the Admin portal and can sign out safely")
    page.close()

    # An Admin password session below AAL2 must remain behind the TOTP gate.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="valid", role="admin", aal="aal1")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password", exact=True).fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("heading", name="Verify your identity")).to_be_visible(timeout=10000)
    expect(page.get_by_text("Enter the current six-digit code from Google Authenticator")).to_be_visible()
    capture_admin_screen(page, "09-admin-mfa-gate")
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    mfa_code = page.get_by_label("Six-digit authenticator code")
    mfa_code.fill("000000")
    mfa_code.press("Enter")
    expect(page.get_by_role("alert")).to_contain_text("could not be verified", timeout=10000)
    expect(mfa_code).to_be_focused(timeout=5000)
    mfa_code.fill("000000")
    page.get_by_role("button", name="Verify and continue").click()
    expect(page.get_by_role("alert")).to_contain_text("could not be verified", timeout=10000)
    expect(mfa_code).to_be_focused(timeout=5000)
    completed.append("MFA verification restores keyboard focus after failed Enter and button submissions")
    completed.append("Admin credentials cannot bypass the verified TOTP/AAL2 gate")
    page.close()

    # A verified AAL2 Admin sees the current operational workspaces and Settings.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="valid", role="admin", aal="aal2")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password", exact=True).fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("heading", name="Overview", level=1)).to_be_visible(timeout=15000)
    expect(page.locator(".admin-overview-charts")).to_have_attribute("aria-busy", "false", timeout=10000)
    capture_admin_screen(page, "01-overview")
    overview_metrics = page.locator(".admin-metrics article")
    expect(overview_metrics).to_have_count(2)
    expect(overview_metrics.nth(0).locator("span")).to_have_text("TOTAL ACCOUNTS")
    expect(overview_metrics.nth(0).locator("strong")).to_have_text("1")
    expect(overview_metrics.nth(0).locator("small")).to_contain_text("independent of directory filters")
    expect(overview_metrics.nth(1).locator("span")).to_have_text("LOG RECORDS TODAY")
    expect(overview_metrics.nth(1).locator("strong")).to_have_text("0")
    expect(page.get_by_text("No matching records today.", exact=True)).to_be_visible()
    expect(page.get_by_role("heading", name="Quick access")).to_be_visible()
    expect(page.get_by_role("button", name="Manage accounts Review profiles, roles, and account access")).to_be_visible()
    expect(page.get_by_role("button", name="Investigate system logs Search recorded activity and events")).to_be_visible()

    # The notification inbox filters only persisted incident notifications and restores focus on Escape.
    notification_trigger = page.locator(".admin-notification-trigger")
    expect(notification_trigger).to_have_attribute("aria-label", "Notifications, 1 unread")
    notification_trigger.click()
    notification_dialog = page.get_by_role("dialog", name="Notifications")
    expect(notification_dialog).to_be_visible()
    expect(notification_dialog.get_by_text("1 unread", exact=True)).to_be_visible()
    notification_dialog.get_by_role("button", name="Unread").click()
    expect(notification_dialog.get_by_text("Incident assigned", exact=True)).to_be_visible()
    expect(notification_dialog.get_by_text("Incident status updated", exact=True)).to_have_count(0)
    notification_dialog.get_by_role("button", name="Mark Incident assigned as read").click()
    expect(notification_dialog.get_by_text("No unread items", exact=True)).to_be_visible()
    expect(notification_dialog.get_by_text("No unread notifications.", exact=True)).to_be_visible()
    notification_dialog.get_by_role("button", name="All").click()
    expect(notification_dialog.get_by_text("Incident assigned", exact=True)).to_be_visible()
    expect(notification_dialog.get_by_text("Incident status updated", exact=True)).to_be_visible()
    notification_dialog.get_by_role("button", name="Refresh notifications").click()
    capture_admin_screen(page, "11-notification-center")
    page.keyboard.press("Escape")
    expect(notification_dialog).to_have_count(0)
    expect(notification_trigger).to_be_focused()
    navigation = page.get_by_role("navigation", name="Admin sections")
    expect(navigation).to_be_visible()
    for label in ("Overview", "Users & roles", "Account requests", "System logs", "Security", "Settings"):
        expect(navigation.get_by_role("button", name=label, exact=True)).to_be_visible()
    for removed in ("Analytics & reports", "Data & continuity", "Device security"):
        expect(navigation.get_by_role("button", name=removed, exact=True)).to_have_count(0)
    expect(page.get_by_text("Dependency reachability")).to_have_count(0)

    # Account-deletion review is an Admin-only, AAL2-protected queue with an immutable event timeline.
    navigation.get_by_role("button", name="Account requests", exact=True).click()
    expect(page.get_by_role("heading", name="Account deletion requests")).to_be_visible()
    expect(page.get_by_text("Approval is not deletion.", exact=False)).to_be_visible()
    request_item = page.locator(".admin-deletion-requests__item").filter(has_text="Test Requester")
    expect(request_item).to_be_visible()
    request_item.click()
    expect(page.get_by_text("Request submitted", exact=True)).to_be_visible()
    expect(page.locator(".admin-deletion-requests__facts dd").filter(has_text="I no longer need the account.")).to_be_visible()
    expect(page.locator("#admin-deletion-review-note")).to_be_visible()
    page.locator("#admin-deletion-review-note").fill("Internal retention note.")
    page.once("dialog", lambda dialog: dialog.accept())
    page.get_by_role("button", name="Start review", exact=True).click()
    expect(page.locator(".admin-deletion-requests__detail").get_by_text("In review", exact=True)).to_be_visible(timeout=10000)
    expect(page.get_by_text("Review started", exact=True)).to_be_visible()
    expect(page.get_by_text("Internal retention note.", exact=True)).to_be_visible()
    expect(page.get_by_text("No review note recorded", exact=True)).to_be_visible()
    page.locator("#admin-deletion-review-note").fill("Retention review completed.")
    page.once("dialog", lambda dialog: dialog.accept())
    page.get_by_role("button", name="Approve", exact=True).click()
    expect(page.locator(".admin-deletion-requests__detail").get_by_text("Approved for processing", exact=True)).to_be_visible(timeout=10000)
    expect(page.get_by_text("Request approved", exact=True)).to_be_visible()
    expect(page.get_by_text("No data was deleted.", exact=False)).to_be_visible()
    expect(page.get_by_text("This request is no longer awaiting an Admin review action.", exact=True)).to_be_visible()
    capture_admin_screen(page, "12-account-deletion-review")
    completed.append("Admin account-deletion queue loads caller requests, records start-review and reasoned approval, shows immutable event history, and clearly does not execute deletion")
    navigation.get_by_role("button", name="Overview", exact=True).click()
    expect(page.get_by_role("heading", name="Overview", level=1)).to_be_visible()
    expect(page.get_by_role("heading", name="Operational trends")).to_be_visible()
    expect(page.get_by_label("Overview reporting period")).to_be_visible()
    expect(page.get_by_role("button", name="Export incident performance report as CSV")).to_be_visible()
    expect(page.get_by_role("heading", name="Request status mix")).to_be_visible()
    expect(page.get_by_text("Current status of requests created during the selected period; this is not a status-transition timeline. Unclassified remainder is shown separately.")).to_be_visible()
    expect(page.locator(".admin-overview-donut__legend li").filter(has_text="Resolved").locator("strong")).to_have_text("1")
    expect(page.locator(".admin-overview-donut__legend li").filter(has_text="Resolved").locator("small")).to_have_text("100.0%")
    expect(page.get_by_role("heading", name="Requests over time")).to_be_visible()
    expect(page.locator(".admin-overview-trend circle")).to_have_count(1)
    expect(page.locator(".admin-overview-trend__axis-label").first).to_have_text("1")
    expect(page.locator(".admin-overview-trend__axis-label").nth(1)).to_have_text("0")
    expect(page.get_by_role("heading", name="Time to first assignment")).to_be_visible()
    expect(page.locator(".admin-overview-assignment-bars__row")).to_have_count(2)
    expect(page.get_by_text("5 min", exact=True)).to_be_visible()
    expect(page.get_by_text("4 min", exact=True)).to_be_visible()
    daily_values = page.locator(".admin-analytics-data")
    daily_values.locator("summary").click()
    expect(daily_values.get_by_role("table", name="Daily request counts for the selected Overview period")).to_be_visible()
    page.get_by_label("Overview reporting period").select_option("7")
    expect(page.locator(".admin-overview-charts")).to_have_attribute("aria-busy", "false", timeout=10000)
    expect(page.get_by_role("heading", name="Requests over time")).to_be_visible()
    capture_admin_screen(page, "02-overview-charts")
    completed.append("Overview consolidates the reporting period, CSV export, area/line trend, doughnut status mix, assignment comparison bars, and daily value table; Analytics navigation is retired")

    # User directory: inspect account details, read-only sessions, and a reason-gated role change.
    navigation.get_by_role("button", name="Users & roles", exact=True).click()
    expect(page.get_by_role("heading", name="Users & roles", level=1)).to_be_visible()
    expect(page.get_by_role("heading", name="Account directory")).to_be_visible()
    expect(page.get_by_role("table", name="Administrator account directory")).to_be_visible()
    expect(page.get_by_text("Test Requester", exact=True)).to_be_visible()
    expect(page.get_by_text("requester@example.test")).to_be_visible()
    capture_admin_screen(page, "04-users-roles")
    page.get_by_role("button", name="View details for Test Requester").click()
    page.get_by_role("button", name="View sessions", exact=True).click()
    expect(page.get_by_text("No sessions were returned by Supabase Auth.")).to_be_visible(timeout=10000)
    expect(page.get_by_role("button", name="Open logs for this session")).to_have_count(0)
    expect(page.get_by_role("button", name="Suspend account for Test Requester")).to_have_count(0)
    expect(page.get_by_role("button", name="Reactivate account for Test Requester")).to_have_count(0)
    page.get_by_role("button", name="Change role for Test Requester").click()
    dialog = page.get_by_role("dialog", name="Change account role")
    expect(dialog).to_be_visible()
    confirm = dialog.get_by_role("button", name="Confirm role change")
    expect(confirm).to_be_disabled()
    dialog.get_by_label("New role").select_option("responder")
    expect(confirm).to_be_disabled()
    dialog.locator("#admin-change-reason").fill("Operational reassignment approved")
    expect(confirm).to_be_enabled()
    confirm.click()
    expect(dialog).to_have_count(0, timeout=10000)
    expect(page.get_by_role("row").filter(has_text="Test Requester").get_by_text("Responder")).to_be_visible(timeout=10000)
    expect(page.get_by_text("Test Requester's role changed from Requester to Responder. The action was recorded in the audit log.")).to_be_visible()

    # Search and role filters must be server-parameterized and clearable.
    directory_search = page.get_by_label("Search users")
    directory_search.fill("no-such-account")
    expect(page.get_by_text("No accounts match this filter")).to_be_visible(timeout=10000)
    expect(page.get_by_role("button", name="Clear filters")).to_be_enabled()
    page.get_by_role("button", name="Clear filters").click()
    expect(page.get_by_text("Test Requester", exact=True)).to_be_visible(timeout=10000)
    role_filter = page.get_by_label("Filter users by role")
    role_filter.select_option("requester")
    expect(page.get_by_text("No accounts match this filter")).to_be_visible(timeout=10000)
    role_filter.select_option("responder")
    expect(page.get_by_role("row").filter(has_text="Test Requester").get_by_text("Responder")).to_be_visible(timeout=10000)
    navigation.get_by_role("button", name="Overview", exact=True).click()
    expect(page.get_by_role("heading", name="Overview", level=1)).to_be_visible()
    expect(page.locator(".admin-metrics article").nth(0).locator("strong")).to_have_text("1")
    completed.append("account directory search, role filters, clearing, read-only session inventory, and reason-gated role change work with isolated Supabase fixtures")
    completed.append("Overview total account count remains global after directory search and role filters are changed")

    # System logs: exercise the actual search, date controls, refresh, and pagination.
    navigation.get_by_role("button", name="System logs", exact=True).click()
    expect(page.get_by_role("heading", name="System logs", level=1)).to_be_visible()
    logs = page.get_by_role("region", name="System log entries; horizontally scrollable")
    expect(logs).to_be_visible()
    expect(page.get_by_label("Search system logs")).to_be_visible()
    expect(page.get_by_role("group", name="Activity date range")).to_be_visible()
    expect(page.get_by_role("group", name="Quick date range")).to_be_visible()
    expect(page.get_by_text("More filters", exact=False)).to_be_visible()
    expect(page.get_by_role("button", name="Refresh investigation activity")).to_be_visible()
    expect(page.get_by_role("navigation", name="Activity log pagination")).to_be_visible()
    capture_admin_screen(page, "05-system-logs")
    page.get_by_label("Search system logs").fill("no-such-test-event")
    expect(page.get_by_text("No matching activity")).to_be_visible(timeout=10000)
    page.get_by_label("Source").select_option("api_operation_logs")
    page.get_by_label("Search system logs").fill("failure")
    expect(page.get_by_text("API operation auth.get_user (failure)", exact=True)).to_be_visible(timeout=10000)
    with page.expect_download() as download_info:
        page.get_by_role("button", name="Export CSV", exact=True).click()
    exported_csv = Path(download_info.value.path()).read_text(encoding="utf-8-sig")
    assert "Recorded at (UTC)" in exported_csv
    assert "2026-11-29T02:30:00.000Z" in exported_csv
    assert "2026-11-29T10:30:00+08:00" not in exported_csv
    completed.append("System logs exposes live search, date presets, advanced filters, refresh, pagination, and UTC-normalized CSV export")
    
    # Security owns account protection and the read-only current-account session inventory.
    navigation.get_by_role("button", name="Security", exact=True).click()
    expect(page.get_by_role("heading", name="Security", level=1)).to_be_visible()
    expect(page.get_by_role("heading", name="Account protection")).to_be_visible()
    expect(page.get_by_role("heading", name="Current MFA status")).to_be_visible()
    expect(page.get_by_role("heading", name="Change password")).to_be_visible()
    expect(page.get_by_role("heading", name="WebAuthn passkeys")).to_be_visible()
    expect(page.get_by_role("switch", name="Administrator TOTP")).to_be_visible()
    expect(page.get_by_role("button", name="Add backup authenticator", exact=True)).to_be_visible()
    page.get_by_role("button", name="View sessions", exact=True).click()
    expect(page.get_by_text("No sessions were returned by Supabase Auth.", exact=True)).to_be_visible(timeout=10000)
    capture_admin_screen(page, "06-security")
    page.get_by_role("switch", name="Administrator TOTP").click()
    expect(page.get_by_text("Privileged administrator actions will stay locked until TOTP is enabled again.", exact=False)).to_be_visible()
    page.get_by_role("button", name="Cancel", exact=True).click()
    completed.append("Security exposes current MFA assurance, password/TOTP/passkey controls, backup authenticator management, and read-only Auth-session inventory")

    # Settings exposes only working workspace and accessibility preferences.
    navigation.get_by_role("button", name="Settings", exact=True).click()
    expect(page.get_by_role("heading", name="Workspace preferences")).to_be_visible()
    capture_admin_screen(page, "07-settings-workspace")
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()
    density = page.get_by_label("Layout density")
    density.select_option("compact")
    expect(page.get_by_text("Unsaved changes", exact=True)).to_be_visible()
    save_preferences = page.get_by_role("button", name="Save preferences")
    expect(save_preferences).to_be_enabled()
    save_preferences.click()
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()
    assert page.evaluate("() => JSON.parse(localStorage.getItem('tacresq.admin.preferences.v1')).density") == "compact"
    density.select_option("comfortable")
    expect(page.get_by_text("Unsaved changes", exact=True)).to_be_visible()
    page.get_by_role("button", name="Reset defaults").click()
    expect(density).to_have_value("comfortable")
    save_preferences.click()
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()
    assert page.evaluate("() => JSON.parse(localStorage.getItem('tacresq.admin.preferences.v1')).density") == "comfortable"

    # Accessibility preferences must preview, persist, and restore on their own screen.
    page.get_by_role("button", name="Accessibility", exact=True).click()
    reduced_motion = page.get_by_label("Reduce motion")
    high_contrast = page.get_by_label("High contrast")
    reduced_motion.check()
    high_contrast.check()
    expect(page.locator(".admin-shell")).to_have_class(re.compile(r"admin-shell--reduced-motion"))
    expect(page.locator(".admin-shell")).to_have_class(re.compile(r"admin-shell--high-contrast"))
    save_preferences.click()
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()
    assert page.evaluate("""() => {
      const saved = JSON.parse(localStorage.getItem('tacresq.admin.preferences.v1'));
      return saved.reducedMotion === true && saved.highContrast === true;
    }""")
    high_contrast.uncheck()
    expect(page.get_by_text("Unsaved changes", exact=True)).to_be_visible()
    page.get_by_role("button", name="Reset defaults").click()
    expect(reduced_motion).not_to_be_checked()
    expect(high_contrast).not_to_be_checked()
    save_preferences.click()
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()

    # Contextual guidance is a workspace preference and is tested on that screen.
    page.get_by_role("button", name="Workspace", exact=True).click()
    contextual_help = page.get_by_label("Contextual guidance")
    contextual_help.uncheck()
    expect(page.locator(".admin-shell")).to_have_class(re.compile(r"admin-shell--hide-context-help"))
    save_preferences.click()
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()
    assert page.evaluate("() => JSON.parse(localStorage.getItem('tacresq.admin.preferences.v1')).contextualHelp === false")
    contextual_help.check()
    expect(page.get_by_text("Unsaved changes", exact=True)).to_be_visible()
    page.get_by_role("button", name="Reset defaults").click()
    expect(contextual_help).to_be_checked()
    save_preferences.click()
    expect(page.get_by_text("Saved on this device", exact=True)).to_be_visible()
    assert page.evaluate("() => JSON.parse(localStorage.getItem('tacresq.admin.preferences.v1')).contextualHelp === true")
    for label in ("Workspace", "Accessibility"):
        expect(page.get_by_role("button", name=label, exact=True)).to_be_visible()
    expect(page.get_by_role("button", name="Sign-in & security", exact=True)).to_have_count(0)
    completed.append("Settings contains only workspace and accessibility preferences; account protection is not duplicated here")

    # An account with TOTP off can still reach Security to explicitly enable it.
    off_page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(off_page, login="valid", role="admin", aal="aal1", totp_enabled=False)
    off_page.goto(BASE_URL, wait_until="domcontentloaded")
    off_page.get_by_label("Email address").fill("admin@example.test")
    off_page.get_by_label("Password", exact=True).fill("fixture-password")
    off_page.get_by_role("button", name="Open admin portal").click()
    expect(off_page.get_by_role("heading", name="Overview", level=1)).to_be_visible(timeout=15000)
    off_page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Security", exact=True).click()
    expect(off_page.get_by_text("OFF", exact=True)).to_be_visible()
    expect(off_page.get_by_role("switch", name="Administrator TOTP")).to_be_visible()
    completed.append("an AAL1 account with TOTP off can reach Security and sees the enable control")
    off_page.close()

    # The authenticated workspace must fit a phone viewport and its drawer must route and close.
    page.set_viewport_size({"width": 390, "height": 844})
    expect(page.get_by_role("button", name="Open navigation")).to_be_visible()
    no_overflow = page.evaluate("() => document.documentElement.scrollWidth <= window.innerWidth")
    if not no_overflow:
        raise AssertionError("The authenticated Admin workspace overflows horizontally at 390px.")
    page.get_by_role("button", name="Open navigation").click()
    mobile_navigation = page.get_by_role("dialog", name="Primary navigation")
    expect(mobile_navigation).to_be_visible()
    mobile_navigation.get_by_role("button", name="Users & roles", exact=True).click()
    expect(mobile_navigation).to_have_count(0)
    expect(page.get_by_role("heading", name="Users & roles", level=1)).to_be_visible()
    capture_admin_screen(page, "10-users-roles-mobile")
    completed.append("mobile Admin navigation opens, routes to Users & roles, closes, and fits a 390px viewport")
    page.close()

    # The public deletion resource is available to signed-in requester accounts without the Admin shell.
    public_page = browser.new_page(viewport={"width": 430, "height": 900})
    mock_supabase(public_page, login="valid", role="requester", aal="aal1")
    public_page.goto(BASE_URL + "?account-deletion=1", wait_until="domcontentloaded")
    expect(public_page.get_by_role("heading", name="Account deletion request")).to_be_visible()
    expect(public_page.locator(".admin-sidebar")).to_have_count(0)
    public_page.get_by_label("Account email").fill("requester@example.test")
    public_page.get_by_label("Password", exact=True).fill("fixture-password")
    public_page.get_by_role("button", name="Sign in securely").click()
    expect(public_page.get_by_text("Browser Test Account", exact=True)).to_be_visible(timeout=10000)
    expect(public_page.get_by_role("heading", name="Request account deletion")).to_be_visible()
    public_page.locator("#deletion-reason").fill("I no longer need this account.")
    confirmation = public_page.locator("#deletion-confirmation")
    confirmation.fill("delete")
    submit_button = public_page.get_by_role("button", name="Submit deletion request")
    expect(submit_button).to_be_disabled()
    confirmation.fill("DELETE")
    expect(submit_button).to_be_enabled()
    submit_button.click()
    expect(public_page.get_by_text("Request received", exact=True)).to_be_visible(timeout=10000)
    expect(public_page.get_by_text("Your request was submitted. You can return to this page to check its status.", exact=True)).to_be_visible()
    public_page.once("dialog", lambda dialog: dialog.accept())
    public_page.get_by_role("button", name="Withdraw request", exact=True).click()
    expect(public_page.get_by_text("Your request has been withdrawn.", exact=True)).to_be_visible(timeout=10000)
    expect(public_page.get_by_role("heading", name="Submit another request")).to_be_visible()
    expect(public_page.locator(".admin-sidebar")).to_have_count(0)
    public_page.get_by_role("button", name="Sign out", exact=True).click()
    expect(public_page.get_by_role("heading", name="Sign in to continue")).to_be_visible(timeout=10000)
    expect(public_page.get_by_text("You have been signed out.", exact=True)).to_be_visible()
    capture_admin_screen(public_page, "13-public-account-deletion")
    completed.append("public account-deletion route authenticates a requester, requires exact DELETE confirmation, shows status, and supports withdrawal without Admin access")
    public_page.close()

    # Login presentation remains responsive without horizontal overflow.
    for viewport, story_visible, label in [
        ({"width": 1440, "height": 900}, True, "desktop"),
        ({"width": 390, "height": 844}, False, "mobile"),
    ]:
        page = browser.new_page(viewport=viewport)
        page.goto(BASE_URL, wait_until="domcontentloaded")
        expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible()
        capture_admin_screen(page, "08-admin-login-" + label)
        story = page.locator(".login-story")
        if story_visible:
            expect(story).to_be_visible()
            expect(story.get_by_role("heading", name="Administration", level=1)).to_be_visible()
            expect(story.locator(".login-story__visual")).to_be_visible()
        else:
            expect(story).to_be_hidden()
        overflow = page.evaluate("document.documentElement.scrollWidth > window.innerWidth")
        if overflow:
            raise AssertionError(f"{label} login layout has horizontal overflow at {viewport['width']}px")
        page.close()
        completed.append(f"{label} login layout fits viewport without horizontal overflow")

    return completed

def main() -> int:
    env = os.environ.copy()
    env["VITE_SUPABASE_URL"] = SUPABASE_URL
    env["VITE_SUPABASE_PUBLISHABLE_KEY"] = PUBLISHABLE_KEY
    env["VITE_BASE_PATH"] = "/admin/"
    process = subprocess.Popen(
        ["pnpm", "dev", "--host", HOST, "--port", str(PORT), "--strictPort"],
        cwd=WEB,
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        start_new_session=True,
    )
    try:
        wait_for_server(process)
        with sync_playwright() as playwright:
            browser = playwright.chromium.launch()
            try:
                for result in run_browser_tests(browser):
                    print(f"PASS: {result}")
            finally:
                browser.close()
        print("Admin portal browser smoke tests passed (Supabase responses were mocked).")
        return 0
    finally:
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait(timeout=5)
        if process.stdout:
            output = process.stdout.read()
            if output:
                print(output, file=sys.stderr)


if __name__ == "__main__":
    raise SystemExit(main())
