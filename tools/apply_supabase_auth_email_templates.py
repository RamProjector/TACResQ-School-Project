#!/usr/bin/env python3
"""Safely preview or apply TACResQ Supabase Auth email templates via Management API.

Dry-run is the default. Production writes require --apply, a project ref, and
SUPABASE_ACCESS_TOKEN in the process environment. Security-notification enable
flags, SMTP settings, and redirect allowlists are intentionally not modified.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
TEMPLATES = ROOT / "supabase" / "templates"
EXPECTED_PROJECT_REF = "kttguamhznoflzagfutr"

TEMPLATE_SETTINGS = {
    "confirmation.html": ("mailer_subjects_confirmation", "Confirm your TACResQ email address"),
    "invite.html": ("mailer_subjects_invite", "You are invited to TACResQ"),
    "magic-link.html": ("mailer_subjects_magic_link", "Your TACResQ sign-in link"),
    "email-change.html": ("mailer_subjects_email_change", "Confirm your TACResQ email change"),
    "recovery.html": ("mailer_subjects_recovery", "Reset your TACResQ password"),
    "reauthentication.html": ("mailer_subjects_reauthentication", "{{ .Token }} is your TACResQ verification code"),
    "password-changed-notification.html": ("mailer_subjects_password_changed_notification", "Your TACResQ password was changed"),
    "email-changed-notification.html": ("mailer_subjects_email_changed_notification", "Your TACResQ email address was changed"),
    "phone-changed-notification.html": ("mailer_subjects_phone_changed_notification", "Your TACResQ phone number was changed"),
    "mfa-factor-enrolled-notification.html": ("mailer_subjects_mfa_factor_enrolled_notification", "A TACResQ verification method was added"),
    "mfa-factor-unenrolled-notification.html": ("mailer_subjects_mfa_factor_unenrolled_notification", "A TACResQ verification method was removed"),
    "identity-linked-notification.html": ("mailer_subjects_identity_linked_notification", "A sign-in method was linked to TACResQ"),
    "identity-unlinked-notification.html": ("mailer_subjects_identity_unlinked_notification", "A sign-in method was removed from TACResQ"),
}


def build_payload() -> dict[str, str]:
    payload: dict[str, str] = {}
    for filename, (subject_key, subject) in TEMPLATE_SETTINGS.items():
        path = TEMPLATES / filename
        if not path.is_file():
            raise SystemExit(f"Missing template file: {path.relative_to(ROOT)}")
        content_key = "mailer_templates_" + subject_key.removeprefix("mailer_subjects_") + "_content"
        payload[subject_key] = subject
        payload[content_key] = path.read_text(encoding="utf-8")
    return payload


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project-ref", help="Supabase project reference (required with --apply)")
    parser.add_argument("--apply", action="store_true", help="PATCH the hosted project's Auth email settings")
    args = parser.parse_args()

    payload = build_payload()
    print(f"Prepared {len(TEMPLATE_SETTINGS)} email templates ({len(payload)} Auth config fields).")
    for filename, (subject_key, _) in TEMPLATE_SETTINGS.items():
        content_key = "mailer_templates_" + subject_key.removeprefix("mailer_subjects_") + "_content"
        print(f"- {filename}: {subject_key}, {content_key}")

    if not args.apply:
        print("Dry run only. No network request or Supabase setting change was made.")
        print("Add --apply and --project-ref only when the deployment and rollback plan are approved.")
        return 0

    project_ref = (args.project_ref or "").strip()
    access_token = os.environ.get("SUPABASE_ACCESS_TOKEN", "").strip()
    if project_ref != EXPECTED_PROJECT_REF:
        raise SystemExit(f"--apply is restricted to the TACResQ Supabase project ({EXPECTED_PROJECT_REF}).")
    if not access_token:
        raise SystemExit("--apply requires SUPABASE_ACCESS_TOKEN in the environment; do not pass it as a command-line argument.")

    url = f"https://api.supabase.com/v1/projects/{project_ref}/config/auth"
    request = Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "Authorization": f"Bearer {access_token}",
            "Content-Type": "application/json",
            "Accept": "application/json",
        },
        method="PATCH",
    )
    try:
        with urlopen(request, timeout=30) as response:
            status = response.status
            response.read()
    except HTTPError as error:
        raise SystemExit(f"Supabase Management API rejected the template update (HTTP {error.code}); response body withheld.") from None
    except URLError:
        raise SystemExit("Could not reach the Supabase Management API; no success is claimed.") from None

    if status < 200 or status >= 300:
        raise SystemExit(f"Supabase Management API returned HTTP {status}.")
    print("Supabase accepted the Auth template configuration update.")
    print("Verify every template in the dashboard and send real mailbox tests before declaring delivery operational.")
    print("SMTP settings, redirect allowlists, and security-notification enable flags were not modified.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
