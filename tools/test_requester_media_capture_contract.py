#!/usr/bin/env python3
"""Static contract checks for requester camera-only evidence capture."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text(encoding="utf-8")
supabase = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text(encoding="utf-8")
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
paths = (ROOT / "app/src/main/res/xml/file_paths.xml").read_text(encoding="utf-8")
store = (ROOT / "app/src/main/java/com/tacresq/app/data/local/SessionStore.kt").read_text(encoding="utf-8")
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text(encoding="utf-8")

for forbidden in ("PickMultipleVisualMedia", "PickVisualMediaRequest", "Choose from gallery"):
    assert forbidden not in requester, f"Gallery media selection must remain disabled: {forbidden}"

for required in (
    "ActivityResultContracts.TakePicture()",
    "ActivityResultContracts.CaptureVideo()",
    'Text("Take a photo")',
    'Text("Record a video")',
    "FileProvider.getUriForFile(",
    'File(context.filesDir, "requester-evidence")',
    "pendingEditCaptureIncidentId",
    "PendingRequesterMedia(",
):
    assert required in requester, f"Requester camera evidence flow missing: {required}"

provider = manifest.split('<provider\n            android:name="androidx.core.content.FileProvider"', 1)[1].split("</provider>", 1)[0]
assert 'android:exported="false"' in provider, "Evidence FileProvider must not be exported."
assert 'android:grantUriPermissions="true"' in provider, "Camera capture must use scoped URI grants."
assert 'android:resource="@xml/file_paths"' in provider, "FileProvider must use the constrained paths resource."
assert '<files-path' in paths and 'path="requester-evidence/"' in paths, (
    "FileProvider must expose only the dedicated persistent private requester-evidence directory."
)
assert "<external-path" not in paths and "<root-path" not in paths, (
    "Camera capture must not expose broad filesystem paths."
)
assert requester.count(
    "pendingEditCaptureReplacementId,\n                pendingEditCaptureFilePath,\n                pendingEditCaptureIncidentId,"
) == 2, "Both edit camera callbacks must preserve the incident and replacement target captured before launching the camera."
assert "if (allUploaded)" in requester and "File(captureFilePath).delete()" in requester, (
    "Edit camera evidence must be deleted only after the upload is confirmed successful."
)
assert "failedEditCaptureFilePath = captureFilePath" in requester, (
    "Failed edit camera uploads must retain their private source file for retry."
)
assert 'Text("Retry saved upload")' in requester, (
    "The requester must be able to retry an edit camera upload without recording again."
)
assert "failedEditCaptureClientUploadId = stableCaptureClientUploadId" in requester, (
    "Edit camera retries must reuse the same idempotency key after an ambiguous upload result."
)
assert "pendingEditCaptureIncidentId = incidentToEdit?.id" in requester, (
    "Camera output must remain bound to the incident that opened the capture flow."
)
assert "incidentToEdit?.id == failedEditCaptureIncidentId" in requester, (
    "A failed capture must only be retried while editing its original incident."
)
assert requester.count("failedEditCaptureFilePath == null && !state.editMediaBusy") == 2, (
    "New edit captures must be paused while an earlier captured upload remains unresolved."
)
assert 'Text("Discard saved capture")' in requester and "File(path).delete()" in requester, (
    "An invalid or unuploadable private capture must have an explicit, confirmed local cleanup path."
)
assert "The saved capture is no longer readable. Please record it again." in requester, (
    "A missing retry source must be reported instead of silently losing the attachment."
)
assert "The camera did not save a readable file. Discard this capture and record it again." in requester, (
    "Empty edit camera output must be distinguished from an oversized media file."
)
assert "var capturedEvidencePaths by rememberSaveable" in requester, (
    "New-SOS camera files must be tracked until the server accepts the request."
)
assert "capturedEvidencePaths.values.forEach { path -> runCatching { File(path).delete() } }" in requester, (
    "New-SOS camera files must be deleted after all uploads are confirmed."
)
assert "state.failedMediaUploads.isEmpty() && state.mediaUploadIncidentId == null" in requester, (
    "Captured source files must remain available while any attachment upload is retryable."
)
assert "captureFile.length() <= 0L" in requester, (
    "Camera callbacks must reject empty output files instead of treating a result code as saved media."
)
assert 'File(context.filesDir, "requester-evidence")' in requester, (
    "Requester evidence must survive cache eviction while waiting for upload/retry."
)
assert "capturedEvidencePaths[uriString]?.let { path ->" in requester, (
    "Removing a captured attachment must delete its temporary cache file."
)
assert "selectedMediaUriStrings = mergeRequesterEvidenceUris(current, listOf(uriString))" in requester, (
    "Camera capture must use the tested deduplication and five-attachment merge helper."
)
assert "The camera did not save a readable file. Please capture it again." in requester, (
    "A successful camera callback without a restored URI must report the failure and clean up."
)
discard = requester.split('if (showDiscardConfirmation)', 1)[1].split('if (showEditEvidenceSourceDialog)', 1)[0]
for required in (
    "capturedEvidencePaths.values.forEach",
    "pendingCaptureFilePath?.let",
    "capturedEvidencePaths = emptyMap()",
    "selectedMediaUriStrings = emptyList()",
    "pendingCaptureUriString = null",
    "pendingCaptureFilePath = null",
):
    assert required in discard, f"Discarding an SOS draft must reset camera evidence state: {required}"
assert "val storageClient = common.newBuilder()" in supabase and "storageRetrofit.create(SupabaseStorageWire::class.java)" in supabase, (
    "Large request media transfers must use a dedicated Storage HTTP client without slowing ordinary RPC calls."
)
assert ".writeTimeout(5, TimeUnit.MINUTES)" in supabase and ".readTimeout(5, TimeUnit.MINUTES)" in supabase, (
    "50 MiB camera videos must not inherit the short default RPC upload/download deadlines."
)
assert "response.byteStream().use { input ->" in supabase, (
    "Request media downloads must stream instead of eagerly loading an unbounded response body."
)
assert "totalBytes > maxDownloadBytes" in supabase, (
    "Request media downloads must enforce the 50 MiB limit while streaming, including unknown-length responses."
)
assert "java.io.ByteArrayOutputStream(initialCapacity)" in supabase, (
    "Request media must be buffered only after the streamed size limit is enforced."
)
assert '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}' in supabase, (
    "Request media retrieval must reject malformed object identifiers."
)
assert "data class PendingRequesterMediaFile(" in store and "encryptedPendingRequesterMediaKey" in store, (
    "The pending request media queue must have an encrypted persistent record."
)
assert "savePendingRequesterMedia(record: PendingRequesterMedia)" in store, (
    "Request media retry metadata must be persisted atomically in encrypted DataStore."
)
assert "getPendingRequesterMedia(ownerUserId: Long)" in store and "record.ownerUserId != ownerUserId" in store, (
    "A pending evidence retry must be isolated to the account that created it."
)
assert "requester-evidence" in store and "file.length() == attachment.sizeBytes" in store, (
    "The persistent queue must validate private evidence paths and file sizes before saving."
)
assert "repo.persistPendingRequesterMedia(" in requester and "repo.clearPendingRequesterMedia(created.id)" in requester, (
    "SOS media must be queued before upload and cleared only after confirmed upload completion."
)
restore_effect = requester.split("LaunchedEffect(user.id) {", 1)[1].split(
    "val context = LocalContext.current", 1
)[0]
assert "fun restorePendingRequesterMedia()" in requester and "vm.restorePendingRequesterMedia()" in restore_effect, (
    "Pending request evidence must be restored when the original requester signs in again."
)
assert "RequesterFileRequestBody(File(filePath), mimeType, sizeBytes)" in requester, (
    "Retry uploads must reconstruct a streaming request body from the durable private file path."
)
assert "suspend fun persistPendingRequesterMedia(" in repository and "store.savePendingRequesterMedia(" in repository, (
    "The repository must enforce the current signed-in owner when persisting media retries."
)
print("PASS: requester evidence capture is camera-only, stored in private app files, retained for retry, and cleans up discarded or invalid captures.")
