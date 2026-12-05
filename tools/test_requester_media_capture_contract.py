#!/usr/bin/env python3
"""Static checks for requester gallery and system-camera evidence capture."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


screen = read("app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt")
for required in (
    "ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)",
    "ActivityResultContracts.TakePicture()",
    "ActivityResultContracts.CaptureVideo()",
    "FileProvider.getUriForFile(",
    '"Choose from gallery"',
    '"Take a photo"',
    '"Record a video"',
    "mergeRequesterEvidenceUris(selectedMediaUriStrings, picked.map(Uri::toString))",
    "ActivityResultContracts.PickVisualMedia.ImageAndVideo",
    '"image/jpeg", "image/png", "image/webp"',
    '"video/mp4", "video/webm"',
    "10L * 1024L * 1024L",
    "50L * 1024L * 1024L",
    "fun uploadEditMediaUris(picked: List<Uri>, replacementId: String?)",
    "editPhotoCaptureLauncher",
    "editVideoCaptureLauncher",
    "uploadEditMediaUris(listOf(uri), editReplacementAttachmentId)",
    '"Replace evidence"',
):
    assert required in screen, f"Requester evidence capture contract missing: {required}"

manifest = read("app/src/main/AndroidManifest.xml")
assert 'android:name="androidx.core.content.FileProvider"' in manifest
assert 'android:exported="false"' in manifest
assert 'android:grantUriPermissions="true"' in manifest
assert 'android:resource="@xml/file_paths"' in manifest
assert "android.permission.CAMERA" not in manifest, (
    "System camera intents should not require TACResQ to request direct camera access."
)

paths = read("app/src/main/res/xml/file_paths.xml")
assert '<cache-path' in paths and 'path="requester-evidence/"' in paths

unit_test = read("app/src/test/java/com/tacresq/app/ui/requester/RequesterMediaSelectionTest.kt")
assert "galleryAndCameraUrisShareOneFiveFileLimit" in unit_test
assert "evidenceSelectionKeepsExistingItemsWhenPickerIsCancelled" in unit_test

print("PASS: requester gallery, photo capture, video capture, URI grants, and attachment limits are covered.")
