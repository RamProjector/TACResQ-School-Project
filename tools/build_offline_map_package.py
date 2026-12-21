#!/usr/bin/env python3
"""Assemble and validate the immutable TACResQ offline map/routing manifest."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import stat
import tarfile
import zipfile
from datetime import datetime
from pathlib import Path, PurePosixPath
from typing import Any

MAX_OBJECT_BYTES = 50 * 1024 * 1024
MAX_MAP_EXTRACTED_BYTES = 160 * 1024 * 1024
MAX_SUPPORT_EXTRACTED_BYTES = 100 * 1024 * 1024
MAX_SUPPORT_ARCHIVE_BYTES = 200 * 1024 * 1024
MAX_MAP_ARCHIVE_ENTRIES = 8_000
MAX_GRAPH_ARCHIVE_ENTRIES = 100_000
VERSION_PATTERN = re.compile(r"^\d{4}\.\d{2}\.\d{2}\.\d+$")
ATTRIBUTION = "© OpenStreetMap contributors · ODbL 1.0"


class PackageBuildError(ValueError):
    """Raised when a generated offline package is unsafe or incomplete."""


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def require_file(path: Path, label: str) -> None:
    if not path.is_file() or path.stat().st_size <= 0:
        raise PackageBuildError(f"{label} is missing or empty: {path}")


def check_object_size(path: Path, label: str) -> None:
    require_file(path, label)
    if path.stat().st_size > MAX_OBJECT_BYTES:
        raise PackageBuildError(
            f"{label} exceeds the Supabase 50 MiB object limit: "
            f"{path.stat().st_size} bytes"
        )


def safe_archive_name(name: str) -> None:
    path = PurePosixPath(name)
    if path.is_absolute() or ".." in path.parts or not path.parts:
        raise PackageBuildError(f"Unsafe archive path: {name!r}")


def inspect_map_archive(path: Path) -> dict[str, Any]:
    check_object_size(path, "Tacloban map archive")
    try:
        archive = zipfile.ZipFile(path)
    except zipfile.BadZipFile as error:
        raise PackageBuildError("Tacloban map archive is not a valid ZIP") from error

    with archive:
        entries = archive.infolist()
        if len(entries) > MAX_MAP_ARCHIVE_ENTRIES:
            raise PackageBuildError("Map archive has too many entries")

        names: set[str] = set()
        for entry in entries:
            safe_archive_name(entry.filename)
            if entry.filename in names:
                raise PackageBuildError(f"Duplicate map archive entry: {entry.filename}")
            names.add(entry.filename)
            mode = (entry.external_attr >> 16) & 0o170000
            if mode == stat.S_IFLNK:
                raise PackageBuildError(f"Symlinks are not allowed in map archive: {entry.filename}")

        required = {
            "tacloban.pmtiles",
            "style.json",
            "fonts/Noto Sans Regular/0-255.pbf",
            "sprites/v4/light.json",
            "sprites/v4/light.png",
            "sprites/v4/light@2x.json",
            "sprites/v4/light@2x.png",
            "LICENSES/ODbL.txt",
            "LICENSES/OFL.txt",
            "LICENSES/Protomaps-Basemaps-Assets.md",
        }
        missing = sorted(required - names)
        if missing:
            raise PackageBuildError(f"Map archive is missing required files: {', '.join(missing)}")

        style_bytes = archive.read("style.json")
        try:
            style = json.loads(style_bytes)
        except json.JSONDecodeError as error:
            raise PackageBuildError("Offline style.json is invalid JSON") from error

        if style.get("version") != 8:
            raise PackageBuildError("Offline style must use MapLibre style version 8")
        if style.get("glyphs") != "file://__TACRESQ_PACKAGE_DIR__/fonts/{fontstack}/{range}.pbf":
            raise PackageBuildError("Offline style glyphs must use the packaged local font path")
        if style.get("sprite") != "file://__TACRESQ_PACKAGE_DIR__/sprites/v4/light":
            raise PackageBuildError("Offline style sprite must use the packaged local sprite path")
        if not style.get("layers"):
            raise PackageBuildError("Offline style has no renderable layers")

        sources = style.get("sources")
        if not isinstance(sources, dict) or "protomaps" not in sources:
            raise PackageBuildError("Offline style must contain the Protomaps vector source")
        source = sources["protomaps"]
        if source.get("type") != "vector":
            raise PackageBuildError("Protomaps source must be a vector source")
        if source.get("url") != "pmtiles://file://__TACRESQ_PMTILES_FILE__":
            raise PackageBuildError("Offline style must use the local PMTiles placeholder")

        min_zoom = source.get("minzoom")
        max_zoom = source.get("maxzoom")
        if (
            isinstance(min_zoom, bool)
            or isinstance(max_zoom, bool)
            or not isinstance(min_zoom, int)
            or not isinstance(max_zoom, int)
            or not 0 <= min_zoom <= max_zoom <= 30
        ):
            raise PackageBuildError("Offline style has an invalid PMTiles zoom range")

        style_text = style_bytes.decode("utf-8")
        if "http://" in style_text or "https://" in style_text:
            raise PackageBuildError("Offline style must not depend on remote resources")

        pmtiles = archive.read("tacloban.pmtiles")
        if not pmtiles.startswith(b"PMTiles"):
            raise PackageBuildError("The map archive does not contain a valid PMTiles header")

        extracted_size = sum(entry.file_size for entry in entries if not entry.is_dir())
        if extracted_size > MAX_MAP_EXTRACTED_BYTES:
            raise PackageBuildError("Extracted map archive exceeds the 160 MiB app limit")

        return {
            "package_size_bytes": path.stat().st_size,
            "map_extracted_size_bytes": extracted_size,
            "package_sha256": sha256_file(path),
            "pmtiles_sha256": sha256_bytes(pmtiles),
            "style_template_sha256": sha256_bytes(style_bytes),
            "min_zoom": min_zoom,
            "max_zoom": max_zoom,
        }


def inspect_graph_archive(path: Path) -> dict[str, Any]:
    check_object_size(path, "Valhalla graph archive")
    try:
        archive = tarfile.open(path, mode="r:*")
    except tarfile.TarError as error:
        raise PackageBuildError("Valhalla graph archive is not a valid tar") from error

    with archive:
        members = archive.getmembers()
        if not members or len(members) > MAX_GRAPH_ARCHIVE_ENTRIES:
            raise PackageBuildError("Valhalla graph archive has an invalid entry count")
        graph_tiles = 0
        for member in members:
            safe_archive_name(member.name)
            if member.issym() or member.islnk() or member.isdev():
                raise PackageBuildError(f"Unsupported Valhalla archive entry: {member.name}")
            if member.isfile() and member.size > 0 and member.name.endswith(".gph"):
                graph_tiles += 1
        if graph_tiles == 0:
            raise PackageBuildError("Valhalla graph archive contains no non-empty .gph tiles")

    return {
        "valhalla_graph_size_bytes": path.stat().st_size,
        "valhalla_graph_sha256": sha256_file(path),
    }


def inspect_support_archive(path: Path) -> dict[str, Any]:
    if not path.is_file() or path.stat().st_size <= 0 or path.stat().st_size > MAX_SUPPORT_ARCHIVE_BYTES:
        raise PackageBuildError("Valhalla support archive is missing or exceeds the 200 MiB build limit")
    try:
        archive = zipfile.ZipFile(path)
    except zipfile.BadZipFile as error:
        raise PackageBuildError("Valhalla support archive is not a valid ZIP") from error

    with archive:
        entries = archive.infolist()
        for entry in entries:
            safe_archive_name(entry.filename)
        names = {entry.filename for entry in entries if not entry.is_dir()}
        required = {"admin.sqlite", "tz_world.sqlite"}
        if names != required:
            raise PackageBuildError(
                "Valhalla support archive must contain only admin.sqlite and tz_world.sqlite"
            )

        admin = archive.read("admin.sqlite")
        timezone = archive.read("tz_world.sqlite")
        sqlite_header = b"SQLite format 3\x00"
        if not admin.startswith(sqlite_header) or not timezone.startswith(sqlite_header):
            raise PackageBuildError("Valhalla support databases must be valid SQLite files")

        extracted_size = len(admin) + len(timezone)
        if extracted_size > MAX_SUPPORT_EXTRACTED_BYTES:
            raise PackageBuildError("Extracted Valhalla support archive exceeds the 100 MiB app limit")

        return {
            "valhalla_support_size_bytes": path.stat().st_size,
            "valhalla_support_extracted_size_bytes": extracted_size,
            "valhalla_support_sha256": sha256_file(path),
            "valhalla_admin_sha256": sha256_bytes(admin),
            "valhalla_timezone_sha256": sha256_bytes(timezone),
        }


def split_support_archive(path: Path, *, chunk_bytes: int = 45 * 1024 * 1024) -> list[dict[str, Any]]:
    """Split a validated support ZIP into independently uploadable storage objects."""
    chunks: list[dict[str, Any]] = []
    with path.open("rb") as source:
        index = 0
        while True:
            payload = source.read(chunk_bytes)
            if not payload:
                break
            chunk_path = path.with_name(f"{path.name}.part{index:03d}")
            chunk_path.write_bytes(payload)
            chunks.append({
                "path": f"tacloban/{path.parent.name}/{chunk_path.name}",
                "size_bytes": len(payload),
                "sha256": sha256_bytes(payload),
            })
            index += 1
    if not chunks:
        raise PackageBuildError("Valhalla support archive produced no upload chunks")
    return chunks


def geojson_bounds(path: Path) -> dict[str, float]:
    try:
        geojson = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise PackageBuildError("Tacloban region GeoJSON is unreadable") from error

    positions: list[tuple[float, float]] = []

    def visit(value: Any) -> None:
        if (
            isinstance(value, list)
            and len(value) >= 2
            and isinstance(value[0], (int, float))
            and isinstance(value[1], (int, float))
        ):
            positions.append((float(value[0]), float(value[1])))
        elif isinstance(value, dict):
            for key in ("coordinates", "geometry", "features"):
                if key in value:
                    visit(value[key])
        elif isinstance(value, list):
            for child in value:
                visit(child)

    visit(geojson)
    if not positions:
        raise PackageBuildError("Tacloban region GeoJSON has no coordinate positions")

    west = min(position[0] for position in positions)
    east = max(position[0] for position in positions)
    south = min(position[1] for position in positions)
    north = max(position[1] for position in positions)
    if not (-180 <= west < east <= 180 and -90 <= south < north <= 90):
        raise PackageBuildError("Tacloban region GeoJSON has invalid bounds")
    return {"west": west, "south": south, "east": east, "north": north}


def build_manifest(
    *,
    dist_dir: Path,
    version: str,
    osm_snapshot: str,
    region_geojson: Path,
    build_metadata: dict[str, Any] | None = None,
) -> dict[str, Any]:
    if not VERSION_PATTERN.fullmatch(version):
        raise PackageBuildError("Package version must use YYYY.MM.DD.N format")
    try:
        datetime.fromisoformat(osm_snapshot.replace("Z", "+00:00"))
    except ValueError as error:
        raise PackageBuildError("OSM snapshot must be an ISO-8601 timestamp") from error

    map_archive = dist_dir / "tacloban-map.zip"
    graph_archive = dist_dir / "valhalla_tiles.tar"
    support_archive = dist_dir / "valhalla-support.zip"
    map_info = inspect_map_archive(map_archive)
    graph_info = inspect_graph_archive(graph_archive)
    support_info = inspect_support_archive(support_archive)
    support_chunks = split_support_archive(support_archive)

    manifest: dict[str, Any] = {
        "schema_version": 1,
        "package_version": version,
        "region": "tacloban",
        "osm_snapshot": osm_snapshot,
        "package_path": f"tacloban/{version}/tacloban-map.zip",
        **map_info,
        "valhalla_graph_path": f"tacloban/{version}/valhalla_tiles.tar",
        **graph_info,
        "valhalla_support_path": f"tacloban/{version}/valhalla-support.zip",
        "valhalla_support_chunks": [
            {**chunk, "path": chunk["path"].replace(path.parent.name, version, 1)}
            for chunk in support_chunks
        ],
        **support_info,
        "min_zoom": map_info["min_zoom"],
        "max_zoom": map_info["max_zoom"],
        "bounds": geojson_bounds(region_geojson),
        "attribution": ATTRIBUTION,
    }
    if build_metadata:
        manifest["build_metadata"] = build_metadata

    output = dist_dir / "manifest.json"
    output.write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dist-dir", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--osm-snapshot", required=True)
    parser.add_argument("--region-geojson", type=Path, required=True)
    parser.add_argument("--build-metadata", type=Path)
    args = parser.parse_args()

    metadata = None
    if args.build_metadata:
        metadata = json.loads(args.build_metadata.read_text(encoding="utf-8"))
    manifest = build_manifest(
        dist_dir=args.dist_dir,
        version=args.version,
        osm_snapshot=args.osm_snapshot,
        region_geojson=args.region_geojson,
        build_metadata=metadata,
    )
    print(
        "Built offline manifest:",
        manifest["package_version"],
        f"map={manifest['package_size_bytes']} bytes",
        f"graph={manifest['valhalla_graph_size_bytes']} bytes",
        f"support={manifest['valhalla_support_size_bytes']} bytes",
    )


if __name__ == "__main__":
    main()
