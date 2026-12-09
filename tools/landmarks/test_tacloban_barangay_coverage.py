import unittest

from validate_tacloban_barangay_coverage import (
    normalize_code,
    normalize_name,
    names_compatible,
    validate_coverage,
)


class TaclobanBarangayCoverageTests(unittest.TestCase):
    def test_psgc_codes_are_normalized_to_ten_digits(self):
        self.assertEqual(normalize_code("831600006"), "0831600006")
        self.assertEqual(normalize_code("0831600006"), "0831600006")

    def test_malformed_codes_are_not_silently_coerced(self):
        self.assertIsNone(normalize_code("0831600006A"))
        self.assertIsNone(normalize_code("08316-00006"))
        self.assertIsNone(normalize_code("08316000061"))
        self.assertIsNone(normalize_code("٠٨٣١٦٠٠٠٠٦"))

    def test_barangay_prefixes_are_ignored_for_name_comparison(self):
        self.assertEqual(normalize_name("Barangay 1"), normalize_name("Brgy. 1"))

    def test_barangay_number_and_official_name_prefixes_are_compatible(self):
        self.assertTrue(names_compatible("Barangay 56", "56 Pericohon"))
        self.assertTrue(names_compatible("Barangay 83-A", "83-A Burayan"))
        self.assertTrue(names_compatible("El Reposo", "55 El Reposo"))

    def test_official_lgu_aliases_can_resolve_osm_barangay_names(self):
        report = validate_coverage(
            [{"psgc_code": "0831600124", "barangay_name": "Barangay 91"}],
            {"relations": [{"ref": "0831600124", "name": "Abucay", "osm_relation_id": 11}]},
            [{"psgc_code": "0831600124", "alias": "Abucay"}],
        )
        self.assertTrue(report["complete_identity_coverage"])
        self.assertEqual(report["name_match_count"], 1)
        self.assertEqual(report["name_mismatch_count"], 0)

    def test_official_barangay_abbreviations_expand_for_osm_names(self):
        self.assertTrue(names_compatible("Barangay 106", "Santo Niño", ["Sto. Niño"]))
        self.assertTrue(names_compatible("Barangay 107", "Santa Elena", ["Sta. Elena"]))

    def test_unrelated_local_alias_is_not_assumed_to_match(self):
        self.assertFalse(names_compatible("Nula-tula", "3 Upper"))
        self.assertFalse(names_compatible("Barangay 91", "Abucay"))
        self.assertFalse(names_compatible("Barangay 91", "Abucay 91"))
        self.assertFalse(names_compatible("Barangay 95", "Barangay 95-A"))
        self.assertTrue(names_compatible("Barangay 95-A", "95-A Caibaan"))

    def test_complete_osm_refs_match_the_registry(self):
        report = validate_coverage(
            [
                {"psgc_code": "0831600001", "barangay_name": "Barangay 1"},
                {"psgc_code": "0831600002", "barangay_name": "Barangay 2"},
            ],
            {
                "relations": [
                    {"ref": "0831600001", "name": "Brgy. 1", "osm_relation_id": 11},
                    {"ref": "0831600002", "name": "Barangay 2", "osm_relation_id": 12},
                ]
            },
        )
        self.assertTrue(report["complete_code_coverage"])
        self.assertEqual(report["matched_psgc_code_count"], 2)
        self.assertEqual(report["missing_registry_codes"], [])
        self.assertEqual(report["unexpected_osm_ref_codes"], [])
        self.assertEqual(report["name_mismatches"], [])

    def test_code_coverage_and_name_identity_are_reported_separately(self):
        report = validate_coverage(
            [{"psgc_code": "0831600001", "barangay_name": "Barangay 56"}],
            {"relations": [{"ref": "0831600001", "name": "Abucay", "osm_relation_id": 11}]},
        )
        self.assertTrue(report["complete_code_coverage"])
        self.assertFalse(report["complete_identity_coverage"])
        self.assertEqual(report["name_match_count"], 0)
        self.assertEqual(report["name_mismatch_count"], 1)

    def test_duplicate_refs_prevent_complete_coverage(self):
        report = validate_coverage(
            [{"psgc_code": "0831600001", "barangay_name": "Barangay 1"}],
            {
                "relations": [
                    {"ref": "0831600001", "name": "Barangay 1", "osm_relation_id": 11},
                    {"ref": "0831600001", "name": "Barangay 1 Annex", "osm_relation_id": 12},
                ]
            },
        )
        self.assertFalse(report["complete_code_coverage"])
        self.assertEqual(report["duplicate_osm_ref_codes"], ["0831600001"])

    def test_missing_ref_is_reported(self):
        report = validate_coverage(
            [{"psgc_code": "0831600001", "barangay_name": "Barangay 1"}],
            {"relations": [{"ref": None, "name": "Barangay 1", "osm_relation_id": 11}]},
        )
        self.assertFalse(report["complete_code_coverage"])
        self.assertEqual(len(report["relations_missing_ref"]), 1)


if __name__ == "__main__":
    unittest.main()
