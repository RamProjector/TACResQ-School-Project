#!/usr/bin/env python3
"""Safely unpack and verify a TACResQ PostgreSQL logical-backup archive.

The archive must already have been decrypted with the offline age private key.
Only the four expected regular files are accepted. No tar extraction helper is
used, so archive paths, links, devices, and duplicate members cannot escape the
selected recovery directory.
"""
from __future__ import annotations

import argparse
import shutil
import tarfile
from pathlib import Path
import stat
import sys

from create_database_backup_manifest import verify_manifest

EXPECTED_PROJECT_REF = "kttguamhznoflzagfutr"
EXPECTED_FILES = {"schema.sql", "data.sql", "roles.sql", "manifest.json"}


def safe_unpack(archive_path: Path, destination: Path, project_ref: str) -> None:
    if not archive_path.is_file() or archive_path.is_symlink():
        raise ValueError("archive must be an existing regular file, not a symlink")
    if destination.exists():
        if destination.is_symlink() or not destination.is_dir():
            raise ValueError("destination must be a new directory or an empty real directory")
        if any(destination.iterdir()):
            raise ValueError("destination directory must be empty")
    else:
        destination.mkdir(mode=0o700, parents=True)

    destination_resolved = destination.resolve(strict=True)
    destination_resolved.chmod(0o700)
    extracted: list[Path] = []
    try:
        with tarfile.open(archive_path, mode="r:gz") as bundle:
            # Stream headers and retain only the four unique allowlisted
            # names. getmembers() eagerly materializes every header and lets
            # a hostile archive exhaust memory before validation can reject it.
            members = []
            seen_names = set()
            for member in bundle:
                # Reject unknown names and duplicates before retaining another
                # header. Since only four unique names are accepted, the
                # in-memory member list is inherently bounded to four entries.
                if member.name not in EXPECTED_FILES:
                    raise ValueError(f"unsupported archive member: {member.name!r}")
                if member.name in seen_names:
                    raise ValueError("archive must contain each expected backup file exactly once")
                seen_names.add(member.name)
                members.append(member)
            if seen_names != EXPECTED_FILES:
                raise ValueError("archive must contain each expected backup file exactly once")
            required_bytes = sum(member.size for member in members)
            available_bytes = shutil.disk_usage(destination_resolved).free
            if required_bytes > available_bytes:
                raise ValueError("recovery directory does not have enough free space for the archive contents")
            for member in members:
                # Require a plain basename and a regular file. Reject directory,
                # symlink, hardlink, device, FIFO, sparse, and nested members.
                if (member.name not in EXPECTED_FILES
                        or Path(member.name).name != member.name
                        or "/" in member.name or "\\" in member.name
                        or not member.isreg()
                        or member.issym() or member.islnk()
                        or member.isdev() or member.isfifo()
                        or getattr(member, "sparse", None) is not None):
                    raise ValueError(f"unsupported archive member: {member.name!r}")
                if member.size <= 0:
                    raise ValueError(f"empty archive member: {member.name}")
                target = destination_resolved / member.name
                if target.parent.resolve(strict=True) != destination_resolved:
                    raise ValueError("archive member escaped recovery directory")
                source = bundle.extractfile(member)
                if source is None:
                    raise ValueError(f"could not read archive member: {member.name}")
                extracted.append(target)
                with source, target.open("xb") as output:
                    shutil.copyfileobj(source, output, length=1024 * 1024)
                    output.flush()
                if target.stat().st_size != member.size:
                    raise ValueError(f"archive member size mismatch: {member.name}")
                target.chmod(stat.S_IRUSR | stat.S_IWUSR)

        ok, errors = verify_manifest(
            destination_resolved,
            destination_resolved / "manifest.json",
            expected_project_ref=project_ref,
        )
        if not ok:
            raise ValueError("; ".join(errors))
    except Exception:
        for path in extracted:
            try:
                path.unlink()
            except FileNotFoundError:
                pass
        raise


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", required=True, type=Path, help="decrypted .tar.gz archive")
    parser.add_argument("--destination", required=True, type=Path, help="new or empty private recovery directory")
    parser.add_argument("--project-ref", default=EXPECTED_PROJECT_REF)
    args = parser.parse_args()
    if args.project_ref != EXPECTED_PROJECT_REF:
        parser.error("project-ref does not match the TACResQ backup project")
    try:
        safe_unpack(args.archive, args.destination, args.project_ref)
    except (OSError, tarfile.TarError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
    print("PostgreSQL backup archive safely unpacked; all component hashes verified.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
