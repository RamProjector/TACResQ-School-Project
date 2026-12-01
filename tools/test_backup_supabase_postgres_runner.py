#!/usr/bin/env python3
"""Exercise the PostgreSQL backup runner with isolated fake provider tools.

The harness runs the real shell runner and real manifest/tar/hash utilities, but
uses fake Supabase CLI, Docker, age, and S3-compatible commands. It never uses
production credentials, a real database, encryption, or a remote object store.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import subprocess
import tarfile
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/backup_supabase_postgres.sh"
SECRET_MARKER = "synthetic-database-password-must-never-be-logged"
PROJECT_REF = "kttguamhznoflzagfutr"


class PostgresBackupRunnerIntegrationTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.remote = self.root / "remote"
        self.remote.mkdir()
        self.runner_temp = self.root / "runner-temp"
        self.runner_temp.mkdir()
        self.call_log = self.root / "supabase-calls.jsonl"
        self._write_tool("docker", "#!/usr/bin/env python3\nimport os, sys\nraise SystemExit(1 if os.environ.get('FAKE_DOCKER_UNAVAILABLE') == '1' else (0 if sys.argv[1:] == ['info'] else 2))\n")
        self._write_tool("supabase", self._supabase_stub())
        self._write_tool("age", self._age_stub())
        self._write_tool("aws", self._aws_stub())
        self.env = os.environ.copy()
        self.env.update({
            "PATH": f"{self.bin}{os.pathsep}{self.env['PATH']}",
            "RUNNER_TEMP": str(self.runner_temp),
            "FAKE_S3_ROOT": str(self.remote),
            "FAKE_SUPABASE_CALL_LOG": str(self.call_log),
            "SUPABASE_DB_URL": f"postgres://postgres.{PROJECT_REF}:{SECRET_MARKER}@aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require",
            "BACKUP_AGE_RECIPIENT": "age1" + "a" * 58,
            "S3_ENDPOINT_URL": "https://objects.example.test",
            "S3_BUCKET": "tacresq-backups",
            "S3_ACCESS_KEY_ID": "synthetic-access-key",
            "S3_SECRET_ACCESS_KEY": "synthetic-secret-key",
            "S3_REGION": "ap-southeast-1",
            "S3_PREFIX": "test/tacresq/postgres",
            "GITHUB_RUN_ID": "12345",
            "GITHUB_RUN_ATTEMPT": "2",
            "GITHUB_SHA": "a" * 40,
        })

    def tearDown(self) -> None:
        self.temp.cleanup()

    def _write_tool(self, name: str, source: str) -> None:
        path = self.bin / name
        path.write_text(source, encoding="utf-8")
        path.chmod(0o700)

    @staticmethod
    def _supabase_stub() -> str:
        return textwrap.dedent("""\\
            #!/usr/bin/env python3
            import json, os, sys
            from pathlib import Path
            args = sys.argv[1:]
            if args == ["--version"]:
                version = "9.9.9" if os.environ.get("FAKE_SUPABASE_VERSION_MISMATCH") == "1" else "3.3.0"
                print("supabase cli " + version)
                raise SystemExit(0)
            if len(args) < 2 or args[:2] != ["db", "dump"]:
                raise SystemExit("unexpected Supabase command")
            with open(os.environ["FAKE_SUPABASE_CALL_LOG"], "a", encoding="utf-8") as stream:
                stream.write(json.dumps(args) + "\\\\n")
            if not any(item.startswith("--remote=") and "pooler.supabase.com" in item for item in args):
                raise SystemExit("explicit remote pooler URL missing")
            if "--file" not in args:
                raise SystemExit("dump output path missing")
            component = "roles" if "--role-only" in args else ("data" if "--data-only" in args else "schema")
            if os.environ.get("FAKE_SUPABASE_FAIL_COMPONENT") == component:
                print(os.environ.get("SUPABASE_DB_URL", "secret"))
                print("synthetic private database CLI diagnostic", file=sys.stderr)
                raise SystemExit(17)
            if component == "roles" and "--role-only" not in args:
                raise SystemExit("role export flag missing")
            if component == "data":
                if "--use-copy" not in args or "-x" not in args:
                    raise SystemExit("data export flags missing")
                if "storage.buckets_vectors" not in args or "storage.vector_indexes" not in args:
                    raise SystemExit("managed storage exclusions missing")
            output = Path(args[args.index("--file") + 1])
            output.write_text(
                {"roles": "-- synthetic custom roles\\\\nCREATE ROLE tacresq_backup_fixture;\\\\n",
                 "schema": "-- synthetic schema\\\\nCREATE TABLE public.backup_fixture(id integer);\\\\n",
                 "data": "-- synthetic row data\\\\nCOPY public.backup_fixture (id) FROM stdin;\\\\n1\\\\n\\\\.\\\\n"}[component],
                encoding="utf-8",
            )
        """)

    @staticmethod
    def _age_stub() -> str:
        return textwrap.dedent("""\\
            #!/usr/bin/env python3
            import shutil, sys
            args = sys.argv[1:]
            if len(args) != 6 or args[0] != "--encrypt" or args[1] != "--recipient" or args[3] != "--output":
                raise SystemExit("unexpected age arguments")
            shutil.copyfile(args[5], args[4])
        """)

    @staticmethod
    def _aws_stub() -> str:
        return textwrap.dedent("""\\
            #!/usr/bin/env python3
            import json, os, shutil, sys
            from pathlib import Path
            args = sys.argv[1:]
            if len(args) < 2 or args[:1] != ["--endpoint-url"] or args[1] != "https://objects.example.test":
                raise SystemExit("explicit HTTPS endpoint required")
            args = args[2:]
            root = Path(os.environ["FAKE_S3_ROOT"])
            if args[:2] == ["s3", "cp"]:
                positional, metadata = [], {}
                i = 2
                while i < len(args):
                    token = args[i]
                    if token in ("--content-type", "--metadata"):
                        value = args[i + 1]
                        if token == "--metadata":
                            metadata = dict(item.split("=", 1) for item in value.split(","))
                            if os.environ.get("FAKE_AWS_BAD_METADATA") == "1":
                                metadata["project-ref"] = "wrong-project-ref"
                        i += 2
                    elif token == "--only-show-errors":
                        i += 1
                    elif token.startswith("-"):
                        raise SystemExit("unexpected AWS option: " + token)
                    else:
                        positional.append(token)
                        i += 1
                if len(positional) != 2:
                    raise SystemExit("expected source and destination")
                source, destination = positional
                if source.startswith("s3://"):
                    bucket, key = source[5:].split("/", 1)
                    remote = root / bucket / key
                    shutil.copyfile(remote, Path(destination))
                    if os.environ.get("FAKE_AWS_TAMPER_DOWNLOAD") == "1":
                        with open(destination, "ab") as stream:
                            stream.write(b"tampered")
                elif destination.startswith("s3://"):
                    if os.environ.get("FAKE_AWS_FAIL_UPLOAD") == "1":
                        raise SystemExit("synthetic upload failure")
                    bucket, key = destination[5:].split("/", 1)
                    remote = root / bucket / key
                    remote.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(source, remote)
                    (remote.parent / (remote.name + ".metadata.json")).write_text(
                        json.dumps(metadata), encoding="utf-8"
                    )
                else:
                    raise SystemExit("one side of s3 cp must be a remote URI")
                raise SystemExit(0)
            if args[:2] == ["s3api", "head-object"]:
                values, i = {}, 2
                while i < len(args):
                    if args[i] in ("--bucket", "--key", "--query", "--output"):
                        values[args[i]] = args[i + 1]
                        i += 2
                    else:
                        raise SystemExit("unexpected head-object argument")
                remote = root / values["--bucket"] / values["--key"]
                query = values["--query"]
                if query == "ContentLength":
                    print(remote.stat().st_size)
                else:
                    metadata = json.loads(
                        (remote.parent / (remote.name + ".metadata.json")).read_text(encoding="utf-8")
                    )
                    key = query.removeprefix("Metadata.").replace('"', "").lower()
                    print(metadata.get(key, "None"))
                raise SystemExit(0)
            raise SystemExit("unexpected AWS command")
        """)

    def run_runner(self, **overrides: str) -> subprocess.CompletedProcess[str]:
        env = self.env.copy()
        env.update(overrides)
        return subprocess.run(
            ["bash", str(RUNNER)], cwd=ROOT, env=env,
            capture_output=True, text=True, check=False, timeout=45,
        )

    def remote_archives(self) -> list[Path]:
        return list(self.remote.glob("tacresq-backups/test/tacresq/postgres/**/*.age"))

    def test_fake_supabase_cli_fixture_reports_the_pinned_version(self):
        result = subprocess.run(
            [str(self.bin / "supabase"), "--version"],
            env=self.env,
            capture_output=True,
            text=True,
            check=False,
            timeout=10,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("3.3.0", result.stdout)

    def test_success_exports_all_components_and_verifies_remote_ciphertext(self):
        result = self.run_runner()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("encrypted PostgreSQL backup uploaded and byte-for-byte verified", result.stdout)
        self.assertIn("Supabase-managed Auth/Storage schemas", result.stdout)
        self.assertNotIn(SECRET_MARKER, result.stdout + result.stderr)
        archives = self.remote_archives()
        self.assertEqual(len(archives), 1)
        archive = archives[0]
        self.assertGreater(archive.stat().st_size, 0)
        metadata = json.loads((archive.parent / (archive.name + ".metadata.json")).read_text(encoding="utf-8"))
        self.assertEqual(metadata["project-ref"], PROJECT_REF)
        self.assertEqual(metadata["backup-format"], "tacresq-postgres-logical-v1")
        self.assertEqual(metadata["sha256"], hashlib.sha256(archive.read_bytes()).hexdigest())
        with tarfile.open(archive, "r:gz") as bundle:
            self.assertEqual(set(bundle.getnames()), {"schema.sql", "data.sql", "roles.sql", "manifest.json"})
            manifest = json.load(bundle.extractfile("manifest.json"))
            self.assertEqual(manifest["project_ref"], PROJECT_REF)
            self.assertEqual({x["path"] for x in manifest["components"]}, {"schema.sql", "data.sql", "roles.sql"})
            self.assertIn("CREATE TABLE", bundle.extractfile("schema.sql").read().decode())
            self.assertIn("COPY public.backup_fixture", bundle.extractfile("data.sql").read().decode())
            self.assertIn("CREATE ROLE", bundle.extractfile("roles.sql").read().decode())
        calls = [json.loads(line) for line in self.call_log.read_text(encoding="utf-8").splitlines()]
        self.assertEqual(len(calls), 3)
        self.assertTrue(any("--role-only" in call for call in calls))
        self.assertTrue(any("--data-only" in call and "--use-copy" in call for call in calls))
        self.assertTrue(all(any(arg.startswith("--remote=") for arg in call) for call in calls))
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_database_dump_failure_redacts_connection_string_and_prevents_upload(self):
        for component in ("roles", "schema", "data"):
            with self.subTest(component=component):
                self.call_log.unlink(missing_ok=True)
                result = self.run_runner(FAKE_SUPABASE_FAIL_COMPONENT=component)
                combined = result.stdout + result.stderr
                self.assertNotEqual(result.returncode, 0)
                self.assertNotIn(SECRET_MARKER, combined)
                self.assertNotIn("synthetic private database CLI diagnostic", combined)
                self.assertIn("Secret-bearing CLI output was not printed", combined)
                self.assertEqual(self.remote_archives(), [])
                self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_invalid_connection_and_destination_prefix_fail_before_dump(self):
        cases = (
            ({"SUPABASE_DB_URL": "postgres://postgres:pw@db.example.test:5432/postgres?sslmode=disable"}, "Session pooler URL"),
            ({"S3_ENDPOINT_URL": "http://objects.example.test"}, "plain HTTPS endpoint"),
            ({"S3_PREFIX": "safe/../escape"}, "unsafe path segment"),
            ({"S3_PREFIX": "safe//nested"}, "empty path segment"),
            ({"S3_PREFIX": "safe///"}, "empty path segment"),
            ({"BACKUP_AGE_RECIPIENT": "invalid-recipient"}, "age public recipient"),
            ({"GITHUB_SHA": "not-a-commit"}, "GITHUB_SHA must be a hexadecimal commit identifier"),
        )
        for overrides, message in cases:
            with self.subTest(overrides=overrides):
                self.call_log.unlink(missing_ok=True)
                result = self.run_runner(**overrides)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(message, result.stderr)
                self.assertFalse(self.call_log.exists(), "invalid settings must fail before any database dump")
                self.assertEqual(self.remote_archives(), [])
                self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_unexpected_cli_version_fails_before_dump(self):
        result = self.run_runner(FAKE_SUPABASE_VERSION_MISMATCH="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unexpected CLI version", result.stderr)
        self.assertFalse(self.call_log.exists())
        self.assertEqual(self.remote_archives(), [])
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_upload_failure_does_not_report_success_or_leave_workspace(self):
        result = self.run_runner(FAKE_AWS_FAIL_UPLOAD="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Encrypted database backup upload failed", result.stderr)
        self.assertNotIn("SUCCESS:", result.stdout)
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_remote_ciphertext_tampering_is_detected(self):
        result = self.run_runner(FAKE_AWS_TAMPER_DOWNLOAD="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Remote encrypted backup SHA-256 does not match", result.stderr)
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_remote_metadata_mismatch_is_rejected_before_readback_success(self):
        result = self.run_runner(FAKE_AWS_BAD_METADATA="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Remote backup object metadata does not match", result.stderr)
        self.assertNotIn("SUCCESS:", result.stdout)
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_docker_unavailable_fails_before_database_export(self):
        result = self.run_runner(FAKE_DOCKER_UNAVAILABLE="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Docker daemon is unavailable", result.stderr)
        self.assertFalse(self.call_log.exists())
        self.assertEqual(self.remote_archives(), [])
        self.assertEqual(list(self.runner_temp.iterdir()), [])


if __name__ == "__main__":
    unittest.main()
