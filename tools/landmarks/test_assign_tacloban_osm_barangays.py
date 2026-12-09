import unittest

from assign_tacloban_osm_barangays import (
    assign_features,
    build_boundary,
    point_in_boundary,
    stitch_rings,
    normalize_ref,
)


def way_member(member_id, role, points):
    return {
        "type": "way",
        "ref": member_id,
        "role": role,
        "geometry": [{"lon": lon, "lat": lat} for lon, lat in points],
    }


def relation(relation_id, ref, name, bounds, members):
    return {
        "type": "relation",
        "id": relation_id,
        "tags": {
            "name": name,
            "ref": ref,
            "admin_level": "10",
            "boundary": "administrative",
        },
        "bounds": bounds,
        "members": members,
    }


def point_feature(feature_id, lon, lat):
    return {
        "type": "Feature",
        "id": f"node/{feature_id}",
        "geometry": {"type": "Point", "coordinates": [lon, lat]},
        "properties": {"name": f"Candidate {feature_id}", "verification_status": "unverified"},
    }


class OSMBarangayAssignmentTests(unittest.TestCase):
    def test_malformed_refs_are_not_silently_coerced(self):
        self.assertIsNone(normalize_ref("0831600129A"))
        self.assertIsNone(normalize_ref("08316-00129"))
        self.assertIsNone(normalize_ref("08316001291"))
        self.assertIsNone(normalize_ref("٠٨٣١٦٠٠١٢٩"))
        self.assertEqual(normalize_ref("831600129"), "0831600129")

    def test_stitches_reversed_outer_segments_into_a_closed_ring(self):
        members = [
            way_member(1, "outer", [(0, 0), (1, 0), (1, 1)]),
            way_member(2, "outer", [(0, 1), (1, 1)]),
            way_member(3, "outer", [(0, 0), (0, 1)]),
        ]
        rings, incomplete = stitch_rings(members)
        self.assertEqual(incomplete, 0)
        self.assertEqual(len(rings), 1)
        self.assertEqual(rings[0]["coords"][0], rings[0]["coords"][-1])

    def test_non_boundary_relation_members_are_ignored(self):
        members = [
            way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)]),
            {"type": "node", "ref": 2, "role": "label", "lat": 0.5, "lon": 0.5},
        ]
        rings, incomplete = stitch_rings(members)
        self.assertEqual(incomplete, 0)
        self.assertEqual(len(rings), 1)

    def test_point_in_polygon_respects_holes(self):
        outer = way_member(1, "outer", [(0, 0), (2, 0), (2, 2), (0, 2), (0, 0)])
        inner = way_member(2, "inner", [(0.8, 0.8), (1.2, 0.8), (1.2, 1.2), (0.8, 1.2), (0.8, 0.8)])
        boundary = build_boundary(relation(10, "0831600001", "Barangay 1", {}, [outer, inner]))
        self.assertTrue(point_in_boundary(0.5, 0.5, boundary)[0])
        self.assertFalse(point_in_boundary(1.0, 1.0, boundary)[0])

    def test_assigns_unique_ref_point_provisionally(self):
        boundary = relation(
            10, "0831600001", "Barangay 1", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        output, report = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.5, 0.5)]},
            {"elements": [boundary]},
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "provisional")
        self.assertEqual(props["osm_barangay_ref_candidate"], "0831600001")
        self.assertEqual(report["assignment_status_counts"], {"provisional": 1})

    def test_unique_osm_ref_is_assigned_without_joining_external_psgc_data(self):
        boundary = relation(
            10, "0831600001", "Brgy. 1", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        output, _ = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.5, 0.5)]},
            {"elements": [boundary]},
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "provisional")
        self.assertEqual(props["osm_barangay_ref_candidate"], "0831600001")
        self.assertNotIn("barangay_psgc_candidate", props)

    def test_osm_local_name_does_not_require_an_external_alias_join(self):
        boundary = relation(
            10, "0831600124", "Abucay", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        output, _ = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.5, 0.5)]},
            {"elements": [boundary]},
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "provisional")
        self.assertEqual(props["osm_barangay_ref_candidate"], "0831600124")

    def test_osm_boundary_assignment_does_not_import_external_name_mismatch(self):
        boundary = relation(
            10, "0831600001", "Barangay Wrong", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        output, _ = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.5, 0.5)]},
            {"elements": [boundary]},
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "provisional")
        self.assertEqual(props["barangay_assignment_reason"], "unique_osm_boundary_ref")
        self.assertEqual(props["osm_barangay_ref_candidate"], "0831600001")

    def test_near_boundary_point_requires_review(self):
        boundary = relation(
            10, "0831600001", "Barangay 1", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        output, _ = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.0001, 0.5)]},
            {"elements": [boundary]},
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "needs_review")
        self.assertEqual(props["barangay_assignment_reason"], "near_barangay_boundary")

    def test_point_just_outside_boundary_requires_review(self):
        boundary = relation(
            10, "0831600001", "Barangay 1", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        output, _ = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, -0.0001, 0.5)]},
            {"elements": [boundary]},
            near_boundary_m=30.0,
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "needs_review")
        self.assertEqual(props["barangay_assignment_reason"], "near_barangay_boundary_outside")
        self.assertIsNone(props["osm_barangay_ref_candidate"])
        self.assertAlmostEqual(props["barangay_boundary_distance_m"], 11.1, delta=1.0)

    def test_duplicate_ref_never_produces_osm_candidate(self):
        first = relation(
            10, "0831600001", "Barangay 1", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1), (0, 1), (0, 0)])],
        )
        second = relation(
            11, "0831600001", "Barangay 1 Annex", {},
            [way_member(2, "outer", [(2, 0), (3, 0), (3, 1), (2, 1), (2, 0)])],
        )
        output, report = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.5, 0.5)]},
            {"elements": [first, second]},
        )
        props = output["features"][0]["properties"]
        self.assertEqual(props["barangay_assignment_status"], "needs_review")
        self.assertEqual(props["barangay_assignment_reason"], "duplicate_osm_ref")
        self.assertIsNone(props["osm_barangay_ref_candidate"])
        self.assertEqual(report["duplicate_osm_ref_codes"], ["0831600001"])

    def test_open_boundary_ring_is_not_used_for_assignment(self):
        incomplete = relation(
            10, "0831600001", "Barangay 1", {},
            [way_member(1, "outer", [(0, 0), (1, 0), (1, 1)])],
        )
        output, report = assign_features(
            {"type": "FeatureCollection", "features": [point_feature(1, 0.5, 0.5)]},
            {"elements": [incomplete]},
        )
        self.assertEqual(report["usable_boundary_count"], 0)
        self.assertEqual(output["features"][0]["properties"]["barangay_assignment_status"], "unassigned")
        self.assertGreater(build_boundary(incomplete)["incomplete_member_count"], 0)


if __name__ == "__main__":
    unittest.main()
