#!/usr/bin/env python3
"""Regression tests for safe, offline PostgreSQL backup archive verification."""
from __future__ import annotations

import io
import stat
import subprocess
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "tools"
sys.path.insert(0, str(TOOLS))

from create_database_backup_manifest import create_manifest, write_manifest
from verify_database_backup_archive import EXPECTED_FILES, EXPECTED_PROJECT_REF, safe_unpack


class DatabaseBackupArchiveTests(unittest.TestCase):
    def make_valid_archive(self, root: Path, project_ref: str = EXPECTED_PROJECT_REF) -> Path:
        work = root / "work"
        work.mkdir()
        components = {
            "schema.sql": "-- schema\nCREATE TABLE example(id integer);\n",
            "data.sql": "-- data\nCOPY example (id) FROM stdin;\n1\n\\.\n",
            "roles.sql": "CREATE ROLE tacresq_app;\n",
        }
        for name, content in components.items():
            (work / name).write_text(content, encoding="utf-8")
        manifest = create_manifest(work, project_ref, "a" * 40)
        write_manifest(manifest, work / "manifest.json")
        archive = root / "backup.tar.gz"
        with tarfile.open(archive, "w:gz") as bundle:
            for name in sorted(EXPECTED_FILES):
                bundle.add(work / name, arcname=name)
        return archive

    def make_custom_archive(self, path: Path, members: list[tuple[str, bytes]]) -> None:
        with tarfile.open(path, "w:gz") as bundle:
            for name, payload in members:
                info = tarfile.TarInfo(name)
                info.size = len(payload)
                bundle.addfile(info, io.BytesIO(payload))

    def test_valid_archive_unpacks_with_private_permissions_and_verified_manifest(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            destination = root / "recovery"
            safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
            self.assertEqual({path.name for path in destination.iterdir()}, EXPECTED_FILES)
            self.assertEqual(stat.S_IMODE(destination.stat().st_mode), 0o700)
            for name in EXPECTED_FILES:
                self.assertEqual(stat.S_IMODE((destination / name).stat().st_mode), 0o600)

    def test_rejects_wrong_project_manifest_and_removes_partial_output(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root, "b" * 20)
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "expected project"):
                safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
            self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_path_traversal_and_does_not_write_outside_destination(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "malicious.tar.gz"
            entries = [(name, b"x") for name in ("schema.sql", "data.sql", "roles.sql", "manifest.json")]
            entries.append(("../outside.txt", b"escaped"))
            self.make_custom_archive(archive, entries)
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "unsupported archive member"):
                safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
            self.assertFalse((root / "outside.txt").exists())
            self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_duplicate_archive_members(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "duplicate.tar.gz"
            entries = [(name, b"x") for name in ("schema.sql", "data.sql", "roles.sql", "manifest.json")]
            entries.append(("schema.sql", b"duplicate"))
            self.make_custom_archive(archive, entries)
            with self.assertRaisesRegex(ValueError, "exactly once"):
                safe_unpack(archive, root / "recovery", EXPECTED_PROJECT_REF)

    def test_rejects_symlink_member(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "symlink.tar.gz"
            with tarfile.open(archive, "w:gz") as bundle:
                for name in ("data.sql", "roles.sql", "manifest.json"):
                    info = tarfile.TarInfo(name)
                    info.size = 1
                    bundle.addfile(info, io.BytesIO(b"x"))
                link = tarfile.TarInfo("schema.sql")
                link.type = tarfile.SYMTYPE
                link.linkname = "../../outside"
                bundle.addfile(link)
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "unsupported archive member"):
                safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
            self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_hardlink_fifo_and_device_members(self):
        for member_type, description in (
            (tarfile.LNKTYPE, "hardlink"),
            (tarfile.FIFOTYPE, "fifo"),
            (tarfile.CHRTYPE, "device"),
        ):
            with self.subTest(member_type=member_type, description=description), tempfile.TemporaryDirectory() as temp:
                root = Path(temp)
                archive = root / "special.tar.gz"
                with tarfile.open(archive, "w:gz") as bundle:
                    for name in ("data.sql", "roles.sql", "manifest.json"):
                        info = tarfile.TarInfo(name)
                        info.size = 1
                        bundle.addfile(info, io.BytesIO(b"x"))
                    special = tarfile.TarInfo("schema.sql")
                    special.type = member_type
                    special.linkname = "outside-target"
                    bundle.addfile(special)
                destination = root / "recovery"
                with self.assertRaisesRegex(ValueError, "unsupported archive member"):
                    safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
                self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_empty_dump_component_before_manifest_verification(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "empty-component.tar.gz"
            with tarfile.open(archive, "w:gz") as bundle:
                for name in sorted(EXPECTED_FILES):
                    info = tarfile.TarInfo(name)
                    payload = b"" if name == "schema.sql" else b"x"
                    info.size = len(payload)
                    bundle.addfile(info, io.BytesIO(payload))
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "empty archive member: schema.sql"):
                safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
            self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_symlink_archive_and_symlink_or_nonempty_destination(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            archive_link = root / "archive-link.tar.gz"
            archive_link.symlink_to(archive)
            with self.assertRaisesRegex(ValueError, "not a symlink"):
                safe_unpack(archive_link, root / "unused", EXPECTED_PROJECT_REF)

            real_destination = root / "real-destination"
            real_destination.mkdir()
            destination_link = root / "destination-link"
            destination_link.symlink_to(real_destination, target_is_directory=True)
            with self.assertRaisesRegex(ValueError, "new directory or an empty real directory"):
                safe_unpack(archive, destination_link, EXPECTED_PROJECT_REF)

            nonempty = root / "nonempty"
            nonempty.mkdir()
            (nonempty / "keep.txt").write_text("keep", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "must be empty"):
                safe_unpack(archive, nonempty, EXPECTED_PROJECT_REF)
            self.assertEqual((nonempty / "keep.txt").read_text(encoding="utf-8"), "keep")

    def test_rejects_excessive_member_count_before_materializing_archive(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "many-members.tar.gz"
            # Repeated headers are intentionally invalid; the verifier must
            # stop at the fifth header rather than loading the whole archive.
            with tarfile.open(archive, "w:gz") as bundle:
                for index in range(10_000):
                    info = tarfile.TarInfo(f"extra-{index}.bin")
                    info.size = 1
                    bundle.addfile(info, io.BytesIO(b"x"))
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "unsupported archive member"):
                safe_unpack(archive, destination, EXPECTED_PROJECT_REF)
            self.assertEqual(list(destination.iterdir()), [])

    def test_cli_refuses_another_project_reference(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            destination = root / "recovery"
            result = subprocess.run(
                [
                    sys.executable,
                    str(TOOLS / "verify_database_backup_archive.py"),
                    "--archive",
                    str(root / "unused.tar.gz"),
                    "--destination",
                    str(destination),
                    "--project-ref",
                    "b" * 20,
                ],
                text=True,
                capture_output=True,
                check=False,
            )
            self.assertEqual(result.returncode, 2)
            self.assertIn("project-ref does not match the TACResQ backup project", result.stderr)
            self.assertFalse(destination.exists())

    def test_rejects_tampered_component_hash_and_cleans_extracted_files(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            tampered = root / "tampered.tar.gz"
            with tarfile.open(archive, "r:gz") as source, tarfile.open(tampered, "w:gz") as output:
                for member in source.getmembers():
                    stream = source.extractfile(member)
                    payload = stream.read() if stream else b""
                    if member.name == "data.sql":
                        payload += b"-- tampered\n"
                    info = tarfile.TarInfo(member.name)
                    info.size = len(payload)
                    output.addfile(info, io.BytesIO(payload))
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "component integrity mismatch: data.sql"):
                safe_unpack(tampered, destination, EXPECTED_PROJECT_REF)
            self.assertEqual(list(destination.iterdir()), [])


if __name__ == "__main__":
    unittest.main()
