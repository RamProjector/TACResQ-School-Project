#!/usr/bin/env python3
"""Fail closed unless a Supabase CLI dump log identifies the exact remote host."""
from __future__ import annotations

import os
import re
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
    for line in target_lines:
        if "local stack" in line.lower():
            continue
        endpoint_match = re.search(r"\(([^()]*)\)", line)
        if not endpoint_match:
            continue
        endpoint = endpoint_match.group(1).strip().split()[0]
        resolved_host = urlsplit("//" + endpoint).hostname
        if resolved_host and resolved_host.lower() == expected_host.lower():
            return True
    return False


if __name__ == "__main__":
    database_url = os.environ.get("SUPABASE_DB_URL", "")
    if len(sys.argv) != 2 or not verified_target(database_url, Path(sys.argv[1])):
        print(
            "Supabase CLI did not confirm the expected remote database host; refusing to package this dump.",
            file=sys.stderr,
        )
        raise SystemExit(1)
