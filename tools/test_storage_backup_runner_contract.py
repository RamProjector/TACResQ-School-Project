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

    def test_procedure_explains_storage_and_recovery_boundaries(self):
        self.assertIn("disabled-by-default scheduled off-site backup runner", PROCEDURE)
        self.assertIn("Auth, bucket policies, and database metadata", SCRIPT)
        self.assertIn("isolated test bucket/project", PROCEDURE)
        self.assertNotIn("storage rm", SCRIPT)
        self.assertNotIn("storage mv", SCRIPT)


if __name__ == "__main__":
    unittest.main()
