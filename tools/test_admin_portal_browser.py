#!/usr/bin/env python3
"""Real-browser smoke tests for the TACResQ React Admin portal.

All Supabase requests are intercepted and answered with deterministic fixtures.
No production credentials, database writes, or live user data are used.
"""
from __future__ import annotations

import base64
import json
import os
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


def mock_supabase(page: Page, *, login: str, role: str | None = None, aal: str = "aal1") -> None:
    """Intercept only the known Auth/RPC endpoints used by this flow."""
    managed_lifecycle_events: list[dict[str, Any]] = []
    device_event_history_calls = 0
    global_device_event_calls = 0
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

    def handle(route: Route) -> None:
        nonlocal device_event_history_calls, global_device_event_calls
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
        if "/auth/v1/token" in url and "grant_type=password" in url:
            if login == "invalid":
                fulfill_json(route, {
                    "code": "invalid_credentials",
                    "msg": "Invalid login credentials",
                    "message": "Invalid login credentials",
                }, status=400)
            else:
                fulfill_json(route, fixture_session(aal))
            return

        if "/auth/v1/factors" in url:
            factors = fixture_session(aal)["user"]["factors"]
            fulfill_json(route, {
                "all": factors,
                "totp": [factor for factor in factors if factor["factor_type"] == "totp"],
                "webauthn": [factor for factor in factors if factor["factor_type"] == "webauthn"],
            })
            return

        if "/auth/v1/user" in url:
            fulfill_json(route, fixture_session(aal)["user"])
            return

        if "/rest/v1/rpc/api_me" in url and role:
            fulfill_json(route, profile_for(role))
            return

        if "/rest/v1/rpc/api_admin_list_users_page" in url:
            fulfill_json(route, {"users": [dict(managed_user)], "total_count": 1})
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

    # Invalid credentials must be reported in-page and must not open the portal.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="invalid")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible()
    expect(page.get_by_label("Email address")).to_be_visible()
    expect(page.get_by_label("Password")).to_be_visible()
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password").fill("wrong-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("alert")).to_contain_text("Invalid login credentials")
    expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible()
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    completed.append("invalid credentials show accessible error; login remains isolated")
    page.close()

    # A validly authenticated non-admin must still be denied the Admin workspace.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="valid", role="dispatcher")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password").fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("heading", name="Dispatch is handled in the Android app.")).to_be_visible(timeout=10000)
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    expect(page.get_by_role("heading", name="Administrator sign in")).to_have_count(0)
    page.get_by_role("button", name="Sign out").click()
    expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible(timeout=10000)
    completed.append("authenticated dispatcher is denied; sign-out returns to login")
    page.close()

    # Requester/responder accounts must not enter the Admin workspace either.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="valid", role="requester")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password").fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("heading", name="Administrator access is required.")).to_be_visible(timeout=10000)
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    page.close()
    completed.append("requester role cannot enter the Admin workspace")

    # Admin credentials alone must not bypass the verified TOTP gate.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    failed_requests: list[str] = []
    requests_in_flight: dict[str, str] = {}
    page.on("request", lambda request: requests_in_flight.__setitem__(request.url, request.method))
    page.on("requestfinished", lambda request: requests_in_flight.pop(request.url, None))
    page.on("requestfailed", lambda request: (
        failed_requests.append(f"{request.method} {request.url}: {request.failure}"),
        requests_in_flight.pop(request.url, None),
    ))
    mock_supabase(page, login="valid", role="admin")
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password").fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    try:
        expect(page.get_by_role("heading", name="Verify your identity")).to_be_visible(timeout=10000)
    except AssertionError as error:
        raise AssertionError(
            f"Admin MFA gate did not reach verification. Body: {page.locator('body').inner_text()} "
            f"Failed requests: {failed_requests} In-flight requests: {requests_in_flight}"
        ) from error
    expect(page.get_by_text("Enter the current six-digit code from Google Authenticator")).to_be_visible()
    expect(page.locator(".admin-sidebar")).to_have_count(0)
    completed.append("admin session remains behind MFA until TOTP verification")
    page.close()

    # A session already verified at AAL2 must enter the actual Admin console,
    # load protected dashboard records, and display read-only service health.
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    mock_supabase(page, login="valid", role="admin", aal="aal2")
    page.route(
        f"http://{HOST}:{PORT}/up",
        lambda route: route.fulfill(status=200, body="ok"),
    )
    page.goto(BASE_URL, wait_until="domcontentloaded")
    page.get_by_label("Email address").fill("admin@example.test")
    page.get_by_label("Password").fill("fixture-password")
    page.get_by_role("button", name="Open admin portal").click()
    expect(page.get_by_role("heading", name="Overview")).to_be_visible(timeout=15000)
    expect(page.get_by_role("navigation", name="Admin sections")).to_be_visible()
    expect(page.get_by_role("heading", name="Dependency reachability")).to_be_visible()
    expect(page.get_by_text("All three dependencies responded within the probe threshold")).to_be_visible(timeout=10000)
    expect(page.get_by_text("No events are recorded in the integrated investigation sources today.")).to_be_visible()
    expect(page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="User management")).to_be_visible()
    completed.append("verified AAL2 administrator reaches the live Admin console with mocked read-only dashboard data")

    # Exercise the real user directory and role-change dialog without writing
    # a role change. The reason and changed-role requirements must gate submit.
    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="User management").click()
    expect(page.get_by_role("heading", name="User management").first).to_be_visible()
    expect(page.get_by_role("table", name="Administrator account directory")).to_be_visible()
    expect(page.get_by_text("Test Requester")).to_be_visible()
    expect(page.get_by_text("requester@example.test")).to_be_visible()
    page.get_by_role("button", name="View details for Test Requester").click()
    expect(page.get_by_role("heading", name="Authentication sessions")).to_be_visible()
    page.get_by_role("button", name="View sessions").click()
    expect(page.get_by_text("No session records were returned for this account by the selected source.")).to_be_visible(timeout=10000)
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
    expect(
        page.get_by_role("row").filter(has_text="Test Requester").get_by_text("Responder")
    ).to_be_visible(timeout=10000)
    expect(page.get_by_text("Test Requester's role changed from Requester to Responder. The action was recorded in the audit log.")).to_be_visible()
    completed.append("user directory, reason validation, role-change RPC confirmation, and refreshed role state work with an isolated mock")

    # Suspension and reactivation must each require a reason and reflect the
    # confirmed account state returned by the protected RPC.
    page.get_by_role("button", name="Suspend account for Test Requester").click()
    suspend_dialog = page.get_by_role("dialog", name="Suspend account")
    expect(suspend_dialog).to_be_visible()
    suspend_confirm = suspend_dialog.get_by_role("button", name="Confirm status change")
    expect(suspend_confirm).to_be_disabled()
    suspend_dialog.locator("#admin-lifecycle-reason").fill("Temporary account suspension")
    expect(suspend_confirm).to_be_enabled()
    suspend_confirm.click()
    expect(suspend_dialog).to_have_count(0, timeout=10000)
    expect(page.locator("#admin-account-directory-table").get_by_text("Suspended")).to_be_visible(timeout=10000)
    expect(page.get_by_text("Test Requester was suspended. The action was recorded in lifecycle history.")).to_be_visible()

    page.get_by_role("button", name="Reactivate account for Test Requester").click()
    reactivate_dialog = page.get_by_role("dialog", name="Reactivate account")
    expect(reactivate_dialog).to_be_visible()
    reactivate_confirm = reactivate_dialog.get_by_role("button", name="Confirm status change")
    expect(reactivate_confirm).to_be_disabled()
    reactivate_dialog.locator("#admin-lifecycle-reason").fill("Account access reinstated")
    expect(reactivate_confirm).to_be_enabled()
    reactivate_confirm.click()
    expect(reactivate_dialog).to_have_count(0, timeout=10000)
    expect(page.locator("#admin-account-directory-table").get_by_text("Active")).to_be_visible(timeout=10000)
    expect(page.get_by_text("Test Requester was reactivated. The action was recorded in lifecycle history.")).to_be_visible()
    completed.append("suspension and reactivation require reasons, call protected RPCs, and refresh the confirmed account state")

    # The same verified Admin session can open the unified read-only audit feed.
    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Activity log").click()
    expect(page.get_by_role("heading", name="Activity log", level=2)).to_be_visible()
    suspension_card = page.locator(".audit-event-card").filter(has_text="Test Requester account suspended")
    expect(suspension_card).to_be_visible(timeout=10000)
    suspension_card.get_by_role("button", name="View details for Test Requester account suspended").click()
    expect(suspension_card.locator(".audit-event-card__details").get_by_text("Temporary account suspension")).to_be_visible()
    reactivation_card = page.locator(".audit-event-card").filter(has_text="Test Requester account reactivated")
    expect(reactivation_card).to_be_visible(timeout=10000)
    reactivation_card.get_by_role("button", name="View details for Test Requester account reactivated").click()
    expect(reactivation_card.locator(".audit-event-card__details").get_by_text("Account access reinstated")).to_be_visible()
    completed.append("Activity Log includes account lifecycle records in the unified protected feed")
    page.get_by_label("Source").select_option("api_operation_logs")
    page.get_by_label("Search activity log").fill("failure")
    expect(page.get_by_text("API operation auth.get_user (failure)")).to_be_visible(timeout=10000)
    page.get_by_role("button", name="View details for API operation auth.get_user (failure)").click()
    expect(page.get_by_text("UPSTREAM_UNAVAILABLE")).to_be_visible()
    page.get_by_label("Search activity log").fill("rejected")
    expect(page.get_by_text("API operation auth.get_user (rejected)")).to_be_visible(timeout=10000)
    page.get_by_role("button", name="View details for API operation auth.get_user (rejected)").click()
    expect(page.get_by_text("AUTH_DENIED")).to_be_visible()
    page.get_by_role("button", name="Clear filters").click()
    expect(page.get_by_text("Test Requester account suspended")).to_be_visible(timeout=10000)
    completed.append("Activity Log searches bounded API failure and rejection events using the source and text filters")

    # Aggregate analytics and CSV export use validated reporting data only.
    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Analytics & reports").click()
    expect(page.get_by_role("heading", name="Request performance")).to_be_visible()
    expect(page.locator(".admin-analytics-metrics article strong")).to_have_text("1", timeout=10000)
    expect(page.get_by_role("heading", name="Request status distribution")).to_be_visible()
    expect(page.get_by_role("heading", name="Time to first assignment")).to_be_visible()
    expect(page.get_by_role("heading", name="Daily requests")).to_be_visible()
    with page.expect_download() as download_info:
        page.get_by_role("button", name="Export incident performance report as CSV").click()
    download = download_info.value
    if not download.suggested_filename.endswith(".csv"):
        raise AssertionError(f"Analytics export did not produce a CSV: {download.suggested_filename}")
    expect(page.locator(".admin-analytics-export-notice")).to_contain_text("Export prepared:")
    completed.append("analytics page renders validated aggregate metrics and exports a CSV")

    # Cover the remaining Admin workspaces. These pages are intentionally
    # transparent when a workflow is guidance-only rather than live-connected.
    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Security").click()
    expect(page.get_by_role("heading", name="Security overview")).to_be_visible()
    expect(page.get_by_role("heading", name="WebAuthn passkeys")).to_be_visible()
    passkey_panel = page.locator(".admin-passkeys")
    expect(passkey_panel).to_contain_text("Google Authenticator TOTP")
    expect(passkey_panel.get_by_role("button", name="Register passkey")).to_be_visible()
    expect(passkey_panel.get_by_text("Browser test passkey")).to_be_visible()
    page.once("dialog", lambda dialog: dialog.accept())
    passkey_panel.get_by_role("button", name="Remove WebAuthn factor Browser test passkey").click()
    expect(passkey_panel.get_by_label("Google Authenticator code")).to_be_visible()
    expect(passkey_panel.get_by_role("button", name="Confirm removal")).to_be_disabled()
    passkey_panel.get_by_role("button", name="Cancel").click()
    completed.append("Admin Security renders WebAuthn MFA and requires fresh TOTP to remove a lost passkey")
    expect(page.get_by_role("heading", name="Device security")).to_be_visible()
    device_panel = page.locator(".admin-device-security")
    expect(device_panel.get_by_text("Test Android Device")).to_be_visible(timeout=10000)
    expect(device_panel.get_by_text("Account role: requester")).to_be_visible()
    expect(device_panel.locator(".admin-device-security__footnote")).to_be_visible()
    global_events = device_panel.locator(".admin-device-security__global-events")
    expect(global_events.get_by_role("heading", name="Security events & alerts")).to_be_visible()
    expect(global_events.get_by_text("suspicious activity")).to_be_visible(timeout=10000)
    expect(global_events.get_by_text("high", exact=True).first).to_be_visible()
    expect(global_events.get_by_text("Synthetic repeated proof failures").first).to_be_visible()
    expect(global_events.get_by_text("Request trace · 0123456789abcdef0123456789abcdef").first).to_be_visible()
    expect(global_events.get_by_text("Auth session · 11111111-2222-4333-8444-555555555555").first).to_be_visible()
    expect(global_events.get_by_role("button", name="Find session activity").first).to_be_visible()
    expect(global_events.get_by_text("51 recorded events")).to_be_visible()
    expect(global_events.get_by_text("page 1", exact=False)).to_be_visible()
    global_events.get_by_role("button", name="Next").click()
    expect(global_events.get_by_text("page 2", exact=False)).to_be_visible(timeout=5000)
    global_events.get_by_role("button", name="Next").click()
    expect(global_events.get_by_text("page 3", exact=False)).to_be_visible(timeout=5000)
    global_events.get_by_role("button", name="Previous").click()
    expect(global_events.get_by_text("page 2", exact=False)).to_be_visible(timeout=5000)
    global_events.get_by_role("button", name="Previous").click()
    expect(global_events.get_by_text("page 1", exact=False)).to_be_visible(timeout=5000)
    completed.append("Security Center displays global event evidence and supports validated Next/Previous paging across three pages")

    # A failed history request must not be rendered as an empty successful history.
    device_panel.get_by_role("button", name="Verification history").click()
    expect(device_panel.get_by_role("alert")).to_contain_text("Verification history could not be loaded", timeout=10000)
    expect(device_panel.get_by_role("alert")).not_to_contain_text("Synthetic device history outage")
    device_panel.get_by_role("button", name="Retry history").click()
    expect(device_panel.get_by_text("session revoked")).to_be_visible(timeout=10000)
    history_panel = device_panel.locator(".admin-device-security__history")
    expect(history_panel.get_by_text("Auth sessions terminated: Yes")).to_be_visible()
    expect(history_panel.get_by_role("button", name="Find session activity")).to_be_visible()
    with page.expect_download() as device_history_download:
        history_panel.get_by_role("button", name="Export all history").click()
    exported_device_history = Path(device_history_download.value.path()).read_text(encoding="utf-8-sig")
    assert "auth_session_id" in exported_device_history
    assert "22222222-3333-4444-8555-666666666666" in exported_device_history
    completed.append("device security history CSV retains the Auth-session correlation reference")
    global_events.get_by_role("button", name="Find session activity").first.click()
    expect(page.get_by_role("heading", name="Activity log", level=2)).to_be_visible(timeout=10000)
    expect(page.get_by_label("Search activity log")).to_have_value(
        "11111111-2222-4333-8444-555555555555"
    )
    completed.append("global device security alert opens Activity Log with the exact Auth-session correlation filter")
    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Security").click()
    expect(page.get_by_role("heading", name="Device security")).to_be_visible(timeout=10000)
    completed.append("device history distinguishes failed reads from a verified empty event list and retries safely")

    # Exercise the protected Admin revocation flow with a reason and a
    # server-confirmed response before testing stale-snapshot failure handling.
    revoke_trigger = device_panel.get_by_role("button", name="Revoke device registration")
    revoke_trigger.click()
    revoke_dialog = device_panel.get_by_role("dialog")
    expect(revoke_dialog.locator(":focus")).to_have_count(1)
    # Escape closes a pending confirmation and restores focus to its trigger.
    revoke_dialog.press("Escape")
    expect(device_panel.get_by_role("dialog")).to_have_count(0)
    expect(revoke_trigger).to_be_focused()

    revoke_trigger.click()
    revoke_dialog = device_panel.get_by_role("dialog")
    confirm_revoke = revoke_dialog.get_by_role("button", name="Confirm revocation")
    expect(confirm_revoke).to_be_disabled()
    revoke_dialog.get_by_label("Reason (10–500 characters)").fill("Approved device ownership recovery")
    expect(confirm_revoke).to_be_enabled()
    # Tab navigation wraps at both ends of the modal's focusable controls.
    page.keyboard.press("Shift+Tab")
    page.keyboard.press("Shift+Tab")
    expect(confirm_revoke).to_be_focused()
    page.keyboard.press("Tab")
    expect(revoke_dialog.get_by_role("button", name="Close")).to_be_focused()
    confirm_revoke.click()
    expect(device_panel.get_by_text(
        "Device registration revoked and 1 associated registry binding(s) marked revoked. Existing Supabase Auth sessions were not terminated."
    )).to_be_visible(timeout=10000)
    expect(device_panel.locator(".admin-device-security__state")).to_have_text("revoked")
    completed.append("Admin device revocation requires a reason, confirms the protected RPC result, and refreshes trust state")

    # Confirm a successful refresh first, then force a separate failure so
    # the stale snapshot timestamp and session interpretation are cleared.
    device_panel.get_by_role("button", name="Refresh", exact=True).click()
    expect(device_panel.get_by_text("Test Android Device")).to_be_visible(timeout=10000)
    device_panel.get_by_role("textbox", name="Search registered devices and accounts").fill("__test_inventory_failure__")
    expect(device_panel.get_by_role("alert")).to_contain_text("Device inventory could not be loaded", timeout=10000)
    expect(device_panel.get_by_role("alert")).not_to_contain_text("Synthetic device inventory outage")
    expect(device_panel.get_by_text("Not yet retrieved")).to_be_visible()
    expect(device_panel.locator(".admin-device-security__footnote")).to_have_count(0)
    completed.append("failed device inventory refresh clears stale snapshot timestamp and session semantics")
    expect(page.get_by_role("heading", name="Recent authentication and device-security events")).to_be_visible()
    expect(page.get_by_role("heading", name="Admin access review")).to_be_visible()
    expect(page.get_by_text("Elevated (AAL2)")).to_be_visible(timeout=10000)
    expect(page.locator(".admin-security-status__factor-list strong")).to_have_text("Test authenticator", timeout=10000)
    completed.append("Security workspace renders verified TOTP/AAL2 state and authentication/access-review sections")

    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Settings").click()
    expect(page.get_by_role("heading", name="General & appearance")).to_be_visible()
    page.get_by_label("Layout density").select_option("compact")
    page.get_by_role("button", name="Save preferences").click()
    expect(page.locator(".admin-banner--success")).to_contain_text("Your Admin display preferences were saved on this device.")
    page.get_by_role("navigation", name="Settings pages").get_by_role("button", name="Accessibility").click()
    expect(page.locator("#admin-settings-title")).to_have_text("Accessibility")
    page.get_by_label("Reduce motion").check()
    page.get_by_role("button", name="Save preferences").click()
    page.get_by_role("navigation", name="Settings pages").get_by_role("button", name="Notifications").click()
    expect(page.get_by_role("heading", name="Notifications")).to_be_visible()
    expect(page.get_by_text("Automatic queue execution")).to_be_visible()
    page.get_by_role("navigation", name="Settings pages").get_by_role("button", name="Privacy & data").click()
    expect(page.get_by_role("heading", name="Privacy & data")).to_be_visible()
    expect(page.get_by_text("Formal request intake and case register")).to_be_visible()
    completed.append("Settings saves local display/accessibility preferences and clearly marks notification/privacy workflows not connected")

    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Data & continuity").click()
    expect(page.get_by_role("heading", name="Backup & recovery readiness")).to_be_visible()
    expect(page.get_by_role("heading", name="Recorded evidence")).to_be_visible()
    expect(page.get_by_text("synthetic-db-backup-002")).to_be_visible()
    with page.expect_download() as recovery_download:
        page.get_by_role("button", name="Export recovery evidence CSV").click()
    recovery_file = Path(recovery_download.value.path()).read_bytes()
    if not recovery_file.startswith(b"\xef\xbb\xbf"):
        raise AssertionError("Recovery evidence CSV must include a UTF-8 BOM.")
    recovery_csv = recovery_file.decode("utf-8-sig")
    if "'=1+1" not in recovery_csv or "synthetic-db-backup-002" not in recovery_csv:
        raise AssertionError("Recovery evidence CSV must export all rows and neutralize spreadsheet formulas.")
    if recovery_csv.count("\r\n") != 2:
        raise AssertionError("Recovery evidence CSV must contain exactly one header and two complete rows.")
    page.locator(".admin-recovery-evidence__list-heading").get_by_label("System").select_option("other")
    expect(page.get_by_text("No operator-attested recovery evidence has been recorded for this filter.")).to_be_visible()
    page.get_by_role("button", name="Export recovery evidence CSV").click()
    expect(page.get_by_role("alert")).to_contain_text("No partial CSV was created")
    completed.append("Recovery evidence CSV exports complete synthetic pages, neutralizes formulas, and fails closed on inconsistent source pages")
    expect(page.get_by_text("Recovery capability is not currently verified.")).to_be_visible()
    page.get_by_role("navigation", name="Data and continuity views").get_by_role("button", name="Attachment safeguards").click()
    expect(page.get_by_role("heading", name="Attachment storage safeguards")).to_be_visible()
    expect(page.get_by_text("PROTECTED LIVE INVENTORY")).to_be_visible()
    expect(page.get_by_role("heading", name="Incident-chat Storage snapshot")).to_be_visible()
    expect(page.get_by_text("Read-only aggregate metadata from Supabase Storage, incident messages, and upload reservations.")).to_be_visible()
    expect(page.get_by_role("heading", name="Successful upload events")).to_be_visible()
    expect(page.get_by_role("heading", name="Storage object deletion events")).to_be_visible()
    expect(page.get_by_role("heading", name="Verified attachment download responses")).to_be_visible()
    expect(page.get_by_text("Synthetic uploader").first).to_be_visible()
    upload_pager = page.locator('[aria-label="Upload event pages"]')
    expect(upload_pager).to_contain_text("Page 1 of 2")
    upload_pager.get_by_role("button", name="Next").click()
    expect(upload_pager).to_contain_text("Page 2 of 2")
    upload_pager.get_by_role("button", name="Previous").click()
    expect(upload_pager).to_contain_text("Page 1 of 2")
    completed.append("Attachment upload history paginates independently while aggregate inventory is unavailable; deletion/download streams retain their own empty states")

    page.get_by_role("navigation", name="Admin sections").get_by_role("button", name="Help & about").click()
    expect(page.get_by_role("heading", name="Admin help centre")).to_be_visible()
    page.get_by_label("Search Admin guidance").fill("authenticator")
    expect(page.get_by_role("heading", name="Security & authenticator")).to_be_visible()
    expect(page.get_by_role("heading", name="User management")).to_be_hidden()
    completed.append("Help centre search filters guidance and hides unrelated workspace cards")

    # The authenticated Admin shell must also remain usable on a narrow screen.
    page.set_viewport_size({"width": 390, "height": 844})
    expect(page.get_by_role("button", name="Open navigation")).to_be_visible()
    has_no_horizontal_overflow = page.evaluate(
        "() => document.documentElement.scrollWidth <= window.innerWidth"
    )
    if not has_no_horizontal_overflow:
        raise AssertionError("The authenticated Admin workspace overflows horizontally at 390px.")
    page.get_by_role("button", name="Open navigation").click()
    mobile_navigation = page.get_by_role("dialog", name="Primary navigation")
    expect(mobile_navigation).to_be_visible()
    mobile_navigation.get_by_role("button", name="User management").click()
    expect(mobile_navigation).to_have_count(0)
    expect(page.get_by_role("heading", name="User management").first).to_be_visible()
    completed.append("authenticated Admin workspace fits a 390px viewport and mobile navigation opens, routes, and closes")
    page.close()

    # Check both responsive layouts on the real login screen.
    for viewport, story_visible, label in [
        ({"width": 1440, "height": 900}, True, "desktop"),
        ({"width": 390, "height": 844}, False, "mobile"),
    ]:
        page = browser.new_page(viewport=viewport)
        page.goto(BASE_URL, wait_until="domcontentloaded")
        expect(page.get_by_role("heading", name="Administrator sign in")).to_be_visible()
        story = page.locator(".login-story")
        if story_visible:
            expect(story).to_be_visible()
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
