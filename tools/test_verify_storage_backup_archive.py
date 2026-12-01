#!/usr/bin/env python3
"""Regression tests for safe offline Supabase Storage archive verification."""
from __future__ import annotations

import io
import stat
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "tools"
sys.path.insert(0, str(TOOLS))

from create_storage_backup_manifest import build_manifest, write_manifest
from verify_storage_backup_archive import EXPECTED_BUCKET, safe_unpack


class StorageBackupArchiveTests(unittest.TestCase):
    def make_valid_archive(self, root: Path) -> Path:
        work = root / "work"
        objects = work / "objects" / "incident-1"
        objects.mkdir(parents=True)
        (objects / "photo.png").write_bytes(b"synthetic image bytes")
        (work / "objects" / "empty.bin").write_bytes(b"")
        manifest = build_manifest(work / "objects", EXPECTED_BUCKET)
        write_manifest(manifest, work / "manifest.json")
        archive = root / "storage.tar.gz"
        with tarfile.open(archive, "w:gz") as bundle:
            bundle.add(work / "objects", arcname="objects")
            bundle.add(work / "manifest.json", arcname="manifest.json")
        return archive

    def make_archive(self, path: Path, entries: list[tuple[str, bytes]]) -> None:
        with tarfile.open(path, "w:gz") as bundle:
            for name, payload in entries:
                info = tarfile.TarInfo(name)
                if name.endswith("/"):
                    info.type = tarfile.DIRTYPE
                    bundle.addfile(info)
                else:
                    info.size = len(payload)
                    bundle.addfile(info, io.BytesIO(payload))

    def test_valid_archive_unpacks_with_private_permissions_and_manifest_verified(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            destination = root / "recovery"
            safe_unpack(archive, destination, EXPECTED_BUCKET)
            self.assertEqual((destination / "objects/incident-1/photo.png").read_bytes(), b"synthetic image bytes")
            self.assertEqual((destination / "objects/empty.bin").read_bytes(), b"")
            self.assertEqual(stat.S_IMODE(destination.stat().st_mode), 0o700)
            self.assertEqual(stat.S_IMODE((destination / "manifest.json").stat().st_mode), 0o600)

    def test_rejects_wrong_bucket_before_unpacking(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "does not match"):
                safe_unpack(archive, destination, "another-bucket")
            self.assertFalse(destination.exists())

    def test_rejects_path_traversal_and_cleans_destination(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "traversal.tar.gz"
            self.make_archive(archive, [
                ("objects/", b""),
                ("objects/../outside.txt", b"escaped"),
                ("manifest.json", b"{}"),
            ])
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "unsupported archive path"):
                safe_unpack(archive, destination, EXPECTED_BUCKET)
            self.assertEqual(list(destination.iterdir()), [])
            self.assertFalse((root / "outside.txt").exists())

    def test_rejects_duplicate_members(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "duplicate.tar.gz"
            self.make_archive(archive, [
                ("objects/", b""),
                ("objects/a.txt", b"first"),
                ("objects/a.txt", b"second"),
                ("manifest.json", b"{}"),
            ])
            with self.assertRaisesRegex(ValueError, "duplicate archive member"):
                safe_unpack(archive, root / "recovery", EXPECTED_BUCKET)

    def test_rejects_links_and_cleans_destination(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = root / "link.tar.gz"
            with tarfile.open(archive, "w:gz") as bundle:
                directory = tarfile.TarInfo("objects/")
                directory.type = tarfile.DIRTYPE
                bundle.addfile(directory)
                link = tarfile.TarInfo("objects/escape")
                link.type = tarfile.SYMTYPE
                link.linkname = "../../outside"
                bundle.addfile(link)
                manifest = tarfile.TarInfo("manifest.json")
                manifest.size = 2
                bundle.addfile(manifest, io.BytesIO(b"{}"))
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "unsupported archive member type"):
                safe_unpack(archive, destination, EXPECTED_BUCKET)
            self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_tampered_object_and_cleans_extracted_files(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            tampered = root / "tampered.tar.gz"
            with tarfile.open(archive, "r:gz") as source, tarfile.open(tampered, "w:gz") as output:
                for member in source.getmembers():
                    stream = source.extractfile(member)
                    if member.isdir():
                        info = tarfile.TarInfo(member.name)
                        info.type = tarfile.DIRTYPE
                        output.addfile(info)
                        continue
                    payload = stream.read() if stream else b""
                    if member.name == "objects/incident-1/photo.png":
                        payload += b"tampered"
                    info = tarfile.TarInfo(member.name)
                    info.size = len(payload)
                    output.addfile(info, io.BytesIO(payload))
            destination = root / "recovery"
            with self.assertRaisesRegex(ValueError, "content mismatch"):
                safe_unpack(tampered, destination, EXPECTED_BUCKET)
            self.assertEqual(list(destination.iterdir()), [])

    def test_rejects_symlink_archive_and_nonempty_destination(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            archive = self.make_valid_archive(root)
            link = root / "archive-link.tar.gz"
            link.symlink_to(archive)
            with self.assertRaisesRegex(ValueError, "not a symlink"):
                safe_unpack(link, root / "unused", EXPECTED_BUCKET)
            nonempty = root / "nonempty"
            nonempty.mkdir()
            (nonempty / "keep.txt").write_text("keep", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "must be empty"):
                safe_unpack(archive, nonempty, EXPECTED_BUCKET)
            self.assertEqual((nonempty / "keep.txt").read_text(encoding="utf-8"), "keep")


if __name__ == "__main__":
    unittest.main()
