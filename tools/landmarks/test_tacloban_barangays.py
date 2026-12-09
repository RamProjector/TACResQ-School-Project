import csv
import unittest
from pathlib import Path


class TaclobanBarangayRegistryTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        path = Path(__file__).with_name("tacloban_barangays.csv")
        with path.open(encoding="utf-8", newline="") as handle:
            cls.rows = list(csv.DictReader(handle))

    def test_registry_covers_all_138_tacloban_barangays(self):
        self.assertEqual(len(self.rows), 138)

    def test_psgc_codes_are_unique_and_zero_padded(self):
        codes = [row["psgc_code"] for row in self.rows]
        self.assertEqual(len(codes), len(set(codes)))
        self.assertTrue(all(len(code) == 10 and code.isdigit() for code in codes))

    def test_every_row_belongs_to_tacloban(self):
        self.assertEqual({row["city_psgc_code"] for row in self.rows}, {"0831600000"})
        self.assertEqual({row["city_name"] for row in self.rows}, {"City of Tacloban"})

    def test_registry_does_not_claim_to_include_geometry(self):
        self.assertEqual({row["geometry_included"] for row in self.rows}, {"false"})

    def test_source_revision_and_blob_are_pinned(self):
        self.assertEqual({row["source_commit_sha"] for row in self.rows}, {
            "958e44cf67532cc687adaab37c71a1f7d27ae153"
        })
        self.assertEqual({row["source_blob_sha"] for row in self.rows}, {
            "1c3d4efcdd5aa488dd6da1abef929627cffaae49"
        })

    def test_official_aliases_have_source_provenance_and_valid_psgc_codes(self):
        path = Path(__file__).with_name("tacloban_barangay_aliases.csv")
        with path.open(encoding="utf-8", newline="") as handle:
            aliases = list(csv.DictReader(handle))
        registry_codes = {row["psgc_code"] for row in self.rows}
        self.assertEqual(len(aliases), 21)
        self.assertTrue(all(row["psgc_code"] in registry_codes for row in aliases))
        self.assertTrue(all(row["source_url"].startswith("https://") for row in aliases))
        self.assertLessEqual(
            {row["source_title"] for row in aliases},
            {
                "City of Tacloban 2023 Ecological Profile",
                "Tacloban City Comprehensive Land Use Plan Volume III 2017-2025",
                "City of Tacloban Notice of Award (September 16, 2026)",
            },
        )
        self.assertTrue(all(row["source_attribution"] for row in aliases))
        self.assertEqual({row["source_license"] for row in aliases}, {"not_specified"})

    def test_official_health_register_preserves_source_counts_and_unknown_status(self):
        path = Path(__file__).with_name("tacloban_official_health_facilities.csv")
        with path.open(encoding="utf-8", newline="") as handle:
            facilities = list(csv.DictReader(handle))
        self.assertEqual(len(facilities), 43)
        counts = {}
        for row in facilities:
            counts[row["facility_category"]] = counts.get(row["facility_category"], 0) + 1
        self.assertEqual(counts, {
            "hospital": 7,
            "city_health_clinic": 1,
            "district_health_center": 7,
            "barangay_health_station": 28,
        })
        registry_names_by_code = {
            row["psgc_code"]: row["barangay_name"] for row in self.rows
        }
        self.assertTrue(all(
            registry_names_by_code.get(row["barangay_psgc_code"])
            == f"Barangay {row['barangay_label']}"
            for row in facilities
        ))
        self.assertEqual({row["source_license"] for row in facilities}, {"not_specified"})
        self.assertEqual({row["verification_status"] for row in facilities}, {"official_source_record"})
        self.assertEqual({row["operational_status"] for row in facilities}, {"unknown"})
        self.assertEqual({row["coordinate_status"] for row in facilities}, {"not_provided_by_source"})
        table19 = [row for row in facilities if row["source_table"] == "Table 19"]
        self.assertTrue(all("8 district health centers and 21 barangay health stations" in row["source_notes"] for row in table19))

    def test_source_license_and_attribution_are_recorded(self):
        self.assertEqual({row["source_license"] for row in self.rows}, {"CC BY 3.0 IGO"})
        self.assertEqual(
            {row["source_attribution"] for row in self.rows},
            {"OCHA COD-AB; NAMRIA; Philippine Statistics Authority (PSA)"},
        )


if __name__ == "__main__":
    unittest.main()
