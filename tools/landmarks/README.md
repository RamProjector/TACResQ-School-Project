# Tacloban GPS map references

This directory contains reproducible extraction tooling for named Tacloban
points of interest used as GPS-map guidance references. The extractor queries OpenStreetMap through the
Overpass API, retains OSM element IDs and original tags, and writes GeoJSON,
the raw source response, a manifest, and a possible-name-duplicates review file.

## Generate

Requires Python 3.10+; no third-party packages are needed.

```bash
python3 tools/landmarks/build_tacloban_landmarks.py
```

Optional arguments:

```bash
python3 tools/landmarks/build_tacloban_landmarks.py \
  --endpoint https://overpass-api.de/api/interpreter \
  --timeout 180 \
  --attempts 3 \
  --output-dir tools/landmarks/generated
```

The default query targets OSM administrative area 3605154028 (Tacloban City,
relation 5154028). By default, the extractor tries an ordered set of public Overpass mirrors
(including alternate FOSSGIS mirrors and an Asia regional instance) and
falls back when one is unavailable. Repeat `--endpoint` to set a
custom mirror order. Keep the query, raw response and manifest with each dataset
release so the extraction is reproducible; the manifest records the mirror that
returned the successful response.

## Requester location-reference behavior

The extracted landmarks are a GPS-map guidance layer: named points of interest
that help requesters, dispatchers, responders, and drivers recognize nearby
places and orient themselves around an incident. They are not a replacement for
the incident's own GPS/manual pin, a geofence, an address validation result, or
proof that a facility is operating. A map reference can be useful for
orientation even when its operational status has not been independently
verified. Each feature is explicitly tagged with
`map_role=gps_map_reference`; its category supports map symbols and filtering. The requester must submit one valid
location pin: either a fresh one-time device GPS fix or a manually selected
map pin. Continuous tracking is not started by sharing that one-time fix. The
Android form and versioned Supabase create RPC both enforce the coordinate
requirement; the RPC also rejects out-of-range coordinates and unsupported
location-source values before creating an idempotency record.

Landmark/access detail is optional. The requester does not need to select or
enter three landmarks; the current form accepts one optional note, and leaving
it blank must not block submission when a valid pin is present. Conversely,
typing a landmark must never satisfy the required location-pin check or allow
an SOS with missing coordinates. No multiple-landmark requirement or
three-selection workflow is introduced by this dataset work.

## Map-reference categories and safeguards

The query includes useful orientation references such as health services,
police/fire and emergency-response locations, schools, government/community
places, public transport stops and terminals, places of worship, markets,
parks, cultural landmarks, bridges, and shelter-tagged places. These are
categorized in the source data and shown on the selected-reference detail
sheet. The current map uses one uniform guidance-point style and does not expose
a category legend or filter; a category describes the OSM-mapped place, not its
current availability or official emergency role. Public transport platforms are classified as
stops, not terminals. A road segment carrying a `bridge=yes` tag is not
automatically treated as a named bridge; bridge features require a bridge
object, a bridge-specific name, or a name that identifies the structure.

Philippine OSM tagging conventions identify evacuation shelters through
`social_facility=shelter` together with
`social_facility:for=displaced`, with
`emergency:social_facility=shelter` used for a secondary emergency function.
A generic `social_facility=shelter` without the displaced-person qualifier is
kept as a generic shelter candidate, not promoted to an evacuation-center
candidate. The query captures shelter-tagged candidates, but this is not proof
of current LGU designation or availability. All such records remain unverified
until matched to an official Tacloban DRRMO/LGU list. A school, church, park,
or government building is never inferred to be an evacuation center merely
from its ordinary use.

## Geographic coverage and validation sources

