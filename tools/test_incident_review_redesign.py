#!/usr/bin/env python3
"""Guard the shared Android incident-review redesign without changing review workflows."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text(encoding="utf-8")
responder = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text(encoding="utf-8")
review = screen.split("fun IncidentReviewScreen(", 1)[1]

checks = {
    "review uses an accessible icon back control": 'IconButton(onClick = onBack)' in review
        and "contentDescription = backLabel" in review,
    "full-screen evidence viewer uses accessible vector controls": all(token in review for token in (
        "contentDescription = \"Close attachment viewer\"",
        "contentDescription = \"Previous attachment\"",
        "contentDescription = \"Next attachment\"",
    )),
    "evidence actions pair clear labels with vector icons": all(token in review for token in (
        "Icons.Filled.PlayArrow", "Icons.Filled.Download", "Icons.Filled.Photo",
        '"Stream video"', '"Download for offline"', '"Load photo"',
    )),
    "evidence heading does not duplicate the attachment count": 'SectionHeading("Evidence")' in review
        and 'SectionHeading("Evidence · ${attachments.size}")' not in review,
    "incident identity and status remain prominent": all(token in review for token in (
        "incident.publicNumberLabel", "StatusPill(incident.status)", "incident.type.label",
    )),
    "requester, report, location, and team use consistent section cards": all(
        f'ReviewSectionCard(title = "{title}")' in review
        for title in ("Requester", "Emergency report", "Location", "Response team")
    ),
    "section cards share the app's radius, stroke, and flat elevation": all(token in screen for token in (
        "private fun ReviewSectionCard(", "shape = MaterialTheme.shapes.large",
        "outlineVariant.copy(alpha = 0.72f)", "cardElevation(defaultElevation = 0.dp)",
    )),
    "location metadata and map action remain available": all(token in review for token in (
        "incident.latitude", "incident.longitude", "incident.accuracyM",
        "incident.locationRecordedAt", "incident.locationSource",
        'Text("Open incident on GPS map")', "onShowLocation(incident.id)",
    )),
    "evidence loading, retry, previews, and media viewer remain intact": all(token in review for token in (
        "Loading attachments", "onRetry", "decodeIncidentMediaBitmap",
        "ZoomableIncidentImage", "requestVideoStream", "downloadAttachment",
    )),
    "dispatcher response and assignment action remain intact": "onRespondAssign" in review
        and "Manage response team" in review,
    "responder role still uses the same shared review screen": "IncidentReviewScreen(" in responder
        and "onDownload = vm::downloadIncidentMedia" in responder,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} incident review redesign check(s) failed")
print(f"Incident review redesign contract OK: {len(checks)} checks.")
