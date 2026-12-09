import unittest

from fetch_tacloban_barangay_boundaries import summarize


class OSMBarangayBoundarySummaryTests(unittest.TestCase):
    def test_summarizes_relation_refs_and_element_types(self):
        summary = summarize({
            "osm3s": {"timestamp_osm_base": "2026-12-08T00:00:00Z"},
            "elements": [
                {
                    "type": "relation",
                    "id": 123,
                    "tags": {
                        "name": "Barangay 1",
                        "ref": "0831600001",
                        "admin_level": "10",
                        "admin_type:PH": "barangay",
                        "boundary": "administrative",
                    },
                    "members": [
                        {"type": "way", "ref": 456, "role": "outer", "geometry": [{"lat": 11.2, "lon": 125.0}]},
                        {"type": "way", "ref": 457, "role": "inner", "geometry": [{"lat": 11.2, "lon": 125.1}]},
                    ],
                },
                {
                    "type": "node",
                    "id": 789,
                    "tags": {"name": "Barangay 2", "admin_type:PH": "barangay"},
                },
            ],
        })
        self.assertEqual(summary["raw_element_count"], 2)
        self.assertEqual(summary["element_type_counts"], {"node": 1, "relation": 1})
        self.assertEqual(summary["relation_count"], 1)
        self.assertEqual(summary["named_relation_count"], 1)
        self.assertEqual(summary["relations"][0]["ref"], "0831600001")
        self.assertEqual(summary["relations"][0]["admin_level"], "10")
        self.assertEqual(summary["relations"][0]["geometry_member_count"], 2)
        self.assertEqual(summary["relations"][0]["outer_way_member_count"], 1)
        self.assertEqual(summary["relations"][0]["inner_way_member_count"], 1)
        self.assertEqual(summary["boundary_vintage"], "2026-12-08T00:00:00Z")

    def test_empty_boundary_response_is_reported_without_claiming_coverage(self):
        summary = summarize({"elements": []})
        self.assertEqual(summary["relation_count"], 0)
        self.assertEqual(summary["raw_element_count"], 0)
        self.assertIn("not proof", summary["warning"])


if __name__ == "__main__":
    unittest.main()
