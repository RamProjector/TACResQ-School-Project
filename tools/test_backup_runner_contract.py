#!/usr/bin/env python3
"""Static safety contract for the database-only Supabase backup runner."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = (ROOT / "tools/backup_supabase_postgres.sh").read_text(encoding="utf-8")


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

    def test_runner_is_database_only_and_non_destructive(self):
        self.assertNotIn("supabase db reset", SCRIPT)
        self.assertNotIn("supabase db push", SCRIPT)
        self.assertNotIn("storage cp", SCRIPT)
        self.assertIn("Supabase-managed Auth/Storage schemas", SCRIPT)


if __name__ == "__main__":
    unittest.main()
