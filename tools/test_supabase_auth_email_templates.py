#!/usr/bin/env python3
"""Static safety and wiring contract for TACResQ Supabase Auth email templates."""
from pathlib import Path
from html.parser import HTMLParser
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
TEMPLATES = ROOT / "supabase" / "templates"
EXPECTED = {
    "confirmation.html": ("{{ .ConfirmationURL }}",),
    "invite.html": ("{{ .ConfirmationURL }}",),
    "magic-link.html": ("{{ .ConfirmationURL }}",),
    "email-change.html": ("{{ .ConfirmationURL }}", "{{ .NewEmail }}"),
    "recovery.html": ("{{ .RedirectTo }}", "{{ .TokenHash }}", "type=recovery"),
    "reauthentication.html": ("{{ .Token }}",),
    "password-changed-notification.html": (),
    "email-changed-notification.html": ("{{ .OldEmail }}", "{{ .Email }}"),
    "phone-changed-notification.html": ("{{ .OldPhone }}", "{{ .Phone }}"),
    "mfa-factor-enrolled-notification.html": ("{{ .FactorType }}",),
    "mfa-factor-unenrolled-notification.html": ("{{ .FactorType }}",),
    "identity-linked-notification.html": ("{{ .Provider }}", "{{ .Email }}"),
    "identity-unlinked-notification.html": ("{{ .Provider }}", "{{ .Email }}"),
}

class TemplateParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.links = []
        self.external_assets = []
        self.images = []

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "a":
            self.links.append(values.get("href", ""))
        if tag == "img":
            self.images.append((values.get("src", ""), values.get("alt", "")))
        for key in ("src", "href"):
            value = values.get(key, "")
            if value.startswith(("http://", "https://")) and not (tag == "a" and key == "href"):
                self.external_assets.append(value)

for filename, required in EXPECTED.items():
    path = TEMPLATES / filename
    assert path.is_file(), f"missing template: {filename}"
    content = path.read_text(encoding="utf-8")
    assert content.startswith("<!doctype html>"), f"{filename} must be a complete HTML document"
    assert 'name="viewport"' in content, f"{filename} must declare a mobile viewport"
    assert "TACResQ" in content and "RESPONSE OPERATIONS" in content, f"{filename} is missing TACResQ branding"
    assert "service_role" not in content.lower() and "sb_secret_" not in content, f"{filename} must not contain secrets"
    for marker in required:
        assert marker in content, f"{filename} is missing Supabase template variable {marker}"
    parser = TemplateParser()
    parser.feed(content)
    no_action_link = filename == "reauthentication.html" or filename.endswith("-notification.html")
    assert parser.links or no_action_link, f"{filename} must include an action link"
    assert parser.images == [("https://tacresq-school-project.onrender.com/admin/tacresq-app-icon-192.png", "TACResQ logo")], f"{filename} must use the approved TACResQ logo asset"
    assert parser.external_assets == ["https://tacresq-school-project.onrender.com/admin/tacresq-app-icon-192.png"], f"{filename} may load only the approved logo asset"

recovery = (TEMPLATES / "recovery.html").read_text(encoding="utf-8")
assert "{{ .ConfirmationURL }}" not in recovery, "recovery must pass a token hash to both TACResQ clients"
assert "type=recovery" in recovery and "{{ .TokenHash }}" in recovery

app = (ROOT / "backend" / "web" / "src" / "App.tsx").read_text(encoding="utf-8")
home = (ROOT / "backend" / "web" / "src" / "pages" / "Home.tsx").read_text(encoding="utf-8")
index_html = (ROOT / "backend" / "web" / "index.html").read_text(encoding="utf-8")
deploy_script = (ROOT / "tools" / "apply_supabase_auth_email_templates.py").read_text(encoding="utf-8")
assert '<meta name="referrer" content="no-referrer" />' in index_html
assert 'parser.add_argument("--apply", action="store_true"' in deploy_script
assert 'os.environ.get("SUPABASE_ACCESS_TOKEN", "")' in deploy_script
assert 'method="PATCH"' in deploy_script
assert 'EXPECTED_PROJECT_REF = "kttguamhznoflzagfutr"' in deploy_script
assert "mailer_notifications_" not in deploy_script, "template deployment must not enable security notifications"
dry_run = subprocess.run(
    [sys.executable, str(ROOT / "tools" / "apply_supabase_auth_email_templates.py"),
     "--project-ref", "kttguamhznoflzagfutr"],
    check=True, capture_output=True, text=True,
)
assert "Prepared 13 email templates (26 Auth config fields)." in dry_run.stdout
assert "Dry run only. No network request or Supabase setting change was made." in dry_run.stdout
assert 'client.auth.verifyOtp({ token_hash: recoveryTokenHash, type: "recovery" })' in app
assert "isValidTokenHashRecoveryCallback" in app
assert '"token_hash"' in app and "clearRecoveryCallbackUrl();" in app
assert 'const ADMIN_PORTAL_RECOVERY_REDIRECT_URL = "https://tacresq-school-project.onrender.com/admin/"' in home
assert 'resetPasswordForEmail(email.trim(), { redirectTo })' in home

print("PASS: all thirteen TACResQ Auth and security-notification templates exist and use the expected Supabase variables.")
print("PASS: recovery uses a purpose-bound token hash for Android and Admin web.")
print("PASS: Admin web redeems the token hash before rendering the password update flow.")
print("PASS: templates contain no embedded credentials and load only the approved TACResQ logo asset.")
