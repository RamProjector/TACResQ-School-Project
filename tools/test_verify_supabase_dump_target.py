#!/usr/bin/env python3
"""Regression tests for remote-target verification in the database-only backup runner."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
HELPER = ROOT / "tools/verify_supabase_dump_target.py"
DATABASE_URL = "postgresql://postgres.kttguamhznoflzagfutr@aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require"


class BackupRunnerWiringTests(unittest.TestCase):
    def test_every_dump_is_remote_and_checked_before_packaging(self):
        script = (ROOT / "tools/backup_supabase_postgres.sh").read_text(encoding="utf-8")
        self.assertEqual(script.count('supabase db dump --remote="$SUPABASE_DB_URL"'), 3)
        for log_name in ("roles.log", "schema.log", "data.log"):
            self.assertEqual(script.count(f'verify_remote_dump_target "$LOG_DIR/{log_name}"'), 1)
        self.assertIn('--verify "$WORK_DIR/manifest.json"', script)
        self.assertLess(script.index('--verify "$WORK_DIR/manifest.json"'), script.index('tar -C "$WORK_DIR" -czf'))
        self.assertNotIn("supabase db reset", script)
        self.assertNotIn("supabase db push", script)
        self.assertIn("Metadata.sha256", script)
        self.assertIn("Metadata.\\"project-ref\\"", script)
        self.assertIn("Metadata.\\"backup-format\\"", script)
        self.assertIn("remote_sha256_metadata", script)



class RemoteDumpTargetTests(unittest.TestCase):
    def run_check(self, log_text: str | None, url: str = DATABASE_URL) -> subprocess.CompletedProcess[str]:
        with tempfile.TemporaryDirectory() as directory:
            log = Path(directory) / "dump.log"
            if log_text is not None:
                log.write_text(log_text, encoding="utf-8")
            return subprocess.run(
                [sys.executable, str(HELPER), str(log)],
                env={**os.environ, "SUPABASE_DB_URL": url},
                text=True,
                capture_output=True,
                check=False,
            )

    def test_accepts_exact_remote_database_host(self):
        result = self.run_check(
            "Target: remote database (aws-0-ap-southeast-1.pooler.supabase.com:5432)\n"
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stderr, "")

    def test_rejects_local_stack_target(self):
        result = self.run_check("Target: local stack (127.0.0.1:54322)\n")
        self.assertNotEqual(result.returncode, 0)

    def test_rejects_different_remote_host(self):
        result = self.run_check("Target: remote database (other.pooler.supabase.com:5432)\n")
        self.assertNotEqual(result.returncode, 0)

    def test_rejects_host_that_only_contains_expected_host_as_suffix(self):
        expected = "aws-0-ap-southeast-1.pooler.supabase.com"
        result = self.run_check(f"Target: remote database (other.{expected}:5432)\n")
        self.assertNotEqual(result.returncode, 0)

    def test_rejects_missing_target_diagnostic(self):
        result = self.run_check("Dumping schemas from remote database...\n")
        self.assertNotEqual(result.returncode, 0)

    def test_rejects_missing_log(self):
        result = self.run_check(None)
        self.assertNotEqual(result.returncode, 0)

    def test_rejects_database_url_without_host(self):
        result = self.run_check("Target: remote database (localhost:5432)\n", "not-a-url")
        self.assertNotEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main()
