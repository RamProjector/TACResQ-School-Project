#!/usr/bin/env python3
"""Static safety contract for the database-only Supabase backup runner."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = (ROOT / "tools/backup_supabase_postgres.sh").read_text(encoding="utf-8")
WORKFLOW = (ROOT / ".github/workflows/postgres-database-backup.yml").read_text(encoding="utf-8")


class BackupRunnerContractTests(unittest.TestCase):
    def test_all_database_exports_use_the_explicit_project_remote_url(self):
        self.assertEqual(SCRIPT.count('supabase db dump --remote="$SUPABASE_DB_URL"'), 3)
        self.assertIn('expected_user = "postgres.kttguamhznoflzagfutr"', SCRIPT)
        self.assertIn('db.hostname.endswith(".pooler.supabase.com")', SCRIPT)
        self.assertIn("db.port != 5432", SCRIPT)
        self.assertIn('db.path != "/postgres"', SCRIPT)
        self.assertIn('ssl_modes[0].lower() not in ("require", "verify-ca", "verify-full")', SCRIPT)
        self.assertNotIn("verify_supabase_dump_target.py", SCRIPT)
        self.assertNotIn("--local", SCRIPT)
        self.assertNotIn("--linked", SCRIPT)

    def test_each_dump_is_followed_by_manifest_validation_before_archiving(self):
        self.assertIn('--verify "$WORK_DIR/manifest.json"', SCRIPT)
        self.assertLess(
            SCRIPT.index('--verify "$WORK_DIR/manifest.json"'),
            SCRIPT.index('tar -C "$WORK_DIR" -czf'),
        )
        self.assertIn("schema.sql data.sql roles.sql manifest.json", SCRIPT)

    def test_encrypted_remote_object_is_metadata_and_byte_verified(self):
        for marker in (
            "Metadata.sha256",
            'Metadata."project-ref"',
            'Metadata."backup-format"',
            "remote_sha256_metadata",
            "remote_project_metadata",
            "remote_format_metadata",
            'sha256sum "$downloaded"',
            '[[ "$remote_sha256" == "$cipher_sha256" ]]',
        ):
            self.assertIn(marker, SCRIPT)

    def test_remote_object_key_prefix_and_run_metadata_are_validated_before_dump(self):
        validation = SCRIPT.index("S3_PREFIX contains unsupported characters or is too long")
        dump = SCRIPT.index('supabase db dump --remote="$SUPABASE_DB_URL"')
        self.assertLess(validation, dump)
        for marker in (
            '\"$segment\" != "."',
            '\"$segment\" != ".."',
            'S3_PREFIX contains an empty path segment',
            'GITHUB_RUN_ID contains unsupported characters',
            'GITHUB_RUN_ATTEMPT contains unsupported characters',
        ):
            self.assertIn(marker, SCRIPT)


    def test_source_commit_and_destination_namespace_are_validated_before_dump(self):
        validation = SCRIPT.index("GITHUB_SHA must be a hexadecimal commit identifier")
        dump = SCRIPT.index('supabase db dump --remote="$SUPABASE_DB_URL"')
        self.assertLess(validation, dump)
        self.assertIn('source_commit="${GITHUB_SHA:-}"', SCRIPT)
        self.assertIn('--commit "$source_commit"', SCRIPT)
        self.assertIn('S3_PREFIX contains an empty path segment', SCRIPT)

    def test_behavioral_runner_harness_is_required_in_ci(self):
        harness = ROOT / "tools/test_backup_supabase_postgres_runner.py"
        self.assertTrue(harness.is_file())
        ci = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        self.assertIn("test_backup_supabase_postgres_runner.py", ci)
        source = harness.read_text(encoding="utf-8")
        for marker in (
            "test_success_exports_all_components_and_verifies_remote_ciphertext",
            "test_fake_supabase_cli_fixture_reports_the_pinned_version",
            "test_database_dump_failure_redacts_connection_string_and_prevents_upload",
            "test_invalid_connection_and_destination_prefix_fail_before_dump",
            "test_unexpected_cli_version_fails_before_dump",
            "test_upload_failure_does_not_report_success_or_leave_workspace",
            "test_remote_ciphertext_tampering_is_detected",
            "test_remote_metadata_mismatch_is_rejected_before_readback_success",
            "test_docker_unavailable_fails_before_database_export",
            "FAKE_S3_ROOT",
            "synthetic-database-password-must-never-be-logged",
        ):
            self.assertIn(marker, source)
        self.assertIn("production credentials", source)
        self.assertIn("real database", source)
        self.assertIn("remote object store", source)

    def test_scheduled_workflow_is_disabled_by_default_and_uses_secret_inputs(self):
        self.assertIn("if: vars.POSTGRES_BACKUP_ENABLED == 'true'", WORKFLOW)
        for marker in (
            "secrets.SUPABASE_DB_URL",
            "secrets.BACKUP_AGE_RECIPIENT",
            "secrets.S3_ACCESS_KEY_ID",
            "secrets.S3_SECRET_ACCESS_KEY",
            "vars.S3_ENDPOINT_URL",
            "vars.S3_BUCKET",
            "vars.S3_REGION",
        ):
            self.assertIn(marker, WORKFLOW)
        self.assertIn("workflow_dispatch:", WORKFLOW)
        self.assertIn('cron: "0 18 * * *"', WORKFLOW)

    def test_runner_is_database_only_and_non_destructive(self):
        self.assertNotIn("supabase db reset", SCRIPT)
        self.assertNotIn("supabase db push", SCRIPT)
        self.assertNotIn("storage cp", SCRIPT)
        self.assertIn("Supabase-managed Auth/Storage schemas", SCRIPT)


if __name__ == "__main__":
    unittest.main()
