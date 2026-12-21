#!/usr/bin/env python3
"""Contract tests for the offline map package manifest builder."""

from __future__ import annotations

import io
import json
import sys
import tarfile
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_offline_map_package as builder


class OfflineMapPackageBuilderTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.dist = self.root / "dist"
        self.dist.mkdir()
        self.region = self.root / "tacloban.geojson"
        self.region.write_text(
            json.dumps(
                {
                    "type": "FeatureCollection",
                    "features": [{
                        "type": "Feature",
                        "properties": {"name": "TACRU initial offline routing coverage"},
                        "geometry": {
                            "type": "Polygon",
                            "coordinates": [[
                                [124.8, 11.1],
                                [125.2, 11.1],
                                [125.2, 11.4],
                                [124.8, 11.4],
                                [124.8, 11.1],
                            ]],
                        },
                    }],
                }
            ),
            encoding="utf-8",
        )
        self.write_map_archive()
        self.write_graph_archive()
        self.write_support_archive()

    def tearDown(self) -> None:
        self.temp.cleanup()

    def write_map_archive(
        self,
        *,
        remote_glyphs: bool = False,
        min_zoom: int = 3,
        max_zoom: int = 15,
    ) -> None:
        style = {
            "version": 8,
            "glyphs": (
                "https://example.invalid/{fontstack}/{range}.pbf"
                if remote_glyphs
                else "file://__TACRESQ_PACKAGE_DIR__/fonts/{fontstack}/{range}.pbf"
            ),
            "sprite": "file://__TACRESQ_PACKAGE_DIR__/sprites/v4/light",
            "sources": {
                "protomaps": {
                    "type": "vector",
                    "url": "pmtiles://file://__TACRESQ_PMTILES_FILE__",
                    "attribution": "© OpenStreetMap contributors",
                    "minzoom": min_zoom,
                    "maxzoom": max_zoom,
                }
            },
            "layers": [{"id": "background", "type": "background"}],
        }
        with zipfile.ZipFile(self.dist / "tacloban-map.zip", "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("tacloban.pmtiles", b"PMTiles" + b"\x00" * 32)
            archive.writestr("style.json", json.dumps(style))
            archive.writestr("fonts/Noto Sans Regular/0-255.pbf", b"font")
            archive.writestr("sprites/v4/light.json", b"{}")
            archive.writestr("sprites/v4/light.png", b"png")
            archive.writestr("sprites/v4/light@2x.json", b"{}")
            archive.writestr("sprites/v4/light@2x.png", b"png2x")
            archive.writestr("LICENSES/ODbL.txt", b"OpenStreetMap ODbL 1.0")
            archive.writestr("LICENSES/OFL.txt", b"SIL Open Font License")
            archive.writestr("LICENSES/Protomaps-Basemaps-Assets.md", b"Protomaps assets license")

    def write_graph_archive(self, *, include_tile: bool = True) -> None:
        with tarfile.open(self.dist / "valhalla_tiles.tar", "w") as archive:
            if include_tile:
                tile = b"valhalla-graph-tile"
                info = tarfile.TarInfo("valhalla_tiles/0/000/000/000.gph")
                info.size = len(tile)
                archive.addfile(info, io.BytesIO(tile))
            else:
                metadata = b"not a graph tile"
                info = tarfile.TarInfo("metadata.json")
                info.size = len(metadata)
                archive.addfile(info, io.BytesIO(metadata))

    def write_support_archive(self) -> None:
        with zipfile.ZipFile(self.dist / "valhalla-support.zip", "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("admin.sqlite", b"SQLite format 3\x00" + b"admin")
            archive.writestr("tz_world.sqlite", b"SQLite format 3\x00" + b"timezones")

    def test_builds_manifest_with_paths_hashes_and_region_bounds(self) -> None:
        manifest = builder.build_manifest(
            dist_dir=self.dist,
            version="2026.12.10.1",
            osm_snapshot="2026-12-10T00:00:00Z",
            region_geojson=self.region,
            build_metadata={"valhalla_engine": "3.9.2"},
        )
        self.assertEqual(manifest["schema_version"], 1)
        self.assertEqual(manifest["package_path"], "tacloban/2026.12.10.1/tacloban-map.zip")
        self.assertEqual(manifest["valhalla_graph_path"], "tacloban/2026.12.10.1/valhalla_tiles.tar")
        self.assertEqual(manifest["valhalla_support_path"], "tacloban/2026.12.10.1/valhalla-support.zip")
        self.assertTrue(manifest["valhalla_support_chunks"])
        self.assertTrue(all(chunk["path"].startswith("tacloban/2026.12.10.1/") for chunk in manifest["valhalla_support_chunks"]))
        self.assertEqual(manifest["bounds"], {"west": 124.8, "south": 11.1, "east": 125.2, "north": 11.4})
        self.assertEqual(manifest["build_metadata"]["valhalla_engine"], "3.9.2")
        self.assertTrue((self.dist / "manifest.json").is_file())
        self.assertEqual(manifest["attribution"], builder.ATTRIBUTION)
        self.assertEqual(manifest["min_zoom"], 3)
        self.assertEqual(manifest["max_zoom"], 15)

    def test_manifest_splits_support_archive_into_storage_safe_chunks(self) -> None:
        support = self.dist / "valhalla-support.zip"
        support.write_bytes(b"x" * 100)
        chunks = builder.split_support_archive(support, version="2026.12.10.1", chunk_bytes=40)
        self.assertEqual([chunk["size_bytes"] for chunk in chunks], [40, 40, 20])
        self.assertEqual(chunks[0]["path"], "tacloban/2026.12.10.1/valhalla-support.zip.part000")
        self.assertTrue(all(chunk["size_bytes"] <= 45 * 1024 * 1024 for chunk in chunks))
        self.assertEqual(
            [Path(self.dist / f"valhalla-support.zip.part{i:03d}").read_bytes() for i in range(3)],
            [b"x" * 40, b"x" * 40, b"x" * 20],
        )

    def test_rejects_invalid_pmtiles_zoom_range(self) -> None:
        self.write_map_archive(min_zoom=16, max_zoom=15)
        with self.assertRaisesRegex(builder.PackageBuildError, "invalid PMTiles zoom range"):
            builder.inspect_map_archive(self.dist / "tacloban-map.zip")

    def test_build_script_uses_the_verified_clipped_zoom_range(self) -> None:
        script = (Path(__file__).resolve().parent / "build_tacloban_offline_package.sh").read_text(encoding="utf-8")
        self.assertIn("--minzoom=3", script)
        self.assertIn("--maxzoom=15", script)
        self.assertIn("minzoom: 3", script)
        self.assertIn("maxzoom: 15", script)

    def test_rejects_remote_style_resources(self) -> None:
        self.write_map_archive(remote_glyphs=True)
        with self.assertRaisesRegex(builder.PackageBuildError, "glyphs must use the packaged local font path"):
            builder.inspect_map_archive(self.dist / "tacloban-map.zip")

    def test_rejects_graph_archive_without_graph_tiles(self) -> None:
        self.write_graph_archive(include_tile=False)
        with self.assertRaisesRegex(builder.PackageBuildError, "no non-empty .gph tiles"):
            builder.inspect_graph_archive(self.dist / "valhalla_tiles.tar")

    def test_rejects_oversized_objects_before_manifest_creation(self) -> None:
        with patch.object(builder, "MAX_OBJECT_BYTES", 10):
            with self.assertRaisesRegex(builder.PackageBuildError, "50 MiB object limit"):
                builder.inspect_map_archive(self.dist / "tacloban-map.zip")

    def test_package_metadata_identifies_the_actual_osm_fallback_source(self) -> None:
        script = (Path(__file__).resolve().parent / "build_tacloban_offline_package.sh").read_text(encoding="utf-8")
        self.assertIn('"osm_source_name": source_name', script)
        self.assertIn('"osm_source_url": source_url', script)
        self.assertIn('"osm_source_pbf_sha256": pbf_sha', script)
        self.assertIn('"osm_source_snapshot": source_snapshot', script)
        self.assertNotIn('"geofabrik_philippines_pbf_sha256"', script)

    def test_package_build_restores_runner_ownership_after_valhalla_container(self) -> None:
        script = (Path(__file__).resolve().parent / "build_tacloban_offline_package.sh").read_text(encoding="utf-8")
        marker = 'sudo chown -R "$(id -u):$(id -g)" "$WORK_ROOT/valhalla_tiles"'
        self.assertIn(marker, script)
        self.assertIn('sudo chown "$(id -u):$(id -g)" "$DIST_DIR" "$DIST_DIR/valhalla_tiles.tar"', script)
        self.assertLess(script.index(marker), script.index('zip -q -9 "$DIST_DIR/valhalla-support.zip"'))

    def test_map_archive_is_packaged_after_valhalla_container_and_route_smoke_test(self) -> None:
        script = (Path(__file__).resolve().parent / "build_tacloban_offline_package.sh").read_text(encoding="utf-8")
        package_map = script.index('zip -qr -9 "$DIST_DIR/tacloban-map.zip" .')
        valhalla_build = script.index('valhalla_build_extract -c /work/valhalla.json -v')
        route_smoke = script.index('Smoke-testing a synthetic Tacloban-to-Palo route')
        archive_validation = script.index('unzip -tq "$DIST_DIR/tacloban-map.zip"')
        manifest = script.index('python3 "$ROOT/tools/build_offline_map_package.py"')
        self.assertLess(valhalla_build, package_map)
        self.assertLess(route_smoke, package_map)
        self.assertLess(package_map, archive_validation)
        self.assertLess(archive_validation, manifest)

    def test_package_build_uses_google_central_mirror_and_bounded_retries(self) -> None:
        script = (Path(__file__).resolve().parent / "build_tacloban_offline_package.sh").read_text(encoding="utf-8")
        self.assertIn("https://maven-central-asia.storage-download.googleapis.com/maven2/", script)
        self.assertIn("<mirrorOf>central</mirrorOf>", script)
        self.assertIn('mvn --settings "$MAVEN_SETTINGS"', script)
        self.assertIn("-Dmaven.wagon.http.retryHandler.count=5", script)
        self.assertIn("maven_attempt=1", script)
        self.assertIn('[[ "$maven_attempt" -ge 5 ]]', script)
        self.assertIn('sleep "$retry_delay"', script)

    def test_package_build_ignores_unavailable_microsoft_apt_feed(self) -> None:
        workflow = (Path(__file__).resolve().parents[1] / ".github/workflows/build-tacloban-offline-package.yml").read_text(encoding="utf-8")
        self.assertIn('grep -q "packages.microsoft.com"', workflow)
        self.assertIn('"$source_file.disabled"', workflow)
        self.assertIn("sudo apt-get update", workflow)

    def test_manual_publish_is_opt_in_and_never_runs_on_push(self) -> None:
        workflow = (Path(__file__).resolve().parents[1] / ".github/workflows/build-tacloban-offline-package.yml").read_text(encoding="utf-8")
        self.assertIn("workflow_dispatch:", workflow)
        self.assertIn("default: false", workflow)
        self.assertIn("github.event_name == 'workflow_dispatch' && inputs.publish == true", workflow)
        self.assertIn("SUPABASE_SECRET_KEY", workflow)

    def test_rejects_invalid_package_version_and_snapshot(self) -> None:
        with self.assertRaisesRegex(builder.PackageBuildError, "YYYY.MM.DD.N"):
            builder.build_manifest(
                dist_dir=self.dist,
                version="latest",
                osm_snapshot="2026-12-10T00:00:00Z",
                region_geojson=self.region,
            )
        with self.assertRaisesRegex(builder.PackageBuildError, "ISO-8601"):
            builder.build_manifest(
                dist_dir=self.dist,
                version="2026.12.10.2",
                osm_snapshot="not-a-date",
                region_geojson=self.region,
            )


if __name__ == "__main__":
    unittest.main(verbosity=2)
