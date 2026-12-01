#!/usr/bin/env python3
"""Safely unpack and verify an encrypted-offsite Supabase Storage archive.

The archive must already have been decrypted with the offline age private key.
Only manifest.json and regular object files under objects/ are accepted.
"""
from __future__ import annotations

import argparse
import shutil
import stat
import tarfile
from pathlib import Path, PurePosixPath
import sys

from create_storage_backup_manifest import verify_manifest

EXPECTED_BUCKET = "incident-chat-attachments"


def _clean_destination(destination: Path) -> None:
    if not destination.exists():
        return
    for path in sorted(destination.rglob("*"), key=lambda item: len(item.parts), reverse=True):
        if path.is_symlink() or path.is_file():
            path.unlink()
        elif path.is_dir():
            path.rmdir()


def safe_unpack(archive_path: Path, destination: Path, bucket: str) -> None:
    if bucket != EXPECTED_BUCKET:
        raise ValueError("bucket does not match the TACResQ attachment bucket")
    if not archive_path.is_file() or archive_path.is_symlink():
        raise ValueError("archive must be an existing regular file, not a symlink")
    if destination.exists():
        if destination.is_symlink() or not destination.is_dir():
            raise ValueError("destination must be a new directory or an empty real directory")
        if any(destination.iterdir()):
            raise ValueError("destination directory must be empty")
    else:
        destination.mkdir(mode=0o700, parents=True)

    root = destination.resolve(strict=True)
    root.chmod(0o700)
    extracted: list[Path] = []
    try:
        with tarfile.open(archive_path, mode="r:gz") as bundle:
            members = bundle.getmembers()
            normalized: list[tuple[tarfile.TarInfo, str]] = []
            seen: set[str] = set()
            total_bytes = 0
            has_manifest = False
            has_objects_root = False

            for member in members:
                raw = member.name
                if raw.startswith("/") or "\\" in raw:
                    raise ValueError(f"unsupported archive path: {raw!r}")
                name = raw.rstrip("/")
                parts = name.split("/")
                if (not name or raw not in {name, name + "/"}
                        or any(part in {"", ".", ".."} for part in parts)
                        or PurePosixPath(name).is_absolute()):
                    raise ValueError(f"unsupported archive path: {raw!r}")
                if name != "manifest.json" and name != "objects" and not name.startswith("objects/"):
                    raise ValueError(f"unexpected archive member: {raw!r}")
                if name in seen:
                    raise ValueError(f"duplicate archive member: {name}")
                seen.add(name)

                if name == "manifest.json":
                    if (not member.isreg() or raw.endswith("/")
                            or getattr(member, "sparse", None) is not None):
                        raise ValueError("manifest.json must be a regular, non-sparse file")
                    has_manifest = True
                    total_bytes += member.size
                elif name == "objects":
                    if not member.isdir() or member.size != 0:
                        raise ValueError("objects archive root must be an empty directory entry")
                    has_objects_root = True
                elif member.isdir():
                    if member.size != 0:
                        raise ValueError(f"directory archive member has a nonzero size: {name}")
                elif member.isreg():
                    if getattr(member, "sparse", None) is not None:
                        raise ValueError(f"sparse object is not allowed: {name}")
                    total_bytes += member.size
                else:
                    raise ValueError(f"unsupported archive member type: {name}")

                if not (member.isdir() or member.isreg()):
                    raise ValueError(f"unsupported archive member type: {name}")
                if member.size < 0:
                    raise ValueError(f"invalid archive member size: {name}")
                normalized.append((member, name))

            if not has_manifest or not has_objects_root:
                raise ValueError("archive must contain manifest.json and the objects directory")
            if total_bytes > shutil.disk_usage(root).free:
                raise ValueError("recovery directory does not have enough free space")

            for member, name in normalized:
                if member.isdir():
                    target_dir = root / name
                    target_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
                    if not target_dir.resolve(strict=True).is_relative_to(root):
                        raise ValueError("archive directory escaped recovery directory")
                    target_dir.chmod(0o700)
                    continue

                target = root / name
                target.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
                if not target.parent.resolve(strict=True).is_relative_to(root):
                    raise ValueError("archive file escaped recovery directory")
                source = bundle.extractfile(member)
                if source is None:
                    raise ValueError(f"could not read archive member: {name}")
                extracted.append(target)
                with source, target.open("xb") as output:
                    shutil.copyfileobj(source, output, length=1024 * 1024)
                    output.flush()
                if target.stat().st_size != member.size:
                    raise ValueError(f"archive member size mismatch: {name}")
                target.chmod(stat.S_IRUSR | stat.S_IWUSR)

        ok, errors = verify_manifest(root / "objects", root / "manifest.json", expected_bucket=bucket)
        if not ok:
            raise ValueError("; ".join(errors))
    except Exception:
        _clean_destination(root)
        raise


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", required=True, type=Path, help="decrypted .tar.gz archive")
    parser.add_argument("--destination", required=True, type=Path, help="new or empty private recovery directory")
    parser.add_argument("--bucket", default=EXPECTED_BUCKET)
    args = parser.parse_args()
    if args.bucket != EXPECTED_BUCKET:
        parser.error("bucket does not match the TACResQ attachment bucket")
    try:
        safe_unpack(args.archive, args.destination, args.bucket)
    except (OSError, tarfile.TarError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
    print("Supabase Storage backup safely unpacked; all object hashes verified.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
