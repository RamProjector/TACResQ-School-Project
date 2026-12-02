#!/usr/bin/env python3
"""Exercise the encrypted Supabase Storage backup runner with isolated fake tools.

No Supabase, encryption provider, S3 service, credentials, or production data is
used. The age and AWS executables are test doubles; this verifies orchestration,
failure handling, remote metadata checks, and byte-integrity handling only.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/backup_supabase_storage.sh"
SECRET_MARKER = "synthetic-supabase-pat-must-never-be-logged"


class StorageBackupRunnerIntegrationTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.remote = self.root / "remote"
        self.remote.mkdir()
        self.runner_temp = self.root / "runner-temp"
        self.runner_temp.mkdir()
        self._write_tool("supabase", self._supabase_stub())
        self._write_tool("age", self._age_stub())
        self._write_tool("aws", self._aws_stub())
        self.env = os.environ.copy()
        self.env.update({
            "PATH": f"{self.bin}{os.pathsep}{self.env['PATH']}",
            "RUNNER_TEMP": str(self.runner_temp),
            "FAKE_S3_ROOT": str(self.remote),
            "SUPABASE_ACCESS_TOKEN": SECRET_MARKER,
            "BACKUP_AGE_RECIPIENT": "age1" + "a" * 58,
            "S3_ENDPOINT_URL": "https://objects.example.test",
            "S3_BUCKET": "tacresq-backups",
            "S3_ACCESS_KEY_ID": "synthetic-access-key",
            "S3_SECRET_ACCESS_KEY": "synthetic-secret-key",
            "S3_REGION": "us-east-1",
            "S3_PREFIX": "test/tacresq/storage",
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
        return textwrap.dedent("""\
            #!/usr/bin/env python3
            import os, sys
            from pathlib import Path
            args = sys.argv[1:]
            if args == ["--version"]:
                version = "9.9.9" if os.environ.get("FAKE_SUPABASE_VERSION_MISMATCH") == "1" else "3.3.0"
                print("supabase cli " + version)
                raise SystemExit(0)
            if os.environ.get("FAKE_SUPABASE_FAIL") == "1":
                print(os.environ.get("SUPABASE_ACCESS_TOKEN", "secret"))
                print("synthetic private CLI diagnostic", file=sys.stderr)
                raise SystemExit(17)
            if len(args) < 4 or args[:2] != ["storage", "cp"]:
                raise SystemExit("unexpected Supabase command")
            if args[2] != "ss:///incident-chat-attachments":
                raise SystemExit("unexpected source bucket")
            destination = Path(args[3])
            destination.mkdir(parents=True, exist_ok=True)
            nested = destination / "incident-001"
            nested.mkdir()
            (nested / "photo.jpg").write_bytes(b"synthetic attachment bytes")
            (destination / "empty.bin").write_bytes(b"")
            if "--remote=kttguamhznoflzagfutr" not in args:
                raise SystemExit("explicit project reference missing")
            if "--recursive" not in args or "--experimental" not in args:
                raise SystemExit("required Storage copy flags missing")
            print("synthetic Storage objects copied")
        """)

    @staticmethod
    def _age_stub() -> str:
        return textwrap.dedent("""\
            #!/usr/bin/env python3
            import shutil, sys
            args = sys.argv[1:]
            if len(args) != 6 or args[0] != "--encrypt" or args[1] != "--recipient" or args[3] != "--output":
                raise SystemExit("unexpected age arguments")
            shutil.copyfile(args[5], args[4])
        """)

    @staticmethod
    def _aws_stub() -> str:
        return textwrap.dedent("""\
            #!/usr/bin/env python3
            import json, os, shutil, sys
            from pathlib import Path
            args = sys.argv[1:]
            if len(args) < 2 or args[:1] != ["--endpoint-url"]:
                raise SystemExit("endpoint URL must be explicit")
            args = args[2:]
            root = Path(os.environ["FAKE_S3_ROOT"])
            if args[:2] == ["s3", "cp"]:
                positional = []
                i = 2
                while i < len(args):
                    token = args[i]
                    if token in ("--content-type", "--metadata"):
                        value = args[i + 1]
                        if token == "--metadata":
                            metadata = dict(item.split("=", 1) for item in value.split(","))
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
                values = {}
                i = 2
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
            ["bash", str(RUNNER)],
            cwd=ROOT,
            env=env,
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )

    def test_success_uploads_and_verifies_remote_encrypted_object(self):
        result = self.run_runner()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("encrypted Supabase Storage backup uploaded and byte-for-byte verified", result.stdout)
        self.assertIn("incident-chat-attachments", result.stdout)
        self.assertNotIn(SECRET_MARKER, result.stdout + result.stderr)
        objects = list(self.remote.glob("tacresq-backups/test/tacresq/storage/**/*.age"))
        self.assertEqual(len(objects), 1)
        self.assertGreater(objects[0].stat().st_size, 0)
        metadata_path = objects[0].parent / (objects[0].name + ".metadata.json")
        metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
        self.assertEqual(metadata["project-ref"], "kttguamhznoflzagfutr")
        self.assertEqual(metadata["bucket"], "incident-chat-attachments")
        self.assertEqual(metadata["backup-format"], "tacresq-storage-logical-v1")
        self.assertEqual(metadata["sha256"], hashlib.sha256(objects[0].read_bytes()).hexdigest())
        self.assertEqual(list(self.runner_temp.iterdir()), [], "private temporary workspace must be removed")

    def test_supabase_failure_does_not_leak_cli_output_or_upload_partial_backup(self):
        result = self.run_runner(FAKE_SUPABASE_FAIL="1")
        self.assertNotEqual(result.returncode, 0)
        combined = result.stdout + result.stderr
        self.assertNotIn(SECRET_MARKER, combined)
        self.assertNotIn("synthetic private CLI diagnostic", combined)
        self.assertIn("Secret-bearing CLI output was not printed", combined)
        self.assertEqual(list(self.remote.rglob("*.age")), [])
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_remote_download_tampering_is_detected(self):
        result = self.run_runner(FAKE_AWS_TAMPER_DOWNLOAD="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("SHA-256 does not match", result.stderr)
        self.assertNotIn(SECRET_MARKER, result.stdout + result.stderr)
        self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_unsafe_object_prefix_fails_before_storage_access(self):
        for prefix, expected_error in (
            ("safe/../escape", "unsafe path segment"),
            ("safe//nested", "empty path segment"),
            ("safe///", "empty path segment"),
        ):
            with self.subTest(prefix=prefix):
                result = self.run_runner(S3_PREFIX=prefix)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(expected_error, result.stderr)
                self.assertEqual(list(self.remote.rglob("*.age")), [])
                self.assertEqual(list(self.runner_temp.iterdir()), [])

    def test_unexpected_cli_version_fails_before_storage_access(self):
        result = self.run_runner(FAKE_SUPABASE_VERSION_MISMATCH="1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unexpected CLI version", result.stderr)
        self.assertEqual(list(self.remote.rglob("*.age")), [])
        self.assertEqual(list(self.runner_temp.iterdir()), [])


if __name__ == "__main__":
    unittest.main()