- [Scene.ph's *Public places of the Philippines* source](https://scene.ph/atlas/sources/landmarks)
  describes named OSM places by barangay and records a 30 September 2026 OSM
  data vintage. Its [Tacloban city page](https://scene.ph/atlas/leyte/tacloban-city)
  reports 113 government offices, 17 hospitals/health centres, 107 schools,
  50 places of worship, 9 markets, 17 stations/terminals, 13 parks, 1 beach,
  and 11 monuments/memorials. These are mapped counts, not a verified
  active-facility register.
- The [City Government of Tacloban 2023 Annual Report](https://new.tacloban.gov.ph/wp-content/uploads/2025/02/2023-ANNUAL-REPORT.pdf)
  reports 7 hospitals, 25 barangay health stations, and 7 district health
  centers. Use it with the City's [downloadable reports](https://tacloban.gov.ph/downloadable/)
  and Ecological Profile to verify health-facility identity and status;
  reconcile differences between official publications rather than silently
  choosing a count.
- DepEd's National Inventory Dashboard is a school identity cross-check, not
  a source of facility coordinates.
- Barangay assignment must use a versioned polygon source and preserve the
  PSGC code. Do not assign a barangay solely from free-text OSM address tags.
  Record boundary vintage and source attribution with the dataset.

These references help validate candidate names and coverage; they do not
replace the OSM source response or supply missing coordinates. No facility is
marked operational by this extractor.

## Barangay registry

- `tacloban_barangays.csv`: a complete 138-row Tacloban barangay registry with
  10-digit PSGC codes and official names. It is sourced from the
  `PH_Adm4_BgySubMuns.csv` output in
  [faeldon/philippines-psgc-shapefiles](https://github.com/faeldon/philippines-psgc-shapefiles),
  snapshot `2026-3q`, matched to PSA PSGC data and NAMRIA/OCHA boundary source
  material. Its source revision and CSV blob SHA are pinned in every row so the
  registry can be reproduced. The CSV contains identifiers and names only; it does not include
  polygon geometry. The matching
  [PH_Adm4_BgySubMuns shapefile](https://github.com/faeldon/philippines-psgc-shapefiles/releases/latest/download/PH_Adm4_BgySubMuns.shp.zip)
  is published separately by the source repository. Its boundary geometry is
  based on OCHA COD-AB/NAMRIA source data (2023-11-06) with PSA PSGC updates.
  The registry records its CC BY 3.0 IGO license and OCHA COD-AB/NAMRIA/PSA
  attribution in every row. Keep this registry as a separately licensed source
  component. The OSM Foundation's
  [license compatibility guidance](https://osmfoundation.org/wiki/Licence/Licence_Compatibility)
  identifies CC-BY 3.0 as incompatible with ODbL attribution requirements;
  do not publish a joined OSM-landmark/CC-BY-IGO database without explicit
  compatibility clearance or rights-holder permission. Prefer OSM's own
  `admin_level=10` barangay relations with OSM `ref` tags for any ODbL-based
  point-to-barangay assignment, and validate those against official boundaries.
  Do not use the CSV alone for point-in-polygon assignment.

## Official barangay aliases

`tacloban_barangay_aliases.csv` keeps alternate barangay names separate from
the source-derived PSGC identity registry. Its 21 alias entries are cross-checks
from the City of Tacloban 2023 Ecological Profile (City Planning and Development
Office, hazard-map labels on pages 33–36), the 2017–2025 Comprehensive Land
Use Plan Volume III (Table 2.1, page 34), and the City's September 2026 notice
of award for Barangay 105 San Isidro (Suhi). The separate coverage validator
accepts an alias only when its PSGC code matches the registry row; no fuzzy
name matching is used. The OSM point-assignment stage does not load or join
the PSGC registry or alias file. Abbreviation variants such as `Sto.` /
`Santo` and `Sta.` / `Santa` are normalized explicitly.

The official sources identify `Suhi` as the former/local name for Barangay
105 San Isidro, so both names are recorded as aliases. The CLUP also confirms
`3 Upper` as the local name for Barangay 3 in the Nula-tula area. The remaining
identity conflict is Barangay 95 versus 95-A: the OSM 95-A relation currently
repeats Barangay 95's PSGC ref, so the two are never merged or assigned the
same code.

Sources: [City of Tacloban 2023 Ecological Profile](https://new.tacloban.gov.ph/wp-content/uploads/2025/02/2023-ECOLOGICAL-PROFILE.pdf),
[Tacloban City Comprehensive Land Use Plan Volume III](https://new.tacloban.gov.ph/wp-content/uploads/2025/02/Comprehensive-Land-Use-Plan-2017-2025-Volume-3.pdf),
and [City of Tacloban Notice of Award (September 16, 2026)](https://tacloban.gov.ph/notice-of-award3/).
The alias file records the source URL and attribution per row; the source
documents' reuse licenses are not stated in the file. No map geometry is copied.

## Official health-facility reference register

`tacloban_official_health_facilities.csv` transcribes 43 explicit records from
the City of Tacloban 2023 Ecological Profile: 7 hospitals from Table 17, plus
1 City Health Office Multiservices Clinic, 7 named district health centers,
and 28 named barangay health stations from Table 19. The seven hospital rows
retain the report's barangay/address text, bed capacity, registered ambulance
count, and hospital level. Table 19 rows retain the facility name and barangay
identity.

The source itself has a count discrepancy: the narrative/Table 17 says 8
district health centers and 21 barangay health stations, while the explicit
Table 19 rows transcribed here contain 7 named district health centers and 28
barangay health stations (plus the multiservices clinic). The register
preserves the explicit rows and records this discrepancy; it does not invent
an eighth district health center or discard listed stations to force the
narrative totals. These are official source records, not proof that each site
is currently operating. The source does not provide coordinates, and every
record therefore keeps `operational_status=unknown` and
`coordinate_status=not_provided_by_source`.

Source: [City of Tacloban 2023 Ecological Profile, Tables 17 and 19](https://new.tacloban.gov.ph/wp-content/uploads/2025/02/2023-ECOLOGICAL-PROFILE.pdf)
(Tables 17–19, printed pages 98–104; Table 17 cites DOH 2024 and Table 19
cites City Health Office 2024). The document does not state a reuse license.
The CSV records this as `not_specified`; keep this register as a separate
verification/reference source. It has no coordinates and must not be merged
into the ODbL landmark candidate file or shipped as app data without a
separate license-compatibility review.

## OSM-native barangay boundary discovery

`tacloban_barangay_boundaries.overpassql` separately queries OSM relations tagged
as Philippine barangay boundaries (`boundary=administrative`,
`admin_level=10`, and/or `admin_type:PH=barangay`), plus tagged barangay
place nodes. Run `fetch_tacloban_barangay_boundaries.py` after candidate
extraction to retain the raw OSM response and a compact summary of relation
names, `ref` codes, admin levels, and member geometry. The query uses
`out body geom` so relation members and their coordinates are retained.
Then run `validate_tacloban_barangay_coverage.py` to compare the OSM relation
`ref` values with the separate 138-row PSGC registry. It reports missing,
unexpected, duplicate, and name-mismatched refs without creating a joined
landmark database.

Run `assign_tacloban_osm_barangays.py` to create a provisional
point-to-barangay candidate layer from the OSM relation member geometry. It
uses only OSM-native boundaries and OSM `ref` tags; it does not load, join, or
copy the separate PSGC registry or alias file. A unique OSM ref and a point
safely inside one complete polygon receive a provisional OSM-ref assignment.
Missing or invalid refs, duplicate refs, multiple matches, and points within
30 metres of a boundary (including points just outside it) are marked
`needs_review`; points with no complete nearby polygon remain `unassigned`.
The separate coverage report is where OSM refs and names are cross-checked
against the PSGC registry and documented aliases. This is not geofencing or
an authoritative incident-location determination.

OSM boundary coverage is contributor-maintained and may be incomplete;
validate the returned relation inventory against authoritative LGU records
before production use.

The OCHA/NAMRIA CC BY 3.0 IGO polygon source is kept separate from the OSM
ODbL candidate database. Do not join those geometries into a published OSM
landmark database without explicit license compatibility clearance.

## Android GPS map integration

The Android GPS map renders the extracted OSM points as a separate guidance
layer, visually distinct from incident and responder markers. The map uses
small teal reference points at city scale and reveals their names at closer
zoom levels so the full city dataset does not overwhelm the map. These points
are orientation aids only; they do not replace incident coordinates, responder
tracking, routing, or official facility-status checks.

The Android CI build regenerates the GeoJSON from Overpass before packaging
the demo, Supabase QA, and release APKs. For a local Android build, generate
the same asset first:

```bash
python3 tools/landmarks/build_tacloban_landmarks.py \
  --output-dir app/build/generated/tacresq-landmarks
mkdir -p app/src/main/assets
cp app/build/generated/tacresq-landmarks/tacloban_landmarks.geojson \
  app/src/main/assets/tacloban_landmarks.geojson
```

If the asset is absent or cannot be parsed, the map remains usable but the
landmark layer is empty. A release build must therefore include a successfully
generated dataset. The on-map attribution identifies OpenStreetMap contributors
and the ODbL 1.0 license.

GPS map acceptance checks:

- When zoomed into the city (zoom 13.5+), the reference layer shows small points distinct
  from incident and responder pins; names appear only when zoomed in (14.5+).
- Tapping a visible reference opens its name, category, and OSM element ID in
  the map sheet, with an explicit orientation-only / unverified-availability
  disclosure.
- Incident and responder targets take priority when their touch areas overlap
  a landmark, so guidance points cannot intercept emergency map actions.
- A missing or unreadable asset reports that landmark guidance is unavailable
  while leaving incident and responder map layers usable.

## Outputs

- `generated/tacloban_landmarks.geojson`: point features suitable for map display.
  Ways and relations use the Overpass representative center, not their full
  footprint geometry.
- `generated/overpass_raw.json`: original Overpass response.
- `generated/dataset_manifest.json`: timestamp, query hash, source timestamp,
  feature counts and category counts.
- `generated/possible_name_duplicates.json`: candidate duplicate names for
  manual review. The extractor does not silently merge separate OSM objects.
- `generated/osm_barangay_boundaries_raw.json` and
  `generated/osm_barangay_boundary_summary.json`: OSM-native relation member
  geometry and its discovery summary.
- `generated/osm_barangay_boundary_coverage.json`: PSGC-ref coverage report,
  including duplicate, missing, unexpected, and name-mismatched refs.
- `generated/tacloban_landmarks_with_osm_barangay_candidates.geojson` and
  `generated/osm_barangay_assignment_summary.json`: provisional point
  assignments and their review reasons. These are generated evidence, not
  production data.

## Safety and data quality

- Every feature is a `map_role=gps_map_reference` orientation point.
- Every feature starts with `verification_status=unverified` and
  `operational_status=unknown`; these fields prevent the map layer from
  overstating facility status, but they do not make a point unusable for
  orientation.
- Shelter candidates start with `official_designation_status=unknown`.
- Missing names or usable point coordinates are excluded and counted.
- The query's city area filter is the initial geographic filter. Validate the
  output against authoritative Tacloban city and barangay boundary data before
  using it for geofencing or emergency coverage decisions.
- OSM coverage is contributor-maintained and may be incomplete or stale.
- Do not use representative centers as building entrances, dispatch access
  points, or facility footprints without separate verification.

## Attribution and license

© OpenStreetMap contributors. OpenStreetMap data is available under the Open
Database License (ODbL) 1.0. If the dataset is publicly redistributed, comply
with ODbL attribution and share-alike requirements. See
https://www.openstreetmap.org/copyright and https://opendatacommons.org/licenses/odbl/1-0/.

Official validation sources should be recorded separately in the manifest or
verification records; they do not replace the OSM source attribution.
