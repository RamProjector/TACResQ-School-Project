import io
import unittest
import urllib.error
from unittest.mock import patch

from build_tacloban_landmarks import category, feature_for, fetch


class LandmarkNormalizationTests(unittest.TestCase):
    def test_named_node_becomes_geojson_point(self):
        feature = feature_for({
            "type": "node",
            "id": 123,
            "lat": 11.24,
            "lon": 125.00,
            "tags": {"name": "Tacloban City Hall", "amenity": "townhall"},
        })
        self.assertIsNotNone(feature)
        self.assertEqual(feature["id"], "osm:node/123")
        self.assertEqual(feature["geometry"]["coordinates"], [125.00, 11.24])
        self.assertEqual(feature["properties"]["category"], "government_office")
        self.assertEqual(feature["properties"]["map_role"], "gps_map_reference")
        self.assertEqual(feature["properties"]["source_id"], "node/123")
        self.assertEqual(feature["properties"]["verification_status"], "unverified")
        self.assertEqual(feature["properties"]["operational_status"], "unknown")

    def test_way_uses_overpass_center_not_polygon(self):
        feature = feature_for({
            "type": "way",
            "id": 456,
            "center": {"lat": 11.25, "lon": 125.01},
            "tags": {"name": "Example School", "amenity": "school"},
        })
        self.assertEqual(feature["geometry"]["type"], "Point")
        self.assertEqual(feature["geometry"]["coordinates"], [125.01, 11.25])
        self.assertEqual(feature["properties"]["category"], "school")

    def test_coordinates_outside_wgs84_ranges_are_excluded(self):
        invalid_elements = (
            {"type": "node", "id": 20, "lat": 91, "lon": 125, "tags": {"name": "Bad latitude"}},
            {"type": "node", "id": 21, "lat": 11, "lon": 181, "tags": {"name": "Bad longitude"}},
            {"type": "node", "id": 22, "lat": float("nan"), "lon": 125, "tags": {"name": "NaN point"}},
            {"type": "node", "id": 23, "lat": 11, "lon": float("inf"), "tags": {"name": "Infinite point"}},
            {"type": "node", "id": 25, "lat": True, "lon": 125, "tags": {"name": "Boolean latitude"}},
            {"type": "node", "id": 26, "lat": 11, "lon": False, "tags": {"name": "Boolean longitude"}},
        )
        for element in invalid_elements:
            with self.subTest(element=element):
                self.assertIsNone(feature_for(element))

    def test_coordinates_on_wgs84_limits_are_kept(self):
        feature = feature_for({
            "type": "node", "id": 24, "lat": 90, "lon": 180,
            "tags": {"name": "Boundary coordinate"},
        })
        self.assertIsNotNone(feature)
        self.assertEqual(feature["geometry"]["coordinates"], [180, 90])

    def test_missing_name_is_excluded(self):
        self.assertIsNone(feature_for({
            "type": "node", "id": 7, "lat": 11.2, "lon": 125.0,
            "tags": {"amenity": "hospital"},
        }))

    def test_missing_center_is_excluded(self):
        self.assertIsNone(feature_for({
            "type": "way", "id": 8, "tags": {"name": "Unnamed geometry"},
        }))

    def test_aliases_split_on_semicolon(self):
        feature = feature_for({
            "type": "node", "id": 9, "lat": 11.2, "lon": 125.0,
            "tags": {"name": "Main Hospital", "alt_name": "Old Hospital; Hospital Annex"},
        })
        self.assertEqual(feature["properties"]["aliases"], ["Hospital Annex", "Old Hospital"])

    def test_emergency_places_keep_distinct_categories_for_the_map_legend(self):
        cases = [
            ({"amenity": "fire_station"}, "fire_station"),
            ({"amenity": "police"}, "police_station"),
            ({"healthcare": "hospital"}, "health_facility"),
            ({"emergency": "assembly_point"}, "emergency_facility"),
        ]
        for tags, expected in cases:
            with self.subTest(tags=tags):
                self.assertEqual(category(tags), expected)

    def test_philippines_evacuation_shelter_tags_are_separate_category(self):
        for tags in (
            {"social_facility": "shelter", "social_facility:for": "displaced"},
            {"social_facility": "shelter", "social_facility:for": "displaced_people"},
            {"emergency:social_facility": "shelter"},
            {"evacuation_center": "yes"},
        ):
            with self.subTest(tags=tags):
                self.assertEqual(category(tags), "evacuation_shelter_candidate")

    def test_multi_valued_shelter_for_tag_recognizes_displaced_category(self):
        self.assertEqual(
            category({
                "social_facility": "shelter",
                "social_facility:for": "homeless; displaced",
            }),
            "evacuation_shelter_candidate",
        )

    def test_generic_shelter_is_not_assumed_to_be_an_evacuation_center(self):
        self.assertEqual(category({"social_facility": "shelter"}), "shelter_candidate")

    def test_bridge_and_emergency_response_office_categories(self):
        self.assertEqual(category({"man_made": "bridge"}), "bridge")
        self.assertEqual(category({"bridge:name": "San Juanico Bridge"}), "bridge")
        self.assertEqual(category({"bridge": "yes", "name": "San Juanico Bridge"}), "bridge")
        self.assertNotEqual(
            category({"bridge": "yes", "name": "Maharlika Highway"}),
            "bridge",
        )
        self.assertEqual(
            category({"office": "government", "government": "emergency"}),
            "emergency_response_office",
        )

    def test_bridge_name_is_preferred_over_road_name(self):
        feature = feature_for({
            "type": "way", "id": 99,
            "center": {"lat": 11.2, "lon": 125.0},
            "tags": {
                "name": "Santa Cruz Street",
                "bridge:name": "Bearing the Cross Bridge",
                "bridge": "yes",
            },
        })
        self.assertEqual(feature["properties"]["name"], "Bearing the Cross Bridge")
        self.assertEqual(feature["properties"]["category"], "bridge")

    def test_transport_platforms_are_not_labelled_as_terminals(self):
        self.assertEqual(category({"public_transport": "platform"}), "transport_stop")
        self.assertEqual(category({"public_transport": "station"}), "transport_terminal")

    def test_shelter_reference_is_map_usable_without_claiming_official_designation(self):
        feature = feature_for({
            "type": "node", "id": 10, "lat": 11.2, "lon": 125.0,
            "tags": {"name": "Example School", "social_facility": "shelter", "social_facility:for": "displaced"},
        })
        self.assertEqual(feature["properties"]["category"], "evacuation_shelter_candidate")
        self.assertEqual(feature["properties"]["map_role"], "gps_map_reference")
        self.assertEqual(feature["properties"]["verification_status"], "unverified")
        self.assertEqual(feature["properties"]["operational_status"], "unknown")
        self.assertEqual(feature["properties"]["official_designation_status"], "unknown")

    def test_specific_station_category_wins_over_generic_emergency_tag(self):
        self.assertEqual(
            category({"amenity": "fire_station", "emergency": "fire_service"}),
            "fire_station",
        )

    def test_disaster_response_station_is_not_mislabelled_as_an_office(self):
        self.assertEqual(
            category({"emergency": "disaster_response"}),
            "emergency_response_station",
        )
        self.assertEqual(
            category({"office": "government", "government": "emergency"}),
            "emergency_response_office",
        )

    def test_negative_evacuation_center_tag_is_not_a_shelter_candidate(self):
        self.assertNotEqual(
            category({"evacuation_center": "no"}),
            "evacuation_shelter_candidate",
        )

    @patch("build_tacloban_landmarks.urllib.request.urlopen")
    def test_fetch_falls_back_to_next_overpass_mirror(self, mocked_urlopen):
        mocked_urlopen.side_effect = [
            urllib.error.URLError("primary unavailable"),
            io.BytesIO(b'{"elements": []}'),
        ]
        response, endpoint = fetch(
            ["https://primary.example/api/interpreter", "https://mirror.example/api/interpreter"],
            "[out:json];out;",
            timeout=5,
            attempts=1,
        )
        self.assertEqual(response, {"elements": []})
        self.assertEqual(endpoint, "https://mirror.example/api/interpreter")
        self.assertEqual(mocked_urlopen.call_count, 2)

    @patch("build_tacloban_landmarks.urllib.request.urlopen")
    def test_fetch_falls_back_after_non_json_gateway_response(self, mocked_urlopen):
        mocked_urlopen.side_effect = [
            io.BytesIO(b"<html>bad gateway</html>"),
            io.BytesIO(b'{"elements": []}'),
        ]
        response, endpoint = fetch(
            ["https://bad-gateway.example/api/interpreter", "https://mirror.example/api/interpreter"],
            "[out:json];out;",
            timeout=5,
            attempts=1,
        )
        self.assertEqual(response, {"elements": []})
        self.assertEqual(endpoint, "https://mirror.example/api/interpreter")
        self.assertEqual(mocked_urlopen.call_count, 2)


if __name__ == "__main__":
    unittest.main()
