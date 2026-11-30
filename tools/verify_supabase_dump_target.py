#!/usr/bin/env python3
"""Fail closed unless a Supabase CLI dump log identifies the exact remote host."""
from __future__ import annotations

import sys
from pathlib import Path
from urllib.parse import urlsplit


def verified_target(database_url: str, log_path: Path) -> bool:
    expected_host = urlsplit(database_url).hostname
    if not expected_host or not log_path.is_file():
        return False
    try:
        lines = log_path.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return False
    target_lines = [
        line for line in lines
        if line.strip().lower().startswith("target:")
    ]
    host = expected_host.lower()
    return any(host in line.lower() and "local stack" not in line.lower()
               for line in target_lines)


if __name__ == "__main__":
    if len(sys.argv) != 3 or not verified_target(sys.argv[1], Path(sys.argv[2])):
        print(
            "Supabase CLI did not confirm the expected remote database host; refusing to package this dump.",
            file=sys.stderr,
        )
        raise SystemExit(1)
