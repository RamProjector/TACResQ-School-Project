#!/usr/bin/env python3
"""Static safety contract for scheduled encrypted Supabase Storage backups."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = (ROOT / "tools/backup_supabase_storage.sh").read_text(encoding="utf-8")
WORKFLOW = (ROOT / ".github/workflows/supabase-storage-backup.yml").read_text(encoding="utf-8")
PROCEDURE = (ROOT / "docs/security/storage-object-backup-procedure.md").read_text(encoding="utf-8")


class StorageBackupRunnerContractTests(unittest.TestCase):
    def test_runner_pins_project_bucket_and_cli_and_explicit_remote(self):
        self.assertIn('EXPECTED_PROJECT_REF="kttguamhznoflzagfutr"', SCRIPT)
        self.assertIn('EXPECTED_BUCKET="incident-chat-attachments"', SCRIPT)
        self.assertIn('EXPECTED_SUPABASE_CLI="3.3.0"', SCRIPT)
        self.assertIn('supabase storage cp "ss:///$EXPECTED_BUCKET" "$WORK_DIR/objects"', SCRIPT)
        self.assertIn('--recursive --experimental --remote="$EXPECTED_PROJECT_REF"', SCRIPT)
        self.assertNotIn("--local", SCRIPT)
        self.assertNotIn("--linked", SCRIPT)

    def test_manifest_is_verified_before_archive_and_upload(self):
        create = SCRIPT.index('--output "$WORK_DIR/manifest.json"')
        verify = SCRIPT.index('--verify "$WORK_DIR/manifest.json"')
        archive = SCRIPT.index('tar -C "$WORK_DIR" -czf')
        upload = SCRIPT.index('s3 cp "$encrypted" "$remote_uri"')
        self.assertLess(create, verify)
        self.assertLess(verify, archive)
        self.assertLess(archive, upload)
        self.assertIn('"$WORK_DIR/objects"', SCRIPT)

    def test_remote_object_key_prefix_is_validated_before_download(self):
        validation = SCRIPT.index('S3_PREFIX contains unsupported characters or is too long')
        download = SCRIPT.index('supabase storage cp "ss:///$EXPECTED_BUCKET"')
        self.assertLess(validation, download)
        for marker in (
            '\"$segment\" != "."',
            '\"$segment\" != ".."',
            'S3_PREFIX contains an empty path segment',
            'GITHUB_RUN_ID contains unsupported characters',
            'GITHUB_RUN_ATTEMPT contains unsupported characters',
        ):
            self.assertIn(marker, SCRIPT)

    def test_encryption_and_remote_copy_are_verified(self):
        for marker in (
            "age --encrypt --recipient",
            '[[ -s "$encrypted" ]]',
            "Metadata.sha256",
            'Metadata."project-ref"',
            "Metadata.bucket",
            'Metadata."backup-format"',
            '[[ "$remote_bytes" == "$cipher_bytes" ]]',
            'sha256sum "$downloaded"',
            '[[ "$remote_sha256" == "$cipher_sha256" ]]',
        ):
            self.assertIn(marker, SCRIPT)

    def test_secrets_are_environment_only_and_diagnostics_are_redacted(self):
        for name in (
            "SUPABASE_ACCESS_TOKEN",
            "BACKUP_AGE_RECIPIENT",
            "S3_ACCESS_KEY_ID",
            "S3_SECRET_ACCESS_KEY",
        ):
            self.assertIn(name, SCRIPT)
        self.assertIn('>"$LOG_DIR/storage-copy.log" 2>&1', SCRIPT)
        self.assertNotIn("set -x", SCRIPT)
        self.assertNotIn('\\${', SCRIPT)
        self.assertNotIn("echo $SUPABASE_ACCESS_TOKEN", SCRIPT)

    def test_workflow_is_disabled_until_explicit_repository_configuration(self):
        self.assertIn("if: vars.STORAGE_BACKUP_ENABLED == 'true'", WORKFLOW)
        for marker in (
            "secrets.SUPABASE_ACCESS_TOKEN",
            "secrets.BACKUP_AGE_RECIPIENT",
            "secrets.S3_ACCESS_KEY_ID",
            "secrets.S3_SECRET_ACCESS_KEY",
            "vars.S3_ENDPOINT_URL",
            "vars.S3_BUCKET",
            "vars.S3_REGION",
        ):
            self.assertIn(marker, WORKFLOW)
        self.assertIn("workflow_dispatch:", WORKFLOW)
        self.assertNotIn('\\${{', WORKFLOW)
        self.assertIn("${{ secrets.SUPABASE_ACCESS_TOKEN }}", WORKFLOW)
        self.assertIn('cron: "30 18 * * *"', WORKFLOW)

    def test_behavioral_runner_harness_is_required_in_ci(self):
        harness = ROOT / "tools/test_backup_supabase_storage_runner.py"
        self.assertTrue(harness.is_file())
        self.assertIn("test_backup_supabase_storage_runner.py", (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8"))
        source = harness.read_text(encoding="utf-8")
        for marker in (
            "test_success_uploads_and_verifies_remote_encrypted_object",
            "test_supabase_failure_does_not_leak_cli_output_or_upload_partial_backup",
            "test_remote_download_tampering_is_detected",
            "test_unexpected_cli_version_fails_before_storage_access",
            "test_unsafe_object_prefix_fails_before_storage_access",
            "FAKE_S3_ROOT",
            "synthetic-supabase-pat-must-never-be-logged",
        ):
            self.assertIn(marker, source)
        self.assertIn("No Supabase, encryption provider, S3 service, credentials, or production data", source)

    def test_procedure_explains_storage_and_recovery_boundaries(self):
        self.assertIn("disabled-by-default scheduled off-site backup runner", PROCEDURE)
        self.assertIn("Auth, bucket policies, and database metadata", SCRIPT)
        self.assertIn("isolated test bucket/project", PROCEDURE)
        self.assertNotIn("storage rm", SCRIPT)
        self.assertNotIn("storage mv", SCRIPT)


if __name__ == "__main__":
    unittest.main()
